package com.ibisrust.noir.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.ibisrust.noir.model.EditorState

/** Native dirty-rectangle renderer with a framework renderer for unsupported devices. */
object CanvasRenderer {
    private const val TAG = "IbisRustRenderer"

    private class VisibleLayer(val bitmap: Bitmap, val opacity: Int, val index: Int)

    private class RenderCache {
        var state: EditorState? = null
        var layers: List<VisibleLayer> = emptyList()

        // Flattened composite of the unchanged layers below the selected layer.
        // While drawing on a layer, its bitmap is replaced on every frame, but
        // the layers underneath stay shared by reference with previous states,
        // so this base can be reused instead of re-blending all layers per move.
        var prefixBitmap: Bitmap? = null
        var prefixBitmaps: Array<Bitmap> = emptyArray()
        var prefixOpacities = IntArray(0)
        var prefixCount = 0
        var prefixBackground = 0
        var prefixWidth = 0
        var prefixHeight = 0
        var prefixArgs: Array<Bitmap> = emptyArray()
        val opaqueArg = intArrayOf(255)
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
        area: Rect = Rect(0, 0, state.width, state.height)
    ): Boolean {
        if (output.width != state.width || output.height != state.height || output.isRecycled) return false
        val cache = caches.get() ?: RenderCache().also { caches.set(it) }
        if (cache.state !== state) {
            cache.layers = state.layers.mapIndexedNotNull { index, layer ->
                if (layer.visible && layer.opacity > 0) VisibleLayer(layer.bitmap, layer.opacity, index) else null
            }
            cache.state = state
        }
        val fullArea = area.left <= 0 && area.top <= 0 &&
            area.right >= state.width && area.bottom >= state.height
        // Full-canvas renders happen once per commit/export; the prefix cache pays
        // off on repeated dirty-rectangle frames during a stroke.
        if (fullArea) {
            return compositeAll(cache.layers, output, background, area)
        }

        val prefixCount = cache.layers.count { it.index < state.selectedLayer }
        if (!ensurePrefix(cache, state, background, prefixCount)) {
            return compositeAll(cache.layers, output, background, area)
        }

        // Copy only the dirty area from the cached base, then blend the layers
        // above it (usually just the single layer being edited).
        val prefix = cache.prefixBitmap ?: return compositeAll(cache.layers, output, background, area)
        if (!nativeComposite(cache.prefixArgs, cache.opaqueArg, output, Color.TRANSPARENT, area)) {
            val canvas = Canvas(output)
            canvas.save()
            canvas.clipRect(area)
            canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            canvas.drawBitmap(prefix, area, area, null)
            canvas.restore()
        }
        if (prefixCount >= cache.layers.size) return true
        val remaining = cache.layers.subList(prefixCount, cache.layers.size)
        return compositeRange(remaining, output, background, area, clear = false)
    }

    private fun ensurePrefix(cache: RenderCache, state: EditorState, background: Int, count: Int): Boolean {
        val prefix = cache.prefixBitmap
        val reusable = prefix != null && !prefix.isRecycled &&
            cache.prefixWidth == state.width && cache.prefixHeight == state.height &&
            cache.prefixBackground == background && cache.prefixCount == count &&
            cache.prefixBitmaps.size == count && cache.prefixOpacities.size == count &&
            (0 until count).all { index ->
                cache.prefixBitmaps[index] === cache.layers[index].bitmap &&
                    cache.prefixOpacities[index] == cache.layers[index].opacity
            }
        if (reusable) return true

        val base = if (prefix != null && !prefix.isRecycled &&
            prefix.width == state.width && prefix.height == state.height
        ) {
            prefix
        } else {
            prefix?.let { if (!it.isRecycled) it.recycle() }
            try {
                Bitmap.createBitmap(state.width, state.height, Bitmap.Config.ARGB_8888).also {
                    cache.prefixBitmap = it
                }
            } catch (_: OutOfMemoryError) {
                cache.prefixBitmap = null
                return false
            }
        }
        val slice = cache.layers.subList(0, count)
        val fullArea = Rect(0, 0, state.width, state.height)
        if (!compositeRange(slice, base, background, fullArea, clear = true)) return false
        cache.prefixBitmaps = slice.map { it.bitmap }.toTypedArray()
        cache.prefixOpacities = IntArray(count) { slice[it].opacity }
        cache.prefixArgs = arrayOf(base)
        cache.prefixCount = count
        cache.prefixBackground = background
        cache.prefixWidth = state.width
        cache.prefixHeight = state.height
        return true
    }

    private fun compositeAll(
        layers: List<VisibleLayer>,
        output: Bitmap,
        background: Int,
        area: Rect
    ): Boolean = compositeRange(layers, output, background, area, clear = true)

    private fun compositeRange(
        layers: List<VisibleLayer>,
        output: Bitmap,
        background: Int,
        area: Rect,
        clear: Boolean
    ): Boolean {
        val bitmaps = Array(layers.size) { layers[it].bitmap }
        val opacities = IntArray(layers.size) { layers[it].opacity }
        val ok = if (clear) {
            nativeComposite(bitmaps, opacities, output, background, area)
        } else {
            nativeCompositeOver(bitmaps, opacities, output, area)
        }
        if (ok) return true
        return renderWithFramework(layers, output, background, area, clear)
    }

    private fun nativeComposite(
        bitmaps: Array<Bitmap>,
        opacities: IntArray,
        output: Bitmap,
        background: Int,
        area: Rect
    ): Boolean {
        if (!NativeBridge.isLoaded) return false
        return try {
            NativeBridge.composite(
                bitmaps, opacities, output, background,
                area.left, area.top, area.right, area.bottom
            )
        } catch (error: UnsatisfiedLinkError) {
            Log.w(TAG, "Native renderer unavailable; using framework renderer", error)
            false
        } catch (error: RuntimeException) {
            Log.w(TAG, "Native composition failed; using framework renderer", error)
            false
        }
    }

    private fun nativeCompositeOver(
        bitmaps: Array<Bitmap>,
        opacities: IntArray,
        output: Bitmap,
        area: Rect
    ): Boolean {
        if (!NativeBridge.isLoaded) return false
        return try {
            NativeBridge.compositeOver(
                bitmaps, opacities, output,
                area.left, area.top, area.right, area.bottom
            )
        } catch (error: UnsatisfiedLinkError) {
            Log.w(TAG, "Native renderer unavailable; using framework renderer", error)
            false
        } catch (error: RuntimeException) {
            Log.w(TAG, "Native composition failed; using framework renderer", error)
            false
        }
    }

    private fun renderWithFramework(
        layers: List<VisibleLayer>,
        output: Bitmap,
        background: Int,
        area: Rect,
        clear: Boolean
    ): Boolean {
        return try {
            val canvas = Canvas(output)
            canvas.save()
            canvas.clipRect(area)
            if (clear) canvas.drawColor(background)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (layer in layers) {
                paint.alpha = layer.opacity
                canvas.drawBitmap(layer.bitmap, 0f, 0f, paint)
            }
            canvas.restore()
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
        cache.layers = emptyList()
        cache.prefixBitmap?.let { if (!it.isRecycled) it.recycle() }
        cache.prefixBitmap = null
        cache.prefixBitmaps = emptyArray()
        cache.prefixOpacities = IntArray(0)
        cache.prefixArgs = emptyArray()
        cache.prefixCount = 0
    }
}
