# Sourced by the build scripts: the Android ABI to build for, from $ROR_ABI (default arm64-v8a, the
# ABI the published APK ships). x86_64 is built only for the emulator test, which then runs natively
# instead of through the emulator's ARM translator.
case "${ROR_ABI:-arm64-v8a}" in
  arm64-v8a) ANDROID_ABI=arm64-v8a; CONAN_ARCH=armv8;  NDK_TRIPLE=aarch64-linux-android ;;
  x86_64)    ANDROID_ABI=x86_64;    CONAN_ARCH=x86_64; NDK_TRIPLE=x86_64-linux-android ;;
  *) echo "unsupported ROR_ABI '${ROR_ABI}' (arm64-v8a or x86_64)" >&2; exit 1 ;;
esac
export ANDROID_ABI CONAN_ARCH NDK_TRIPLE
