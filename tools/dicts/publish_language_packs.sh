#!/usr/bin/env bash
# The owner's step for the language packs (docs/MULTILANGUAGE.md, "Language packs"): puts the files of the catalog compiled into
# the app (app/src/main/assets/langpacks.tsv) on Kaon's release language-packs-1, the only place the app downloads them from.
#
# Without --run it only prepares: it checks the catalog against the files in app/src/main/assets/ (the ones the dictionary
# tools build and CI checks), writes each file gzip compressed (reproducibly) into DIR with the dictionaries' and the emoji
# data's notices and the release notes, checks every compressed file against its pin, and prints the command that would create
# the release. Nothing is uploaded and nothing on GitHub changes.
#
# With --run (the repository owner, signed in with gh, or the "Publish downloads" workflow) it creates the release: a
# pre-release that is never "latest", so the update check (GitHub's /releases/latest) never sees it, the same as
# translate-models-1. It refuses when the release exists already. Afterwards it downloads every file back from github.com the
# way the phone does and checks it against the pins.
#
# Usage: tools/dicts/publish_language_packs.sh [--dest DIR] [--run]
#   DIR defaults to build/language-packs-release (about 5 MB).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
catalog="$root/app/src/main/assets/langpacks.tsv"
repo="${KAON_REPO:-namanwtf/kaon}"
tag="language-packs-1"
dest="$root/build/language-packs-release"
run=0
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it

python3 -I "$root/tools/dicts/language_packs.py" --check
python3 -I "$root/tools/dicts/language_packs.py" --stage "$dest"

# every file once (Croatian, Bosnian and Serbian in Latin letters list the same dictionary)
mapfile -t names < <(python3 -I "$root/tools/dicts/language_packs.py" --names | awk '!seen[$0]++')
for n in "${names[@]}"; do
  want="$(awk -F'\t' -v n="$n" '!/^#/ && $4 == n { print $5 "\t" $6; exit }' "$catalog")"
  got="$(sha256sum "$dest/$n" | cut -d' ' -f1)	$(stat -c %s "$dest/$n")"
  [ "$want" = "$got" ] || { echo "error: $n is not the pinned file ($got, pinned $want)" >&2; exit 1; }
done
extra=(NOTICE-dictionaries.txt NOTICE-emoji.txt)

cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "Language packs" --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")${extra[*]} ${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" "${extra[@]}" "${names[@]}")

echo "Checking the published files against the pins, the way the phone downloads them"
check="$(mktemp -d)"
trap 'rm -rf "$check"' EXIT
for n in "${names[@]}"; do
  curl --fail --location --silent --show-error --proto '=https' --proto-redir '=https' --retry 3 --max-time 300 \
    --output "$check/$n" "https://github.com/$repo/releases/download/$tag/$n"
  want="$(awk -F'\t' -v n="$n" '!/^#/ && $4 == n { print $5; exit }' "$catalog")"
  [ "$(sha256sum "$check/$n" | cut -d' ' -f1)" = "$want" ] || { echo "error: published $n does not match its pin" >&2; exit 1; }
  rm -f "$check/$n"
done
echo "Published https://github.com/$repo/releases/tag/$tag"
