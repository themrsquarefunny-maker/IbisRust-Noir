package com.ibisrust.noir.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import com.ibisrust.noir.model.EditorState

/** Native dirty-rectangle renderer with a framework renderer for unsupported devices. */
object CanvasRenderer {
    private const val TAG = "IbisRustRenderer"

    private class RenderCache {
        var state: EditorState? = null
        var bitmaps: Array<Bitmap> = emptyArray()
        var opacities = IntArray(0)
    }

    // A stroke keeps the same working state while its mask changes. Thread-local
    // caches avoid both per-frame arrays and cross-thread cache corruption.
    private val caches = object : ThreadLocal<RenderCache>() {
        override fun initialValue(): RenderCache = RenderCache()
    }

    fun render(state: EditorState, transparent: Boolean = false): Bitmap? {
        val output = try {
            Bitmap.createBitmap(state.width, state.height, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }
        if (!renderInto(state, output, if (transparent) Color.TRANSPARENT else state.backgroundColor)) {
            output.recycle()
            return null
        }
        return output
    }

    fun renderInto(
        state: EditorState,
        output: Bitmap,
        background: Int,
        area: android.graphics.Rect = android.graphics.Rect(0, 0, state.width, state.height)
    ): Boolean {
        if (output.width != state.width || output.height != state.height || output.isRecycled) return false
        val cache = caches.get() ?: RenderCache().also { caches.set(it) }
        if (cache.state !== state) {
            val visible = state.layers.filter { it.visible && it.opacity > 0 }
            cache.bitmaps = visible.map { it.bitmap }.toTypedArray()
            cache.opacities = IntArray(visible.size) { visible[it].opacity }
            cache.state = state
        }
        if (NativeBridge.isLoaded) {
            try {
                if (NativeBridge.composite(
                        cache.bitmaps, cache.opacities, output, background,
                        area.left, area.top, area.right, area.bottom
                    )
                ) return true
            } catch (error: UnsatisfiedLinkError) {
                Log.w(TAG, "Native renderer unavailable; using framework renderer", error)
            } catch (error: RuntimeException) {
                Log.w(TAG, "Native composition failed; using framework renderer", error)
            }
        }
        return renderWithFramework(state, output, background)
    }

    private fun renderWithFramework(state: EditorState, output: Bitmap, background: Int): Boolean {
        return try {
            output.eraseColor(background)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (layer in state.layers) {
                if (!layer.visible || layer.opacity <= 0) continue
                paint.alpha = layer.opacity
                canvas.drawBitmap(layer.bitmap, 0f, 0f, paint)
            }
            true
        } catch (error: RuntimeException) {
            Log.e(TAG, "Framework composition failed", error)
            false
        }
    }

    fun thumbnail(state: EditorState, maxSize: Int = 256): Bitmap? {
        val full = render(state) ?: return null
        try {
            val scale = minOf(1f, maxSize.toFloat() / maxOf(state.width, state.height))
            if (scale >= 1f) return full
            val width = maxOf(1, (state.width * scale).toInt())
            val height = maxOf(1, (state.height * scale).toInt())
            val thumbnail = Bitmap.createScaledBitmap(full, width, height, true)
            if (thumbnail !== full && !full.isRecycled) full.recycle()
            return thumbnail
        } catch (_: OutOfMemoryError) {
            if (!full.isRecycled) full.recycle()
            return null
        } catch (_: RuntimeException) {
            if (!full.isRecycled) full.recycle()
            return null
        } finally {
            clearCache()
        }
    }

    fun clearCache() {
        val cache = caches.get() ?: RenderCache().also { caches.set(it) }
        cache.state = null
        cache.bitmaps = emptyArray()
        cache.opacities = IntArray(0)
    }
}
