---
name: ibisrust-complete-project-knowledge
description: "Exhaustive English technical reference for IbisRust-Noir: every screen, control, tool, model operation, renderer/JNI function, persistence format, dependency, test, limitation, and feature-change record for Arena AI Agent Mode."
---

# IbisRust-Noir — Complete project knowledge

## Read first and how to use this reference

This is the exhaustive, continuously maintained technical reference for the application.
**In a new chat, read [Project continuity](project-continuity.md) first, then this file.
Before modifying anything, read both Skills and inspect the actual source/state.** This
file can also be used independently for feature-level questions after the continuity
snapshot has established which revision is current.

The reference describes the current source on `main` (`c0fb185`, the squashed re-upload)
plus the F-004 UI/UX refinement (PR #5, merged) and the F-005 workspace/multitouch/signing
work delivered from branch `arena/e080bfda-ibisrust-noir`.
“Implemented” means present in source; it does not imply on-device verification.
Update this file and the continuity file together whenever a feature, architecture,
procedure, configuration, or development state changes. The general quality-engine
Skill remains at `.agents/skills/vibecoding-quality-engine/SKILL.md` (with its README in
the same folder); the historical literal-space `agents/  skills/  …` path was deleted in
the re-upload. This reference does not replace or duplicate that Skill.

## 1. Product, architecture, and invariants

IbisRust-Noir (`com.ibisrust.noir`, application label `IbisRust Noir`) is a native Android
raster drawing studio. It has one launcher `Activity`, programmatic native views, local
project storage, and a C++ raster library. It is not a WebView application and declares no
network permission or runtime third-party library.

### Main components

| Component | Role |
|---|---|
| `MainActivity` | Owns screen navigation, editor controls, lifecycle, autosave/recovery, background executors, SAF import/export, and bitmap cleanup. |
| `DrawingView` | Custom `View` for canvas display, tool options, touch gestures, stroke sessions, fill, picking, pan/zoom/rotate, undo/redo, clear, resize, and flatten operations. |
| `EditorDocument` / `EditorState` / `Layer` | Copy-on-write document state, layer values, selected layer, dirty state, and bounded in-memory history. |
| `UndoRedoStack<T>` | Android-independent generic history with branch discard and entry/byte budgets. |
| `CanvasRenderer` | Native or framework layer composition, dirty-area rendering, thumbnails, and thread-local render caches. |
| `NativeBridge` / C++ | JNI declarations, bitmap locking, mask/stroke/shape/fill/blend/composite/pixel algorithms. |
| `ProjectStore` | App-private project library, recovery snapshots, custom ZIP import/export, PNG export, and thumbnails. |
| `SettingsStore` / `PaletteStore` | SharedPreferences for editor settings and color palettes. |
| `Ui` and dialog/view classes | Dependency-free Material-inspired widgets, editor/canvas/layer dialogs, and color-picker controls. |

### State and threading contracts

- `EditorState` contains `width`, `height`, `backgroundColor` (default transparent), a
  nonempty `layers` list, and a valid `selectedLayer` index. Every layer bitmap must match
  the canvas dimensions when committed.
- `Layer` contains `id: Long`, `name`, an ARGB_8888 `bitmap`, `visible` (default true), and
  `opacity: Int` (default 255). Layer IDs are allocated from the maximum initial ID plus one.
- `EditorDocument` has a UUID `projectId`, mutable `name` (default `Untitled`), `dirty`, and
  history budgets. State is immutable by convention; an edited layer receives a new bitmap.
  History snapshots share unchanged bitmaps. Explicit recycling is avoided for history or
  background encoders that may still reference an old snapshot.
- `MainActivity` uses a single-thread executor for project/import/export/resize work and a
  main `Handler` for UI callbacks. Disk methods in `ProjectStore` are synchronous and guarded
  by a lock. `DrawingView` has a separate single-thread fill executor. Commits occur on the
  UI thread; background work uses snapshots and document/version identity checks.
- `CanvasRenderer` keeps a `ThreadLocal<RenderCache>` holding visible layers (opaque and
  non-hidden, with original index) plus an optional flattened prefix bitmap of the unchanged
  layers below `selectedLayer`. A stroke reuses that prefix across working/commit states as
  long as the underlying layer bitmaps and opacities stay shared by reference, so a dirty-area
  frame blends only the edited layer and the layers above it.

### Color representation

Android and the public Kotlin/C++ color API use signed 32-bit ARGB values in `0xAARRGGBB`
form. Android `RGBA_8888` bitmap storage is premultiplied; on the supported little-endian
ARM/x86 targets, C++ accesses pixels as `0xAABBGGRR` words. `argbToNative` premultiplies
RGB and returns zero for alpha zero; `nativeToArgb` unpremultiplies with rounding. The
color-picker model deliberately retains exact ARGB channels for RGB/HEX/alpha edits instead
of always round-tripping through floating-point HSV.

## 2. Screens, navigation, panels, and buttons

### Main screen (`Screen.MAIN`)

The scrollable main menu opens with a brand lockup — `IBISRUST` (32 sp bold), a 44×4 dp
accent rule, and the letter-spaced `NOIR  ·  NATIVE DRAWING STUDIO` tagline (11 sp cyan) —
followed by:

| Control | Behavior |
|---|---|
| `New canvas` | Full-width primary button; opens `CanvasDialogs.newCanvas`, creates a document on the background executor and opens the editor. |
| `Open project` | Left half of a two-button row with `Settings`; opens `ACTION_OPEN_DOCUMENT` for a project archive. This is **archive import**, not the local-project card `Open` action. |
| `Settings` | Right half of the row; opens `Screen.SETTINGS`. (Renamed from `Settings & customization` in F-004.) |
| Recovery card | Appears only when `recovery/current/project.json` exists; an accent-outlined card (`Unsaved canvas found`) with a primary `Recover canvas` action that loads the snapshot into the editor. |
| Recent project cards | Up to 20 projects, sorted by descending `updatedAt`. Each card shows a 64 dp rounded thumbnail (clipped via `clipToOutline`), single-line ellipsized name, `width × height  ·  date` caption, a divider, and right-aligned compact `Open` (primary) and `Delete` (danger) buttons. The whole card body is also clickable and opens the project. |
| `Delete` / confirmation `Delete` | Deletes the app-private project after confirmation; `Cancel` dismisses. |
| Loading/empty/error states | `Loading projects…`; a centered empty block (`No projects yet` + `Create a canvas to get started.`); or `Could not read projects: …`. Damaged projects are skipped without hiding valid ones. |

The main screen reloads on resume and after asynchronous library operations. Thumbnails are
recycled when the screen is rebuilt.

### Editor screen (`Screen.EDITOR`)

The editor is a vertical layout: a compact top bar, the canvas (weight 1), and a
bottom-docked control area split into three sections — options panel, tool rail, and
action rail — so primary controls stay within thumb reach.

| Area | Controls and behavior |
|---|---|
| Top bar | Compact `Menu` (returns to the main screen and queues a save), then — since F-005 — compact **Undo/Redo arrow icons** (36–42 dp `ImageView`s with `ic_undo`/`ic_redo` vectors on `SURFACE_ALT` rounds, dimmed to 0.45 alpha when history is unavailable), the project title (tap → `Project name` rename dialog), compact `Save` (queues a save with a success toast), compact `PNG` (export options, then SAF). |
| Options panel | `SURFACE` block. Row 1: a 40 dp `ColorSwatchView` (checkerboard-backed) plus the live `#AARRGGBB` hex label — the whole target opens the color picker. Row 2 (F-005, **contextual**): the unified Shape selector — `Line` / `Rectangle` / `Oval` segment buttons plus the `Filled: off/on` toggle — visible only while a shape tool is active; `Filled` is disabled (alpha 0.45) for `Line`. Rows 3–5: full-width slider rows `Size` (1–200, suffix ` px`), `Opacity` (1–100, suffix `%`), `Smoothing` (0–100), each `[label 64 dp][SeekBar][live value badge]` with accent-tinted seek bars. Last row: a 12 sp muted **tool hint caption** (`toolHintText`) describing the active tool's one- and two-finger behavior. |
| Tool rail | Horizontal scroll bar (`SURFACE_ALT`) in fixed order: `Brush`, `Pencil`, `Eraser`, `Fill`, `Picker`, **`Shape` group button** (F-005; activates the last-used shape tool, default `Line`), `Pan`. The `Shape` button highlights whenever `Line`/`Rectangle`/`Oval` is active. The active tool uses an `ACCENT_DARK` pill, white bold text; inactive tools are transparent with muted text. (Line/Rectangle/Oval no longer have individual rail buttons — they live in the options-panel selector; behavior and native IDs are unchanged.) |
| Action rail | Horizontal scroll bar (`BACKGROUND`) with compact `Fit screen` (F-005 rename of `Fit`), `Layers · n` (live layer count), `Clear layer`, `Backup`, `Resize`. Undo/Redo moved to the top bar icons. `Backup` exports a custom `.ibis` ZIP through SAF. |
| Canvas | Displays the document over a transparency checkerboard and border. Touch drawing, picking, filling, panning, and two-finger transforms are handled by `TouchGestureState` (section 3). |

`Menu`, Back from editor/settings, pause, tool changes, undo/redo, clear, resize, and export
cancel an active stroke as appropriate. The activity retains current tool/color/brush choices
in memory across documents, but those choices are not stored in `SettingsStore`.

### Settings screen (`Screen.SETTINGS`)

The settings page (24 sp `Settings` heading + `Preferences are saved automatically`)
groups controls into three card sections, each card containing rows separated by 1 dp
`Ui.BORDER` dividers:

- **Saving** — `Auto-save` switch (default on); `Auto-save interval` slider (15–300 s,
  default 30) with a live value badge.
- **Display** — `Keep screen on` switch (default on; applied only in editor); `Reduce
  motion` switch (disables the 120 ms screen fade, default off).
- **Performance** — caption note plus `History entries` slider (4–64) and `History memory
  (MB)` slider (8–256), both with live badges; changes apply to the open document too.
- `Back to menu` primary button closes the page.

Sliders still commit their value on release (`onStopTrackingTouch`), so preferences are not
written on every tick.

### Dialogs and system pickers

| Dialog / picker | Controls and result |
|---|---|
| `New canvas` | Numeric `Width` and `Height` in one row separated by `×` (defaults 1024), a `Background` selector row (36 dp checkerboard `ColorSwatchView` + `Background: Transparent/White/Black/#AARRGGBB` label), `Cancel`, `Create`. Picking a background opens the native color picker. Invalid dimensions keep the dialog open and show errors. |
| `Resize canvas` | Same form with the current width/height/background, `Cancel`, `Apply`; validates the same dimension and pixel-area limits. |
| `Export PNG` | Caption with project name, checkbox `Transparent PNG (ignore canvas background)` (checked by default), `Cancel`, `Choose file`; then `ACTION_CREATE_DOCUMENT` with `image/png`. |
| `Project name` | Text input, `Cancel`, `Save`; blank names are rejected. |
| `Delete project?` | Project name warning, `Cancel`, `Delete`. |
| `Layers` | Caption `Listed from the top layer to the bottom layer`, then rows in **top-first** order (highest layer index first), `Done`, `Add`, `Duplicate`, `Delete selected layer`. Each row shows the name (accent `Selected` tag + accent outline on the active row), visibility switch, `Opacity n / 255` with a 0–255 seek, and compact `Select`, `Up`, `Down`. `Up` moves the layer up the canvas (`moveLayer(+1)`), `Down` toward the bottom (`moveLayer(-1)`); see section 5. |
| `Color picker` | Current/Previous previews, HEX input, HSB/RGB/Palette tabs, opacity slider with live value badge, `Cancel`, `Apply`; detailed in section 6. |
| Project import | `ACTION_OPEN_DOCUMENT`, category `OPENABLE`, type `*/*`, with ZIP/octet-stream MIME extras; request code 4101. |
| PNG export | `ACTION_CREATE_DOCUMENT`, request code 4102. |
| Project backup | `ACTION_CREATE_DOCUMENT`, type `application/zip`, suggested name `<project>.ibis`, request code 4103. |

## 3. Editor controls and canvas interactions

### Tool and option state

| Setting | Default | Range / behavior |
|---|---|---|
| Current tool | `Brush` | Changing tools cancels the active stroke and updates button highlighting. |
| Brush style | `SOFT_ROUND` | Six tips (`BrushStyle`: Soft, Hard, Marker, Airbrush, Calligraphy, Charcoal) selectable in a horizontal contextual row while `Brush` is active; changing style cancels an active stroke. Stored in memory only, not in `SettingsStore` or project files. |
| Current color | White (`#FFFFFFFF`) | Color-picker Apply updates it; the Picker tool updates it directly from the flattened canvas. |
| Brush size | 12 px | 1–200; passed to native mask drawing. |
| Brush opacity | 1.0 | UI 1–100 percent; internal clamp 0.01–1.0. |
| Smoothing | 0.35 | 0–1; freehand target is `raw + (target - raw) * (0.5 + (1 - smoothing) * 0.5)`. Thus 0 follows the raw point more closely and 1 applies the strongest implemented smoothing. |
| Shape filled | false | Used by rectangle and oval shape masks. |

### Gestures and display matrix

- Touch decisions live in **`ui/TouchGestures.kt`** (F-005): an Android-free
  `TouchGestureState` machine returning `TouchInstruction` lists that `DrawingView` applies.
  `ACTION_DOWN` maps the point through the inverse matrix, then starts one of: a pan (`Pan`
  tool or touch outside the document), a deferred `Fill`/`Picker` action armed for a clean
  single-finger release, or an in-progress stroke for drawing tools (including Line/
  Rectangle/Oval). Host unit tests in `TouchGestureStateTest` cover every transition.
- **Multitouch navigation (F-005 bug fix):** the moment a second pointer lands, an
  in-progress stroke preview is *discarded — never committed* — and any pending fill/pick is
  dropped, so two-finger navigation can never leave stray dots, strokes, or floods. Two-finger
  movement pans around the midpoint, changes distance for zoom, and changes angle for
  rotation. Three or more pointers keep the transform alive; dropping to one finger continues
  with single-finger panning driven by the remaining pointer (`SwitchToPan`). `Fill`/`Picker`
  execute only on a clean single-finger release (second finger or `ACTION_CANCEL` makes them
  no-ops). Cancellation and tool changes discard in-progress work. Stroke commit happens only
  on a clean single-finger `ACTION_UP`.
- Pan changes only the Android view `Matrix`; it does not resize or transform document pixels.
  `fitCanvas` resets the matrix, fits the document into the available view with 24 dp padding,
  and centers it. Size changes refit the canvas.
- The display uses a repeating 16×16-pixel checkerboard (`#2A2A2A` / `#202020`), a dark canvas
  background, filtered/anti-aliased bitmap drawing, and a `#606060` border. Dirty rectangles
  limit native stroke/composition work.
- `DrawingView` exposes configuration methods `setTool`, `setColor`, `setBrushSize`,
  `setBrushOpacity`, `setSmoothing`, and `setShapeFilled`, plus `refreshFromDocument`, `undo`,
  `redo`, `clearActiveLayer`, `resizeCanvas`, `flatten`, `cancelStroke`, and `dispose`.
  View overrides handle size, drawing, touch, click, and detachment. Detachment recycles
  display/checker bitmaps, shuts down the fill executor, clears the render cache, and removes
  the document callback. Color and brush-option changes affect subsequent operations; they do
  not recolor existing pixels. `DrawingView.resizeCanvas` is a synchronous convenience API;
  `MainActivity` uses the background build/commit resize path.

## 4. Tools and raster internals

### Tool inventory

`Tool` is declared in `DrawingView.kt`; native IDs are shared with `raster.h`.

| Tool | Native ID | Behavior |
|---|---:|---|
| `Brush` | 0, 1, 6–9 | Freehand mask driven by `BrushStyle`: 0 Soft round (softness 1.25), 1 Hard round (pencil edge), 6 Marker (45° flat chisel `max(|u|,|v|)`), 7 Airbrush (quadratic soft falloff), 8 Calligraphy (45° broad-edge anisotropic nib), 9 Charcoal (deterministic grain/speckle). All blend the selected ARGB color with mask coverage and brush opacity; only native ID 2 (`Eraser`) erases. |
| `Pencil` | 1 | Hard-edged freehand mask with 0/255 coverage inside the radius. |
| `Eraser` | 2 | Soft mask that scales destination alpha down; color is effectively irrelevant. |
| `Fill` | -1 | Asynchronous exact connected-region flood fill on the selected layer, tolerance 0, committed as `Bucket fill`. |
| `Picker` | -1 | Samples the flattened composite, including canvas background, and updates the current color; native pixel access is used when loaded, otherwise `Bitmap.getPixel`. |
| `Line` | 3 | Drag-defined line with a brush-soft round mask; `Filled` has no effect. |
| `Rectangle` | 4 | Drag-defined rectangle; outline uses brush-soft segments or filled uses hard 255 coverage. |
| `Oval` | 5 | Drag-defined ellipse; outline is approximated by 96 brush-soft segments or filled uses a hard ellipse mask. |
| `Pan` | -1 | View-only one-finger translation; drawing tools also pan when the touch starts outside the canvas. |

### Stroke pipeline

1. `beginStroke` requires `NativeBridge.isLoaded`, copies the selected layer to a mutable
   ARGB_8888 working bitmap, and allocates a full-canvas ALPHA_8 mask. `StrokeSession` freezes
   `toolId` (the selected `BrushStyle.nativeId` for `Brush`, otherwise `Tool.nativeId`) and the
   human-readable stroke label. A working `EditorState` replaces only that layer; the original
   remains the history/base bitmap.
2. Freehand movement draws distance-to-segment masks. Brush/eraser softness is 1.25; pencil
   is hard. Mask coverage uses the maximum of overlapping stamps, preventing repeated stamps
   from darkening a stroke. Long segments use an optimized candidate-strip path with the same
   coverage calculation as the bounding-box path.
3. Each dirty area is recomposited from the original layer, mask, color, opacity, and tool;
   this makes repeated preview composition idempotent rather than accumulating opacity.
4. `finishStroke` flushes the remaining raw segment, recycles the mask, and commits
   `before`/`after` with a label such as `Brush stroke`, `Line stroke`, or `Rectangle stroke`.
   Tool changes, document changes, cancellation, pause, and disposal discard uncommitted work.
5. Shapes are rebuilt from the drag start/current point. Outline rectangles use four brush
   segments; outline ovals use 96 segments. Filled rectangles/ellipses use hard coverage;
   their edges are not the soft brush antialiasing used by freehand tools.

### Fill, picking, and composition

- Fill copies the selected layer, runs `NativeBridge.fill` off the UI thread with tolerance
  0, then commits the copy on the main thread if the document has not changed. It does not
  fill the flattened composite or the canvas background. Native flood fill compares
  premultiplied native channels and uses a span stack for four-connected regions.
- Picker renders a temporary flattened bitmap and recycles it after reading a pixel. It does
  not open the color-picker dialog or record a recent color; recent colors are recorded when
  the color picker is applied.
- `CanvasRenderer.render` / `renderInto` first try JNI `composite`; on `UnsatisfiedLinkError`
  or `RuntimeException`, they fall back to Android `Canvas` drawing. The fallback respects
  visibility, opacity, and the dirty `area`. For partial (dirty-area) frames, the renderer
  copies the area from a cached flattened prefix of unchanged layers below the selected layer
  (`composite` of a single prefix bitmap over transparent), then calls JNI `compositeOver`
  (or an area-clipped framework overlay) for the remaining layers. Full-canvas renders blend
  all visible layers directly without allocating a prefix. Starting strokes and flood fill do
  **not** have a framework fallback.
- Native `compositeImages` / `compositeImagesOver` share `compositeLayersImpl`, which uses
  32-bit `scale255` (compiler multiply-shift for `/255`), skips transparent source pixels,
  overwrites directly for opaque 100% sources, and precomputes the topmost fully opaque layer
  per row to skip lower layers entirely. Equivalence with naive per-pixel blending is covered
  by randomized host tests.
- Native `compositeImages` starts with the requested background and blends layers in array
  order, so later array entries appear on top. JNI accepts at most 32 layers and requires
  matching layer/opacity array lengths and equal bitmap dimensions.

For completeness, the C++ API also exposes `validImage`, `validAlphaImage`, `clipRect`,
`argbToNative`, `nativeToArgb`, `blendNative`, `eraseNative`, both `clearImage` overloads,
both `drawMaskSegment` and `drawMaskShape` overloads, both `compositeStroke` overloads,
`fillImage`, `compositeImages`, and `imagePixel`. JNI `BitmapLock` validates RGBA_8888/A_8
formats and strides and unlocks pixels on destruction.

## 5. Document, layers, history, and canvas operations

### `EditorDocument` operations

| Operation | Behavior |
|---|---|
| `create`, `validateDimensions` | Create one transparent `Layer 1`; enforce 16–8192 per side and at most 16,000,000 pixels. |
| `snapshot`, `markSaved`, `markRecovery` | Return the current state; clear dirty only when the saved snapshot is the current identity; recovery marks dirty. |
| `setHistoryBudget` | Clamp entries to 4–64, enforce a positive byte budget, and trim existing history. |
| `commit` | Validate layer dimensions, push a weighted `Entry(before, after, label)`, publish `after`, mark dirty, trim, and notify. |
| `undo`, `redo` | Move history nodes and publish the corresponding state; mark dirty and notify. |
| `selectLayer` | Change only `selectedLayer` and notify; it does not create a history entry or mark the document dirty. |
| `addLayer` | Add a transparent layer named `Layer N`, select it, and commit `Add layer`; maximum 32 layers. |
| `deleteLayer` | Remove the selected layer by default, keep at least one, choose a nearby selection, and commit `Delete layer`. |
| `duplicateLayer` | Copy the selected bitmap, allocate a new ID, name it `<name> copy`, insert after the source, select it, and commit. |
| `moveLayer` | Move by the supplied direction with clamped target index and commit `Reorder layer`. |
| `updateLayer` | Update name/visibility/opacity (opacity clamped 0–255) and commit `Layer properties`; name editing is not exposed in the layer dialog. |
| `commitLayerBitmap`, `clearActiveLayer` | Replace a layer bitmap after dimension validation; clear creates a transparent bitmap and commits `Clear layer`. |
| `setBackground` | Commit a background-only change as `Canvas background`. |
| `buildResizedState`, `resize` | Validate new dimensions; scale every layer by the minimum width/height ratio with filtering and center it; background-only resize shares layers. Commit as `Resize canvas` or `Canvas background`. |
| `flatten`, `thumbnail` | Render a full bitmap or a thumbnail scaled so its largest dimension is at most the requested size (default 256). |

### Layer dialog

`LayersDialog.show` first adds the caption `Listed from the top layer to the bottom layer`,
then builds rows by iterating `state.layers` **in reverse** so the topmost layer (highest
index, drawn last by both renderers) appears first — matching ibisPaint/Photoshop-style
layer panels. Each row shows the layer name (single-line, ellipsized), an accent `Selected`
tag and 2 dp accent outline on the active row, the visibility switch, an
`Opacity n / 255` label with a 0–255 SeekBar (label updates live; the value commits on
release), and compact `Select`, `Up`, `Down` buttons. The row itself also selects the layer.
`Up` calls `moveLayer(1, index)` (towards the top of the canvas / higher index) and is
enabled while `index < lastIndex`; `Down` calls `moveLayer(-1, index)` and is enabled while
`index > 0`. `Add`, `Duplicate`, and `Delete selected layer` call the corresponding document
operations and rebuild the dialog. A failure to delete the last layer produces
`Keep at least one layer`.

**Ordering note (B-001, fixed in source by F-004):** both renderers draw index 0 first and
later indices on top (verified from `CanvasRenderer.renderWithFramework` and native
`compositeImages`). The old dialog listed index 0 first with `Up = moveLayer(-1)`, which was
reversed relative to the rendered stack; the list order and button directions are now
consistent. Device confirmation is still pending; `EditorDocument` cannot be host-tested
because it requires `android.graphics.Bitmap`.

### Undo/redo stack

`UndoRedoStack<T>` stores `Entry(before, after, label)` nodes with weights. Its public API is
`push`, `undo`, `redo`, `trim`, `allEntries`, and `clear`, plus `undoSize`, `redoSize`,
`canUndo`, and `canRedo`. A new push discards redo nodes. Undo adds to the front of redo;
redo removes from the front and returns to undo. `trim` retains at least one undo node and
evicts oldest undo nodes when entry or weighted-byte limits are exceeded; weight accounting
follows nodes as they move between stacks. `allEntries` returns undo nodes followed by redo
nodes. History is memory-only and is not written to project JSON or `.ibis` archives.

## 6. Color math, picker, and palettes

### `ColorMath`

| API | Contract |
|---|---|
| `clampByte`, `argb`, `alpha` / `red` / `green` / `blue` | Clamp channels to 0–255 and pack/unpack Android ARGB. |
| `clampUnit` | Clamp to 0–1; NaN becomes 0. |
| `normalizeHue` | Wrap degrees into 0–360; NaN/infinite hue becomes 0. |
| `hsvToArgb` | Convert hue/saturation/value plus alpha to ARGB with rounded channels. |
| `argbToHsv` | Convert ARGB to `Hsv(hue, saturation, value, alpha)`; achromatic colors use hue 0. |
| `parseHex` | Trim whitespace and one optional `#`; accept exactly 6 or 8 hexadecimal digits. Six digits mean opaque RGB; eight mean AARRGGBB. Invalid lengths/characters/signs return null. |
| `hex` | Format as uppercase `#AARRGGBB` using locale-independent formatting. |

HSV round trips can differ by one channel unit because of floating-point rounding. RGB,
HEX, and alpha edits in `ColorPickerModel` preserve exact entered ARGB channels. Native
premultiplied conversion collapses alpha-zero pixels to zero, so transparent RGB is not
guaranteed to survive a native raster round trip even though the picker model retains it.

### `ColorPickerModel`

The model owns `hue`, `saturation`, `value`, `alpha`, and `color`; `previousColor` is fixed at
the value with which the editing session opened. Its API is:

- `setHue`, `setSaturation`, `setValue`: update HSV and derive a new color.
- `setHsv`: normalize hue, clamp saturation/value/alpha, and derive the color.
- `setAlpha`: change only alpha and preserve exact RGB channels.
- `setRgb` / `setColor`: retain exact entered ARGB and derive HSV; `preserveHue` keeps the
  prior hue for achromatic/black edits when requested.
- `setHex`: strictly parse and apply a HEX value with hue preservation.
- `pureHueColor`: return the current hue at full saturation/value and opacity.

### Picker layout and interactions

The dependency-free `ColorPickerDialog` uses a scrollable dark `AlertDialog` with
`Cancel` and `Apply`, laid out top-to-bottom as: preview row (56 dp `Current` and
`Previous` `ColorSwatchView`s with checkerboard), monospaced letter-spaced HEX input
(accepts `#RRGGBB` or `#AARRGGBB`, displays `#AARRGGBB`), equal-width `HSB`/`RGB`/`Palette`
segment tabs (active tab filled `ACCENT_DARK`), the active tab's content, and the always
visible opacity section. `Current` updates as the model changes; `Previous` remains the
opening color.

| Tab / panel | Controls |
|---|---|
| `HSB` | `ColorWheelView` hue ring and `SaturationValueView` rotated diamond (horizontal saturation, vertical value) side by side (190 dp tall), then H (0–360), S (0–100), B (0–100) `ChannelControl`s. |
| `RGB` | R/G/B `ChannelControl`s (0–255). |
| `Palette` | Custom palette grid, compact `Add current` (primary) / `Remove`, `Recent colors` header with right-aligned compact `Clear`, and the recent-color grid. Tap a swatch to select it. |
| Always visible | Opacity section: `Opacity` title with a live value badge (`alpha · percent%`) and the transparency-aware `OpacitySliderView` (checkerboard track, 44 dp). The former numeric opacity field was removed in F-004 per the spec (slider is the single opacity input). |

Each `ChannelControl` is now **one row**: label, `−` stepper, numeric editor (50×36 dp),
`+` stepper, and the SeekBar sharing the row — three rows instead of six lines per tab.
`ChannelControl` synchronizes its SeekBar, numeric editor, and buttons through the model.
The originating focused editor may retain its text while other controls normalize; an
`updating` guard prevents recursive callbacks. Valid HEX input is applied as it is typed;
invalid HEX is never applied, and focus loss/Apply can report it (Apply always rejects it).
Apply validates HEX plus **only the active tab's** channel controls (HSB controls on the
HSB tab, RGB controls on the RGB tab, none on Palette) before recording the recent color
and invoking the selection callback; hidden editors are normalized by the subsequent
`syncControls`, so invalid text on a hidden tab can no longer block Apply (F-004 changed
this from validating every control). Cancel does not invoke the color-selection callback
or record a recent color; palette Add/Remove/Clear operations write preferences immediately
and are not rolled back by Cancel.

