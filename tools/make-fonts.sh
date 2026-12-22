#!/bin/sh
# Re-creates the static Manrope weights in assets/fonts from the variable font (needs: pip install fonttools).
set -eu
cd "$(dirname "$0")/.."
curl -sSL -o /tmp/Manrope-VF.ttf "https://github.com/google/fonts/raw/main/ofl/manrope/Manrope%5Bwght%5D.ttf"
for w in 200:ExtraLight 300:Light 500:Medium; do
  fonttools varLib.instancer /tmp/Manrope-VF.ttf wght="${w%%:*}" --update-name-table -o "assets/fonts/Manrope-${w##*:}.ttf"
done
