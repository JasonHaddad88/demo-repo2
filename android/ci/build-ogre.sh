#!/usr/bin/env bash
# Build upstream OGRE (the version Rigs of Rods uses) for Android arm64 with the GLES2 render system
# and every OGRE component RoR links against. Fallback for if the RoR Conan recipe can't target Android.
# Usage: build-ogre.sh <ndk-path> <install-prefix>
set -euo pipefail
NDK="${1:?ndk path}"; PREFIX="${2:?install prefix}"
OGRE_TAG="${OGRE_TAG:-v1.11.6}"

[ -d ogre-src ] || git clone --depth 1 --branch "$OGRE_TAG" https://github.com/OGRECave/ogre.git ogre-src

cmake -S ogre-src -B ogre-build -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-${ANDROID_API:-26} -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
  -DCMAKE_CXX_FLAGS="-w" -DCMAKE_C_FLAGS="-w" \
  -DOGRE_BUILD_DEPENDENCIES=ON \
  -DOGRE_RESOURCEMANAGER_STRICT=0 \
  -DOGRE_BUILD_RENDERSYSTEM_GLES2=ON \
  -DOGRE_BUILD_RENDERSYSTEM_GL=OFF -DOGRE_BUILD_RENDERSYSTEM_GL3PLUS=OFF \
  -DOGRE_BUILD_PLUGIN_CG=OFF \
  -DOGRE_BUILD_COMPONENT_BITES=ON -DOGRE_BUILD_COMPONENT_OVERLAY=ON -DOGRE_BUILD_COMPONENT_PAGING=ON \
  -DOGRE_BUILD_COMPONENT_RTSHADERSYSTEM=ON -DOGRE_BUILD_COMPONENT_MESHLODGENERATOR=ON -DOGRE_BUILD_COMPONENT_TERRAIN=ON \
  -DOGRE_BUILD_COMPONENT_PYTHON=OFF -DOGRE_BUILD_COMPONENT_JAVA=OFF -DOGRE_BUILD_COMPONENT_CSHARP=OFF \
  -DOGRE_BUILD_SAMPLES=OFF -DOGRE_BUILD_TOOLS=OFF -DOGRE_BUILD_TESTS=OFF \
  -DOGRE_BUILD_ANDROID_JNI_SAMPLE=OFF -DOGRE_INSTALL_SAMPLES=OFF -DOGRE_INSTALL_DOCS=OFF \
  > ogre-configure.log 2>&1 || { echo "=== OGRE configure failed ==="; grep -nE -A3 'CMake Error' ogre-configure.log | head -60; exit 1; }

# -k 0: keep going so one run shows every broken file, not just the first.
set +e
cmake --build ogre-build -- -k 0 > ogre-build.log 2>&1
STATUS=$?
set -e
if [ $STATUS -ne 0 ]; then
  echo "================ OGRE build errors ================"
  grep -nE 'error:|Error [0-9]|undefined reference|FAILED:' ogre-build.log | head -80
  exit $STATUS
fi
cmake --install ogre-build
