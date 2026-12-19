---
name: ibisrust-project-continuity
description: "Primary IbisRust-Noir continuity Skill for Arena AI Agent Mode. Read first in every new chat to recover the product, architecture, repository state, decisions, bugs, priorities, and safe next steps."
---

# IbisRust-Noir — Project continuity

## Read first and scope

**This is the primary Skill and must be read first in every new chat.** Then read
[Complete project knowledge](complete-project-knowledge.md) for the exhaustive feature,
API, persistence, rendering, and build reference.

**Before modifying anything, read both new Skills.** After reading them, inspect the
actual repository and recent changes; do not rely on this snapshot alone. These two
files are project-specific documentation and do not replace the general quality-engine
Skill at `agents/  skills/  vibecoding-quality-engine /SKILL.md` (the path contains
literal spaces, including the space after `vibecoding-quality-engine`). Preserve that
Skill and its README; do not create a duplicate.

## 1. Product and architecture

IbisRust-Noir is a native Android drawing studio with a Classic Dark interface. It
provides layered raster editing, brush/pencil/eraser and shape tools, flood fill,
color picking, undo/redo, local project storage/recovery, PNG export, ZIP-based
`.ibis` backups, and a native color picker. It is a single-`Activity` app, not a web
app; the verifier explicitly checks that WebView, HTML, CSS, and JavaScript are absent.
Projects are app-private on the device, with user-selected import/export through the
Android Storage Access Framework. No cloud synchronization or runtime third-party
UI framework is declared.

| Area | Responsibility | Principal files |
|---|---|---|
| Application/navigation | `MAIN`, `EDITOR`, and `SETTINGS` screens; lifecycle, autosave, SAF results | `app/src/main/java/com/ibisrust/noir/MainActivity.kt` |
| Canvas and gestures | Custom view, tool state, touch mapping, stroke sessions, pan/zoom/rotate | `app/src/main/java/com/ibisrust/noir/ui/DrawingView.kt` |
| Document model | Immutable-by-convention `EditorState`, layers, copy-on-write bitmaps, history budgets | `app/src/main/java/com/ibisrust/noir/model/Document.kt` |
| History | Generic undo/redo nodes, branch discard, entry/byte trimming | `app/src/main/java/com/ibisrust/noir/model/UndoRedoStack.kt` |
| Rendering | Native/framework composition, dirty rectangles, thumbnails, render cache | `app/src/main/java/com/ibisrust/noir/data/CanvasRenderer.kt` |
| Native bridge | Kotlin JNI declarations and library loading | `app/src/main/java/com/ibisrust/noir/data/NativeBridge.kt` |
| Raster engine | C++ masks, strokes, shapes, fill, blending, compositing, pixel access | `app/src/main/cpp/raster.h`, `raster.cpp`, `ibisrust_jni.cpp` |
| Persistence | Project library, recovery snapshots, import/export, preferences, palettes | `data/ProjectStore.kt`, `data/SettingsStore.kt`, `data/PaletteStore.kt` |
| UI/dialogs | Programmatic native widgets and all editor/color/layer dialogs | `ui/Ui.kt`, `ui/CanvasDialogs.kt`, `ui/LayersDialog.kt`, `ui/ColorPicker*.kt` |
| Build and checks | Gradle/Android/NDK/CMake configuration, CI, host verifier and tests | root Gradle files, `.github/workflows/build.yml`, `tools/` |

The main data flow is: touch coordinates are mapped through the inverse canvas matrix;
`a DrawingView` builds an alpha mask and a copy-on-write working layer; native code
composites the stroke; `EditorDocument.commit` publishes a new state and history entry;
`CanvasRenderer` draws the document; and `MainActivity` schedules project/recovery
saves. Unchanged layers are shared between history snapshots, while an edited layer
receives a new `Bitmap`.

## 2. Technologies and limits

- Kotlin 1.9.22, Android Gradle Plugin 8.2.2, Gradle 8.2, Java 8 bytecode.
- `compileSdk = 34`, `targetSdk = 34`, `minSdk = 24`; version `1.0.0` (`versionCode 1`).
- C++11 native library `ibisrust`; CMake 3.22.1 and NDK 25.1.8937393 in CI.
- Shipping ABIs: `armeabi-v7a` and `arm64-v8a`; `x86_64` is also included for emulator development.
- No AndroidX or runtime third-party libraries. JUnit 4.13.2 is test-only.
- Canvas dimensions are each 16–8192 pixels and their product is at most 16,000,000 pixels;
  a document has 1–32 layers. These are source-enforced limits, not evidence of device testing.

