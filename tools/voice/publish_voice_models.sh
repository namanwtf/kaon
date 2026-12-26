#!/usr/bin/env bash
# The owner's step for "More accurate voice" (docs/VOICE.md): puts the optional larger speech model pinned by the catalog
# compiled into the app (app/voicemodels.tsv) on the Kaon release it names (voice-models-N), the only place the app reads it.
#
# Without --run it only prepares: it downloads each pinned file from Hugging Face at the pinned commit (below), checks its size
# and SHA-256 against the catalog, writes the licence and the release notes next to it in DIR, and prints the command that
# would create the release. Nothing is uploaded and nothing on GitHub changes.
#
# With --run (the repository owner, signed in with gh, on their own computer) it creates the release: a pre-release that is
# never "latest", so the update check (GitHub's /releases/latest) never sees it. It refuses when the release exists already.
# Afterwards it downloads every file back from github.com and checks it against the pins.
#
# Usage: tools/voice/publish_voice_models.sh [--dest DIR] [--run | --extras-only]
#   --extras-only writes only the release notes and the licence into DIR, from this checkout.
#   DIR defaults to build/voice-models-release (about 190 MB).
#
# The "Publish downloads" workflow (kind: voice) runs it without --run, in a job whose token cannot write, and creates the
# release in a second job that checks every prepared file again (tools/downloads/downloads.py verify) before uploading it.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
catalog="$root/app/voicemodels.tsv"
repo="${KAON_REPO:-namanwtf/kaon}"
tag="$(python3 -I "$root/tools/downloads/downloads.py" tag voice)"
dest="$root/build/voice-models-release"
run=0
extras_only=0
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    --extras-only) extras_only=1; shift ;;
    -h|--help) sed -n '2,18p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it

# name|Hugging Face repository|commit: where each pinned file is taken from (the SHA-256 in the catalog decides what is kept)
sources=(
  "ggml-small-q5_1.bin|ggerganov/whisper.cpp|5359861c739e955e79d9a303bcbc70fb988958b1"
)

extras() {
  cat > "$dest/LICENSE-whisper.txt" <<'EOT'
The speech model of this release, ggml-small-q5_1.bin, is OpenAI's Whisper "small" model (multilingual), converted to the ggml
format and 5-bit quantised by the whisper.cpp project (https://github.com/ggml-org/whisper.cpp), taken unchanged from
https://huggingface.co/ggerganov/whisper.cpp. Both are under the MIT licence:

  Whisper: Copyright (c) 2022 OpenAI
  whisper.cpp: Copyright (c) 2023-2026 The ggml authors

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files
(the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify,
merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES
OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
EOT
  {
    echo "The optional **More accurate voice** download of Kaon's voice typing (Settings, Voice typing): the multilingual Whisper"
    echo "small speech model for whisper.cpp, 5-bit quantised. Kaon downloads it only when you tap for it, checks it against the"
    echo "SHA-256 built into the app, and keeps it on the phone; speech is turned into text on the phone and never sent anywhere."
    echo
    echo "| file | SHA-256 | bytes |"
    echo "| --- | --- | --- |"
    python3 -I "$root/tools/downloads/downloads.py" pins voice | awk -F'\t' '{ printf "| %s | `%s` | %s |\n", $1, $2, $3 }'
    echo
    echo "Taken unchanged from https://huggingface.co/ggerganov/whisper.cpp at commit 5359861c739e955e79d9a303bcbc70fb988958b1."
    echo "MIT licence: LICENSE-whisper.txt."
  } > "$dest/notes.md"
}

if [ "$extras_only" = 1 ]; then
  extras
  echo "Wrote notes.md and LICENSE-whisper.txt in $dest"
  exit 0
fi

names=()
while IFS=$'\t' read -r name sha size; do
  src=""
  for entry in "${sources[@]}"; do
    IFS='|' read -r n hf commit <<< "$entry"
    [ "$n" = "$name" ] && src="https://huggingface.co/$hf/resolve/$commit/$name"
  done
  [ -n "$src" ] || { echo "error: no source for $name in this script" >&2; exit 1; }
  if [ ! -f "$dest/$name" ] || [ "$(sha256sum "$dest/$name" | cut -d' ' -f1)" != "$sha" ]; then
    echo "Downloading $name from $src"
    curl --fail --location --silent --show-error --proto '=https' --proto-redir '=https' --tlsv1.2 --retry 3 \
      --connect-timeout 30 --max-time 1800 --max-filesize $((size + 1)) --output "$dest/$name.part" "$src"
    mv "$dest/$name.part" "$dest/$name"
  fi
  got="$(sha256sum "$dest/$name" | cut -d' ' -f1)	$(stat -c %s "$dest/$name")"
  [ "$got" = "$sha	$size" ] || { rm -f "$dest/$name"; echo "error: $name is not the pinned file ($got, pinned $sha $size)" >&2; exit 1; }
  names+=("$name")
done < <(python3 -I "$root/tools/downloads/downloads.py" pins voice)
extras
python3 -I "$root/tools/downloads/downloads.py" verify voice "$dest"

cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "More accurate voice (speech model)" --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")LICENSE-whisper.txt ${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" LICENSE-whisper.txt "${names[@]}")

echo "Checking the published files against the pins, the way the phone downloads them"
python3 -I "$root/tools/downloads/downloads.py" verify-release voice
echo "Published https://github.com/$repo/releases/tag/$tag"
