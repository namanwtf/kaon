#!/usr/bin/env bash
# Builds the writing help engine's JNI library for this computer (Linux x86_64), for the JVM tests of :writingengine
# (LlamaEngineTest): build/writing-host/libkaonwriting.so. The same CMakeLists.txt and sources as the phone's library, compiled
# for the host (tuned for its processor: it never leaves this computer). Needs the sources (tools/writing/checkout_engine.sh),
# CMake, a C++17 compiler and a JDK (for jni.h).
#
# Usage: tools/writing/build_host_engine.sh [-j N]
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
jobs="$(nproc 2>/dev/null || echo 2)"
if [ "${1:-}" = "-j" ] && [ -n "${2:-}" ]; then jobs="$2"; fi
build="$root/build/writing-host-build"
out="$root/build/writing-host"
mkdir -p "$root/build"

cmake=cmake
for c in "${ANDROID_HOME:-}/cmake/3.22.1/bin/cmake" "${ANDROID_SDK_ROOT:-}/cmake/3.22.1/bin/cmake"; do
  if [ -x "$c" ]; then cmake="$c"; break; fi
done
gen=()
command -v ninja > /dev/null && gen=(-G Ninja)
"$cmake" -S "$root/writingengine/src/main/cpp" -B "$build" "${gen[@]}" -DCMAKE_BUILD_TYPE=Release -Wno-dev > "$build.log" 2>&1 || {
  tail -40 "$build.log" >&2
  exit 1
}
"$cmake" --build "$build" --target kaonwriting -j "$jobs" >> "$build.log" 2>&1 || {
  grep -E "error|Error" "$build.log" | head -40 >&2
  exit 1
}
mkdir -p "$out"
cp "$build/libkaonwriting.so" "$out/libkaonwriting.so"
echo "built $out/libkaonwriting.so ($(du -h "$out/libkaonwriting.so" | cut -f1))"
