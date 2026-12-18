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

int main() {
    testColorLayout();
    testMaskDoesNotAccumulate();
    testStrokeOpacityAndEraser();
    testAlphaMask();
    testLongDiagonalMask();
    testLongSegmentEquivalence();
    testConnectedFill();
    testRandomizedFill();
    testCompositeAndClipping();
    puts("raster tests: PASS");
    return 0;
}
