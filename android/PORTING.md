# Rigs of Rods → Android

## Is this legal?

Yes. Rigs of Rods is **GPLv3**, and its libraries are MIT, zlib, or LGPL. You may port it and ship an APK
if you:

- publish the full source of the port, including our patches, under GPLv3;
- keep the copyright and license notices (`COPYING`, `DEPENDENCIES.md`);
- don't ship content packs (vehicles, terrains) without checking each one's own license.
  The RoR repo's `content/` folder is empty. Most community mods are licensed separately.

This repo doesn't vendor RoR's source. CI clones the upstream source at build time, and our changes will
live here as patches.

> Upstream's `AI_POLICY.md` forbids autonomous PRs. If any of this goes upstream, a human has to review
> it, disclose the AI help, and talk to the maintainers first.

## Sandbox / infinite money

RoR has no economy, so there's no money to make infinite. It's already a sandbox: you can spawn any
vehicle or load any terrain freely. The Android-specific work is touch controls and a spawn menu
that's usable on a phone.

## What blocks a straight recompile

Measured on upstream `master` (Nov 2026): about 515 source files, about 220k lines of C++.

| Blocker | Detail | Plan |
|---|---|---|
| **OIS input** | 28 files, about 234 `OIS::` references. OIS has no Android backend. | Put an input interface in front of `InputEngine` and back it with Android touch, gamepad, and accelerometer events. |
| **Cg shaders** | 45 Cg programs. GLES has no Cg. There are also 12 HLSL and 12 GLSL programs. | Port them to GLSL ES, or move materials onto OGRE's RTShaderSystem. Start with the ones the default terrain and trucks need. |
| **Render system** | `plugins.cfg` only knows GL, GL3Plus, D3D9, and D3D11. | Add the GLES2 render system. Hydrax and Caelum may need lower-quality fallbacks. |
| **Platform code** | X11 and Win32 in `AppContext`, `PlatformUtils`, `Utils`, `ErrorUtils`, and others. `-lX11 -lrt` is hardcoded. | Add `#if __ANDROID__` paths. Use `android_native_app_glue` for the window and lifecycle. |
| **Filesystem** | The game expects a writable `~/.rigsofrods` folder and loose resource files. | Extract resources from the APK to app storage on first run. |
| **Performance** | Soft-body beam physics runs at about 2 kHz on the CPU. | Expect light vehicles to be fine and heavy trucks to struggle. Needs profiling on a real device. |
| Discord RPC, Mumble | Desktop only. | Turn off on Android. Both are already optional in CMake. |

## Milestones

1. **Dependencies cross-compile** for arm64-v8a. ✅ *Done in CI run 6 (`.github/workflows/android-port.yml`).*
   Every dependency runs as its own CI job, and the results are in the run summary.
   CI pins **NDK r27** (`android/ci/pick-ndk.sh`): newer NDKs break OGRE 1.11 and OpenAL Soft.

   | Dependency | Status (CI runs 1–6) |
   |---|---|
   | angelscript 2.38.0, fmt 12.2.0, libcurl 8.2.1 (+OpenSSL), OpenAL Soft 1.24.3, rapidjson, SocketW 3.11.0, zziplib 0.13.78 | ✅ builds |
   | ogre3d 1.11.6.1 (RoR recipe) | ⛔ desktop-only: requires X11, SDL, Cg and FreeImage. Replaced by a source build. |
   | MyGUI 3.4.0 (source build) | ✅ builds against our OGRE |
   | Caelum (source build) | ✅ builds against our OGRE. Needed OGRE's exported targets to use relocatable paths: `${_IMPORT_PREFIX}/deps`. |
   | OGRE 1.11.6 from source, GLES2 | ✅ builds with Bites, Overlay, Paging, RTShaderSystem, MeshLodGenerator and Terrain. Needed one patch for an OGRE 1.11.6 bug: the missing `#include "OgreZip.h"`. |
   | OIS | 🔄 replaced by `android/ois-shim`: our own implementation of the OIS interface RoR uses, fed by Android input events. Host tests run under ASan/UBSan in CI. |
   | discord-rpc | ⛔ desktop only: off on Android |
