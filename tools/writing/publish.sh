#!/usr/bin/env bash
# The owner's step for writing help (docs/WRITING_HELP.md): puts the model and libkaonwriting.so of each ABI, exactly the files
# pinned in the app (writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv), on the Kaon release writing.tsv
# names on its release line (writing-help-N), the only place the app downloads them from.
#
# Without --run it only prepares: it builds the engine from the pinned sources (tools/writing/build_engine.sh --check, which
# fails unless the build is byte for byte the pinned file), fetches each model from its repository on Hugging Face at the
# pinned revision (model_source below) and checks it against its pin, copies everything into DIR under its release name with the licences
# (LICENSE-model.txt: the models' Apache-2.0 licence; NOTICE-engine.txt: llama.cpp's MIT licence, the text the app shows) and
# the release notes, and prints the command that would create the release. Nothing is uploaded and nothing on GitHub changes.
# Needs the sources (tools/writing/checkout_engine.sh), NDK 28.0.13004108 and CMake 3.22.1 of the Android SDK, and about 360 MB.
#
# With --run (the repository owner, signed in with gh, on their own computer) it creates the release: a pre-release that is
# never "latest", so the update check never sees it. It refuses when the release exists already. Afterwards it downloads every
# file back from github.com the way the phone does and checks it against the pins.
#
# Usage: tools/writing/publish.sh [--dest DIR] [--run | --extras-only] [-j N]
#   --extras-only writes only the release notes and the licences into DIR, from this checkout (nothing is built or fetched).
#   DIR defaults to build/writing-help-release.
#
# The "Publish downloads" workflow (kind: writing) runs it without --run, in a job whose token cannot write, and creates the
# release in a second job that checks every prepared file again (tools/downloads/downloads.py verify) before uploading it.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
pins="$root/writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv"
repo="${KAON_REPO:-namanwtf/kaon}"
tag="$(python3 -I "$root/tools/downloads/downloads.py" tag writing)"
# each model's GGUF repository and the revision its pin was taken from (writing.tsv's header says the same): "repo revision"
model_source() {
  case "$1" in
    granite-4.0-350m) echo "ibm-granite/granite-4.0-350m-GGUF e9eb7109c8415b16669bb0a2207c151babc4d18a" ;;
    smollm2-135m) echo "bartowski/SmolLM2-135M-Instruct-GGUF 09816acd5d99df7be770d85ea30822623dab342c" ;;
    *) echo "error: no source for the model $1" >&2; return 1 ;;
  esac
}
dest="$root/build/writing-help-release"
run=0
extras_only=0
jobs=()
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    --extras-only) extras_only=1; shift ;;
    -j) jobs=(-j "$2"); shift 2 ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it

# the licences and the release notes: written from this checkout only
extras() {
  cp "$root/tools/writing/LICENSE-model.txt" "$dest/LICENSE-model.txt"
  cp "$root/app/src/main/assets/writing/NOTICE.txt" "$dest/NOTICE-engine.txt"
  llama="$(git -C "$root" ls-tree HEAD third_party/llama.cpp | awk '{print $3}')"
  {
    echo "Writing help for Kaon's keyboard: the model and the engine that run it, on the phone. Not an app release: the keyboard"
    echo "downloads the model and the engine of its ABI only when the user taps Download in Settings, Writing help (after a"
    echo "confirmation that names both), keeps each file only if its SHA-256 is the one compiled into the app"
    echo "(writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv), and checks the engine again before loading it."
    echo
    echo "The models (Apache-2.0, LICENSE-model.txt), unchanged, each at the revision its pin was taken from:"
    awk -F'\t' '!/^#/ && $1 == "model" { print $2 }' "$pins" | while read -r id; do
      read -r r v < <(model_source "$id")
      echo "- $id: https://huggingface.co/$r at revision $v."
    done
    echo "The engine is llama.cpp (MIT, NOTICE-engine.txt), built by Kaon with tools/writing/build_engine.sh: NDK 28.0.13004108,"
    echo "CMake 3.22.1, Android API 28, -O3, ARMv8.2 with dot product on arm64, 16 KB pages, stripped; llama.cpp at $llama"
    echo "(the submodule commit of Kaon's commit $(git -C "$root" rev-parse HEAD)). The build is reproducible: CI rebuilds it and"
    echo "compares it with the pins."
    echo
    echo "| Kind | ABI or model | File | SHA-256 | Bytes |"
    echo "| --- | --- | --- | --- | --- |"
    awk -F'\t' '!/^#/ && NF == 5 { printf "| %s | %s | `%s` | `%s` | %s |\n", $1, $2, $3, $4, $5 }' "$pins"
  } > "$dest/notes.md"
}

if [ "$extras_only" = 1 ]; then
  extras
  echo "Wrote notes.md, LICENSE-model.txt and NOTICE-engine.txt in $dest"
  exit 0
fi

mapfile -t abis < <(awk -F'\t' '!/^#/ && $1 == "engine" { print $2 }' "$pins")
[ ${#abis[@]} -gt 0 ] || { echo "error: no engine pinned in $pins" >&2; exit 1; }
"$root/tools/writing/build_engine.sh" --check "${jobs[@]}" "${abis[@]}"

names=()
while IFS=$'\t' read -r kind what name sha bytes; do
  case "$kind" in
    engine) src="$root/build/writing-engine/$what/libkaonwriting.so"; cp "$src" "$dest/$name" ;;
    model)
      if [ ! -f "$dest/$name" ] || [ "$(sha256sum "$dest/$name" | cut -d' ' -f1)" != "$sha" ]; then
        read -r model_repo model_rev < <(model_source "$what")
        curl -fL --retry 3 --proto '=https' -o "$dest/$name.part" "https://huggingface.co/$model_repo/resolve/$model_rev/$name"
        mv "$dest/$name.part" "$dest/$name"
      fi ;;
    *) continue ;;
  esac
  [ "$(sha256sum "$dest/$name" | cut -d' ' -f1)" = "$sha" ] && [ "$(stat -c %s "$dest/$name")" = "$bytes" ] || {
    echo "error: $name is not the pinned file" >&2; exit 1; }
  names+=("$name")
done < "$pins"
extras

echo
echo "Ready in $dest: ${names[*]}, plus LICENSE-model.txt, NOTICE-engine.txt and notes.md."
cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "Writing help" --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")LICENSE-model.txt NOTICE-engine.txt ${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" LICENSE-model.txt NOTICE-engine.txt "${names[@]}")

echo "Checking the published files against the pins, the way the phone downloads them"
python3 -I "$root/tools/downloads/downloads.py" verify-release writing
echo "Published https://github.com/$repo/releases/tag/$tag"
