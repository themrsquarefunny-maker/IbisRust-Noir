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

| Topic | Observed state at the documentation audit (2026-12-19, UI/UX refinement session) |
|---|---|
| Source snapshot | `origin/main` is `c0fb185` ("Add files via upload"), a single squashed commit that contains the full application, the `.agents/skills/vibecoding-quality-engine/` documentation, and the CI workflow. Older commit hashes quoted in earlier records (`20d5976`, `82ff172`, …) belong to pre-upload history that this clone no longer contains; PR records remain on GitHub. |
| Session branch | `arena/e080bfda-ibisrust-noir`, branched from `c0fb185`. All work for this session stays on this branch. |
| Pull requests | PRs #1–#4 (app + CI, Classic Dark colors, color picker, Skills documentation) were merged earlier from `arena/34d65730-ibisrust-noir`. The F-004 UI/UX refinement of this session is PR #5 from `arena/e080bfda-ibisrust-noir` into `main`. |
| CI | `.github/workflows/build.yml` runs `./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug` on every push/PR in about 2–3 minutes. F-004 runs passed: push `50521368350` and pull_request `50521405650` (unit tests, debug APK assembly, artifact upload). Recent `main` push `50515991286` for `c0fb185` also succeeded. |
| Local verification | `python3 tools/verify.py` passes project shape/JNI checks, host C++ raster tests, and Kotlin syntax (tree-sitter parsers installed from `tools/requirements-dev.txt` into a venv). In addition, this session established a local full type-check: Kotlin 1.9.22 (`kotlin-compiler` npm package), Temurin JRE 17 (PyPI `jdk4py`), and an API-34 `android.jar` (GitHub `Sable/android-platforms`) compile all `app/src/main` sources; the 13 unit tests run on the host against a minimal JUnit stand-in. See section 8 for the exact procedure. |
| Runtime/APK | No local APK or on-device test exists; device behavior (gestures, dialogs, layer ordering visuals) remains unverified. CI produces the debug APK artifact. |
| Documentation | The live Skill documentation lives at `.agents/skills/vibecoding-quality-engine/` (SKILL.md, README.md, this file, complete-project-knowledge.md). The literal space-containing `agents/` path was deleted in the `c0fb185` re-upload. There is no root `README.md`. |

## 5. Work classification

| Classification | Current items |
|---|---|
| Implemented / completed in source | Native Android editor; all eight drawing/utility tools plus pan; layers and in-memory history; canvas resize/clear/background; local project save/recovery; PNG and custom ZIP backup export/import; Classic Dark theme; native HSB/RGB/palette color picker; CI workflow; **UI/UX refinement (F-004)**: modernized main/settings screens and project cards, sectioned editor dock with scrollable tool/action rails and an accent active-tool indicator, ibisPaint-style color-picker layout (HEX, tabs, previews, palettes, single-row channel controls, opacity slider with live value), compact canvas dialogs, and a top-first layer list with corrected `Up`/`Down` semantics (B-001 fixed in source). See the technical reference for exact behavior. |
| Incomplete or unverified | On-device drawing, gestures, layer UI, color-picker interaction, palette persistence, save/recovery, import/export round trips, rotation/process death, low-memory behavior, and native fallback remain unverified locally. No emulator/device was available; F-004 is type-check-, test-, and verifier-verified with green CI build evidence (runs `50521368350` / `50521405650`), but visual/interaction behavior is not device-confirmed. |
| Bug or risk | Layer ordering (B-001) is fixed in source (top-first list, `Up` = `moveLayer(+1)`) but needs device confirmation. Native-only editing/fill, lifecycle restoration, and asynchronous stale-result cleanup remain source-review risks, not reproduced device failures. |
| Planned | No explicit planned-feature roadmap or TODO/FIXME entry was found in the source/history inspected. Do not invent a plan. |
| Abandoned | No abandoned application feature was recorded. The two Skill-file relocation commits are moves of documentation, not removal of a product feature. |

## 6. Priority issues and unresolved work

| Priority | Issue / task | Evidence and safe next action |
|---|---|---|
| P0 | Stale local Git metadata | Resolved: the checkout is a clean worktree on `arena/e080bfda-ibisrust-noir` above the squashed `c0fb185` main. Still inspect `git status` before any Git mutation. |
| P1 | Layer ordering / `Up` / `Down` (B-001) | Fixed in source by F-004: the dialog now lists the top layer first and `Up` moves a layer toward the top of the stack (`moveLayer(1)`), `Down` toward the bottom (`moveLayer(-1)`). Both renderers were confirmed from source to draw later indices on top. Confirm the user-visible result on a device; no host test can cover `EditorDocument` because it requires `android.graphics.Bitmap`. |
| P1 | Runtime verification gap | Local type-check, unit tests, and host verifier now run; CI runs the real Gradle build. Device smoke tests are still required before declaring F-004 visually complete. |
| P1 | Native editing dependency | Framework rendering has a fallback, but starting a stroke and flood fill require `NativeBridge.isLoaded`. Test ARM/x86 emulator behavior and report unsupported devices honestly. |
| P2 | Lifecycle and asynchronous work | `MainActivity` does not restore screen/document state from `savedInstanceState`; resize/fill/export work is asynchronous. Inspect stale-result bitmap ownership and recovery behavior if these paths are changed. |
| P2 | Color-picker hidden-tab validation | Reduced by F-004: Apply now validates only the active tab plus the always-visible HEX field, so invalid text on a hidden tab can no longer block Apply; hidden editors are normalized by `syncControls`. Residual input edge cases still deserve device testing. |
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
| UI/UX refinement (F-004) | Branch `arena/e080bfda-ibisrust-noir` off `c0fb185`; PR recorded in the change register | Keep the Classic Dark identity and all existing behavior while: docking editor controls at the bottom (options panel, scrollable tool rail with accent pill + bold active state, scrollable action rail), using label/seek/live-badge slider rows, validating only the active color tab plus HEX, replacing the numeric opacity input with the checkerboard slider plus value badge, and listing layers top-first with `Up` = `moveLayer(+1)`. No new dependencies, no added animations, no renderer/engine changes. |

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
5. Unit tests: compile `app/src/test` against `out` plus a minimal `org.junit` stand-in
   (Test annotation + Assert overloads) and invoke every `@Test` method with a small
   reflective runner. All 13 tests must pass.
6. `python3 tools/verify.py` with `tree-sitter==0.27.0` + `tree-sitter-kotlin==1.1.0`
   (venv) enables the Kotlin syntax check.

These checks do not replace `./gradlew testDebugUnitTest assembleDebug` (CI) or device
testing; report them as type-check/host evidence only.

### Maintenance record

| Snapshot | Change | Verification |
|---|---|---|
| `20d5976` source baseline | Initial continuity/reference documentation created from source, history, PR, and CI inspection | Host verifier passed available checks; Android/device runtime remains unverified |
| `c0fb185` + `arena/e080bfda-ibisrust-noir` (PR #5) | F-004 UI/UX refinement: main/settings/cards, editor dock, color picker, canvas dialogs, layer ordering fix; Skills updated | Local kotlinc 1.9.22 type-check, 13/13 unit tests, `tools/verify.py` all passed; CI push `50521368350` and PR `50521405650` green (`testDebugUnitTest assembleDebug` + APK upload). Device/visual verification still pending. |