2. **RoR compiles and links** for Android, with OIS replaced by a stub, Discord turned off, and the
   platform code patched. ✅ *Done in CI run 12: 0 failed build steps of about 278.* *(started: the `ror-probe` CI job configures upstream RoR against the builds
   above with a stub OIS (`android/ci/cmake/modules/FindOIS.cmake`), compiles with `-k 0`, and prints a
   per-subsystem error tally in the job summary. The job is expected to fail for now.)*

   **First probe (run 6):** upstream RoR **configures** for Android with every dependency above
   (only discord-rpc is reported missing, as intended). The compile failed in 187 of about 278 steps,
   and 179 of the errors were "file not found". The cascade was OIS: `AppContext.h`, `InputEngine.h`,
   `CameraManager.h`, `OgreImGui.h` and `pch.h` include OIS headers, and nearly every file includes one
   of those. The probe also ran with RoR's precompiled header turned off, but RoR's sources rely on
   `pch.h` (for example for `CURLcode`), so it is back on.

   **OIS shim** (`android/ois-shim`). This is not a copy of OIS. It implements only the parts RoR uses:
   - 152 key codes with standard PC scan-code values
   - mouse, keyboard and joystick state, events and listeners
   - input-manager setup and teardown
   - a no-op force-feedback device

   `OISAndroid.h` is the injection API the app shell will call: touch to pointer, hardware or soft
   keyboard (`AKEYCODE_*` to scan code), and gamepads. Because the shim keeps the OIS interface, RoR's
   `InputEngine`, key bindings and input maps stay unchanged.

   **Second probe (run 7, with the shim and RoR's precompiled header):** failures dropped from 187
   compile steps to 2, and the OIS errors are gone. The two that remain:
   - `pch.h` fails because Caelum's headers use `std::auto_ptr`, which C++17 removed. Desktop builds use
     libstdc++, which still ships it; the NDK's libc++ only does with an opt-in define. CI now passes
     `-D_LIBCPP_ENABLE_CXX17_REMOVED_AUTO_PTR` for RoR. Since every RoR file uses `pch.h`, this one error
     was blocking the rest of the compile.
   - `scriptstdstring.cpp`, RoR's bundled AngelScript add-on, has a misplaced `#endif`. On Android the
     `uselocale()` declaration is skipped but its use is not. This is fixed by
     `android/patches/ror/0001-scriptstdstring-fix-android-locale-guard.patch`.

   Patches against the pinned RoR commit live in `android/patches/ror/` and are applied in order by
   `build-ror-probe.sh`.

   **Third probe (run 8):** `pch.h` compiles, and **about 275 of RoR's 278 compile steps succeed for
   Android**. The last 3 were:
   - `InputEngine.cpp`: RoR calls `getVersionNumber()` and `getVersionName()`, and resizes the mouse
     bounds through a const reference (OIS declares them `mutable`). The shim now does both, and the
     host tests cover it.
   - `ErrorUtils.cpp`: Android matched none of the platform branches, so `_L` was undeclared. Fixed by
     `0002-errorutils-treat-android-like-linux.patch`.
   - `MumbleIntegration.cpp`: it uses `shm_open()`, which bionic does not provide. Mumble positional
     audio is desktop-only, so `0003-cmake-android-no-mumble-no-x11.patch` leaves out `USE_MUMBLE` on
     Android. The same patch replaces the desktop link flags `X11 -ldl -lrt` with `-ldl android log`.

   **Fourth probe (run 9): every RoR source file compiles for Android.** The only failure was the final
   link. Patch 0003 had passed `"-ldl android log"` as one quoted string, so the linker looked for
   files named `android` and `log`. It is now a CMake list. The probe also reports undefined symbols
   grouped by namespace, for the link errors that come next.

   **Fifth probe (run 10): the link step runs.** It stopped at `unable to find library
   -lOgreGLSupportStatic`. OGRE's GLES2 render system depends on an internal static helper library
   that OGRE's exported CMake targets name only by bare name, so the linker searched its default paths.
   `android/ci/cmake/ogre-consumer.cmake` now finds such helpers inside our OGRE install and defines
   global imported targets with those names. OGRE's lib dirs are also kept as a fallback search path.

   **Sixth probe (run 11):** `OgreGLSupportStatic` resolved. The link is down to **two undefined
   symbols**, `android_getCpuFamily` and `android_getCpuFeatures`. Static OgreMain uses the NDK's
   `cpufeatures` helper, which the NDK ships only as source. `build-ogre.sh` now compiles it into
   `lib/libcpufeatures.a` in the OGRE artifact, and the probe appends it to the link line
   (`CMAKE_CXX_STANDARD_LIBRARIES`).

   **Seventh probe (run 12): Rigs of Rods compiles and links for Android arm64.** 0 failed build steps.
   The job is now a required CI check.

   The full changes on top of upstream RoR for this milestone are:
   - the OIS shim
   - three small patches (`android/patches/ror/`)
   - CMake wiring in `android/ci/`

   The result is still a desktop-style executable; milestone 3 turns it into something Android can run.
3. **Boots to the menu** in a NativeActivity APK on the GLES2 render system with placeholder shaders.
   Plan:
   - **Native library.** Build RoR as `libRigsOfRods.so` with an `android_main()` entry point using
     `android_native_app_glue`. The glue drives RoR's existing main loop, pauses it and resumes it on
     app lifecycle events, and hands RoR the `ANativeWindow` as OGRE's render window
     (`externalWindowHandle`).
   - **Input.** Map `AInputEvent`s to `OIS::Android::inject*()`: touch to pointer, keys to
     `keyCodeFromAndroid`, gamepad axes and buttons to joysticks.
   - **Files.** Package RoR's `resources/` in the APK, then extract them on first run to app storage,
     which serves as RoR's user folder.
   - **Shaders.** Use the RTShaderSystem and GLSL ES fallbacks so that materials render without Cg.
   - **APK.** Build it with Gradle in CI, using a debug-signed artifact first.
   - **Status (decision-independent part, in progress):** `android/app-glue/RoRAndroidGlue.cpp` and
     RoR patch `0004-android-nativeactivity-shared-library.patch` make RoR a NativeActivity library.
     - **Entry point:** `android_main()` waits for the window, sets `HOME` to app storage and
       `ROR_PROCESS_DIR` to the extracted game files, then calls RoR's own `main()`.
     - **Main loop:** it calls `RoRAndroid_PumpEvents()` once per frame. This handles lifecycle, touch
       (finger 1 is the cursor and left button; finger 2 holds the right button for the camera), keys
       and one virtual gamepad, and it sleeps while the app is in the background.
     - **OGRE:** it loads its statically linked plugins with `StaticPluginLoader` and renders into the
       NativeActivity window (`externalWindowHandle` / `androidConfig`).
     - **CI check:** the build verifies that `libRoR.so` exports `ANativeActivity_onCreate`,
       `android_main` and `main`, and uploads a stripped copy.
     - **Background and resume:** `0006-android-recreate-egl-surface-on-resume.patch` registers glue
       callbacks that call OGRE's public `RenderWindow::_notifySurfaceDestroyed()` on
       `APP_CMD_TERM_WINDOW` and `_notifySurfaceCreated(window, config)` on the next
       `APP_CMD_INIT_WINDOW`. These are the same calls OGRE 1.11's own Android sample browser makes.
       This still needs testing on a device.
     - **Run 14:** once `StaticPluginLoader` linked OGRE's GLES2 render system in, the link needed
       Android's `EGL`, `GLESv2` and `GLESv3`. They are now part of patch 0003.
     - **Run 17:** the glue with game-file extraction compiles for Android, and the manifest host tests
       pass in CI.
     - **Run 19:** patch 0006 builds. Everything in milestone 3 that doesn't depend on packaging
       decisions is done.
     - **Run 18:** patch 0005 builds.
     - **Cg-free defaults:** `0005-android-cg-free-default-graphics.patch` makes Android's default
       graphics settings avoid Cg: no shadows, Sandstorm sky, no vegetation, basic water. Desktop
       defaults are unchanged, and players can still change the settings.
     - **Shaders:** see [`SHADERS.md`](SHADERS.md). RoR has 72 Cg programs and only 5 GLSL ES ones.
       First boot uses Cg-free defaults (basic sky, no shadows or vegetation). Vehicles need
       `nicemetal_mm` ported (10 programs) to look right. Full visual parity means porting about 47
       programs.
     - **Run 16: `libRoR.so` is a NativeActivity library.** It exports `ANativeActivity_onCreate`,
       `android_main` and `main`, and CI uploads it as an artifact.
     - **Game files:** the APK will carry RoR's files under `assets/game/` plus
       `assets/ror-manifest.txt`, generated by `android/ci/make-asset-manifest.sh` with a version stamp.
       On first launch and after each update, the glue copies the listed files into app storage
       (`ROR_PROCESS_DIR`). It writes the stamp last, so an interrupted copy is retried. The parser and
       path-safety checks in `AssetManifest.h` reject absolute paths and `..`. Host tests cover them,
       including a manifest generated from RoR's real `resources/` folder (2,922 files).
     - **Run 15:** `libRoR.so` **links** (0 failed of about 279 steps). The export check reported a false
       failure, caused by `pipefail` combined with `nm | grep -q` (SIGPIPE). It now greps a captured
       copy of the symbol list.
   - **Packaging decisions (from the owner, 2026-11-29):**
     - Name: **Rigs Of Rods**. Application ID: `local.ror.android`, a personal and clearly unofficial
       ID chosen because the owner said the ID doesn't matter.
     - Minimum version: **Android 10 (API 29)**. All native builds now target API 29.
     - Personal use. The owner wants "as many cars as possible."
   - **Cars and content.** This repository is public, so CI artifacts are downloadable by anyone, and
     the APK must contain only redistributable content:
     - **Bundled in the APK:** RoR's game files plus the official base content (`RigsOfRods/content`,
       GPLv3): the DAF semi and trailers, plus the Agora and Simple2 terrains.
     - **Individual cars and maps (default):** RoR's in-game **repository browser** (main menu and top
       bar). It lists mods from `v2.api.rigsofrods.org` and downloads one vehicle, terrain, skin or
       addon part at a time from `forum.rigsofrods.org` into `mods/`. The owner asked for per-item
       downloads, so the bulk pack download below is now **opt-in**.
     - **Installing mods from the phone:** `ImportModActivity` ("Install in Rigs Of Rods") accepts a
       mod `.zip` via "Open with" or "Share" from a browser or file manager. It checks the zip
       signature, sanitizes the file name, and copies the file into `.rigsofrods/mods/`. This matters
       because `Android/data` is hard to reach on Android 11 and later.
     - **Modding inside RoR:**
       - Tuning menu: remove or keep props, flexbodies, flares, exhausts, managed materials and wheels,
         and save tuneups per vehicle.
       - Addon parts: add props, flexbodies, flares and materials.
       - Skins.
       - Vehicle `.truck` files are plain text for deeper edits (engine, gears, suspension).
     - **Known gap:** text entry needs the Android soft keyboard, which isn't wired up yet (it needs
       JNI). Searching the repository by name won't work until it is; browsing by category does.
     - **Official content packs, opt-in** (create `.rigsofrods/download-official-packs`) (Light Vehicles, Heavy Equipment, Loads, Air & Sea, Trains,
       Terrains; about 2.9 GB, from the URLs RoR's own installer uses): the app downloads them on the
       device. Nothing is redistributed, and the APK stays small. `android/app-glue/ContentPacks.cpp` runs
       on a background thread at startup:
       - It skips installed packs and checks for 2.2× the pack size in free space.
       - It downloads with libcurl over HTTPS, then unpacks with `MiniUnzip`: zlib-based, CRC-checked,
         and rejecting unsafe paths.
       - It works in a staging folder and moves each finished pack into `content/<Pack>/` in one rename,
         where RoR's installer would put it.

       New packs appear when RoR next starts. Creating `.rigsofrods/no-content-download` in the user
       folder used to disable downloads; it is replaced by the opt-in file above. In host tests the unzip matches system
       `unzip` byte for byte on the real Trains pack.
     - **Everything else:** RoR's in-game mod repository browser. The user folder (including `mods/`)
       is in `Android/data/local.ror.android/files/.rigsofrods/`, so downloaded `.zip` mods can be
       copied there with a file manager or over USB.
     - **HTTPS:** libcurl gets Mozilla's CA bundle (`cacert.pem`, shipped as a game file) as its
       compiled-in default.
   - **Emulator boot test (CI job `emulator-boot`):** runs the APK on an API 30 x86_64 emulator. The
     image's ARM translation runs the arm64 code, and SwiftShader provides software GLES. The job
     installs the APK, launches it for 5 minutes, and reports each stage in the job summary:
     install, glue window and file extraction, `RoR.log`, renderer start, crash or still running.
     It uploads logcat, `RoR.log`, the extracted file list and a screenshot as the `emulator-boot`
     artifact. It is diagnostic (`continue-on-error`) until the first boot works.
   - **Emulator run 23:** the APK installs (so ARM translation works), the glue gets its window and
     extracts the game files, then the app crashes about 11 s in, before `RoR.log` exists. Found by
     reading the code: `SetUpProgramPaths()` builds the user folder in a Windows/Linux/Apple `#if`
     chain with no Android branch. RoR's user folder was therefore `""`, so the logs, config and
     cache paths all broke. Fixed by `0007-android-user-dir-like-linux.patch`. The emulator job now
     also prints crash details to the job log, because the artifact host isn't reachable from the
     dev container.
   - **Emulator run 25 (with patch 0007):** the same crash. It is a `SIGSEGV` null dereference (fault
     addr `0x18`) on the main thread about 120 ms after "window ready", inside ARM-translated code, so
     the backtrace has no symbols. `0008-android-startup-breadcrumbs.patch` logs a logcat checkpoint
     (`startup: <step>`) before each of 21 startup steps in RoR's `main()`. The emulator job shows
     the last checkpoint and, via `adb root`, the full tombstone.
   - **Emulator run 26 (checkpoints):** RoR now gets through cvars, program paths, logging, `RoR.cfg`
     and the resources dir. It crashes in `SetUpRendering()` (OGRE root). Cause: an **OGRE 1.11.6
     Android bug**. `Root()` creates its own `LogManager` only if none exists, keeping it in
     `mLogManager`. It then always calls `mLogManager->getDefaultLog()` to attach the logcat
     listener. RoR creates its `LogManager` first, so `mLogManager` is null, which is the SIGSEGV at
     `0x18`. `build-ogre.sh` now patches both calls (constructor and destructor) to use the
     `LogManager` singleton.
   - **Emulator run 27 (after the LogManager fix):** OGRE's GLES2 renderer initialises (its
     capability report appears in logcat). RoR then shows an error at the "config skeleton" step,
     `Cannot find an archive factory ... of type Zip`, and returns from `main()`. The test wrongly
     counted that as a pass, because the process stayed alive; an early `main()` return now fails it.
     Cause: OGRE's `OGRE_CONFIG_ENABLE_ZIP` silently switched itself off, so its feature summary
     never listed "ZIP archives". OGRE's `FindZZip` resets explicitly passed `ZZip_*` paths on first
     configure, unless `ZZip_PREFIX_PATH_INT_CHECK` matches, and the Android toolchain won't search
     outside the sysroot. `build-ogre.sh` now pre-seeds that variable, and fails if zip support is
     missing. Reproduced and verified locally with OGRE's own `FindZZip`.
   - **Runs 20–22 passed:** the CI job `apk` builds `RigsOfRods-debug-apk` (about 113 MB), including
     the content-pack downloader and the "Install in Rigs Of Rods" mod importer. It has not run on a
     device or emulator yet.
   - **APK:** `android/apk` is a Gradle project with no Java code: a NativeActivity that loads
     `libRoR.so`. `android/ci/build-apk.sh` stages the game files exactly as RoR's install does
     (`stage-game-files.sh`), writes the manifest, bundles `libRoR.so`, `libCaelum.so` and
     `libc++_shared.so`, checks that every `DT_NEEDED` entry is bundled or is an Android system
     library, and builds a debug-signed APK. The CI job `apk` uploads it as `RigsOfRods-debug-apk`.
   - **Original decision list (now answered):**
     - app name and application ID
     - minimum Android version (answered: Android 10, API 29)
     - which content packs, if any, to bundle, given that each has its own license
