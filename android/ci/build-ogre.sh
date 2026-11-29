#!/usr/bin/env bash
# Build upstream OGRE (the version Rigs of Rods uses) for Android ($ROR_ABI, default arm64) with the GLES2 render system
# and every OGRE component RoR links against.
# Usage: build-ogre.sh <ndk-path> <install-prefix> <conan-host-profile>
set -euo pipefail
source "$(dirname "$0")/abi.sh"
NDK="${1:?ndk path}"; PREFIX="${2:?install prefix}"; PROFILE="${3:?conan host profile}"
OGRE_TAG="${OGRE_TAG:-v1.11.6}"
DEPS="$PWD/ogre-deps"

# OGRE's own dependency download pulls zziplib's moving 'develop' branch, which no longer builds.
# Without zziplib OGRE silently disables zip support but still compiles its Android APK archive
# code, which then fails. Build zziplib and freetype with Conan instead (zlib comes from the NDK).
conan install --requires=zziplib/0.13.78@anotherfoxguy/stable --requires=freetype/2.13.2 \
  -o 'freetype/*:with_png=False' -o 'freetype/*:with_brotli=False' -o 'freetype/*:with_bzip2=False' \
  -pr:h "$PROFILE" -pr:b default --build=missing -r conancenter -r rigs-of-rods-deps \
  --deployer=direct_deploy --deployer-folder="$DEPS" > ogre-deps.log 2>&1 \
  || { echo "=== Conan deps for OGRE failed ==="; grep -nE 'error:|ERROR' ogre-deps.log | head -40; exit 1; }
ZZ="$DEPS/direct_deploy/zziplib"; FT="$DEPS/direct_deploy/freetype"
ZZLIB="$(find "$ZZ/lib" -name 'libzzip*.a' | head -1)"
FTLIB="$(find "$FT/lib" -name 'libfreetype*.a' | head -1)"
echo "zziplib: $ZZLIB"; echo "freetype: $FTLIB"

[ -d ogre-src ] || git clone --depth 1 --branch "$OGRE_TAG" https://github.com/OGRECave/ogre.git ogre-src

# OGRE 1.11.6 bug: OgreAPKZipArchive.cpp uses APKZipArchiveFactory/EmbeddedZipArchiveFactory from
# OgreZip.h but never includes it (it only compiles when the precompiled header happens to pull it in).
APK=ogre-src/OgreMain/src/Android/OgreAPKZipArchive.cpp
grep -q '"OgreZip.h"' "$APK" || sed -i 's|#include "OgreStableHeaders.h"|#include "OgreStableHeaders.h"\n#include "OgreZip.h"|' "$APK"

# OGRE 1.11.6 bug (Android only): Root() creates its own LogManager only if none exists, keeping it in
# mLogManager, but then always calls mLogManager->getDefaultLog() to attach the logcat listener. Rigs of
# Rods creates its LogManager first, so mLogManager is null and Root() crashes (SIGSEGV at 0x18).
# Use the LogManager singleton instead, whoever created it.
python3 - ogre-src/OgreMain/src/OgreRoot.cpp <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
fixes = [
    ("        mLogManager->getDefaultLog()->addListener(mAndroidLogger.get());",
     "        LogManager::getSingleton().getDefaultLog()->addListener(mAndroidLogger.get());"),
    ("        mLogManager->getDefaultLog()->removeListener(mAndroidLogger.get());",
     "        if (LogManager* lm = LogManager::getSingletonPtr()) lm->getDefaultLog()->removeListener(mAndroidLogger.get());"),
]
for old, new in fixes:
    if new in s: continue
    assert s.count(old) == 1, old
    s = s.replace(old, new)
open(p, "w").write(s)
print("patched OgreRoot.cpp (Android LogManager listener)")
PY

# OpenGL ES 2 has no fixed-function pipeline, and most of RoR's materials are fixed-function. On
# Android, viewports default to the RTShader System's material scheme; RoR (patch 0009) registers a
# listener that generates shader techniques for that scheme. Materials with their own shaders fall
# back to their default technique.
python3 - ogre-src/OgreMain/src/OgreViewport.cpp <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
old = "        , mMaterialSchemeName(MaterialManager::DEFAULT_SCHEME_NAME)\n"
new = ("#if OGRE_PLATFORM == OGRE_PLATFORM_ANDROID\n"
       "        , mMaterialSchemeName(\"ShaderGeneratorDefaultScheme\") // RTShader System (RoR Android port)\n"
       "#else\n" + old + "#endif\n")
if "RoR Android port" not in s:
    assert s.count(old) == 1, "OgreViewport.cpp: scheme initializer not found"
    s = s.replace(old, new); open(p, "w").write(s)
print("patched OgreViewport.cpp (Android: RTSS material scheme)")
PY

