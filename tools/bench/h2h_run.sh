#!/usr/bin/env bash
# Runs the head-to-head keyboard bench (HeadToHeadBench) for one keyboard on a booted emulator; called by
# .github/workflows/bench-keyboards.yml. Kaon's debug app and its test APK (which holds the harness) must be built.
#
#   tools/bench/h2h_run.sh <name> <package> <apk file or "-"> <output dir> [swipe]
#
# Writes <output dir>/h2h.txt (the "KaonH2H <metric> <value>" lines), meta.txt (package, version, APK checksum), and the
# instrumentation output and log for reading when something went wrong. Never fails the job: a keyboard the harness cannot
# drive is reported as partial by tools/bench/h2h_collect.py.
set -u
name="$1"; pkg="$2"; apk="$3"; out="$4"; mode="${5:-}"
mkdir -p "$out"
adb install -r -g app/build/outputs/apk/debug/app-debug.apk > "$out/install.txt" 2>&1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >> "$out/install.txt" 2>&1
if [ "$apk" != "-" ]; then
  adb install -r -g "$apk" >> "$out/install.txt" 2>&1 || echo "install of $apk failed" >> "$out/install.txt"
fi
adb shell settings put secure show_ime_with_hard_keyboard 1
version=$(adb shell dumpsys package "$pkg" | grep -m1 -o 'versionName=[^ ]*' | cut -d= -f2 | tr -d '\r')
code=$(adb shell dumpsys package "$pkg" | grep -m1 -o 'versionCode=[0-9]*' | cut -d= -f2 | tr -d '\r')
{
  echo "name $name"
  echo "package $pkg"
  echo "version ${version:-unknown}"
  echo "version_code ${code:-unknown}"
  if [ "$apk" != "-" ]; then echo "apk_sha256 $(sha256sum "$apk" | cut -d' ' -f1)"; fi
  echo "mode ${mode:-typing}"
} > "$out/meta.txt"
extra=()
if [ "$mode" = "swipe" ]; then extra=(-e kaonH2HSwipe true); fi
adb logcat -c
adb shell am instrument -w -r \
  -e class io.github.namanwtf.kaon.e2e.HeadToHeadBench \
  -e kaonH2HPackage "$pkg" "${extra[@]}" \
  -e timeout_msec 5400000 \
  io.github.namanwtf.kaon.debug.test/androidx.test.runner.AndroidJUnitRunner > "$out/instrument.txt" 2>&1
adb logcat -d -s KaonH2H:I > "$out/logcat.txt" 2>&1 || true
# logcat prints "I KaonH2H: KaonH2H <metric> <value>"-like lines: keep from the second marker on
grep -o 'KaonH2H [^ :][^ ]* .*' "$out/logcat.txt" | tr -d '\r' > "$out/h2h.txt" || true
echo "--- $name ($pkg $version) ---"
cat "$out/h2h.txt"
# the sentences the harness found wrong (HeadToHeadBench.detail), in the job log too
grep -o 'detail .*' "$out/logcat.txt" | tr -d '\r' || true
grep -m1 -A20 -E "There was|Exception|Error" "$out/instrument.txt" || tail -5 "$out/instrument.txt"
exit 0
