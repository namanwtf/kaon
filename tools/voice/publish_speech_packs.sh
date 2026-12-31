#!/usr/bin/env bash
# The owner's step for "Voice packs" (docs/VOICE.md): puts the files pinned by the catalog compiled into the app
# (app/src/main/assets/voice/speechpacks.tsv) on the Kaon release it names (speech-packs-N), the only place the app reads them:
#   - the speech engine of each ABI, libkaontinyasr-<abi>.so, built from source by tools/voice/build_tinyasr.sh (which must
#     give exactly the pinned bytes; it fails otherwise);
#   - TinyASR's voice detector and the language packs the catalog names, taken unchanged from TinyASR's repository
#     (github.com/dkaraush/tinyasr, the commit below), gzip compressed as it publishes them.
#
# Without --run it only prepares: it builds and downloads each pinned file, checks its size and SHA-256 against the catalog,
# writes the licence and the release notes next to them in DIR, and prints the command that would create the release. Nothing
# is uploaded and nothing on GitHub changes.
#
# With --run (the repository owner, signed in with gh, on their own computer) it creates the release: a pre-release that is
# never "latest", so the update check (GitHub's /releases/latest) never sees it. It refuses when the release exists already.
# Afterwards it downloads every file back from github.com and checks it against the pins.
#
# Usage: tools/voice/publish_speech_packs.sh [--dest DIR] [--run | --extras-only]
#   --extras-only writes only the release notes and the licence into DIR, from this checkout.
#   DIR defaults to build/speech-packs-release.
#
# The "Publish downloads" workflow (kind: speech) runs it without --run, in a job whose token cannot write, and creates the
# release in a second job that checks every prepared file again (tools/downloads/downloads.py verify) before uploading it.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
repo="${KAON_REPO:-namanwtf/kaon}"
tag="$(python3 -I "$root/tools/downloads/downloads.py" tag speech)"
tinyasr_commit="c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
dest="$root/build/speech-packs-release"
run=0
extras_only=0
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    --extras-only) extras_only=1; shift ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it

extras() {
  {
    echo "The voice packs of this release are TinyASR (https://github.com/dkaraush/tinyasr, commit $tinyasr_commit): its language"
    echo "packs (*.tzf.gz) and its voice detector (silero_vad.onnx.gz) taken unchanged from its models/ folder, and Kaon's speech"
    echo "engine (libkaontinyasr-<abi>.so), TinyASR's library built from that commit's sources with Kaon's JNI glue"
    echo "(voiceengine/src/tinyasr/kaon_tinyasr_jni.c in Kaon's repository) by tools/voice/build_tinyasr.sh. TinyASR, including"
    echo "its model files, is under the Apache License 2.0, below. Its models were trained primarily on YODAS v3 (ESPnet,"
    echo "CC BY 3.0, https://huggingface.co/datasets/espnet/yodas3). Its voice detection uses Silero VAD"
    echo "(https://github.com/snakers4/silero-vad, MIT licence, Copyright (c) 2020-present Silero Team)."
    echo
    cat "$root/tools/voice/LICENSE-tinyasr-apache-2.0.txt"
  } > "$dest/LICENSE-tinyasr.txt"
  {
    echo "The **Voice packs** of Kaon's voice typing (Settings, Voice typing): TinyASR's language packs, its voice detector, and"
    echo "Kaon's speech engine for each ABI. Kaon downloads a pack only when you tap for it, checks every file against the SHA-256"
    echo "built into the app, and keeps it on the phone; speech is turned into text on the phone and never sent anywhere."
    echo
    echo "| file | SHA-256 | bytes |"
    echo "| --- | --- | --- |"
    python3 -I "$root/tools/downloads/downloads.py" pins speech | awk -F'\t' '{ printf "| %s | `%s` | %s |\n", $1, $2, $3 }'
    echo
    echo "Apache License 2.0 (TinyASR), MIT (Silero VAD): LICENSE-tinyasr.txt."
  } > "$dest/notes.md"
}

if [ "$extras_only" = 1 ]; then
  extras
  echo "Wrote notes.md and LICENSE-tinyasr.txt in $dest"
  exit 0
fi

# the engines, built from source: build_tinyasr.sh --check fails unless they are the pinned bytes
"$root/tools/voice/build_tinyasr.sh" --check > /dev/null
names=()
while IFS=$'\t' read -r name sha size; do
  case "$name" in
    libkaontinyasr-*.so) cp "$root/build/tinyasr/$name" "$dest/$name" ;;
    *)
      src="https://raw.githubusercontent.com/dkaraush/tinyasr/$tinyasr_commit/models/$name"
      if [ ! -f "$dest/$name" ] || [ "$(sha256sum "$dest/$name" | cut -d' ' -f1)" != "$sha" ]; then
        echo "Downloading $name from $src"
        curl --fail --location --silent --show-error --proto '=https' --proto-redir '=https' --tlsv1.2 --retry 3 \
          --connect-timeout 30 --max-time 1800 --max-filesize $((size + 1)) --output "$dest/$name.part" "$src"
        mv "$dest/$name.part" "$dest/$name"
      fi
      ;;
  esac
  got="$(sha256sum "$dest/$name" | cut -d' ' -f1)	$(stat -c %s "$dest/$name")"
  [ "$got" = "$sha	$size" ] || { rm -f "$dest/$name"; echo "error: $name is not the pinned file ($got, pinned $sha $size)" >&2; exit 1; }
  names+=("$name")
done < <(python3 -I "$root/tools/downloads/downloads.py" pins speech)
extras
python3 -I "$root/tools/downloads/downloads.py" verify speech "$dest"

cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "Voice packs (TinyASR)" --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")LICENSE-tinyasr.txt ${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" LICENSE-tinyasr.txt "${names[@]}")

echo "Checking the published files against the pins, the way the phone downloads them"
python3 -I "$root/tools/downloads/downloads.py" verify-release speech
echo "Published https://github.com/$repo/releases/tag/$tag"
