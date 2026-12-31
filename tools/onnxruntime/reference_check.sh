#!/usr/bin/env bash
# Proves that Kaon's ONNX Runtime (tools/onnxruntime/build.sh: the swipe encoder's operators only) computes what the full one
# computes, on each ABI: tools/onnxruntime/reference_check.c, built with the NDK, loads the library, runs the swipe encoder the
# way the app does (one thread, every graph optimisation) on the inputs of the stored reference
# (swipe/src/test/resources/swipe/ort/encoder_reference.bin, the outputs of the full ONNX Runtime: OnnxRuntimeReferenceTest)
# and compares the outputs. It runs on Android's own C library and dynamic linker, taken from the emulator's system image, under
# qemu's user mode, on two CPUs each, so that both kinds of ONNX Runtime's matrix code run: arm64-v8a as a Cortex-A53 and as
# a Cortex-A76 (without and with the dot product and half precision instructions), x86_64 as a Nehalem (SSE4) and as a Haswell
# (AVX2). With --full it also runs Maven Central's onnxruntime-android 1.23.0, the full runtime, and compares the two
# libraries' outputs with each other, bit for bit.
#
# Not armeabi-v7a: qemu's user mode does not do what the Linux kernel does for a 32-bit ARM process that reads a word at an
# address that is not a multiple of 4 (it completes the read; qemu stops the process), and ONNX Runtime does such reads while
# it parses a model, the full library of Maven Central as well. Its kernels are the same sources, built from the same operator
# list, as the two ABIs checked here (and tools/onnxruntime/check_ops.py checks that list against the model).
#
# Usage: tools/onnxruntime/reference_check.sh [--full] [ABI...]     (ABIs default to arm64-v8a x86_64)
#   Checks build/onnxruntime/<abi>/libonnxruntime.so (tools/onnxruntime/build.sh) with each ABI given.
# Needs: qemu's user mode (qemu-user, or qemu-user-static on older distributions), debugfs (e2fsprogs), curl, unzip,
# python3, the NDK, the ONNX Runtime sources (its C API header, tools/onnxruntime/checkout.sh) or the headers of the AAR
# (with --full). Downloads into build/onnxruntime-check (pinned by SHA-256 below): the emulator system images of Android 9
# (arm64-v8a, x86_64), about 1 GB, and with --full the AAR, 40 MB.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
here="$root/tools/onnxruntime"
ndk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/ndk/28.0.13004108/toolchains/llvm/prebuilt/linux-x86_64/bin"
work="$root/build/onnxruntime-check"
model="$root/swipe/src/main/resources/swipe/kaon_swipe_encoder.onnx"
reference="$root/swipe/src/test/resources/swipe/ort/encoder_reference.bin"
# the largest difference allowed (OnnxRuntimeReferenceTest.TOLERANCE)
tolerance="$(sed -n 's/.*const val TOLERANCE = \([0-9.e-]*\)f.*/\1/p' "$root/swipe/src/test/kotlin/io/github/namanwtf/kaon/swipe/OnnxRuntimeReferenceTest.kt")"
[ -n "$tolerance" ] || { echo "error: no TOLERANCE in OnnxRuntimeReferenceTest" >&2; exit 2; }
full=0
abis=()
while [ $# -gt 0 ]; do
  case "$1" in
    --full) full=1; shift ;;
    -h|--help) sed -n '2,23p' "$0"; exit 0 ;;
    arm64-v8a|x86_64) abis+=("$1"); shift ;;
    *) echo "unknown option or ABI: $1" >&2; exit 2 ;;
  esac
done
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a x86_64)
# qemu-user's binaries are static since qemu 10 (and qemu-user-static is gone); older distributions have both
qemu_of() { command -v "qemu-$1-static" || command -v "qemu-$1" || { echo "error: qemu-$1 is missing (apt-get install qemu-user)" >&2; exit 2; }; }
qemu_aarch64="$(qemu_of aarch64)" || exit 2
qemu_x86_64="$(qemu_of x86_64)" || exit 2
for t in debugfs curl unzip; do
  command -v "$t" > /dev/null || { echo "error: $t is missing (apt-get install e2fsprogs curl unzip)" >&2; exit 2; }
done
[ -x "$ndk/clang" ] || { echo "error: no NDK 28.0.13004108 in the Android SDK" >&2; exit 2; }
mkdir -p "$work"

fetch() {  # url file sha256
  local f="$work/$2"
  if [ ! -f "$f" ] || [ "$(sha256sum "$f" | cut -d' ' -f1)" != "$3" ]; then
    curl --fail --location --silent --show-error --proto =https --retry 3 -o "$f.part" "$1"
    [ "$(sha256sum "$f.part" | cut -d' ' -f1)" = "$3" ] || { echo "error: $1 is not the pinned file" >&2; exit 1; }
    mv "$f.part" "$f"
  fi
}

