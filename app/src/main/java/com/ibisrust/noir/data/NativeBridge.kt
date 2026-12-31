package com.ibisrust.noir.data

import android.graphics.Bitmap

/** JNI entry points for the C++ raster engine. */
object NativeBridge {
    val isLoaded: Boolean = try {
        System.loadLibrary("ibisrust")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: SecurityException) {
        false
    }

    external fun clear(bitmap: Bitmap): Boolean
    external fun drawMaskSegment(
        mask: Bitmap,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        size: Float,
        tool: Int
    ): Boolean
    external fun drawMaskShape(
        mask: Bitmap,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        size: Float,
        shape: Int,
        filled: Boolean
    ): Boolean
    external fun compositeStroke(
        original: Bitmap,
        mask: Bitmap,
        target: Bitmap,
        color: Int,
        opacity: Float,
        tool: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Boolean
    external fun fill(target: Bitmap, x: Int, y: Int, color: Int, tolerance: Int): Boolean
    external fun composite(
        layers: Array<Bitmap>,
        opacities: IntArray,
        output: Bitmap,
        background: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Boolean
    /** Composites layers over existing output pixels without clearing to a background. */
    external fun compositeOver(
        layers: Array<Bitmap>,
        opacities: IntArray,
        output: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Boolean
    external fun pixel(bitmap: Bitmap, x: Int, y: Int): Int
}
