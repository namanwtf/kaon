#!/usr/bin/env bash
# Checks out the sources of the offline translation engine (docs/TRANSLATE.md) at their pinned commits, shallow:
#
#   third_party/translations   mozilla/translations (MPL-2.0); only its inference/ folder is built: Bergamot, Marian
#   third_party/pcre2          PCRE2 10.42 (BSD), the regular expressions of the sentence splitter
#
# and, inside mozilla/translations, only the nested submodules the engine compiles: the sentence splitter, SentencePiece,
# intgemm (x86), Ruy with cpuinfo (ARM) and simd_utils. Not the training tools, the WebAssembly SDK or the GPU libraries.
#
# Usage: tools/translate/checkout_engine.sh
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$root"

git submodule update --init --depth 1 third_party/translations third_party/pcre2

t=third_party/translations
git -C "$t" submodule update --init --depth 1 \
  inference/3rd_party/ssplit-cpp \
  inference/marian-fork/src/3rd_party/sentencepiece \
  inference/marian-fork/src/3rd_party/intgemm \
  inference/marian-fork/src/3rd_party/ruy \
  inference/marian-fork/src/3rd_party/simd_utils
git -C "$t/inference/marian-fork/src/3rd_party/ruy" submodule update --init --depth 1 third_party/cpuinfo

# Marian's build reads its git revision through the .git file of the checkout it sits in, and resolves a relative path in it
# against the wrong folder (it expects to be the top of its own clone). An absolute path works from anywhere: write that.
# (Only the pointer file changes: nothing tracked, and git reads either form.)
printf 'gitdir: %s\n' "$(git -C "$t" rev-parse --absolute-git-dir)" > "$t/.git"

for f in "$t/inference/CMakeLists.txt" "$t/inference/marian-fork/src/3rd_party/sentencepiece/CMakeLists.txt" \
         "$t/inference/marian-fork/src/3rd_party/ruy/third_party/cpuinfo/CMakeLists.txt" third_party/pcre2/CMakeLists.txt; do
  test -f "$f" || { echo "error: $f was not checked out" >&2; exit 1; }
done
echo "translations at $(git -C "$t" rev-parse --short HEAD), pcre2 at $(git -C third_party/pcre2 rev-parse --short HEAD)"
