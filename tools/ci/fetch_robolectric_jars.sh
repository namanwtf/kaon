#!/usr/bin/env bash
# Puts the Android jars Robolectric needs for one CI job's unit tests into the local Maven repository, where Robolectric looks
# first (~/.m2/repository/org/robolectric/android-all-instrumented/<version>/), so the tests do not download them themselves.
#
# usage: tools/ci/fetch_robolectric_jars.sh <job>      fetch the jars tools/ci/robolectric_jars.tsv lists for <job> (app, voice)
#        tools/ci/fetch_robolectric_jars.sh --unlisted  warn about jars in the repository that the list does not have
#
# A jar already there (restored from the cache) is checked: with the pinned SHA-512 it is kept, otherwise removed. A missing
# one is fetched from Maven Central, one at a time, waiting and trying again when the server refuses (HTTP 429 and the like,
# honouring Retry-After), then from Google's mirror of Maven Central; it is moved into place only once its SHA-512 is the pinned one, so either mirror is as good. Writes complete=true
# or complete=false to $GITHUB_OUTPUT (when set): the cache is saved only when every jar is in place. A jar that could not be
# fetched is a warning, not a failure: Robolectric still tries to fetch it itself when a test needs it.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
list="$here/robolectric_jars.tsv"
repo="${ROBOLECTRIC_LOCAL_REPO:-$HOME/.m2/repository}/org/robolectric/android-all-instrumented"
mirrors=(https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2)

entries() { grep -v -E '^\s*(#|$)' "$list"; }

if [ "${1:-}" = "--unlisted" ]; then
  [ -d "$repo" ] || exit 0
  for d in "$repo"/*/; do
    v="$(basename "$d")"
    entries | cut -f1 | grep -qx "$v" || echo "::warning::Robolectric downloaded android-all-instrumented $v, which tools/ci/robolectric_jars.tsv does not list: add it (version, SHA-512 from Maven Central, job) so CI caches it"
  done
  exit 0
fi

job="${1:?usage: $0 <job> | --unlisted}"
missing=0
while IFS=$'\t' read -r version sha jobs; do
  [[ ",$jobs," == *",$job,"* ]] || continue
  dir="$repo/$version"
  jar="$dir/android-all-instrumented-$version.jar"
  if [ -f "$jar" ]; then
    if [ "$(sha512sum "$jar" | cut -d' ' -f1)" = "$sha" ]; then
      echo "[robolectric] $version: cached, SHA-512 as pinned"
      continue
    fi
    # (restored from the Actions cache, or left by an earlier run): never handed to the tests unless it is the pinned jar
    echo "::warning::Robolectric's android-all-instrumented $version in the local repository is not the pinned jar: removed, fetched again"
    rm -f "$jar" "$jar.sha512"
  fi
  mkdir -p "$dir"
  tmp="$jar.part"
  ok=0
  for mirror in "${mirrors[@]}"; do
    url="$mirror/org/robolectric/android-all-instrumented/$version/android-all-instrumented-$version.jar"
    echo "[robolectric] $version: fetching $url"
    # --retry: transient errors (429 and 5xx included) are tried again, waiting as Retry-After says or doubling from 15 s
    if curl -fsSL --retry 6 --retry-delay 15 --retry-max-time 900 --retry-all-errors -o "$tmp" "$url"; then
      got="$(sha512sum "$tmp" | cut -d' ' -f1)"
      if [ "$got" = "$sha" ]; then ok=1; break; fi
      echo "::warning::$version from $mirror has SHA-512 $got, not the pinned $sha: not used"
    fi
  done
  if [ "$ok" = 1 ]; then
    mv -f "$tmp" "$jar"
    echo "$sha" > "$jar.sha512"
    echo "[robolectric] $version: in place ($(stat -c %s "$jar") bytes)"
  else
    rm -f "$tmp"
    missing=$((missing + 1))
    echo "::warning::could not fetch Robolectric's android-all-instrumented $version: the tests will try to fetch it themselves"
  fi
done < <(entries)
complete=true; [ "$missing" -eq 0 ] || complete=false
[ -n "${GITHUB_OUTPUT:-}" ] && echo "complete=$complete" >> "$GITHUB_OUTPUT"
exit 0
