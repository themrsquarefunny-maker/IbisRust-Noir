#include <jni.h>
#include <android/bitmap.h>

#include <algorithm>
#include <climits>
#include <cstring>
#include <new>

#include "raster.h"

namespace {

class BitmapLock {
public:
    BitmapLock(JNIEnv* env, jobject bitmap) : env_(env), bitmap_(bitmap), pixels_(nullptr) {}
    ~BitmapLock() {
        if (pixels_ != nullptr) AndroidBitmap_unlockPixels(env_, bitmap_);
    }

    bool lock(ibis::Image& image) {
        AndroidBitmapInfo info;
        if (AndroidBitmap_getInfo(env_, bitmap_, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return false;
        if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0 || info.height == 0 ||
            info.width > static_cast<uint32_t>(INT_MAX) || info.height > static_cast<uint32_t>(INT_MAX) ||
            info.stride % 4 != 0 || info.stride / 4 < info.width) return false;
        if (AndroidBitmap_lockPixels(env_, bitmap_, &pixels_) != ANDROID_BITMAP_RESULT_SUCCESS) {
            pixels_ = nullptr;
            return false;
        }
        image.pixels = static_cast<uint32_t*>(pixels_);
        image.width = static_cast<int>(info.width);
        image.height = static_cast<int>(info.height);
        image.stridePixels = static_cast<int>(info.stride / 4);
        return true;
    }

    bool lockAlpha(ibis::AlphaImage& image) {
        AndroidBitmapInfo info;
        if (AndroidBitmap_getInfo(env_, bitmap_, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return false;
        if (info.format != ANDROID_BITMAP_FORMAT_A_8 || info.width == 0 || info.height == 0 ||
            info.width > static_cast<uint32_t>(INT_MAX) || info.height > static_cast<uint32_t>(INT_MAX) ||
            info.stride < info.width) return false;
        if (AndroidBitmap_lockPixels(env_, bitmap_, &pixels_) != ANDROID_BITMAP_RESULT_SUCCESS) {
            pixels_ = nullptr;
            return false;
        }
        image.pixels = static_cast<uint8_t*>(pixels_);
        image.width = static_cast<int>(info.width);
        image.height = static_cast<int>(info.height);
        image.stride = static_cast<int>(info.stride);
        return true;
    }

private:
    JNIEnv* env_;
    jobject bitmap_;
    void* pixels_;

    BitmapLock(const BitmapLock&);
    BitmapLock& operator=(const BitmapLock&);
};

inline uint32_t colorValue(jint color) {
    return static_cast<uint32_t>(color);
}

inline ibis::Rect rectValue(jint left, jint top, jint right, jint bottom) {
    ibis::Rect result;
    result.left = left;
    result.top = top;
    result.right = right;
    result.bottom = bottom;
    return result;
}

inline jboolean booleanResult(bool value) {
    return value ? JNI_TRUE : JNI_FALSE;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ibisrust_noir_data_NativeBridge_clear(JNIEnv* env, jobject, jobject bitmap) {
    if (bitmap == nullptr) return JNI_FALSE;
    BitmapLock alphaLock(env, bitmap);
    ibis::AlphaImage alphaImage = {};
    if (alphaLock.lockAlpha(alphaImage)) {
        ibis::clearImage(alphaImage);
        return JNI_TRUE;
    }
    BitmapLock colorLock(env, bitmap);
    ibis::Image image = {};
    if (!colorLock.lock(image)) return JNI_FALSE;
    ibis::clearImage(image);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ibisrust_noir_data_NativeBridge_drawMaskSegment(
        JNIEnv* env, jobject, jobject mask, jfloat x0, jfloat y0, jfloat x1, jfloat y1,
        jfloat size, jint tool) {
    if (mask == nullptr) return JNI_FALSE;
    BitmapLock lock(env, mask);
    ibis::AlphaImage image = {};
    if (!lock.lockAlpha(image)) return JNI_FALSE;
    ibis::drawMaskSegment(image, x0, y0, x1, y1, size, tool);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ibisrust_noir_data_NativeBridge_drawMaskShape(
        JNIEnv* env, jobject, jobject mask, jfloat x0, jfloat y0, jfloat x1, jfloat y1,
        jfloat size, jint shape, jboolean filled) {
    if (mask == nullptr) return JNI_FALSE;
    BitmapLock lock(env, mask);
    ibis::AlphaImage image = {};
    if (!lock.lockAlpha(image)) return JNI_FALSE;
    ibis::drawMaskShape(image, x0, y0, x1, y1, size, shape, filled == JNI_TRUE);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ibisrust_noir_data_NativeBridge_compositeStroke(
        JNIEnv* env, jobject, jobject original, jobject mask, jobject target, jint color,
        jfloat opacity, jint tool, jint left, jint top, jint right, jint bottom) {
    if (original == nullptr || mask == nullptr || target == nullptr) return JNI_FALSE;
    BitmapLock originalLock(env, original);
    BitmapLock maskLock(env, mask);
    BitmapLock targetLock(env, target);
    ibis::Image originalImage = {};
    ibis::AlphaImage maskImage = {};
    ibis::Image targetImage = {};
    if (!originalLock.lock(originalImage) || !maskLock.lockAlpha(maskImage) || !targetLock.lock(targetImage)) {
        return JNI_FALSE;
    }
    return booleanResult(ibis::compositeStroke(originalImage, maskImage, targetImage,
                                                colorValue(color), opacity, tool,
                                                rectValue(left, top, right, bottom)));
}

JNIEXPORT jboolean JNICALL
Java_com_ibisrust_noir_data_NativeBridge_fill(
        JNIEnv* env, jobject, jobject target, jint x, jint y, jint color, jint tolerance) {
    if (target == nullptr) return JNI_FALSE;
    BitmapLock lock(env, target);
    ibis::Image image = {};
    if (!lock.lock(image)) return JNI_FALSE;
    try {
        return booleanResult(ibis::fillImage(image, x, y, colorValue(color), tolerance));
    } catch (...) {
        return JNI_FALSE;
    }
}

namespace {

bool compositeLayerArray(JNIEnv* env, jobjectArray layerObjects, jintArray opacityArray,
                         jobject output, jint left, jint top, jint right, jint bottom,
                         bool clear, uint32_t background) {
    if (layerObjects == nullptr || opacityArray == nullptr || output == nullptr) return false;
    const jsize layerCount = env->GetArrayLength(layerObjects);
    // The editor enforces this limit as well. Fixed storage avoids allocations and
    // keeps the number of JNI local references bounded on low-end devices.
    if (layerCount > 32 || env->GetArrayLength(opacityArray) != layerCount) return false;
    jint* opacityValues = env->GetIntArrayElements(opacityArray, nullptr);
    if (opacityValues == nullptr) return false;

    BitmapLock outputLock(env, output);
    ibis::Image outputImage = {};
    if (!outputLock.lock(outputImage)) {
        env->ReleaseIntArrayElements(opacityArray, opacityValues, JNI_ABORT);
        return false;
    }

    BitmapLock* locks[32] = {};
    jobject layerRefs[32] = {};
    ibis::Image images[32];
    bool valid = true;
    for (jsize i = 0; i < layerCount; ++i) {
        jobject layer = env->GetObjectArrayElement(layerObjects, i);
        if (layer == nullptr) {
            valid = false;
            break;
        }
        layerRefs[i] = layer;
        BitmapLock* lock = new (std::nothrow) BitmapLock(env, layer);
        if (lock == nullptr) {
            valid = false;
            break;
        }
        locks[i] = lock;
        if (!lock->lock(images[i]) || images[i].width != outputImage.width ||
            images[i].height != outputImage.height) {
            valid = false;
            break;
        }
    }

    bool result = false;
    if (valid) {
        const ibis::Rect area = rectValue(left, top, right, bottom);
        if (clear) {
            result = ibis::compositeImages(layerCount == 0 ? nullptr : images, opacityValues,
                                           layerCount, outputImage, background, area);
        } else {
            result = ibis::compositeImagesOver(layerCount == 0 ? nullptr : images, opacityValues,
                                               layerCount, outputImage, area);
        }
    }
    for (jsize i = 0; i < layerCount; ++i) {
        if (locks[i] != nullptr) {
            delete locks[i];
            locks[i] = nullptr;
        }
        if (layerRefs[i] != nullptr) {
            env->DeleteLocalRef(layerRefs[i]);
            layerRefs[i] = nullptr;
        }
    }
    env->ReleaseIntArrayElements(opacityArray, opacityValues, JNI_ABORT);
    return result;
}

}  // namespace

JNIEXPORT jboolean JNICALL
Java_com_ibisrust_noir_data_NativeBridge_composite(
        JNIEnv* env, jobject, jobjectArray layerObjects, jintArray opacityArray, jobject output,
        jint background, jint left, jint top, jint right, jint bottom) {
    return booleanResult(compositeLayerArray(env, layerObjects, opacityArray, output,
                                             left, top, right, bottom, true,
                                             colorValue(background)));
}

JNIEXPORT jboolean JNICALL
Java_com_ibisrust_noir_data_NativeBridge_compositeOver(
        JNIEnv* env, jobject, jobjectArray layerObjects, jintArray opacityArray, jobject output,
        jint left, jint top, jint right, jint bottom) {
    return booleanResult(compositeLayerArray(env, layerObjects, opacityArray, output,
                                             left, top, right, bottom, false, 0));
}

JNIEXPORT jint JNICALL
Java_com_ibisrust_noir_data_NativeBridge_pixel(
        JNIEnv* env, jobject, jobject bitmap, jint x, jint y) {
    if (bitmap == nullptr) return 0;
    BitmapLock lock(env, bitmap);
    ibis::Image image = {};
    if (!lock.lock(image)) return 0;
    return static_cast<jint>(ibis::imagePixel(image, x, y));
}

}  // extern "C"