Custom views are:

- `ColorWheelView`: sweep-gradient hue ring, ring-only touch slop, angle-to-hue mapping.
- `SaturationValueView`: 45-degree rotated square with white-to-hue saturation gradient and
  transparent-to-black value gradient; touch coordinates are inverse-rotated.
- `ColorSwatchView`: checkerboard plus ARGB color and selection border.
- `OpacitySliderView`: checkerboard, transparent-to-opaque gradient, draggable thumb.
- `Checkerboard`: one lazily created shared 16×16 tile/shader.

Their public configuration/callback pairs are `setHue` / `onHueChanged`,
`setSelection` / `onSelectionChanged`, `setColor` / `setSelectedState`, and
`setValues` / `onOpacityChanged`; the views handle touch cancellation and detach shader resources.

### Palettes and `PaletteStore`

The picker declares default colors white, black, `#FF5252`, `#FFC107`, `#4CAF50`,
`#2196F3`, `#9C39B4`, `Ui.ACCENT` (`#2196F3`), and `Ui.CYAN` (`#4FC3F7`). The displayed
custom grid is `DEFAULT_COLORS + savedCustomColors` with duplicates removed, so the repeated
blue default is not shown twice.

`PaletteStore` uses SharedPreferences `ibisrust_palettes`:

| API / key | Behavior |
|---|---|
| `colors()` / `custom_colors` | Read up to 24 custom ARGB colors; invalid entries are skipped, duplicates removed, order retained. |
| `recentColors()` / `recent_colors` | Read up to 32 recent colors with the same parser rules. |
| `add(color)` | Add a new custom color; return false for an exact duplicate or a full palette. |
| `remove(color)` | Remove an exact custom color; return false if absent. Default colors are not removable unless explicitly added as custom. |
| `recordRecent(color)` | Put the applied color first, remove duplicates, retain at most 32. |
| `clearRecent()` | Remove the recent-colors preference. |
| Storage encoding | Comma-separated uppercase eight-digit ARGB values; six-digit input is interpreted as opaque. |

