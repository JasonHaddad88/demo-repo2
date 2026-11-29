#!/usr/bin/env bash
# Print a Conan 2 host profile for Android ($ROR_ABI, default arm64-v8a) using the given NDK.
# Usage: make-conan-profile.sh <ndk-path> > android.profile
set -euo pipefail
source "$(dirname "$0")/abi.sh"
NDK="${1:?usage: $0 <ndk-path>}"
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
VER="$("$CLANG" --version | sed -nE 's/.*clang version ([0-9]+).*/\1/p' | head -1)"
cat <<PROFILE
[settings]
os=Android
os.api_level=${ANDROID_API:-29}
arch=${CONAN_ARCH}
compiler=clang
compiler.version=${VER}
compiler.libcxx=c++_shared
compiler.cppstd=gnu17
build_type=Release
[options]
ogre3d*:resourcemanager_strict=off
[conf]
tools.android:ndk_path=${NDK}
tools.cmake.cmaketoolchain:generator=Ninja
PROFILE