4. **Shaders ported** to GLSL ES for the default terrain and trucks. Scope and order:
   [`SHADERS.md`](SHADERS.md).
5. **Touch controls**: on-screen steering, throttle, and brake, plus tilt steering, gamepad support,
   and a phone-sized spawn menu.
6. **Signed APK artifact** from CI, with content-license checks for anything bundled.

Phases 2–5 are the bulk of the work. They mean real engineering in a 220k-line codebase, not build
configuration.

### Run 28 → link fix
Enabling OGRE zip archives made libRoR.so fail to link with undefined `zzip_*` symbols: OGRE's exported
targets don't carry zziplib. `ogre-consumer.cmake` now adds the shipped Conan zziplib (+ zlib) via
`link_libraries()` for every OGRE consumer.

### Run 29: links, renderer up, stops at config skeleton
libRoR.so links with zziplib. In the emulator, OGRE's GLES2 renderer initialises and `skeleton.zip` is
added as a Zip archive, then RoR fails "Faulty resource folder": `SetUpConfigSkeleton()` lists the
*directories* in skeleton.zip, and OGRE 1.11's ZipArchive only reports directories that have their own
zip entry. `stage-game-files.sh` zipped files only; it now adds directory entries too (checked locally:
skeleton.zip → 8 dir entries: cache, config, logs, mods, repo_attachments, savegames, screenshots,
thumbnails). MiniUnzip already skips directory entries.

