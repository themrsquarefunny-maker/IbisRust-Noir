package com.ibisrust.noir.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.ibisrust.noir.data.CanvasRenderer
import com.ibisrust.noir.data.NativeBridge
import com.ibisrust.noir.data.SettingsStore
import com.ibisrust.noir.model.EditorDocument
import com.ibisrust.noir.model.EditorState
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import java.util.concurrent.Executors

enum class Tool(val label: String, val nativeId: Int) {
    BRUSH("Brush", 0),
    PENCIL("Pencil", 1),
    ERASER("Eraser", 2),
    FILL("Fill", -1),
    PICKER("Picker", -1),
    LINE("Line", 3),
    RECTANGLE("Rectangle", 4),
    OVAL("Oval", 5),
    PAN("Pan", -1)
}

/**
 * Native drawing surface. The document is copy-on-write, so an active stroke can
 * be previewed without mutating the bitmap retained by undo history.
 */
class DrawingView(
    context: Context,
    val document: EditorDocument,
    private val settings: SettingsStore,
    private val onColorChanged: (Int) -> Unit,
    private val onMessage: (String) -> Unit
) : View(context) {
    private inner class StrokeSession(
        val base: EditorState,
        val index: Int,
        val original: Bitmap,
        val working: Bitmap,
        val mask: Bitmap,
        val workingState: EditorState,
        val tool: Tool,
        val toolId: Int,
        val label: String
    ) {
        var startX = 0f
        var startY = 0f
        var lastRawX = 0f
        var lastRawY = 0f
        var lastDrawX = 0f
        var lastDrawY = 0f
        val dirty = Rect()
        val shapeArea = Rect()
    }

    var onStateChanged: (() -> Unit)? = null
    var currentColor: Int = Color.WHITE
        private set
    var brushSize: Float = 12f
        private set
    var brushOpacity: Float = 1f
        private set
    var smoothing: Float = 0.35f
        private set
    var shapeFilled: Boolean = false
        private set
    var tool: Tool = Tool.BRUSH
        private set
    var brushStyle: BrushStyle = BrushStyle.SOFT_ROUND
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val fillExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var detached = false
    private val touchState = TouchGestureState()
    private var pendingX = 0f
    private var pendingY = 0f

    private val matrix = Matrix()
    private val inverseMatrix = Matrix()
    private val mapped = FloatArray(2)
    private val matrixValues = FloatArray(9)
    private val displayPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(96, 96, 96)
    }
    private val checkerPaint = Paint()
    private var checkerBitmap: Bitmap? = null
    private var displayBitmap: Bitmap? = null
    private var session: StrokeSession? = null
    private var activePointerId = -1
    private var lastX = 0f
    private var lastY = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var lastDistance = 0f
    private var lastAngle = 0f
    private var renderedWidth = 0
    private var renderedHeight = 0

    init {
        isFocusable = true
        isClickable = true
        setBackgroundColor(Ui.CANVAS_BACKGROUND)
        document.setHistoryBudget(settings.historyEntries, settings.historyBytes)
        document.onChanged = { handleDocumentChanged() }
        createCheckerboard()
    }

    fun setTool(value: Tool) {
        if (tool == value) return
        cancelStroke()
        tool = value
        invalidate()
    }

    fun setBrushStyle(value: BrushStyle) {
        if (brushStyle == value) return
        cancelStroke()
        brushStyle = value
    }

    fun setColor(value: Int) {
        currentColor = value
    }

    fun setBrushSize(value: Float) {
        brushSize = value.coerceIn(1f, 200f)
    }

    fun setBrushOpacity(value: Float) {
        brushOpacity = value.coerceIn(0.01f, 1f)
    }

    fun setSmoothing(value: Float) {
        smoothing = value.coerceIn(0f, 1f)
    }

    fun setShapeFilled(value: Boolean) {
        shapeFilled = value
    }

    fun fitCanvas() {
        if (width <= 0 || height <= 0) return
        val padding = Ui.dp(context, 24).toFloat()
        val availableWidth = (width - padding * 2).coerceAtLeast(1f)
        val availableHeight = (height - padding * 2).coerceAtLeast(1f)
        val state = document.state
        val scale = min(availableWidth / state.width, availableHeight / state.height)
        matrix.reset()
        matrix.setScale(scale, scale)
        val bounds = RectF(0f, 0f, state.width.toFloat(), state.height.toFloat())
        matrix.mapRect(bounds)
        matrix.postTranslate(
            (width - bounds.width()) * 0.5f - bounds.left,
            (height - bounds.height()) * 0.5f - bounds.top
        )
        invalidate()
    }

    fun refreshFromDocument() {
        if (renderedWidth != document.state.width || renderedHeight != document.state.height) {
            fitCanvas()
        }
        renderDocument()
    }

    fun undo(): Boolean {
        cancelStroke()
        return document.undo()
    }

    fun redo(): Boolean {
        cancelStroke()
        return document.redo()
    }

    fun clearActiveLayer(): Boolean {
        cancelStroke()
        return document.clearActiveLayer()
    }

    fun resizeCanvas(width: Int, height: Int, background: Int): Boolean {
        cancelStroke()
        val result = document.resize(width, height, background)
        fitCanvas()
        return result
    }

    fun flatten(transparent: Boolean): Bitmap? = document.flatten(transparent)

    fun cancelStroke() {
        touchState.reset()
        pendingX = 0f
        pendingY = 0f
        discardActiveStroke()
    }

    /** Drops the in-progress stroke preview without touching gesture state. */
    private fun discardActiveStroke() {
        val current = session ?: return
        discardSession(current)
        renderDocument()
    }

    fun dispose() {
        if (detached) return
        detached = true
        fillExecutor.shutdown()
        session?.let { current -> discardSession(current) }
        session = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitCanvas()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Ui.CANVAS_BACKGROUND)
        val state = session?.workingState ?: document.state
        val bitmap = displayFor(state) ?: return
        canvas.save()
        canvas.concat(matrix)
        canvas.drawRect(0f, 0f, state.width.toFloat(), state.height.toFloat(), checkerPaint)
        canvas.drawBitmap(bitmap, 0f, 0f, displayPaint)
        borderPaint.strokeWidth = 1f / currentScale().coerceAtLeast(0.001f)
        canvas.drawRect(0f, 0f, state.width.toFloat(), state.height.toFloat(), borderPaint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                lastX = event.x
                lastY = event.y
                mapPoint(event.x, event.y)
                val mode = when (tool) {
                    Tool.FILL -> TouchMode.FILL
                    Tool.PICKER -> TouchMode.PICK
                    Tool.PAN -> TouchMode.PAN
                    else -> TouchMode.DRAW
                }
                applyInstructions(touchState.down(mode, insideCanvas()), event)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    applyInstructions(touchState.pointerDown(event.pointerCount), event)
                }
            }
            MotionEvent.ACTION_MOVE -> when (touchState.gesture) {
                TouchGesture.DRAW -> {
                    val index = event.findPointerIndex(activePointerId)
                    if (index >= 0) {
                        mapPoint(event.getX(index), event.getY(index))
                        continueStroke(mapped[0], mapped[1])
                    }
                }
                TouchGesture.PAN -> {
                    val index = event.findPointerIndex(activePointerId)
                    if (index >= 0) {
                        val dx = event.getX(index) - lastX
                        val dy = event.getY(index) - lastY
                        matrix.postTranslate(dx, dy)
                        lastX = event.getX(index)
                        lastY = event.getY(index)
                        invalidate()
                    }
                }
                TouchGesture.TRANSFORM -> if (event.pointerCount >= 2) updateTransform(event)
                TouchGesture.NONE -> Unit
            }
            MotionEvent.ACTION_POINTER_UP -> {
                applyInstructions(touchState.pointerUp(event.pointerCount), event)
            }
            MotionEvent.ACTION_UP -> {
                applyInstructions(touchState.up(), event)
                activePointerId = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                applyInstructions(touchState.cancel(), event)
                activePointerId = -1
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun applyInstructions(instructions: List<TouchInstruction>, event: MotionEvent) {
        for (instruction in instructions) {
            when (instruction) {
                TouchInstruction.StartPan -> Unit
                TouchInstruction.BeginStroke -> {
                    if (!beginStroke(mapped[0], mapped[1])) touchState.reset()
                }
                TouchInstruction.CommitStroke -> finishStroke()
                TouchInstruction.CancelStroke -> discardActiveStroke()
                TouchInstruction.CancelPending -> {
                    pendingX = 0f
                    pendingY = 0f
                }
                TouchInstruction.BeginTransform -> rememberTransform(event)
                TouchInstruction.SwitchToPan -> {
                    val remaining = if (event.actionIndex == 0) 1 else 0
                    activePointerId = event.getPointerId(remaining)
                    lastX = event.getX(remaining)
                    lastY = event.getY(remaining)
                }
                is TouchInstruction.ArmPending -> {
                    pendingX = mapped[0]
                    pendingY = mapped[1]
                }
                is TouchInstruction.ExecutePending -> when (instruction.kind) {
                    TouchPending.FILL -> fillAt(pendingX, pendingY)
                    TouchPending.PICK -> pickAt(pendingX, pendingY)
                    TouchPending.NONE -> Unit
                }
            }
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        dispose()
        displayBitmap?.let { if (!it.isRecycled) it.recycle() }
        displayBitmap = null
        checkerBitmap?.let { if (!it.isRecycled) it.recycle() }
        checkerBitmap = null
        checkerPaint.shader = null
        document.onChanged = null
        CanvasRenderer.clearCache()
        super.onDetachedFromWindow()
    }

    private fun createCheckerboard() {
        val tile = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tile)
        canvas.drawColor(Color.rgb(42, 42, 42))
        val dark = Paint().apply { color = Color.rgb(32, 32, 32) }
        canvas.drawRect(0f, 0f, 8f, 8f, dark)
        canvas.drawRect(8f, 8f, 16f, 16f, dark)
        checkerBitmap = tile
        checkerPaint.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun handleDocumentChanged() {
        session?.let { current -> discardSession(current) }
        session = null
        renderDocument()
        onStateChanged?.invoke()
    }

    private fun renderDocument() {
        val state = document.state
        val bitmap = displayFor(state) ?: return
        renderedWidth = state.width
        renderedHeight = state.height
        if (!CanvasRenderer.renderInto(state, bitmap, state.backgroundColor)) {
            onMessage("Could not render canvas")
        }
        invalidate()
    }

    private fun displayFor(state: EditorState): Bitmap? {
        val current = displayBitmap
        if (current != null && !current.isRecycled && current.width == state.width && current.height == state.height) {
            return current
        }
        current?.let { if (!it.isRecycled) it.recycle() }
        val created = try {
            Bitmap.createBitmap(state.width, state.height, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            onMessage("Not enough memory for the canvas preview")
            return null
        }
        displayBitmap = created
        return created
    }

    private fun renderArea(state: EditorState, area: Rect): Boolean {
        val bitmap = displayFor(state) ?: return false
        return CanvasRenderer.renderInto(state, bitmap, state.backgroundColor, area)
    }

    private fun currentScale(): Float {
        matrix.getValues(matrixValues)
        return sqrt(matrixValues[Matrix.MSCALE_X] * matrixValues[Matrix.MSCALE_X] +
            matrixValues[Matrix.MSKEW_X] * matrixValues[Matrix.MSKEW_X]).coerceAtLeast(0.001f)
    }

    private fun mapPoint(x: Float, y: Float) {
        if (!matrix.invert(inverseMatrix)) {
            mapped[0] = -1f
            mapped[1] = -1f
            return
        }
        mapped[0] = x
        mapped[1] = y
        inverseMatrix.mapPoints(mapped)
    }

    private fun insideCanvas(): Boolean =
        mapped[0] >= 0f && mapped[1] >= 0f &&
            mapped[0] < document.state.width && mapped[1] < document.state.height

    private fun beginStroke(x: Float, y: Float): Boolean {
        if (!NativeBridge.isLoaded) {
            onMessage("Native renderer is unavailable on this device")
            return false
        }
        val base = document.state
        val index = base.selectedLayer
        if (index !in base.layers.indices) return false
        val original = base.layers[index].bitmap
        val working = try {
            original.copy(Bitmap.Config.ARGB_8888, true)
        } catch (_: OutOfMemoryError) {
            onMessage("Not enough memory to start this stroke")
            return false
        }
        if (working == null) return false
        val mask = try {
            Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ALPHA_8)
        } catch (_: OutOfMemoryError) {
            working.recycle()
            onMessage("Not enough memory to start this stroke")
            return false
        }
        val layers = base.layers.toMutableList()
        layers[index] = base.layers[index].copy(bitmap = working)
        val toolId = if (tool == Tool.BRUSH) brushStyle.nativeId else tool.nativeId
        val label = if (tool == Tool.BRUSH) "${brushStyle.label} brush" else tool.label
        val current = StrokeSession(
            base, index, original, working, mask, base.copy(layers = layers), tool, toolId, label
        )
        current.startX = x
        current.startY = y
        current.lastRawX = x
        current.lastRawY = y
        current.lastDrawX = x
        current.lastDrawY = y
        session = current
        if (current.tool == Tool.LINE || current.tool == Tool.RECTANGLE || current.tool == Tool.OVAL) {
            drawShape(current, x, y)
        } else {
            if (!NativeBridge.drawMaskSegment(mask, x, y, x, y, brushSize, current.toolId)) {
                discardSession(current)
                onMessage("Could not start stroke")
                return false
            }
            includeSegment(current, x, y, x, y)
            renderStroke(current)
        }
        return session === current
    }

    private fun continueStroke(x: Float, y: Float) {
        val current = session ?: return
        if (current.tool == Tool.LINE || current.tool == Tool.RECTANGLE || current.tool == Tool.OVAL) {
            current.lastRawX = x
            current.lastRawY = y
            drawShape(current, x, y)
            return
        }
        val amount = 0.5f + (1f - smoothing) * 0.5f
        val targetX = current.lastRawX + (x - current.lastRawX) * amount
        val targetY = current.lastRawY + (y - current.lastRawY) * amount
        val fromX = current.lastDrawX
        val fromY = current.lastDrawY
        if (kotlin.math.abs(targetX - fromX) > 0.01f || kotlin.math.abs(targetY - fromY) > 0.01f) {
            if (!NativeBridge.drawMaskSegment(
                    current.mask, fromX, fromY, targetX, targetY, brushSize, current.toolId
                )
            ) {
                cancelStroke()
                onMessage("Stroke rendering failed")
                return
            }
            includeSegment(current, fromX, fromY, targetX, targetY)
            current.lastDrawX = targetX
            current.lastDrawY = targetY
        }
        current.lastRawX = x
        current.lastRawY = y
        renderStroke(current)
    }

    private fun drawShape(current: StrokeSession, x: Float, y: Float) {
        if (!NativeBridge.clear(current.mask) ||
            !NativeBridge.drawMaskShape(
                current.mask, current.startX, current.startY, x, y,
                brushSize, current.tool.nativeId, shapeFilled
            )
        ) {
            cancelStroke()
            onMessage("Could not draw shape")
            return
        }
        val padding = brushSize * 0.5f + 4f
        val newArea = Rect(
            floor(min(current.startX, x) - padding).toInt().coerceIn(0, current.base.width),
            floor(min(current.startY, y) - padding).toInt().coerceIn(0, current.base.height),
            ceil(max(current.startX, x) + padding).toInt().coerceIn(0, current.base.width),
            ceil(max(current.startY, y) + padding).toInt().coerceIn(0, current.base.height)
        )
        if (current.shapeArea.isEmpty) {
            current.dirty.set(newArea)
        } else {
            current.dirty.set(current.shapeArea)
            current.dirty.union(newArea)
        }
        current.shapeArea.set(newArea)
        renderStroke(current)
    }

    private fun includeSegment(current: StrokeSession, x0: Float, y0: Float, x1: Float, y1: Float) {
        val padding = brushSize * 0.5f + 4f
        val left = floor(min(x0, x1) - padding).toInt().coerceIn(0, current.base.width)
        val top = floor(min(y0, y1) - padding).toInt().coerceIn(0, current.base.height)
        val right = ceil(max(x0, x1) + padding).toInt().coerceIn(0, current.base.width)
        val bottom = ceil(max(y0, y1) + padding).toInt().coerceIn(0, current.base.height)
        if (current.dirty.isEmpty) current.dirty.set(left, top, right, bottom)
        else current.dirty.union(left, top, right, bottom)
    }

    private fun renderStroke(current: StrokeSession) {
        if (current.dirty.isEmpty || session !== current) return
        val area = Rect(current.dirty)
        current.dirty.setEmpty()
        if (!NativeBridge.compositeStroke(
                current.original, current.mask, current.working, currentColor,
                brushOpacity, current.toolId,
                area.left, area.top, area.right, area.bottom
            ) || !renderArea(current.workingState, area)
        ) {
            discardSession(current)
            session = null
            renderDocument()
            onMessage("Stroke rendering failed")
        } else {
            invalidate()
        }
    }

    private fun finishStroke() {
        val current = session ?: return
        if (current.tool != Tool.LINE && current.tool != Tool.RECTANGLE && current.tool != Tool.OVAL) {
            if (kotlin.math.abs(current.lastRawX - current.lastDrawX) > 0.01f ||
                kotlin.math.abs(current.lastRawY - current.lastDrawY) > 0.01f
            ) {
                if (!NativeBridge.drawMaskSegment(
                        current.mask, current.lastDrawX, current.lastDrawY,
                        current.lastRawX, current.lastRawY, brushSize, current.toolId
                    )
                ) {
                    cancelStroke()
                    return
                }
                includeSegment(
                    current, current.lastDrawX, current.lastDrawY,
                    current.lastRawX, current.lastRawY
                )
                renderStroke(current)
            }
        }
        if (session !== current) return
        session = null
        current.mask.recycle()
        try {
            document.commit(current.base, current.workingState, "${current.label} stroke")
        } catch (error: RuntimeException) {
            val usedByDocument = document.state.layers.any { it.bitmap === current.working }
            if (!usedByDocument && !current.working.isRecycled) current.working.recycle()
            onMessage("Could not save stroke: ${error.message}")
        }
    }

    private fun discardSession(current: StrokeSession) {
        if (session === current) session = null
        if (!current.mask.isRecycled) current.mask.recycle()
        val usedByDocument = document.state.layers.any { it.bitmap === current.working }
        if (!usedByDocument && !current.working.isRecycled) current.working.recycle()
    }

    private fun fillAt(x: Float, y: Float) {
        if (!NativeBridge.isLoaded) {
            onMessage("Native renderer is unavailable on this device")
            return
        }
        if (detached || x < 0 || y < 0 || x >= document.state.width || y >= document.state.height) return
        val base = document.state
        val index = base.selectedLayer
        val color = currentColor
        if (index !in base.layers.indices) return
        fillExecutor.execute(Runnable {
            fillInBackground(base, index, x.toInt(), y.toInt(), color)
        })
    }

    private fun fillInBackground(base: EditorState, index: Int, x: Int, y: Int, color: Int) {
        if (detached) return
        val copy = try {
            base.layers[index].bitmap.copy(Bitmap.Config.ARGB_8888, true)
        } catch (_: OutOfMemoryError) {
            postFillMessage("Not enough memory to fill this region")
            return
        } catch (_: RuntimeException) {
            postFillMessage("Could not copy this layer")
            return
        }
        if (copy == null) {
            postFillMessage("Could not copy this layer")
            return
        }
        val filled = try {
            NativeBridge.fill(copy, x, y, color, 0)
        } catch (_: OutOfMemoryError) {
            false
        } catch (_: RuntimeException) {
            false
        } catch (_: UnsatisfiedLinkError) {
            false
        }
        if (!filled) {
            if (!copy.isRecycled) copy.recycle()
            postFillMessage("Could not fill this region")
            return
        }
        val posted = mainHandler.post(Runnable {
            finishFill(base, index, copy)
        })
        if (!posted && !copy.isRecycled) copy.recycle()
    }

    private fun finishFill(base: EditorState, index: Int, copy: Bitmap) {
        if (detached || document.state !== base || session != null) {
            if (!copy.isRecycled) copy.recycle()
            return
        }
        try {
            if (!document.commitLayerBitmap(index, copy, "Bucket fill") && !copy.isRecycled) {
                copy.recycle()
            }
        } catch (error: RuntimeException) {
            val usedByDocument = document.state.layers.any { it.bitmap === copy }
            if (!usedByDocument && !copy.isRecycled) copy.recycle()
            onMessage("Could not save fill: ${error.message}")
        }
    }

    private fun postFillMessage(message: String) {
        if (detached) return
        mainHandler.post { if (!detached) onMessage(message) }
    }

    private fun pickAt(x: Float, y: Float) {
        if (x < 0 || y < 0 || x >= document.state.width || y >= document.state.height) return
        val flattened = CanvasRenderer.render(document.state) ?: return
        try {
            val picked = if (NativeBridge.isLoaded) {
                NativeBridge.pixel(flattened, x.toInt(), y.toInt())
            } else {
                flattened.getPixel(x.toInt(), y.toInt())
            }
            onColorChanged(picked)
        } finally {
            flattened.recycle()
        }
    }

    private fun rememberTransform(event: MotionEvent) {
        lastFocusX = (event.getX(0) + event.getX(1)) * 0.5f
        lastFocusY = (event.getY(0) + event.getY(1)) * 0.5f
        lastDistance = distance(event.getX(0), event.getY(0), event.getX(1), event.getY(1))
        lastAngle = atan2(event.getY(1) - event.getY(0), event.getX(1) - event.getX(0))
    }

    private fun updateTransform(event: MotionEvent) {
        val focusX = (event.getX(0) + event.getX(1)) * 0.5f
        val focusY = (event.getY(0) + event.getY(1)) * 0.5f
        matrix.postTranslate(focusX - lastFocusX, focusY - lastFocusY)
        val distance = distance(event.getX(0), event.getY(0), event.getX(1), event.getY(1))
        if (lastDistance > 1f && distance > 1f) {
            val desired = distance / lastDistance
            val maximum = 20f / currentScale()
            val minimum = 0.05f / currentScale()
            val factor = desired.coerceIn(minimum, maximum)
            matrix.postScale(factor, factor, focusX, focusY)
        }
        val angle = atan2(event.getY(1) - event.getY(0), event.getX(1) - event.getX(0))
        var delta = Math.toDegrees((angle - lastAngle).toDouble()).toFloat()
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        matrix.postRotate(delta, focusX, focusY)
        lastFocusX = focusX
        lastFocusY = focusY
        lastDistance = distance
        lastAngle = angle
        invalidate()
    }

    private fun distance(x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = x1 - x0
        val dy = y1 - y0
        return sqrt(dx * dx + dy * dy)
    }
}
