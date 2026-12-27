#!/usr/bin/env bash
# The owner's step for translation (docs/TRANSLATE.md, "Where the models come from"): puts the files of the catalog compiled
# into the app (translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv) on the Kaon release that catalog
# names on its release line (translate-models-N), the only place the app downloads them from.
#
# Without --run it only prepares: it downloads every file of the catalog from Mozilla's model registry (the path in
# tools/translate/sources.tsv; files already in DIR with the right SHA-256 are kept), checks each against its pin and size, writes
# the release notes and Mozilla's licence next to them, and prints the command that would create the release. Nothing is
# uploaded and nothing on GitHub changes.
#
# With --run (the repository owner, signed in with gh) it creates the release: a pre-release that is never "latest", so the
# update check (GitHub's /releases/latest) never sees it, the same as voice-models-1. It refuses when the release exists
# already. Afterwards it downloads every file back from github.com the way the phone does and checks it against the pins.
#
# Usage: tools/translate/publish_models.sh [--dest DIR] [--run | --extras-only]
#   --extras-only writes only the release notes and Mozilla's licence into DIR, from this checkout (the publish job's way of
#   never taking them from the prepared files).
#   DIR defaults to build/translate-release (about 2.1 GB: 48 languages since translate-models-2).
#
# The "Publish downloads" workflow runs it without --run, in a job whose token cannot write, and creates the release in a
# second job that checks every prepared file again (tools/downloads/downloads.py verify) before uploading it.
#
# Licence: Mozilla's Firefox Translations models are under the Mozilla Public License 2.0, which allows passing them on
# unchanged; the release carries the licence text and says where each file comes from.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
catalog="$root/translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv"
sources="$root/tools/translate/sources.tsv"
source_of() { awk -F'\t' -v n="$1" '!/^#/ && $1 == n { print $2 }' "$sources"; }
mozilla="https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data"
repo="namanwtf/kaon"
tag="$(python3 -I "$root/tools/downloads/downloads.py" tag models)"
dest="$root/build/translate-release"
run=0
extras_only=0
# Mozilla's licence at the commit this repository pins, and its SHA-256 (the release carries exactly this text)
translations="$(git -C "$root" ls-tree HEAD third_party/translations | awk '{print $3}')"
license_sha=1f256ecad192880510e84ad60474eab7589218784b9a50bc7ceee34c2b91f1d5
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    --extras-only) extras_only=1; shift ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

python3 -I "$root/tools/translate/make_catalog.py" --check
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it

fetch() { # url output
  curl --fail --location --silent --show-error --proto '=https' --proto-redir '=https' --retry 2 --max-time 600 \
    --max-filesize 67108864 --output "$2" "$1"
}

# the release notes and Mozilla's licence: written from this checkout only (the catalog and the pinned licence text)
extras() {
  if [ -f "$root/third_party/translations/LICENSE" ]; then
    cp "$root/third_party/translations/LICENSE" "$dest/LICENSE-models.txt"
  else
    fetch "https://raw.githubusercontent.com/mozilla/translations/$translations/LICENSE" "$dest/LICENSE-models.txt"
  fi
  [ "$(sha256sum "$dest/LICENSE-models.txt" | cut -d' ' -f1)" = "$license_sha" ] || {
    rm -f "$dest/LICENSE-models.txt"; echo "error: Mozilla's licence is not the pinned text" >&2; exit 1; }
  {
    echo "Translation models for Kaon's offline translation. Not an app release: the keyboard downloads the files of one language"
    echo "only when the user taps Download for it in Settings, Translation, and keeps a file only if its SHA-256 is the one compiled"
    echo "into the app (translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv)."
    echo
    echo "The files are Mozilla's Firefox Translations models, unchanged, from Mozilla's model registry"
    echo "($mozilla/db/models.json), under the Mozilla Public License 2.0 (LICENSE-models.txt)."
    echo
    echo "| Direction | Model | File | SHA-256 | Source |"
    echo "| --- | --- | --- | --- | --- |"
    awk -F'\t' 'NR == FNR { if (!/^#/) src[$1] = $2; next } !/^#/ && NF == 7 { printf "| %s | %s | `%s` | `%s` | `%s` |\n", $1, $2, $4, $5, src[$4] }' "$sources" "$catalog"
  } > "$dest/notes.md"
}

if [ "$extras_only" = 1 ]; then
  extras
  echo "Wrote notes.md and LICENSE-models.txt in $dest"
  exit 0
fi

names=()
total=0
while IFS=$'\t' read -r direction arch kind name sha bytes unpacked; do
  case "$direction" in \#*|""|release|fallback) continue ;; esac
  names+=("$name")
  total=$((total + bytes))
  f="$dest/$name"
  if [ -f "$f" ] && [ "$(sha256sum "$f" | cut -d' ' -f1)" = "$sha" ]; then continue; fi
  source="$(source_of "$name")"
  [ -n "$source" ] || { echo "error: $name is not in $sources" >&2; exit 1; }
  echo "fetching $name ($direction, $arch, $kind, $bytes bytes)"
  fetch "$mozilla/$source" "$f.part"
  got="$(sha256sum "$f.part" | cut -d' ' -f1)"
  size="$(stat -c %s "$f.part")"
  if [ "$got" != "$sha" ] || [ "$size" != "$bytes" ]; then
    rm -f "$f.part"
    echo "error: $name from Mozilla is not the pinned file (sha256 $got, $size bytes); rebuild the catalog with make_catalog.py" >&2
    exit 1
  fi
  # the app checks the size of the unpacked file too (ModelStore): check it here as well
  out="$(gunzip -c "$f.part" | wc -c)"
  if [ "$out" != "$unpacked" ]; then
    rm -f "$f.part"
    echo "error: $name unpacks to $out bytes, the catalog says $unpacked" >&2
    exit 1
  fi
  mv "$f.part" "$f"
done < "$catalog"

extras

echo
echo "Ready in $dest: ${#names[@]} model files, $((total / 1048576)) MB, plus LICENSE-models.txt and notes.md."
cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "Translation models"
  --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")LICENSE-models.txt ${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" LICENSE-models.txt "${names[@]}")

echo "Checking the published files against the pins, the way the phone downloads them"
python3 -I "$root/tools/downloads/downloads.py" verify-release models
echo "Published https://github.com/$repo/releases/tag/$tag"
