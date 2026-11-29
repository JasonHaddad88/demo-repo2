#!/usr/bin/env bash
# Milestone 2 probe: configure Rigs of Rods for Android against our dependency builds, then compile
# with -k 0 and summarise every error, so we know exactly what the port has to change.
# Usage: build-ror-probe.sh <ogre-prefix> <mygui-prefix> <caelum-prefix> <conan-host-profile>
set -uo pipefail
OGRE="${1:?}"; MYGUI="${2:?}"; CAELUM="${3:?}"; PROFILE="${4:?}"
CI="$(cd "$(dirname "$0")" && pwd)"
ROR_SHA="${ROR_SHA:-c504904a72feeee01c0612449d50322e18e42ba8}"   # upstream master, 2026-11-21
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
NDK="${NDK:?set NDK to the Android NDK path}"

if [ ! -d ror-src/.git ]; then
  git init -q ror-src
  git -C ror-src fetch -q --depth 1 https://github.com/RigsOfRods/rigs-of-rods.git "$ROR_SHA"
  git -C ror-src checkout -q FETCH_HEAD
  # Our Android patches against this RoR commit (android/patches/ror/*.patch).
  for p in "$CI"/../patches/ror/*.patch; do
    [ -e "$p" ] || continue
    git -C ror-src apply --whitespace=nowarn "$p" || { echo "=== patch failed: $p ==="; exit 1; }
    echo "applied $(basename "$p")"
  done
fi

conan install "$CI/ror-deps" -pr:h "$PROFILE" -pr:b default --build=missing \
  -r conancenter -r rigs-of-rods-deps -of conan-out > ror-conan.log 2>&1 \
  || { echo "=== Conan install failed ==="; grep -nE 'ERROR|error:' ror-conan.log | head -40; exit 1; }

# Android OIS shim, built with the same (Conan-wrapped NDK) toolchain.
cmake -S "$CI/../ois-shim" -B ois-build -G Ninja -DCMAKE_TOOLCHAIN_FILE="$PWD/conan-out/conan_toolchain.cmake" \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PWD/ois-android" > ror-ois.log 2>&1 \
  && cmake --build ois-build >> ror-ois.log 2>&1 && cmake --install ois-build >> ror-ois.log 2>&1 \
  || { echo "=== OIS shim build failed ==="; grep -nE 'error|Error' ror-ois.log | head -30; exit 1; }

first() { find "$@" 2>/dev/null | head -1; }
MYGUI_INC="$(dirname "$(first "$MYGUI" -name MyGUI.h)")"
MYGUI_ENGINE="$(first "$MYGUI" -name 'libMyGUIEngine*.a')"
MYGUI_OGRE="$(first "$MYGUI" -name 'libMyGUI.OgrePlatform*.a')"
CAELUM_INC="$(dirname "$(first "$CAELUM" -name Caelum.h)")"
CAELUM_LIB="$(first "$CAELUM" -name 'libCaelum*')"
OGRE_CFG_DIR="$(dirname "$(first "$OGRE" -name OGREConfig.cmake)")"
printf 'MyGUI: %s %s %s\nCaelum: %s %s\nOGRE: %s\n' "$MYGUI_INC" "$MYGUI_ENGINE" "$MYGUI_OGRE" "$CAELUM_INC" "$CAELUM_LIB" "$OGRE_CFG_DIR"

cmake -S ror-src -B ror-build -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$PWD/conan-out/conan_toolchain.cmake" -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DCMAKE_C_FLAGS="-w" \
  -DCMAKE_CXX_FLAGS="-w -D_LIBCPP_ENABLE_CXX17_REMOVED_AUTO_PTR" \
  -DCMAKE_MODULE_PATH="$CI/cmake/modules" \
  -DCMAKE_PROJECT_INCLUDE="$CI/cmake/ogre-consumer.cmake" -DOGRE_DEPS_DIR="$OGRE/deps" \
  -DOGRE_DIR="$OGRE_CFG_DIR" \
  -DMyGUI_INCLUDE_DIR="$MYGUI_INC" -DMyGUI_MyGUIEngine_LIBRARY_REL="$MYGUI_ENGINE" -DMyGUI_OgrePlatform_LIBRARY_REL="$MYGUI_OGRE" \
  -DCaelum_INCLUDE_DIR="$CAELUM_INC" -DCaelum_LIBRARY="$CAELUM_LIB" \
  -DOIS_SHIM_PREFIX="$PWD/ois-android" \
  -DCMAKE_CXX_STANDARD_LIBRARIES="$OGRE/lib/libcpufeatures.a" \
  -DCMAKE_SHARED_LINKER_FLAGS="-Wl,--error-limit=0" \
  -DROR_ANDROID_GLUE_SOURCES="$CI/../app-glue/RoRAndroidGlue.cpp;$CI/../app-glue/ContentPacks.cpp;$CI/../app-glue/TextInput.cpp;$CI/../app-glue/TouchControls.cpp;$CI/../app-glue/MiniUnzip.cpp;$NDK/sources/android/native_app_glue/android_native_app_glue.c" \
  -DROR_ANDROID_GLUE_INCLUDE_DIRS="$CI/../app-glue;$NDK/sources/android/native_app_glue;$PWD/ois-android/include/ois" \
  -DROR_USE_PCH=ON -DROR_CREATE_CONTENT_FOLDER=OFF -DROR_BUILD_DOC_DOXYGEN=OFF \
  > ror-configure.log 2>&1
CONF=$?
echo "=== RoR configure (exit $CONF): dependency summary ==="
grep -nE 'ROR_USE_|Could NOT find|CMake Error|CMake Warning|OGRE helper library' ror-configure.log | head -40
echo "=== OGRE static libraries in the artifact ==="; find "$OGRE/lib" -name '*.a' | sed "s|$OGRE/||" | sort
if [ $CONF -ne 0 ]; then
  { echo "### ❌ RoR configure failed"; echo '```'; grep -nE -A8 'CMake Error' ror-configure.log | head -60; echo '```'; } | tee -a "$SUMMARY"
  exit 1
fi

cmake --build ror-build -- -k 0 > ror-build.log 2>&1
BUILD=$?
TOTAL="$(grep -cE '\.cpp\.o$' <(grep -oE 'Building CXX object [^ ]+' ror-build.log) || true)"
FAILED="$(grep -c '^FAILED:' ror-build.log || true)"
{
  echo "### RoR Android compile probe: exit $BUILD, $FAILED failed build steps (of ~$TOTAL compiled)"
  echo "#### Failed files by subsystem"; echo '```'
  grep '^FAILED:' ror-build.log | grep -oE 'source/main/[A-Za-z_]+' | sort | uniq -c | sort -rn
  echo '```'; echo "#### Most common errors (identifiers masked)"; echo '```'
  grep -oE 'error: .*' ror-build.log | sed -E "s/'[^']*'/'…'/g" | sort | uniq -c | sort -rn | head -25
  echo '```'; echo "#### Missing headers"; echo '```'
  grep -oE "'[^']+' file not found" ror-build.log | sort | uniq -c | sort -rn | head -30
  echo '```'; echo "#### Most common missing names"; echo '```'
  grep -oE "(undeclared identifier|no member named|unknown type name)[^']*'[^']+'" ror-build.log | sort | uniq -c | sort -rn | head -40
  echo '```'; echo "#### Link: undefined symbols by namespace (lld)"; echo '```'
  grep -oE 'undefined symbol: .*' ror-build.log | sed -E 's/undefined symbol: //; s/\(.*//' \
    | sed -E 's/^(vtable for |typeinfo for )?([A-Za-z_]+)::.*/\2::/' | sort | uniq -c | sort -rn | head -25
  echo '```'; echo "#### Link: first undefined symbols"; echo '```'
  grep -oE 'undefined symbol: .*' ror-build.log | sort -u | head -30
  echo '```'; echo "#### First errors (unmasked)"; echo '```'
  grep -E 'error:' ror-build.log | sed -E 's|.*/ror-src/||' | head -40
  echo '```'
} | tee -a "$SUMMARY"
# On Android RoR must come out as a NativeActivity shared library (patch 0004).
if [ $BUILD -eq 0 ]; then
  SO="$(find ror-build -name 'libRoR.so' | head -1)"
  NM="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
  if [ -z "$SO" ]; then
    echo "### ❌ build succeeded but no libRoR.so was produced" | tee -a "$SUMMARY"; exit 1
  fi
  # Capture first: with pipefail, 'nm | grep -q' fails spuriously when grep exits early (SIGPIPE).
  EXPORTS="$("$NM" -D --defined-only "$SO")"
  echo "$EXPORTS" | grep -E ' (ANativeActivity_onCreate|android_main|main)$' || true
  for sym in ANativeActivity_onCreate android_main main; do
    if ! grep -qE " T $sym\$" <<< "$EXPORTS"; then
      echo "### ❌ libRoR.so does not export $sym" | tee -a "$SUMMARY"; exit 1
    fi
  done
  mkdir -p ror-android
  "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" -o ror-android/libRoR.so "$SO"
  echo "### ✅ libRoR.so: NativeActivity library, $(du -h ror-android/libRoR.so | cut -f1) stripped; exports ANativeActivity_onCreate, android_main, main" | tee -a "$SUMMARY"
fi
exit $BUILD
