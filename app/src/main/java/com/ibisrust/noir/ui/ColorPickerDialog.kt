package com.ibisrust.noir.ui

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.ibisrust.noir.data.PaletteStore

/** Native, dependency-free color editor with synchronized HSB, RGB, and palette controls. */
class ColorPickerDialog(
    private val context: Context,
    initialColor: Int,
    private val onColorSelected: (Int) -> Unit
) {
    private enum class PickerTab(val label: String) {
        HSB("HSB"), RGB("RGB"), PALETTE("Palette")
    }

    private data class PaletteEntry(val view: ColorSwatchView, val color: Int)

    private val paletteStore = PaletteStore(context)
    private val model = ColorPickerModel(initialColor)
    private val rgbControls = ArrayList<ChannelControl>(3)
    private val hsvControls = ArrayList<ChannelControl>(3)
    private val tabButtons = HashMap<PickerTab, Button>()
    private val customEntries = ArrayList<PaletteEntry>()
    private val recentEntries = ArrayList<PaletteEntry>()

    private var activeTab = PickerTab.HSB
    private var updating = false
    private var hexDirty = false
    private var savedCustomColors: List<Int> = emptyList()
    private var recentColors: List<Int> = emptyList()
    private var palettesDirty = true
    private var hexCacheColor: Int? = null
    private var hexCacheValue = ""
    private var describedHue = -1
    private var describedSaturation = -1
    private var describedValue = -1
    private var describedAlpha = -1
    private lateinit var dialog: AlertDialog
    private lateinit var wheel: ColorWheelView
    private lateinit var saturationValue: SaturationValueView
    private lateinit var currentPreview: ColorSwatchView
    private lateinit var previousPreview: ColorSwatchView
    private lateinit var hexInput: EditText
    private lateinit var hsbContent: LinearLayout
    private lateinit var rgbContent: LinearLayout
    private lateinit var paletteContent: LinearLayout
    private lateinit var customPaletteGrid: GridLayout
    private lateinit var recentPaletteGrid: GridLayout
    private lateinit var removeCustomButton: Button
    private lateinit var clearRecentButton: Button
    private lateinit var opacityValue: TextView
    private lateinit var opacitySlider: OpacitySliderView

    fun show() {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BACKGROUND)
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }
        content.addView(buildPreviewRow())
        content.addView(Ui.space(context, 10))
        hexInput = textInput("HEX  #AARRGGBB", hex(model.color))
        hexInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val parsed = ColorMath.parseHex(s?.toString().orEmpty()) ?: return
                hexDirty = true
                model.setColor(parsed, preserveHue = true)
                syncControls(hexInput, preserveSource = true)
            }
        })
        hexInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus || updating) return@setOnFocusChangeListener
            val parsed = ColorMath.parseHex(hexInput.text.toString())
            if (parsed != null) {
                hexDirty = true
                model.setColor(parsed, preserveHue = true)
                syncControls(hexInput)
            } else if (hexDirty) {
                hexInput.error = "Enter #RRGGBB or #AARRGGBB"
            }
        }
        content.addView(hexInput)
        content.addView(Ui.space(context, 10))
        content.addView(buildTabs())
        content.addView(Ui.space(context, 10))

        hsbContent = buildHsbContent()
        rgbContent = buildRgbContent()
        paletteContent = buildPaletteContent()
        val tabHost = FrameLayout(context)
        for (view in listOf(hsbContent, rgbContent, paletteContent)) {
            tabHost.addView(view, FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        content.addView(tabHost)
        content.addView(Ui.space(context, 10))
        content.addView(buildOpacityControls())

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            setBackgroundColor(Ui.BACKGROUND)
            addView(content)
        }
        dialog = AlertDialog.Builder(context)
            .setTitle("Color picker")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(Ui.rounded(Ui.BACKGROUND, 16, context))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (!applyInputs()) return@setOnClickListener
                val selected = model.color
                paletteStore.recordRecent(selected)
                onColorSelected(selected)
                dialog.dismiss()
            }
        }
        selectTab(PickerTab.HSB)
        syncControls()
        renderPalettes()
        dialog.show()
    }

    private fun buildPreviewRow(): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(previewBlock("Current", true))
        row.addView(Ui.horizontalSpace(context, 18))
        row.addView(previewBlock("Previous", false))
        return row
    }

    private fun previewBlock(label: String, current: Boolean): LinearLayout {
        val color = if (current) model.color else model.previousColor
        val swatch = ColorSwatchView(context)
        swatch.layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        swatch.setColor(color)
        swatch.contentDescription = "$label color ${hex(color)}"
        if (current) currentPreview = swatch else previousPreview = swatch
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(Ui.caption(context, label))
            addView(Ui.space(context, 4))
            addView(swatch)
        }
    }

    private fun buildTabs(): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (tab in PickerTab.values()) {
            val button = Ui.button(context, tab.label) { selectTab(tab) }
            button.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (tab.ordinal < PickerTab.values().lastIndex) rightMargin = dp(6)
            }
            tabButtons[tab] = button
            row.addView(button)
        }
        return row
    }

    private fun buildHsbContent(): LinearLayout {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val selectors = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        wheel = ColorWheelView(context)
        wheel.layoutParams = LinearLayout.LayoutParams(0, dp(190), 1f)
        wheel.onHueChanged = { newHue ->
            if (!updating) {
                model.setHue(newHue)
                syncControls(wheel)
            }
        }
        saturationValue = SaturationValueView(context)
        saturationValue.layoutParams = LinearLayout.LayoutParams(0, dp(190), 1f)
        saturationValue.onSelectionChanged = { newSaturation, newValue ->
            if (!updating) {
                model.setHsv(model.hue, newSaturation, newValue, model.alpha)
                syncControls(saturationValue)
            }
        }
        selectors.addView(wheel)
        selectors.addView(Ui.horizontalSpace(context, 8))
        selectors.addView(saturationValue)
        container.addView(selectors)
        container.addView(Ui.caption(context, "Hue  •  Saturation / value"))
        container.addView(Ui.space(context, 8))
        hsvControls += ChannelControl("H", 360, hsvValue(0)) { value, source, preserve ->
            changeHsv(0, value, source, preserve)
        }
        hsvControls += ChannelControl("S", 100, hsvValue(1)) { value, source, preserve ->
            changeHsv(1, value, source, preserve)
        }
        hsvControls += ChannelControl("B", 100, hsvValue(2)) { value, source, preserve ->
            changeHsv(2, value, source, preserve)
        }
        for (control in hsvControls) container.addView(control.container)
        return container
    }

    private fun buildRgbContent(): LinearLayout {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        container.addView(Ui.caption(context, "Drag a slider or edit its numeric value"))
        container.addView(Ui.space(context, 6))
        val labels = listOf("R", "G", "B")
        for (index in labels.indices) {
            val control = ChannelControl(labels[index], 255, channelValue(index)) { value, source, preserve ->
                changeRgb(index, value, source, preserve)
            }
            rgbControls += control
            container.addView(control.container)
        }
        return container
    }

    private fun buildPaletteContent(): LinearLayout {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        container.addView(Ui.text(context, "Custom palette", 16, Ui.TEXT, true))
        container.addView(Ui.caption(context, "Tap a color to select it; add or remove custom colors below."))
        customPaletteGrid = paletteGrid()
        container.addView(customPaletteGrid)
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val addButton = Ui.button(context, "Add current", primary = true, compact = true) {
            if (!paletteStore.add(model.color)) {
                Toast.makeText(context, "Color is already saved or the palette is full", Toast.LENGTH_SHORT).show()
            }
            renderPalettes()
        }
        addButton.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(4)
        }
        actions.addView(addButton)
        removeCustomButton = Ui.button(context, "Remove", compact = true) {
            if (!paletteStore.remove(model.color)) {
                Toast.makeText(context, "Select a custom color first", Toast.LENGTH_SHORT).show()
            }
            renderPalettes()
        }
        removeCustomButton.contentDescription = "Remove selected custom color"
        removeCustomButton.layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        )
        actions.addView(removeCustomButton)
        container.addView(actions)
        container.addView(Ui.space(context, 14))
        val recentHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val recentTitle = Ui.text(context, "Recent colors", 16, Ui.TEXT, true)
        recentTitle.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        recentHeader.addView(recentTitle)
        clearRecentButton = Ui.button(context, "Clear", compact = true) {
            paletteStore.clearRecent()
            renderPalettes()
        }
        recentHeader.addView(clearRecentButton)
        container.addView(recentHeader)
        recentPaletteGrid = paletteGrid()
        container.addView(recentPaletteGrid)
        return container
    }

    private fun buildOpacityControls(): LinearLayout {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = Ui.text(context, "Opacity", 14f, Ui.TEXT, true)
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        header.addView(title)
        opacityValue = Ui.badge(context, opacityLabel(model.alpha))
        header.addView(opacityValue)
        container.addView(header)
        container.addView(Ui.space(context, 6))
        opacitySlider = OpacitySliderView(context)
        opacitySlider.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
        )
        opacitySlider.onOpacityChanged = { value -> changeOpacity(value, opacitySlider, false) }
        container.addView(opacitySlider)
        return container
    }

    private fun opacityLabel(alpha: Int): String {
        val percent = Math.round(alpha * 100f / 255f)
        return "$alpha · $percent%"
    }

    private fun paletteGrid(): GridLayout = GridLayout(context).apply {
        val metrics = resources.displayMetrics
        columnCount = if (metrics.widthPixels / metrics.density >= 420f) 6 else 4
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun selectTab(tab: PickerTab) {
        activeTab = tab
        if (::hsbContent.isInitialized) hsbContent.visibility = if (tab == PickerTab.HSB) View.VISIBLE else View.GONE
        if (::rgbContent.isInitialized) rgbContent.visibility = if (tab == PickerTab.RGB) View.VISIBLE else View.GONE
        if (::paletteContent.isInitialized) paletteContent.visibility = if (tab == PickerTab.PALETTE) View.VISIBLE else View.GONE
        for ((type, button) in tabButtons) {
            val selected = type == tab
            button.background = Ui.rounded(if (selected) Ui.ACCENT_DARK else Ui.SURFACE_ALT, 10, context)
            button.setTextColor(if (selected) Color.WHITE else Ui.TEXT)
        }
        if (tab == PickerTab.PALETTE && ::customPaletteGrid.isInitialized) {
            if (palettesDirty) renderPalettes() else updatePaletteSelection()
        }
    }

    private fun changeHsv(index: Int, value: Int, source: Any?, preserveSource: Boolean) {
        if (updating) return
        when (index) {
            0 -> model.setHue(value.toFloat())
            1 -> model.setSaturation(value / 100f)
            2 -> model.setValue(value / 100f)
        }
        syncControls(source, preserveSource)
    }

    private fun changeRgb(index: Int, value: Int, source: Any?, preserveSource: Boolean) {
        if (updating) return
        val red = if (index == 0) value else ColorMath.red(model.color)
        val green = if (index == 1) value else ColorMath.green(model.color)
        val blue = if (index == 2) value else ColorMath.blue(model.color)
        model.setRgb(red, green, blue, model.alpha, preserveHue = true)
        syncControls(source, preserveSource)
    }

    private fun changeOpacity(value: Int, source: Any?, preserveSource: Boolean) {
        if (updating) return
        model.setAlpha(value)
        syncControls(source, preserveSource)
    }

    private fun selectColor(color: Int, source: Any?) {
        if (updating) return
        model.setColor(color, preserveHue = true)
        syncControls(source)
    }

    private fun channelValue(index: Int): Int = when (index) {
        0 -> ColorMath.red(model.color)
        1 -> ColorMath.green(model.color)
        else -> ColorMath.blue(model.color)
    }

    private fun hsvValue(index: Int): Int = when (index) {
        0 -> Math.round(model.hue).coerceIn(0, 360)
        1 -> Math.round(model.saturation * 100f).coerceIn(0, 100)
        else -> Math.round(model.value * 100f).coerceIn(0, 100)
    }

    /**
     * Updates every control from the model. The editor which originated an edit keeps
     * its text while focused; all other editors are normalized to the new value.
     */
    private fun syncControls(source: Any? = null, preserveSource: Boolean = false) {
        updating = true
        try {
            val hueValue = hsvValue(0)
            val saturationPercent = hsvValue(1)
            val valuePercent = hsvValue(2)
            wheel.setHue(model.hue)
            saturationValue.setSelection(model.hue, model.saturation, model.value)
            if (describedHue != hueValue) {
                wheel.contentDescription = "Hue $hueValue degrees"
                describedHue = hueValue
            }
            if (describedSaturation != saturationPercent || describedValue != valuePercent) {
                saturationValue.contentDescription =
                    "Saturation $saturationPercent percent, value $valuePercent percent"
                describedSaturation = saturationPercent
                describedValue = valuePercent
            }
            if (currentPreview.color != model.color) {
                currentPreview.setColor(model.color)
                currentPreview.contentDescription = "Current color ${hex(model.color)}"
            }

            val preserveHex = preserveSource && source === hexInput && hexInput.hasFocus()
            if (!preserveHex) {
                val formattedHex = hex(model.color)
                if (hexInput.text.toString() != formattedHex) hexInput.setText(formattedHex)
                hexInput.error = null
                hexDirty = false
            }
            for (index in rgbControls.indices) {
                val control = rgbControls[index]
                control.setValue(channelValue(index), preserveSource && source === control)
            }
            for (index in hsvControls.indices) {
                val control = hsvControls[index]
                control.setValue(hsvValue(index), preserveSource && source === control)
            }
            val opacityText = opacityLabel(model.alpha)
            if (opacityValue.text?.toString() != opacityText) opacityValue.text = opacityText
            opacitySlider.setValues(model.color, model.alpha)
            if (describedAlpha != model.alpha) {
                opacitySlider.contentDescription = "Opacity ${model.alpha} of 255"
                describedAlpha = model.alpha
            }
            if (activeTab == PickerTab.PALETTE) updatePaletteSelection()
        } finally {
            updating = false
        }
    }

    private fun applyInputs(): Boolean {
        var valid = true
        // Only the visible tab can block Apply; hidden editors are normalized afterwards.
        val activeControls = when (activeTab) {
            PickerTab.HSB -> hsvControls
            PickerTab.RGB -> rgbControls
            PickerTab.PALETTE -> emptyList()
        }
        for (control in activeControls) {
            if (control.validate() == null) valid = false
        }
        val parsed = ColorMath.parseHex(hexInput.text.toString())
        if (parsed == null) {
            hexInput.error = "Enter #RRGGBB or #AARRGGBB"
            valid = false
        } else {
            hexInput.error = null
            if (hexDirty && parsed != model.color) model.setColor(parsed, preserveHue = true)
        }
        if (!valid) return false
        syncControls()
        return true
    }

    private fun renderPalettes() {
        if (!::customPaletteGrid.isInitialized || !::recentPaletteGrid.isInitialized) return
        savedCustomColors = paletteStore.colors()
        recentColors = paletteStore.recentColors()
        renderPaletteGrid(customPaletteGrid, (DEFAULT_COLORS + savedCustomColors).distinct(), customEntries)
        renderPaletteGrid(recentPaletteGrid, recentColors, recentEntries)
        palettesDirty = false
        updatePaletteSelection()
    }

    private fun renderPaletteGrid(grid: GridLayout, colors: List<Int>, entries: ArrayList<PaletteEntry>) {
        grid.removeAllViews()
        entries.clear()
        if (colors.isEmpty()) {
            grid.addView(Ui.caption(context, "No colors yet. Apply a color to add it to recent colors."))
            return
        }
        for (color in colors) {
            val swatch = ColorSwatchView(context)
            val side = dp(42)
            swatch.layoutParams = GridLayout.LayoutParams().apply {
                width = side
                height = side
                setMargins(0, 0, dp(6), dp(6))
            }
            swatch.setColor(color)
            swatch.setSelectedState(color == model.color)
            swatch.contentDescription = ColorMath.hex(color)
            swatch.isFocusable = true
            swatch.setOnClickListener { selectColor(color, swatch) }
            grid.addView(swatch)
            entries += PaletteEntry(swatch, color)
        }
    }

    private fun updatePaletteSelection() {
        if (!::removeCustomButton.isInitialized) return
        updatePaletteEntries(customEntries)
        updatePaletteEntries(recentEntries)
        removeCustomButton.isEnabled = savedCustomColors.contains(model.color)
        removeCustomButton.alpha = if (removeCustomButton.isEnabled) 1f else 0.45f
        if (::clearRecentButton.isInitialized) {
            clearRecentButton.isEnabled = recentColors.isNotEmpty()
            clearRecentButton.alpha = if (clearRecentButton.isEnabled) 1f else 0.45f
        }
    }

    private fun updatePaletteEntries(entries: List<PaletteEntry>) {
        for (entry in entries) entry.view.setSelectedState(entry.color == model.color)
    }

    private fun textInput(hint: String, value: String): EditText = EditText(context).apply {
        this.hint = hint
        setText(value)
        inputType = InputType.TYPE_CLASS_TEXT
        setSingleLine(true)
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        typeface = android.graphics.Typeface.MONOSPACE
        letterSpacing = 0.08f
        background = Ui.rounded(Ui.SURFACE_ALT, 10, context)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        textSize = 15f
    }

    private fun dp(value: Int): Int = Ui.dp(context, value)

    private fun hex(color: Int): String {
        if (hexCacheColor != color) {
            hexCacheColor = color
            hexCacheValue = ColorMath.hex(color)
        }
        return hexCacheValue
    }

    /** One compact row: label, -/value/+ stepper, and a slider, all bound to the model. */
    private inner class ChannelControl(
        label: String,
        private val maximum: Int,
        initialValue: Int,
        labelWidthDp: Int = 28,
        private val onValueChanged: (Int, ChannelControl, Boolean) -> Unit
    ) {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        private var internalUpdate = false
        private var currentValue = initialValue.coerceIn(0, maximum)
        private val seek: SeekBar = SeekBar(context).apply {
            max = maximum
            setProgressTintList(ColorStateList.valueOf(Ui.ACCENT))
            setThumbTintList(ColorStateList.valueOf(Ui.ACCENT))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && !internalUpdate) {
                        onValueChanged(progress, this@ChannelControl, false)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        private val valueInput: EditText = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setSelectAllOnFocus(true)
            gravity = Gravity.CENTER
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
            background = Ui.rounded(Ui.SURFACE_ALT, 8, context)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            textSize = 14f
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (internalUpdate) return
                    val parsed = s?.toString()?.toIntOrNull()
                    if (parsed != null && parsed in 0..maximum) {
                        onValueChanged(parsed, this@ChannelControl, true)
                    }
                }
            })
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus || internalUpdate) return@setOnFocusChangeListener
                val parsed = this@apply.text.toString().toIntOrNull()
                if (parsed != null && parsed in 0..maximum) {
                    onValueChanged(parsed, this@ChannelControl, false)
                } else {
                    setValue(currentValue, force = true)
                }
            }
        }

        init {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(2))
            }
            val labelView = Ui.text(context, label, 14, Ui.TEXT, true)
            labelView.layoutParams = LinearLayout.LayoutParams(
                dp(labelWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT
            )
            row.addView(labelView)
            row.addView(compactButton("−", "Decrease $label") { changeBy(-1) })
            valueInput.layoutParams = LinearLayout.LayoutParams(dp(50), dp(36)).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            }
            row.addView(valueInput)
            row.addView(compactButton("+", "Increase $label") { changeBy(1) })
            seek.layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { leftMargin = dp(8) }
            row.addView(seek)
            container.addView(row)
            setValue(initialValue)
        }

        fun setValue(newValue: Int, preserveEditor: Boolean = false, force: Boolean = false) {
            val clamped = newValue.coerceIn(0, maximum)
            currentValue = clamped
            internalUpdate = true
            try {
                if (seek.progress != clamped) seek.progress = clamped
                val text = clamped.toString()
                val preserve = preserveEditor && valueInput.hasFocus() && !force
                if (!preserve && valueInput.text.toString() != text) valueInput.setText(text)
                if (!preserve) valueInput.error = null
            } finally {
                internalUpdate = false
            }
        }

        fun validate(): Int? {
            val parsed = valueInput.text.toString().toIntOrNull()
            if (parsed == null || parsed !in 0..maximum) {
                valueInput.error = "Use 0 to $maximum"
                return null
            }
            valueInput.error = null
            return parsed
        }

        private fun changeBy(delta: Int) {
            val next = (currentValue + delta).coerceIn(0, maximum)
            setValue(next, force = true)
            onValueChanged(next, this@ChannelControl, false)
        }

        private fun compactButton(label: String, description: String, action: () -> Unit): Button =
            Ui.button(context, label, compact = true, onClick = action).apply {
                contentDescription = description
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                minHeight = dp(36)
                minWidth = dp(36)
                setPadding(0, 0, 0, 0)
                textSize = 16f
            }
    }

    companion object {
        private val DEFAULT_COLORS = listOf(
            Color.WHITE, Color.BLACK, Color.rgb(255, 82, 82), Color.rgb(255, 193, 7),
            Color.rgb(76, 175, 80), Color.rgb(33, 150, 243), Color.rgb(156, 39, 176),
            Ui.ACCENT, Ui.CYAN
        )
    }
}
