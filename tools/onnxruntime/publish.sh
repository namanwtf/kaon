#!/usr/bin/env bash
# The owner's step for Kaon's ONNX Runtime (docs/DECISIONS.md, "The APK's size"): puts libonnxruntime.so of each ABI, exactly
# the files pinned in tools/onnxruntime/onnxruntime.tsv, on the release that file names on its release line (onnxruntime-N),
# where the APK's build fetches them from. Not a download of the app: a phone never asks this release.
#
# Without --run it only prepares: it builds the libraries from the pinned sources (tools/onnxruntime/build.sh --check, which
# fails unless each is byte for byte the pinned file), checks that they compute the swipe model's reference outputs
# (tools/onnxruntime/reference_check.sh, arm64-v8a and x86_64), copies each into DIR under its release name with the licence
# notice (tools/onnxruntime/NOTICE.txt) and the release notes (how it was built), and prints the command that would create the
# release. Nothing is uploaded and nothing on GitHub changes. Needs the sources (tools/onnxruntime/checkout.sh), NDK
# 28.0.13004108 and what reference_check.sh needs (qemu-user-static).
#
# With --run (the repository owner, signed in with gh, on their own computer) it creates the release: a pre-release that is
# never "latest", so the update check (GitHub's /releases/latest) never sees it. It refuses when the release exists already.
# Afterwards it downloads every file back from github.com and checks it against the pins.
#
# Usage: tools/onnxruntime/publish.sh [--dest DIR] [--run | --extras-only] [-j N]
#   --extras-only writes only the release notes and the licence notice into DIR, from this checkout (nothing is built).
#   DIR defaults to build/onnxruntime-release (about 30 MB).
#
# The "Publish downloads" workflow (kind onnxruntime) runs it without --run, in a job whose token cannot write, and creates
# the release in a second job that checks every prepared file again (tools/downloads/downloads.py verify) before uploading it.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
pins="$root/tools/onnxruntime/onnxruntime.tsv"
repo="${KAON_REPO:-namanwtf/kaon}"
tag="$(python3 -I "$root/tools/downloads/downloads.py" tag onnxruntime)"
dest="$root/build/onnxruntime-release"
run=0
extras_only=0
jobs=()
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) dest="$2"; shift 2 ;;
    --run) run=1; shift ;;
    --extras-only) extras_only=1; shift ;;
    -j) jobs=(-j "$2"); shift 2 ;;
    -h|--help) sed -n '2,23p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done
mkdir -p "$dest" && dest="$(cd "$dest" && pwd)"  # absolute: the upload runs from inside it

# the licence notice and the release notes: written from this checkout only (the notice, the pins, the commit)
extras() {
  cp "$root/tools/onnxruntime/NOTICE.txt" "$dest/NOTICE-onnxruntime.txt"
  {
    echo "ONNX Runtime 1.23.0 with only the operators of Kaon's swipe model: libonnxruntime.so per ABI. Not an app release and"
    echo "not a download of the app: the build of Kaon's APK fetches these files, checks each against the SHA-256 in"
    echo "tools/onnxruntime/onnxruntime.tsv, and puts it in the APK in place of the library of Maven Central's"
    echo "onnxruntime-android 1.23.0 (whose Java API and JNI library the app keeps). 7.6 to 11.3 MB smaller per ABI."
    echo
    echo "Built by Kaon from microsoft/onnxruntime v1.23.0 (MIT), unchanged, with tools/onnxruntime/build.sh: ONNX Runtime's"
    echo "build script with the operators of tools/onnxruntime/ops.config, the NNAPI execution provider, link time optimisation,"
    echo "NDK 28.0.13004108, Android API 26, CMake 3.31.6, Ninja 1.11.1.4, relocations packed, 16 KB pages, stripped. Kaon's"
    echo "commit $(git -C "$root" rev-parse HEAD). The build is reproducible: CI builds it again and compares it with the pins;"
    echo "anyone can (docs/DECISIONS.md, \"The APK's size\"). Its outputs on the swipe model are those of the full runtime"
    echo "(tools/onnxruntime/reference_check.sh). Licences: NOTICE-onnxruntime.txt."
    echo
    echo "| ABI | File | SHA-256 | Bytes |"
    echo "| --- | --- | --- | --- |"
    awk -F'\t' '!/^#/ && NF == 4 { printf "| %s | `%s` | `%s` | %s |\n", $1, $2, $3, $4 }' "$pins"
  } > "$dest/notes.md"
}

if [ "$extras_only" = 1 ]; then
  extras
  echo "Wrote notes.md and NOTICE-onnxruntime.txt in $dest"
  exit 0
fi

mapfile -t abis < <(awk -F'\t' '!/^#/ && NF == 4 { print $1 }' "$pins")
[ ${#abis[@]} -gt 0 ] || { echo "error: no library pinned in $pins" >&2; exit 1; }
"$root/tools/onnxruntime/build.sh" --check "${jobs[@]}" "${abis[@]}"
"$root/tools/onnxruntime/reference_check.sh" arm64-v8a x86_64

names=()
while IFS=$'\t' read -r abi name sha bytes; do
  case "$abi" in \#*|""|release) continue ;; esac
  cp "$root/build/onnxruntime/$abi/libonnxruntime.so" "$dest/$name"
  [ "$(sha256sum "$dest/$name" | cut -d' ' -f1)" = "$sha" ] && [ "$(stat -c %s "$dest/$name")" = "$bytes" ] || {
    echo "error: $name is not the pinned file" >&2; exit 1; }
  names+=("$name")
done < "$pins"
extras

echo
echo "Ready in $dest: ${names[*]}, plus NOTICE-onnxruntime.txt and notes.md."
cmd=(gh release create "$tag" --repo "$repo" --prerelease --latest=false --title "ONNX Runtime for swipe typing" --notes-file "$dest/notes.md")
echo "The release would be created with:"
echo "  (cd $dest && $(printf '%q ' "${cmd[@]}")NOTICE-onnxruntime.txt ${names[*]})"

if [ "$run" != 1 ]; then
  echo "Nothing was uploaded. Run again with --run to create the release (the repository owner's decision)."
  exit 0
fi

if gh api "repos/$repo/releases/tags/$tag" > /dev/null 2>&1; then
  echo "error: the release $tag exists already; this script does not change it" >&2
  exit 1
fi
(cd "$dest" && "${cmd[@]}" NOTICE-onnxruntime.txt "${names[@]}")

echo "Checking the published files against the pins"
python3 -I "$root/tools/downloads/downloads.py" verify-release onnxruntime
echo "Published https://github.com/$repo/releases/tag/$tag"
