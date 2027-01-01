#!/usr/bin/env bash
# Runs the MINIFIED build (the "qa" build type: R8 and resource shrinking exactly as in release) on a running emulator,
# the way a person meets it on first use: a fresh install, Kaon enabled and selected, every setting at its default,
# Kaon's own onboarding walked to the "Try it" box, a tap on the box (the keyboard opens), then keys tapped and strokes
# slid on the keyboard. Fails when the app crashed, its process was replaced, or the keyboard never showed.
#
# usage: [KAON_SWIPE_DEFAULT=on|off] tools/ci/minified_smoke.sh path/to/app-<abi>-qa.apk [output dir]
# KAON_SWIPE_DEFAULT says how the QA APK was built (-Pkaon.qaSwipeDefault, see app/build.gradle.kts): "on" (the default; the
# build CI normally uses, with swipe typing on so that the swipe model runs under R8) or "off" (the shipped default: no swipe
# model must run and ONNX Runtime must not be loaded).
# A third scenario opens Kaon's Updates screen and checks that it renders (it never taps "Check for updates": CI does not call GitHub).
# A fourth opens Voice typing and checks that the speech model's download button renders (it never taps it either), and that
# the add-on download is no longer offered to someone who does not have the add-on.
# Needs `adb` with one device, and python3. The logcat is written to <output dir>/logcat.txt whatever happens.
#
# What decides "crashed" is tools/ci/crash_patterns.py (a Java crash of the app, any native `Fatal signal`, the tombstone
# header or ActivityManager/event-log entries for the package) and a changed process id or start time of the app between
# the moment the keyboard is up and the end of the typing: a plain "is a process there" is not enough, the system
# restarts the default keyboard when it dies.
set -uo pipefail

apk="${1:?usage: $0 apk [outdir]}"
out="${2:-app/build/e2e-minified}"
mkdir -p "$out"
here="$(cd "$(dirname "$0")" && pwd)"

swipe_default="${KAON_SWIPE_DEFAULT:-on}"
pkg=io.github.namanwtf.kaon.qa
ime="$pkg/io.github.namanwtf.kaon.ime.KaonInputMethodService"
failures=0

fail() { echo "::error::$*"; failures=$((failures + 1)); }
log() { echo "[minified-smoke] $*"; }

# Prints the evidence (and returns 0) when the log shows a crash of the app.
crashed() {
  adb logcat -d -b all 2>/dev/null | python3 -I "$here/crash_patterns.py" "$pkg"
  [ "${PIPESTATUS[1]}" -eq 1 ]
}

# After a force-stop: the system binds the selected keyboard again at once, so a new process of the app can start and be ended
# again while the stop finishes, and its death is logged after the stop returns (a fixed 3 s was not always enough: a process
# started and ended that way, "has died: cch+5 CEM", was once logged after the clear and read as a crash). Wait until the
# app's process has stayed the same (or absent) for 3 checks a second apart, at most 20 s, then clear every buffer (the
# events buffer too, where am_proc_died is), so the crash check sees only what happens after. If it never settles, what the
# log held is kept (<output dir>/unsettled-N.txt) and a warning printed before the clear: that log is what would explain it.
unsettled=0
settle_and_clear_log() {
  local last="-" now same=0
  for _ in $(seq 1 20); do
    sleep 1
    now="$(adb shell pidof "$pkg" 2>/dev/null | tr -d '\r')"
    if [ "$now" = "$last" ]; then same=$((same + 1)); else same=0; last="$now"; fi
    [ "$same" -ge 2 ] && break
  done
  if [ "$same" -lt 2 ]; then
    unsettled=$((unsettled + 1))
    adb logcat -d -b all -v threadtime > "$out/unsettled-$unsettled.txt" 2>&1 || true
    echo "::warning::the app's process did not settle in 20 s after a force-stop (last pids: ${now:-none}); the log is kept in $out/unsettled-$unsettled.txt before it is cleared"
  fi
  adb logcat -b all -c
}

# "pid:start time in ticks" of the app's process (the one that runs the keyboard and the settings), or nothing
process_id() {
  local pid
  pid="$(adb shell pidof "$pkg" 2>/dev/null | tr -d '\r' | awk '{print $1}')"
  [ -n "$pid" ] || return 0
  echo "$pid:$(adb shell cat "/proc/$pid/stat" 2>/dev/null | tr -d '\r' | awk '{print $22}')"
}