# Android's dynamic linker and the libraries ONNX Runtime and the check need (libc, libm, libdl, liblog and theirs), from the
# system image of $1 into $work/root-$1
runtime() {
  local abi="$1" zip sha dir
  case "$abi" in
    arm64-v8a) zip=arm64-v8a-28_r02.zip; sha=86844d2edf6ba7c7f11261f6be3fb37788c985cfcf3b8924cfe9f57a1ccbc0a9; dir=android ;;
    x86_64) zip=x86_64-28_r04.zip; sha=ff6ce81aa1424951a214da5f392f8e12382de46d33c08aeaa5d21caba6a39b62; dir=android ;;
  esac
  local out="$work/root-$abi"
  [ -f "$out/.done" ] && return 0
  fetch "https://dl.google.com/android/repository/sys-img/$dir/$zip" "$zip" "$sha"
  rm -rf "$work/root-$abi" "$work/img-$abi"
  mkdir -p "$work/img-$abi"
  unzip -q -o "$work/$zip" "$abi/system.img" -d "$work/img-$abi"
  local img="$work/img-$abi/$abi/system.img"
  # the image is a disk with a partition table (the system partition at an offset), the system mounted as the root
  local offset
  offset="$(python3 -I - "$img" <<'EOF'
import struct, sys
f = open(sys.argv[1], "rb")
f.seek(512)
h = f.read(92)
if h[:8] != b"EFI PART":
    print(0)
    sys.exit()
lba, n, size = struct.unpack("<Q", h[72:80])[0], struct.unpack("<I", h[80:84])[0], struct.unpack("<I", h[84:88])[0]
f.seek(lba * 512)
for _ in range(n):
    e = f.read(size)
    if e[56:128].decode("utf-16le").rstrip("\0") == "system":
        print(struct.unpack("<Q", e[32:40])[0] * 512)
        sys.exit()
sys.exit("no system partition")
EOF
)"
  local fs="$img?offset=$offset"
  mkdir -p "$out/system/bin" "$out/system/lib64"
  debugfs -R "dump /system/bin/linker64 $out/system/bin/linker64" "$fs" 2> /dev/null
  for l in libc libm libdl liblog libc++ ld-android; do
    debugfs -R "dump /system/lib64/$l.so $out/system/lib64/$l.so" "$fs" 2> /dev/null
  done
  for f in bin/linker64 lib64/libc.so lib64/libm.so lib64/libdl.so lib64/liblog.so lib64/libc++.so lib64/ld-android.so; do
    [ -s "$out/system/$f" ] || { echo "error: no /system/$f in $zip" >&2; exit 1; }
  done
  rm -rf "$work/img-$abi"
  touch "$out/.done"
}

headers="$root/build/onnxruntime-src/include/onnxruntime/core/session"
if [ "$full" = 1 ]; then
  fetch https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.23.0/onnxruntime-android-1.23.0.aar \
    onnxruntime-android-1.23.0.aar 2b7e4ed3c3028a1b2afac8dc324442c70b8983fc1a7cb6adda4133030d53f20a
  rm -rf "$work/aar" && mkdir -p "$work/aar"
  unzip -q -o "$work/onnxruntime-android-1.23.0.aar" 'jni/*' 'headers/*' -d "$work/aar"
  [ -f "$headers/onnxruntime_c_api.h" ] || headers="$work/aar/headers"
fi
[ -f "$headers/onnxruntime_c_api.h" ] || { echo "error: no onnxruntime_c_api.h (tools/onnxruntime/checkout.sh)" >&2; exit 2; }

status=0
for abi in "${abis[@]}"; do
  case "$abi" in
    arm64-v8a) target=aarch64-linux-android26; qemu=("$qemu_aarch64"); cpus=(cortex-a53 cortex-a76) ;;
    x86_64) target=x86_64-linux-android26; qemu=("$qemu_x86_64"); cpus=(Nehalem Haswell) ;;
  esac
  runtime "$abi"
  exe="$work/reference_check-$abi"
  "$ndk/clang" --target="$target" -O2 -Wall -Wextra -Werror -I "$headers" -o "$exe" "$here/reference_check.c" -ldl -lm
  lib="$root/build/onnxruntime/$abi/libonnxruntime.so"
  [ -f "$lib" ] || { echo "error: no $lib (tools/onnxruntime/build.sh $abi)" >&2; status=1; continue; }
  for cpu in "${cpus[@]}"; do
    run=("${qemu[@]}" -cpu "$cpu" -L "$work/root-$abi" "$exe")
    echo "--- $abi, $cpu: Kaon's library against the reference"
    "${run[@]}" "$lib" "$model" "$reference" "$tolerance" "$work/out-$abi-$cpu.bin" || status=1
    if [ "$full" = 1 ]; then
      echo "--- $abi, $cpu: Maven Central's full library against the reference"
      "${run[@]}" "$work/aar/jni/$abi/libonnxruntime.so" "$model" "$reference" "$tolerance" "$work/full-$abi-$cpu.bin" || status=1
      if cmp -s "$work/out-$abi-$cpu.bin" "$work/full-$abi-$cpu.bin"; then
        echo "$abi, $cpu: Kaon's library and the full one give exactly the same outputs (every bit)"
      else
        echo "$abi, $cpu: Kaon's library against the full one's outputs:"
        "${run[@]}" "$lib" "$model" "$work/full-$abi-$cpu.bin" "$tolerance" | tail -1 || status=1
      fi
    fi
  done
done
[ "$status" = 0 ] && echo "every library computes the reference outputs (within $tolerance)"
exit $status
