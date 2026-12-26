#!/usr/bin/env bash
# Checks out the sources of the writing help engine (docs/WRITING_HELP.md) at the commit the superproject pins, shallow and
# sparse: third_party/llama.cpp (ggml-org/llama.cpp, MIT, release v1.2.0) with only what libkaonwriting.so compiles
# (CMakeLists.txt, cmake/, include/, src/, ggml/, vendor/) and what the tests use (gguf-py/, the GPT-2 vocabulary file of
# models/ for tools/writing/make_test_model.py), plus its licences. No tools, examples, server, web UI or test models.
#
# Usage: tools/writing/checkout_engine.sh
#
# A plain `git submodule update --init --depth 1 third_party/llama.cpp` works too and builds the same library.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
sub="third_party/llama.cpp"
cd "$root"

git submodule update --init --depth 1 "$sub"
git -C "$sub" sparse-checkout set --no-cone \
  '/CMakeLists.txt' '/LICENSE' '/AUTHORS' '/licenses/' '/cmake/' '/include/' '/src/' '/ggml/' '/vendor/' '/gguf-py/' \
  '/models/ggml-vocab-gpt-2.gguf' \
  '!/ggml/src/ggml-virtgpu/' '!/vendor/cpp-httplib/'

for f in "$sub/CMakeLists.txt" "$sub/ggml/CMakeLists.txt" "$sub/include/llama.h" "$sub/models/ggml-vocab-gpt-2.gguf"; do
  test -f "$f" || { echo "error: $f was not checked out" >&2; exit 1; }
done
echo "llama.cpp at $(git -C "$sub" rev-parse --short HEAD), sparse checkout applied"
