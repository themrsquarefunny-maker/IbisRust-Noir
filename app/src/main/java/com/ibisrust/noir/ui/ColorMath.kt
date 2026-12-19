package com.ibisrust.noir.ui

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** HSV value used by the picker model. Hue is degrees, saturation/value are 0..1. */
data class Hsv(val hue: Float, val saturation: Float, val value: Float, val alpha: Int)

/** Android-independent color conversions so they can be tested on the host JVM. */
object ColorMath {
    fun clampByte(value: Int): Int = value.coerceIn(0, 255)

    fun clampUnit(value: Float): Float = if (value.isNaN()) 0f else value.coerceIn(0f, 1f)

    fun normalizeHue(value: Float): Float {
        if (value.isNaN() || value.isInfinite()) return 0f
        val normalized = value % 360f
        val result = if (normalized < 0f) normalized + 360f else normalized
        return if (result >= 360f) 0f else result
    }

    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        (clampByte(alpha) shl 24) or
            (clampByte(red) shl 16) or
            (clampByte(green) shl 8) or
            clampByte(blue)

    fun alpha(color: Int): Int = (color ushr 24) and 0xff
    fun red(color: Int): Int = (color ushr 16) and 0xff
    fun green(color: Int): Int = (color ushr 8) and 0xff
    fun blue(color: Int): Int = color and 0xff

    fun hsvToArgb(hue: Float, saturation: Float, value: Float, alpha: Int = 255): Int {
        val h = normalizeHue(hue)
        val s = clampUnit(saturation)
        val v = clampUnit(value)
        val chroma = v * s
        val hueSection = h / 60f
        val x = chroma * (1f - abs(hueSection % 2f - 1f))
        val m = v - chroma
        var red = 0f
        var green = 0f
        var blue = 0f
        when {
            hueSection < 1f -> {
                red = chroma
                green = x
            }
            hueSection < 2f -> {
                red = x
                green = chroma
            }
            hueSection < 3f -> {
                green = chroma
                blue = x
            }
            hueSection < 4f -> {
                green = x
                blue = chroma
            }
            hueSection < 5f -> {
                red = x
                blue = chroma
            }
            else -> {
                red = chroma
                blue = x
            }
        }
        return argb(
            alpha,
            channelToByte(red + m),
            channelToByte(green + m),
            channelToByte(blue + m)
        )
    }

    fun argbToHsv(color: Int): Hsv {
        val r = red(color) / 255f
        val g = green(color) / 255f
        val b = blue(color) / 255f
        val maximum = max(r, max(g, b))
        val minimum = min(r, min(g, b))
        val delta = maximum - minimum
        val hue = when {
            delta <= 0.000001f -> 0f
            maximum == r -> 60f * (((g - b) / delta) % 6f)
            maximum == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        return Hsv(
            normalizeHue(hue),
            if (maximum <= 0f) 0f else delta / maximum,
            maximum,
            alpha(color)
        )
    }

    fun parseHex(value: String): Int? {
        val digits = value.trim().removePrefix("#")
        if (digits.length != 6 && digits.length != 8) return null
        if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val parsed = digits.toLongOrNull(16) ?: return null
        return if (digits.length == 6) (0xff000000L or parsed).toInt() else parsed.toInt()
    }

    fun hex(color: Int): String = String.format(Locale.US, "#%08X", color)

    private fun channelToByte(value: Float): Int = (value * 255f + 0.5f).toInt().coerceIn(0, 255)
}
