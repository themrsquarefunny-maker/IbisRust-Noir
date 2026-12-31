package com.ibisrust.noir

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.ibisrust.noir.data.ProjectInfo
import com.ibisrust.noir.data.ProjectRequest
import com.ibisrust.noir.data.ProjectStore
import com.ibisrust.noir.data.SettingsStore
import com.ibisrust.noir.model.EditorDocument
import com.ibisrust.noir.model.EditorState
import com.ibisrust.noir.ui.BrushStyle
import com.ibisrust.noir.ui.CanvasDialogs
import com.ibisrust.noir.ui.ColorPickerDialog
import com.ibisrust.noir.ui.ColorSwatchView
import com.ibisrust.noir.ui.DrawingView
import com.ibisrust.noir.ui.LayersDialog
import com.ibisrust.noir.ui.Tool
import com.ibisrust.noir.ui.Ui
import java.text.DateFormat
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private enum class Screen { MAIN, EDITOR, SETTINGS }

    private data class ProjectCard(val info: ProjectInfo, val thumbnail: Bitmap?)
    private data class PendingExport(val state: EditorState, val name: String, val transparent: Boolean)
    private data class PendingArchive(val request: ProjectRequest)

    /** One slider row: fixed label, seek bar, and a live value badge. */
    private class Slider(
        val container: LinearLayout,
        val seek: SeekBar,
        val badge: TextView,
        val name: String,
        val minimum: Int,
        val suffix: String
    ) {
        fun setValue(value: Int) {
            seek.progress = (value - minimum).coerceIn(0, seek.max)
            badge.text = format(value, suffix)
        }

        companion object {
            fun format(value: Int, suffix: String): String = "$value$suffix"
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var settings: SettingsStore
    private lateinit var projectStore: ProjectStore
    private lateinit var root: FrameLayout

    private var screen = Screen.MAIN
    private var destroyed = false
    private var document: EditorDocument? = null
    private var drawingView: DrawingView? = null
    private var recentContainer: LinearLayout? = null
    private var recoveryContainer: LinearLayout? = null
    private val mainThumbnails = ArrayList<Bitmap>()
    private var mainRequest = 0L

    private var editorTitle: TextView? = null
    private var colorSwatch: ColorSwatchView? = null
    private var colorHex: TextView? = null
    private var filledButton: Button? = null
    private var undoButton: ImageView? = null
    private var redoButton: ImageView? = null
    private var layersButton: Button? = null
    private var shapeRailButton: Button? = null
    private var shapeRow: LinearLayout? = null
    private var brushRow: HorizontalScrollView? = null
    private var toolHint: TextView? = null
    private val shapeSegments = HashMap<Tool, Button>()
    private val brushSegments = HashMap<BrushStyle, Button>()
    private val toolButtons = HashMap<Tool, Button>()
    private val shapeTools = setOf(Tool.LINE, Tool.RECTANGLE, Tool.OVAL)
    private var currentTool = Tool.BRUSH
    private var currentBrushStyle = BrushStyle.SOFT_ROUND
    private var lastShapeTool: Tool = Tool.LINE
    private var selectedColor = Color.WHITE
    private var brushSize = 12f
    private var brushOpacity = 1f
    private var smoothing = 0.35f

    @Volatile private var changeVersion = 0L
    private var autoSaveRunnable: Runnable? = null
    private var pendingExport: PendingExport? = null
    private var pendingArchive: PendingArchive? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BACKGROUND
        window.navigationBarColor = Ui.BACKGROUND
        settings = SettingsStore(this)
        projectStore = ProjectStore(this)
        root = FrameLayout(this)
        root.setBackgroundColor(Ui.BACKGROUND)
        root.setFitsSystemWindows(true)
        setContentView(root)
        showMainMenu()
    }

    override fun onResume() {
        super.onResume()
        updateKeepScreenOn()
        if (screen == Screen.MAIN) loadMainData()
        else if (screen == Screen.EDITOR) scheduleAutoSave()
    }

    override fun onPause() {
        drawingView?.cancelStroke()
        if (screen == Screen.EDITOR) document?.let { queueEditorSave(it) }
        super.onPause()
    }

    override fun onDestroy() {
        drawingView?.dispose()
        destroyed = true
        autoSaveRunnable?.let { runnable -> handler.removeCallbacks(runnable) }
        handler.removeCallbacksAndMessages(null)
        executor.shutdown()
        super.onDestroy()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        when (screen) {
            Screen.EDITOR, Screen.SETTINGS -> showMainMenu()
            Screen.MAIN -> super.onBackPressed()
        }
    }

    private fun showMainMenu() {
        drawingView?.cancelStroke()
        if (screen == Screen.EDITOR) document?.let { queueEditorSave(it) }
        autoSaveRunnable?.let { runnable -> handler.removeCallbacks(runnable) }
        screen = Screen.MAIN
        document = null
        drawingView = null
        editorTitle = null
        colorSwatch = null
        colorHex = null
        filledButton = null
        undoButton = null
        redoButton = null
        shapeRailButton = null
        shapeRow = null
        toolHint = null
        shapeSegments.clear()
        toolButtons.clear()
        root.removeAllViews()
        clearMainThumbnails()
        recentContainer = null
        recoveryContainer = null
        layersButton = null
        updateKeepScreenOn()

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Ui.BACKGROUND)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 26),
                Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 32))
        }
        // Brand lockup: name, accent rule, and tagline.
        content.addView(Ui.text(this, "IBISRUST", 32f, Ui.TEXT, true))
        content.addView(Ui.space(this, 8))
        content.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 44), Ui.dp(this@MainActivity, 4))
            background = Ui.rounded(Ui.ACCENT, 2f, this@MainActivity)
        })
        content.addView(Ui.space(this, 8))
        content.addView(
            Ui.text(this, "NOIR  ·  NATIVE DRAWING STUDIO", 11f, Ui.CYAN, true).apply {
                letterSpacing = 0.18f
            }
        )
        content.addView(Ui.space(this, 24))
        content.addView(fullWidth(Ui.button(this, "New canvas", primary = true) {
            CanvasDialogs.newCanvas(this) { width, height, background -> createCanvas(width, height, background) }
        }))
        content.addView(Ui.space(this, 10))
        val menuActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val openButton = Ui.button(this, "Open project") { openProjectPicker() }
        openButton.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = Ui.dp(this@MainActivity, 8)
        }
        menuActions.addView(openButton)
        val settingsButton = Ui.button(this, "Settings") { showSettings() }
        settingsButton.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        menuActions.addView(settingsButton)
        content.addView(menuActions)
        content.addView(Ui.space(this, 24))
        val recovery = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recoveryContainer = recovery
        content.addView(recovery)
        content.addView(Ui.sectionTitle(this, "Recent projects"))
        content.addView(Ui.caption(this, "Projects are stored privately on this device"))
        content.addView(Ui.space(this, 12))
        val recent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recentContainer = recent
        recent.addView(Ui.caption(this, "Loading projects…"))
        content.addView(recent)
        scroll.addView(content)
        root.addView(scroll)
        animateIn(scroll)
        loadMainData()
    }

    private fun loadMainData() {
        val request = ++mainRequest
        executor.execute {
            var error: String? = null
            val cards = ArrayList<ProjectCard>()
            try {
                for (info in projectStore.listProjects().take(20)) {
                    val thumbnail = try {
                        projectStore.loadThumbnail(info)
                    } catch (_: Exception) {
                        null
                    }
                    cards += ProjectCard(info, thumbnail)
                }
            } catch (exception: Exception) {
                error = exception.message
            } catch (_: OutOfMemoryError) {
                error = "Not enough memory to load project previews"
            }
            val recovery = try {
                projectStore.hasRecovery()
            } catch (_: Exception) {
                false
            }
            handler.post {
                if (destroyed || screen != Screen.MAIN || request != mainRequest) {
                    for (card in cards) card.thumbnail?.let { if (!it.isRecycled) it.recycle() }
                    return@post
                }
                renderMainData(cards, recovery, error)
            }
        }
    }

    private fun renderMainData(cards: List<ProjectCard>, hasRecovery: Boolean, error: String?) {
        val recent = recentContainer ?: return
        recent.removeAllViews()
        recycleMainThumbnails()
        if (error != null) recent.addView(Ui.caption(this, "Could not read projects: $error"))
        if (cards.isEmpty() && error == null) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                setPadding(0, Ui.dp(this@MainActivity, 18), 0, Ui.dp(this@MainActivity, 18))
            }
            empty.addView(Ui.text(this, "No projects yet", 15f, Ui.MUTED, true))
            empty.addView(Ui.space(this, 6))
            empty.addView(Ui.caption(this, "Create a canvas to get started."))
            recent.addView(empty)
        }
        for ((index, card) in cards.withIndex()) {
            recent.addView(projectCard(card))
            card.thumbnail?.let(mainThumbnails::add)
            if (index < cards.lastIndex) recent.addView(Ui.space(this, 12))
        }
        recoveryContainer?.removeAllViews()
        if (hasRecovery) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.outlined(Ui.SURFACE, Ui.ACCENT, 1.5f, 16f, this@MainActivity)
                setPadding(Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 16),
                    Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 16))
                elevation = 2f
            }
            card.addView(Ui.text(this, "Unsaved canvas found", 16f, Ui.TEXT, true))
            card.addView(Ui.caption(this, "Restore the latest recovery snapshot."))
            card.addView(Ui.space(this, 12))
            card.addView(Ui.button(this, "Recover canvas", primary = true) { recoverProject() })
            recoveryContainer?.addView(card)
            recoveryContainer?.addView(Ui.space(this, 18))
        }
    }

    private fun projectCard(card: ProjectCard): LinearLayout {
        val info = card.info
        val container = Ui.card(this)
        container.isClickable = true
        container.setOnClickListener { openProject(info.id) }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val image = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 64), Ui.dp(this@MainActivity, 64))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Ui.rounded(Ui.SURFACE_ALT, 12f, this@MainActivity)
            clipToOutline = true
            contentDescription = "${info.name} thumbnail"
            card.thumbnail?.let { setImageBitmap(it) }
        }
        top.addView(image)
        top.addView(Ui.horizontalSpace(this, 12))
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val name = Ui.text(this, info.name, 16f, Ui.TEXT, true)
        name.maxLines = 1
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        labels.addView(name)
        labels.addView(Ui.caption(this, "${info.width} × ${info.height}  ·  ${formatDate(info.updatedAt)}"))
        top.addView(labels)
        container.addView(top)
        container.addView(Ui.space(this, 12))
        container.addView(Ui.divider(this))
        container.addView(Ui.space(this, 10))
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        actions.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        actions.addView(Ui.button(this, "Open", primary = true, compact = true) { openProject(info.id) })
        actions.addView(Ui.horizontalSpace(this, 8))
        actions.addView(Ui.button(this, "Delete", danger = true, compact = true) { confirmDelete(info) })
        container.addView(actions)
        return container
    }

    private fun confirmDelete(info: ProjectInfo) {
        AlertDialog.Builder(this)
            .setTitle("Delete project?")
            .setMessage("${info.name} will be removed from this device.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                executor.execute {
                    try {
                        projectStore.deleteProject(info.id)
                        handler.post { if (!destroyed) loadMainData() }
                    } catch (exception: Exception) {
                        toast("Could not delete project: ${errorText(exception)}")
                    } catch (_: OutOfMemoryError) {
                        toast("Not enough memory to delete this project")
                    }
                }
            }
            .show()
    }

    private fun openProject(projectId: String) {
        toast("Opening project…")
        executor.execute {
            try {
                val loaded = projectStore.load(projectId)
                handler.post {
                    if (!destroyed && screen == Screen.MAIN) showEditor(loaded)
                    else recycleDocument(loaded)
                }
            } catch (exception: Exception) {
                toast("Could not open project: ${errorText(exception)}")
            } catch (_: OutOfMemoryError) {
                toast("Not enough memory to open this project")
            }
        }
    }

    private fun recoverProject() {
        toast("Restoring recovery snapshot…")
        executor.execute {
            try {
                val loaded = projectStore.loadRecovery()
                handler.post {
                    if (!destroyed && screen == Screen.MAIN) showEditor(loaded)
                    else recycleDocument(loaded)
                }
            } catch (exception: Exception) {
                toast("Could not restore recovery: ${errorText(exception)}")
            } catch (_: OutOfMemoryError) {
                toast("Not enough memory to restore this canvas")
            }
        }
    }

    private fun createCanvas(width: Int, height: Int, background: Int) {
        toast("Creating canvas…")
        executor.execute {
            try {
                val created = EditorDocument.create(width, height, background)
                handler.post {
                    if (!destroyed && screen == Screen.MAIN) showEditor(created)
                    else recycleDocument(created)
                }
            } catch (exception: Exception) {
                toast("Could not create canvas: ${errorText(exception)}")
            } catch (_: OutOfMemoryError) {
                toast("Not enough memory for this canvas")
            }
        }
    }

    private fun openProjectPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/zip", "application/x-zip-compressed", "application/octet-stream"
            ))
        }
        try {
            startActivityForResult(intent, REQUEST_OPEN_PROJECT)
        } catch (exception: Exception) {
            toast("No project picker is available: ${errorText(exception)}")
        }
    }

    private fun showEditor(loaded: EditorDocument) {
        if (screen == Screen.EDITOR) {
            drawingView?.cancelStroke()
            document?.let { queueEditorSave(it) }
        }
        screen = Screen.EDITOR
        document = loaded
        changeVersion++
        loaded.setHistoryBudget(settings.historyEntries, settings.historyBytes)
        root.removeAllViews()
        clearMainThumbnails()
        recentContainer = null
        recoveryContainer = null
        toolButtons.clear()
        updateKeepScreenOn()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BACKGROUND)
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 6),
                Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 6))
            setBackgroundColor(Ui.SURFACE)
        }
        topBar.addView(Ui.button(this, "Menu", compact = true) { showMainMenu() })
        topBar.addView(Ui.horizontalSpace(this, 6))
        val undoIcon = iconButton("Undo", R.drawable.ic_undo) { drawingView?.undo() }
        val redoIcon = iconButton("Redo", R.drawable.ic_redo) { drawingView?.redo() }
        undoButton = undoIcon
        redoButton = redoIcon
        topBar.addView(undoIcon)
        topBar.addView(Ui.horizontalSpace(this, 4))
        topBar.addView(redoIcon)
        topBar.addView(Ui.horizontalSpace(this, 8))
        val title = Ui.text(this, loaded.name, 17f, Ui.TEXT, true)
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        title.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0)
        title.setOnClickListener {
            CanvasDialogs.rename(this, loaded.name) { name ->
                loaded.name = name
                changeVersion++
                updateEditorControls()
                scheduleAutoSave()
            }
        }
        editorTitle = title
        topBar.addView(title)
        topBar.addView(Ui.button(this, "Save", compact = true) {
            document?.let { queueEditorSave(it, notify = true) }
        })
        topBar.addView(Ui.button(this, "PNG", compact = true) { chooseExport() })
        layout.addView(topBar)

        val drawing = DrawingView(
            this, loaded, settings,
            onColorChanged = { color ->
                selectedColor = color
                drawingView?.setColor(color)
                updateColorControls()
            },
            onMessage = { message -> toast(message) }
        )
        drawingView = drawing
        drawing.onStateChanged = {
            changeVersion++
            updateEditorControls()
            scheduleAutoSave()
        }
        drawing.setTool(currentTool)
        drawing.setBrushStyle(currentBrushStyle)
        drawing.setColor(selectedColor)
        drawing.setBrushSize(brushSize)
        drawing.setBrushOpacity(brushOpacity)
        drawing.setSmoothing(smoothing)
        layout.addView(drawing, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        layout.addView(buildToolOptions())
        layout.addView(buildToolBar())
        layout.addView(buildEditBar())
        root.addView(layout)
        drawing.refreshFromDocument()
        drawing.fitCanvas()
        updateEditorControls()
        scheduleAutoSave()
        animateIn(layout)
    }

    private fun buildToolOptions(): LinearLayout {
        val options = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.SURFACE)
            setPadding(Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 8),
                Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 8))
        }
        // Color row: swatch with transparency checkerboard, live HEX, shape fill toggle.
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val colorTarget = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { openColorPicker() }
        }
        colorTarget.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val swatch = ColorSwatchView(this)
        swatch.layoutParams = LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40))
        swatch.contentDescription = "Current color. Tap to open the color picker."
        colorSwatch = swatch
        colorTarget.addView(swatch)
        colorTarget.addView(Ui.horizontalSpace(this, 10))
        val hexLabel = Ui.text(this, formatColorHex(selectedColor), 14f, Ui.TEXT, true)
        hexLabel.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        colorHex = hexLabel
        colorTarget.addView(hexLabel)
        colorRow.addView(colorTarget)
        options.addView(colorRow)
        options.addView(Ui.space(this, 6))

        // Unified Shape selector: Line / Rectangle / Oval plus the fill toggle.
        // The row is only visible while one of the three shape tools is active.
        val shapeRowLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        fun shapeSegment(tool: Tool, label: String): Button {
            val segment = Ui.button(this, label, compact = true) { selectTool(tool) }
            shapeSegments[tool] = segment
            return segment
        }
        shapeRowLayout.addView(shapeSegment(Tool.LINE, "Line"))
        shapeRowLayout.addView(Ui.horizontalSpace(this, 6))
        shapeRowLayout.addView(shapeSegment(Tool.RECTANGLE, "Rectangle"))
        shapeRowLayout.addView(Ui.horizontalSpace(this, 6))
        shapeRowLayout.addView(shapeSegment(Tool.OVAL, "Oval"))
        shapeRowLayout.addView(Ui.horizontalSpace(this, 10))
        val filled = Ui.button(this, "Filled: off", compact = true) {
            val drawing = drawingView
            if (drawing != null) {
                drawing.setShapeFilled(!drawing.shapeFilled)
                updateEditorControls()
            }
        }
        filledButton = filled
        shapeRowLayout.addView(filled)
        shapeRow = shapeRowLayout
        options.addView(shapeRowLayout)
        options.addView(Ui.space(this, 6))

        // Brush preset selector: only visible while the Brush tool is active.
        val brushScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val brushRowLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        for (style in BrushStyle.values()) {
            val segment = Ui.button(this, style.label, compact = true) {
                currentBrushStyle = style
                drawingView?.setBrushStyle(style)
                updateToolButtons()
            }
            brushSegments[style] = segment
            brushRowLayout.addView(segment)
            brushRowLayout.addView(Ui.horizontalSpace(this, 6))
        }
        brushScroll.addView(brushRowLayout)
        brushRow = brushScroll
        options.addView(brushScroll)
        options.addView(Ui.space(this, 6))

        // One full-width row per parameter: label, slider, live value badge.
        options.addView(editorSlider("Size", 1, 200, (brushSize - 1f).toInt().coerceIn(0, 199), " px") { value ->
            brushSize = value.toFloat()
            drawingView?.setBrushSize(brushSize)
        }.container)
        options.addView(editorSlider("Opacity", 1, 100, (brushOpacity * 100f).toInt().coerceIn(1, 100), "%") { value ->
            brushOpacity = value / 100f
            drawingView?.setBrushOpacity(brushOpacity)
        }.container)
        options.addView(editorSlider("Smoothing", 0, 100, (smoothing * 100f).toInt(), "") { value ->
            smoothing = value / 100f
            drawingView?.setSmoothing(smoothing)
        }.container)
        val hint = Ui.text(this, toolHintText(currentTool), 12f, Ui.MUTED)
        hint.setPadding(0, Ui.dp(this, 6), 0, 0)
        toolHint = hint
        options.addView(hint)
        updateColorControls()
        return options
    }

    private fun openColorPicker() {
        ColorPickerDialog(this, selectedColor) { picked ->
            selectedColor = picked
            drawingView?.setColor(picked)
            updateColorControls()
        }.show()
    }

    private fun buildToolBar(): HorizontalScrollView {
        val scroll = HorizontalScrollView(this)
        scroll.setBackgroundColor(Ui.SURFACE_ALT)
        scroll.isFillViewport = true
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 6),
                Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 6))
        }
        // Compact rail: brushes, fill, picker, the unified Shape group, and Pan.
        // Undo/Redo live as icons in the top bar, so frequent tools sit here.
        val rail = listOf(Tool.BRUSH, Tool.PENCIL, Tool.ERASER, Tool.FILL, Tool.PICKER, null, Tool.PAN)
        for (entry in rail) {
            if (entry == null) {
                val shapeBtn = Ui.button(this, "Shape", compact = true) { selectTool(lastShapeTool) }
                shapeRailButton = shapeBtn
                tools.addView(shapeBtn)
            } else {
                val button = Ui.button(this, entry.label, compact = true) { selectTool(entry) }
                toolButtons[entry] = button
                tools.addView(button)
            }
            tools.addView(Ui.horizontalSpace(this, 6))
        }
        scroll.addView(tools)
        updateToolButtons()
        return scroll
    }

    private fun buildEditBar(): HorizontalScrollView {
        val scroll = HorizontalScrollView(this)
        scroll.setBackgroundColor(Ui.BACKGROUND)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 6),
                Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 6))
        }
        actions.addView(Ui.button(this, "Fit screen", compact = true) { drawingView?.fitCanvas() })
        actions.addView(Ui.horizontalSpace(this, 6))
        val layers = Ui.button(this, "Layers", compact = true) {
            val current = document
            if (current != null) {
                drawingView?.cancelStroke()
                LayersDialog(this, current) { updateEditorControls() }.show()
            }
        }
        layersButton = layers
        actions.addView(layers)
        actions.addView(Ui.horizontalSpace(this, 6))
        actions.addView(Ui.button(this, "Clear layer", compact = true) {
            if (drawingView?.clearActiveLayer() == false) toast("Could not clear this layer")
        })
        actions.addView(Ui.horizontalSpace(this, 6))
        actions.addView(Ui.button(this, "Backup", compact = true) { chooseArchiveExport() })
        actions.addView(Ui.horizontalSpace(this, 6))
        actions.addView(Ui.button(this, "Resize", compact = true) {
            val current = document
            if (current != null) {
                CanvasDialogs.resize(this, current.snapshot()) { width, height, background ->
                    resizeDocument(current, width, height, background)
                }
            }
        })
        scroll.addView(actions)
        return scroll
    }

    private fun selectTool(tool: Tool) {
        currentTool = tool
        if (tool in shapeTools) lastShapeTool = tool
        drawingView?.setTool(tool)
        updateToolButtons()
    }

    private fun updateToolButtons() {
        for ((tool, button) in toolButtons) {
            val selected = tool == currentTool
            button.background = Ui.rounded(if (selected) Ui.ACCENT_DARK else Color.TRANSPARENT, 14f, this)
            button.setTextColor(if (selected) Color.WHITE else Ui.MUTED)
            button.typeface = if (selected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
        // The Shape group highlights whenever any of its three tools is active.
        shapeRailButton?.let { shapeBtn ->
            val selected = currentTool in shapeTools
            shapeBtn.background = Ui.rounded(if (selected) Ui.ACCENT_DARK else Color.TRANSPARENT, 14f, this)
            shapeBtn.setTextColor(if (selected) Color.WHITE else Ui.MUTED)
            shapeBtn.typeface = if (selected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
        for ((tool, segment) in shapeSegments) {
            val selected = tool == currentTool
            val inGroup = currentTool in shapeTools
            segment.background = Ui.rounded(
                when {
                    selected -> Ui.ACCENT_DARK
                    inGroup -> Ui.SURFACE_ALT
                    else -> Color.TRANSPARENT
                },
                10f,
                this
            )
            segment.setTextColor(
                when {
                    selected -> Color.WHITE
                    inGroup -> Ui.TEXT
                    else -> Ui.MUTED
                }
            )
            segment.typeface = if (selected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
        // Filled only affects closed shapes (Rectangle/Oval).
        filledButton?.let { filled ->
            val applies = currentTool == Tool.RECTANGLE || currentTool == Tool.OVAL
            filled.isEnabled = applies
            filled.alpha = if (applies) 1f else 0.45f
        }
        for ((style, segment) in brushSegments) {
            val selected = currentTool == Tool.BRUSH && style == currentBrushStyle
            segment.background = Ui.rounded(
                if (selected) Ui.ACCENT_DARK else Ui.SURFACE_ALT, 10f, this
            )
            segment.setTextColor(if (selected) Color.WHITE else Ui.TEXT)
            segment.typeface = if (selected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        }
        // Contextual selectors + hint: only relevant for the active tool.
        shapeRow?.visibility = if (currentTool in shapeTools) View.VISIBLE else View.GONE
        brushRow?.visibility = if (currentTool == Tool.BRUSH) View.VISIBLE else View.GONE
        toolHint?.text = toolHintText(currentTool)
    }

    private fun toolHintText(tool: Tool): String = when (tool) {
        Tool.BRUSH -> "Brush (${currentBrushStyle.label}): ${currentBrushStyle.description}. Two fingers pan and zoom."
        Tool.PENCIL -> "Pencil: hard strokes. One finger draws; two fingers pan and zoom."
        Tool.ERASER -> "Eraser: remove pixels. One finger erases; two fingers pan and zoom."
        Tool.FILL -> "Fill: tap an area to flood it. A second finger cancels the gesture."
        Tool.PICKER -> "Picker: sample a color from the canvas. A second finger cancels the tap."
        Tool.PAN -> "Pan: drag to move the canvas. Two fingers always pan and zoom."
        Tool.LINE, Tool.RECTANGLE, Tool.OVAL ->
            "Shape: draw with one finger, lift to commit. Two fingers navigate."
    }

    /** Compact icon button used in the editor top bar (Undo/Redo). */
    private fun iconButton(description: String, iconRes: Int, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            setImageResource(iconRes)
            contentDescription = description
            background = Ui.rounded(Ui.SURFACE_ALT, 10f, this@MainActivity)
            minimumWidth = 0
            minimumHeight = 0
            val pad = Ui.dp(this@MainActivity, 9)
            setPadding(pad, pad, pad, pad)
            setOnClickListener { onClick() }
        }

    private fun updateEditorControls() {
        editorTitle?.text = document?.name
        undoButton?.isEnabled = document?.canUndo == true
        redoButton?.isEnabled = document?.canRedo == true
        undoButton?.alpha = if (undoButton?.isEnabled == true) 1f else 0.45f
        redoButton?.alpha = if (redoButton?.isEnabled == true) 1f else 0.45f
        val layerCount = document?.state?.layers?.size ?: 1
        val layersText = "Layers · $layerCount"
        layersButton?.let { button -> if (button.text?.toString() != layersText) button.text = layersText }
        updateColorControls()
    }

    private fun updateColorControls() {
        colorSwatch?.setColor(selectedColor)
        colorHex?.let { label ->
            val formatted = formatColorHex(selectedColor)
            if (label.text?.toString() != formatted) label.text = formatted
        }
        filledButton?.text = "Filled: ${if (drawingView?.shapeFilled == true) "on" else "off"}"
    }

    private fun formatColorHex(color: Int): String = String.format(Locale.US, "#%08X", color)

    private fun editorSlider(
        name: String,
        minimum: Int,
        maximum: Int,
        progress: Int,
        suffix: String,
        onChange: (Int) -> Unit
    ): Slider {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, Ui.dp(this@MainActivity, 3), 0, Ui.dp(this@MainActivity, 3))
        }
        val label = Ui.text(this, name, 13f, Ui.MUTED)
        label.layoutParams = LinearLayout.LayoutParams(
            Ui.dp(this, 64), LinearLayout.LayoutParams.WRAP_CONTENT
        )
        container.addView(label)
        val badge = Ui.badge(this, Slider.format(minimum + progress, suffix))
        val seek = SeekBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            max = maximum - minimum
            setProgressTintList(ColorStateList.valueOf(Ui.ACCENT))
            setThumbTintList(ColorStateList.valueOf(Ui.ACCENT))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    badge.text = Slider.format(minimum + value, suffix)
                    if (fromUser) onChange(minimum + value)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            this.progress = progress.coerceIn(0, max)
        }
        container.addView(seek)
        badge.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = Ui.dp(this@MainActivity, 8) }
        container.addView(badge)
        return Slider(container, seek, badge, name, minimum, suffix)
    }

    private fun chooseExport() {
        val current = document ?: return
        drawingView?.cancelStroke()
        CanvasDialogs.exportPng(this, current.name) { transparent ->
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_TITLE, "${current.name.ifBlank { "canvas" }}.png")
            }
            pendingExport = PendingExport(current.snapshot(), current.name, transparent)
            try {
                startActivityForResult(intent, REQUEST_EXPORT_PNG)
            } catch (exception: Exception) {
                pendingExport = null
                toast("No PNG exporter is available: ${errorText(exception)}")
            }
        }
    }

    private fun chooseArchiveExport() {
        val current = document ?: return
        drawingView?.cancelStroke()
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "${current.name.ifBlank { "project" }}.ibis")
        }
        pendingArchive = PendingArchive(projectStore.request(current))
        try {
            startActivityForResult(intent, REQUEST_EXPORT_PROJECT)
        } catch (exception: Exception) {
            pendingArchive = null
            toast("No project exporter is available: ${errorText(exception)}")
        }
    }

    private fun resizeDocument(current: EditorDocument, width: Int, height: Int, background: Int) {
        drawingView?.cancelStroke()
        val before = current.snapshot()
        val version = changeVersion
        toast("Resizing canvas…")
        executor.execute {
            try {
                val after = current.buildResizedState(before, width, height, background)
                handler.post {
                    if (destroyed) return@post
                    if (document !== current || changeVersion != version) {
                        // Background-only resizes share layers with the live document;
                        // never recycle this stale result.
                        return@post
                    }
                    if (after.width == before.width && after.height == before.height &&
                        after.backgroundColor == before.backgroundColor
                    ) return@post
                    current.commit(before, after, "Resize canvas")
                    drawingView?.fitCanvas()
                }
            } catch (exception: Exception) {
                toast("Could not resize canvas: ${errorText(exception)}")
            } catch (_: OutOfMemoryError) {
                toast("Not enough memory to resize this canvas")
            }
        }
    }

    private fun queueEditorSave(current: EditorDocument, notify: Boolean = false) {
        val request = projectStore.request(current)
        val version = changeVersion
        executor.execute {
            var failure: Exception? = null
            try {
                if (notify || settings.autoSave) {
                    projectStore.save(request)
                    if (version == changeVersion) projectStore.clearRecovery()
                } else {
                    projectStore.saveRecovery(request)
                }
            } catch (exception: Exception) {
                failure = exception
                try {
                    projectStore.saveRecovery(request)
                } catch (_: Exception) {
                    // The original error is more useful to the user.
                }
            } catch (_: OutOfMemoryError) {
                failure = Exception("Not enough memory to save project")
            }
            handler.post {
                if (destroyed) return@post
                if (document === current && version == changeVersion) {
                    if (failure == null && (notify || settings.autoSave)) current.markSaved(request.state)
                    val saveError = failure
                    if (saveError != null) toast("Save failed: ${errorText(saveError)}")
                    else if (notify) toast("Project saved")
                    scheduleAutoSave()
                }
            }
        }
    }

    private fun scheduleAutoSave() {
        autoSaveRunnable?.let { runnable -> handler.removeCallbacks(runnable) }
        if (screen != Screen.EDITOR || !settings.autoSave) return
        val current = document ?: return
        val runnable = Runnable { queueEditorSave(current) }
        autoSaveRunnable = runnable
        handler.postDelayed(runnable, settings.autoSaveIntervalSeconds.toLong() * 1000L)
    }

    private fun showSettings() {
        drawingView?.cancelStroke()
        if (screen == Screen.EDITOR) document?.let { queueEditorSave(it) }
        autoSaveRunnable?.let { runnable -> handler.removeCallbacks(runnable) }
        screen = Screen.SETTINGS
        document = null
        drawingView = null
        root.removeAllViews()
        clearMainThumbnails()
        updateKeepScreenOn()
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Ui.BACKGROUND)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 24),
                Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 32))
        }
        content.addView(Ui.text(this, "Settings", 24f, Ui.TEXT, true))
        content.addView(Ui.space(this, 4))
        content.addView(Ui.caption(this, "Preferences are saved automatically"))
        content.addView(Ui.space(this, 20))

        content.addView(Ui.text(this, "Saving", 16f, Ui.TEXT, true))
        content.addView(Ui.space(this, 8))
        val saving = settingsCard()
        saving.addView(settingSwitch("Auto-save", "Save project snapshots while editing", settings.autoSave) { value ->
            settings.autoSave = value
            if (!value) autoSaveRunnable?.let { runnable -> handler.removeCallbacks(runnable) }
        })
        saving.addView(Ui.divider(this))
        saving.addView(preferenceSlider("Auto-save interval", 15, 300, settings.autoSaveIntervalSeconds) { value ->
            settings.autoSaveIntervalSeconds = value
        })
        content.addView(saving)
        content.addView(Ui.space(this, 18))

        content.addView(Ui.text(this, "Display", 16f, Ui.TEXT, true))
        content.addView(Ui.space(this, 8))
        val display = settingsCard()
        display.addView(settingSwitch("Keep screen on", "Prevent sleep while drawing", settings.keepScreenOn) { value ->
            settings.keepScreenOn = value
            updateKeepScreenOn()
        })
        display.addView(Ui.divider(this))
        display.addView(settingSwitch("Reduce motion", "Disable short screen transitions", settings.reduceMotion) { value ->
            settings.reduceMotion = value
        })
        content.addView(display)
        content.addView(Ui.space(this, 18))

        content.addView(Ui.text(this, "Performance", 16f, Ui.TEXT, true))
        content.addView(Ui.space(this, 4))
        content.addView(Ui.caption(this, "Lower history budgets reduce memory use without reducing canvas quality."))
        content.addView(Ui.space(this, 8))
        val performance = settingsCard()
        performance.addView(preferenceSlider("History entries", 4, 64, settings.historyEntries) { value ->
            settings.historyEntries = value
            document?.setHistoryBudget(value, settings.historyBytes)
        })
        performance.addView(Ui.divider(this))
        performance.addView(preferenceSlider("History memory (MB)", 8, 256, settings.historyMegabytes) { value ->
            settings.historyMegabytes = value
            document?.setHistoryBudget(settings.historyEntries, settings.historyBytes)
        })
        content.addView(performance)
        content.addView(Ui.space(this, 24))
        content.addView(fullWidth(Ui.button(this, "Back to menu", primary = true) { showMainMenu() }))
        scroll.addView(content)
        root.addView(scroll)
        animateIn(scroll)
    }

    private fun settingsCard(): LinearLayout = Ui.card(this).apply {
        setPadding(
            Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 4),
            Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 4)
        )
    }

    private fun settingSwitch(
        title: String,
        description: String,
        initial: Boolean,
        onChange: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, Ui.dp(this@MainActivity, 10))
        }
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        labels.addView(Ui.text(this, title, 15f, Ui.TEXT, true))
        labels.addView(Ui.caption(this, description))
        row.addView(labels)
        row.addView(Switch(this).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        })
        return row
    }

    private fun preferenceSlider(
        name: String,
        minimum: Int,
        maximum: Int,
        value: Int,
        onChange: (Int) -> Unit
    ): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, Ui.dp(this@MainActivity, 10))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val label = Ui.text(this, name, 14f, Ui.TEXT)
        label.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        header.addView(label)
        val badge = Ui.badge(this, value.toString())
        header.addView(badge)
        container.addView(header)
        container.addView(Ui.space(this, 4))
        val seek = SeekBar(this).apply {
            max = maximum - minimum
            setProgressTintList(ColorStateList.valueOf(Ui.ACCENT))
            setThumbTintList(ColorStateList.valueOf(Ui.ACCENT))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    badge.text = (minimum + progress).toString()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val current = seekBar ?: return
                    onChange(minimum + current.progress)
                }
            })
            this.progress = (value - minimum).coerceIn(0, max)
        }
        container.addView(seek)
        return container
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OPEN_PROJECT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            toast("Importing project…")
            executor.execute {
                try {
                    val imported = projectStore.importArchive(uri)
                    handler.post {
                        if (!destroyed && screen == Screen.MAIN) showEditor(imported)
                        else recycleDocument(imported)
                    }
                } catch (exception: Exception) {
                    toast("Could not import project: ${errorText(exception)}")
                } catch (_: OutOfMemoryError) {
                    toast("Not enough memory to import this project")
                }
            }
        } else if (requestCode == REQUEST_EXPORT_PROJECT) {
            if (resultCode != RESULT_OK) {
                pendingArchive = null
                return
            }
            val pending = pendingArchive ?: return
            pendingArchive = null
            val uri = data?.data ?: return
            executor.execute {
                try {
                    projectStore.exportArchive(pending.request, uri)
                    toast("Project backup exported")
                } catch (exception: Exception) {
                    toast("Could not export project: ${errorText(exception)}")
                } catch (_: OutOfMemoryError) {
                    toast("Not enough memory to export this project")
                }
            }
        } else if (requestCode == REQUEST_EXPORT_PNG) {
            if (resultCode != RESULT_OK) {
                pendingExport = null
                return
            }
            val pending = pendingExport ?: return
            pendingExport = null
            val uri = data?.data ?: return
            executor.execute {
                try {
                    projectStore.exportPng(pending.state, uri, pending.transparent)
                    toast("PNG exported")
                } catch (exception: Exception) {
                    toast("Could not export PNG: ${errorText(exception)}")
                } catch (_: OutOfMemoryError) {
                    toast("Not enough memory to export this PNG")
                }
            }
        }
    }

    private fun updateKeepScreenOn() {
        if (screen == Screen.EDITOR && settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun animateIn(view: View) {
        if (settings.reduceMotion) return
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(120L).start()
    }

    private fun fullWidth(view: View): View {
        view.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        return view
    }

    private fun formatDate(time: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time))

    private fun clearMainThumbnails() {
        recentContainer?.removeAllViews()
        recycleMainThumbnails()
    }

    private fun recycleMainThumbnails() {
        for (bitmap in mainThumbnails) if (!bitmap.isRecycled) bitmap.recycle()
        mainThumbnails.clear()
    }

    private fun recycleDocument(document: EditorDocument) {
        recycleState(document.snapshot())
    }

    private fun recycleState(state: EditorState) {
        val seen = IdentityHashMap<Bitmap, Boolean>()
        for (layer in state.layers) {
            if (!seen.containsKey(layer.bitmap) && !layer.bitmap.isRecycled) {
                seen[layer.bitmap] = true
                layer.bitmap.recycle()
            }
        }
    }

    private fun errorText(error: Throwable): String = error.message ?: error.javaClass.simpleName

    private fun toast(message: String) {
        if (destroyed) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        } else {
            handler.post { if (!destroyed) Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
        }
    }

    companion object {
        private const val REQUEST_OPEN_PROJECT = 4101
        private const val REQUEST_EXPORT_PNG = 4102
        private const val REQUEST_EXPORT_PROJECT = 4103
    }
}
