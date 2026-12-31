#!/usr/bin/env bash
# Builds ONNX Runtime for phones with only the swipe encoder's operators, reproducibly: libonnxruntime.so per ABI (arm64-v8a,
# armeabi-v7a, x86_64), the files of the release tools/onnxruntime/onnxruntime.tsv names (onnxruntime-N), which the app's build
# fetches and puts in the APK in place of the library of Maven Central's onnxruntime-android (docs/DECISIONS.md, "The APK's
# size"). 7.6 to 11.3 MB smaller per ABI than that library, which has every operator.
#
# The output must be byte for byte the file pinned in tools/onnxruntime/onnxruntime.tsv: CI's "ONNX Runtime rebuilds to its
# pins" job runs this script and compares. What makes the build the same everywhere:
#   - the sources: tools/onnxruntime/checkout.sh checks out the commit of ONNX Runtime's tag v1.23.0, nothing else; its build
#     fetches its dependencies at the URLs and SHA-1 of its cmake/deps.txt;
#   - what is built: ONNX Runtime's own build script (tools/ci_build/build.py) with the operators of tools/onnxruntime/ops.config
#     (--include_ops_by_config) and the options of Maven Central's Android library where they matter to the app: a shared
#     library with the C API the Java API's JNI library calls, the NNAPI execution provider (the JNI library imports its entry
#     point), link time optimisation, Release; not the traditional ML operators, the tests or XNNPACK (Kaon uses none);
#   - the tools: NDK 28.0.13004108 (clang 19), Android API 26 (Kaon's minSdk), and CMake 3.31.6 and Ninja 1.11.1.4 from PyPI
#     at the SHA-256 of tools/onnxruntime/build-tools.txt;
#   - no path of the build machine in the file (tools/onnxruntime/reproducible.cmake, -ffile-prefix-map; checked below): the
#     sources are always build/onnxruntime-src, the build build/onnxruntime-build/<abi>; the commit id in ONNX Runtime's build
#     information always has 7 digits (checkout.sh);
#   - the relocations packed (Android's packed form, Android 6 and later), stripped the way Gradle's packaging strips
#     (llvm-strip --strip-unneeded), 16 KB pages (the NDK's default for 64-bit ABIs).
#
# Usage: tools/onnxruntime/build.sh [--check] [-j N] [ABI...]     (ABIs default to arm64-v8a armeabi-v7a x86_64)
#   Output: build/onnxruntime/<abi>/libonnxruntime.so, and its pin line (ABI, release name, SHA-256, size) on stdout.
#   --check: fails unless every output is exactly the file pinned in tools/onnxruntime/onnxruntime.tsv; on a mismatch it prints
#            the SHA-256 of every object file of the build, to compare with --list on a build that gives the pinned file.
#   --list:  prints that list for the last build of each ABI, and builds nothing.
# Needs the sources (tools/onnxruntime/checkout.sh), the NDK of the Android SDK, python3 with venv, the network for the
# dependencies (github.com) and the tools (PyPI), and about 4 GB of disk per ABI.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
here="$root/tools/onnxruntime"
ndk_version="28.0.13004108"
api=26
jobs="$(nproc 2>/dev/null || echo 2)"
check=0
list=0
abis=()
while [ $# -gt 0 ]; do
  case "$1" in
    --check) check=1; shift ;;
    --list) list=1; shift ;;
    -j) jobs="$2"; shift 2 ;;
    -h|--help) sed -n '2,31p' "$0"; exit 0 ;;
    arm64-v8a|armeabi-v7a|x86_64) abis+=("$1"); shift ;;
    *) echo "unknown option or ABI: $1 (ONNX Runtime is built for arm64-v8a, armeabi-v7a and x86_64)" >&2; exit 2 ;;
  esac
done
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a armeabi-v7a x86_64)

# the SHA-256 of every object file and archive of the last build of $1 (not the downloaded dependencies' own sub-builds)
list_objects() {
  local b="$root/build/onnxruntime-build/$1/Release"
  (cd "$b" && find . \( -name '*.o' -o -name '*.a' \) -not -path '*-subbuild/*' -print0 | sort -z | xargs -0 sha256sum)
}