The complete file/API inventory, exact control behavior, persistence schema, dependencies,
and test commands are in [complete-project-knowledge.md](complete-project-knowledge.md).

## 3. Mandatory new-session workflow

1. Read this continuity file first, then the complete technical reference.
2. Before any edit, read **both** files and inspect the current source, `git status`,
   recent commits, open PRs/checks, and any user-supplied changes.
3. Recover the product purpose, architecture, technologies, structure, and current state.
4. Classify work as **implemented/completed**, **incomplete/unverified**, **bug/risk**,
   **planned**, or **abandoned**. “Implemented” does not mean runtime-tested.
5. Identify bugs, limitations, unresolved problems, unfinished tasks, and priorities;
   verify uncertain claims against source or a real command.
6. Inspect commits before changing history-related behavior. Verify documentation against
   source rather than copying labels or assumed behavior.
7. Continue from the latest actual state with the smallest safe change; do not duplicate
   existing work, reset user state, or break unrelated features.
8. After implementation, run the relevant real checks and update **both** Skills. Report
   passed, skipped, and unavailable checks separately; never mark unfinished or untested
   functionality as completed.

## 4. Current state snapshot

| Topic | Observed state at the documentation audit |
|---|---|
| Source snapshot | `origin/main` is `20d5976bdf95f3b6b4cf602b4e42f7cd34e2ccdb`, the merge of PR #3. Before these two documentation files were added, a recursive comparison found the pre-existing working files byte-for-byte identical to that tree. |
| Local checkout metadata | Local HEAD is the grafted initial commit `82ff17208e2e08b0cbdc7fa8d265a92c8727d6a4`; `git status --short` showed `D README.md` and untracked project files. This is stale/misaligned metadata, not permission to reset or stage everything. Inspect before any Git mutation. |
| Session branch | `arena/34d65730-ibisrust-noir`; work must remain on this branch. The remote PR associated with the color-picker work is now merged. |
| Pull requests | PR #1 merged at `245db1ac7f76b33c3c09110d49e7925a1eed0863`; PR #2 at `bfdf9b7866072e67916f1f1adb0fe6f47ec435fc`; PR #3 at `20d5976bdf95f3b6b4cf602b4e42f7cd34e2ccdb`. |
| CI | PR/push runs `50446179541` and `50446169479` succeeded for color-picker head `87dd32c82d5ca726941e2544c5b4e8fc19e9a162`; unit tests, debug APK assembly, and artifact upload passed there. |
| Local verification | `python3 tools/verify.py` passed project shape/JNI checks and host C++ raster tests. Kotlin syntax was `SKIP` because the optional parser packages were not installed. |
| Runtime/APK | No local APK or on-device test exists. GitHub artifact downloads failed with blob-storage `EOF`; a successful CI build is not a device/runtime verification. |
| Documentation | The merged tree has no root `README.md`. The general Skill documentation remains in the literal space-containing `agents/` path described above. The two `.agents/skills/vibecoding-quality-engine/` files are intentional new documentation, not application code. |

## 5. Work classification

| Classification | Current items |
|---|---|
| Implemented / completed in source | Native Android editor; all eight drawing/utility tools plus pan; layers and in-memory history; canvas resize/clear/background; local project save/recovery; PNG and custom ZIP backup export/import; Classic Dark theme; native HSB/RGB/palette color picker; CI workflow. See the technical reference for exact behavior. |
| Incomplete or unverified | On-device drawing, gestures, layer UI, color-picker interaction, palette persistence, save/recovery, import/export round trips, rotation/process death, low-memory behavior, and native fallback remain unverified locally. No local Gradle build was run in this documentation pass. |
| Bug or risk | Layer list order and `Up`/`Down` semantics are inconsistent with compositing order (details below). Native-only editing/fill, lifecycle restoration, and asynchronous stale-result cleanup are source-review risks, not reproduced device failures. |
| Planned | No explicit planned-feature roadmap or TODO/FIXME entry was found in the source/history inspected. Do not invent a plan. |
| Abandoned | No abandoned application feature was recorded. The two Skill-file relocation commits are moves of documentation, not removal of a product feature. |

