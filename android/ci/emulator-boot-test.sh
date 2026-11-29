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
# Root adbd (emulator images allow it) so the test can read the app's external folder (RoR.log) and
# write its internal one (android-args.txt).
adb root >/dev/null 2>&1 && adb wait-for-device
adb logcat -c

if adb install -r -g "$APK" > "$OUT/install.txt" 2>&1; then
  row "Install" "✅"
else
  row "Install" "❌ $(tail -1 "$OUT/install.txt")"; exit 1
fi

adb shell am start -W -n "$PKG/.RoRActivity" > "$OUT/start.txt" 2>&1
START=$(date +%s); RESULT="still running after ${RUN_SECS}s"; POKED=0
while [ $(( $(date +%s) - START )) -lt "$RUN_SECS" ]; do
  sleep 10
  # Once RoR is in its main loop, exercise the touch and key input paths (they must not crash it).
  if [ "$POKED" = 0 ] && adb logcat -d -s RigsOfRods | grep -q 'startup: main loop'; then
    POKED=1; sleep 5
    SIZE="$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -1)"; W="${SIZE%x*}"; H="${SIZE#*x}"
    adb shell input tap $(( H / 2 )) $(( W / 2 )); adb shell input tap $(( H / 4 )) $(( W / 4 ))
    adb shell input text rigs; adb shell input keyevent 67   # 67 = DEL
    echo "poked touch + keys at $(( $(date +%s) - START ))s (screen ${SIZE:-unknown})"
  fi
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
row "Soft keyboard bridge" "$(grep -oE 'soft keyboard: .*' "$OUT/logcat-ror.txt" | head -1 | sed 's/soft keyboard: //' || true)"
row "Touch + key input poked (in main loop)" "$([ "$POKED" = 1 ] && echo "✅" || echo "–")"
row "RoR.log written" "$([ -s "$OUT/RoR.log" ] && echo "✅ $(wc -l < "$OUT/RoR.log") lines" || echo "❌")"
row "Renderer started (render window created)" "$(has 'Creating render window' "$OUT/RoR.log")"
row "RoR error popup" "$(grep -oE '\[RoR\|ErrorPopupDialog\][^$]*' "$OUT/logcat.txt" | head -1 | cut -c1-160 || true)"
row "Last startup checkpoint" "$(grep -oE 'startup: .*' "$OUT/logcat-ror.txt" | tail -1 | sed 's/startup: //' || true)"
row "Result after ${ELAPSED}s" "$RESULT"
row "Screenshot" "$(du -h "$OUT/screen.png" 2>/dev/null | cut -f1) (artifact emulator-boot)"
CACHED="$(grep -oE "Preparing to add file '[^']+\.(truck|car|boat|airplane|trailer|load|fixed|train|terrn2|skin)'" "$OUT/logcat.txt" | sed "s/Preparing to add file //" | sort -u | tr '\n' ' ')"
row "Mod cache: vehicles/terrains found" "${CACHED:-none}"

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

# ---------------------------------------------------------------------------------------------------
# Phase 2: start straight in the bundled official terrain (RoR command line via android-args.txt), so
# terrain rendering, the simulation and the on-screen controls (on foot) get exercised. Spawning the
# bundled bus here (-truck 95bbUID-agoras.truck -enter) crashed inside the emulator's ARM->x86
# translator (SIGILL in libndk_translation, an unimplemented SIMD instruction), not in RoR itself; a
# vehicle run needs an x86_64 test build (see PORTING.md).
TERRAIN_SECS="${TERRAIN_SECS:-180}"
TERRAIN_ARGS="${TERRAIN_ARGS:--map simple2.terrn2}"
adb shell am force-stop "$PKG"
adb shell "echo '$TERRAIN_ARGS' > /data/data/$PKG/files/android-args.txt && chmod 644 /data/data/$PKG/files/android-args.txt"
adb logcat -c
adb shell am start -W -n "$PKG/.RoRActivity" > "$OUT/start-terrain.txt" 2>&1
START=$(date +%s); RESULT2="still running after ${TERRAIN_SECS}s"; DROVE=0
# Screen in landscape (wm size reports the portrait size); on-screen control centers from
# TouchControls.cpp: GAS (0.915, 0.77), steer left (0.08, 0.81).
SIZE="$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -1)"; LW="${SIZE#*x}"; LH="${SIZE%x*}"
px() { awk -v f="$1" -v n="$2" 'BEGIN { printf "%d", f * n }'; }
while [ $(( $(date +%s) - START )) -lt "$TERRAIN_SECS" ]; do
  sleep 10
  # Drive: once the vehicle has spawned, hold GAS, then GAS + steer left, through the touch controls.
  if [ "$DROVE" = 0 ] && adb logcat -d | grep -q 'Spawning vehicle' && [ $(( $(date +%s) - START )) -ge 60 ]; then
    DROVE=1
    # What is in front right now (the game, an ANR dialog, the soft keyboard)?
    { echo "--- before driving"; adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' ;
      adb shell dumpsys input_method | grep -E 'mInputShown|mShowRequested|mServedView' ; } > "$OUT/focus-before-drive.txt" 2>&1
    adb shell input swipe "$(px 0.915 "$LW")" "$(px 0.77 "$LH")" "$(px 0.915 "$LW")" "$(px 0.77 "$LH")" 8000
    adb shell input swipe "$(px 0.915 "$LW")" "$(px 0.77 "$LH")" "$(px 0.915 "$LW")" "$(px 0.77 "$LH")" 4000 &
    adb shell input swipe "$(px 0.08 "$LW")" "$(px 0.81 "$LH")" "$(px 0.08 "$LW")" "$(px 0.81 "$LH")" 4000; wait
    adb exec-out screencap -p > "$OUT/screen-driving.png" 2>/dev/null || true
    echo "drove (GAS 8 s, GAS + left 4 s) at $(( $(date +%s) - START ))s, screen ${LW}x${LH}"
  fi
  if adb logcat -d | grep -qE 'Fatal signal|FATAL EXCEPTION|Abort message'; then RESULT2="crashed"; break; fi
  if [ -z "$(adb shell pidof "$PKG" | tr -d '\r')" ]; then RESULT2="process exited"; break; fi
  if adb logcat -d -s RigsOfRods | grep -q 'RoR main() returned'; then RESULT2="RoR exited early"; break; fi
