#!/usr/bin/env bash
# Lay out Rigs of Rods' game files the way RoR's own install does (source/main/CMakeLists.txt:
# recursive_zip_folder + fast_copy + install rules), ready to be packaged as the APK's assets/game/.
#
#   resources/<dir>.zip        one zip per subfolder of resources/ (contents at the zip root)
#   resources/managed_materials/   also copied as a plain folder
#   languages/                 resources/fonts/* plus languages/**/*.mo
#   content/<dir>.zip          one zip per subfolder of the official content repo (GPLv3)
#   cacert.pem                 CA bundle for HTTPS (libcurl on Android has no system CA store)
#
# Usage: stage-game-files.sh <ror-src> <content-src> <cacert.pem> <out-game-dir>
set -euo pipefail
ROR="${1:?ror source}"; CONTENT="${2:?content source}"; CACERT="${3:?cacert.pem}"; OUT="${4:?output dir}"
ROR="$(cd "$ROR" && pwd)"; CONTENT="$(cd "$CONTENT" && pwd)"
mkdir -p "$OUT"; OUT="$(cd "$OUT" && pwd)"

zip_subdirs() {   # <src-dir> <dest-dir>: one deterministic zip per subfolder, contents at the zip root
  local src="$1" dest="$2" d
  mkdir -p "$dest"
  for d in "$src"/*/; do
    d="${d%/}"; local name; name="$(basename "$d")"
    [ "$name" = ".git" ] && continue
    # Include directory entries: OGRE's zip archive lists only directories that have their own entry,
    # and RoR's SetUpConfigSkeleton() fails ("Faulty resource folder") if skeleton.zip lists none.
    (cd "$d" && find . -mindepth 1 \( -type d -o -type f \) ! -path './.git' ! -path './.git/*' \
      | LC_ALL=C sort | zip -q -X -@ "$dest/$name.zip")
  done
}

zip_subdirs "$ROR/resources" "$OUT/resources"
cp -r "$ROR/resources/managed_materials" "$OUT/resources/managed_materials"

mkdir -p "$OUT/languages"
cp -r "$ROR/resources/fonts/." "$OUT/languages/"
(cd "$ROR/languages" && find . -name '*.mo' -exec cp --parents {} "$OUT/languages/" \;)

zip_subdirs "$CONTENT" "$OUT/content"

cp "$CACERT" "$OUT/cacert.pem"

echo "staged game files in $OUT:"
du -sh "$OUT"/* | sed "s|$OUT/||"
echo "total: $(du -sh "$OUT" | cut -f1), $(find "$OUT" -type f | wc -l) files"
