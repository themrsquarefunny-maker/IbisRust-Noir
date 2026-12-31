#include <assert.h>
#include <algorithm>
#include <math.h>
#include <queue>
#include <random>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <vector>

#include "../app/src/main/cpp/raster.h"

using ibis::Image;

static Image imageOf(std::vector<uint32_t>& storage, int width, int height) {
    Image image;
    image.pixels = storage.data();
    image.width = width;
    image.height = height;
    image.stridePixels = width;
    return image;
}

static int alpha(uint32_t argb) {
    return static_cast<int>((argb >> 24) & 0xff);
}

static void testColorLayout() {
    assert(ibis::argbToNative(0xffff0000u) == 0xff0000ffu);  // bytes R,G,B,A
    assert(ibis::argbToNative(0xff00ff00u) == 0xff00ff00u);
    assert(ibis::argbToNative(0xff0000ffu) == 0xffff0000u);
    assert(ibis::nativeToArgb(ibis::argbToNative(0xffff0000u)) == 0xffff0000u);
    assert(ibis::nativeToArgb(ibis::argbToNative(0x80ff0000u)) == 0x80ff0000u);
    assert(ibis::nativeToArgb(0) == 0);
}

static void testMaskDoesNotAccumulate() {
    std::vector<uint32_t> storage(32 * 32, 0);
    Image mask = imageOf(storage, 32, 32);
    ibis::drawMaskSegment(mask, 4, 16, 28, 16, 4, ibis::TOOL_BRUSH);
    const uint32_t center = storage[16 * 32 + 16];
    assert(((center >> 24) & 0xff) == 255);
    ibis::drawMaskSegment(mask, 4, 16, 28, 16, 4, ibis::TOOL_BRUSH);
    assert(storage[16 * 32 + 16] == center);
    assert(((storage[0] >> 24) & 0xff) == 0);
}

static void testStrokeOpacityAndEraser() {
    std::vector<uint32_t> originalStorage(16 * 16, 0);
    std::vector<uint32_t> maskStorage(16 * 16, 0);
    std::vector<uint32_t> targetStorage(16 * 16, 0);
    Image original = imageOf(originalStorage, 16, 16);
    Image mask = imageOf(maskStorage, 16, 16);
    Image target = imageOf(targetStorage, 16, 16);
    ibis::drawMaskSegment(mask, 2, 8, 14, 8, 4, ibis::TOOL_BRUSH);
    ibis::Rect all = {0, 0, 16, 16};
    assert(ibis::compositeStroke(original, mask, target, 0xffff0000u, 0.5f,
                                 ibis::TOOL_BRUSH, all));
    const uint32_t first = targetStorage[8 * 16 + 8];
    assert(alpha(ibis::nativeToArgb(first)) >= 126 && alpha(ibis::nativeToArgb(first)) <= 130);
    assert(ibis::compositeStroke(original, mask, target, 0xffff0000u, 0.5f,
                                 ibis::TOOL_BRUSH, all));
    assert(targetStorage[8 * 16 + 8] == first);  // recompositing is idempotent

    std::fill(originalStorage.begin(), originalStorage.end(), ibis::argbToNative(0xff0000ffu));
    std::copy(originalStorage.begin(), originalStorage.end(), targetStorage.begin());
    assert(ibis::compositeStroke(original, mask, target, 0, 1.0f,
                                 ibis::TOOL_ERASER, all));
    assert(alpha(ibis::nativeToArgb(targetStorage[8 * 16 + 8])) == 0);
    assert(targetStorage[0] == originalStorage[0]);
}

static void testAlphaMask() {
    std::vector<uint8_t> maskStorage(16 * 16, 0);
    std::vector<uint32_t> originalStorage(16 * 16, 0);
    std::vector<uint32_t> targetStorage(16 * 16, 0);
    ibis::AlphaImage mask;
    mask.pixels = maskStorage.data();
    mask.width = 16;
    mask.height = 16;
    mask.stride = 16;
    Image original = imageOf(originalStorage, 16, 16);
    Image target = imageOf(targetStorage, 16, 16);
    ibis::drawMaskSegment(mask, 2, 8, 14, 8, 4, ibis::TOOL_PENCIL);
    assert(maskStorage[8 * 16 + 8] == 255);
    ibis::drawMaskSegment(mask, 2, 8, 14, 8, 4, ibis::TOOL_PENCIL);
    assert(maskStorage[8 * 16 + 8] == 255);
    ibis::Rect all = {0, 0, 16, 16};
    assert(ibis::compositeStroke(original, mask, target, 0xff00ff00u, 1.0f,
                                 ibis::TOOL_PENCIL, all));
    assert(alpha(ibis::nativeToArgb(targetStorage[8 * 16 + 8])) == 255);
    ibis::clearImage(mask);
    assert(maskStorage[8 * 16 + 8] == 0);
}

