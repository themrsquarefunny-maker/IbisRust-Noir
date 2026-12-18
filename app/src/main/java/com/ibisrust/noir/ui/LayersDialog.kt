package com.ibisrust.noir.ui

import android.app.AlertDialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.ibisrust.noir.model.EditorDocument
import com.ibisrust.noir.model.Layer

/** Layer manager backed by the document's undoable operations. */
class LayersDialog(
    private val context: Context,
    private val document: EditorDocument,
    private val onChanged: () -> Unit = {}
) {
    private lateinit var container: LinearLayout
    private var rebuilding = false

    fun show() {
        container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context)
        scroll.addView(container)
        val dialog = AlertDialog.Builder(context)
            .setTitle("Layers")
            .setView(scroll)
            .setPositiveButton("Done", null)
            .create()
        rebuild()
        dialog.show()
    }

    private fun rebuild() {
        if (!::container.isInitialized) return
        rebuilding = true
        container.removeAllViews()
        document.state.layers.forEachIndexed { index, layer ->
            container.addView(layerRow(index, layer))
            if (index < document.state.layers.lastIndex) container.addView(Ui.divider(context))
        }
        container.addView(Ui.space(context, 12))
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Ui.button(context, "Add", primary = true) {
            if (!document.addLayer()) Toast.makeText(context, "Could not add layer", Toast.LENGTH_SHORT).show()
            changed()
        })
        actions.addView(Ui.horizontalSpace(context, 8))
        actions.addView(Ui.button(context, "Duplicate") {
            if (!document.duplicateLayer()) Toast.makeText(context, "Could not duplicate layer", Toast.LENGTH_SHORT).show()
            changed()
        })
        container.addView(actions)
        container.addView(Ui.space(context, 8))
        container.addView(Ui.button(context, "Delete selected layer", danger = true) {
            if (!document.deleteLayer()) {
                Toast.makeText(context, "Keep at least one layer", Toast.LENGTH_SHORT).show()
            }
            changed()
        })
        rebuilding = false
    }

    private fun changed() {
        if (rebuilding) return
        rebuild()
        onChanged()
    }

    private fun layerRow(index: Int, layer: Layer): LinearLayout {
        val selected = index == document.state.selectedLayer
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10))
            background = Ui.rounded(if (selected) Ui.ACCENT_DARK else Ui.SURFACE_ALT, 12f, context)
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val title = Ui.text(context, layer.name, 16f, Ui.TEXT, true)
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        titleRow.addView(title)
        val visibility = Switch(context).apply {
            isChecked = layer.visible
            setOnCheckedChangeListener { _, checked ->
                if (!rebuilding) {
                    document.updateLayer(index, visible = checked)
                    changed()
                }
            }
        }
        titleRow.addView(visibility)
        row.addView(titleRow)
        row.addView(Ui.caption(context, "Opacity ${layer.opacity} / 255"))
        val opacityLabel = row.getChildAt(row.childCount - 1) as TextView
        val seek = SeekBar(context).apply {
            max = 255
            progress = layer.opacity
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) opacityLabel.text = "Opacity $progress / 255"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val current = seekBar ?: return
                    if (!rebuilding) {
                        document.updateLayer(index, opacity = current.progress)
                        changed()
                    }
                }
            })
        }
        row.addView(seek)
        val tools = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(Ui.button(context, "Select") {
            document.selectLayer(index)
            changed()
        })
        tools.addView(Ui.horizontalSpace(context, 6))
        val up = Ui.button(context, "Up") { document.moveLayer(-1, index); changed() }
        up.isEnabled = index > 0
        up.alpha = if (up.isEnabled) 1f else 0.45f
        tools.addView(up)
        tools.addView(Ui.horizontalSpace(context, 6))
        val down = Ui.button(context, "Down") { document.moveLayer(1, index); changed() }
        down.isEnabled = index < document.state.layers.lastIndex
        down.alpha = if (down.isEnabled) 1f else 0.45f
        tools.addView(down)
        row.addView(tools)
        row.setOnClickListener { document.selectLayer(index); changed() }
        return row
    }
}
