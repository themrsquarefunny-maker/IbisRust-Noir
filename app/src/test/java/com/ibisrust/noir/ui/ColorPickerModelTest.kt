package com.ibisrust.noir.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorPickerModelTest {
    @Test
    fun `wheel and diamond changes stay synchronized`() {
        val model = ColorPickerModel(0xff336699.toInt())
        assertTrue(model.setHue(120f))
        assertTrue(model.setSaturation(0.5f))
        assertTrue(model.setValue(0.75f))
        assertEquals(model.color, ColorMath.hsvToArgb(120f, 0.5f, 0.75f, 255))

        assertTrue(model.setRgb(255, 0, 0, 128))
        assertEquals(0f, model.hue, 0.001f)
        assertEquals(1f, model.saturation, 0.001f)
        assertEquals(1f, model.value, 0.001f)
        assertEquals(128, model.alpha)
        assertEquals(0x80ff0000.toInt(), model.color)
    }

    @Test
    fun `gray and black edits preserve the selected hue`() {
        val model = ColorPickerModel(0xffff0000.toInt())
        model.setHue(210f)
        model.setSaturation(0f)
        assertEquals(210f, model.hue, 0.001f)
        model.setValue(0f)
        assertEquals(210f, model.hue, 0.001f)
        model.setSaturation(1f)
        model.setValue(1f)
        assertEquals(ColorMath.hsvToArgb(210f, 1f, 1f), model.color)
    }

    @Test
    fun `hex and alpha updates affect the same model`() {
        val model = ColorPickerModel(0xff000000.toInt())
        assertTrue(model.setHex("#80445566"))
        assertEquals(0x80445566.toInt(), model.color)
        assertEquals(128, model.alpha)
        assertTrue(model.setAlpha(255))
        assertEquals(0xff445566.toInt(), model.color)
        assertFalse(model.setAlpha(255))
        assertEquals(model.previousColor, 0xff000000.toInt())
    }

    @Test
    fun `achromatic rgb and hex edits preserve the selected hue`() {
        val model = ColorPickerModel(0xffff0000.toInt())
        model.setHue(210f)
        model.setRgb(128, 128, 128)
        assertEquals(210f, model.hue, 0.001f)
        model.setHex("#000000")
        assertEquals(210f, model.hue, 0.001f)
        model.setValue(1f)
        model.setSaturation(1f)
        assertEquals(ColorMath.hsvToArgb(210f, 1f, 1f), model.color)
    }

    @Test
    fun `rgb hex and alpha edits retain exact channels`() {
        val model = ColorPickerModel(0xff112233.toInt())
        assertTrue(model.setRgb(51, 102, 153, 127))
        assertEquals(0x7f336699.toInt(), model.color)
        assertEquals(127, model.alpha)
        assertTrue(model.setAlpha(64))
        assertEquals(0x40336699.toInt(), model.color)
        assertTrue(model.setHex("#80445566"))
        assertEquals(0x80445566.toInt(), model.color)
        assertEquals(68, ColorMath.red(model.color))
        assertEquals(85, ColorMath.green(model.color))
        assertEquals(102, ColorMath.blue(model.color))
    }

    @Test
    fun `invalid values are clamped or rejected`() {
        val model = ColorPickerModel(0xffffffff.toInt())
        model.setHsv(720f, 2f, -1f, 999)
        assertEquals(0f, model.hue, 0.001f)
        assertEquals(1f, model.saturation, 0.001f)
        assertEquals(0f, model.value, 0.001f)
        assertEquals(255, model.alpha)
        assertFalse(model.setHex("not-a-color"))
    }
}
