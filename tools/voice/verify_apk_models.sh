#!/usr/bin/env bash
# Checks that the speech models packaged inside Kaon Voice APKs are exactly the pinned ones.
#
# Usage: tools/voice/verify_apk_models.sh [--allow-unpinned] APK...
#
# For every APK: assets/models/<name> must exist and its SHA-256 must equal the pin in tools/voice/models.sha256.
# A pin that is still UNPINNED fails unless --allow-unpinned is given (CI before the first pinning); the computed
# hash is printed either way. Nothing else under assets/models/ may be present except the pin list itself.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
pins="$root/tools/voice/models.sha256"
allow_unpinned=0
if [ "${1:-}" = "--allow-unpinned" ]; then allow_unpinned=1; shift; fi
[ $# -gt 0 ] || { echo "usage: $0 [--allow-unpinned] APK..." >&2; exit 2; }

models=(ggml-base-q5_1.bin ggml-silero-v6.2.0.bin)

pin_for() {
  awk -v n="$1" '{ sub(/#.*/, "") } NF >= 2 && $2 == n { print $1; exit }' "$pins"
}

status=0
for apk in "$@"; do
  listing="$(mktemp)"
  unzip -Z1 "$apk" > "$listing"
  # Anything else under assets/models/ would be an unreviewed model.
  while IFS= read -r entry; do
    name="${entry#assets/models/}"
    known=0
    for m in "${models[@]}" models.sha256 .gitkeep; do [ "$name" = "$m" ] && known=1; done
    if [ "$known" = 0 ]; then echo "error: $apk contains an unexpected file: $entry" >&2; status=1; fi
  done < <(grep '^assets/models/.' "$listing" || true)
  rm -f "$listing"

  for m in "${models[@]}"; do
    pin="$(pin_for "$m")"
    if ! actual="$(unzip -p "$apk" "assets/models/$m" 2> /dev/null | sha256sum | cut -d' ' -f1)" || [ "$actual" = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855" ]; then
      echo "error: $apk has no (or an empty) assets/models/$m" >&2; status=1; continue
    fi
    if [ "$pin" = "UNPINNED" ]; then
      echo "UNPINNED: $apk $m has SHA-256 $actual"
      [ "$allow_unpinned" = 1 ] || { echo "error: the pin for $m is UNPINNED" >&2; status=1; }
    elif [ "$actual" = "$pin" ]; then
      echo "ok: $apk $m $actual"
    else
      echo "error: $apk $m has SHA-256 $actual but the pin is $pin" >&2; status=1
    fi
  done
done
exit "$status"
