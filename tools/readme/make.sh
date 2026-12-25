#!/bin/sh
# Builds every README picture into docs/images from a folder of screenshots (see README.md here). Usage: tools/readme/make.sh <shots dir>
set -e
here=$(cd "$(dirname "$0")" && pwd)
img="$here/../../docs/images"
python3 -I "$here/crops.py" "$1" "$here/a"
for mode in dark light; do node "$here/shoot.js" "$here/hero.html" "$img/hero-$mode.png" $mode; done
node "$here/badges.js" && mv "$here/badge-download.png" "$here/badge-star.png" "$img/"
node "$here/mark.js" "$img/kaon-mark.png" 112
a="$here/a"
export OUT="$img"
python3 -I "$here/plate.py" flick "WORDS <span>· ON THE KEYS</span>=$a/flick-words.png" "FLICK <span>· IT RISES</span>=$a/flick.png" "TYPED <span>· ONE MOVE</span>=$a/flick-typed.png"
python3 -I "$here/plate.py" swipe "SWIPE <span>· ONE STROKE</span>=$a/swipe-trail.png" "SWIPED <span>· THE WHOLE WORD</span>=$a/swipe-typed.png"
python3 -I "$here/plate.py" talk "VOICE <span>· NO INTERNET, NOTHING SAVED</span>=$a/voice.png"
python3 -I "$here/plate.py" languages "HINDI <span>· IN DEVANAGARI</span>=$a/hindi.png" "HINGLISH <span>· ITS OWN WORDS</span>=$a/hinglish.png"
python3 -I "$here/plate.py" emoji "EMOJI <span>· FOR THE PHRASE</span>=$a/emoji-bar.png" "PANEL <span>· SEARCH, KAOMOJI</span>=$a/emoji-panel.png"
python3 -I "$here/plate.py" learn "CLIPBOARD <span>· IF YOU WANT IT</span>=$a/clipboard.png" "LEARNED <span>· YOURS TO SEE</span>=$a/learned.png"
python3 -I "$here/plate.py" yours "THEMES <span>· 24 OF THEM</span>=$a/theme.png" "PREVIEW <span>· THE REAL KEYS</span>=$a/appearance.png"
python3 -I "$here/plate.py" split "FOLDABLES <span>· SPLIT UNDER YOUR THUMBS</span>=$a/split.png"
python3 -I "$here/webp.py" "$img"