Palette grids use four columns below 420 dp screen width and six columns otherwise. Palette
persistence and touch behavior have host model coverage but no device verification.

## 7. Project persistence, recovery, import, and export

### `ProjectStore` API

| API | Behavior |
|---|---|
| `listProjects` | Read valid app-private project directories, skip damaged/hidden entries, sort by `updatedAt` descending. |
| `load` | Load a project and verify that metadata ID matches its directory. |
| `request`, `save`, `deleteProject` | Capture an immutable-by-convention snapshot; synchronously save under a lock; recursively delete a project. |
| `loadThumbnail` | Decode `cover.png`, allowing scaled thumbnail dimensions. |
| `hasRecovery`, `saveRecovery`, `loadRecovery`, `clearRecovery` | Check, write, load, and remove `recovery/current`; loading marks the document dirty. |
| `importArchive` | Copy an SAF URI to cache, safely extract a custom ZIP, read it, assign a new UUID, save it, and clean temporary files. |
| `exportPng` | Render the supplied state and compress PNG to an SAF output stream; transparent mode ignores canvas background. |
| `exportArchive` | Write a complete project snapshot to a temporary directory and ZIP its files to an SAF output stream. |

Private helpers implement atomic temporary/backup directory replacement, JSON metadata and
PNG layer reading/writing, bitmap bounds/dimension validation, ZIP extraction, canonical path
containment, and recursive deletion. A failed save attempts to restore an existing backup.