## 6. Priority issues and unresolved work

| Priority | Issue / task | Evidence and safe next action |
|---|---|---|
| P0 | Stale local Git metadata | Reconcile only after inspecting `git status`, refs, and diffs. The source comparison above is useful, but do not blindly reset, clean, or stage the worktree. |
| P1 | Layer ordering / `Up` / `Down` | `CanvasRenderer` and native `compositeImages` draw index 0 first and later indices on top. `LayersDialog` lists index 0 first, calls `moveLayer(-1)` for `Up`, and `moveLayer(1)` for `Down`. Thus the dialog’s visual order and button semantics appear reversed relative to the rendered stack. Confirm on a device and fix direction/labels together with a regression test; do not claim a device reproduction yet. |
| P1 | Runtime verification gap | Run the Android Gradle tests/build where tooling is available and perform device smoke tests before declaring features complete. Retain the CI result and the failed artifact-download limitation accurately. |
| P1 | Native editing dependency | Framework rendering has a fallback, but starting a stroke and flood fill require `NativeBridge.isLoaded`. Test ARM/x86 emulator behavior and report unsupported devices honestly. |
| P2 | Lifecycle and asynchronous work | `MainActivity` does not restore screen/document state from `savedInstanceState`; resize/fill/export work is asynchronous. Inspect stale-result bitmap ownership and recovery behavior if these paths are changed. |
| P2 | Color-picker edge cases | Apply validates all channel controls, including hidden tabs; test invalid hidden input. Test exact ARGB/HEX/NaN behavior and SharedPreferences persistence on a device. |
| P3 | Documentation gap | Root `README.md` is absent; usage information is split between the existing Skill README and `tools/README.md`. Do not add an unrequested root README as part of this documentation task. |

The full issue register and proposed verification cases are in
[complete-project-knowledge.md](complete-project-knowledge.md#11-limitations-known-issues-and-open-work).

## 7. Previous decisions and commit trail

| Change | Commit / PR | Decision to preserve |
|---|---|---|
| Initial app and APK CI | `b993ed7000a5baa06aa558178614aea208d542c5`; workflow refresh `6a944ee2336a3b6330256d04880570e8b107652a`; PR #1 merge `245db1a` | Native Android/C++ implementation and automated `testDebugUnitTest assembleDebug` build. |
| Skill documentation relocation | `36793283929abbad1bb408f6aec6d8b0d63f1d4d`, `cd89159b5ede79cbf334f53ee83e05245eabcdb2` | Root `SKILL.md` and `README.md` were moved into the literal space-containing `agents/` directory. Preserve that location and do not confuse it with `.agents/`. |
| Classic Dark visual direction | `a050c6cf5c6dfeda5d89ae5453101508622b80fc`; PR #2 merge `bfdf9b7` | Charcoal surfaces and IbisPaint-inspired blue/cyan accents; avoid unrelated visual rewrites. |
| Native color-picker redesign | `87dd32c82d5ca726941e2544c5b4e8fc19e9a162`; PR #3 merge `20d5976` | Separate Android-independent color math/model/views; exact ARGB edits, synchronized HSV, strict HEX handling, native tabs, Previous/Current, and custom/recent palettes. |

## 8. Safe continuation and maintenance

- Use the technical reference to understand a feature before editing it; inspect its source
  and tests rather than relying on a label or an old commit summary.
- Keep changes focused. Do not modify application code for documentation-only work, and do
  not create duplicate Skills or unnecessary files.
- Run `python3 tools/verify.py` for available host checks. Use the real Gradle/CI command
  for Android compilation/tests and a device/emulator for runtime claims; host checks do not
  replace either.
- Record important implementation decisions, verification results, limitations, and open
  work in both files. Keep feature/architecture/procedure/development-state sections
  synchronized and retain a history of superseded or abandoned entries.
- Before finishing, inspect the final diff and confirm that exactly the requested files
  changed for this task. Report what was and was not verified.

### Maintenance record

| Snapshot | Change | Verification |
|---|---|---|
| `20d5976` source baseline | Initial continuity/reference documentation created from source, history, PR, and CI inspection | Host verifier passed available checks; Android/device runtime remains unverified |