static void testLongDiagonalMask() {
    const int side = 768;
    std::vector<uint8_t> storage(side * side, 0);
    ibis::AlphaImage mask;
    mask.pixels = storage.data();
    mask.width = side;
    mask.height = side;
    mask.stride = side;
    ibis::drawMaskSegment(mask, 10, 10, 750, 750, 3, ibis::TOOL_PENCIL);
    for (int i = 0; i <= 100; ++i) {
        const int coordinate = 10 + (740 * i) / 100;
        assert(storage[coordinate * side + coordinate] > 0);
    }
    assert(storage[0] == 0);
}

static float referenceDistance(float px, float py, float x0, float y0, float x1, float y1) {
    const float dx = x1 - x0;
    const float dy = y1 - y0;
    const float lengthSquared = dx * dx + dy * dy;
    if (lengthSquared <= 0.0001f) {
        const float ox = px - x0;
        const float oy = py - y0;
        return sqrt(ox * ox + oy * oy);
    }
    float t = ((px - x0) * dx + (py - y0) * dy) / lengthSquared;
    t = std::max(0.0f, std::min(1.0f, t));
    const float ox = px - (x0 + t * dx);
    const float oy = py - (y0 + t * dy);
    return sqrt(ox * ox + oy * oy);
}

static int referenceCoverage(float distance, float radius, int tool) {
    if (tool == ibis::TOOL_PENCIL) return distance <= radius ? 255 : 0;
    const float softness = tool == ibis::TOOL_BRUSH || tool == ibis::TOOL_ERASER ? 1.25f : 0.75f;
    const float value = (radius + softness * 0.5f - distance) * (255.0f / softness);
    return static_cast<int>(std::max(0.0f, std::min(255.0f, value)));
}

// Independent implementation of the original bounding-box rasterizer. The optimized
// path must produce identical bytes, including antialiased edges and round caps.
static void referenceSegment(std::vector<uint8_t>& storage, int side, float x0, float y0,
                             float x1, float y1, float size, int tool) {
    const float radius = std::max(0.5f, size * 0.5f);
    const float padding = radius + 2.0f;
    const int left = std::max(0, static_cast<int>(floor(std::min(x0, x1) - padding)));
    const int top = std::max(0, static_cast<int>(floor(std::min(y0, y1) - padding)));
    const int right = std::min(side - 1, static_cast<int>(ceil(std::max(x0, x1) + padding)));
    const int bottom = std::min(side - 1, static_cast<int>(ceil(std::max(y0, y1) + padding)));
    for (int y = top; y <= bottom; ++y) {
        for (int x = left; x <= right; ++x) {
            const int coverage = referenceCoverage(
                referenceDistance(x + 0.5f, y + 0.5f, x0, y0, x1, y1), radius, tool);
            if (coverage <= 0) continue;
            uint8_t& pixel = storage[y * side + x];
            pixel = static_cast<uint8_t>(std::max(static_cast<int>(pixel), std::min(255, coverage)));
        }
    }
}

static void testLongSegmentEquivalence() {
    const int side = 768;
    const float cases[][6] = {
        {10, 10, 750, 750, 3, ibis::TOOL_BRUSH},
        {10, 750, 750, 10, 5, ibis::TOOL_PENCIL},
        {20, 100, 740, 500, 4, ibis::TOOL_BRUSH},
        {100, 20, 500, 740, 4, ibis::TOOL_ERASER},
        {750, 750, 10, 10, 3, ibis::TOOL_BRUSH},
        {-100, 100, 800, 700, 8, ibis::TOOL_PENCIL}
    };
    for (const auto& test : cases) {
        std::vector<uint8_t> actual(side * side, 0);
        std::vector<uint8_t> expected(side * side, 0);
        ibis::AlphaImage mask;
        mask.pixels = actual.data();
        mask.width = side;
        mask.height = side;
        mask.stride = side;
        ibis::drawMaskSegment(mask, test[0], test[1], test[2], test[3], test[4],
                              static_cast<int>(test[5]));
        referenceSegment(expected, side, test[0], test[1], test[2], test[3], test[4],
                         static_cast<int>(test[5]));
        assert(actual == expected);
    }
}

