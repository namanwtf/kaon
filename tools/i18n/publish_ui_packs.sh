#!/usr/bin/env bash
# The owner's step for "Kaon in <language>" (docs/TRANSLATIONS.md): puts the tables of Kaon's texts pinned by the catalog
# compiled into the app (app/src/main/assets/uipacks.tsv) on the Kaon release it names (ui-translations-N), the only place
# the app reads them.
#
# Without --run it only prepares: it checks the translations and the catalog against the committed packs
# (tools/i18n/packs/), copies each into DIR with the release notes, checks every file against its pin, and prints the command
# that would create the release. Nothing is uploaded and nothing on GitHub changes.
#
# With --run (the repository owner, signed in with gh, on their own computer) it creates the release: a pre-release that is
# never "latest", so the update check (GitHub's /releases/latest) never sees it. It refuses when the release exists already.
# Afterwards it downloads every file back from github.com and checks it against the pins.
#
# Usage: tools/i18n/publish_ui_packs.sh [--dest DIR] [--run | --extras-only]
#   --extras-only writes only the release notes into DIR, from this checkout.
#   DIR defaults to build/ui-translations-release.
#
# The "Publish downloads" workflow (kind: ui) runs it without --run, in a job whose token cannot write, and creates the
# release in a second job that checks every prepared file again (tools/downloads/downloads.py verify) before uploading it.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
catalog="$root/app/src/main/assets/uipacks.tsv"
repo="${KAON_REPO:-namanwtf/kaon}"
tag="$(python3 -I "$root/tools/downloads/downloads.py" tag ui)"
dest="$root/build/ui-translations-release"
run=0
extras_only=0
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    --extras-only) extras_only=1; shift ;;
    -h|--help) sed -n '2,19p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it
if [ "$extras_only" = 1 ]; then
  python3 -I "$root/tools/i18n/translations.py" extras "$dest"
  echo "Wrote notes.md in $dest"
  exit 0
fi

python3 -I "$root/tools/i18n/translations.py" check
python3 -I "$root/tools/i18n/translations.py" stage "$dest"

mapfile -t names < <(python3 -I "$root/tools/i18n/translations.py" names)
for n in "${names[@]}"; do
  want="$(awk -F'\t' -v n="$n" '!/^#/ && $4 == n { print $5 "\t" $6; exit }' "$catalog")"
  got="$(sha256sum "$dest/$n" | cut -d' ' -f1)	$(stat -c %s "$dest/$n")"
  [ "$want" = "$got" ] || { echo "error: $n is not the pinned file ($got, pinned $want)" >&2; exit 1; }
done

cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "Kaon in your language (translations)" --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" "${names[@]}")

echo "Checking the published files against the pins, the way the phone downloads them"
python3 -I "$root/tools/downloads/downloads.py" verify-release ui
echo "Published https://github.com/$repo/releases/tag/$tag"