### On-disk format (format 1)

Projects live under `filesDir/projects/<projectId>`; recovery uses `filesDir/recovery/current`;
imports use `cacheDir/imports`. A project directory contains:

| File / field | Meaning |
|---|---|
| `project.json` | `format` (must be 1), `id`, `name` (default `Untitled`), `width`, `height`, `background` (ARGB integer), `selectedLayer`, `updatedAt`, and `layers`. |
| `layers` array | Each entry contains `id`, `name`, `visible`, `opacity`, and `file`; files are named `layers/%04d.png` by index. |
| `layers/*.png` | Full-canvas ARGB layer images; loading requires exact canvas dimensions, valid unique IDs, 1–32 layers, and valid selection. |
| `cover.png` | Rendered project thumbnail, scaled to a maximum dimension of 256 where needed. |

Reader defaults include `format = 1`, `background = 0`, `selectedLayer = 0`, `updatedAt = 0`,
layer ID `index + 1`, layer name `Layer N`, `visible = true`, and `opacity = 255`; the writer
emits the fields and sets `updatedAt` to the current time. Required metadata/layer file fields
are still validated when read.

The `.ibis` backup is a ZIP containing this custom format, not a claim of compatibility with
the official IbisPaint project format. Undo/redo history, editor tool state, and settings are
not included. Import rejects paths outside the extraction directory, more than 128 entries,
entries larger than 64 MiB when declared, and more than 256 MiB total copied/extracted data.
The import UI offers ZIP and octet-stream MIME types but ultimately validates this custom
format.

### Save and recovery flow

