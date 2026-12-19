#!/usr/bin/env bash
# Run a command; if it fails only because a dependency download was refused or rate limited
# (HTTP 429 and similar from the package mirrors, including Robolectric's own jar fetcher), wait and run it again: up to four runs,
# 1, 2 and 4 minutes apart (a mirror's rate limit lasts minutes; the 30 and 60 s waits used before were often not enough).
# Any other failure (a failing test, a compile error) is returned at once.
set -uo pipefail
[ "$#" -gt 0 ] || { echo "usage: $0 command [args...]" >&2; exit 2; }
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3 4; do
  "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  [ "$status" -eq 0 ] && exit 0
  if grep -qE "Received status code (429|502|503|504) from server|Too Many Requests|MavenArtifactFetcher" "$log" && [ "$attempt" -lt 4 ]; then
    wait_s=$((60 << (attempt - 1)))
    echo "::warning::dependency download failed (attempt $attempt of 4); retrying in $wait_s s"
    sleep "$wait_s"
    continue
  fi
  exit "$status"
done
