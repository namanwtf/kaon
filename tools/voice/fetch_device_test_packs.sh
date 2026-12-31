#!/usr/bin/env bash
# The files of "Voice packs" for the emulator test (VoicePackOnDeviceTest, docs/VOICE.md): the x86_64 speech engine, TinyASR's
# voice detector, the session's voice detector and the packs named on the command line, each checked against the pin the app
# has for it (the catalog app/src/main/assets/voice/speechpacks.tsv, through tools/downloads/downloads.py; the session's
# detector against tools/voice/models.sha256), into build/tinyasr-device/. Fails when a file cannot be fetched or is not the
# pinned file: the test is never skipped for want of them.
#
# Where each file comes from, in this order:
#   - the Kaon release the catalog names (speech-packs-N), the place the phone downloads from, once it is published;
#   - until then: the engine from build/tinyasr (tools/voice/build_tinyasr.sh --check x86_64 built it and compared it with the
#     pin), TinyASR's files from its repository at the commit the release is made from (as tools/voice/publish_speech_packs.sh
#     takes them), and the session's detector from voice-models-1 (published).
#
# Usage: tools/voice/fetch_device_test_packs.sh PACK...   (e.g. en-es-it-pt hi-mr-ur)
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
repo="${KAON_REPO:-namanwtf/kaon}"
tinyasr_commit="c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
[ $# -gt 0 ] || { sed -n '2,15p' "$0"; exit 2; }
tag="$(python3 -I "$root/tools/downloads/downloads.py" tag speech)"
out="$root/build/tinyasr-device"
mkdir -p "$out"

fetch() { # url dest max-bytes: true when fetched
  curl --fail --location --silent --show-error --proto '=https' --proto-redir '=https' --tlsv1.2 --retry 3 \
    --connect-timeout 30 --max-time 1800 --max-filesize "$3" --output "$2.part" "$1" && mv "$2.part" "$2"
}

check() { # name sha size
  local got
  got="$(sha256sum "$out/$1" | cut -d' ' -f1)	$(stat -c %s "$out/$1")"
  [ "$got" = "$2	$3" ] || { rm -f "$out/$1"; echo "error: $1 is not the pinned file ($got, pinned $2 $3)" >&2; exit 1; }
}

wanted=(libkaontinyasr-x86_64.so silero_vad.onnx.gz)
for p in "$@"; do wanted+=("$p.tzf.gz"); done
pins="$(python3 -I "$root/tools/downloads/downloads.py" pins speech)"
for name in "${wanted[@]}"; do
  line="$(printf '%s\n' "$pins" | awk -F'\t' -v n="$name" '$1 == n')"
  [ -n "$line" ] || { echo "error: the catalog pins no $name" >&2; exit 1; }
  sha="$(cut -f2 <<< "$line")"
  size="$(cut -f3 <<< "$line")"
  if [ -f "$out/$name" ] && [ "$(sha256sum "$out/$name" | cut -d' ' -f1)" = "$sha" ]; then check "$name" "$sha" "$size"; continue; fi
  if fetch "https://github.com/$repo/releases/download/$tag/$name" "$out/$name" $((size + 1)) 2>/dev/null; then
    echo "$name: from the release $tag"
  else
    rm -f "$out/$name.part"
    case "$name" in
      libkaontinyasr-*.so)
        [ -f "$root/build/tinyasr/$name" ] || { echo "error: $tag is not published and build/tinyasr/$name is not built (tools/voice/build_tinyasr.sh --check x86_64)" >&2; exit 1; }
        cp "$root/build/tinyasr/$name" "$out/$name"
        echo "$name: built from source ($tag is not published yet)" ;;
      *)
        fetch "https://raw.githubusercontent.com/dkaraush/tinyasr/$tinyasr_commit/models/$name" "$out/$name" $((size + 1)) \
          || { echo "error: $name could not be fetched" >&2; exit 1; }
        echo "$name: from TinyASR at $tinyasr_commit ($tag is not published yet)" ;;
    esac
  fi
  check "$name" "$sha" "$size"
done

# the session's voice detector: the speech model's own file, published on voice-models-1
vad="ggml-silero-v6.2.0.bin"
vad_sha="$(awk -v n="$vad" '!/^#/ && $2 == n { print $1 }' "$root/tools/voice/models.sha256")"
if ! { [ -f "$out/$vad" ] && [ "$(sha256sum "$out/$vad" | cut -d' ' -f1)" = "$vad_sha" ]; }; then
  fetch "https://github.com/$repo/releases/download/voice-models-1/$vad" "$out/$vad" $((4 << 20)) || { echo "error: $vad could not be fetched" >&2; exit 1; }
fi
check "$vad" "$vad_sha" 885098
echo "$vad: from voice-models-1"
ls -l "$out"
