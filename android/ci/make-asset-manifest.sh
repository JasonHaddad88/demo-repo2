#!/usr/bin/env bash
# Write the game-file manifest the Android glue extracts from (format: android/app-glue/AssetManifest.h).
# Usage: make-asset-manifest.sh <game-dir> <version-stamp> > ror-manifest.txt
# <game-dir> is what gets packaged as the APK's assets/game/ folder.
set -euo pipefail
DIR="${1:?game dir}"; VERSION="${2:?version stamp}"
echo "# Rigs of Rods game files packaged in assets/game/ (generated; do not edit)"
echo "version $VERSION"
(cd "$DIR" && find . -type f ! -name '.*' -print | sed 's|^\./||' | LC_ALL=C sort)
