package com.ibisrust.noir.model

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.ibisrust.noir.data.CanvasRenderer
import java.util.IdentityHashMap
import java.util.UUID

/** Immutable-by-convention layer values. A stroke always receives a new Bitmap. */
data class Layer(
    val id: Long,
    val name: String,
    val bitmap: Bitmap,
    val visible: Boolean = true,
    val opacity: Int = 255
)

data class EditorState(
    val width: Int,
    val height: Int,
    val backgroundColor: Int = Color.TRANSPARENT,
    val layers: List<Layer>,
    val selectedLayer: Int = 0
) {
    init {
        require(width > 0 && height > 0)
        require(layers.isNotEmpty()) { "A document needs at least one layer" }
        require(selectedLayer in layers.indices)
    }
}

/**
 * Document state uses persistent lists and copy-on-write Bitmaps. History entries
 * share unchanged layers, while a stroke only clones its active layer.
 */
class EditorDocument(
    initialState: EditorState,
    val projectId: String = UUID.randomUUID().toString(),
    var name: String = "Untitled",
    initiallyDirty: Boolean = false
) {
    var state: EditorState = initialState
        private set
    var dirty: Boolean = initiallyDirty
        private set
    var onChanged: (() -> Unit)? = null
    var historyEntries: Int = 32
    var historyBytes: Long = 64L * 1024L * 1024L

    private var nextLayerId: Long = run {
        var maximum = 0L
        for (layer in initialState.layers) maximum = maxOf(maximum, layer.id)
        maximum + 1
    }

    // Evicted bitmaps become GC-eligible here. Explicit recycling is unsafe while
    // a background PNG encoder still holds an older immutable snapshot.
    private val history = UndoRedoStack<EditorState>()

    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo

    fun snapshot(): EditorState = state

    fun markSaved(savedState: EditorState) {
        if (state === savedState) dirty = false
    }

    fun markRecovery() {
        dirty = true
    }

    fun setHistoryBudget(entries: Int, bytes: Long) {
        historyEntries = entries.coerceIn(4, 64)
        historyBytes = maxOf(1L, bytes)
        history.trim(historyEntries, historyBytes)
    }

    fun commit(before: EditorState, after: EditorState, label: String) {
        require(after.layers.all { layer ->
            layer.bitmap.width == after.width && layer.bitmap.height == after.height
        }) { "Every layer must match the canvas dimensions" }
        val entry = UndoRedoStack.Entry(before, after, label)
        val weight = estimateEntry(before, after)
        history.push(entry, weight)
        state = after
        dirty = true
        history.trim(historyEntries, historyBytes)
        onChanged?.invoke()
    }

    fun undo(): Boolean {
        val move = history.undo(state) ?: return false
        state = move.state
        dirty = true
        onChanged?.invoke()
        return true
    }

    fun redo(): Boolean {
        val move = history.redo(state) ?: return false
        state = move.state
        dirty = true
        onChanged?.invoke()
        return true
    }

    fun selectLayer(index: Int): Boolean {
        if (index !in state.layers.indices || index == state.selectedLayer) return false
        state = state.copy(selectedLayer = index)
        onChanged?.invoke()
        return true
    }

    fun addLayer(): Boolean {
        if (state.layers.size >= MAX_LAYERS) return false
        val before = state
        val layer = try {
            createLayer("Layer ${before.layers.size + 1}")
        } catch (_: OutOfMemoryError) {
            return false
        }
        val layers = before.layers + layer
        commit(before, before.copy(layers = layers, selectedLayer = layers.lastIndex), "Add layer")
        return true
    }

    fun deleteLayer(index: Int = state.selectedLayer): Boolean {
        if (state.layers.size <= 1 || index !in state.layers.indices) return false
        val before = state
        val layers = before.layers.toMutableList()
        layers.removeAt(index)
        val selected = when {
            index < layers.size -> index
            else -> layers.lastIndex
        }
        commit(before, before.copy(layers = layers, selectedLayer = selected), "Delete layer")
        return true
    }

    fun duplicateLayer(index: Int = state.selectedLayer): Boolean {
        if (index !in state.layers.indices || state.layers.size >= MAX_LAYERS) return false
        val source = state.layers[index]
        val bitmap: Bitmap? = try {
            source.bitmap.copy(Bitmap.Config.ARGB_8888, true)
        } catch (_: OutOfMemoryError) {
            return false
        }
        if (bitmap == null) return false
        val copy = source.copy(id = allocateLayerId(), name = "${source.name} copy", bitmap = bitmap)
        val layers = state.layers.toMutableList()
        layers.add(index + 1, copy)
        commit(state, state.copy(layers = layers, selectedLayer = index + 1), "Duplicate layer")
        return true
    }

    fun moveLayer(direction: Int, index: Int = state.selectedLayer): Boolean {
        if (index !in state.layers.indices) return false
        val target = (index + direction).coerceIn(0, state.layers.lastIndex)
        if (target == index) return false
        val layers = state.layers.toMutableList()
        val layer = layers.removeAt(index)
        layers.add(target, layer)
        commit(state, state.copy(layers = layers, selectedLayer = target), "Reorder layer")
        return true
    }

    fun updateLayer(
        index: Int,
        name: String? = null,
        visible: Boolean? = null,
        opacity: Int? = null
    ): Boolean {
        if (index !in state.layers.indices) return false
        val old = state.layers[index]
        val updated = old.copy(
            name = name ?: old.name,
            visible = visible ?: old.visible,
            opacity = opacity?.coerceIn(0, 255) ?: old.opacity
        )
        val layers = state.layers.toMutableList()
        layers[index] = updated
        commit(state, state.copy(layers = layers), "Layer properties")
        return true
    }

    fun commitLayerBitmap(index: Int, bitmap: Bitmap, label: String): Boolean {
        if (index !in state.layers.indices || bitmap.width != state.width || bitmap.height != state.height) {
            return false
        }
        val layers = state.layers.toMutableList()
        layers[index] = layers[index].copy(bitmap = bitmap)
        commit(state, state.copy(layers = layers), label)
        return true
    }

    fun clearActiveLayer(): Boolean {
        val index = state.selectedLayer
        val blank = try {
            Bitmap.createBitmap(state.width, state.height, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return false
        }
        return commitLayerBitmap(index, blank, "Clear layer")
    }

    fun setBackground(color: Int): Boolean {
        if (state.backgroundColor == color) return false
        commit(state, state.copy(backgroundColor = color), "Canvas background")
        return true
    }

    /** Builds a resized state off the UI thread; commit it back on the UI thread. */
    fun buildResizedState(before: EditorState, newWidth: Int, newHeight: Int, newBackground: Int): EditorState {
        validateDimensions(newWidth, newHeight)
        if (newWidth == before.width && newHeight == before.height) {
            return before.copy(backgroundColor = newBackground)
        }
        val scale = minOf(newWidth.toFloat() / before.width, newHeight.toFloat() / before.height)
        val dx = (newWidth - before.width * scale) * 0.5f
        val dy = (newHeight - before.height * scale) * 0.5f
        val matrix = Matrix()
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val layers = before.layers.map { layer ->
            val bitmap = Bitmap.createBitmap(newWidth, newHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawBitmap(layer.bitmap, matrix, paint)
            layer.copy(bitmap = bitmap)
        }
        return before.copy(
            width = newWidth,
            height = newHeight,
            backgroundColor = newBackground,
            layers = layers
        )
    }

    fun resize(newWidth: Int, newHeight: Int, newBackground: Int): Boolean {
        val before = state
        if (newWidth == before.width && newHeight == before.height && newBackground == before.backgroundColor) {
            return false
        }
        val after = try {
            buildResizedState(before, newWidth, newHeight, newBackground)
        } catch (_: OutOfMemoryError) {
            return false
        }
        commit(before, after, if (newWidth == before.width && newHeight == before.height) {
            "Canvas background"
        } else {
            "Resize canvas"
        })
        return true
    }

    fun flatten(transparent: Boolean = false): Bitmap? = CanvasRenderer.render(state, transparent)

    fun thumbnail(maxSize: Int = 256): Bitmap? = CanvasRenderer.thumbnail(state, maxSize)

    private fun createLayer(name: String): Layer {
        val bitmap = Bitmap.createBitmap(state.width, state.height, Bitmap.Config.ARGB_8888)
        return Layer(allocateLayerId(), name, bitmap)
    }

    private fun allocateLayerId(): Long = nextLayerId++

    private fun estimateEntry(before: EditorState, after: EditorState): Long {
        val unique = IdentityHashMap<Bitmap, Boolean>()
        val ordered = ArrayList<Bitmap>()
        fun collect(state: EditorState) {
            for (layer in state.layers) {
                if (!unique.containsKey(layer.bitmap)) {
                    unique[layer.bitmap] = true
                    ordered += layer.bitmap
                }
            }
        }
        collect(before)
        collect(after)
        var bytes = 1024L
        for (bitmap in ordered) {
            if (!bitmap.isRecycled) bytes += bitmap.byteCount.toLong()
        }
        return bytes
    }

    companion object {
        const val MAX_LAYERS = 32
        const val MAX_CANVAS_PIXELS = 16_000_000L

        fun create(width: Int, height: Int, background: Int = Color.TRANSPARENT, name: String = "Untitled"): EditorDocument {
            validateDimensions(width, height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val layer = Layer(1L, "Layer 1", bitmap)
            return EditorDocument(EditorState(width, height, background, listOf(layer)), name = name)
        }

        fun validateDimensions(width: Int, height: Int) {
            require(width in 16..8192 && height in 16..8192) { "Canvas dimensions must be between 16 and 8192" }
            require(width.toLong() * height.toLong() <= MAX_CANVAS_PIXELS) {
                "Canvas is too large for the available memory budget"
            }
        }
    }
}
