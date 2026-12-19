#!/usr/bin/env bash
# Run a command; if it fails only because a dependency download was refused or rate limited (HTTP 429 and similar from the
# package mirrors, including Robolectric's own jar fetcher), wait and run it again: up to four runs, 1, 2 and 4 minutes apart
# (a mirror's rate limit lasts minutes; the 30 and 60 s waits used before were often not enough).
# "Only because a download failed" is read from Gradle's failure summary ("* What went wrong:"): it names a refused download,
# or it says tests failed and every failed test failed in Robolectric's jar fetcher. A download error logged anywhere else
# (a warning, a test that failed for its own reason next to one that could not fetch) is no reason to run again.
# Any other failure (a failing test, a compile error) is returned at once.
set -uo pipefail
[ "$#" -gt 0 ] || { echo "usage: $0 command [args...]" >&2; exit 2; }
log="$(mktemp)"
trap 'rm -f "$log"' EXIT

# exit 0 when the failure in the log $1 is a download failure only (see above)
download_failure_only() {
  local summary
  summary="$(awk '/^\* What went wrong:/ { on = 1; text = ""; next } /^\* Try:/ { on = 0 } on { text = text $0 "\n" } END { printf "%s", text }' "$1")"
  [ -n "$summary" ] || return 1
  if grep -qE "Received status code (429|502|503|504) from server|Too Many Requests|Could not (resolve|download|GET|HEAD) " <<<"$summary"; then
    return 0
  fi
  grep -q "There were failing tests" <<<"$summary" || return 1
  # each failed test's block (Gradle prints "Class > method FAILED" and the exception under it): all in the fetcher?
  awk '
    / > .* FAILED$/ { if (inblock) { blocks++; if (fetch) fetched++ } inblock = 1; fetch = 0; next }
    inblock && /^[^ \t]/ { blocks++; if (fetch) fetched++; inblock = 0 }
    inblock && /MavenArtifactFetcher/ { fetch = 1 }
    END { if (inblock) { blocks++; if (fetch) fetched++ } exit !(blocks > 0 && blocks == fetched) }
  ' "$1"
}

for attempt in 1 2 3 4; do
  "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  [ "$status" -eq 0 ] && exit 0
  if [ "$attempt" -lt 4 ] && download_failure_only "$log"; then
    wait_s=$((60 << (attempt - 1)))
    echo "::warning::dependency download failed (attempt $attempt of 4); retrying in $wait_s s"
    sleep "$wait_s"
    continue
  fi
  exit "$status"
done