`MainActivity.queueEditorSave` captures a `ProjectRequest` and change version. With auto-save
enabled (or manual Save), it saves the project and clears recovery only if the version is
unchanged. With auto-save disabled, it writes a recovery snapshot. Save failures attempt a
recovery write and toast the original error. `scheduleAutoSave` uses the configured interval;
pause, menu navigation, and state changes schedule saves. `markSaved` protects against marking
a newer state saved after an asynchronous write.

PNG and archive exports capture snapshots before launching SAF. They do not include subsequent
edits made after capture. Import assigns a fresh project ID and immediately saves the imported
project; temporary archive/extraction directories are removed in `finally` blocks.

## 8. Settings, resources, and UI helpers

### `SettingsStore`

Preferences are stored in `ibisrust_settings`. Low-RAM detection is
`ActivityManager.isLowRamDevice || memoryClass <= 128`.

| Property / key | Default | Range | Effect |
|---|---|---|---|
| `autoSave` / `auto_save` | true | Boolean | Enable periodic project saves; disabling writes recovery snapshots instead. |
| `autoSaveIntervalSeconds` / `auto_save_interval` | 30 | 15–300 seconds | Delay between scheduled saves. |
| `reduceMotion` / `reduce_motion` | false | Boolean | Suppress the short screen fade. |
| `keepScreenOn` / `keep_screen_on` | true | Boolean | Set/clear `FLAG_KEEP_SCREEN_ON` in the editor. |
| `historyEntries` / `history_entries` | 16 low-RAM, otherwise 32 | 4–64 | Maximum undo entries. |
| `historyMegabytes` / `history_megabytes` | 24 low-RAM, otherwise 64 | 8–256 | History byte budget; `historyBytes` converts MiB to bytes. |

### Theme and widgets

| `Ui` color | Value | Use |
|---|---|---|
| `BACKGROUND` | `#202124` | Main screens/system bars. |
| `CANVAS_BACKGROUND` | `#18191B` | Area around the canvas. |
| `SURFACE` | `#303134` | Cards and editor panels. |
| `SURFACE_ALT` | `#3E3F42` | Buttons, inputs, rows. |
| `BORDER` | `#404144` | Subtle dividers and outlines (added in F-004). |
| `TEXT` | `#F1F1F1` | Primary text. |
| `MUTED` | `#B0B0B0` | Captions, slider labels, inactive tools. |
| `ACCENT` | `#2196F3` | Accent/sliders/selection/outlines. |
| `ACCENT_DARK` | `#1976D2` | Selected/primary buttons, active tool pill. |
| `CYAN` | `#4FC3F7` | Subtitle/icon accent. |
| `DANGER` | `#FF5252` | Destructive actions. |

`Ui` provides `dp`, `rounded`, `outlined` (fill + stroke, F-004), `text`, `button`,
`card`, `divider`, `space`, `horizontalSpace`, `sectionTitle`, `caption`, and `badge`
(live value pill, F-004). Buttons have no all-caps transformation, rounded backgrounds,
optional `primary`/`danger` styling, and an optional `compact` mode (36 dp height, 13 sp,
10 dp padding since F-005; 38/12 before) used by the editor rails, dialogs, and card
actions; default buttons keep the 44 dp minimum height.

The manifest declares the single exported launcher activity, RTL support, backup enabled,
and `configChanges="orientation|screenSize|keyboardHidden|smallestScreenSize"`; it uses
`adjustResize` and `Theme.Material.NoActionBar`. Resource colors define the dark system bars
and blue accents. Launcher resources provide a blue mark/cyan underline, including an
adaptive icon on API 26+. `app/proguard-rules.pro` keeps `NativeBridge` native method names
for JNI; release minification is currently disabled.

## 9. Complete source-file and API index

The following inventory covers every pre-existing project file. Detailed behavior is in the
sections above; this index is the map for future edits.

