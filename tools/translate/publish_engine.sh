#!/usr/bin/env bash
# The owner's step for the translation engine (docs/TRANSLATE.md, "The engine is a download"): puts libkaontranslate.so of each
# ABI, exactly the files pinned in the app (translate/src/main/resources/io/github/namanwtf/kaon/translate/engine.tsv), on
# Kaon's release translate-engine-1, the only place the app downloads the engine from.
#
# Without --run it only prepares: it builds the engine from the pinned sources (tools/translate/build_engine.sh --check, which
# fails unless the build is byte for byte the pinned file), copies each library into DIR under its release name with the
# engine's licence notice (app/src/main/assets/translate/NOTICE.txt) and the release notes (how it was built), and prints the
# command that would create the release. Nothing is uploaded and nothing on GitHub changes. Needs the sources
# (tools/translate/checkout_engine.sh), NDK 28.0.13004108 and CMake 3.22.1 of the Android SDK.
#
# With --run (the repository owner, signed in with gh, or the "Publish downloads" workflow) it creates the release: a
# pre-release that is never "latest", so the update check (GitHub's /releases/latest) never sees it. It refuses when the
# release exists already. Afterwards it downloads every file back from github.com the way the phone does and checks it
# against the pins.
#
# Usage: tools/translate/publish_engine.sh [--dest DIR] [--run] [-j N]
#   DIR defaults to build/translate-engine-release (about 16 MB).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
pins="$root/translate/src/main/resources/io/github/namanwtf/kaon/translate/engine.tsv"
repo="${KAON_REPO:-namanwtf/kaon}"
tag="translate-engine-1"
dest="$root/build/translate-engine-release"
run=0
jobs=()
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    -j) jobs=(-j "$2"); shift 2 ;;
    -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it

mapfile -t abis < <(awk -F'\t' '!/^#/ && NF == 4 { print $1 }' "$pins")
[ ${#abis[@]} -gt 0 ] || { echo "error: no engine pinned in $pins" >&2; exit 1; }
"$root/tools/translate/build_engine.sh" --check "${jobs[@]}" "${abis[@]}"

mkdir -p "$dest"
names=()
while IFS=$'\t' read -r abi name sha bytes; do
  case "$abi" in \#*|"") continue ;; esac
  cp "$root/build/translate-engine/$abi/libkaontranslate.so" "$dest/$name"
  [ "$(sha256sum "$dest/$name" | cut -d' ' -f1)" = "$sha" ] && [ "$(stat -c %s "$dest/$name")" = "$bytes" ] || {
    echo "error: $name is not the pinned file" >&2; exit 1; }
  names+=("$name")
done < "$pins"
cp "$root/app/src/main/assets/translate/NOTICE.txt" "$dest/NOTICE-engine.txt"
translations="$(git -C "$root" ls-tree HEAD third_party/translations | awk '{print $3}')"
pcre2="$(git -C "$root" ls-tree HEAD third_party/pcre2 | awk '{print $3}')"
{
  echo "The offline translation engine of Kaon's keyboard: libkaontranslate.so per ABI. Not an app release: the keyboard downloads"
  echo "the file of its ABI only when the user downloads a first translation language in Settings, Translation (after a"
  echo "confirmation that names it), keeps it only if its SHA-256 is the one compiled into the app"
  echo "(translate/src/main/resources/io/github/namanwtf/kaon/translate/engine.tsv), and checks that again before loading it."
  echo
  echo "Built by Kaon from Mozilla's Bergamot translator (mozilla/translations, MPL-2.0) and PCRE2, unchanged, with"
  echo "tools/translate/build_engine.sh: NDK 28.0.13004108, CMake 3.22.1, Android API 28, -O3, static C++ runtime, 16 KB pages,"
  echo "stripped. mozilla/translations at $translations, PCRE2 at $pcre2 (the submodule commits of Kaon's"
  echo "commit $(git -C "$root" rev-parse HEAD)). The build is reproducible: CI rebuilds it and compares it with the pins."
  echo "Licences: NOTICE-engine.txt."
  echo
  echo "| ABI | File | SHA-256 | Bytes |"
  echo "| --- | --- | --- | --- |"
  awk -F'\t' '!/^#/ && NF == 4 { printf "| %s | `%s` | `%s` | %s |\n", $1, $2, $3, $4 }' "$pins"
} > "$dest/notes.md"

echo
echo "Ready in $dest: ${names[*]}, plus NOTICE-engine.txt and notes.md."
cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "Translation engine" --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")NOTICE-engine.txt ${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" NOTICE-engine.txt "${names[@]}")

echo "Checking the published files against the pins, the way the phone downloads them"
check="$(mktemp -d)"
trap 'rm -rf "$check"' EXIT
while IFS=$'\t' read -r abi name sha _; do
  case "$abi" in \#*|"") continue ;; esac
  curl --fail --location --silent --show-error --proto '=https' --proto-redir '=https' --retry 3 --max-time 300 \
    --output "$check/$name" "https://github.com/$repo/releases/download/$tag/$name"
  [ "$(sha256sum "$check/$name" | cut -d' ' -f1)" = "$sha" ] || { echo "error: published $name does not match its pin" >&2; exit 1; }
  rm -f "$check/$name"
done < "$pins"
echo "Published https://github.com/$repo/releases/tag/$tag"