static void testConnectedFill() {
    std::vector<uint32_t> storage(5 * 5);
    const uint32_t red = ibis::argbToNative(0xffff0000u);
    const uint32_t blue = ibis::argbToNative(0xff0000ffu);
    for (int y = 0; y < 5; ++y) {
        for (int x = 0; x < 5; ++x) storage[y * 5 + x] = x < 2 ? red : blue;
    }
    Image image = imageOf(storage, 5, 5);
    assert(ibis::fillImage(image, 0, 0, 0xff00ff00u, 0));
    for (int y = 0; y < 5; ++y) {
        assert(storage[y * 5] == ibis::argbToNative(0xff00ff00u));
        assert(storage[y * 5 + 1] == ibis::argbToNative(0xff00ff00u));
        assert(storage[y * 5 + 2] == blue);
    }
}

static void testRandomizedFill() {
    std::mt19937 random(12345);
    const uint32_t red = ibis::argbToNative(0xffff0000u);
    const uint32_t blue = ibis::argbToNative(0xff0000ffu);
    const uint32_t green = ibis::argbToNative(0xff00ff00u);
    for (int test = 0; test < 250; ++test) {
        const int width = 1 + static_cast<int>(random() % 20);
        const int height = 1 + static_cast<int>(random() % 20);
        std::vector<uint32_t> pixels(width * height);
        for (uint32_t& pixel : pixels) pixel = (random() % 2) ? red : blue;
        const std::vector<uint32_t> original = pixels;
        Image image = imageOf(pixels, width, height);
        const int seedX = static_cast<int>(random() % width);
        const int seedY = static_cast<int>(random() % height);
        assert(ibis::fillImage(image, seedX, seedY, 0xff00ff00u, 0));

        std::vector<bool> visited(width * height, false);
        std::queue<std::pair<int, int> > pending;
        const uint32_t target = original[seedY * width + seedX];
        visited[seedY * width + seedX] = true;
        pending.push(std::make_pair(seedX, seedY));
        const int dx[4] = {1, -1, 0, 0};
        const int dy[4] = {0, 0, 1, -1};
        while (!pending.empty()) {
            const std::pair<int, int> current = pending.front();
            pending.pop();
            for (int direction = 0; direction < 4; ++direction) {
                const int x = current.first + dx[direction];
                const int y = current.second + dy[direction];
                if (x < 0 || y < 0 || x >= width || y >= height) continue;
                const int at = y * width + x;
                if (!visited[at] && original[at] == target) {
                    visited[at] = true;
                    pending.push(std::make_pair(x, y));
                }
            }
        }
        for (int y = 0; y < height; ++y) {
            for (int x = 0; x < width; ++x) {
                const int at = y * width + x;
                const uint32_t expected = visited[at] ? green : original[at];
                assert(pixels[at] == expected);
            }
        }
    }
}

static void testCompositeAndClipping() {
    std::vector<uint32_t> outputStorage(8 * 8, 0);
    std::vector<uint32_t> redStorage(8 * 8, ibis::argbToNative(0xffff0000u));
    std::vector<uint32_t> blueStorage(8 * 8, ibis::argbToNative(0xff0000ffu));
    Image output = imageOf(outputStorage, 8, 8);
    Image red = imageOf(redStorage, 8, 8);
    Image blue = imageOf(blueStorage, 8, 8);
    ibis::Image layers[2] = {red, blue};
    int opacities[2] = {255, 128};
    ibis::Rect all = {0, 0, 8, 8};
    assert(ibis::compositeImages(layers, opacities, 2, output, 0xff00ff00u, all));
    const uint32_t result = ibis::nativeToArgb(outputStorage[0]);
    assert(alpha(result) == 255);
    assert(((result >> 16) & 0xff) > 0);
    assert((result & 0xff) > ((result >> 16) & 0xff));

    ibis::Rect outside = {-100, -100, -50, -50};
    assert(ibis::compositeImages(layers, opacities, 2, output, 0, outside));
    ibis::drawMaskShape(output, -20, -20, -10, -10, 2, ibis::TOOL_RECTANGLE, true);
    assert(ibis::imagePixel(output, -1, 0) == 0);
}

static uint32_t maskAlphaAt(const std::vector<uint32_t>& storage, int x, int y, int width) {
    return (storage[y * width + x] >> 24) & 0xffu;
}