if [ "$list" = 1 ]; then
  for abi in "${abis[@]}"; do list_objects "$abi"; done
  exit 0
fi

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
ndk="$sdk/ndk/$ndk_version"
[ -e "$ndk/build/cmake/android.toolchain.cmake" ] || {
  echo "error: $ndk is missing (sdkmanager \"ndk;$ndk_version\")" >&2; exit 1; }
src="$root/build/onnxruntime-src"
[ -f "$src/tools/ci_build/build.py" ] || { echo "error: no ONNX Runtime sources in $src (tools/onnxruntime/checkout.sh)" >&2; exit 1; }
strip="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
pins="$here/onnxruntime.tsv"

# CMake, Ninja and FlatBuffers at the pinned versions, in an environment of their own
tools="$root/build/onnxruntime-tools"
if ! cmp -s "$here/build-tools.txt" "$tools/build-tools.txt"; then
  rm -rf "$root/build/onnxruntime-tools"
  python3 -m venv "$tools"
  "$tools/bin/pip" install --quiet --disable-pip-version-check --require-hashes -r "$here/build-tools.txt"
  cp "$here/build-tools.txt" "$tools/build-tools.txt"
fi
export PATH="$tools/bin:$PATH"

status=0
for abi in "${abis[@]}"; do
  build="$root/build/onnxruntime-build/$abi"
  out="$root/build/onnxruntime/$abi"
  log="$root/build/onnxruntime-build/$abi.log"
  rm -rf "$root/build/onnxruntime-build/$abi" "$root/build/onnxruntime/$abi"
  mkdir -p "$build" "$out"
  # ONNX Runtime's build script runs from its sources; it refuses to run as root unless told (CI's containers, some machines)
  (cd "$src" && "$tools/bin/python3" tools/ci_build/build.py \
      --build_dir "$build" --config Release --update --build --parallel "$jobs" \
      --android --android_sdk_path "$sdk" --android_ndk_path "$ndk" --android_abi "$abi" --android_api "$api" \
      --build_shared_lib --use_nnapi --enable_lto --disable_ml_ops \
      --include_ops_by_config "$here/ops.config" \
      --cmake_generator Ninja --cmake_path "$tools/bin/cmake" --skip_tests --skip_submodule_sync \
      --compile_no_warning_as_error --allow_running_as_root \
      --cmake_extra_defines onnxruntime_BUILD_UNIT_TESTS=OFF "CMAKE_PROJECT_INCLUDE=$here/reproducible.cmake" \
        "KAON_ORT_SRC=$src" "KAON_ORT_BUILD=$build" "CMAKE_MAKE_PROGRAM=$tools/bin/ninja") > "$log" 2>&1 || {
    grep -E "error|FAILED" "$log" | head -40 >&2
    tail -20 "$log" >&2
    exit 1
  }
  "$strip" --strip-unneeded -o "$out/libonnxruntime.so" "$build/Release/libonnxruntime.so"
  if grep -qaF -e "$root" -e "$ndk" "$out/libonnxruntime.so"; then
    echo "error: $abi: the library names a folder of this machine ($root or $ndk)" >&2
    exit 1
  fi
  sha="$(sha256sum "$out/libonnxruntime.so" | cut -d' ' -f1)"
  size="$(stat -c %s "$out/libonnxruntime.so")"
  echo "$abi	libonnxruntime-$abi.so	$sha	$size"
  if [ "$check" = 1 ]; then
    want="$(awk -F'\t' -v a="$abi" '!/^#/ && $1 == a { print $3 "\t" $4 }' "$pins")"
    if [ "$want" != "$sha	$size" ]; then
      echo "error: $abi: the build is not the pinned library (pinned: ${want:-none}; built: $sha $size)" >&2
      echo "--- $abi: inputs of the build that differs (compare with: tools/onnxruntime/build.sh --list $abi)" >&2
      list_objects "$abi" >&2
      status=1
    else
      echo "$abi: identical to the pin in tools/onnxruntime/onnxruntime.tsv"
    fi
  fi
done
exit $status
