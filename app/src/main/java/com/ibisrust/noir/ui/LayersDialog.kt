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

/**
 * Layer manager backed by the document's undoable operations.
 * The list shows the topmost layer first, matching how the canvas composites
 * (later layer indices draw on top of earlier ones).
 */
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
        container.addView(Ui.caption(context, "Listed from the top layer to the bottom layer"))
        container.addView(Ui.space(context, 8))
        for (index in document.state.layers.indices.reversed()) {
            container.addView(layerRow(index, document.state.layers[index]))
            if (index > 0) container.addView(Ui.divider(context))
        }
        container.addView(Ui.space(context, 12))
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Ui.button(context, "Add", primary = true, compact = true) {
            if (!document.addLayer()) Toast.makeText(context, "Could not add layer", Toast.LENGTH_SHORT).show()
            changed()
        })
        actions.addView(Ui.horizontalSpace(context, 8))
        actions.addView(Ui.button(context, "Duplicate", compact = true) {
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
            background = if (selected) {
                Ui.outlined(Ui.SURFACE, Ui.ACCENT, 2f, 12f, context)
            } else {
                Ui.rounded(Ui.SURFACE, 12f, context)
            }
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val title = Ui.text(context, layer.name, 15f, Ui.TEXT, true)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        titleRow.addView(title)
        if (selected) {
            val tag = Ui.text(context, "Selected", 11f, Ui.ACCENT, true)
            tag.setPadding(0, 0, Ui.dp(context, 8), 0)
            titleRow.addView(tag)
        }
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
        row.addView(Ui.space(context, 6))
        val opacityLabel = Ui.text(context, "Opacity ${layer.opacity} / 255", 13f, Ui.MUTED)
        row.addView(opacityLabel)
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
        row.addView(Ui.space(context, 8))
        val tools = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(Ui.button(context, "Select", compact = true) {
            document.selectLayer(index)
            changed()
        })
        tools.addView(Ui.horizontalSpace(context, 6))
        // Up moves the layer towards the top of the canvas (a higher layer index).
        val up = Ui.button(context, "Up", compact = true) {
            document.moveLayer(1, index)
            changed()
        }
        up.isEnabled = index < document.state.layers.lastIndex
        up.alpha = if (up.isEnabled) 1f else 0.45f
        tools.addView(up)
        tools.addView(Ui.horizontalSpace(context, 6))
        val down = Ui.button(context, "Down", compact = true) {
            document.moveLayer(-1, index)
            changed()
        }
        down.isEnabled = index > 0
        down.alpha = if (down.isEnabled) 1f else 0.45f
        tools.addView(down)
        row.addView(tools)
        row.setOnClickListener { document.selectLayer(index); changed() }
        return row
    }
}
