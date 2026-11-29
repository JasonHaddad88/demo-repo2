#!/usr/bin/env bash
# Package Rigs of Rods for Android: stage the game files, collect the native libraries and build a
# debug-signed APK with Gradle (android/apk).
# Usage: build-apk.sh <libRoR.so> <caelum-prefix> <ror-src> <content-src> <out-dir>
set -euo pipefail
source "$(dirname "$0")/abi.sh"
NDK="${NDK:?set NDK to the Android NDK path}"
LIBROR="$(realpath "${1:?libRoR.so}")"; CAELUM="$(realpath "${2:?caelum prefix}")"
ROR="$(realpath "${3:?ror source}")"; CONTENT="$(realpath "${4:?content source}")"; OUT="${5:?out dir}"
CI="$(cd "$(dirname "$0")" && pwd)"
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
WORK="$PWD/apk-work"
rm -rf "$WORK"; mkdir -p "$WORK/assets" "$WORK/jniLibs/$ANDROID_ABI" "$OUT"; OUT="$(realpath "$OUT")"

# Game files (assets/game/) and their manifest. The stamp changes with every build so updated APKs
# re-extract.
curl -fsSL --retry 3 https://curl.se/ca/cacert.pem -o "$WORK/cacert.pem"
"$CI/stage-game-files.sh" "$ROR" "$CONTENT" "$WORK/cacert.pem" "$WORK/assets/game"
STAMP="ror-$(git -C "$ROR" rev-parse --short HEAD)-content-$(git -C "$CONTENT" rev-parse --short HEAD)-build-${GITHUB_RUN_NUMBER:-local}"
"$CI/make-asset-manifest.sh" "$WORK/assets/game" "$STAMP" > "$WORK/assets/ror-manifest.txt"

# Native libraries.
LIBS="$WORK/jniLibs/$ANDROID_ABI"
cp "$LIBROR" "$LIBS/libRoR.so"
"$TC/bin/llvm-strip" -o "$LIBS/libCaelum.so" "$(find "$CAELUM" -name 'libCaelum.so' | head -1)"
cp "$TC/sysroot/usr/lib/$NDK_TRIPLE/libc++_shared.so" "$LIBS/"

# Every DT_NEEDED must be bundled or part of the Android 10 NDK system API; otherwise the app would
# only fail when the phone loads it.
SYSTEM_LIBS="libc.so libm.so libdl.so liblog.so libandroid.so libEGL.so libGLESv2.so libGLESv3.so libz.so libOpenSLES.so libaaudio.so libmediandk.so libvulkan.so libjnigraphics.so"
missing=0
for so in "$LIBS"/*.so; do
  for need in $("$TC/bin/llvm-readelf" -d "$so" | sed -nE 's/.*\(NEEDED\).*\[(.*)\]/\1/p'); do
    if [ -e "$LIBS/$need" ] || [[ " $SYSTEM_LIBS " == *" $need "* ]]; then continue; fi
    echo "❌ $(basename "$so") needs $need, which is neither bundled nor an Android system library"; missing=1
  done
done
[ $missing -eq 0 ] || exit 1
echo "native libraries:"; ls -la "$LIBS"

# APK.
# Maven Central / Google Maven occasionally answer 429 (Too Many Requests) to CI runners: retry the
# build (Gradle keeps what it already downloaded) with a growing pause before giving up.
for attempt in 1 2 3 4; do
  if (cd "$CI/../apk" && ROR_ASSETS_DIR="$WORK/assets" ROR_JNILIBS_DIR="$WORK/jniLibs" \
        ROR_ABI="$ANDROID_ABI" ROR_VERSION_CODE="${GITHUB_RUN_NUMBER:-1}" ROR_VERSION_NAME="$STAMP" \
        gradle --no-daemon --stacktrace assembleDebug > "$WORK/gradle-$attempt.log" 2>&1); then
    tail -5 "$WORK/gradle-$attempt.log"; break
  fi
  echo "=== Gradle attempt $attempt failed:"; { grep -E 'FAILURE|What went wrong|Could not|error:|status code' "$WORK/gradle-$attempt.log" || true; } | head -15
  if [ "$attempt" = 4 ] || ! grep -qE 'status code (429|5[0-9][0-9])|Connection reset|timed out|Could not (GET|HEAD|resolve)' "$WORK/gradle-$attempt.log"; then
    tail -60 "$WORK/gradle-$attempt.log"; exit 1   # not a network hiccup, or out of retries
  fi
  sleep $(( attempt * 45 ))
done
cp "$CI/../apk/app/build/outputs/apk/debug/app-debug.apk" "$OUT/RigsOfRods-debug.apk"
echo "APK: $OUT/RigsOfRods-debug.apk ($(du -h "$OUT/RigsOfRods-debug.apk" | cut -f1))"
