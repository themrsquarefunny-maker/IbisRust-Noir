#ifndef IBISRUST_RASTER_H
#define IBISRUST_RASTER_H

#include <stdint.h>

namespace ibis {

// AndroidBitmap RGBA_8888 pixels are premultiplied and, on the supported
// little-endian ARM/x86 targets, are accessed as 0xAABBGGRR words.
// Public color arguments and return values use Android's 0xAARRGGBB format.
struct Image {
    uint32_t* pixels;
    int width;
    int height;
    int stridePixels;
};

// Optional compact mask used by the Android editor to keep large strokes cheap.
struct AlphaImage {
    uint8_t* pixels;
    int width;
    int height;
    int stride;
};

struct Rect {
    int left;
    int top;
    int right;   // exclusive
    int bottom;  // exclusive
};

enum Tool {
    TOOL_BRUSH = 0,
    TOOL_PENCIL = 1,
    TOOL_ERASER = 2,
    TOOL_LINE = 3,
    TOOL_RECTANGLE = 4,
    TOOL_OVAL = 5,
    // Brush presets selectable in the Brush tool. They reuse the normal
    // blending path (only TOOL_ERASER erases) and differ in mask coverage.
    TOOL_MARKER = 6,
    TOOL_AIRBRUSH = 7,
    TOOL_CALLIGRAPHY = 8,
    TOOL_CHARCOAL = 9
};

inline bool validImage(const Image& image) {
    return image.pixels != nullptr && image.width > 0 && image.height > 0 &&
           image.stridePixels >= image.width;
}

inline bool validAlphaImage(const AlphaImage& image) {
    return image.pixels != nullptr && image.width > 0 && image.height > 0 &&
           image.stride >= image.width;
}

inline Rect clipRect(const Image& image, const Rect& requested) {
    Rect result = requested;
    if (result.left < 0) result.left = 0;
    if (result.top < 0) result.top = 0;
    if (result.right > image.width) result.right = image.width;
    if (result.bottom > image.height) result.bottom = image.height;
    if (result.left > result.right) result.left = result.right;
    if (result.top > result.bottom) result.top = result.bottom;
    return result;
}

uint32_t argbToNative(uint32_t color);
uint32_t nativeToArgb(uint32_t pixel);
uint32_t blendNative(uint32_t destination, uint32_t source, int opacity);
uint32_t eraseNative(uint32_t destination, int alpha);

void clearImage(Image& image);
void clearImage(AlphaImage& image);
void drawMaskSegment(Image& mask, float x0, float y0, float x1, float y1,
                     float size, int tool);
void drawMaskSegment(AlphaImage& mask, float x0, float y0, float x1, float y1,
                     float size, int tool);
void drawMaskShape(Image& mask, float x0, float y0, float x1, float y1,
                   float size, int shape, bool filled);
void drawMaskShape(AlphaImage& mask, float x0, float y0, float x1, float y1,
                   float size, int shape, bool filled);

bool compositeStroke(const Image& original, const Image& mask, Image& target,
                     uint32_t colorArgb, float opacity, int tool, const Rect& area);
bool compositeStroke(const Image& original, const AlphaImage& mask, Image& target,
                     uint32_t colorArgb, float opacity, int tool, const Rect& area);
bool fillImage(Image& image, int x, int y, uint32_t colorArgb, int tolerance);
bool compositeImages(const Image* layers, const int* opacities, int layerCount,
                     Image& output, uint32_t backgroundArgb, const Rect& area);
// Composites layers over the existing output pixels (no background fill).
// Used with a cached flattened base of the layers below the edited layer.
bool compositeImagesOver(const Image* layers, const int* opacities, int layerCount,
                         Image& output, const Rect& area);
uint32_t imagePixel(const Image& image, int x, int y);

}  // namespace ibis

#endif  // IBISRUST_RASTER_H
