#!/usr/bin/env bash
# Checks out the whisper.cpp submodule (third_party/whisper.cpp) at the pinned commit with only the parts the
# Kaon Voice build compiles: CMakeLists.txt, cmake/, include/, src/ and ggml/ (without the VirtGPU backend, which
# is never built here). No examples, bindings, test models or scripts end up on disk.
#
# Usage: tools/voice/checkout_whisper.sh
#
# A plain `git submodule update --init --depth 1 third_party/whisper.cpp` works too and builds the same library;
# this script only makes the checkout smaller and keeps unrelated upstream files out of the working tree. The
# sparse-checkout setting lives in the submodule's own git config, so it is per clone: run this script once in every
# fresh clone and in CI.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
sub="third_party/whisper.cpp"
cd "$root"

# Clone the pinned commit (shallow), then narrow the working tree.
git submodule update --init --depth 1 "$sub"

# Non-cone patterns: take these paths, then drop the one directory under ggml/src we never build.
git -C "$sub" sparse-checkout set --no-cone \
  '/CMakeLists.txt' '/LICENSE' '/AUTHORS' '/cmake/' '/include/' '/src/' '/ggml/' \
  '!/ggml/src/ggml-virtgpu/'

test -f "$sub/CMakeLists.txt" || { echo "error: $sub was not checked out" >&2; exit 1; }
test ! -e "$sub/ggml/src/ggml-virtgpu" || { echo "error: the sparse checkout did not take effect" >&2; exit 1; }
echo "whisper.cpp at $(git -C "$sub" rev-parse --short HEAD), sparse checkout applied"
