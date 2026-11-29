#!/usr/bin/env bash
# Build Caelum (RoR's sky plugin, from github.com/RigsOfRods/ogre-caelum) for Android ($ROR_ABI) against our OGRE.
# Usage: build-caelum.sh <ndk-path> <ogre-prefix> <install-prefix>
set -euo pipefail
source "$(dirname "$0")/abi.sh"
NDK="${1:?ndk path}"; OGRE="${2:?ogre prefix}"; PREFIX="${3:?install prefix}"
OGRE_CFG_DIR="$(dirname "$(find "$OGRE" -name OGREConfig.cmake | head -1)")"
echo "OGREConfig.cmake: $OGRE_CFG_DIR"

[ -d caelum-src ] || git clone --depth 1 https://github.com/RigsOfRods/ogre-caelum.git caelum-src
git -C caelum-src log -1 --format='Caelum commit %H'

cmake -S caelum-src -B caelum-build -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=$ANDROID_ABI -DANDROID_PLATFORM=android-${ANDROID_API:-29} -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DCMAKE_CXX_FLAGS="-w" -DCMAKE_C_FLAGS="-w" \
  -DOGRE_DIR="$OGRE_CFG_DIR" -DCMAKE_FIND_ROOT_PATH="$OGRE" \
  -DCMAKE_PROJECT_INCLUDE="$(cd "$(dirname "$0")" && pwd)/cmake/ogre-consumer.cmake" -DOGRE_DEPS_DIR="$OGRE/deps" \
  -DCAELUM_INSTALL_OGRE_PLUGIN=OFF \
  > caelum-configure.log 2>&1 || { echo "=== Caelum configure failed ==="; grep -nE -A15 'CMake Error' caelum-configure.log | head -80; exit 1; }

set +e
cmake --build caelum-build -- -k 0 > caelum-build.log 2>&1
STATUS=$?
set -e
if [ $STATUS -ne 0 ]; then
  echo "================ Caelum build errors ================"
  grep -nE 'error:|undefined reference|FAILED:' caelum-build.log | grep -v 'too many errors' | head -80
  exit $STATUS
fi
cmake --install caelum-build || true
# Caelum's install rules target OGRE's plugin dir; collect the library and headers ourselves.
mkdir -p "$PREFIX/lib" "$PREFIX/include/Caelum"
find caelum-src/lib caelum-build -maxdepth 2 -name 'libCaelum*' -exec cp {} "$PREFIX/lib/" \;
cp caelum-src/main/include/*.h "$PREFIX/include/Caelum/"
find caelum-build -name '*.h' -exec cp {} "$PREFIX/include/Caelum/" \;
ls -la "$PREFIX/lib"