### Run 30: through 13 startup steps, stops at GUI
Config skeleton fixed. RoR now gets through overlay system, base resource packs, language, content
manager, gfx scene and camera, then MyGUI fails: `Unable to derive resource group for MyGUI_VP.glsles`.
MyGUI 3.4.0's Ogre platform loads `MyGUI_VP/FP.<lang>`; RoR ships `MyGUI_Ogre_VP/FP.<lang>` (and its
GLSL ES fragment shader says `#version 300 es` but uses `gl_FragColor`). The APK job now fetches the
MyGUI3.4.0 tag and staging adds MyGUI's own GLSL ES pair (MIT) to mygui.zip (`MYGUI_SRC`).

Non-fatal, for later:
- OgreCore: `StdQuad_Tex2a/Tex3/Tex4_vp.glsles` missing (compositor quads; RoR only ships StdQuad_vp.glsles).
- `*.fontdef`: OGRE 1.11's script compiler wants the `font` keyword before each definition (legacy
  syntax); overlay fonts (Vera, cent, cyberbit, highcontrast) fail to parse → debug overlays.
- `languages/en/ror.mo` missing is expected (English is the source language).

### Run 31: GUI, input, scripts up; stops at first fixed-function material
MyGUI now initialises (with its 3.4.0 GLSL ES shaders), the OIS shim reports keyboard/touch/gamepad,
the script engine and menu wallpaper load, then rendering fails: `RenderSystem does not support
FixedFunction, but technique of 'rigsofrods/WallpaperMat' has no Vertex Shader`. GLES2 has no fixed
function and most RoR materials are fixed-function (desktop GL still has it; RoR's
`gfx_enable_rtshaders` CVar exists but nothing uses it). Fix, OGRE's RTShader System:
- `build-ogre.sh` patches `OgreViewport.cpp`: on Android viewports default to the
  `ShaderGeneratorDefaultScheme` material scheme (covers every viewport RoR creates).