static void testBrushPresets() {
    const int tools[] = {
        ibis::TOOL_BRUSH, ibis::TOOL_PENCIL, ibis::TOOL_MARKER,
        ibis::TOOL_AIRBRUSH, ibis::TOOL_CALLIGRAPHY, ibis::TOOL_CHARCOAL
    };
    const int size = 40;
    for (int tool : tools) {
        std::vector<uint32_t> storage(size * size, 0);
        Image mask = imageOf(storage, size, size);
        ibis::drawMaskSegment(mask, 20, 20, 20, 20, 20, tool);
        assert(maskAlphaAt(storage, 20, 20, size) > 0);
        assert(maskAlphaAt(storage, 0, 0, size) == 0);
    }

    // Marker has angled flat edges (a chisel/diamond profile): it reaches
    // farther along the horizontal axis than a round tip of the same size.
    std::vector<uint32_t> markerStorage(size * size, 0);
    std::vector<uint32_t> roundStorage(size * size, 0);
    Image markerMask = imageOf(markerStorage, size, size);
    Image roundMask = imageOf(roundStorage, size, size);
    ibis::drawMaskSegment(markerMask, 20, 20, 20, 20, 20, ibis::TOOL_MARKER);
    ibis::drawMaskSegment(roundMask, 20, 20, 20, 20, 20, ibis::TOOL_BRUSH);
    assert(maskAlphaAt(markerStorage, 30, 20, size) > maskAlphaAt(roundStorage, 30, 20, size));
    assert(maskAlphaAt(roundStorage, 25, 20, size) > 0);

    // Calligraphy is anisotropic: along the 45-degree nib it reaches farther
    // than across it.
    std::vector<uint32_t> calligraphyStorage(size * size, 0);
    Image calligraphyMask = imageOf(calligraphyStorage, size, size);
    ibis::drawMaskSegment(calligraphyMask, 20, 20, 20, 20, 20, ibis::TOOL_CALLIGRAPHY);
    assert(maskAlphaAt(calligraphyStorage, 26, 26, size) > 0);
    assert(maskAlphaAt(calligraphyStorage, 25, 15, size) == 0);

    // Airbrush falls off smoothly from the center, softer than the round brush.
    std::vector<uint32_t> airbrushStorage(size * size, 0);
    Image airbrushMask = imageOf(airbrushStorage, size, size);
    ibis::drawMaskSegment(airbrushMask, 20, 20, 20, 20, 20, ibis::TOOL_AIRBRUSH);
    assert(maskAlphaAt(airbrushStorage, 20, 20, size) > maskAlphaAt(airbrushStorage, 25, 20, size));
    assert(maskAlphaAt(airbrushStorage, 25, 20, size) > maskAlphaAt(airbrushStorage, 30, 20, size));
    assert(maskAlphaAt(airbrushStorage, 25, 20, size) < maskAlphaAt(roundStorage, 25, 20, size));

    // Charcoal grain is deterministic and varies inside the tip.
    std::vector<uint32_t> charcoalA(size * size, 0);
    std::vector<uint32_t> charcoalB(size * size, 0);
    Image charcoalMaskA = imageOf(charcoalA, size, size);
    Image charcoalMaskB = imageOf(charcoalB, size, size);
    ibis::drawMaskSegment(charcoalMaskA, 20, 20, 20, 20, 20, ibis::TOOL_CHARCOAL);
    ibis::drawMaskSegment(charcoalMaskB, 20, 20, 20, 20, 20, ibis::TOOL_CHARCOAL);
    assert(charcoalA == charcoalB);
    int minGrain = 255, maxGrain = 0;
    for (int y = 16; y <= 24; ++y) {
        for (int x = 16; x <= 24; ++x) {
            const uint32_t a = maskAlphaAt(charcoalA, x, y, size);
            minGrain = std::min(minGrain, static_cast<int>(a));
            maxGrain = std::max(maxGrain, static_cast<int>(a));
        }
    }
    assert(maxGrain > minGrain);

    // The optimized long-segment path must match the ordinary rasterizer for
    // the new brush styles as well.
    const int longTools[] = {ibis::TOOL_MARKER, ibis::TOOL_AIRBRUSH,
                             ibis::TOOL_CALLIGRAPHY, ibis::TOOL_CHARCOAL};
    for (int tool : longTools) {
        std::vector<uint32_t> shortStorage(64 * 64, 0);
        std::vector<uint32_t> longStorage(64 * 64, 0);
        Image shortMask = imageOf(shortStorage, 64, 64);
        Image longMask = imageOf(longStorage, 64, 64);
        ibis::drawMaskSegment(shortMask, 4, 32, 40, 32, 12, tool);
        ibis::drawMaskSegment(longMask, 4, 32, 40, 32, 12, tool);
        assert(shortStorage == longStorage);
    }
}

