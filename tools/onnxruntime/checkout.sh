#!/usr/bin/env bash
# Checks out the sources of ONNX Runtime that tools/onnxruntime/build.sh builds: microsoft/onnxruntime at the commit of its tag
# v1.23.0 (MIT), shallow, into build/onnxruntime-src, nothing else. Its dependencies (Abseil, Protocol Buffers, ONNX, Eigen,
# ...) are fetched by its own build, each from the URL and SHA-1 its cmake/deps.txt pins. Not a submodule: about 900 MB that
# only this build needs. Usage: tools/onnxruntime/checkout.sh
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
url="https://github.com/microsoft/onnxruntime"
tag="v1.23.0"
commit="be835efc56aca19b8e810538ec93c8e150e0fc61"
src="$root/build/onnxruntime-src"

if [ -d "$src/.git" ] && [ "$(git -C "$src" rev-parse HEAD 2>/dev/null)" = "$commit" ] \
    && [ -z "$(git -C "$src" status --porcelain --untracked-files=normal)" ]; then
  echo "onnxruntime $tag at ${commit:0:12} (already checked out, unchanged)"
  exit 0
fi
rm -rf "$src"
mkdir -p "$src"
git -C "$src" init -q
# the commit id ONNX Runtime's build writes into its build information (git log --format=%h): always 7 hex digits, however many
# objects the clone has
git -C "$src" config core.abbrev 7
git -C "$src" fetch -q --depth 1 "$url" "$commit"
git -C "$src" -c advice.detachedHead=false checkout -q FETCH_HEAD
[ "$(git -C "$src" rev-parse HEAD)" = "$commit" ] || { echo "error: $url did not give commit $commit" >&2; exit 1; }
echo "onnxruntime $tag at ${commit:0:12}"
