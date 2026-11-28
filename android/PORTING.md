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

1. **Dependencies cross-compile** for arm64-v8a. *(in progress: `.github/workflows/android-port.yml`)*
   Every dependency runs as its own CI job, and the results are in the run summary.
   CI pins **NDK r27** (`android/ci/pick-ndk.sh`): newer NDKs break OGRE 1.11 and OpenAL Soft.

   | Dependency | Status (CI runs 1–5) |
   |---|---|
   | angelscript 2.38.0, fmt 12.2.0, libcurl 8.2.1 (+OpenSSL), OpenAL Soft 1.24.3, rapidjson, SocketW 3.11.0, zziplib 0.13.78 | ✅ builds |
   | ogre3d 1.11.6.1 (RoR recipe) | ⛔ desktop-only: requires X11, SDL, Cg and FreeImage. Replaced by a source build. |
   | MyGUI 3.4.0 (source build) | ✅ builds against our OGRE |
   | Caelum (source build) | 🔄 configures and compiles. Its link failed on absolute build-machine paths in OGRE's exported targets; the OGRE install now rewrites them to `${_IMPORT_PREFIX}/deps`. |
   | OGRE 1.11.6 from source, GLES2 | ✅ builds with Bites, Overlay, Paging, RTShaderSystem, MeshLodGenerator and Terrain. Needed one patch for an OGRE 1.11.6 bug: the missing `#include "OgreZip.h"`. |
   | OIS | ⛔ no Android backend: to be replaced (milestone 2) |
   | discord-rpc | ⛔ desktop only: off on Android |
2. **RoR compiles and links** for Android, with OIS replaced by a stub, Discord turned off, and the
   platform code patched. *(started: the `ror-probe` CI job configures upstream RoR against the builds
   above with a stub OIS (`android/ci/cmake/modules/FindOIS.cmake`), compiles with `-k 0`, and prints a
   per-subsystem error tally in the job summary. The job is expected to fail for now.)*
3. **Boots to the menu** in a NativeActivity APK on the GLES2 render system with placeholder shaders.
4. **Shaders ported** to GLSL ES for the default terrain and trucks.
5. **Touch controls**: on-screen steering, throttle, and brake, plus tilt steering, gamepad support,
   and a phone-sized spawn menu.
6. **Signed APK artifact** from CI, with content-license checks for anything bundled.

Phases 2–5 are the bulk of the work. They mean real engineering in a 220k-line codebase, not build
configuration.
