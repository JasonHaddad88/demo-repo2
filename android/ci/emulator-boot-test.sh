#!/usr/bin/env bash
# Boot the Rigs of Rods APK in an Android emulator and report how far it gets.
# Runs inside reactivecircus/android-emulator-runner (adb is connected to the emulator).
# Usage: emulator-boot-test.sh <apk> [out-dir] [seconds-to-run]
set -uo pipefail
APK="${1:?apk}"; OUT="${2:-emulator-out}"; RUN_SECS="${3:-300}"
PKG=local.ror.android
USER_DIR="/sdcard/Android/data/$PKG/files/.rigsofrods"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
mkdir -p "$OUT"

row() { echo "| $1 | $2 |" >> "$SUMMARY"; echo "$1: $2"; }
{ echo "### 📱 Emulator boot test"; echo; echo "| Check | Result |"; echo "|---|---|"; } >> "$SUMMARY"

row "Emulator ABIs" "$(adb shell getprop ro.product.cpu.abilist | tr -d '\r')"
adb logcat -c

if adb install -r -g "$APK" > "$OUT/install.txt" 2>&1; then
  row "Install" "✅"
else
  row "Install" "❌ $(tail -1 "$OUT/install.txt")"; exit 1
fi

adb shell am start -W -n "$PKG/android.app.NativeActivity" > "$OUT/start.txt" 2>&1
START=$(date +%s); RESULT="still running after ${RUN_SECS}s"
while [ $(( $(date +%s) - START )) -lt "$RUN_SECS" ]; do
  sleep 10
  if adb logcat -d | grep -qE 'Fatal signal|FATAL EXCEPTION|Abort message'; then RESULT="crashed"; break; fi
  if [ -z "$(adb shell pidof "$PKG" | tr -d '\r')" ]; then RESULT="process exited"; break; fi
  # RoR returning from main() means it gave up (error popup) even if the process lingers.
  if adb logcat -d -s RigsOfRods | grep -q 'RoR main() returned'; then RESULT="RoR exited early"; break; fi
done
ELAPSED=$(( $(date +%s) - START ))

adb exec-out screencap -p > "$OUT/screen.png" 2>/dev/null || true
adb logcat -d > "$OUT/logcat.txt"
adb logcat -d -s RigsOfRods > "$OUT/logcat-ror.txt"
adb shell "cat $USER_DIR/logs/RoR.log" > "$OUT/RoR.log" 2>/dev/null || true
adb shell run-as "$PKG" ls -R files/game > "$OUT/game-files.txt" 2>&1 || true

has() { grep -qF "$1" "$2" 2>/dev/null && echo "✅" || echo "❌"; }
row "Glue: window ready" "$(has 'window ready' "$OUT/logcat-ror.txt")"
row "Glue: game files extracted" "$(has 'game files extracted' "$OUT/logcat-ror.txt")"
row "RoR.log written" "$([ -s "$OUT/RoR.log" ] && echo "✅ $(wc -l < "$OUT/RoR.log") lines" || echo "❌")"
row "Renderer started (render window created)" "$(has 'Creating render window' "$OUT/RoR.log")"
row "RoR error popup" "$(grep -oE '\[RoR\|ErrorPopupDialog\][^$]*' "$OUT/logcat.txt" | head -1 | cut -c1-160 || true)"
row "Last startup checkpoint" "$(grep -oE 'startup: .*' "$OUT/logcat-ror.txt" | tail -1 | sed 's/startup: //' || true)"
row "Result after ${ELAPSED}s" "$RESULT"
row "Screenshot" "$(du -h "$OUT/screen.png" 2>/dev/null | cut -f1) (artifact emulator-boot)"

{
  echo; echo "<details><summary>RigsOfRods logcat</summary>"; echo; echo '```'; tail -40 "$OUT/logcat-ror.txt"; echo '```'; echo "</details>"
  echo; echo "<details><summary>RoR.log (last 40 lines)</summary>"; echo; echo '```'; tail -40 "$OUT/RoR.log" 2>/dev/null; echo '```'; echo "</details>"
  echo; echo "<details><summary>crash lines</summary>"; echo; echo '```'
  grep -E -A25 'Fatal signal|FATAL EXCEPTION|Abort message|\*\*\* \*\*\* \*\*\*' "$OUT/logcat.txt" | head -80; echo '```'; echo "</details>"
} >> "$SUMMARY"

# Also print the diagnostics to the job log (readable without downloading the artifact).
echo "================ RigsOfRods logcat ================"; tail -60 "$OUT/logcat-ror.txt"
echo "================ RoR errors / exceptions ================"
grep -E 'ErrorPopupDialog|Exception|ERROR|Error' "$OUT/logcat.txt" | grep -E ' (OGRE|RigsOfRods) ' | tail -30
echo "================ RoR.log (tail) ================"; tail -60 "$OUT/RoR.log" 2>/dev/null
echo "================ crash ================"
grep -E -A40 'Fatal signal|FATAL EXCEPTION|Abort message|\*\*\* \*\*\* \*\*\*' "$OUT/logcat.txt" | head -120
echo "================ tombstone (adb root) ================"
if adb root >/dev/null 2>&1; then
  adb wait-for-device
  T="$(adb shell 'ls -t /data/tombstones/ 2>/dev/null | head -1' | tr -d '\r')"
  [ -n "$T" ] && adb shell "cat /data/tombstones/$T" > "$OUT/tombstone.txt" 2>/dev/null && head -150 "$OUT/tombstone.txt"
fi
echo "================ app log lines (pid) ================"
PID_LINES="$(grep -E 'local\.ror\.android|RigsOfRods|OGRE|libRoR' "$OUT/logcat.txt" | tail -60)"; echo "$PID_LINES"

[ "$RESULT" = "still running after ${RUN_SECS}s" ]
