package com.ibisrust.noir.ui

/**
 * Single source of truth for all color-picker controls. It deliberately has no
 * Android dependencies, making conversion and synchronization testable on JVM.
 *
 * HSV controls derive an ARGB color. RGB, HEX, and alpha edits retain their exact
 * ARGB channels instead of round-tripping through floating-point HSV values.
 */
class ColorPickerModel(initialColor: Int) {
    var hue: Float = 0f
        private set
    var saturation: Float = 0f
        private set
    var value: Float = 0f
        private set
    var alpha: Int = 255
        private set
    var color: Int = initialColor
        private set

    /** The color with which this editing session was opened. */
    val previousColor: Int = initialColor

    init {
        val initial = ColorMath.argbToHsv(initialColor)
        hue = initial.hue
        saturation = initial.saturation
        value = initial.value
        alpha = initial.alpha
    }

    fun setHue(newHue: Float): Boolean =
        setHsv(newHue, saturation, value, alpha)

    fun setSaturation(newSaturation: Float): Boolean =
        setHsv(hue, newSaturation, value, alpha)

    fun setValue(newValue: Float): Boolean =
        setHsv(hue, saturation, newValue, alpha)

    fun setAlpha(newAlpha: Int): Boolean {
        val normalized = ColorMath.clampByte(newAlpha)
        if (normalized == alpha) return false
        alpha = normalized
        // Changing opacity must not alter the RGB channels through an HSV round trip.
        color = ColorMath.argb(normalized, ColorMath.red(color), ColorMath.green(color), ColorMath.blue(color))
        return true
    }

    fun setHsv(newHue: Float, newSaturation: Float, newValue: Float, newAlpha: Int = alpha): Boolean {
        val normalizedHue = ColorMath.normalizeHue(newHue)
        val normalizedSaturation = ColorMath.clampUnit(newSaturation)
        val normalizedValue = ColorMath.clampUnit(newValue)
        val normalizedAlpha = ColorMath.clampByte(newAlpha)
        if (normalizedHue == hue && normalizedSaturation == saturation &&
            normalizedValue == value && normalizedAlpha == alpha
        ) return false
        hue = normalizedHue
        saturation = normalizedSaturation
        value = normalizedValue
        alpha = normalizedAlpha
        color = ColorMath.hsvToArgb(hue, saturation, value, alpha)
        return true
    }

    fun setRgb(red: Int, green: Int, blue: Int, newAlpha: Int = alpha, preserveHue: Boolean = true): Boolean {
        val rgb = ColorMath.argb(newAlpha, red, green, blue)
        val hsv = ColorMath.argbToHsv(rgb)
        val nextHue = if (preserveHue && (hsv.saturation <= 0f || hsv.value <= 0f)) hue else hsv.hue
        val changed = rgb != color || nextHue != hue || hsv.saturation != saturation ||
            hsv.value != value || hsv.alpha != alpha
        if (!changed) return false
        hue = nextHue
        saturation = hsv.saturation
        value = hsv.value
        alpha = hsv.alpha
        color = rgb
        return true
    }

    fun setColor(newColor: Int, preserveHue: Boolean = false): Boolean = setRgb(
        ColorMath.red(newColor), ColorMath.green(newColor), ColorMath.blue(newColor),
        ColorMath.alpha(newColor), preserveHue
    )

    fun setHex(value: String): Boolean {
        val parsed = ColorMath.parseHex(value) ?: return false
        return setColor(parsed, preserveHue = true)
    }

    fun pureHueColor(): Int = ColorMath.hsvToArgb(hue, 1f, 1f, 255)
}
