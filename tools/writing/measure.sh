#!/usr/bin/env bash
# Measures writing help's engine on this computer with a model of the real model's exact shapes and random weights
# (docs/WRITING_HELP.md, "Measured"): load time, the time of a two-sentence rewrite with 1, 2 and 4 threads, and the memory the
# process takes (resident, anonymous, file pages). The real model is not needed: the work per token depends on the shapes only.
#
#   1. tools/writing/make_test_model.py --shape granite-350m writes the model in F16 (about 710 MB);
#   2. llama.cpp's llama-quantize (built here from the submodule, which then needs its tools/ folder: a full
#      `git submodule update --init third_party/llama.cpp`, not the sparse checkout) makes it Q4_K_M, as the download is
#      (about 237 MB);
#   3. LlamaEngineTest.measuresTheRealModelsShapes runs the app's own engine code on it (the host build of libkaonwriting.so)
#      and prints the numbers.
#
# Usage: tools/writing/measure.sh [WORKDIR]     (WORKDIR defaults to build/writing-measure; about 1 GB while it runs)
# Needs numpy (and pyyaml) for the model, CMake and a C++ compiler, and a JDK.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="${1:-$root/build/writing-measure}"
mkdir -p "$work"
llama="$root/third_party/llama.cpp"
[ -f "$llama/tools/quantize/quantize.cpp" ] || {
  echo "error: llama-quantize's sources are missing: git -C $root submodule update --init third_party/llama.cpp" \
    "&& git -C $llama sparse-checkout disable" >&2
  exit 1
}
if [ ! -x "$work/tools/bin/llama-quantize" ]; then
  cmake -S "$llama" -B "$work/tools" -DCMAKE_BUILD_TYPE=Release -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF \
    -DLLAMA_BUILD_SERVER=OFF -DLLAMA_CURL=OFF -DLLAMA_OPENSSL=OFF -DGGML_OPENMP=OFF > "$work/tools.log"
  cmake --build "$work/tools" --target llama-quantize -j "$(nproc)" >> "$work/tools.log"
fi
q="$work/granite-shape-q4km.gguf"
if [ ! -f "$q" ]; then
  python3 -I "$root/tools/writing/make_test_model.py" --shape granite-350m --out "$work/granite-shape-f16.gguf"
  "$work/tools/bin/llama-quantize" "$work/granite-shape-f16.gguf" "$q" Q4_K_M > "$work/quantize.log" 2>&1
  rm -f "$work/granite-shape-f16.gguf"
fi
"$root/tools/writing/build_host_engine.sh"
cd "$root"
./gradlew --max-workers 2 :writingengine:testDebugUnitTest --tests '*LlamaEngineTest.measures*' --rerun-tasks \
  -Pkaon.writingMeasureModel="$q" -i | grep "LlamaEngineTest measure" || true
echo "The model stays in $work (delete it when done)."