| Path | Contents / important API |
|---|---|
| `.github/workflows/build.yml` | Push/PR/manual Android CI; JDK 17, SDK 34, NDK/CMake, tests/debug APK/artifact upload; conditional release-signing steps (materialize keystore from secrets → `assembleRelease` → `apksigner verify --print-certs` against baseline → upload `ibisrust-noir-release-apk`) that are skipped when secrets are absent. |
| `.gitignore` | Gradle/Android/build, host-test, and OS artifact exclusions; since F-005 also `signing/keystore.properties`, `signing/*.keystore`, `signing/*.jks`. |
| `build.gradle.kts` | AGP 8.2.2 and Kotlin 1.9.22 plugin declarations. |
| `settings.gradle.kts` | Plugin/dependency repositories and `:app` inclusion. |
| `gradle.properties` | JVM heap, AndroidX/Jetifier disabled, nontransitive R, Kotlin style, NDK version. |
| `gradlew`, `gradlew.bat` | Gradle wrapper launchers. |
| `gradle/wrapper/gradle-wrapper.jar` | Wrapper binary. |
| `gradle/wrapper/gradle-wrapper.properties` | Gradle 8.2 distribution and wrapper paths. |
| `.agents/skills/vibecoding-quality-engine/SKILL.md` | General quality-engine Skill (the literal-space `agents/  skills/  …` copies were deleted in `c0fb185`; preserve these `.agents/skills/` files). |
| `.agents/skills/vibecoding-quality-engine/README.md` | Skill usage/install documentation. |
| `.agents/skills/vibecoding-quality-engine/project-continuity.md` | Primary continuity Skill (read first). |
| `.agents/skills/vibecoding-quality-engine/complete-project-knowledge.md` | This exhaustive reference. |
| `app/build.gradle.kts` | SDK/ABI/native build/version/dependencies; JUnit test dependency only; F-005 persistent release signing — loads `signing/keystore.properties` when present (all four keys required) and wires `signingConfigs.release` into the `release` build type, otherwise the release build stays unsigned. |
| `app/proguard-rules.pro` | JNI native-method keep rule. |
| `app/src/main/AndroidManifest.xml` | Application/activity/theme/launcher declaration. |
| `app/src/main/java/com/ibisrust/noir/MainActivity.kt` | Lifecycle and screen methods; brand header/menu actions/project cards (tap-to-open); editor top bar (Menu, Undo/Redo icon buttons since F-005, renameable title, Save, PNG), options panel (swatch+hex, contextual Shape selector + Filled, three badge slider rows, tool-hint caption), tool rail (Brush/Pencil/Eraser/Fill/Picker/Shape group/Pan), action rail (`Fit screen` first, `Layers · n`); `selectTool`/`updateToolButtons`/`toolHintText`/`iconButton`; save/autosave/settings card sections; SAF results; bitmap/toast helpers. |
| `app/src/main/java/com/ibisrust/noir/data/CanvasRenderer.kt` | `render`, `renderInto`, `thumbnail`, `clearCache`; native/framework fallback and thread-local cache. |
| `app/src/main/java/com/ibisrust/noir/data/NativeBridge.kt` | `isLoaded`; external `clear`, `drawMaskSegment`, `drawMaskShape`, `compositeStroke`, `fill`, `composite`, `compositeOver`, `pixel`. |
| `app/src/main/java/com/ibisrust/noir/data/PaletteStore.kt` | `colors`, `recentColors`, `add`, `remove`, `recordRecent`, `clearRecent`; 24/32 limits and preference encoding. |
| `app/src/main/java/com/ibisrust/noir/data/ProjectStore.kt` | ProjectInfo/ProjectRequest; list/load/request/save/delete/thumbnail/recovery/import/export methods and private format/ZIP/path helpers. |
| `app/src/main/java/com/ibisrust/noir/data/SettingsStore.kt` | Six persisted properties and low-RAM defaults described above. |
| `app/src/main/java/com/ibisrust/noir/model/Document.kt` | `Layer`, `EditorState`, `EditorDocument`; all document/layer/resize/history operations and constants. |
| `app/src/main/java/com/ibisrust/noir/model/UndoRedoStack.kt` | Generic `Entry`, `Move`, `Node`; push/undo/redo/trim/allEntries/clear and redo discard. |
| `app/src/main/java/com/ibisrust/noir/ui/BrushStyle.kt` | `BrushStyle` enum: six tip presets with label, native ID (0, 1, 6..9), description, and `fromNativeId`. |
| `app/src/main/java/com/ibisrust/noir/ui/CanvasDialogs.kt` | `newCanvas`, `resize`, `exportPng`, `rename`; `Width × Height` row form, checkerboard `BackgroundRow` selector, input/validation helpers. |
| `app/src/main/java/com/ibisrust/noir/ui/ColorMath.kt` | `Hsv` and all conversion/clamping/HEX functions. |
| `app/src/main/java/com/ibisrust/noir/ui/ColorPickerDialog.kt` | Picker tabs, previews, HSB/RGB/palette panels, opacity slider + live badge, single-row `ChannelControl`, synchronization, active-tab validation, palette rendering. |
| `app/src/main/java/com/ibisrust/noir/ui/ColorPickerModel.kt` | HSV/ARGB model, previous color, exact RGB/HEX/alpha and hue-preservation methods. |
| `app/src/main/java/com/ibisrust/noir/ui/ColorPickerViews.kt` | `Checkerboard`, `ColorWheelView`, `SaturationValueView`, `ColorSwatchView`, `OpacitySliderView` and their setters/callbacks/touch handling. |
| `app/src/main/java/com/ibisrust/noir/ui/DrawingView.kt` | `Tool`, `StrokeSession`; public setters/operations, touch (delegating to `TouchGestureState` via `applyInstructions`), draw/fill/picker/transform/render/dispose internals; `cancelStroke` resets gesture state, private `discardActiveStroke` drops only the preview. |
| `app/src/main/java/com/ibisrust/noir/ui/TouchGestures.kt` | F-005 Android-free touch state machine: `TouchMode`, `TouchGesture`, `TouchPending`, sealed `TouchInstruction`, `TouchGestureState.down/pointerDown/pointerUp/up/cancel/reset`. |
| `app/src/main/java/com/ibisrust/noir/ui/LayersDialog.kt` | `show`, `rebuild`, `changed`, `layerRow`; top-first layer list, selected-row outline, `Up`/`Down` = `moveLayer(±1)`. |
| `app/src/main/java/com/ibisrust/noir/ui/Ui.kt` | Dark palette (plus `BORDER`) and all widget/layout helpers (`rounded`, `outlined`, `badge`, `button(compact)`, `card`, `divider`, …). |
| `app/src/main/cpp/CMakeLists.txt` | Builds shared `ibisrust` from `raster.cpp` and `ibisrust_jni.cpp`; C++11, warnings/O2, log/jnigraphics/android links. |
| `app/src/main/cpp/raster.h` | `Image`, `AlphaImage`, `Rect`, native tool IDs (including brush presets 6..9), validation/clipping, color/blend/clear/mask/stroke/fill/composite/compositeOver/pixel declarations. |
| `app/src/main/cpp/raster.cpp` | Color conversion, premultiplied blending/erasing, segment/shape masks, long-segment optimization, flood fill, composition, pixel access. |
| `app/src/main/cpp/ibisrust_jni.cpp` | `BitmapLock` and JNI implementations for every `NativeBridge` external method; 32-layer bound and resource cleanup. |
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | Vector launcher foreground. |
| `app/src/main/res/drawable/ic_undo.xml`, `ic_redo.xml` | F-005 24 dp undo/redo arrow vectors (`#F1F1F1`) for the top-bar icon buttons. |
| `app/src/main/res/mipmap-anydpi/ic_launcher.xml` | Legacy/vector launcher icon. |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` | Adaptive launcher icon. |
| `app/src/main/res/values/colors.xml` | System background and accent resources. |
| `app/src/main/res/values/strings.xml` | Application name. |
| `app/src/main/res/values/themes.xml` | Material dark no-action-bar theme and system-bar colors. |
| `app/src/test/java/com/ibisrust/noir/model/UndoRedoStackTest.kt` | Three history tests: undo/redo/branch discard, trimming, empty stack. |
| `app/src/test/java/com/ibisrust/noir/ui/ColorMathTest.kt` | Four tests: primary conversions, rounding tolerance, strict HEX, hue/channel clamping. |
| `app/src/test/java/com/ibisrust/noir/ui/ColorPickerModelTest.kt` | Six tests: synchronized HSB, achromatic hue, HEX/alpha, exact channels, invalid values. |
| `app/src/test/java/com/ibisrust/noir/ui/TouchGestureStateTest.kt` | F-005: sixteen gesture-combination tests — two-finger navigation never commits a stroke, fill/picker deferral and interruption, three-finger transforms, outside-canvas pan, cancel/reset/stale-stroke paths, shape-tool parity. |
| `signing/README.md` | F-005 release-signing contract: keystore/credentials layout, baseline certificate SHA-256, backup/reuse procedure, CI secret names, manual verification commands. (`release.keystore` and `keystore.properties` are gitignored.) |
| `tools/README.md` | Host verifier usage and its non-substitute for Android/device testing. |
| `tools/requirements-dev.txt` | Optional `tree-sitter` and `tree-sitter-kotlin` parser dependencies. |
| `tools/test_raster.cpp` | Host C++ tests for layout, mask accumulation, stroke/eraser, alpha masks, long segments/equivalence, fill, composition/clipping. |
| `tools/verify.py` | Project shape/XML/JNI checks, optional Kotlin parser, host C++ test compilation/execution; `--skip-raster`. |

## 10. Dependencies, build, tests, and verification

### Build configuration

- Root plugins: `com.android.application` 8.2.2 and `org.jetbrains.kotlin.android` 1.9.22.
- App: namespace/application ID `com.ibisrust.noir`; compile/target SDK 34; min SDK 24;
  version 1.0.0; Java/Kotlin JVM target 1.8; release minification disabled.
- Native: CMake 3.22.1, NDK 25.1.8937393, C++11, `-O2 -fno-strict-aliasing`; ABIs
  `armeabi-v7a`, `arm64-v8a`, `x86_64`.
- Gradle properties: `-Xmx2g`, UTF-8, AndroidX and Jetifier disabled, nontransitive R classes,
  official Kotlin style. Wrapper distribution is Gradle 8.2.
- Runtime dependencies: Android framework only. Test dependency: `junit:junit:4.13.2`.
- **Release signing (F-005):** one persistent keystore at `signing/release.keystore`
  (alias `ibisrust-release`, RSA 2048, validity 10 000 days, baseline certificate SHA-256
  `C6:53:F9:…:E8:66` — full value and procedure in `signing/README.md`) with credentials in
  `signing/keystore.properties`; both files are gitignored and never regenerated by builds.
  The Gradle script only configures the `release` signing config when the properties file
  contains all four keys. CI materializes the same two files from the repository secrets
  `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`,
  `RELEASE_KEY_PASSWORD`.

### CI

`.github/workflows/build.yml` runs on push, pull request, and `workflow_dispatch` on
`ubuntu-22.04`. It uses `actions/checkout@v7`, `actions/setup-java@v6` (Temurin 17),
`android-actions/setup-android@v4`, and installs platform 34, build-tools 34.0.0, NDK
25.1.8937393, and CMake 3.22.1. The build command is:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug
```

It uploads `app/build/outputs/apk/debug/*.apk` as `ibisrust-noir-debug-apk`, fails if no file
is found, and retains artifacts for 14 days.

When the release-signing secrets exist (presence mirrored into the job env var
`HAS_RELEASE_SIGNING`, because the `secrets` context is not usable in a job-level `if`),
four extra steps run: materialize `signing/release.keystore` + `signing/keystore.properties`
from the secrets (values only ever in process env), `./gradlew assembleRelease`,
`apksigner verify --print-certs` asserting the APK signer digest equals both the keystore
digest and the hardcoded baseline from `signing/README.md`, then upload of
`ibisrust-noir-release-apk` (90 days). Without secrets the steps are skipped and the
workflow behaves exactly as before — a missing configuration is never reported as
configured.

### Host checks and tests

Run from the repository root:

```sh
python3 tools/verify.py
# Structural checks without compiling host raster tests:
python3 tools/verify.py --skip-raster
```

The verifier checks required project files, min SDK/ABIs, absence of WebView/HTML/CSS/JS,
wrapper presence, XML parsing, and exact Kotlin/JNI method-name agreement. If the optional
parser packages from `tools/requirements-dev.txt` are installed, it also parses Kotlin.
Otherwise Kotlin syntax is reported as `SKIP`. With a host C++ compiler it compiles and runs
`tools/test_raster.cpp` with `raster.cpp` using C++11, optimization, warnings, and pedantic
checks. These checks do not replace Gradle, an Android build, or device testing.

