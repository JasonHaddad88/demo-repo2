#!/usr/bin/env bash
# Build MyGUI 3.4.0 (the version Rigs of Rods uses) for Android ($ROR_ABI) against our OGRE build.
# Usage: build-mygui.sh <ndk-path> <ogre-prefix> <install-prefix>
set -euo pipefail
source "$(dirname "$0")/abi.sh"
NDK="${1:?ndk path}"; OGRE="${2:?ogre prefix}"; PREFIX="${3:?install prefix}"
FT="$OGRE/deps/freetype"; FTLIB="$(find "$FT/lib" -name 'libfreetype*.a' | head -1)"

[ -d mygui-src ] || git clone --depth 1 --branch MyGUI3.4.0 https://github.com/MyGUI/mygui.git mygui-src

# MyGUI's FindOGRE_Old searches desktop paths; hand it our OGRE directly instead.
# MyGUI also ships its own FindFreetype, which reads FREETYPE_INCLUDE_DIR / _FT2BUILD_INCLUDE_DIR / _LIBRARY_REL.
cmake -S mygui-src -B mygui-build -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=$ANDROID_ABI -DANDROID_PLATFORM=android-${ANDROID_API:-29} -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DCMAKE_CXX_FLAGS="-w" -DCMAKE_C_FLAGS="-w" \
  -DMYGUI_RENDERSYSTEM=3 -DMYGUI_STATIC=ON -DMYGUI_DISABLE_PLUGINS=ON \
  -DMYGUI_BUILD_DEMOS=OFF -DMYGUI_BUILD_PLUGINS=OFF -DMYGUI_BUILD_TOOLS=OFF -DMYGUI_BUILD_UNITTESTS=OFF \
  -DMYGUI_USE_FREETYPE=ON \
  -DFREETYPE_INCLUDE_DIR="$FT/include/freetype2" -DFREETYPE_FT2BUILD_INCLUDE_DIR="$FT/include/freetype2" \
  -DFREETYPE_LIBRARY_REL="$FTLIB" \
  -DOGRE_FOUND=TRUE -DOGRE_INCLUDE_DIR="$OGRE/include/OGRE;$OGRE/include/OGRE/Overlay" \
  -DOGRE_LIBRARIES=OgreMain -DOGRE_LIB_DIR="$OGRE/lib" \
  > mygui-configure.log 2>&1 || { echo "=== MyGUI configure failed ==="; grep -nE -A15 'CMake Error' mygui-configure.log | head -80; grep -nE 'missing|NOT found|not found' mygui-configure.log | head -20; exit 1; }

set +e
cmake --build mygui-build -- -k 0 > mygui-build.log 2>&1
STATUS=$?
set -e
if [ $STATUS -ne 0 ]; then
  echo "================ MyGUI build errors ================"
  grep -nE 'error:|undefined reference|FAILED:' mygui-build.log | grep -v 'too many errors' | head -80
  exit $STATUS
fi
cmake --install mygui-build
