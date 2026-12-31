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
Skill at `.agents/skills/vibecoding-quality-engine/SKILL.md` (together with its
`README.md` in the same folder). The historical literal-space path
`agents/  skills/  vibecoding-quality-engine /` was removed when the repository was
re-uploaded as commit `c0fb185`; the live copies are the `.agents/skills/` files.
Preserve those Skill files; do not create a duplicate.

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

| Topic | Observed state at the documentation audit (2026-12-19 + brushes/layer-performance session) |
|---|---|
| Source snapshot | `origin/main` is `e800a6f` ("Merge pull request #5"), which contains the squashed `c0fb185` upload plus the F-004 UI/UX refinement. Older commit hashes quoted in earlier records (`20d5976`, `82ff172`, …) belong to pre-upload history that this clone no longer contains; PR records remain on GitHub. |
| Session branch | `arena/brushes-layer-perf`, branched from PR #6 head `arena/e080bfda-ibisrust-noir` so this test update includes F-005 plus F-006 (brushes) and F-007 (layer performance). |
| Pull requests | PRs #1–#5 are merged (F-004 was PR #5). PR #6 (F-005) is OPEN into `main`. F-006/F-007 are delivered as a stacked PR from `arena/brushes-layer-perf` into `arena/e080bfda-ibisrust-noir` so PR #6 stays intact and a fresh test APK can be built by CI. |
| CI | `.github/workflows/build.yml` runs `./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug` on every push/PR in about 2–3 minutes, plus — when the four release-signing secrets exist — materialize keystore → `assembleRelease` → `apksigner` baseline verification → release APK upload (steps skip silently without secrets). F-004 runs passed: push `50521368350`, pull_request `50521405650` (and doc-evidence runs `50521709810`/`50521714038`). F-005 runs passed: push `50530577906`, pull_request `50530608529` (PR #6). F-006/F-007 runs passed: push `53050903441`, pull_request `53050926554` (PR #7) — release-signing steps skipped because secrets are absent. |
| Local verification | `python3 tools/verify.py` passes project shape/JNI checks, host C++ raster tests, and Kotlin syntax (tree-sitter parsers installed from `tools/requirements-dev.txt` into a venv). The local full type-check: Kotlin 1.9.22 (`kotlin-compiler` npm package), Temurin JRE 17 (PyPI `jdk4py`), and an API-34 `android.jar` (GitHub `Sable/android-platforms`) compile all `app/src/main` sources (plus an out-of-repo `R` stub for the F-005 icon references); the 33 unit tests (16 new F-005 gesture tests + 4 F-006 brush tests) run on the host against a minimal JUnit stand-in; the host C++ suite now also covers brush presets and multi-layer composite equivalence. See section 8 for the exact procedure. |
| Runtime/APK | Debug APK from CI run `53050903441` was downloaded successfully via `gh run download` (1.6 MB, `app-debug.apk`, SHA-256 `9dec54adfafb6926c27f7acfcc20e1e0ca1cb9b823ab9b2ce21230972eb68768`; `unzip -t` clean; contains `classes*.dex` and `libibisrust.so` for arm64-v8a, armeabi-v7a and x86_64). Artifact download EOF from earlier sessions is therefore resolved for this run. No device/emulator test exists; on-device behavior (gestures, dialogs, brush feel, multi-layer smoothness) remains unverified. The signed release artifact exists only once signing secrets are configured. |
| Documentation | The live Skill documentation lives at `.agents/skills/vibecoding-quality-engine/` (SKILL.md, README.md, this file, complete-project-knowledge.md). The literal space-containing `agents/` path was deleted in the `c0fb185` re-upload. There is no root `README.md`. |

## 5. Work classification

| Classification | Current items |
|---|---|
| Implemented / completed in source | Native Android editor; all eight drawing/utility tools plus pan; layers and in-memory history; canvas resize/clear/background; local project save/recovery; PNG and custom ZIP backup export/import; Classic Dark theme; native HSB/RGB/palette color picker; CI workflow; **UI/UX refinement (F-004)**: modernized main/settings screens and project cards, sectioned editor dock with scrollable tool/action rails and an accent active-tool indicator, ibisPaint-style color-picker layout (HEX, tabs, previews, palettes, single-row channel controls, opacity slider with live value), compact canvas dialogs, and a top-first layer list with corrected `Up`/`Down` semantics (B-001 fixed in source); **workspace/multitouch/signing (F-005)**: top-bar Undo/Redo icons, unified `Shape` rail group with contextual Line/Rectangle/Oval selector + `Filled`, `Fit screen`, per-tool hint caption, compact 36/10 buttons, the Android-free `TouchGestureState` multitouch fix (B-002), and persistent release signing (gitignored keystore + properties, conditional Gradle config, CI verify pipeline, `signing/README.md`); **brush presets & layer performance (F-006/F-007)**: six Brush tip styles (Soft, Hard, Marker, Airbrush, Calligraphy, Charcoal) with a contextual selector, cached flattened base of unchanged layers below the edited layer (`CanvasRenderer`), `compositeOver` JNI entry point, and an optimized native compositor (32-bit scale255, transparent-pixel and opaque-row skips) addressing the >2-layer slowdown. See the technical reference for exact behavior. |
| Incomplete or unverified | On-device drawing, gestures, layer UI, color-picker interaction, palette persistence, save/recovery, import/export round trips, rotation/process death, low-memory behavior, and native fallback remain unverified locally. No emulator/device was available; F-004 is type-check-, test-, and verifier-verified with green CI build evidence (runs `50521368350` / `50521405650`), F-005 passed the same local gates (29/29 tests) and CI (`50530577906`/`50530608529`, PR #6 green), but visual/interaction behavior — especially real-finger multitouch — is not device-confirmed. Release signing's CI verification has not run (steps skipped) because the Actions secrets could not be created from this session. |
| Bug or risk | Layer ordering (B-001) and multitouch stray marks (B-002) are fixed in source but need device confirmation. Native-only editing/fill, lifecycle restoration, and asynchronous stale-result cleanup remain source-review risks, not reproduced device failures. Signing credentials exist only in the local gitignored files until the CI secrets are set by a maintainer. |
| Planned | No explicit planned-feature roadmap or TODO/FIXME entry was found in the source/history inspected. Do not invent a plan. |
| Abandoned | No abandoned application feature was recorded. The two Skill-file relocation commits are moves of documentation, not removal of a product feature. |

## 6. Priority issues and unresolved work

| Priority | Issue / task | Evidence and safe next action |
|---|---|---|
| P0 | Stale local Git metadata | Resolved: the checkout is a clean worktree on `arena/brushes-layer-perf` above PR #6 head `10f1d84`. Still inspect `git status` before any Git mutation. |
| P1 | Layer ordering / `Up` / `Down` (B-001) | Fixed in source by F-004: the dialog now lists the top layer first and `Up` moves a layer toward the top of the stack (`moveLayer(1)`), `Down` toward the bottom (`moveLayer(-1)`). Both renderers were confirmed from source to draw later indices on top. Confirm the user-visible result on a device; no host test can cover `EditorDocument` because it requires `android.graphics.Bitmap`. |
| P1 | Runtime verification gap | Local type-check, unit tests, and host verifier now run; CI runs the real Gradle build. Device smoke tests are still required before declaring F-004/F-005 visually complete — especially real-finger multitouch combinations (draw → second finger mid-stroke, pinch start/end, 3 fingers, fill/pick taps). |
| P1 | Multitouch stray marks (B-002) | Fixed in source by F-005: `TouchGestureState` discards an in-progress stroke when a second finger lands, defers Fill/Picker to a clean single-finger release, and keeps 3-finger transforms alive. 16 host tests cover the combinations; device confirmation of the original repro (dots when starting pinch/pan) is the required follow-up. |
| P1 | Multi-layer drawing lag (reported by user for >2 layers) | Addressed in source by F-007: `CanvasRenderer` caches the flattened prefix below the edited layer so a stroke frame blends ~1 layer instead of all N; native `compositeImages` uses 32-bit scale255, transparent-pixel skip, and opaque-row skip; framework fallback now respects dirty `area`. Host benchmark: ~2x native composite speedup for 4 layers (300x300 area), plus N→1 layer passes via prefix cache. On-device smoothness still needs confirmation from the CI test APK. |
| P1 | Native editing dependency | Framework rendering has a fallback, but starting a stroke and flood fill require `NativeBridge.isLoaded`. Test ARM/x86 emulator behavior and report unsupported devices honestly. |
| P2 | Lifecycle and asynchronous work | `MainActivity` does not restore screen/document state from `savedInstanceState`; resize/fill/export work is asynchronous. Inspect stale-result bitmap ownership and recovery behavior if these paths are changed. |
| P2 | Color-picker hidden-tab validation | Reduced by F-004: Apply now validates only the active tab plus the always-visible HEX field, so invalid text on a hidden tab can no longer block Apply; hidden editors are normalized by `syncControls`. Residual input edge cases still deserve device testing. |
| P2 | Release-signing CI secrets | Keystore, gitignored credentials, Gradle wiring, CI verify/upload steps, and `signing/README.md` are in place, but this session's GitHub token gets `403` on the Actions secrets API (even listing), so the four secrets (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) are not yet set. Until a maintainer adds them and a run shows the "Release signature verified" step green, report signing as *configured locally, CI verification pending* — never as fully verified. |
| P3 | Documentation gap | Root README is absent; usage information is split between the Skill README and `tools/README.md`. Do not add an unrequested root README as part of this documentation task. |

The full issue register and proposed verification cases are in
[complete-project-knowledge.md](complete-project-knowledge.md#11-limitations-known-issues-and-open-work).

## 7. Previous decisions and commit trail

| Change | Commit / PR | Decision to preserve |
|---|---|---|
| Initial app and APK CI | `b993ed7000a5baa06aa558178614aea208d542c5`; workflow refresh `6a944ee2336a3b6330256d04880570e8b107652a`; PR #1 merge `245db1a` | Native Android/C++ implementation and automated `testDebugUnitTest assembleDebug` build. |
| Skill documentation relocation | `36793283929abbad1bb408f6aec6d8b0d63f1d4d`, `cd89159b5ede79cbf334f53ee83e05245eabcdb2`; later re-homed to `.agents/skills/vibecoding-quality-engine/` in the `c0fb185` re-upload | The general Skill plus its README and the two project files stay together in `.agents/skills/vibecoding-quality-engine/`; do not recreate the deleted literal-space path or a duplicate Skill. |
| Classic Dark visual direction | `a050c6cf5c6dfeda5d89ae5453101508622b80fc`; PR #2 merge `bfdf9b7` | Charcoal surfaces and IbisPaint-inspired blue/cyan accents; avoid unrelated visual rewrites. |
| Native color-picker redesign | `87dd32c82d5ca726941e2544c5b4e8fc19e9a162`; PR #3 merge `20d5976` | Separate Android-independent color math/model/views; exact ARGB edits, synchronized HSV, strict HEX handling, native tabs, Previous/Current, and custom/recent palettes. |
| UI/UX refinement (F-004) | Branch `arena/e080bfda-ibisrust-noir` off `c0fb185`; PR #5 recorded in the change register | Keep the Classic Dark identity and all existing behavior while: docking editor controls at the bottom (options panel, scrollable tool rail with accent pill + bold active state, scrollable action rail), using label/seek/live-badge slider rows, validating only the active color tab plus HEX, replacing the numeric opacity input with the checkerboard slider plus value badge, and listing layers top-first with `Up` = `moveLayer(+1)`. No new dependencies, no added animations, no renderer/engine changes. |
| Workspace/multitouch/signing (F-005) | Branch `arena/e080bfda-ibisrust-noir` (base = merged `e800a6f`); PR recorded in the change register | Main menu untouched (user-approved). Editor-only: Undo/Redo become top-bar icons; Line/Rectangle/Oval merge into one `Shape` group with a contextual selector while keeping behavior/settings/native IDs; all touch decisions move into the Android-free `TouchGestureState` (second finger cancels, never commits; fill/pick deferred to clean release); `Fit` → `Fit screen`; per-tool hint caption; compact 36/10 buttons. Signing: exactly one keystore, regenerated never, credentials gitignored + CI secrets only, baseline certificate recorded in `signing/README.md`, CI must verify before an artifact is trusted. No new dependencies, no added animations, no drawing-engine changes. |
| Brushes + layer performance (F-006/F-007) | Branch `arena/brushes-layer-perf` off PR #6 head `10f1d84`; stacked PR into `arena/e080bfda-ibisrust-noir` | Brush presets reuse native tool IDs 0/1 + 6..9 (only `TOOL_ERASER` erases), so project format and JNI signatures of existing methods are unchanged; a contextual Brush row selects Soft/Hard/Marker/Airbrush/Calligraphy/Charcoal. Layer performance: prefix cache holds the flattened unchanged layers below the edited layer, `compositeOver` blends only layers above it, and native `compositeImages` skips transparent pixels and unnecessary lower layers. New JNI method `compositeOver` kept in exact agreement with `NativeBridge.kt` (`tools/verify.py`). No new dependencies; Classic Dark UI preserved. |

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

### Local Kotlin type-check procedure (no Android SDK required)

This sandbox cannot run Gradle (no `services.gradle.org`/Maven/Google hosts), but a full
Kotlin type-check plus the unit tests can be reproduced from allowed hosts only:

1. **JDK/JRE**: `pip`/PyPI wheel `jdk4py==17.0.9.2` (manylinux x86_64) unpacks to a
   Temurin 17 `java-runtime` at `jdk4py/jdk4py/java-runtime/bin/java`.
2. **Kotlin 1.9.22**: npm package `kotlin-compiler@1.9.22`
   (`https://registry.npmjs.org/kotlin-compiler/-/kotlin-compiler-1.9.22.tgz`) contains the
   official `bin/kotlinc` + `lib/` distribution. Extract and run with the JRE from step 1.
3. **android.jar**: `curl -H "Accept: application/vnd.github.raw"`
   `https://api.github.com/repos/Sable/android-platforms/contents/android-34/android.jar`
   (release-asset downloads are blocked in this sandbox; `api.github.com` and
   `codeload.github.com` work).
4. Compile: `kotlinc -classpath android-34.jar -jvm-target 1.8 -d out $(find app/src/main/java -name '*.kt')`.
   For F-005-and-later sources that reference `R.drawable.*`, also pass an out-of-repo
   `R` stub file (package `com.ibisrust.noir`, `object R { object drawable { … } }`) —
   never commit it; Gradle generates the real `R`.
5. Unit tests: compile `app/src/test` against `out` plus a minimal `org.junit` stand-in
   (Test annotation + Assert overloads, including the float/delta `assertEquals`) and invoke
   every `@Test` method with a small reflective runner listing all four test classes.
   All 29 tests must pass.
6. `python3 tools/verify.py` with `tree-sitter==0.27.0` + `tree-sitter-kotlin==1.1.0`
   (venv) enables the Kotlin syntax check.

These checks do not replace `./gradlew testDebugUnitTest assembleDebug` (CI) or device
testing; report them as type-check/host evidence only.

### Maintenance record

| Snapshot | Change | Verification |
|---|---|---|
| `20d5976` source baseline | Initial continuity/reference documentation created from source, history, PR, and CI inspection | Host verifier passed available checks; Android/device runtime remains unverified |
| `c0fb185` + `arena/e080bfda-ibisrust-noir` (PR #5) | F-004 UI/UX refinement: main/settings/cards, editor dock, color picker, canvas dialogs, layer ordering fix; Skills updated | Local kotlinc 1.9.22 type-check, 13/13 unit tests, `tools/verify.py` all passed; CI push `50521368350` and PR `50521405650` green (`testDebugUnitTest assembleDebug` + APK upload). Device/visual verification still pending. |
| `e800a6f` + `arena/e080bfda-ibisrust-noir` (PR #6) | Workspace organization (top-bar Undo/Redo icons, compact sizing, `Fit screen`, tool hints), unified `Shape` tool with contextual selector, `TouchGestureState` multitouch fix (B-002), persistent release signing (keystore + gitignored credentials + Gradle/CI pipeline + `signing/README.md`); Skills updated | Local kotlinc 1.9.22 type-check, 29/29 unit tests (16 new), `tools/verify.py` all passed; CI push `50530577906` and PR run `50530608529` green (PR #6 OPEN/MERGEABLE/CLEAN). Release-signing steps skipped — Actions secrets not yet set (403 from this session's token), so signing CI verification is pending. Device/visual verification still pending. |
| `10f1d84` + `arena/brushes-layer-perf` (PR #7, stacked on PR #6) | F-006 six Brush tip presets (Soft/Hard/Marker/Airbrush/Calligraphy/Charcoal) with contextual selector; F-007 layer rendering optimization (prefix cache, `compositeOver`, fast native compositor, area-aware framework fallback); Skills updated | Local kotlinc 1.9.22 type-check, 33/33 unit tests, `tools/verify.py` (including new C++ brush/composite suites) all passed; host benchmark ~2x native composite improvement for 4 layers. CI push `53050903441` and PR `53050926554` green (`testDebugUnitTest assembleDebug` + APK upload; signing steps skipped). Debug APK downloaded and archive-verified (`unzip -t`, 3 ABIs). Device smoothness/visual verification still pending. |