# Native code of the app's own APK that the process has mapped as executable (what loading a library from the APK, or from the
# app's lib directory, looks like in /proc/<pid>/maps: the libraries are mapped out of base.apk, so the name of the library
# does not show; a mapping of the APK with the x permission is native code from it). Sets native_maps (one "count path" line
# per file) and returns 0 when the maps could be read, 1 when not. Reading needs root on the emulator (`adb root` here,
# `su` as a fallback); "could be read" is judged by libc.so, which every process has, being in them.
native_maps=""
read_native_maps() {
  local pid maps how
  pid="$(process_id | cut -d: -f1)"
  [ -n "$pid" ] || return 1
  # root only now (restarting adbd does not touch the app), so that nothing before this runs differently from a normal phone
  log "adb root: $(adb root 2>&1 | tr -d '\r' | head -1)"; adb wait-for-device
  for how in "cat /proc/$pid/maps" "su 0 cat /proc/$pid/maps" "su root cat /proc/$pid/maps"; do
    maps="$(adb shell "$how" 2>&1 | tr -d '\r')"
    if grep -q "libc.so" <<< "$maps"; then   # (here-strings: with pipefail, `echo | grep -q` fails on SIGPIPE)
      native_maps="$(grep -E ' r-xp .*/data/app/.*\.(apk|so)$' <<< "$maps" | sed 's/^.* //' | sort | uniq -c || true)"
      return 0
    fi
    echo "[minified-smoke] maps via '$how' not readable: $(echo "$maps" | head -2 | tr '\n' ' ' | cut -c1-200)" >&2
  done
  echo "[minified-smoke] adb id: $(adb shell id 2>&1 | tr -d '\r'); ro.debuggable=$(adb shell getprop ro.debuggable | tr -d '\r')" >&2
  return 1
}

# When the app's process is gone or was replaced: prints into the job log why, as far as the device can tell (the logcat files
# are in the uploaded artifact, which is not always at hand): who killed it (lmkd, ActivityManager) or how it ended, what was on
# screen and which keyboard was selected, the memory pressure, and the process's own last log lines. $1 = "pid:start" from before.
explain_death() {
  local pid="${1%%:*}" all
  all="$(adb logcat -d -b all -v threadtime 2>/dev/null)"
  echo "::group::[minified-smoke] why the app's process ended (pid ${pid:-?})"
  echo "--- kills, deaths, starts, activity and keyboard changes (last 80) ---"
  grep -E "lowmemorykiller|lmkd|killinfo|am_kill|Killing |am_proc_died|has died|Start proc|am_proc_start|ActivityTaskManager: (START|Displayed)|wm_set_resumed_activity|wm_finish_activity|wm_destroy_activity|wm_on_top_resumed_gained_called|am_focused|InputMethodManagerService|ImeTracker|ANR|not responding|Fatal signal|FATAL EXCEPTION|Abort message|tombstone" <<< "$all" | tail -80 || true
  if [ -n "$pid" ]; then
    echo "--- the process's own last lines (pid $pid, last 60) ---"
    awk -v p="$pid" '$3 == p' <<< "$all" | tail -60 || true
  fi
  echo "--- memory ---"
  adb shell cat /proc/meminfo 2>/dev/null | tr -d '\r' | grep -E "MemTotal|MemFree|MemAvailable|SwapTotal|SwapFree" || true
  echo "pressure: $(adb shell cat /proc/pressure/memory 2>/dev/null | tr -d '\r' | tr '\n' ' ')"
  echo "--- keyboard and screen now ---"
  echo "default keyboard: $(adb shell settings get secure default_input_method 2>/dev/null | tr -d '\r')"
  adb shell dumpsys window 2>/dev/null | tr -d '\r' | grep -E "mCurrentFocus|mFocusedApp" | head -4 || true
  echo "::endgroup::"
}

