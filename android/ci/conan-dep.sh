#!/usr/bin/env bash
# Cross-compile one Conan reference for Android and report the result.
# Usage: conan-dep.sh <conan-ref> <host-profile>
set -uo pipefail
REF="${1:?conan ref}"; PROFILE="${2:?host profile}"
LOG="logs/$(echo "$REF" | tr '/@' '__').log"
mkdir -p logs

# Print the recipe's options first: tells us e.g. whether ogre3d can enable GLES2.
conan inspect "$REF" -r conancenter -r rigs-of-rods-deps > "$LOG.inspect" 2>&1 || true

conan install --requires="$REF" -pr:h "$PROFILE" -pr:b default --build=missing \
  -r conancenter -r rigs-of-rods-deps > "$LOG" 2>&1
STATUS=$?

tail -n 60 "$LOG"
{
  if [ $STATUS -eq 0 ]; then echo "### ✅ \`$REF\` builds for Android arm64"
  else echo "### ❌ \`$REF\` failed (exit $STATUS)"; echo '```'; grep -iE 'error|fatal|not supported|invalid' "$LOG" | head -25; echo '```'; fi
  echo '<details><summary>recipe options</summary>'; echo; echo '```'; head -60 "$LOG.inspect"; echo '```'; echo '</details>'
} >> "${GITHUB_STEP_SUMMARY:-/dev/stdout}"
exit $STATUS