done
ELAPSED2=$(( $(date +%s) - START ))
adb exec-out screencap -p > "$OUT/screen-terrain.png" 2>/dev/null || true
adb logcat -d > "$OUT/logcat-terrain.txt"
adb shell "cat $USER_DIR/logs/RoR.log" > "$OUT/RoR-terrain.log" 2>/dev/null || true
adb shell rm -f "/data/data/$PKG/files/android-args.txt"

row "Terrain run: args" "$(grep -oE 'android-args.txt: .*' "$OUT/logcat-terrain.txt" | head -1)"
row "Terrain run: RoR error popup" "$(grep -oE '\[RoR\|ErrorPopupDialog\][^$]*' "$OUT/logcat-terrain.txt" | head -1 | cut -c1-160 || true)"
row "Terrain run: drove with touch controls" "$([ "$DROVE" = 1 ] && echo "✅ (screen-driving.png)" || echo "–")"
row "Terrain run: touch-control key events" "$(grep -c 'touch control: key' "$OUT/logcat-terrain.txt") ($(grep -oE 'touch control: key 0x[0-9a-f]+ down' "$OUT/logcat-terrain.txt" | sort | uniq -c | tr -s ' ' | tr '\n' ',' | sed 's/,$//'))"
row "Terrain run: max vehicle speed logged" "$(grep -oE 'driving: speed [0-9.]+ m/s' "$OUT/logcat-terrain.txt" | awk '{ if ($3 > m) m = $3 } END { printf "%s m/s", (m == "" ? "none" : m) }')"
row "Terrain run: result after ${ELAPSED2}s" "$RESULT2"
row "Terrain run: screenshot" "$(du -h "$OUT/screen-terrain.png" 2>/dev/null | cut -f1) (artifact emulator-boot)"
echo "================ terrain run: terrain/actor log lines ================"
grep -iE 'terrain|terrn|actor|spawn|ErrorPopupDialog|Exception' "$OUT/logcat-terrain.txt" | grep -E ' (OGRE|RigsOfRods) ' | tail -60
echo "================ terrain run: driving (touch keys, speed) ================"
grep -E 'touch control: key|touch controls: mode|touch controls mode|touch: finger|driving: speed|soft keyboard: (show|hide)' "$OUT/logcat-terrain.txt" | sed -E 's/^.*(touch control|driving)/\1/' | head -40
echo "================ terrain run: window focus / keyboard at drive time ================"
cat "$OUT/focus-before-drive.txt" 2>/dev/null | tr -d '\r' | cut -c1-200
echo "--- ANR / input dispatch / keyboard lines"
grep -E 'ANR|not responding|InputDispatcher|AndroidIME|onActivate|soft keyboard|showSoftInput|Input channel' "$OUT/logcat-terrain.txt" | cut -c1-220 | tail -25
echo "================ terrain run: shader preprocessor / compiler messages ================"
# OGRE's GLSL preprocessor reports "line N: <error>"; compiler logs follow "compile log" / "error:".
grep -E ' OGRE    : (line [0-9]+:|.*([Cc]ompile log|GLSL|ERROR:|error:))' "$OUT/logcat-terrain.txt" | sort | uniq -c | sort -rn | head -30
echo "--- first 'GLSL preprocess debug' dump (OGRE patch in build-ogre.sh)"
grep -n -m1 'GLSL preprocess debug' "$OUT/logcat-terrain.txt" | cut -d: -f1 | while read -r n; do
  sed -n "${n},$(( n + 70 ))p" "$OUT/logcat-terrain.txt" | grep -E ' OGRE ' | cut -c1-260
done
echo "--- context of the first preprocess failure"
grep -n -m1 'Failed to preprocess shader' "$OUT/logcat-terrain.txt" | cut -d: -f1 | while read -r n; do
  sed -n "$(( n > 12 ? n - 12 : 1 )),${n}p" "$OUT/logcat-terrain.txt" | grep -E ' OGRE ' | cut -c1-300
done
echo "================ terrain run: crash ================"
grep -E -A40 'Fatal signal|FATAL EXCEPTION|Abort message|\*\*\* \*\*\* \*\*\*' "$OUT/logcat-terrain.txt" | head -120
T="$(adb shell 'ls -t /data/tombstones/ 2>/dev/null | head -1' | tr -d '\r')"
[ "$RESULT2" = crashed ] && [ -n "$T" ] && adb shell "cat /data/tombstones/$T" | head -150

[ "$RESULT" = "still running after ${RUN_SECS}s" ] && [ "$RESULT2" = "still running after ${TERRAIN_SECS}s" ]
