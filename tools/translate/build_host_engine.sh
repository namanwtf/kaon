#!/usr/bin/env bash
# Builds the translation engine's JNI library for this computer (Linux x86_64), for the JVM tests of :translateengine
# (BergamotEngineTest, the real-model test): build/translate-host/libkaontranslate.so. The same CMakeLists.txt and sources as
# the phone's library, compiled for the host. Needs the sources (tools/translate/checkout_engine.sh), CMake, a C++17 compiler
# and a JDK (for jni.h).
#
# Usage: tools/translate/build_host_engine.sh [-j N]
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
jobs="$(nproc 2>/dev/null || echo 2)"
if [ "${1:-}" = "-j" ] && [ -n "${2:-}" ]; then jobs="$2"; fi
build="$root/build/translate-host-build"
out="$root/build/translate-host"
mkdir -p "$root/build"

cmake -S "$root/translateengine/src/main/cpp" -B "$build" -DCMAKE_BUILD_TYPE=Release -Wno-dev > "$build.log" 2>&1 || {
  tail -40 "$build.log" >&2
  exit 1
}
cmake --build "$build" --target kaontranslate -j "$jobs" >> "$build.log" 2>&1 || {
  grep -E "error|Error" "$build.log" | head -40 >&2
  exit 1
}
mkdir -p "$out"
cp "$build/libkaontranslate.so" "$out/libkaontranslate.so"
echo "built $out/libkaontranslate.so ($(du -h "$out/libkaontranslate.so" | cut -f1))"