dump_ui() {
  local tries
  for tries in 1 2 3; do
    adb shell uiautomator dump /sdcard/kaon-ui.xml > /dev/null 2>&1
    adb pull /sdcard/kaon-ui.xml "$out/ui.xml" > /dev/null 2>&1
    # A slow emulator can put a "<process> isn't responding" dialog (seen with "System UI") over everything, which hides the
    # screen under test. Press "Wait" on it and look again. An ANR of the app itself is still found in the log by
    # crash_patterns.py ("ANR in <package>"), so this hides nothing that decides the verdict.
    if grep -q "isn.t responding" "$out/ui.xml" 2>/dev/null && wait_btn="$(python3 -I "$here/ui_find.py" "$out/ui.xml" --text Wait)"; then
      log "dismissing: $(grep -o -E 'text="[^"]*isn.t responding[^"]*"' "$out/ui.xml" | head -1)"
      tap $wait_btn; sleep 2
    else
      return 0
    fi
  done
}

tap() { adb shell input tap "$1" "$2"; }

keyboard_shown() {
  adb shell dumpsys input_method 2>/dev/null | grep -qE "mInputShown=true|isInputShown=true|mImeWindowVis=0x[1-9a-f]"
}

# polls instead of sleeping a fixed time: up to 30 s for the keyboard
wait_keyboard() {
  for i in $(seq 1 30); do
    keyboard_shown && return 0
    [ $((i % 6)) = 0 ] && dump_ui   # (also clears an "isn't responding" dialog, see dump_ui)
    sleep 1
  done
  return 1
}

adb wait-for-device
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard

log "installing $apk"
adb uninstall "$pkg" > /dev/null 2>&1 || true
adb install -r "$apk" || { fail "adb install failed"; exit 1; }
adb logcat -c

# Enable and select Kaon (the onboarding does this through system screens a script cannot drive).
for _ in 1 2 3 4 5 6 7 8 9 10; do
  adb shell ime enable "$ime" > /dev/null 2>&1
  adb shell ime set "$ime" > /dev/null 2>&1
  [ "$(adb shell settings get secure default_input_method | tr -d '\r')" = "$ime" ] && break
  sleep 2
done
log "default keyboard: $(adb shell settings get secure default_input_method | tr -d '\r')"
log "android $(adb shell getprop ro.build.version.release | tr -d '\r') (api $(adb shell getprop ro.build.version.sdk | tr -d '\r')), page size $(adb shell getconf PAGE_SIZE | tr -d '\r')"

size="$(adb shell wm size | tr -d '\r' | sed -n 's/.*: *\([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1)"
width="${size% *}"; height="${size#* }"
log "screen ${width}x${height}"

# On a big screen (a tablet, an unfolded foldable: at least 600 dp wide) Kaon's default is a keyboard at most 600 dp wide,
# centred (setting "Keyboard width on big screens"), except where the default split keyboard (Automatic, docs/BIG_SCREENS.md)
# splits it: held sideways, or near square (at most 1.3 times taller than wide). Split, the halves are at the two edges of the
# whole width and the middle is empty.
# [kx] maps a percentage of the keyboard's own width to a screen pixel. Split, 0-50 % is the left half and 50-100 % the right
# half (each half_px wide, as SplitSizing makes them), so every tap and stroke start lands on keys as on a whole keyboard and
# the strokes that go from one side to the other cross the gap. [kmid] is where the space bar's trackpad drag and the vertical
# swipe start: the middle of a whole keyboard, a little inside the right half (its piece of the space bar) when split.
density="$(adb shell wm density | tr -d '\r' | sed -n 's/.*: *\([0-9]*\).*/\1/p' | tail -1)"
kb_left=0; kb_width=$width; half_px=0; kmid=50
if [ -n "$density" ] && [ "$density" -gt 0 ]; then
  width_dp=$((width * 160 / density))
  height_dp=$((height * 160 / density))
  smallest_dp=$(( width_dp < height_dp ? width_dp : height_dp ))
  if [ "$width_dp" -ge 600 ] && [ "$smallest_dp" -ge 600 ] && { [ "$width_dp" -ge "$height_dp" ] || [ $((height_dp * 10)) -le $((width_dp * 13)) ]; }; then
    half_dp=$(( (width_dp - 48) / 2 )); [ "$half_dp" -gt 300 ] && half_dp=300
    half_px=$((half_dp * density / 160)); kmid=55
    log "big screen (${width_dp} x ${height_dp} dp): the keyboard is split across the whole width, halves of $half_px px"
  elif [ "$width_dp" -ge 600 ]; then
    kb_width=$((600 * density / 160)); kb_left=$(((width - kb_width) / 2))
    log "big screen (${width_dp} dp wide): the keyboard is $kb_width px wide, from $kb_left"
  fi
