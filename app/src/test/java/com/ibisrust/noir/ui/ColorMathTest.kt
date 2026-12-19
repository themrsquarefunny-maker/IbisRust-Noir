package com.ibisrust.noir.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {
    @Test
    fun `primary colors convert in both directions`() {
        assertEquals(0xffff0000.toInt(), ColorMath.hsvToArgb(0f, 1f, 1f))
        assertEquals(0xff00ff00.toInt(), ColorMath.hsvToArgb(120f, 1f, 1f))
        assertEquals(0xff0000ff.toInt(), ColorMath.hsvToArgb(240f, 1f, 1f))

        val red = ColorMath.argbToHsv(0xffff0000.toInt())
        assertEquals(0f, red.hue, 0.001f)
        assertEquals(1f, red.saturation, 0.001f)
        assertEquals(1f, red.value, 0.001f)
    }

    @Test
    fun `argb round trip preserves channels within rounding tolerance`() {
        val colors = listOf(0x80336699.toInt(), 0xff123456.toInt(), 0x00000000, 0xffffffff.toInt(), 0x40ff8000)
        for (color in colors) {
            val hsv = ColorMath.argbToHsv(color)
            val converted = ColorMath.hsvToArgb(hsv.hue, hsv.saturation, hsv.value, hsv.alpha)
            assertEquals(ColorMath.alpha(color), ColorMath.alpha(converted))
            assertTrue(Math.abs(ColorMath.red(color) - ColorMath.red(converted)) <= 1)
            assertTrue(Math.abs(ColorMath.green(color) - ColorMath.green(converted)) <= 1)
            assertTrue(Math.abs(ColorMath.blue(color) - ColorMath.blue(converted)) <= 1)
        }
    }

    @Test
    fun `hex parser accepts rgb and argb and rejects malformed values`() {
        assertEquals(0xffff0000.toInt(), ColorMath.parseHex("#FF0000"))
        assertEquals(0x80112233.toInt(), ColorMath.parseHex("#80112233"))
        assertEquals(0xff112233.toInt(), ColorMath.parseHex("112233"))
        assertNull(ColorMath.parseHex("#12"))
        assertNull(ColorMath.parseHex("#GG0000"))
        assertNull(ColorMath.parseHex("#1234567"))
        assertNull(ColorMath.parseHex("+12345"))
        assertNull(ColorMath.parseHex("-12345"))
    }

    @Test
    fun `hue wraps and channels clamp`() {
        assertEquals(0f, ColorMath.normalizeHue(360f), 0.001f)
        assertEquals(350f, ColorMath.normalizeHue(-10f), 0.001f)
        assertEquals(0xff010203.toInt(), ColorMath.argb(300, 1, 2, 3))
        assertEquals(0x00000000, ColorMath.argb(-1, -1, -1, -1))
        assertEquals(0f, ColorMath.clampUnit(Float.NaN), 0.001f)
    }
}