**Local Kotlin type-check (available since F-004):** Gradle cannot run in this sandbox, but
all `app/src/main` sources compile with Kotlin 1.9.22 against an API-34 `android.jar`, and
the unit tests run on the host against a minimal JUnit stand-in. (F-005 note: because the
baseline code has no `R` references, host compiles add a throwaway `R` stub outside the
repository for the two `R.drawable.ic_*` references; Gradle generates the real `R`.)
Required artifacts, all
downloadable from allowed hosts: Temurin JRE 17 via the PyPI `jdk4py` wheel, the official
`kotlinc` distribution via the npm `kotlin-compiler@1.9.22` tarball, and `android.jar` via
`api.github.com/repos/Sable/android-platforms/contents/android-34/android.jar` with
`Accept: application/vnd.github.raw`. Exact commands are in
[project-continuity.md](project-continuity.md#local-kotlin-type-check-procedure-no-android-sdk-required).
Report this as type-check/host evidence only.

There are 33 Kotlin test methods in the five test files listed in section 9 (16 F-005
gesture-combination tests, 4 F-006 `BrushStyleTest` tests). The host native suite covers
color layout, non-accumulating masks, stroke opacity/eraser, alpha masks, long-diagonal and
optimized-segment equivalence, connected/randomized fill, composition/clipping, brush presets
(shapes, falloff, deterministic grain, long-segment equivalence) and `compositeImagesOver` /
opaque-row / randomized multi-layer equivalence. In the F-004 session the local verifier (project shape, JNI, Kotlin syntax, raster)
passed, the local type-check passed, and all 13 unit tests passed; CI runs for the branch are
recorded in the change register. Earlier CI evidence: the color-picker head `87dd32c` runs
`50446179541`/`50446169479` and the `c0fb185` main push run `50515991286` succeeded.
F-005 re-ran the same gates (type-check, 29/29 tests, verifier) locally; CI runs
`50530577906` (push) and `50530608529` (pull_request) passed with the four release-signing
steps skipped (secrets not configured), so signing verification remains pending.
No local Gradle build, APK inspection, emulator, or device test was available; GitHub artifact
downloads previously failed with blob-storage `EOF`. Do not claim a locally inspected APK or
runtime result.

## 11. Limitations, known issues, and open work

| Status / priority | Finding | Evidence and required follow-up |
|---|---|---|
| Fixed in source / P1 (device confirm pending) | Layer list order and `Up`/`Down` were reversed relative to visual compositing (B-001). | F-004 lists layers top-first and uses `Up = moveLayer(+1)`, `Down = moveLayer(-1)`; both renderers draw later indices on top (source-confirmed). Confirm the user-visible result on a device; a host regression test is not possible without `android.graphics.Bitmap`. |
| Fixed in source / P1 (device confirm pending) | Multitouch navigation could leave stray marks: a second finger mid-stroke *committed* the stroke (`finishStroke`), and Fill/Picker executed on touch-down so an interrupted tap still painted (B-002). | F-005 routes all touch decisions through `TouchGestureState`: second finger cancels the stroke preview, fill/pick are deferred to a clean release, three-finger transforms no longer drop to `NONE`. 16 host tests in `TouchGestureStateTest` pass; real-finger combinations still need device testing. |
| Fixed in source / P1 (device smoothness confirm pending) | User reported the editor stuttering with more than 2 layers. | F-007: `CanvasRenderer` caches the flattened base of unchanged layers below the edited layer (dirty-area frames blend ~1 layer instead of N); native `compositeImages` uses 32-bit scale255, transparent-pixel skip, opaque-row skip; `compositeOver` added; framework fallback respects `area`. 24 randomized equivalence trials + host benchmark (~2x native composite for 4 layers) pass. Confirm real-device smoothness with the CI test APK. |
| Verification gap / P1 | No emulator or on-device verification yet; CI debug APK artifact was downloaded and archive-inspected for the F-006/F-007 build (earlier sessions had artifact download EOF). | CI success plus APK archive integrity is build evidence only. Install the debug APK and smoke-test brushes, undo labels, and drawing with 3–8 layers; do not claim runtime smoothness from host checks. |
| Configuration pending / P2 | Release signing is fully wired (keystore, gitignored credentials, Gradle config, CI verify+upload steps), but this session's GitHub token cannot write Actions secrets (`403 Resource not accessible` even listing them). | Local `signing/keystore.properties` signing path is complete. The four CI secrets (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) must be set by a maintainer (repo Settings → Secrets, or a token with secrets write); until then CI skips the release steps and **no signed release has been verified** — do not claim one exists. |
| Design limitation / P1 | Drawing and flood fill require the native library; only rendering has a framework fallback. | `beginStroke` and `fillAt` check `NativeBridge.isLoaded`. Test supported ABIs and report unsupported-device behavior. |
| Source-review risk / P2 | Screen/document state is not restored from `savedInstanceState`. | Manifest handles several configuration changes, but process death can lose the current screen/document unless a save/recovery snapshot exists. Test rotation/process death before changing lifecycle code. |
| Source-review risk / P2 | Asynchronous resize/fill/export paths need stale-result and bitmap-ownership scrutiny. | Resize checks document/version but does not recycle a stale resized result; fill checks document identity/session; exports use captured snapshots. Test rapid navigation/editing and low memory. |
| Fixed in source / P2 (device confirm pending) | Hidden color-picker controls used to participate in Apply validation. | F-004 validates HEX plus only the active tab's controls; hidden editors are normalized by `syncControls`. Residual focus/input edge cases still deserve device testing. |
| Unverified runtime / P2 | Palette persistence, exact picker interaction, save/recovery, import/export, gestures, and history UI lack device coverage. | Add device/emulator smoke tests and round-trip checks; do not mark these complete from host model tests alone. |
| Documentation gap / P3 | No root `README.md` in the merged tree. | Historical commits relocated the Skill docs; usage is in the existing Skill README and `tools/README.md`. Do not create an unrequested replacement in this task. |
| Minor source observation / P3 | The default palette declares `#2196F3` twice. | `distinct()` prevents a duplicate displayed swatch; clean up only if desired, with a palette regression check. |
| Roadmap state | No explicit planned or abandoned application feature was found in source/history. | Do not invent roadmap items. Record future requests in section 12 with an explicit status and reason. |

Absent capabilities include pressure/tilt input, selection/transform tools, text, custom
imported brush textures or blend modes (F-006 adds six procedural tips), layer masks, cloud
sync, persistent undo history, and guaranteed
official-IbisPaint archive compatibility. They are **not implemented and are not approved
planned features merely by appearing in this list**; add them to the change register only
when the user requests them.

## 12. Feature/change register and maintenance contract

### Current register

| ID | Status | Feature / decision | Source / verification |
|---|---|---|---|
| F-001 | Implemented | Initial native Android app, raster editor, layers/history, persistence, and CI. | `b993ed7000a5baa06aa558178614aea208d542c5`; PR #1 merge `245db1ac7f76b33c3c09110d49e7925a1eed0863`; CI build evidence, not device proof. |
| D-001 | Completed documentation move (superseded path) | Relocated general Skill and README into the literal space-containing `agents/` path; the live copies are now `.agents/skills/vibecoding-quality-engine/` after the `c0fb185` re-upload. | `36793283929abbad1bb408f6aec6d8b0d63f1d4d`, `cd89159b5ede79cbf334f53ee83e05245eabcdb2`; preserve the `.agents/skills/` location. |
| F-002 | Implemented | Applied Classic Dark charcoal/blue/cyan visual direction. | `a050c6cf5c6dfeda5d89ae5453101508622b80fc`; PR #2 merge `bfdf9b7866072e67916f1f1adb0fe6f47ec435fc`. |
| F-003 | Implemented | Redesigned native color picker with Android-independent math/model/views, exact ARGB edits, synchronized HSV, strict HEX, Previous/Current, and palettes. | `87dd32c82d5ca726941e2544c5b4e8fc19e9a162`; PR #3 merge `20d5976bdf95f3b6b4cf602b4e42f7cd34e2ccdb`; CI runs passed. |
| F-004 | Implemented | UI/UX refinement: modernized main menu, project cards (tap-to-open, dividers, compact actions), settings cards, editor bottom dock (options panel with swatch+hex and badge slider rows, scrollable tool rail with accent active pill, scrollable action rail with `Fit` and `Layers · n`), ibisPaint-style color picker (monospace HEX, segmented tabs, 56 dp previews, single-row channel controls, opacity slider + live `alpha · percent%` badge replacing the numeric field, active-tab Apply validation), compact canvas dialogs with checkerboard background row, top-first layers dialog with corrected `Up`/`Down`, `Ui.BORDER`/`outlined`/`badge`/`button(compact)` design helpers. No new dependencies, no added animations, no drawing-engine changes. | Branch `arena/e080bfda-ibisrust-noir` off `c0fb185`, PR #5; changed files: `MainActivity.kt`, `Ui.kt`, `ColorPickerDialog.kt`, `CanvasDialogs.kt`, `LayersDialog.kt`. Local kotlinc 1.9.22 type-check, 13/13 unit tests, and `tools/verify.py` passed; CI push `50521368350` and pull_request `50521405650` green. Device confirmation still pending. |
| B-001 | Fixed in source (device confirm pending) | Layer list/order and Up/Down semantics corrected by F-004: top-first list, `Up = moveLayer(+1)`, `Down = moveLayer(-1)`. | Source-confirmed render order; no host test possible without `android.graphics.Bitmap`; device reproduction still to be performed. |
| F-005 | Implemented (signing CI secrets pending) | Drawing-workspace refinement: (1) top bar gains compact Undo/Redo arrow icons (`ic_undo`/`ic_redo`), removed from the action rail; (2) Line/Rectangle/Oval merged into one `Shape` rail group with a contextual options-panel selector (segments + `Filled` toggle, hidden unless a shape tool is active; `Filled` disabled for Line) — drawing behavior, settings, and native IDs unchanged; (3) multitouch root-cause fix (B-002) via the new Android-free `TouchGestureState` state machine; (4) usability: `Fit` → `Fit screen`, tool-hint caption per tool, compact buttons 36/10, contextual control enablement; (5) persistent release signing: one gitignored keystore + `keystore.properties`, conditional Gradle `signingConfigs.release`, CI materialize→`assembleRelease`→`apksigner` baseline verification→artifact upload, `signing/README.md` backup/reuse contract. No new dependencies, no added animations, no drawing-engine changes. | Branch `arena/e080bfda-ibisrust-noir` (base `e800a6f`, the merged F-004 tip); changed files: `MainActivity.kt`, `DrawingView.kt`, `Ui.kt`, new `ui/TouchGestures.kt`, new `TouchGestureStateTest.kt`, new `ic_undo.xml`/`ic_redo.xml`, `app/build.gradle.kts`, `.github/workflows/build.yml`, `.gitignore`, `signing/README.md`. Local kotlinc 1.9.22 type-check, 29/29 unit tests (16 new gesture tests), and `tools/verify.py` passed; CI push `50530577906` and pull_request `50530608529` green (`testDebugUnitTest assembleDebug` + APK upload; PR #6 OPEN/MERGEABLE/CLEAN). CI release-signing steps **skipped as designed** (shown as `-` in both runs) because the four Actions secrets could not be created from this session (token 403 on the secrets API); no signed APK has been verified yet. Device confirmation still pending. |
| B-002 | Fixed in source (device confirm pending) | Multitouch navigation could leave stray marks: a second finger mid-stroke committed the stroke; Fill/Picker ran on touch-down so interrupted taps still acted; 3+ finger transitions could drop the gesture to `NONE`. | F-005: second finger discards the stroke preview (`CancelStroke`, never `CommitStroke`), fill/pick deferred to a clean single-finger release, `pointerUp` keeps transforms with ≥3 fingers and switches to pan at 2. Verified by 16 host tests in `TouchGestureStateTest`; real-finger combinations remain a device test. |
| F-006 | Implemented | Six Brush tip presets: Soft, Hard, Marker, Airbrush, Calligraphy, Charcoal (`ui/BrushStyle.kt`), selectable in a horizontal contextual row while `Brush` is active; per-tool hint reflects the active preset; `StrokeSession` freezes `toolId`/label so undo entries read e.g. `Marker brush stroke`. Native IDs 0/1 plus 6–9 in `raster.h`; only `TOOL_ERASER` (2) erases, so project format and existing JNI signatures are unchanged. | Branch `arena/brushes-layer-perf` off PR #6 head `10f1d84`; changed files: `BrushStyle.kt`, `DrawingView.kt`, `MainActivity.kt`, `raster.h`, `raster.cpp`, `tools/test_raster.cpp`, new `BrushStyleTest.kt`. Local kotlinc 1.9.22 type-check, 33/33 unit tests, `tools/verify.py` including new C++ `testBrushPresets` passed; CI APK run evidence appended when available. Device appearance/feel still pending. |
| F-007 | Implemented (device smoothness confirm pending) | Layer-performance optimization for >2 layers: `CanvasRenderer` caches a flattened prefix of the unchanged layers below `selectedLayer` and reuses it across working/commit states by bitmap identity; partial renders copy the dirty area from that base and blend only the remaining layers via new JNI `compositeOver`; full-canvas renders skip the prefix; framework fallback now respects dirty `area` instead of redrawing the whole canvas. Native `compositeImages`/`compositeImagesOver` share `compositeLayersImpl` with 32-bit `scale255`, transparent-source skip, opaque overwrite, and topmost-opaque-row skip. | Branch `arena/brushes-layer-perf`; changed files: `CanvasRenderer.kt`, `NativeBridge.kt`, `raster.h`, `raster.cpp`, `ibisrust_jni.cpp`, `tools/test_raster.cpp`. Local type-check, 33/33 tests, `tools/verify.py` (24 randomized multi-layer equivalence trials) passed; host benchmark 4 layers / 300x300 dirty area: 1.75 ms → 0.89 ms (~2x native composite speedup), plus N→1 layer passes per stroke frame via prefix cache. Device smoothness still to be confirmed from the CI test APK. |
| V-002 | Implemented (device test pending) | Fresh debug APK for this test update built by GitHub Actions (`.github/workflows/build.yml`) on `arena/brushes-layer-perf`, PR #7 stacked on PR #6. | Push run `53050903441` and PR run `53050926554` green; `ibisrust-noir-debug-apk` downloaded successfully via `gh run download -n ibisrust-noir-debug-apk` (1.6 MB, SHA-256 `9dec54adfafb6926c27f7acfcc20e1e0ca1cb9b823ab9b2ce21230972eb68768`, `unzip -t` clean, `libibisrust.so` present for arm64-v8a, armeabi-v7a and x86_64). On-device smoke test still required. |
| V-001 | Open verification task | Complete Android build and device/runtime validation, including persistence and import/export. | Local APK/device unavailable; artifact download EOF recorded; local type-check now available (section 10). |
| DOC-001 | Open documentation gap | Root README is absent. | Merged tree inspection; no replacement created for this task. |
| PLAN-001 | None recorded | Planned application features. | No explicit roadmap/TODO found; future requests must be added explicitly. |
| AB-001 | None recorded | Abandoned application features. | No explicit abandonment found; documentation moves are not product abandonment. |

### Required protocol for every future change

For **every future feature addition, modification, or removal**, add or update a row in this
register and update both Skills in the same change. Do not silently delete the old entry.

1. **Addition:** assign an ID and status (`planned`, `implemented`, or `blocked`); record the
   user-visible behavior, screens/controls/interactions, source files, dependencies/configuration,
   persistence/rendering effects, limitations, and tests. Mark verification separately.
2. **Modification:** reference the prior ID and record old versus new behavior, migration or
   compatibility effects, changed files/configuration, and superseded decisions. Keep useful
   history rather than overwriting it without a note.
3. **Removal:** mark the entry `removed` or `abandoned`, record the reason, replacement or
   migration path, and every affected screen/API/document reference. Do not remove a feature
   from the register without recording its disposition.
4. Update the relevant sections here and the current-state/priority/commit sections in
   [project-continuity.md](project-continuity.md). Inspect source and recent commits, run the
   real relevant checks, and state exactly what passed, was skipped, or remains unverified.
5. Never mark unfinished or untested functionality as completed, and preserve the existing
   general quality-engine Skill without creating duplicate Skills.

### Documentation change record

| Baseline | Record |
|---|---|
| `20d5976` | Initial exhaustive reference created from the complete source inventory, commit/PR history, CI results, and host verifier. Future changes must append/update the register above and the continuity snapshot. |
| `c0fb185` + F-004 | Reference re-anchored to the squashed `c0fb185` main; F-004 UI/UX refinement documented across screens, dialogs, color picker, layer ordering, `Ui` helpers, verification procedure, and the register. Local type-check/unit-test/verifier evidence recorded; CI and device results to be appended when available. |
| F-005 | Editor-screen and gesture sections rewritten for the unified `Shape` tool, top-bar Undo/Redo icons, tool hint, `Fit screen`, and the `TouchGestureState` architecture; `Ui` compact sizing note updated; new files indexed (`TouchGestures.kt`, `TouchGestureStateTest.kt`, `ic_undo`/`ic_redo`, `signing/README.md`); build/CI sections document the persistent signing pipeline and conditional release verification; test count 13 → 29; register rows F-005/B-002 added; limitations gain the pending-secrets row. CI and device evidence to be appended when available. |
| `10f1d84` + F-006/F-007 | Tool and option sections updated for `BrushStyle` presets; stroke pipeline, renderer/threading/composition sections and file index updated for cached prefix, `compositeOver`, and native compositor optimizations; test counts 29 → 33 plus new C++ brush/composite suites; register rows F-006/F-007/V-002 and multi-layer-lag limitation added. CI APK and device evidence to be appended when available. |
