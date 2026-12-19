package com.ibisrust.noir.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.ibisrust.noir.model.EditorDocument
import com.ibisrust.noir.model.EditorState

object CanvasDialogs {
    fun newCanvas(context: Context, onCreate: (Int, Int, Int) -> Unit) {
        var background = Color.TRANSPARENT
        val width = input(context, "Width", "1024")
        val height = input(context, "Height", "1024")
        val backgroundRow = backgroundRow(context, background)
        val content = form(context, width, height, backgroundRow)
        val dialog = AlertDialog.Builder(context)
            .setTitle("New canvas")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create", null)
            .create()
        backgroundRow.row.setOnClickListener {
            ColorPickerDialog(context, background) { color ->
                background = color
                updateBackground(backgroundRow, color)
            }.show()
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val w = width.text.toString().toIntOrNull()
                val h = height.text.toString().toIntOrNull()
                if (w == null || h == null || !validDimensions(w, h)) {
                    width.error = "Enter valid dimensions"
                    height.error = "Enter valid dimensions"
                    return@setOnClickListener
                }
                onCreate(w, h, background)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    fun resize(context: Context, state: EditorState, onResize: (Int, Int, Int) -> Unit) {
        var background = state.backgroundColor
        val width = input(context, "Width", state.width.toString())
        val height = input(context, "Height", state.height.toString())
        val backgroundRow = backgroundRow(context, background)
        val content = form(context, width, height, backgroundRow)
        val dialog = AlertDialog.Builder(context)
            .setTitle("Resize canvas")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        backgroundRow.row.setOnClickListener {
            ColorPickerDialog(context, background) { color ->
                background = color
                updateBackground(backgroundRow, color)
            }.show()
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val w = width.text.toString().toIntOrNull()
                val h = height.text.toString().toIntOrNull()
                if (w == null || h == null || !validDimensions(w, h)) {
                    width.error = "Use dimensions from 16 to 8192"
                    return@setOnClickListener
                }
                onResize(w, h, background)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    fun exportPng(context: Context, defaultName: String, onExport: (Boolean) -> Unit) {
        val transparent = CheckBox(context).apply {
            text = "Transparent PNG (ignore canvas background)"
            isChecked = true
            setTextColor(Ui.TEXT)
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 24), Ui.dp(context, 16), Ui.dp(context, 24), Ui.dp(context, 8))
            addView(Ui.caption(context, "Save ${defaultName.ifBlank { "canvas" }} as a PNG"))
            addView(Ui.space(context, 12))
            addView(transparent)
        }
        AlertDialog.Builder(context)
            .setTitle("Export PNG")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Choose file") { _, _ -> onExport(transparent.isChecked) }
            .show()
    }

    fun rename(context: Context, current: String, onRename: (String) -> Unit) {
        val name = input(context, "Project name", current)
        name.inputType = InputType.TYPE_CLASS_TEXT
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 24), Ui.dp(context, 16), Ui.dp(context, 24), Ui.dp(context, 8))
            addView(name)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle("Project name")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = name.text.toString().trim()
                if (value.isEmpty()) {
                    name.error = "Name cannot be empty"
                } else {
                    onRename(value)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    /** A checkerboard-backed background selector: swatch plus a readable name. */
    private class BackgroundRow(val row: LinearLayout, val swatch: ColorSwatchView, val label: TextView)

    private fun form(
        context: Context,
        width: EditText,
        height: EditText,
        background: BackgroundRow
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(context, 24), Ui.dp(context, 16), Ui.dp(context, 24), Ui.dp(context, 8))
        addView(Ui.caption(context, "Canvas size in pixels"))
        addView(Ui.space(context, 8))
        val sizes = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        width.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        sizes.addView(width)
        sizes.addView(Ui.text(context, "×", 16f, Ui.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = Ui.dp(context, 8)
                rightMargin = Ui.dp(context, 8)
            }
        })
        height.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        sizes.addView(height)
        addView(sizes)
        addView(Ui.space(context, 12))
        addView(background.row)
    }

    private fun backgroundRow(context: Context, color: Int): BackgroundRow {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = Ui.rounded(Ui.SURFACE_ALT, 10f, context)
            setPadding(Ui.dp(context, 10), Ui.dp(context, 8), Ui.dp(context, 10), Ui.dp(context, 8))
            isClickable = true
            isFocusable = true
        }
        val swatch = ColorSwatchView(context)
        swatch.layoutParams = LinearLayout.LayoutParams(Ui.dp(context, 36), Ui.dp(context, 36))
        swatch.contentDescription = "Canvas background color"
        row.addView(swatch)
        row.addView(Ui.horizontalSpace(context, 10))
        val label = Ui.text(context, "", 14f, Ui.TEXT)
        label.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(label)
        val result = BackgroundRow(row, swatch, label)
        updateBackground(result, color)
        return result
    }

    private fun updateBackground(background: BackgroundRow, color: Int) {
        background.swatch.setColor(color)
        background.label.text = "Background: ${backgroundName(color)}"
    }

    private fun backgroundName(color: Int): String = when (color) {
        Color.TRANSPARENT -> "Transparent"
        Color.WHITE -> "White"
        Color.BLACK -> "Black"
        else -> String.format("#%08X", color)
    }

    private fun input(context: Context, hint: String, value: String): EditText = EditText(context).apply {
        this.hint = hint
        setText(value)
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_NUMBER
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        background = Ui.rounded(Ui.SURFACE_ALT, 10f, context)
        setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
    }

    private fun validDimensions(width: Int, height: Int): Boolean = try {
        EditorDocument.validateDimensions(width, height)
        true
    } catch (_: IllegalArgumentException) {
        false
    }
}