- RoR patch 0009: `ContentManager` initializes the RTSS, registers a `MaterialManager::Listener` that
  generates a shader technique for that scheme from a material's fixed-function passes (materials that
  already have shaders fall back to their own technique), and loads the `rtshader` pack;
  `GfxScene::Init` adds the scene manager to the RTSS. Resolver syntax-checked against OGRE 1.11.6.
- Staging adds OGRE 1.11.6's `Samples/Media/RTShaderLib/GLSL/*.glsl` (the GLSL ES writer reads the
  `.glsl` library too) to rtshader.zip; the APK job fetches just that folder (sparse, ~0.7 MB).
Also seen: `Android_gamepad.map` not found (RoR looks for `<device name>.map`; harmless, input.map loads).

### ✅ Run 32: Rigs of Rods reaches its main loop on Android (emulator)
With the RTShader System, startup completes all 21 checkpoints (`startup: main loop`), RoR builds its
mod cache (mods.cache written) and runs for the full 5-minute test with no crash, no error popup and
no `RoR main() returned`. APK: artifact `RigsOfRods-debug-apk` of the run. Not yet verified: what the
screen shows (the screenshot is in the `emulator-boot` artifact; artifacts can't be downloaded from
the agent sandbox).

Next: Android soft keyboard (text entry in RoR's ImGui/MyGUI fields, e.g. repository search), then
on-screen driving controls, fontdef/StdQuad fixes, shader ports (SHADERS.md), real-device test.

### Soft keyboard (run 33)
RoR's text fields (repository search, console, chat, selectors) are Dear ImGui; RoR feeds ImGui typed
characters from OIS `KeyEvent::text` and ImGui sets `io.WantTextInput` while a field is focused.
- `RoRActivity` (Java, `NativeActivity` subclass; manifest + emulator test now start it) adds an
  invisible 1x1 editor view with its own `InputConnection`: committed text → `nativeOnText`, composing
  text is sent as it changes (backspaces over the previous version), `deleteSurroundingText` →
  backspaces; Backspace/Enter key events still reach the native input queue. `setTextInputActive()`
  shows/hides the keyboard on the UI thread.
- Glue: `RegisterNatives` on the activity class (no `System.loadLibrary`), thread-safe UTF-16→UTF-32
  queue (`TextInput.{h,cpp}`, host-tested under ASan/UBSan and TSan) drained in `RoRAndroid_PumpEvents`
  into the shim (`injectText`, KC_BACK, KC_RETURN); `RoRAndroid_SetTextInputActive()` acts on changes;
  the android_main thread detaches from the VM on every exit path.
- RoR patch 0010: `RoRAndroid_SetTextInputActive(ImGui::GetIO().WantTextInput)` each frame.
- Emulator test: once in the main loop it taps the screen and types (`adb shell input`), and reports
  whether the keyboard bridge registered.

### Run 34: soft keyboard ✅ → on-screen driving controls + gamepad map (run 35)
Run 34: keyboard bridge registered ("soft keyboard: available"), Gboard attached to RoRActivity's editor
view (`PasswordIme.onActivate ... Package = local.ror.android`), tap/type poke in the main loop did not
crash, RoR ran the full 300 s.
- `TouchControls.{h,cpp}` (host-tested): six buttons in normalized screen coordinates (steer left/right,
  brake, gas, enter/exit vehicle, camera). A finger landing on a button owns it until lifted (sliding
  switches buttons); other fingers keep driving the mouse. Keys follow RoR's default input.map: driving
  = arrows, on foot = LEFT/RIGHT + W/S; RETURN enter/exit; C camera. Changing mode releases held keys.
- Glue: multi-touch tracking by pointer id (previously only pointer 0 drove the cursor);
  `RoRAndroid_SetTouchControlsMode()` / `RoRAndroid_GetTouchButtons()`.
- RoR patch 0011: each frame sets the mode (simulation running and not typing → driving if the player
  has an actor, else on foot; otherwise hidden) and draws the buttons on ImGui's foreground draw list.
- `android/resources/skeleton/config/Android_gamepad.map` (staged into skeleton.zip): bindings for the
  port's virtual gamepad, so physical controllers work (RoR looked for `Android_gamepad.map`).

### Run 35 ✅ (controls build, gamepad map loads) → overlay fonts + compositor quads (run 36)
Run 35: everything green; `Android_gamepad.map` is no longer reported missing.
- `fix-fontdefs.py` (staging, in place on the RoR checkout): OGRE 1.11 rejects RoR's legacy OgreCore
  fontdefs — adds the `font` keyword before each definition and writes single-character glyph names as
  `u<codepoint>` (literal `"`, `{`, `}` glyphs broke the 1.11 lexer). Checked: idempotent, braces
  balance, every glyph converted; already-valid fontdefs untouched.
- OgreCore.zip gets OGRE 1.11.6's `StdQuad_Tex{2,2a,3,4}_vp.glsles` (MIT; declared by RoR's
  StdQuad_vp.program for GLSL ES but not shipped; same `worldViewProj` uniform). The APK job's sparse
  OGRE fetch now includes them.

