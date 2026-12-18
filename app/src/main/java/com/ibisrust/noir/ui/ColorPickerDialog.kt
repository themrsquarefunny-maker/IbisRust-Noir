package com.ibisrust.noir.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ibisrust.noir.data.PaletteStore
import java.util.Locale

class ColorWheelView(context: Context) : View(context) {
    var onColorChanged: (Int) -> Unit = {}
    private var wheelBitmap: Bitmap? = null
    private var currentColor: Int = Color.WHITE
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val selectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
    }

    init {
        isFocusable = true
    }

    fun setColor(color: Int) {
        currentColor = color
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildWheel(maxOf(1, minOf(w, h)))
    }

    private fun buildWheel(size: Int) {
        val resolution = minOf(256, size)
        if (resolution <= 0) return
        val pixels = IntArray(resolution * resolution)
        val center = (resolution - 1) * 0.5f
        val radius = resolution * 0.5f
        val hsv = FloatArray(3)
        for (y in 0 until resolution) {
            for (x in 0 until resolution) {
                val dx = x - center
                val dy = y - center
                val distance = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                if (distance > radius) {
                    pixels[y * resolution + x] = Color.TRANSPARENT
                } else {
                    val hue = Math.toDegrees(Math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    hsv[0] = (hue + 360f) % 360f
                    hsv[1] = (distance / radius).coerceIn(0f, 1f)
                    hsv[2] = 1f
                    pixels[y * resolution + x] = Color.HSVToColor(hsv)
                }
            }
        }
        val created = try {
            Bitmap.createBitmap(pixels, resolution, resolution, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            invalidate()
            return
        }
        val previous = wheelBitmap
        wheelBitmap = created
        if (previous != null && !previous.isRecycled) previous.recycle()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = wheelBitmap ?: return
        val side = minOf(width, height)
        val left = (width - side) * 0.5f
        val top = (height - side) * 0.5f
        canvas.drawBitmap(bitmap, null, android.graphics.RectF(left, top, left + side, top + side), paint)
        val hsv = FloatArray(3)
        Color.colorToHSV(currentColor, hsv)
        val angle = Math.toRadians(hsv[0].toDouble())
        val distance = hsv[1] * side * 0.5f
        val x = left + side * 0.5f + Math.cos(angle).toFloat() * distance
        val y = top + side * 0.5f + Math.sin(angle).toFloat() * distance
        selectorPaint.color = if (Color.alpha(currentColor) < 80) Ui.MUTED else Color.WHITE
        canvas.drawCircle(x, y, 7f, selectorPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN && event.actionMasked != MotionEvent.ACTION_MOVE) {
            return super.onTouchEvent(event)
        }
        val bitmap = wheelBitmap ?: return true
        val side = minOf(width, height)
        val centerX = width * 0.5f
        val centerY = height * 0.5f
        val dx = event.x - centerX
        val dy = event.y - centerY
        val radius = side * 0.5f
        val distance = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
        if (distance > radius + 12f) return true
        val hsv = FloatArray(3)
        Color.colorToHSV(currentColor, hsv)
        hsv[0] = (Math.toDegrees(Math.atan2(dy.toDouble(), dx.toDouble())).toFloat() + 360f) % 360f
        hsv[1] = (distance / radius).coerceIn(0f, 1f)
        hsv[2] = 1f
        currentColor = Color.HSVToColor(Color.alpha(currentColor), hsv)
        onColorChanged(currentColor)
        invalidate()
        return true
    }

    override fun onDetachedFromWindow() {
        wheelBitmap?.let { if (!it.isRecycled) it.recycle() }
        wheelBitmap = null
        super.onDetachedFromWindow()
    }
}

/** A complete color editor with wheel, numeric input, and persistent palettes. */
class ColorPickerDialog(
    private val context: Context,
    initialColor: Int,
    private val onColorSelected: (Int) -> Unit
) {
    private val paletteStore = PaletteStore(context)
    private var currentColor = initialColor
    private var inputSource = "wheel"
    private var updating = false
    private lateinit var wheel: ColorWheelView
    private lateinit var hexInput: EditText
    private lateinit var redInput: EditText
    private lateinit var greenInput: EditText
    private lateinit var blueInput: EditText
    private lateinit var alphaInput: EditText

    fun show() {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 20), Ui.dp(context, 12), Ui.dp(context, 20), Ui.dp(context, 8))
        }
        wheel = ColorWheelView(context)
        wheel.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(context, 220)
        )
        wheel.setColor(currentColor)
        wheel.onColorChanged = { color ->
            currentColor = color
            inputSource = "wheel"
            updateFields()
        }
        content.addView(wheel)
        content.addView(Ui.space(context, 8))
        hexInput = input(context, "HEX  #AARRGGBB", InputType.TYPE_CLASS_TEXT)
        hexInput.setText(hex(currentColor))
        hexInput.addTextChangedListener(sourceWatcher("hex"))
        content.addView(hexInput)
        content.addView(Ui.space(context, 8))
        val rgbRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        redInput = input(context, "R", InputType.TYPE_CLASS_NUMBER)
        greenInput = input(context, "G", InputType.TYPE_CLASS_NUMBER)
        blueInput = input(context, "B", InputType.TYPE_CLASS_NUMBER)
        alphaInput = input(context, "A", InputType.TYPE_CLASS_NUMBER)
        for ((index, field) in listOf(redInput, greenInput, blueInput, alphaInput).withIndex()) {
            field.addTextChangedListener(sourceWatcher("rgb"))
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (index > 0) params.leftMargin = Ui.dp(context, 6)
            field.layoutParams = params
            rgbRow.addView(field)
        }
        content.addView(rgbRow)
        content.addView(Ui.space(context, 12))
        content.addView(Ui.caption(context, "Custom palette"))
        val palette = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Ui.dp(context, 8), 0, 0)
        }
        val defaults = listOf(
            Color.WHITE, Color.BLACK, Color.rgb(255, 82, 82), Color.rgb(255, 193, 7),
            Color.rgb(76, 175, 80), Color.rgb(33, 150, 243), Color.rgb(156, 39, 176),
            Ui.ACCENT, Ui.CYAN
        )
        val colors = (defaults + paletteStore.colors()).distinct()
        for (color in colors) palette.addView(swatch(color))
        val paletteScroll = HorizontalScrollView(context)
        paletteScroll.addView(palette)
        content.addView(paletteScroll)
        content.addView(Ui.space(context, 8))
        content.addView(Ui.button(context, "Add current color") {
            paletteStore.add(currentColor)
            if (currentColor !in colors) palette.addView(swatch(currentColor))
        })

        val scroll = ScrollView(context)
        scroll.addView(content)
        val dialog = AlertDialog.Builder(context)
            .setTitle("Choose color")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        updateFields()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (applyInput()) {
                    onColorSelected(currentColor)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun input(context: Context, hint: String, type: Int): EditText = EditText(context).apply {
        this.hint = hint
        inputType = type
        setSingleLine(true)
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        background = Ui.rounded(Ui.SURFACE_ALT, 10f, context)
        setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
        textSize = 15f
    }

    private fun sourceWatcher(source: String) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            if (!updating) inputSource = source
        }
        override fun afterTextChanged(s: Editable?) {}
    }

    private fun updateFields() {
        if (!::hexInput.isInitialized) return
        updating = true
        wheel.setColor(currentColor)
        hexInput.setText(hex(currentColor))
        redInput.setText(Color.red(currentColor).toString())
        greenInput.setText(Color.green(currentColor).toString())
        blueInput.setText(Color.blue(currentColor).toString())
        alphaInput.setText(Color.alpha(currentColor).toString())
        updating = false
    }

    private fun applyInput(): Boolean {
        val parsed = when (inputSource) {
            "hex" -> parseHex(hexInput.text.toString())
            "rgb" -> parseRgb()
            else -> currentColor
        } ?: run {
            hexInput.error = "Enter #RRGGBB or #AARRGGBB"
            return false
        }
        currentColor = parsed
        return true
    }

    private fun parseRgb(): Int? {
        val values = listOf(redInput, greenInput, blueInput, alphaInput).map { it.text.toString().toIntOrNull() }
        if (values.any { value -> value == null || value < 0 || value > 255 }) {
            redInput.error = "Use values from 0 to 255"
            return null
        }
        return Color.argb(values[3]!!, values[0]!!, values[1]!!, values[2]!!)
    }

    private fun swatch(color: Int): View = View(context).apply {
        val side = Ui.dp(context, 34)
        layoutParams = LinearLayout.LayoutParams(side, side).apply {
            rightMargin = Ui.dp(context, 7)
        }
        background = Ui.rounded(color, 9f, context)
        setOnClickListener {
            currentColor = color
            inputSource = "wheel"
            updateFields()
        }
    }

    private fun hex(color: Int): String = String.format(Locale.US, "#%08X", color)

    private fun parseHex(value: String): Int? {
        val digits = value.trim().removePrefix("#")
        if (digits.length != 6 && digits.length != 8) return null
        val parsed = digits.toLongOrNull(16) ?: return null
        return if (digits.length == 6) (0xff000000L or parsed).toInt() else parsed.toInt()
    }
}
