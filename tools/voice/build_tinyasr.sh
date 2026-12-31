#!/usr/bin/env bash
# Builds the voice packs' speech engine for phones, reproducibly: libkaontinyasr-<abi>.so (arm64-v8a, armeabi-v7a, x86_64), the
# file the app downloads from the release app/src/main/assets/voice/speechpacks.tsv names (speech-packs-1) together with the
# first voice pack (docs/VOICE.md, "Voice packs"). The keyboard APK carries no part of it.
#
# What is in the file: TinyASR (Apache-2.0, https://github.com/dkaraush/tinyasr, the commit below; a Rust library without
# dependencies) as a static library, and Kaon's JNI glue (voiceengine/src/tinyasr/kaon_tinyasr_jni.c), linked into one shared
# library with the NDK's clang, stripped the way Gradle strips the APK's libraries, 16 KB aligned.
#
# The output must be byte for byte the file pinned in speechpacks.tsv (compiled into the app): --check compares. What makes the
# build reproducible:
#   - the sources: TinyASR at the pinned commit (only src/, include/, Cargo.toml and LICENSE are checked out, never its 1.3 GB
#     of models), the glue from this checkout;
#   - the tools: Rust $rust_version (rustup's toolchain of that version, with the three Android targets) and NDK 28.0.13004108;
#   - no path of the build machine in the file: --remap-path-prefix for the Rust sources (TinyASR's and the toolchain's) and
#     -ffile-prefix-map for the glue; the build always runs in build/tinyasr-build/<abi> inside the checkout;
#   - stripped with llvm-strip --strip-unneeded, no build id.
#
# Usage: tools/voice/build_tinyasr.sh [--check] [ABI...]     (ABIs default to arm64-v8a armeabi-v7a x86_64)
#   Output: build/tinyasr/libkaontinyasr-<abi>.so and its pin line (engine, ABI, name, SHA-256, size, 0) on stdout.
#   --check: fails unless every output is exactly the file speechpacks.tsv pins for its ABI.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tinyasr_commit="c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
rust_version="1.97.0"
ndk_version="28.0.13004108"
api=26
check=0
abis=()
while [ $# -gt 0 ]; do
  case "$1" in
    --check) check=1; shift ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    arm64-v8a|armeabi-v7a|x86_64) abis+=("$1"); shift ;;
    *) echo "unknown option or ABI: $1" >&2; exit 2 ;;
  esac
done
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a armeabi-v7a x86_64)

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
ndk="$sdk/ndk/$ndk_version"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -x "$bin/clang" ] || { echo "NDK $ndk_version not found under \$ANDROID_HOME ($sdk)" >&2; exit 1; }
command -v rustup >/dev/null || { echo "rustup is needed (Rust $rust_version)" >&2; exit 1; }
rustup toolchain install "$rust_version" --profile minimal \
  --target aarch64-linux-android --target armv7-linux-androideabi --target x86_64-linux-android >&2

# TinyASR's sources at the pinned commit, without its models
src="$root/build/tinyasr-src"
if [ "$(git -C "$src" rev-parse HEAD 2>/dev/null || true)" != "$tinyasr_commit" ]; then
  rm -rf "$src"
  git init -q "$src"
  git -C "$src" remote add origin https://github.com/dkaraush/tinyasr.git
  git -C "$src" sparse-checkout set --no-cone '/src/' '/include/' '/Cargo.toml' '/LICENSE'
  git -C "$src" -c protocol.version=2 fetch -q --depth 1 --filter=blob:none origin "$tinyasr_commit"
  git -C "$src" checkout -q FETCH_HEAD
fi
[ "$(git -C "$src" rev-parse HEAD)" = "$tinyasr_commit" ] || { echo "TinyASR is not at $tinyasr_commit" >&2; exit 1; }

sysroot="$(rustup run "$rust_version" rustc --print sysroot)"
out="$root/build/tinyasr"
mkdir -p "$out"
for abi in "${abis[@]}"; do
  case "$abi" in
    arm64-v8a) target=aarch64-linux-android; cc="$bin/aarch64-linux-android$api-clang"; rustflags="" ;;
    # 32-bit ARM: TinyASR's kernels need NEON, which every armeabi-v7a phone Android supports has
    armeabi-v7a) target=armv7-linux-androideabi; cc="$bin/armv7a-linux-androideabi$api-clang"; rustflags="-C target-feature=+neon" ;;
    x86_64) target=x86_64-linux-android; cc="$bin/x86_64-linux-android$api-clang"; rustflags="" ;;
  esac
  b="$root/build/tinyasr-build/$abi"
  mkdir -p "$b"
  RUSTFLAGS="$rustflags --remap-path-prefix=$src=/tinyasr --remap-path-prefix=$root=. --remap-path-prefix=$sysroot=/rust --remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo" \
    CARGO_TARGET_DIR="$b/cargo" rustup run "$rust_version" cargo build -q --release --features c-api --target "$target" \
      --manifest-path "$src/Cargo.toml" >&2
  so="$out/libkaontinyasr-$abi.so"
  (cd "$root" && "$cc" -shared -fPIC -O2 -std=c11 -fvisibility=hidden -ffunction-sections -fdata-sections \
    "-ffile-prefix-map=$root/=./" "-ffile-prefix-map=$ndk/=/android-ndk/" \
    -I "$src/include" -o "$so" voiceengine/src/tinyasr/kaon_tinyasr_jni.c "$b/cargo/$target/release/libtinyasr.a" \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--pack-dyn-relocs=android -Wl,-z,max-page-size=16384 \
    -Wl,-z,common-page-size=16384 -Wl,--build-id=none -Wl,-z,noexecstack -lm -ldl)
  "$bin/llvm-strip" --strip-unneeded "$so"
  sha="$(sha256sum "$so" | cut -d' ' -f1)"
  size="$(stat -c %s "$so")"
  printf 'engine\t%s\t%s\t%s\t%s\t0\n' "$abi" "libkaontinyasr-$abi.so" "$sha" "$size"
  if [ "$check" = 1 ]; then
    want="$(awk -F'\t' -v a="$abi" '$1 == "engine" && $2 == a { print $4 "\t" $5 }' "$root/app/src/main/assets/voice/speechpacks.tsv")"
    [ "$want" = "$sha	$size" ] || { echo "error: $so is not the file speechpacks.tsv pins for $abi ($want)" >&2; exit 1; }
  fi
done
