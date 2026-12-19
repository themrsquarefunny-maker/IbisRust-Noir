package com.ibisrust.noir.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One tiny shared tile keeps transparency previews cheap on low-end devices. */
internal object Checkerboard {
    val shader: BitmapShader by lazy(LazyThreadSafetyMode.NONE) {
        val tile = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tile)
        canvas.drawColor(Color.rgb(55, 55, 55))
        val dark = Paint().apply { color = Color.rgb(35, 35, 35) }
        canvas.drawRect(0f, 0f, 8f, 8f, dark)
        canvas.drawRect(8f, 8f, 16f, 16f, dark)
        BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
}

/** An allocation-free hue ring. The shader is rebuilt only when size or attachment changes. */
class ColorWheelView(context: Context) : View(context) {
    var onHueChanged: (Float) -> Unit = {}

    private val density = resources.displayMetrics.density
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        isDither = true
    }
    private val selectorOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val selectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bounds = RectF()
    private var hue = 0f
    private var ringRadius = 0f
    private var ringWidth = 0f
    private var tracking = false

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Hue color wheel"
    }

    fun setHue(value: Float) {
        val normalized = ColorMath.normalizeHue(value)
        if (abs(normalized - hue) < 0.001f) return
        hue = normalized
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val side = min(w, h).toFloat()
        ringWidth = (22f * density).coerceAtMost(side * 0.18f)
        ringRadius = (side * 0.5f - ringWidth * 0.5f - 5f * density).coerceAtLeast(1f)
        val centerX = w * 0.5f
        val centerY = h * 0.5f
        bounds.set(centerX - ringRadius, centerY - ringRadius, centerX + ringRadius, centerY + ringRadius)
        ringPaint.strokeWidth = ringWidth
        ringPaint.shader = SweepGradient(centerX, centerY, HUE_COLORS, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (ringRadius <= 0f) return
        canvas.drawArc(bounds, 0f, 360f, false, ringPaint)
        val angle = Math.toRadians(hue.toDouble())
        val x = width * 0.5f + cos(angle).toFloat() * ringRadius
        val y = height * 0.5f + sin(angle).toFloat() * ringRadius
        canvas.drawCircle(x, y, 8f * density, selectorOuterPaint)
        canvas.drawCircle(x, y, 5f * density, selectorPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = event.x - width * 0.5f
                val dy = event.y - height * 0.5f
                val distance = sqrt(dx * dx + dy * dy)
                val slop = 12f * density
                if (distance < ringRadius - ringWidth * 0.5f - slop ||
                    distance > ringRadius + ringWidth * 0.5f + slop
                ) return false
                tracking = true
                parent?.requestDisallowInterceptTouchEvent(true)
                updateHue(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                updateHue(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> if (tracking) {
                updateHue(event.x, event.y)
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (tracking) {
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateHue(x: Float, y: Float) {
        val angle = Math.toDegrees(atan2(y - height * 0.5f, x - width * 0.5f).toDouble()).toFloat()
        val normalized = ColorMath.normalizeHue(angle)
        val difference = abs(normalized - hue)
        if (min(difference, 360f - difference) < 0.001f) return
        hue = normalized
        onHueChanged(hue)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (ringRadius > 0f) {
            ringPaint.shader = SweepGradient(width * 0.5f, height * 0.5f, HUE_COLORS, null)
        }
    }

    override fun onDetachedFromWindow() {
        ringPaint.shader = null
        super.onDetachedFromWindow()
    }

    companion object {
        private val HUE_COLORS = intArrayOf(
            0xffff0000.toInt(), 0xffffff00.toInt(), 0xff00ff00.toInt(),
            0xff00ffff.toInt(), 0xff0000ff.toInt(), 0xffff00ff.toInt(), 0xffff0000.toInt()
        )
    }
}

/** A rotated SV square: horizontal saturation and vertical value, with a diamond outline. */
class SaturationValueView(context: Context) : View(context) {
    var onSelectionChanged: (Float, Float) -> Unit = { _, _ -> }

    private val density = resources.displayMetrics.density
    private val saturationPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(120, 120, 120)
    }
    private val selectorOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val selectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val square = RectF()
    private var hue = 0f
    private var saturation = 0f
    private var value = 1f
    private var pureHueColor = Color.RED
    private var squareSide = 0f
    private var halfSide = 0f
    private var centerX = 0f
    private var centerY = 0f
    private var tracking = false

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Saturation and value diamond"
    }

    fun setSelection(newHue: Float, newSaturation: Float, newValue: Float) {
        val normalizedHue = ColorMath.normalizeHue(newHue)
        val normalizedSaturation = ColorMath.clampUnit(newSaturation)
        val normalizedValue = ColorMath.clampUnit(newValue)
        val newPureColor = ColorMath.hsvToArgb(normalizedHue, 1f, 1f, 255)
        var changed = false
        if (abs(normalizedHue - hue) >= 0.001f || newPureColor != pureHueColor) {
            hue = normalizedHue
            pureHueColor = newPureColor
            updateShaders()
            changed = true
        }
        if (normalizedSaturation != saturation || normalizedValue != value) {
            saturation = normalizedSaturation
            value = normalizedValue
            changed = true
        }
        if (changed) invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        centerX = w * 0.5f
        centerY = h * 0.5f
        squareSide = min(w, h) * 0.82f / SQRT_TWO
        halfSide = squareSide * 0.5f
        borderPaint.strokeWidth = density
        updateShaders()
    }

    private fun updateShaders() {
        if (halfSide <= 0f) return
        saturationPaint.shader = LinearGradient(
            -halfSide, -halfSide, halfSide, -halfSide,
            Color.WHITE, pureHueColor, Shader.TileMode.CLAMP
        )
        valuePaint.shader = LinearGradient(
            0f, -halfSide, 0f, halfSide,
            intArrayOf(0x00000000, 0xff000000.toInt()), null, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (halfSide <= 0f) return
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(45f)
        square.set(-halfSide, -halfSide, halfSide, halfSide)
        canvas.drawRect(square, saturationPaint)
        canvas.drawRect(square, valuePaint)
        canvas.drawRect(square, borderPaint)
        canvas.restore()

        val localX = -halfSide + saturation * squareSide
        val localY = halfSide - value * squareSide
        val x = centerX + COS_45 * localX - SIN_45 * localY
        val y = centerY + SIN_45 * localX + COS_45 * localY
        canvas.drawCircle(x, y, 8f * density, selectorOuterPaint)
        canvas.drawCircle(x, y, 5f * density, selectorPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!updateFromTouch(event.x, event.y, false)) return false
                tracking = true
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                updateFromTouch(event.x, event.y, true)
                return true
            }
            MotionEvent.ACTION_UP -> if (tracking) {
                updateFromTouch(event.x, event.y, true)
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (tracking) {
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateFromTouch(x: Float, y: Float, allowOutside: Boolean): Boolean {
        if (halfSide <= 0f) return false
        val dx = x - centerX
        val dy = y - centerY
        val localX = COS_45 * dx + SIN_45 * dy
        val localY = -SIN_45 * dx + COS_45 * dy
        val slop = 12f * density
        if (!allowOutside && (localX < -halfSide - slop || localX > halfSide + slop ||
                localY < -halfSide - slop || localY > halfSide + slop)
        ) return false
        val newSaturation = ((localX + halfSide) / squareSide).coerceIn(0f, 1f)
        val newValue = (1f - (localY + halfSide) / squareSide).coerceIn(0f, 1f)
        if (newSaturation != saturation || newValue != value) {
            saturation = newSaturation
            value = newValue
            onSelectionChanged(saturation, value)
            invalidate()
        }
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateShaders()
    }

    override fun onDetachedFromWindow() {
        saturationPaint.shader = null
        valuePaint.shader = null
        super.onDetachedFromWindow()
    }

    companion object {
        private const val SQRT_TWO = 1.414213562f
        private const val COS_45 = 0.707106781f
        private const val SIN_45 = 0.707106781f
    }
}

/** A transparent-aware color swatch used for previews and palette entries. */
class ColorSwatchView(context: Context) : View(context) {
    var color: Int = Color.WHITE
        private set
    var selectionHighlighted: Boolean = false
        private set

    private val density = resources.displayMetrics.density
    private val rectangle = RectF()
    private val checkerPaint = Paint().apply { shader = Checkerboard.shader }
    private val colorPaint = Paint()
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun setColor(value: Int) {
        if (color == value) return
        color = value
        invalidate()
    }

    fun setSelectedState(value: Boolean) {
        if (selectionHighlighted == value) return
        selectionHighlighted = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        rectangle.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRect(rectangle, checkerPaint)
        colorPaint.color = color
        canvas.drawRect(rectangle, colorPaint)
        borderPaint.color = if (selectionHighlighted) Ui.ACCENT else Color.rgb(105, 105, 105)
        borderPaint.strokeWidth = (if (selectionHighlighted) 2f else 1f) * density
        canvas.drawRect(rectangle, borderPaint)
    }
}

/** Opacity track with a real transparency checkerboard and a draggable thumb. */
class OpacitySliderView(context: Context) : View(context) {
    var onOpacityChanged: (Int) -> Unit = {}

    private val density = resources.displayMetrics.density
    private val track = RectF()
    private val checkerPaint = Paint().apply { shader = Checkerboard.shader }
    private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(120, 120, 120)
    }
    private val thumbOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var rgbColor = Color.WHITE
    private var opacity = 255
    private var tracking = false

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Opacity"
    }

    fun setValues(color: Int, newOpacity: Int) {
        val opaque = ColorMath.argb(255, ColorMath.red(color), ColorMath.green(color), ColorMath.blue(color))
        val normalizedOpacity = ColorMath.clampByte(newOpacity)
        var changed = false
        if (opaque != rgbColor) {
            rgbColor = opaque
            updateGradient()
            changed = true
        }
        if (normalizedOpacity != opacity) {
            opacity = normalizedOpacity
            changed = true
        }
        if (changed) invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val thumbRadius = 10f * density
        val trackHeight = 22f * density
        val centerY = h * 0.5f
        track.set(
            thumbRadius + 2f * density,
            centerY - trackHeight * 0.5f,
            (w - thumbRadius - 2f * density).coerceAtLeast(thumbRadius),
            centerY + trackHeight * 0.5f
        )
        borderPaint.strokeWidth = density
        updateGradient()
    }

    private fun updateGradient() {
        if (track.width() <= 0f) return
        gradientPaint.shader = LinearGradient(
            track.left, 0f, track.right, 0f,
            intArrayOf(
                ColorMath.argb(0, ColorMath.red(rgbColor), ColorMath.green(rgbColor), ColorMath.blue(rgbColor)),
                ColorMath.argb(255, ColorMath.red(rgbColor), ColorMath.green(rgbColor), ColorMath.blue(rgbColor))
            ),
            null, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (track.width() <= 0f) return
        canvas.drawRect(track, checkerPaint)
        canvas.drawRect(track, gradientPaint)
        canvas.drawRect(track, borderPaint)
        val thumbX = track.left + track.width() * opacity / 255f
        val thumbY = track.centerY()
        canvas.drawCircle(thumbX, thumbY, 10f * density, thumbOuterPaint)
        canvas.drawCircle(thumbX, thumbY, 7f * density, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true
                parent?.requestDisallowInterceptTouchEvent(true)
                updateOpacity(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                updateOpacity(event.x)
                return true
            }
            MotionEvent.ACTION_UP -> if (tracking) {
                updateOpacity(event.x)
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (tracking) {
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updateOpacity(x: Float) {
        if (track.width() <= 0f) return
        val fraction = ((x - track.left) / track.width()).coerceIn(0f, 1f)
        val newOpacity = (fraction * 255f + 0.5f).toInt()
        if (newOpacity == opacity) return
        opacity = newOpacity
        onOpacityChanged(opacity)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateGradient()
    }

    override fun onDetachedFromWindow() {
        gradientPaint.shader = null
        super.onDetachedFromWindow()
    }
}
