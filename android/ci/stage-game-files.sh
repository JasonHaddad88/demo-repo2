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

# OGRE 1.11 rejects the legacy syntax of RoR's OgreCore fonts (overlay/debug text): rewrite in place
# in the RoR checkout before zipping (idempotent).
python3 "$(dirname "$0")/fix-fontdefs.py" "$ROR"/resources/OgreCore/*.fontdef
zip_subdirs "$ROR/resources" "$OUT/resources"

# Android-port additions to RoR's user-folder skeleton (copied into .rigsofrods/ when missing), e.g.
# the input map for the port's virtual gamepad.
PORT_RES="$(cd "$(dirname "$0")/../resources" && pwd)"
(cd "$PORT_RES/skeleton" && find . -type f | LC_ALL=C sort | zip -q -X -@ "$OUT/resources/skeleton.zip")
unzip -l "$OUT/resources/skeleton.zip" | grep -q ' config/Android_gamepad.map$' || { echo "port skeleton files not added" >&2; exit 1; }

# MyGUI 3.4.0's Ogre platform loads its shaders as MyGUI_VP.<lang> / MyGUI_FP.<lang>; RoR ships them as
# MyGUI_Ogre_*.<lang> (and its GLSL ES fragment shader declares '#version 300 es' but uses
# gl_FragColor). Add MyGUI 3.4.0's own GLSL ES pair (MIT) to mygui.zip. MYGUI_SRC: MyGUI3.4.0 checkout.
if [ -n "${MYGUI_SRC:-}" ]; then
  (cd "$MYGUI_SRC/Media/MyGUI_Media" && zip -q -X "$OUT/resources/mygui.zip" MyGUI_VP.glsles MyGUI_FP.glsles)
  unzip -l "$OUT/resources/mygui.zip" | grep -q ' MyGUI_FP.glsles$' || { echo "MyGUI shaders not added" >&2; exit 1; }
else
  echo "warning: MYGUI_SRC not set; mygui.zip has no MyGUI_VP/FP.glsles (GUI will fail on GLES)" >&2
fi

# OpenGL ES 2 has no fixed-function pipeline; RoR on Android (patch 0009) has OGRE's RTShader System
# generate shaders for fixed-function materials. Its GLSL library (also used for GLSL ES) goes into
# rtshader.zip, which patch 0009 loads. OGRE_SRC: OGRE v1.11.6 checkout (Samples/Media/RTShaderLib/GLSL, Samples/Media/materials/programs/GLSLES).
if [ -n "${OGRE_SRC:-}" ]; then
  (cd "$OGRE_SRC/Samples/Media/RTShaderLib/GLSL" && zip -q -X "$OUT/resources/rtshader.zip" ./*.glsl)
  unzip -l "$OUT/resources/rtshader.zip" | grep -q ' FFPLib_Transform.glsl$' || { echo "RTSS library not added" >&2; exit 1; }
  # Compositor quad programs RoR's OgreCore/StdQuad_vp.program declares for GLSL ES but doesn't ship.
  (cd "$OGRE_SRC/Samples/Media/materials/programs/GLSLES" && zip -q -X "$OUT/resources/OgreCore.zip" \
    StdQuad_Tex2_vp.glsles StdQuad_Tex2a_vp.glsles StdQuad_Tex3_vp.glsles StdQuad_Tex4_vp.glsles)
  unzip -l "$OUT/resources/OgreCore.zip" | grep -q ' StdQuad_Tex4_vp.glsles$' || { echo "StdQuad programs not added" >&2; exit 1; }
else
  echo "warning: OGRE_SRC not set; rtshader.zip has no RTSS GLSL library (fixed-function materials fail on GLES)" >&2
fi
cp -r "$ROR/resources/managed_materials" "$OUT/resources/managed_materials"

mkdir -p "$OUT/languages"
cp -r "$ROR/resources/fonts/." "$OUT/languages/"
(cd "$ROR/languages" && find . -name '*.mo' -exec cp --parents {} "$OUT/languages/" \;)

zip_subdirs "$CONTENT" "$OUT/content"

cp "$CACERT" "$OUT/cacert.pem"

echo "staged game files in $OUT:"
du -sh "$OUT"/* | sed "s|$OUT/||"
echo "total: $(du -sh "$OUT" | cut -f1), $(find "$OUT" -type f | wc -l) files"