# Diagnostics: when OGRE's GLSL preprocessor rejects a shader it only says "Failed to preprocess
# shader <name>". Log why (error vs. empty output), the source size/defines and the start of the
# source, so terrain-generator shader failures on GLES can be debugged from logcat.
python3 - ogre-src/RenderSystems/GLSupport/src/GLSL/OgreGLSLShaderCommon.cpp <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
old = ("        if (!out || !out_size)\n"
       "            // Failed to preprocess, break out\n"
       "            OGRE_EXCEPT(Exception::ERR_RENDERINGAPI_ERROR, \"Failed to preprocess shader \" + mName);\n")
new = ("        if (!out || !out_size)\n"
       "        {\n"
       "            // RoR Android port: say why, and show the source.\n"
       "            LogManager::getSingleton().logMessage(\"GLSL preprocess debug: \" + mName +\n"
       "                (out ? \" produced empty output\" : \" returned an error\") + \", source \" +\n"
       "                StringConverter::toString(src_len) + \" bytes, defines '\" + mPreprocessorDefines +\n"
       "                \"':\\n\" + mSource.substr(0, 1500), LML_CRITICAL);\n"
       "            OGRE_EXCEPT(Exception::ERR_RENDERINGAPI_ERROR, \"Failed to preprocess shader \" + mName);\n"
       "        }\n")
if "RoR Android port: say why" not in s:
    assert s.count(old) == 1, "OgreGLSLShaderCommon.cpp: preprocess failure site not found"
    s = s.replace(old, new); open(p, "w").write(s)
print("patched OgreGLSLShaderCommon.cpp (preprocess failure diagnostics)")
PY

cmake -S ogre-src -B ogre-build -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=$ANDROID_ABI -DANDROID_PLATFORM=android-${ANDROID_API:-29} -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
  -DCMAKE_CXX_FLAGS="-w" -DCMAKE_C_FLAGS="-w" \
  -DOGRE_BUILD_DEPENDENCIES=OFF \
  -DZZIP_HOME="$ZZ" -DZZip_INCLUDE_DIR="$ZZ/include" -DZZip_LIBRARY_REL="$ZZLIB" \
  -DZZip_PREFIX_PATH_INT_CHECK="$ZZ" \
  -DFREETYPE_INCLUDE_DIR_ft2build="$FT/include/freetype2" -DFREETYPE_INCLUDE_DIR_freetype2="$FT/include/freetype2" \
  -DFREETYPE_LIBRARY="$FTLIB" \
  -DOGRE_CONFIG_ENABLE_ZIP=ON \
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

echo "=== OGRE feature summary ==="; sed -n '/FEATURE SUMMARY/,/^-- Configuring done/p' ogre-configure.log | head -60
# RoR's resources are zip archives. OGRE_CONFIG_ENABLE_ZIP silently turns itself off if zziplib isn't
# found: OGRE's FindZZip resets explicit ZZip_* paths on first configure unless
# ZZip_PREFIX_PATH_INT_CHECK matches (set above). Fail here rather than at runtime.
grep -q '+ ZIP archives' ogre-configure.log || { echo "=== OGRE was configured WITHOUT zip archive support ==="; grep -niE 'zzip' ogre-configure.log | head -20; exit 1; }

# -k 0: keep going so one run shows every broken file, not just the first.
set +e
cmake --build ogre-build -- -k 0 > ogre-build.log 2>&1
STATUS=$?
set -e
if [ $STATUS -ne 0 ]; then
  echo "================ OGRE build errors ================"
  grep -nE 'error:|undefined reference|FAILED:' ogre-build.log | grep -v 'too many errors' | head -80
  exit $STATUS
fi
cmake --install ogre-build
# Static OgreMain calls the NDK's cpufeatures helpers (android_getCpuFamily/Features) to detect CPU
# features. The NDK ships them only as source; build them here so anything linking OGRE gets them.
CPUF="$NDK/sources/android/cpufeatures"
[ -f "$CPUF/cpu-features.c" ] || { echo "=== NDK cpufeatures source missing at $CPUF ==="; exit 1; }
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
"$TC/clang" --target=${NDK_TRIPLE}${ANDROID_API:-29} -O2 -fPIC -I"$CPUF" -c "$CPUF/cpu-features.c" -o cpu-features.o
"$TC/llvm-ar" rcs "$PREFIX/lib/libcpufeatures.a" cpu-features.o
echo "built $PREFIX/lib/libcpufeatures.a"

# Ship the Conan-built zziplib/freetype with OGRE: later builds (MyGUI, RoR) need them too.
cp -r "$DEPS/direct_deploy" "$PREFIX/deps"
# OgreTargets*.cmake records their absolute build-machine paths; make them relative to the install
# so the artifact works on other runners.
sed -i "s|$DEPS/direct_deploy|\${_IMPORT_PREFIX}/deps|g" "$PREFIX"/lib/OGRE/cmake/*.cmake
grep -l '_IMPORT_PREFIX}/deps' "$PREFIX"/lib/OGRE/cmake/*.cmake || true