fi
kx() {
  if [ "$half_px" -gt 0 ]; then
    if [ "$1" -lt 50 ]; then echo $((half_px * $1 / 50)); else echo $((width - half_px + half_px * ($1 - 50) / 50)); fi
  else echo $((kb_left + kb_width * $1 / 100)); fi
}

# On a fresh install the microphone key is on the keyboard, and its first tap opens the voice setup screen (microphone, then
# the model download). A blind tap can land on it: then the screen is logged and closed (Back), and the keyboard brought back
# by tapping the text box again ($field, when the scenario has one). Nothing on that screen is ever tapped.
close_voice_setup() {
  dump_ui
  if grep -q -E 'Kaon needs the microphone|Download the speech model\?' "$out/ui.xml"; then
    log "a tap reached the mic key: the voice setup screen opened (its first tap on a fresh install); closing it"
    adb shell input keyevent KEYCODE_BACK; sleep 1
    if [ -n "${field:-}" ]; then tap $field; wait_keyboard || true; fi
  fi
}

# The keyboard fills the bottom of the screen. One round: tap along its letter rows, then slide long strokes along and across
# them. [offset] moves the rows by a few percent of the screen height, so that repeated rounds do not all land on the same
# pixels (the exact rows depend on the screen and the keyboard height).
exercise_keyboard() {
  local off="${1:-0}"
  local y1=$((height * (66 + off) / 100)) y2=$((height * (74 + off) / 100)) y3=$((height * (82 + off) / 100))
  for x in 10 20 30 40 50 60 70 80 90; do
    tap $(kx $x) $y1; tap $(kx $x) $y2
  done
  for x in 15 35 55 75; do tap $(kx $x) $y3; done
  close_voice_setup
  # long, slow strokes along the rows: these are swipe typing, not flicks
  adb shell input swipe $(kx 8) $y1 $(kx 92) $y1 450
  adb shell input swipe $(kx 10) $y2 $(kx 90) $y2 450
  adb shell input swipe $(kx 10) $y1 $(kx 90) $y2 400
  adb shell input swipe $(kx 20) $y2 $(kx 80) $y3 400
  adb shell input swipe $(kx 85) $y2 $(kx 15) $y2 150
  adb shell input swipe $(kx $kmid) $((height * 90 / 100)) $(kx $((kmid + 20))) $((height * 90 / 100)) 400
  adb shell input swipe $(kx $kmid) $y2 $(kx $kmid) $((height * 78 / 100)) 120
  sleep 2
  close_voice_setup
}

# The app logs one line (no user data) when the neural swipe model has really run. Polls up to $1 seconds for it.
wait_swipe_model() {
  for _ in $(seq 1 "$1"); do
    adb logcat -d -s KaonSwipe 2>/dev/null | grep -q "neural swipe model ran" && return 0
    sleep 1
  done
  return 1
}

