#!/usr/bin/env bash
# Builds the writing help engine for phones, reproducibly: libkaonwriting.so per ABI (arm64-v8a, x86_64), the file the app
# downloads from the release writing.tsv names (writing-help-N) with the writing help model (docs/WRITING_HELP.md). The
# keyboard APK carries no engine.
#
# The output must be byte for byte the file pinned in writing.tsv (compiled into the app): CI's "writing-engine" job runs this
# script and compares. What makes the build reproducible:
#   - the sources: tools/writing/checkout_engine.sh checks out the llama.cpp commit HEAD pins (v1.2.0), nothing else;
#   - the tools: NDK 28.0.13004108 (clang 19) and the SDK's CMake 3.22.1 with its Ninja, the versions CI installs;
#   - no path of the build machine in the file (writingengine/src/main/cpp/CMakeLists.txt): -ffile-prefix-map maps the
#     checkout to "." and the NDK to /android-ndk, the build folder is always build/writing-engine-build/<abi> inside the
#     checkout; llama.cpp's build number and commit (which it would ask git for) are fixed in the CMakeLists.txt;
#   - stripped of its symbols the same way as Gradle's packaging does (llvm-strip --strip-unneeded), 16 KB aligned.
#
# Usage: tools/writing/build_engine.sh [--check] [-j N] [ABI...]     (ABIs default to arm64-v8a x86_64)
#   Output: build/writing-engine/<abi>/libkaonwriting.so, and its pin line (engine, ABI, release name, SHA-256, size) on stdout.
#   --check: fails unless every output is exactly the file pinned in the app's writing.tsv
#            (writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv); on a mismatch it prints the SHA-256 of
#            every object file of the build, to compare with --list on a build that gives the pinned file.
#   --list:  prints that list for the last build of each ABI, and builds nothing.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ndk_version="28.0.13004108"
cmake_version="3.22.1"
api=28
jobs="$(nproc 2>/dev/null || echo 2)"
check=0
list=0
abis=()
while [ $# -gt 0 ]; do
  case "$1" in
    --check) check=1; shift ;;
    --list) list=1; shift ;;
    -j) jobs="$2"; shift 2 ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    arm64-v8a|x86_64) abis+=("$1"); shift ;;
    *) echo "unknown option or ABI: $1 (the engine is built for arm64-v8a and x86_64)" >&2; exit 2 ;;
  esac
done
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a x86_64)

list_objects() {
  local b="$root/build/writing-engine-build/$1"
  (cd "$b" && find . \( -name '*.o' -o -name '*.a' \) -print0 | sort -z | xargs -0 sha256sum)
}

if [ "$list" = 1 ]; then
  for abi in "${abis[@]}"; do list_objects "$abi"; done
  exit 0
fi

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
ndk="$sdk/ndk/$ndk_version"
cmake="$sdk/cmake/$cmake_version/bin/cmake"
ninja="$sdk/cmake/$cmake_version/bin/ninja"
for f in "$ndk/build/cmake/android.toolchain.cmake" "$cmake" "$ninja"; do
  [ -e "$f" ] || { echo "error: $f is missing (sdkmanager \"ndk;$ndk_version\" \"cmake;$cmake_version\")" >&2; exit 1; }
done
strip="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
pins="$root/writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv"

status=0
for abi in "${abis[@]}"; do
  build="$root/build/writing-engine-build/$abi"
  out="$root/build/writing-engine/$abi"
  log="$root/build/writing-engine-build/$abi.log"
  rm -rf "$build"
  mkdir -p "$build" "$out"
  "$cmake" -S "$root/writingengine/src/main/cpp" -B "$build" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM="android-$api" -DANDROID_STL=c++_static \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
    -DCMAKE_BUILD_TYPE=Release \
    -Wno-dev > "$log" 2>&1 || { tail -40 "$log" >&2; exit 1; }
  "$cmake" --build "$build" --target kaonwriting -j "$jobs" >> "$log" 2>&1 || {
    grep -E "error|Error" "$log" | head -40 >&2
    exit 1
  }
  "$strip" --strip-unneeded -o "$out/libkaonwriting.so" "$build/libkaonwriting.so"
  sha="$(sha256sum "$out/libkaonwriting.so" | cut -d' ' -f1)"
  size="$(stat -c %s "$out/libkaonwriting.so")"
  echo "engine	$abi	libkaonwriting-$abi.so	$sha	$size"
  if [ "$check" = 1 ]; then
    want="$(awk -F'\t' -v a="$abi" '!/^#/ && $1 == "engine" && $2 == a { print $4 "\t" $5 }' "$pins")"
    if [ "$want" != "$sha	$size" ]; then
      echo "error: $abi: the build is not the pinned engine (pinned: ${want:-none}; built: $sha $size)" >&2
      echo "--- $abi: inputs of the build that differs (compare with: tools/writing/build_engine.sh --list $abi)" >&2
      list_objects "$abi" >&2
      status=1
    else
      echo "$abi: identical to the pin in writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv"
    fi
  fi
done
exit $status
