#!/usr/bin/env bash
# Print the path of an NDK r27 install on the runner, installing it if missing.
# r27 is pinned on purpose: NDK 30's libc++ (LLVM 19+) removed the generic std::char_traits<T>
# that OGRE 1.11's UTFString needs, and dropped transitive <cstdlib> includes that OpenAL Soft's
# bundled fmt relies on.
set -euo pipefail
WANT="${NDK_VERSION:-27.2.12479018}"
SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
if [ ! -d "$SDK/ndk/$WANT" ]; then
  HAVE="$(ls -d "$SDK"/ndk/27.* 2>/dev/null | sort -V | tail -1 || true)"
  if [ -n "$HAVE" ]; then echo "$HAVE"; exit 0; fi
  yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --install "ndk;$WANT" >&2
fi
echo "$SDK/ndk/$WANT"