### Run 36 ✅ (fonts + compositor quads fixed) → emulator test drives in a terrain (run 37)
Run 36: the fontdef and StdQuad errors are gone; RoR still runs 300 s clean. Left (non-fatal, same
content as upstream): `managed_mats_vehicles.material(103)` can't find `Shadows/managed/base_receiver`
(defined in managed_materials/shadows/pssm/off; only this file is affected, cause unconfirmed) and
`managed_mats_vehicles_transparent_nicemetal.material(125)` has `texture_alias specular_tex 2d`
(extra argument rejected by OGRE 1.11).
- Glue: optional `files/android-args.txt` (app-internal) = extra RoR command-line arguments.
- Emulator test: roots adbd first (to read RoR.log in the app's external folder), reports which
  vehicles/terrains RoR's mod cache found, then a second phase relaunches RoR with
  `-map simple2.terrn2 -truck 95bbUID-agoras.truck -enter` (both bundled from RigsOfRods/content,
  GPLv3) for 180 s and screenshots it (`screen-terrain.png`): simulation + on-screen controls.

### Run 37: bundled content found; terrain loads; bus spawn crashes the emulator's ARM translator
- Mod cache finds the bundled content: Agora bus (agoral/agoras), DAF semi + trailers, rail pieces,
  simple2 / simple2_a / simple2_w terrains. RoR.log is readable (root adbd): 726 lines.
- Terrain run (`-map simple2.terrn2 -truck 95bbUID-agoras.truck -enter`): terrain loads
  ("TERRAIN LOADING DONE simple2.terrn2", "Spawning vehicle: Bus RVI Agora S"), then SIGILL ~1 s
  later in `libndk_translation` (`DecodeSimdScalarTwoRegMisc`): the emulator's ARM64->x86 translator
  hit an Advanced SIMD scalar two-reg-misc instruction it doesn't implement. NDK builds target
  baseline ARMv8.0, so this is an emulator limitation, not expected on phones. A reliable vehicle test
  needs an x86_64 build of the stack (APK with both ABIs, or an emulator-only build) — later.
- Real issue: OGRE's terrain material generator (SM2 profile, GLSL ES) programs fail with "Failed to
  preprocess shader OgreTerrain/.../sm2/{vp,fp}/{hlod,llod,comp}" → terrain renders blank. The test
  now runs the terrain phase on foot (no vehicle) and prints OGRE's preprocessor/compiler messages.

### Run 38: APK job hit Maven Central rate limiting (429)
Gradle failed downloading a dependency POM with "status code 429 (Too Many Requests)" — transient,
not a build problem, but it blocked the emulator test. `build-apk.sh` now retries Gradle up to 4 times
(45/90/135 s pauses) when the failure looks like a network error (429/5xx/reset/timeout/Could not
GET), and fails immediately on real build errors. Loop checked locally with a fake gradle.

### Run 39 ✅: RoR runs 180 s in the simple2 terrain (on foot) — terrain shaders still fail
Main-menu phase 300 s clean; terrain phase (`-map simple2.terrn2`, on foot) loads the terrain and
stays up the full 180 s with no crash and no error popup. The OgreTerrain SM2 GLSL ES programs
(hlod/llod/comp, vp+fp) still fail "Failed to preprocess shader" with no `line N:` preprocessor error
logged, i.e. `CPreprocessor::Parse` returned TK_ERROR without reporting, or empty output.
Diagnostic OGRE patch (build-ogre.sh, OgreGLSLShaderCommon.cpp): on that failure log which case it is,
source size, preprocessor defines and the first 1500 chars of the source; the emulator test prints it.

### Run 40: root cause of the blank terrain — RoR's terrain generator has no GLSL ES path
The diagnostic dump showed every OgreTerrain program reaching the preprocessor with **0 bytes** of
source. RoR does not use OGRE's terrain material generator but its own copy,
`source/main/terrain/OgreTerrainPSSMMaterialGenerator.{h,cpp}`; only its Cg/HLSL helper writes shader
code — `ShaderHelperGLSL` and `ShaderHelperGLSLES` are empty stubs (desktop always takes the Cg path).
RoR patch 0012: on Android, `TerrainGeometryManager` uses OGRE's `TerrainMaterialGeneratorA` (its
SM2 profile writes GLSL ES) and configures it from the same terrain settings (lightmap, normal/
specular/parallax mapping, global colour map; dynamic shadows off as in patch 0005); the PSSM
shadow-manager hookup is skipped and the later PSSM shadow query is null-safe.