static void testCompositeOverAndOpaqueSkip() {
    const int size = 16;
    std::vector<uint32_t> red(size * size, ibis::argbToNative(0xffff0000u));
    std::vector<uint32_t> blue(size * size, ibis::argbToNative(0x800000ffu));
    std::vector<uint32_t> green(size * size, ibis::argbToNative(0xff00ff00u));
    std::vector<uint32_t> sparse(size * size, 0);
    sparse[3 * size + 4] = ibis::argbToNative(0x40ff00ffu);

    ibis::Image layers[4] = {
        imageOf(red, size, size), imageOf(blue, size, size),
        imageOf(green, size, size), imageOf(sparse, size, size)
    };
    int opacities[4] = {255, 128, 255, 255};
    ibis::Rect all = {0, 0, size, size};

    // Reference: naive sequential blend over a filled background.
    const uint32_t background = ibis::argbToNative(0xff101010u);
    std::vector<uint32_t> reference(size * size, background);
    for (int i = 0; i < 4; ++i) {
        for (int p = 0; p < size * size; ++p) {
            reference[p] = ibis::blendNative(reference[p], layers[i].pixels[p], opacities[i]);
        }
    }

    std::vector<uint32_t> direct(size * size, 0);
    Image directImage = imageOf(direct, size, size);
    assert(ibis::compositeImages(layers, opacities, 4, directImage, 0xff101010u, all));
    assert(direct == reference);

    // compositeImagesOver must match when the output already holds the background.
    std::vector<uint32_t> over(size * size, background);
    Image overImage = imageOf(over, size, size);
    assert(ibis::compositeImagesOver(layers, opacities, 4, overImage, all));
    assert(over == reference);

    // Randomized equivalence across sparse/dense layers, opacities, areas.
    std::mt19937 rng(4242);
    for (int trial = 0; trial < 24; ++trial) {
        std::vector<uint32_t> randomLayers[4];
        ibis::Image randomImages[4];
        int randomOps[4];
        const uint32_t trialBg = ibis::argbToNative(0xff202020u);
        std::vector<uint32_t> expected(size * size, trialBg);
        for (int i = 0; i < 4; ++i) {
            randomLayers[i].resize(size * size, 0);
            const int density = (rng() % 5) + 1;  // 1 = sparse, 5 = dense/opaque
            for (uint32_t& pixel : randomLayers[i]) {
                if (static_cast<int>(rng() % 5) < density) {
                    const uint32_t a = density == 5 ? 255u : (rng() % 256);
                    pixel = ibis::argbToNative((a << 24) | (rng() & 0xffffffu));
                }
            }
            randomImages[i] = imageOf(randomLayers[i], size, size);
            randomOps[i] = (density == 5) ? 255 : static_cast<int>(rng() % 256);
            for (int p = 0; p < size * size; ++p) {
                expected[p] = ibis::blendNative(expected[p], randomLayers[i][p], randomOps[i]);
            }
        }
        const int left = static_cast<int>(rng() % (size - 4));
        const int top = static_cast<int>(rng() % (size - 4));
        ibis::Rect area = {left, top, left + 4 + static_cast<int>(rng() % 4),
                           top + 4 + static_cast<int>(rng() % 4)};
        std::vector<uint32_t> actual(size * size, 0xdeadbeefu);
        Image actualImage = imageOf(actual, size, size);
        assert(ibis::compositeImages(randomImages, randomOps, 4, actualImage, trialBg, area));
        for (int y = 0; y < size; ++y) {
            for (int x = 0; x < size; ++x) {
                const int p = y * size + x;
                const bool inside = x >= area.left && x < area.right && y >= area.top && y < area.bottom;
                assert(actual[p] == (inside ? expected[p] : 0xdeadbeefu));
            }
        }
    }

    // Dirty-area compositing must leave pixels outside the area untouched.
    ibis::Rect partial = {2, 2, 6, 6};
    std::vector<uint32_t> partialStorage(size * size, 0xdeadbeefu);
    Image partialImage = imageOf(partialStorage, size, size);
    assert(ibis::compositeImages(layers, opacities, 4, partialImage, 0xff101010u, partial));
    for (int y = 0; y < size; ++y) {
        for (int x = 0; x < size; ++x) {
            const int p = y * size + x;
            if (x >= 2 && x < 6 && y >= 2 && y < 6) assert(partialStorage[p] == reference[p]);
            else assert(partialStorage[p] == 0xdeadbeefu);
        }
    }
}

int main() {
    testColorLayout();
    testMaskDoesNotAccumulate();
    testStrokeOpacityAndEraser();
    testAlphaMask();
    testLongDiagonalMask();
    testLongSegmentEquivalence();
    testConnectedFill();
    testBrushPresets();
    testCompositeOverAndOpaqueSkip();
    testRandomizedFill();
    testCompositeAndClipping();
    puts("raster tests: PASS");
    return 0;
}
