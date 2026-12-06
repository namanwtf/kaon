#!/usr/bin/env bash
# Downloads the speech models for the Kaon Voice add-on into voice/src/main/assets/models/ and verifies
# them against tools/voice/models.sha256. The model binaries are never committed to the repository.
#
# Usage: tools/voice/fetch_models.sh [--require-pinned] [--dest DIR]
#
#   --require-pinned   fail if any model's pin is still UNPINNED, or its commit UNRESOLVED (used for release builds)
#   --dest DIR         where to put the files (default: voice/src/main/assets/models)
#
# Trust on first use: while a pin is the literal UNPINNED the script cannot verify the download. It prints the
# computed SHA-256 prominently (and appends it to the GitHub job summary when running in CI) so that the first
# CI run reveals the value to commit into tools/voice/models.sha256. After that, different bytes fail the build.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
pins="$root/tools/voice/models.sha256"
dest="$root/voice/src/main/assets/models"
require_pinned=0

while [ $# -gt 0 ]; do
  case "$1" in
    --require-pinned) require_pinned=1 ;;
    --dest) dest="$2"; shift ;;
    -h|--help) sed -n '2,14p' "$0"; exit 0 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
  shift
done

# name|Hugging Face repository|commit|minimum plausible size in bytes (catches an HTML error page saved as a model)|maximum size
# curl may download. The commit pins the revision of the repository the file is taken from (a branch name such as "main" can
# move); the SHA-256 pin in models.sha256 still decides whether the bytes are accepted. A commit that is the literal UNRESOLVED
# is looked up once from the repository's main branch (Hugging Face names it in the x-repo-commit header) and printed, like an
# UNPINNED hash; --require-pinned refuses it.
models=(
  "ggml-base-q5_1.bin|ggerganov/whisper.cpp|5359861c739e955e79d9a303bcbc70fb988958b1|50000000|200000000"
  "ggml-silero-v6.2.0.bin|ggml-org/whisper-vad|9ffd54a1e1ee413ddf265af9913beaf518d1639b|500000|20000000"
)

pin_for() {
  awk -v n="$1" '{ sub(/#.*/, "") } NF >= 2 && $2 == n { print $1; exit }' "$pins"
}

mkdir -p "$dest"
unpinned=()
unpinned_lines=()

unresolved=()

for entry in "${models[@]}"; do
  IFS='|' read -r name repo commit min max <<< "$entry"
  if [ "$commit" = "UNRESOLVED" ]; then
    commit="$(curl --silent --show-error --head --location --proto '=https' --proto-redir '=https' --tlsv1.2 --connect-timeout 30 --max-time 60 \
      "https://huggingface.co/$repo/resolve/main/$name" | tr -d '\r' | awk 'tolower($1) == "x-repo-commit:" { print $2 }' | head -1)"
    if ! [[ "$commit" =~ ^[0-9a-f]{40}$ ]]; then echo "error: could not look up the commit of $repo (got: '$commit')" >&2; exit 1; fi
    unresolved+=("$name")
    echo "UNRESOLVED COMMIT: $name is taken from $repo at commit $commit; put it in tools/voice/fetch_models.sh" | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}" >&2
  elif ! [[ "$commit" =~ ^[0-9a-f]{40}$ ]]; then
    echo "error: the commit for $name must be 40 lower-case hex digits or UNRESOLVED, got: $commit" >&2; exit 1
  fi
  url="https://huggingface.co/$repo/resolve/$commit/$name"
  pin="$(pin_for "$name")"
  if [ -z "$pin" ]; then echo "error: no pin line for $name in $pins" >&2; exit 1; fi
  if [ "$pin" != "UNPINNED" ] && ! [[ "$pin" =~ ^[0-9a-f]{64}$ ]]; then
    echo "error: the pin for $name must be 64 lower-case hex digits or UNPINNED, got: $pin" >&2; exit 1
  fi

  target="$dest/$name"
  if [ -f "$target" ] && [ "$pin" != "UNPINNED" ] && [ "$(sha256sum "$target" | cut -d' ' -f1)" = "$pin" ]; then
    echo "ok (cached): $name"
    continue
  fi

  tmp="$(mktemp "$dest/.download.XXXXXX")"
  trap 'rm -f "$tmp"' EXIT
  echo "downloading $name"
  # https only, also across redirects (Hugging Face redirects to its CDN); bounded in time and size.
  curl --fail --location --silent --show-error --retry 3 --retry-delay 5 \
       --proto '=https' --proto-redir '=https' --tlsv1.2 \
       --connect-timeout 30 --max-time 900 --max-filesize "$max" \
       --output "$tmp" "$url"

  size="$(stat -c %s "$tmp")"
  if [ "$size" -lt "$min" ]; then
    echo "error: $name is only $size bytes (expected at least $min); not a model file" >&2; exit 1
  fi
  if [ "$size" -gt "$max" ]; then
    echo "error: $name is $size bytes (expected at most $max); refusing it" >&2; exit 1
  fi
  actual="$(sha256sum "$tmp" | cut -d' ' -f1)"

  if [ "$pin" = "UNPINNED" ]; then
    unpinned+=("$name")
    unpinned_lines+=("$actual  $name")
    {
      echo
      echo "================================================================================"
      echo " UNPINNED MODEL: $name"
      echo " computed SHA-256: $actual"
      echo " size: $size bytes"
      echo " To pin it, replace UNPINNED with this value in tools/voice/models.sha256:"
      echo "   $actual  $name"
      echo "================================================================================"
      echo
    } | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}" >&2
  elif [ "$actual" != "$pin" ]; then
    echo "error: $name has SHA-256 $actual but the pinned value is $pin; refusing to use it" >&2
    exit 1
  else
    echo "verified: $name ($actual)"
  fi

  mv -f "$tmp" "$target"
  trap - EXIT
done

if [ "${#unresolved[@]}" -gt 0 ] && [ "$require_pinned" -eq 1 ]; then
  echo "::error title=Pin the voice model revisions::the Hugging Face commit of ${unresolved[*]} is not pinned in tools/voice/fetch_models.sh"
  exit 1
fi

if [ "${#unpinned[@]}" -gt 0 ] && [ "$require_pinned" -eq 1 ]; then
  # One annotation line (GitHub shows it at the top of the run); %0A is a newline inside an annotation.
  msg="Release refused: the model SHA-256 pins in tools/voice/models.sha256 are still UNPINNED. Replace the UNPINNED lines with exactly these (taken from this download; compare them with the Hugging Face file pages first):"
  for l in "${unpinned_lines[@]}"; do msg+="%0A$l"; done
  echo "::error title=Pin the voice model hashes::$msg"
  echo "error: --require-pinned was given but these models are still UNPINNED: ${unpinned[*]}" >&2
  exit 1
fi