### Run 41 ✅: terrain shaders compile on GLES
With patch 0012 (OGRE's TerrainMaterialGeneratorA), no terrain program fails anymore — no "Failed to
preprocess", no "no supportable Techniques" for OgreTerrain materials. simple2 loads fully
("TERRAIN LOADING DONE", "Press CTRL+G to spawn a vehicle") and RoR runs the full 180 s there.
Still untested in CI: driving a vehicle (the emulator's ARM translator SIGILLs when the bus spawns —
needs an x86_64 test build), and what the screen looks like (screenshots are only in the artifact).

### x86_64 emulator build (run 42)
To test driving in CI, the whole stack is now also built for x86_64 so the emulator runs RoR natively
(its ARM translator SIGILLs on some arm64 SIMD code when a vehicle spawns).
- `android/ci/abi.sh` (sourced by the build scripts): `ROR_ABI` = arm64-v8a (default) | x86_64 →
  ANDROID_ABI / Conan arch / NDK triple. Used by make-conan-profile, build-ogre (incl. cpufeatures),
  build-mygui, build-caelum, build-apk (jniLibs dir, libc++_shared, Gradle `abiFilters` via
  `ROR_ABI`). RoR and the OIS shim follow the Conan profile.
- Workflow: OGRE, MyGUI/Caelum, RoR and APK jobs have an `abi` matrix; artifacts are suffixed by ABI;
  x86_64 jobs are `continue-on-error` and downstream jobs use `!cancelled()`, so x86_64 problems never
  block the arm64 build. The phone APK keeps its artifact name `RigsOfRods-debug-apk`; the emulator
  uses `RigsOfRods-debug-apk-x86_64` and then drives the Agora bus in simple2 (falls back to the
  arm64 APK on foot if x86_64 failed).

### ✅ Run 43: x86_64 stack builds; a vehicle runs in the emulator
All 19 jobs green on the first ABI-matrix run (arm64 + x86_64 OGRE, MyGUI, Caelum, RoR, APK). The
emulator used the x86_64 APK (native, no ARM translation): RoR loaded simple2, spawned the Agora bus
with the player in it (`-truck 95bbUID-agoras.truck -enter`) and ran the full 180 s with no crash and
no error popup.
Next run: the terrain phase also drives — once the bus has spawned, `adb shell input swipe` holds the
on-screen GAS button 8 s, then GAS + steer left 4 s (TouchControls layout), and screenshots it.

### ✅ Run 44: driving with the touch controls doesn't crash
Terrain phase on the x86_64 APK: bus spawned, the test held GAS 8 s then GAS + steer left 4 s via
`adb shell input swipe` on the on-screen buttons; RoR ran the full 180 s, no crash, no error popup.
Not yet proven: that the touches reached the buttons and the bus moved. Run 45 adds evidence:
the glue logs every touch-control key event, and RoR patch 0013 logs the player vehicle's speed
every 3 s while driving; the emulator test reports the key events and the max speed.

### Run 45: the drive touches didn't reach the controls
Terrain run with the bus: 0 touch-control key events and no "driving: speed" lines (logged only in
driving mode), so the controls were never in driving mode, or the touches missed them. RoR sets
sim_state RUNNING after terrain load, so the mode condition should hold. Run 46 adds diagnostics:
the glue logs every touch-controls mode change and every new finger (normalized position, screen
size, whether a control took it); the emulator test prints them.

### Run 46: phase-1 taps arrive, phase-2 (terrain) touches don't reach the app at all
Main-menu taps are logged correctly ("touch: finger 0 down at (0.500, 0.500) of 640x320 -> mouse"),
so coordinates and input routing work. In the terrain run there is no finger-down log and no
touch-controls mode change: the touches never reached the app's input queue. Suspects: an Android
"app isn't responding" dialog (RoR's thread doesn't read input during the long terrain load) or the
soft keyboard (an ImGui text field focused → WantTextInput → controls hidden, keyboard covers the
buttons). Run 47 records `dumpsys window` focus / `dumpsys input_method` at drive time and prints
ANR / InputDispatcher / IME lines from the terrain run.

### Run 47: the soft keyboard was open over the drive buttons — since app start
At drive time `dumpsys input_method` showed `mInputShown=true` with RoRActivity's hidden 1x1 editor
view as the served view; the keyboard app activated right at startup, before RoR's main loop. The
view was focusable from the start, so it got the window's initial focus and Android opened the
keyboard for it — on a phone the keyboard would also pop up at launch. Fix: the view is focusable and
reports itself as a text editor only while RoR wants text (`setEditing()`); the glue logs every
keyboard show/hide request; patch 0013 also logs, every 3 s in simulation, why the touch controls
aren't in driving mode (sim_state, player actor, ImGui WantTextInput).
