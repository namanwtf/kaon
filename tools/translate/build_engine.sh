#!/usr/bin/env bash
# Builds the translation engine for phones, reproducibly: libkaontranslate.so per ABI (arm64-v8a, x86_64), the file the app
# downloads from the release engine.tsv names (translate-engine-N) when the user downloads a first translation language (docs/TRANSLATE.md,
# "The engine is a download"). The keyboard APK carries no engine.
#
# The output must be byte for byte the file pinned in engine.tsv (compiled into the app): CI's "engine" job runs this script
# and compares. What makes the build reproducible:
#   - the sources: tools/translate/checkout_engine.sh checks out the submodule commits HEAD pins (mozilla/translations and its
#     nested submodules, PCRE2), nothing else;
#   - the tools: NDK 28.0.13004108 (clang 19) and the SDK's CMake 3.22.1 with its Ninja, the versions CI installs;
#   - no path of the build machine in the file (translateengine/src/main/cpp/CMakeLists.txt): -ffile-prefix-map maps the
#     checkout to "." (Marian's file names in its messages) and the NDK to /android-ndk (its headers are named in the debug
#     information, which the build id hashes before the strip), the build folder is always build/translate-engine-build/<abi>
#     inside the checkout, and the CMake cache Marian would print with --build-info is not compiled in;
#   - no time stamp: Marian's version header is the date of its commit; llvm-ar writes archives without dates;
#   - stripped of its symbols the same way as Gradle's packaging does (llvm-strip --strip-unneeded), 16 KB aligned.
#
# Usage: tools/translate/build_engine.sh [--check] [-j N] [ABI...]     (ABIs default to arm64-v8a x86_64)
#   Output: build/translate-engine/<abi>/libkaontranslate.so, and its pin line (ABI, release name, SHA-256, size) on stdout.
#   --check: fails unless every output is exactly the file pinned in the app's engine.tsv
#            (translate/src/main/resources/io/github/namanwtf/kaon/translate/engine.tsv); on a mismatch it prints the SHA-256 of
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
    -h|--help) sed -n '2,23p' "$0"; exit 0 ;;
    arm64-v8a|x86_64) abis+=("$1"); shift ;;
    *) echo "unknown option or ABI: $1 (the engine is built for arm64-v8a and x86_64)" >&2; exit 2 ;;
  esac
done
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a x86_64)

# The SHA-256 of every object file and archive of the last build of $1, and Marian's generated version header: when a build is
# not the pinned file, the same list from a build that is shows which part differs.
list_objects() {
  local b="$root/build/translate-engine-build/$1"
  cat "$root/third_party/translations/inference/marian-fork/src/common/git_revision.h" 2>/dev/null; echo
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
pins="$root/translate/src/main/resources/io/github/namanwtf/kaon/translate/engine.tsv"

status=0
for abi in "${abis[@]}"; do
  build="$root/build/translate-engine-build/$abi"
  out="$root/build/translate-engine/$abi"
  log="$root/build/translate-engine-build/$abi.log"
  rm -rf "$build"
  mkdir -p "$build" "$out"
  "$cmake" -S "$root/translateengine/src/main/cpp" -B "$build" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM="android-$api" -DANDROID_STL=c++_static \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
    -DCMAKE_BUILD_TYPE=Release \
    -Wno-dev > "$log" 2>&1 || { tail -40 "$log" >&2; exit 1; }
  "$cmake" --build "$build" --target kaontranslate -j "$jobs" >> "$log" 2>&1 || {
    grep -E "error|Error" "$log" | head -40 >&2
    exit 1
  }
  "$strip" --strip-unneeded -o "$out/libkaontranslate.so" "$build/libkaontranslate.so"
  sha="$(sha256sum "$out/libkaontranslate.so" | cut -d' ' -f1)"
  size="$(stat -c %s "$out/libkaontranslate.so")"
  echo "$abi	libkaontranslate-$abi.so	$sha	$size"
  if [ "$check" = 1 ]; then
    want="$(awk -F'\t' -v a="$abi" '!/^#/ && $1 == a { print $3 "\t" $4 }' "$pins")"
    if [ "$want" != "$sha	$size" ]; then
      echo "error: $abi: the build is not the pinned engine (pinned: ${want:-none}; built: $sha $size)" >&2
      # what to compare with a build that gives the pinned file: the generated version header and every object file
      echo "--- $abi: inputs of the build that differs (compare with: tools/translate/build_engine.sh --list $abi)" >&2
      list_objects "$abi" >&2
      status=1
    else
      echo "$abi: identical to the pin in translate/src/main/resources/io/github/namanwtf/kaon/translate/engine.tsv"
    fi
  fi
done
exit $status
