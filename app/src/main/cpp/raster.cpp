#include "raster.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <vector>

namespace ibis {
namespace {

inline uint32_t clampByte(int value) {
    return static_cast<uint32_t>(std::max(0, std::min(255, value)));
}

inline uint32_t alphaOf(uint32_t pixel) {
    return (pixel >> 24) & 0xffu;
}

inline uint32_t redOf(uint32_t pixel) {
    return pixel & 0xffu;
}

inline uint32_t greenOf(uint32_t pixel) {
    return (pixel >> 8) & 0xffu;
}

inline uint32_t blueOf(uint32_t pixel) {
    return (pixel >> 16) & 0xffu;
}

inline uint32_t scaleChannel(uint32_t value, uint32_t numerator, uint32_t denominator) {
    if (denominator == 0) return 0;
    return static_cast<uint32_t>((static_cast<uint64_t>(value) * numerator +
                                  denominator / 2) / denominator);
}

// The compositing hot path always divides by 255. Keeping it in 32-bit arithmetic
// lets the compiler replace the division with a multiply-shift (a large win on
// ARMv7, where 64-bit division is emulated in software).
inline uint32_t scale255(uint32_t value, uint32_t numerator) {
    return (value * numerator + 127u) / 255u;
}

inline uint32_t scalePixel(uint32_t pixel, uint32_t numerator, uint32_t denominator) {
    return (scaleChannel(alphaOf(pixel), numerator, denominator) << 24) |
           (scaleChannel(blueOf(pixel), numerator, denominator) << 16) |
           (scaleChannel(greenOf(pixel), numerator, denominator) << 8) |
           scaleChannel(redOf(pixel), numerator, denominator);
}

inline uint32_t scalePixel255(uint32_t pixel, uint32_t numerator) {
    return (scale255(alphaOf(pixel), numerator) << 24) |
           (scale255(blueOf(pixel), numerator) << 16) |
           (scale255(greenOf(pixel), numerator) << 8) |
           scale255(redOf(pixel), numerator);
}

inline uint32_t makeNative(uint32_t a, uint32_t r, uint32_t g, uint32_t b) {
    return (a << 24) | (b << 16) | (g << 8) | r;
}

inline void closestOnSegment(float px, float py, float x0, float y0, float x1, float y1,
                             float& ox, float& oy, float& distance) {
    const float dx = x1 - x0;
    const float dy = y1 - y0;
    const float lengthSquared = dx * dx + dy * dy;
    if (lengthSquared <= 0.0001f) {
        ox = px - x0;
        oy = py - y0;
    } else {
        float t = ((px - x0) * dx + (py - y0) * dy) / lengthSquared;
        t = std::max(0.0f, std::min(1.0f, t));
        ox = px - (x0 + t * dx);
        oy = py - (y0 + t * dy);
    }
    distance = std::sqrt(ox * ox + oy * oy);
}

inline float distanceToSegment(float px, float py, float x0, float y0,
                               float x1, float y1) {
    float ox = 0.0f, oy = 0.0f, distance = 0.0f;
    closestOnSegment(px, py, x0, y0, x1, y1, ox, oy, distance);
    return distance;
}

inline void setMaskCoverage(Image& mask, int x, int y, int coverage) {
    if (x < 0 || y < 0 || x >= mask.width || y >= mask.height || coverage <= 0) return;
    uint32_t& pixel = mask.pixels[static_cast<size_t>(y) * mask.stridePixels + x];
    const uint32_t oldAlpha = alphaOf(pixel);
    const uint32_t newAlpha = static_cast<uint32_t>(std::min(255, coverage));
    // Maximum coverage is intentional: overlapping stamps must not darken a stroke.
    if (newAlpha > oldAlpha) pixel = newAlpha << 24;
}

inline void setMaskCoverage(AlphaImage& mask, int x, int y, int coverage) {
    if (x < 0 || y < 0 || x >= mask.width || y >= mask.height || coverage <= 0) return;
    uint8_t& pixel = mask.pixels[static_cast<size_t>(y) * mask.stride + x];
    const int newAlpha = std::min(255, coverage);
    if (newAlpha > pixel) pixel = static_cast<uint8_t>(newAlpha);
}

inline bool validMask(const Image& mask) {
    return validImage(mask);
}

inline bool validMask(const AlphaImage& mask) {
    return validAlphaImage(mask);
}

inline int maskAlphaAt(const Image& mask, int x, int y) {
    return static_cast<int>(alphaOf(mask.pixels[static_cast<size_t>(y) * mask.stridePixels + x]));
}

inline int maskAlphaAt(const AlphaImage& mask, int x, int y) {
    return mask.pixels[static_cast<size_t>(y) * mask.stride + x];
}

inline int coverageFromDistance(float distance, float radius, float softness) {
    if (softness <= 0.0f) return distance <= radius ? 255 : 0;
    const float value = (radius + softness * 0.5f - distance) * (255.0f / softness);
    return static_cast<int>(std::max(0.0f, std::min(255.0f, value)));
}

// Deterministic grain so a charcoal stroke renders identically every frame.
inline uint32_t grainHash(int x, int y) {
    uint32_t h = static_cast<uint32_t>(x) * 374761393u + static_cast<uint32_t>(y) * 668265263u;
    h = (h ^ (h >> 13)) * 1274126177u;
    return h ^ (h >> 16);
}

inline int segmentCoverage(int x, int y, float ox, float oy, float distance,
                           float radius, int tool) {
    if (tool == TOOL_PENCIL) return distance <= radius ? 255 : 0;
    if (tool == TOOL_MARKER) {
        // 45-degree chisel nib: flat square profile in rotated nib space.
        const float u = (ox + oy) * 0.70710678f;
        const float v = (oy - ox) * 0.70710678f;
        return coverageFromDistance(std::max(std::fabs(u), std::fabs(v)), radius, 0.9f);
    }
    if (tool == TOOL_CALLIGRAPHY) {
        // 45-degree broad-edge nib: wide along the nib, thin across it.
        const float u = (ox + oy) * 0.70710678f;
        const float v = (oy - ox) * 0.70710678f;
        const float d = std::sqrt(u * u + (v / 0.32f) * (v / 0.32f));
        return coverageFromDistance(d, radius, 0.7f);
    }
    if (tool == TOOL_AIRBRUSH) {
        const float softness = std::max(2.0f, radius * 0.85f);
        const float t = 1.0f - distance / (radius + softness);
        if (t <= 0.0f) return 0;
        return static_cast<int>(std::min(255.0f, 255.0f * t * t));
    }
    if (tool == TOOL_CHARCOAL) {
        const int base = coverageFromDistance(distance, radius, 1.0f);
        const uint32_t hash = grainHash(x, y);
        const float grain = 0.55f + 0.45f * static_cast<float>(hash & 255u) / 255.0f;
        const float speckle = (hash & 31u) == 0 ? 0.35f : 1.0f;
        return static_cast<int>(base * grain * speckle);
    }
    const float softness = tool == TOOL_BRUSH || tool == TOOL_ERASER ? 1.25f : 0.75f;
    return coverageFromDistance(distance, radius, softness);
}

// Conservative outer bound for any non-zero coverage of the given tool.
inline float brushReach(float radius, int tool) {
    if (tool == TOOL_MARKER || tool == TOOL_CALLIGRAPHY) return radius * 1.45f + 1.0f;
    if (tool == TOOL_AIRBRUSH) return radius + std::max(2.0f, radius * 0.85f) + 1.0f;
    if (tool == TOOL_PENCIL) return radius + 1.0f;
    const float softness = tool == TOOL_BRUSH || tool == TOOL_ERASER ? 1.25f : 0.75f;
    return radius + softness + 1.0f;
}

// Visit only the narrow capsule around a long segment. Unlike stamp approximation,
// this evaluates the same distance function as the ordinary rasterizer for every
// pixel that can have nonzero coverage.
template <typename Mask>
void drawLongSegmentExactImpl(Mask& mask, float x0, float y0, float x1, float y1,
                              float size, int tool, const Rect& bounds) {
    const float radius = std::max(0.5f, size * 0.5f);
    // Conservative candidate bound; segmentCoverage remains the exact final value.
    const float reach = brushReach(radius, tool);
    const float dx = x1 - x0;
    const float dy = y1 - y0;
    const float length = std::sqrt(dx * dx + dy * dy);
    if (length <= 0.0001f) return;
    const float stripReach = reach * length;
    const bool alongX = std::fabs(dx) >= std::fabs(dy);
    const int majorStart = alongX ? bounds.left : bounds.top;
    const int majorEnd = alongX ? bounds.right : bounds.bottom;
    const int minorLimit = alongX ? mask.height : mask.width;

    for (int major = majorStart; major <= majorEnd; ++major) {
        const float majorCenter = major + 0.5f;
        float minorMin = static_cast<float>(minorLimit);
        float minorMax = -1.0f;
        auto includeInterval = [&minorMin, &minorMax](float low, float high) {
            minorMin = std::min(minorMin, std::min(low, high));
            minorMax = std::max(minorMax, std::max(low, high));
        };

        // Intersection with the infinite strip around the segment. The endpoint
        // disks below add the round-cap regions outside the segment's projection.
        if (alongX) {
            const float base = dy * x0 - dx * y0 - dy * majorCenter;
            includeInterval((-stripReach - base) / dx, (stripReach - base) / dx);
        } else {
            const float base = dx * (majorCenter - y0) + dy * x0;
            includeInterval((base - stripReach) / dy, (base + stripReach) / dy);
        }

        const float endpointsX[2] = {x0, x1};
        const float endpointsY[2] = {y0, y1};
        for (int endpoint = 0; endpoint < 2; ++endpoint) {
            const float endpointMajor = alongX ? endpointsX[endpoint] : endpointsY[endpoint];
            const float delta = majorCenter - endpointMajor;
            const float remaining = reach * reach - delta * delta;
            if (remaining < 0.0f) continue;
            const float disk = std::sqrt(remaining);
            const float endpointMinor = alongX ? endpointsY[endpoint] : endpointsX[endpoint];
            includeInterval(endpointMinor - disk, endpointMinor + disk);
        }

        if (minorMin > minorMax || minorMax < 0.0f || minorMin >= minorLimit) continue;
        const int minorStart = minorMin <= 0.0f ? 0 : static_cast<int>(std::floor(minorMin));
        const int minorEnd = minorMax >= minorLimit - 1.0f ? minorLimit - 1 :
            static_cast<int>(std::ceil(minorMax));
        for (int minor = std::max(0, minorStart); minor <= minorEnd; ++minor) {
            const int px = alongX ? major : minor;
            const int py = alongX ? minor : major;
            const float x = px + 0.5f;
            const float y = py + 0.5f;
            float ox = 0.0f, oy = 0.0f, distance = 0.0f;
            closestOnSegment(x, y, x0, y0, x1, y1, ox, oy, distance);
            setMaskCoverage(mask, px, py, segmentCoverage(px, py, ox, oy, distance, radius, tool));
        }
    }
}

struct Span {
    int y;
    int left;
    int right;
};

inline bool colorMatches(uint32_t pixel, uint32_t target, uint32_t fill, int tolerance) {
    if (pixel == fill) return false;
    const int da = std::abs(static_cast<int>(alphaOf(pixel)) - static_cast<int>(alphaOf(target)));
    const int dr = std::abs(static_cast<int>(redOf(pixel)) - static_cast<int>(redOf(target)));
    const int dg = std::abs(static_cast<int>(greenOf(pixel)) - static_cast<int>(greenOf(target)));
    const int db = std::abs(static_cast<int>(blueOf(pixel)) - static_cast<int>(blueOf(target)));
    return da <= tolerance && dr <= tolerance && dg <= tolerance && db <= tolerance;
}

}  // namespace

uint32_t argbToNative(uint32_t color) {
    const uint32_t a = (color >> 24) & 0xffu;
    const uint32_t r = (color >> 16) & 0xffu;
    const uint32_t g = (color >> 8) & 0xffu;
    const uint32_t b = color & 0xffu;
    if (a == 0) return 0;
    return makeNative(a, scale255(r, a), scale255(g, a), scale255(b, a));
}

uint32_t nativeToArgb(uint32_t pixel) {
    const uint32_t a = alphaOf(pixel);
    if (a == 0) return 0;
    uint32_t r = redOf(pixel);
    uint32_t g = greenOf(pixel);
    uint32_t b = blueOf(pixel);
    if (a < 255) {
        r = std::min(255u, (r * 255u + a / 2) / a);
        g = std::min(255u, (g * 255u + a / 2) / a);
        b = std::min(255u, (b * 255u + a / 2) / a);
    }
    return (a << 24) | (r << 16) | (g << 8) | b;
}

uint32_t blendNative(uint32_t destination, uint32_t source, int opacity) {
    const uint32_t opacityByte = static_cast<uint32_t>(std::max(0, std::min(255, opacity)));
    if (opacityByte == 0 || source == 0) return destination;
    const uint32_t sa = scale255(alphaOf(source), opacityByte);
    if (sa == 0) return destination;
    if (sa == 255) return source;
    const uint32_t sr = scale255(redOf(source), opacityByte);
    const uint32_t sg = scale255(greenOf(source), opacityByte);
    const uint32_t sb = scale255(blueOf(source), opacityByte);
    const uint32_t da = alphaOf(destination);
    const uint32_t inverse = 255 - sa;
    const uint32_t outA = sa + scale255(da, inverse);
    if (outA == 0) return 0;
    const uint32_t outR = std::min(outA, sr + scale255(redOf(destination), inverse));
    const uint32_t outG = std::min(outA, sg + scale255(greenOf(destination), inverse));
    const uint32_t outB = std::min(outA, sb + scale255(blueOf(destination), inverse));
    return makeNative(outA, outR, outG, outB);
}

uint32_t eraseNative(uint32_t destination, int alpha) {
    const uint32_t keep = static_cast<uint32_t>(255 - std::max(0, std::min(255, alpha)));
    return scalePixel255(destination, keep);
}

void clearImage(Image& image) {
    if (!validImage(image)) return;
    for (int y = 0; y < image.height; ++y) {
        std::fill(image.pixels + static_cast<size_t>(y) * image.stridePixels,
                  image.pixels + static_cast<size_t>(y) * image.stridePixels + image.width, 0u);
    }
}

void clearImage(AlphaImage& image) {
    if (!validAlphaImage(image)) return;
    for (int y = 0; y < image.height; ++y) {
        std::fill(image.pixels + static_cast<size_t>(y) * image.stride,
                  image.pixels + static_cast<size_t>(y) * image.stride + image.width, 0);
    }
}

template <typename Mask>
void drawMaskSegmentImpl(Mask& mask, float x0, float y0, float x1, float y1,
                         float size, int tool) {
    if (!validMask(mask) || !std::isfinite(x0) || !std::isfinite(y0) ||
        !std::isfinite(x1) || !std::isfinite(y1) || !std::isfinite(size) || size <= 0.0f) return;
    const float radius = std::max(0.5f, size * 0.5f);
    const float padding = brushReach(radius, tool);
    const int left = std::max(0, static_cast<int>(std::floor(std::min(x0, x1) - padding)));
    const int top = std::max(0, static_cast<int>(std::floor(std::min(y0, y1) - padding)));
    const int right = std::min(mask.width - 1,
                               static_cast<int>(std::ceil(std::max(x0, x1) + padding)));
    const int bottom = std::min(mask.height - 1,
                                static_cast<int>(std::ceil(std::max(y0, y1) + padding)));
    if (right < left || bottom < top) return;
    const int64_t boxArea = static_cast<int64_t>(right - left + 1) * (bottom - top + 1);
    const float dx = x1 - x0;
    const float dy = y1 - y0;
    const float length = std::sqrt(dx * dx + dy * dy);
    if (boxArea > 262144 && length > radius * 2.0f) {
        const Rect bounds = {left, top, right, bottom};
        drawLongSegmentExactImpl(mask, x0, y0, x1, y1, size, tool, bounds);
        return;
    }
    for (int y = top; y <= bottom; ++y) {
        for (int x = left; x <= right; ++x) {
            float ox = 0.0f, oy = 0.0f, distance = 0.0f;
            closestOnSegment(x + 0.5f, y + 0.5f, x0, y0, x1, y1, ox, oy, distance);
            setMaskCoverage(mask, x, y, segmentCoverage(x, y, ox, oy, distance, radius, tool));
        }
    }
}

void drawMaskSegment(Image& mask, float x0, float y0, float x1, float y1,
                     float size, int tool) {
    drawMaskSegmentImpl(mask, x0, y0, x1, y1, size, tool);
}

void drawMaskSegment(AlphaImage& mask, float x0, float y0, float x1, float y1,
                     float size, int tool) {
    drawMaskSegmentImpl(mask, x0, y0, x1, y1, size, tool);
}

template <typename Mask>
void drawMaskShapeImpl(Mask& mask, float x0, float y0, float x1, float y1,
                       float size, int shape, bool filled) {
    if (!validMask(mask) || !std::isfinite(x0) || !std::isfinite(y0) ||
        !std::isfinite(x1) || !std::isfinite(y1) || !std::isfinite(size) || size <= 0.0f) return;
    if (shape == TOOL_LINE) {
        drawMaskSegmentImpl(mask, x0, y0, x1, y1, size, TOOL_BRUSH);
        return;
    }
    const float left = std::min(x0, x1);
    const float right = std::max(x0, x1);
    const float top = std::min(y0, y1);
    const float bottom = std::max(y0, y1);
    if (!filled) {
        if (shape == TOOL_RECTANGLE) {
            drawMaskSegmentImpl(mask, left, top, right, top, size, TOOL_BRUSH);
            drawMaskSegmentImpl(mask, right, top, right, bottom, size, TOOL_BRUSH);
            drawMaskSegmentImpl(mask, right, bottom, left, bottom, size, TOOL_BRUSH);
            drawMaskSegmentImpl(mask, left, bottom, left, top, size, TOOL_BRUSH);
        } else if (shape == TOOL_OVAL) {
            const float cx = (left + right) * 0.5f;
            const float cy = (top + bottom) * 0.5f;
            const float rx = std::max(0.5f, (right - left) * 0.5f);
            const float ry = std::max(0.5f, (bottom - top) * 0.5f);
            const int steps = 96;
            float previousX = cx + rx;
            float previousY = cy;
            for (int i = 1; i <= steps; ++i) {
                const float angle = static_cast<float>(i) * 6.28318530718f / steps;
                const float x = cx + std::cos(angle) * rx;
                const float y = cy + std::sin(angle) * ry;
                drawMaskSegmentImpl(mask, previousX, previousY, x, y, size, TOOL_BRUSH);
                previousX = x;
                previousY = y;
            }
        }
        return;
    }

    const int clipLeft = std::max(0, static_cast<int>(std::floor(left)));
    const int clipTop = std::max(0, static_cast<int>(std::floor(top)));
    const int clipRight = std::min(mask.width - 1, static_cast<int>(std::ceil(right)));
    const int clipBottom = std::min(mask.height - 1, static_cast<int>(std::ceil(bottom)));
    if (shape == TOOL_RECTANGLE) {
        for (int y = clipTop; y <= clipBottom; ++y) {
            for (int x = clipLeft; x <= clipRight; ++x) {
                setMaskCoverage(mask, x, y, 255);
            }
        }
    } else if (shape == TOOL_OVAL) {
        const float cx = (left + right) * 0.5f;
        const float cy = (top + bottom) * 0.5f;
        const float rx = std::max(0.5f, (right - left) * 0.5f);
        const float ry = std::max(0.5f, (bottom - top) * 0.5f);
        for (int y = clipTop; y <= clipBottom; ++y) {
            for (int x = clipLeft; x <= clipRight; ++x) {
                const float nx = (x + 0.5f - cx) / rx;
                const float ny = (y + 0.5f - cy) / ry;
                const float d = std::sqrt(nx * nx + ny * ny);
                if (d <= 1.0f) setMaskCoverage(mask, x, y, 255);
            }
        }
    }
}

void drawMaskShape(Image& mask, float x0, float y0, float x1, float y1,
                   float size, int shape, bool filled) {
    drawMaskShapeImpl(mask, x0, y0, x1, y1, size, shape, filled);
}

void drawMaskShape(AlphaImage& mask, float x0, float y0, float x1, float y1,
                   float size, int shape, bool filled) {
    drawMaskShapeImpl(mask, x0, y0, x1, y1, size, shape, filled);
}

template <typename Mask>
bool compositeStrokeImpl(const Image& original, const Mask& mask, Image& target,
                         uint32_t colorArgb, float opacity, int tool, const Rect& area) {
    if (!validImage(original) || !validMask(mask) || !validImage(target) ||
        original.width != target.width || original.height != target.height ||
        mask.width != target.width || mask.height != target.height) return false;
    const Rect clipped = clipRect(target, area);
    const int opacityByte = static_cast<int>(std::max(0.0f, std::min(1.0f, opacity)) * 255.0f + 0.5f);
    const uint32_t source = argbToNative(colorArgb);
    for (int y = clipped.top; y < clipped.bottom; ++y) {
        for (int x = clipped.left; x < clipped.right; ++x) {
            const size_t offset = static_cast<size_t>(y) * target.stridePixels + x;
            const uint32_t base = original.pixels[static_cast<size_t>(y) * original.stridePixels + x];
            uint32_t result = base;
            const int maskAlpha = maskAlphaAt(mask, x, y);
            const int effectiveAlpha = (maskAlpha * opacityByte + 127) / 255;
            if (effectiveAlpha > 0) {
                if (tool == TOOL_ERASER) {
                    result = eraseNative(base, effectiveAlpha);
                } else {
                    result = blendNative(base, scalePixel255(source, effectiveAlpha), 255);
                }
            }
            target.pixels[offset] = result;
        }
    }
    return true;
}

bool compositeStroke(const Image& original, const Image& mask, Image& target,
                     uint32_t colorArgb, float opacity, int tool, const Rect& area) {
    return compositeStrokeImpl(original, mask, target, colorArgb, opacity, tool, area);
}

bool compositeStroke(const Image& original, const AlphaImage& mask, Image& target,
                     uint32_t colorArgb, float opacity, int tool, const Rect& area) {
    return compositeStrokeImpl(original, mask, target, colorArgb, opacity, tool, area);
}

bool fillImage(Image& image, int x, int y, uint32_t colorArgb, int tolerance) {
    if (!validImage(image) || x < 0 || y < 0 || x >= image.width || y >= image.height) return false;
    const uint32_t target = image.pixels[static_cast<size_t>(y) * image.stridePixels + x];
    const uint32_t fill = argbToNative(colorArgb);
    if (target == fill) return true;
    tolerance = std::max(0, std::min(255, tolerance));
    std::vector<Span> stack;
    stack.push_back(Span{y, x, x});
    const int directions[2] = {-1, 1};
    while (!stack.empty()) {
        const Span span = stack.back();
        stack.pop_back();
        int left = span.left;
        int right = span.right;
        while (left > 0 && colorMatches(image.pixels[static_cast<size_t>(span.y) * image.stridePixels + left - 1],
                                        target, fill, tolerance)) --left;
        while (right + 1 < image.width &&
               colorMatches(image.pixels[static_cast<size_t>(span.y) * image.stridePixels + right + 1],
                           target, fill, tolerance)) ++right;
        for (int px = left; px <= right; ++px) {
            image.pixels[static_cast<size_t>(span.y) * image.stridePixels + px] = fill;
        }
        for (int directionIndex = 0; directionIndex < 2; ++directionIndex) {
            const int ny = span.y + directions[directionIndex];
            if (ny < 0 || ny >= image.height) continue;
            bool inRun = false;
            int runStart = 0;
            for (int px = left; px <= right + 1; ++px) {
                const bool matches = px <= right &&
                    colorMatches(image.pixels[static_cast<size_t>(ny) * image.stridePixels + px],
                                 target, fill, tolerance);
                if (matches && !inRun) {
                    runStart = px;
                    inRun = true;
                } else if (!matches && inRun) {
                    stack.push_back(Span{ny, runStart, px - 1});
                    inRun = false;
                }
            }
        }
    }
    return true;
}

namespace {

// Shared compositing loop for full and overlay compositing. Optimizations for
// multi-layer editing:
//   * Empty (alpha 0) source pixels skip blending entirely — most layers are sparse.
//   * A fully opaque source at 100% opacity overwrites the destination directly.
//   * Once every pixel of a row is opaque, lower layers cannot change that row,
//     so the remaining layers skip it completely.
bool compositeLayersImpl(const Image* layers, const int* opacities, int layerCount,
                         Image& output, const Rect& clipped) {
    const int areaWidth = clipped.right - clipped.left;
    const int areaHeight = clipped.bottom - clipped.top;
    // For each row, find the topmost 100%-opaque layer that covers every pixel
    // of that row. Nothing below it can affect the final result, so those
    // layers are skipped entirely for that row.
    std::vector<int> opaqueFrom;
    if (layerCount > 1 && areaWidth > 0 && areaHeight > 0) {
        opaqueFrom.assign(static_cast<size_t>(areaHeight), -1);
        for (int i = 0; i < layerCount; ++i) {
            const Image& layer = layers[i];
            if (!validImage(layer) || layer.width != output.width || layer.height != output.height) return false;
            if (opacities[i] != 255) continue;
            for (int y = clipped.top; y < clipped.bottom; ++y) {
                int& start = opaqueFrom[static_cast<size_t>(y - clipped.top)];
                if (start >= i) continue;
                size_t offset = static_cast<size_t>(y) * layer.stridePixels + clipped.left;
                bool allOpaque = true;
                for (int x = clipped.left; x < clipped.right; ++x, ++offset) {
                    if (alphaOf(layer.pixels[offset]) != 255u) {
                        allOpaque = false;
                        break;
                    }
                }
                if (allOpaque) start = i;
            }
        }
    }
    for (int layerIndex = 0; layerIndex < layerCount; ++layerIndex) {
        const Image& layer = layers[layerIndex];
        if (!validImage(layer) || layer.width != output.width || layer.height != output.height) return false;
        const int opacity = std::max(0, std::min(255, opacities[layerIndex]));
        if (opacity == 0) continue;
        for (int y = clipped.top; y < clipped.bottom; ++y) {
            const int opaqueLayer = opaqueFrom.empty() ? -1 :
                opaqueFrom[static_cast<size_t>(y - clipped.top)];
            if (opaqueLayer > layerIndex) continue;
            size_t outputOffset = static_cast<size_t>(y) * output.stridePixels + clipped.left;
            size_t layerOffset = static_cast<size_t>(y) * layer.stridePixels + clipped.left;
            if (opaqueLayer == layerIndex) {
                std::memcpy(output.pixels + outputOffset, layer.pixels + layerOffset,
                            static_cast<size_t>(areaWidth) * sizeof(uint32_t));
                continue;
            }
            for (int x = clipped.left; x < clipped.right; ++x, ++outputOffset, ++layerOffset) {
                const uint32_t src = layer.pixels[layerOffset];
                if (src == 0) continue;
                if (opacity == 255 && alphaOf(src) == 255u) {
                    output.pixels[outputOffset] = src;
                } else {
                    output.pixels[outputOffset] = blendNative(output.pixels[outputOffset], src, opacity);
                }
            }
        }
    }
    return true;
}

}  // namespace

bool compositeImages(const Image* layers, const int* opacities, int layerCount,
                     Image& output, uint32_t backgroundArgb, const Rect& area) {
    if (!validImage(output) || layerCount < 0 || (layerCount > 0 && layers == nullptr) ||
        (layerCount > 0 && opacities == nullptr)) return false;
    const Rect clipped = clipRect(output, area);
    const uint32_t background = argbToNative(backgroundArgb);
    for (int y = clipped.top; y < clipped.bottom; ++y) {
        std::fill(output.pixels + static_cast<size_t>(y) * output.stridePixels + clipped.left,
                  output.pixels + static_cast<size_t>(y) * output.stridePixels + clipped.right,
                  background);
    }
    return compositeLayersImpl(layers, opacities, layerCount, output, clipped);
}

bool compositeImagesOver(const Image* layers, const int* opacities, int layerCount,
                         Image& output, const Rect& area) {
    if (!validImage(output) || layerCount < 0 || (layerCount > 0 && layers == nullptr) ||
        (layerCount > 0 && opacities == nullptr)) return false;
    return compositeLayersImpl(layers, opacities, layerCount, output, clipRect(output, area));
}

uint32_t imagePixel(const Image& image, int x, int y) {
    if (!validImage(image) || x < 0 || y < 0 || x >= image.width || y >= image.height) return 0;
    return nativeToArgb(image.pixels[static_cast<size_t>(y) * image.stridePixels + x]);
}

}  // namespace ibis
