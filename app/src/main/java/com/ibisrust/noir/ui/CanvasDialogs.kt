package com.ibisrust.noir.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import com.ibisrust.noir.model.EditorDocument
import com.ibisrust.noir.model.EditorState

object CanvasDialogs {
    fun newCanvas(context: Context, onCreate: (Int, Int, Int) -> Unit) {
        var background = Color.TRANSPARENT
        val width = input(context, "Width", "1024")
        val height = input(context, "Height", "1024")
        val backgroundButton = backgroundButton(context, background)
        val content = form(context, width, height, backgroundButton)
        val dialog = AlertDialog.Builder(context)
            .setTitle("New canvas")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create", null)
            .create()
        backgroundButton.setOnClickListener {
            ColorPickerDialog(context, background) { color ->
                background = color
                updateBackgroundButton(backgroundButton, color)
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
        val backgroundButton = backgroundButton(context, background)
        val content = form(context, width, height, backgroundButton)
        val dialog = AlertDialog.Builder(context)
            .setTitle("Resize canvas")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        backgroundButton.setOnClickListener {
            ColorPickerDialog(context, background) { color ->
                background = color
                updateBackgroundButton(backgroundButton, color)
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

    private fun form(
        context: Context,
        width: EditText,
        height: EditText,
        backgroundButton: Button
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(context, 24), Ui.dp(context, 16), Ui.dp(context, 24), Ui.dp(context, 8))
        addView(Ui.caption(context, "Canvas size in pixels"))
        addView(Ui.space(context, 8))
        addView(width)
        addView(Ui.space(context, 8))
        addView(height)
        addView(Ui.space(context, 12))
        addView(backgroundButton)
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

    private fun backgroundButton(context: Context, color: Int): Button = Ui.button(context, "") {
        // The click listener is replaced by the dialog that owns the color picker.
    }.also { updateBackgroundButton(it, color) }

    private fun updateBackgroundButton(button: Button, color: Int) {
        val name = when (color) {
            Color.TRANSPARENT -> "Transparent"
            Color.WHITE -> "White"
            Color.BLACK -> "Black"
            else -> String.format("#%08X", color)
        }
        button.text = "Background: $name"
        button.background = Ui.rounded(color, 12f, button.context)
        val brightness = (Color.red(color) * 299 + Color.green(color) * 587 +
            Color.blue(color) * 114) / 1000
        button.setTextColor(if (brightness > 150) Color.BLACK else Color.WHITE)
    }

    private fun validDimensions(width: Int, height: Int): Boolean = try {
        EditorDocument.validateDimensions(width, height)
        true
    } catch (_: IllegalArgumentException) {
        false
    }
}
