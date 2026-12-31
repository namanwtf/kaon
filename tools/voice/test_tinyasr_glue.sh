#!/usr/bin/env bash
# Compiles and runs the host test of the voice packs' JNI glue (voiceengine/src/tinyasr/glue_test.c): how TinyASR's words
# become the text of a dictation. Needs a C compiler, a JDK (jni.h) and TinyASR's header (tools/voice/build_tinyasr.sh fetches
# it into build/tinyasr-src).
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
java_home="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
out="$root/build/tinyasr-test"
mkdir -p "$out"
cc -std=c11 -Wall -Wextra -Werror -O1 -fsanitize=address,undefined -I "$java_home/include" -I "$java_home/include/linux" \
  -I "$root/build/tinyasr-src/include" -o "$out/glue_test" "$root/voiceengine/src/tinyasr/glue_test.c"
"$out/glue_test"