# ---- scenario 1: Kaon's own onboarding, first run ----------------------------------------------------------------
log "scenario 1: onboarding"
adb shell am start -W -n "$pkg/io.github.namanwtf.kaon.ui.SettingsActivity" > /dev/null
field=""
for _ in $(seq 1 12); do
  dump_ui
  if field="$(python3 -I "$here/ui_find.py" "$out/ui.xml" --class EditText)"; then break; fi
  field=""
  log "screen: $(grep -o -E '(text|content-desc)="[^"]+"' "$out/ui.xml" | head -8 | tr '\n' ' ' | cut -c1-220)"
  if next="$(python3 -I "$here/ui_find.py" "$out/ui.xml" --text Next)"; then tap $next; sleep 1; else sleep 2; fi
done
before=""
swiped=0
if [ -z "$field" ]; then
  fail "never found the text box of the onboarding"
else
  log "tapping the text box at $field"
  tap $field
  if wait_keyboard; then
    log "keyboard is shown"
    before="$(process_id)"
    log "app process $before"
    # up to three rounds: the swipe model is built at the first swipe that reaches the decoder, which needs the layout and
    # the word list to be ready; give each round up to 20 s to show that it ran
    if [ "$swipe_default" = on ]; then
      for round in 0 1 2; do
        exercise_keyboard $((round * 3))
        if wait_swipe_model 20; then swiped=1; break; fi
        log "no neural swipe model line after round $((round + 1))"
      done
    else
      exercise_keyboard 0
      exercise_keyboard 3
    fi
  else
    fail "scenario 1: the keyboard did not show"
  fi
fi
after="$(process_id)"
if [ -z "$after" ]; then fail "scenario 1: the app process is gone"; explain_death "$before"
elif [ -n "$before" ] && [ "$before" != "$after" ]; then fail "scenario 1: the app process changed ($before -> $after): it died and was restarted"; explain_death "$before"
else log "scenario 1: the same process all along ($after)"; fi
adb logcat -d -b all > "$out/logcat-onboarding.txt"
if crashed; then fail "scenario 1: crash in the log"; fi
if [ -n "$field" ]; then
  if read_native_maps; then maps_ok=1; else maps_ok=0; fi
  [ "$maps_ok" = 1 ] && log "native code of the app mapped in its process: ${native_maps:-none}"
  if [ "$swipe_default" = on ]; then
    # R8 must not have broken the swipe model's native bridge: the model really ran (the app logs one line, no user data,
    # when it does). The emulator is x86_64, so this says nothing about an arm64 phone, only about the minified code.
    if [ "$swiped" = 1 ] && grep -q "KaonSwipe.*neural swipe model ran" "$out/logcat-onboarding.txt"; then log "the neural swipe model ran"
    else fail "scenario 1: the neural swipe model never ran in the minified build in three rounds ($(grep -h 'KaonSwipe' "$out/logcat-onboarding.txt" | head -3))"; fi
    # the control for the swipe-off leg: once the model ran, native code of the APK must show in the maps, or the check
    # in that leg could never fail
    if [ "$maps_ok" = 0 ]; then log "process maps are not readable here: the control for the swipe-off check could not be made"
    elif [ -z "$native_maps" ]; then fail "scenario 1: the model ran but no native code of the APK is mapped: the maps check cannot be trusted"; fi
  else
    # the shipped default: swipe typing is off, so no model line and no native code of the APK in the process (the ONNX
    # Runtime libraries are the only ones it holds that load without a path being iterated; see docs/TESTING.md)
    if grep -q "KaonSwipe" "$out/logcat-onboarding.txt"; then fail "scenario 1: swipe typing is off by default but the swipe code logged: $(grep -h 'KaonSwipe' "$out/logcat-onboarding.txt" | head -3)"
    else log "no swipe model line, as it must be with swipe typing off"; fi
    if [ "$maps_ok" = 0 ]; then fail "scenario 1: process maps are not readable here, so 'no ONNX Runtime loaded' cannot be shown"
    elif [ -n "$native_maps" ]; then fail "scenario 1: swipe typing is off by default but native code of the APK is mapped: $native_maps"
    else log "no native code of the APK is mapped in the process, so ONNX Runtime is not loaded"; fi
  fi
fi

# ---- scenario 2: a plain editor (the debug-only test screen is part of the qa build) ------------------------------------
log "scenario 2: plain editor"
field=""   # the editor focuses its own field (close_voice_setup must not tap where the onboarding's box was)
adb shell am force-stop "$pkg"
settle_and_clear_log
adb shell am start -W -n "$pkg/io.github.namanwtf.kaon.testing.EditorTestActivity" > /dev/null
before=""
if wait_keyboard; then
  log "keyboard is shown"
  before="$(process_id)"
  exercise_keyboard
else
  fail "scenario 2: the keyboard did not show"
fi
after="$(process_id)"
if [ -z "$after" ]; then fail "scenario 2: the app process is gone"; explain_death "$before"
elif [ -n "$before" ] && [ "$before" != "$after" ]; then fail "scenario 2: the app process changed ($before -> $after): it died and was restarted"; explain_death "$before"
else log "scenario 2: the same process all along ($after)"; fi
adb logcat -d -b all > "$out/logcat-editor.txt"
if crashed; then fail "scenario 2: crash in the log"; fi

# ---- scenario 3: the Updates screen (opened, never tapped: CI makes no request to GitHub) -----------------------------------
# The screen renders in the minified build with its manifest permissions and network security config, and opening it makes no
# request: Check for updates is the only thing that does, and nothing here taps it.
log "scenario 3: the Updates screen renders"
adb shell am force-stop "$pkg"
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
settle_and_clear_log
adb shell am start -W -n "$pkg/io.github.namanwtf.kaon.ui.SettingsActivity" > /dev/null
updates_shown=0
for attempt in $(seq 1 14); do
  dump_ui
  if python3 -I "$here/ui_find.py" "$out/ui.xml" --text "Check for updates" > /dev/null; then updates_shown=1; break; fi
  # a system dialog left over from the editor scenario (the input method picker, seen on API 34) covers the app: close it
  if python3 -I "$here/ui_find.py" "$out/ui.xml" --text "Choose input method" > /dev/null; then
    log "closing the input method picker that is on screen (attempt $attempt)"
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
    adb shell input keyevent KEYCODE_BACK; sleep 2; continue
  fi
  # the settings app is not on screen (it left to the launcher): start it again; setup is done or skipped by now
  if ! grep -q "package=\"$pkg\"" "$out/ui.xml"; then
    log "attempt $attempt: the settings app is not on screen, starting it again"
    adb shell am start -W -n "$pkg/io.github.namanwtf.kaon.ui.SettingsActivity" > /dev/null; sleep 2; continue
  fi
  if row="$(python3 -I "$here/ui_find.py" "$out/ui.xml" --prefix Updates)"; then
    # a row in the bottom tenth of the screen is under the gesture bar: a tap there leaves the app, so scroll it up first
    row_y="${row##* }"
    if [ "$row_y" -gt $((height * 85 / 100)) ]; then
      log "attempt $attempt: Updates is at $row, too near the bottom edge; scrolling"
      adb shell input swipe $((width / 2)) $((height * 5 / 10)) $((width / 2)) $((height * 2 / 10)) 300; sleep 1; continue
    fi
    log "attempt $attempt: tapping Updates at $row"; tap $row; sleep 2; continue
  fi
  # first run of this fresh install: the onboarding is still on screen, leave it ("Skip setup" is on every step)
  if skip="$(python3 -I "$here/ui_find.py" "$out/ui.xml" --text "Skip setup")"; then log "attempt $attempt: tapping Skip setup at $skip"; tap $skip; sleep 2; continue; fi
  # the home list can be longer than the screen; the swipe stays in the upper half so that it never lands on a keyboard
  log "attempt $attempt: $(grep -o -E 'text="[^"]+"' "$out/ui.xml" | head -4 | tr '\n' ' ' | cut -c1-160)"
  adb shell input swipe $((width / 2)) $((height * 5 / 10)) $((width / 2)) $((height * 2 / 10)) 300; sleep 1
done
if [ "$updates_shown" = 1 ]; then
  log "the Updates screen is shown: $(grep -o -E 'text="Kaon only goes online[^"]{0,60}' "$out/ui.xml" | head -1)"
  grep -q 'Kaon only goes online when you ask' "$out/ui.xml" || fail "scenario 3: the Updates screen does not say that Kaon only goes online when you ask"
else
  fail "scenario 3: could not open the Updates screen ($(grep -o -E '(text|content-desc)="[^"]+"' "$out/ui.xml" | head -8 | tr '\n' ' ' | cut -c1-220))"
fi
adb logcat -d -b all > "$out/logcat-updates.txt"
if crashed; then fail "scenario 3: crash in the log"; fi
# ---- scenario 4: Voice typing with the speech model download (opened, never tapped: CI makes no request to GitHub) ----------
# Voice typing is built in: the card "Voice typing for your languages" offers one download with its size, "Download (57 MB)" or
# the voice pack's (after 0.1.39; before, "Download speech model" on a card of its own). The emulator has no Kaon Voice add-on,
# so the add-on's download is not offered (it was, in 0.1.6).
log "scenario 4: the Voice typing screen renders with the speech model download button"
adb shell am force-stop "$pkg"
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
settle_and_clear_log
adb shell am start -W -n "$pkg/io.github.namanwtf.kaon.ui.SettingsActivity" > /dev/null
voice_shown=0
for attempt in $(seq 1 14); do
  dump_ui
  if python3 -I "$here/ui_find.py" "$out/ui.xml" --text "Voice typing for your languages" > /dev/null &&
     python3 -I "$here/ui_find.py" "$out/ui.xml" --starts "Download (" > /dev/null; then voice_shown=1; break; fi
  if python3 -I "$here/ui_find.py" "$out/ui.xml" --text "Choose input method" > /dev/null; then
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
    adb shell input keyevent KEYCODE_BACK; sleep 2; continue
  fi
  if ! grep -q "package=\"$pkg\"" "$out/ui.xml"; then
    log "attempt $attempt: the settings app is not on screen, starting it again"
    adb shell am start -W -n "$pkg/io.github.namanwtf.kaon.ui.SettingsActivity" > /dev/null; sleep 2; continue
  fi
  # on the Voice typing screen already (its title is "Voice typing" too): scroll to the button instead of tapping the title
  if python3 -I "$here/ui_find.py" "$out/ui.xml" --text "Voice typing for your languages" > /dev/null; then
    log "attempt $attempt: on the Voice typing screen, scrolling to the download button"
    adb shell input swipe $((width / 2)) $((height * 6 / 10)) $((width / 2)) $((height * 3 / 10)) 300; sleep 1; continue
  fi
  if row="$(python3 -I "$here/ui_find.py" "$out/ui.xml" --prefix "Voice typing")"; then
    # a row cut off by the bottom edge has its centre on the navigation bar, where a tap goes Home: scroll it up first
    if [ "${row##* }" -gt $((height * 88 / 100)) ]; then
      log "attempt $attempt: Voice typing is at the bottom edge ($row), scrolling"
      adb shell input swipe $((width / 2)) $((height * 6 / 10)) $((width / 2)) $((height * 3 / 10)) 300; sleep 1; continue
    fi
    log "attempt $attempt: tapping Voice typing at $row"; tap $row; sleep 2; continue
  fi
  if skip="$(python3 -I "$here/ui_find.py" "$out/ui.xml" --text "Skip setup")"; then log "attempt $attempt: tapping Skip setup at $skip"; tap $skip; sleep 2; continue; fi
  adb shell input swipe $((width / 2)) $((height * 5 / 10)) $((width / 2)) $((height * 2 / 10)) 300; sleep 1
done
if [ "$voice_shown" = 1 ]; then
  log "the Voice typing screen is shown with its download button"
  grep -q 'not set up yet' "$out/ui.xml" || fail "scenario 4: the Voice typing card does not say that voice typing is not set up yet"
  ! grep -q 'Download add-on' "$out/ui.xml" || fail "scenario 4: the add-on download is still offered to someone who does not have the add-on"
else
  fail "scenario 4: could not open the Voice typing screen with the download button ($(grep -o -E '(text|content-desc)="[^"]+"' "$out/ui.xml" | head -8 | tr '\n' ' ' | cut -c1-220))"
fi
adb logcat -d -b all > "$out/logcat-voice.txt"
if crashed; then fail "scenario 4: crash in the log"; fi
# the manifest as installed: both permissions granted at install (normal permissions), and nothing else of the network kind
log "permissions: $(adb shell dumpsys package "$pkg" | tr -d '\r' | grep -E 'android.permission.(INTERNET|REQUEST_INSTALL_PACKAGES|ACCESS_NETWORK_STATE)' | sed 's/^ *//' | sort -u | tr '\n' ' ')"

adb shell screencap -p /sdcard/kaon-final.png && adb pull /sdcard/kaon-final.png "$out/final.png" > /dev/null 2>&1
cat "$out/logcat-onboarding.txt" "$out/logcat-editor.txt" "$out/logcat-updates.txt" "$out/logcat-voice.txt" > "$out/logcat.txt"
adb shell dumpsys input_method > "$out/dumpsys-input-method.txt" 2>&1

if [ "$failures" -ne 0 ]; then log "FAILED ($failures)"; exit 1; fi
log "ok"
