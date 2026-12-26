#!/usr/bin/env bash
# Fetches the English to Hindi model (about 14 MB; and others named, such as en-ja ja-en) for the real-model tests of :translateengine (BergamotEngineTest) into
# build/translate-test-models/, laid out as the app keeps it: unpacked, each file with its pin note. Every file is checked
# against the SHA-256 of the catalog compiled into the app (translate/src/main/resources/.../models.tsv).
#
# Source: Kaon's own release the catalog names (translate-models-N) on github.com when it exists, else Mozilla's model registry on
# storage.googleapis.com (the same bytes: the catalog's pins decide). Exits 0 with a message and without files when neither
# can be reached, so that the test is skipped rather than failed where the network is blocked.
#
# Usage: tools/translate/fetch_test_model.sh [direction ...]     (default: en-hi)
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
catalog="$root/translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv"
out="$root/build/translate-test-models"
release="https://github.com/namanwtf/kaon/releases/download/$(awk -F'\t' '$1 == "release" { print $2 }' "$catalog")"
mozilla="https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data"
directions=("$@")
[ ${#directions[@]} -eq 0 ] && directions=(en-hi)

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

for d in "${directions[@]}"; do
  rows="$(awk -F'\t' -v d="$d" '!/^#/ && $1 == d' "$catalog")"
  [ -n "$rows" ] || { echo "error: $d is not in the catalog" >&2; exit 2; }
  mkdir -p "$out/$d"
  while IFS=$'\t' read -r _ _ _ name sha _ _; do
    source="$(awk -F'\t' -v n="$name" '!/^#/ && $1 == n { print $2 }' "$root/tools/translate/sources.tsv")"
    local_name="${name%.gz}"
    if [ -f "$out/$d/$local_name" ] && [ "$(cat "$out/$d/$local_name.sha256" 2>/dev/null)" = "$sha" ]; then continue; fi
    got=""
    for url in "$release/$name" "$mozilla/$source"; do
      if curl -fsSL --retry 2 --max-time 300 --max-filesize 67108864 -o "$tmp/$name" "$url" 2>/dev/null; then
        if [ "$(sha256sum "$tmp/$name" | cut -d' ' -f1)" = "$sha" ]; then got="$url"; break; fi
        echo "warning: $url is not the pinned file, ignored" >&2
      fi
    done
    if [ -z "$got" ]; then
      echo "no network for the test model ($name): the real-model test will be skipped" >&2
      rm -rf "$out/$d"
      exit 0
    fi
    gunzip -c "$tmp/$name" > "$out/$d/$local_name.tmp"
    mv "$out/$d/$local_name.tmp" "$out/$d/$local_name"
    printf '%s' "$sha" > "$out/$d/$local_name.sha256"
    echo "$d: $local_name from $got"
  done <<< "$rows"
done
