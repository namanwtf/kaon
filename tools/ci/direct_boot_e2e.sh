#!/usr/bin/env bash
# Kaon before the first unlock after a restart, on a running emulator (docs/PRIVACY.md, "Before the first unlock after a
# restart"). Installs the debug APK, selects Kaon, gives it a few settings, locks the phone with a password and restarts it:
#
#   1. "Work before first unlock after a restart" on (the default): the copy in device-protected storage holds only look and
#      layout settings; after the restart the user is still locked (credential-encrypted storage not readable), Kaon is the
#      keyboard on the lock screen's password box, its process runs and nothing crashed or opened credential-encrypted storage
#      (the debug build throws if it did, see directboot/AppStorage.kt); the password typed into that box unlocks the phone,
#      the same Kaon process goes on (no restart) and types in an app afterwards.
#   2. Off: the copy holds only the switch; after the restart another keyboard is the one on the lock screen, and after the
#      unlock Kaon is the keyboard again (as with 0.1.25).
#
# usage: tools/ci/direct_boot_e2e.sh path/to/app-debug.apk [output dir]
# Needs `adb` with one device (an emulator: it is restarted twice), and python3. Exits 1 on any failure; the logs, the copy
# and pictures of the lock screen are written to the output dir.
set -uo pipefail

apk="${1:?usage: $0 apk [outdir]}"
out="${2:-app/build/e2e/direct-boot}"
mkdir -p "$out"
here="$(cd "$(dirname "$0")" && pwd)"

pkg=io.github.namanwtf.kaon.debug
ime="$pkg/io.github.namanwtf.kaon.ime.KaonInputMethodService"
password=kaon1234
copy_path="/data/user_de/0/$pkg/shared_prefs/kaon_before_unlock.xml"
# the only keys that may ever be in the copy (BeforeUnlock.COPIED and the switch; BeforeUnlockTest checks the same list)
allowed=" enabled_layouts current_layout number_row top_row_number_hints key_height_percent key_label_size one_handed one_handed_side big_screen_width split_keyboard split_repeat_middle split_gap theme_mode dynamic_color amoled_black keyboard_theme key_borders key_corners key_gap key_preview haptics_enabled vibration_strength key_sound sound_volume long_press_delay_ms work_before_unlock "
failures=0

fail() { echo "::error::direct boot: $*"; failures=$((failures + 1)); }
log() { echo "[direct-boot] $*"; }

# Prints the evidence (and returns 0) when the log file $1 shows a crash of the app. With "reclaimed": a process of Kaon
# that Android ends (it handed the field over and sits idle in the cache) is not a crash, so the lines saying only that the
# process died are left out; a crash still shows as FATAL EXCEPTION, am_crash or a signal.
crashed() {
  if [ "${2:-}" = reclaimed ]; then
    grep -v -E "am_proc_died: .*$pkg|Process $pkg \(pid [0-9]+\) has died" "$1" | python3 -I "$here/crash_patterns.py" "$pkg"
    [ "${PIPESTATUS[1]}" -eq 1 ]
  else
    python3 -I "$here/crash_patterns.py" "$pkg" < "$1"
    [ $? -eq 1 ]
  fi
}

# The log from the start of the phone, streamed to a file from the moment adb sees the emulator again: the one-time lines of
# the keyboard's first start (and of the system starting it) are kept even if logd's ring buffers turn over before they are
# read. logcat is started again if it ends early (logd not up yet); the lines it gives twice do no harm.
boot_log=""
boot_log_pid=""
start_boot_log() {
  stop_boot_log
  boot_log="$out/boot-$1.txt"
  : > "$boot_log"
  ( while :; do adb logcat -b all 2>/dev/null; sleep 1; done ) >> "$boot_log" &
  boot_log_pid=$!
}
stop_boot_log() {
  [ -n "$boot_log_pid" ] || return 0
  local kids
  kids="$(pgrep -P "$boot_log_pid" 2>/dev/null)"
  kill "$boot_log_pid" 2>/dev/null
  [ -z "$kids" ] || kill $kids 2>/dev/null
  wait "$boot_log_pid" 2>/dev/null
  boot_log_pid=""
}

# The whole log of this start of the phone so far, into $1: what was streamed since the start, then what logd still holds.
locked_log() {
  { cat "$boot_log"; adb logcat -d -b all 2>/dev/null; } > "$1"
  stop_boot_log
}

# "pid:start time" of Kaon's process (pidof, else the process list), empty when it does not run.
process_id() {
  local pid
  pid="$(adb shell pidof "$pkg" 2>/dev/null | tr -d '\r' | awk '{print $1}')"
  [ -n "$pid" ] || pid="$(adb shell ps -A -o PID,NAME 2>/dev/null | tr -d '\r' | awk -v p="$pkg" '$2 == p {print $1; exit}')"
  [ -n "$pid" ] || return 0
  echo "$pid:$(adb shell cat "/proc/$pid/stat" 2>/dev/null | tr -d '\r' | awk '{print $22}')"
}

# RUNNING_LOCKED (credential-encrypted storage not unlocked yet), RUNNING_UNLOCKED, ...
user_state() {
  local s
  s="$(adb shell am get-started-user-state 0 2>/dev/null | tr -d '\r' | grep -o -E 'RUNNING_[A-Z_]+' | head -1)"
  [ -n "$s" ] || s="$(adb shell dumpsys user 2>/dev/null | tr -d '\r' | grep -o -E 'RUNNING_[A-Z_]+' | head -1)"
  echo "$s"
}

# the keyboard the system has bound now (also before the first unlock, when the settings are not written)
current_ime() {
  adb shell dumpsys input_method 2>/dev/null | tr -d '\r' | grep -o -E '(mCurMethodId|mCurId|getSelectedMethodId\(\))=[^ ]+' | head -1 | sed 's/^[^=]*=//'
}

keyboard_shown() {
  adb shell dumpsys input_method 2>/dev/null | grep -qE "mInputShown=true|isInputShown=true|mImeWindowVis=0x[1-9a-f]"
}

wait_keyboard() {
  for _ in $(seq 1 30); do keyboard_shown && return 0; sleep 1; done
  return 1
}

wait_boot() {
  adb wait-for-device
  start_boot_log "$1"
  for _ in $(seq 1 180); do
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && return 0
    sleep 2
  done
  return 1
}

read_copy() { adb shell run-as "$pkg" cat "$copy_path" 2>/dev/null | tr -d '\r'; }

# Fails unless the copy holds only allowed keys; sets copy_keys (sorted, each followed by a space).
copy_keys=""
check_copy() {
  local what="$1" k
  read_copy > "$out/copy-$what.xml"
  copy_keys="$(grep -o -E 'name="[^"]+"' "$out/copy-$what.xml" | sed 's/name="//; s/"$//' | sort | tr '\n' ' ')"
  log "$what: the copy in device-protected storage holds: ${copy_keys:-nothing}"
  for k in $copy_keys; do
    case "$allowed" in *" $k "*) ;; *) fail "$what: '$k' is in the copy in device-protected storage" ;; esac
  done
}

# Enables and selects Kaon (again after a force-stop: Android then resets the selected keyboard to its default one).
select_kaon() {
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    adb shell ime enable "$ime" > /dev/null 2>&1
    adb shell ime set "$ime" > /dev/null 2>&1
    [ "$(adb shell settings get secure default_input_method | tr -d '\r')" = "$ime" ] && return 0
    sleep 2
  done
  fail "could not select Kaon"
}

# What the log says about the app and the keyboards, in the job's own output (for a failure).
diag() {
  log "--- $1: log lines of the app, crashes and the input method service ---"
  adb logcat -d -b all 2>/dev/null | tr -d '\r' | grep -E "FATAL| E AndroidRuntime|KaonStorage|KaonDirectBoot|LockedStorage|InputMethodManagerService|$pkg" \
    | grep -v -E "SystemServerTiming|SystemServerInitThreadPool| [DIV] AndroidRuntime" | tail -40
  log "--- $1: input method state ---"
  adb shell dumpsys input_method 2>/dev/null | tr -d '\r' | grep -E "mCurMethodId|mCurId|mInputShown|mSystemReady|mBoundToMethod|mCurClient|mCurFocusedWindow" | head -12
}

# Writes the app's settings file while the app is stopped (a debuggable app: run-as).
write_settings() {
  adb shell am force-stop "$pkg"
  adb push "$1" /data/local/tmp/kaon-direct-boot-prefs.xml > /dev/null
  adb shell run-as "$pkg" mkdir -p shared_prefs
  adb shell run-as "$pkg" cp /data/local/tmp/kaon-direct-boot-prefs.xml shared_prefs/kaon_prefs.xml \
    || adb shell "run-as $pkg sh -c 'cat > shared_prefs/kaon_prefs.xml'" < "$1"
  adb shell rm -f /data/local/tmp/kaon-direct-boot-prefs.xml
  select_kaon
}

# Opens the debug app's text box, so that the keyboard starts (and writes the copy) and is shown.
open_editor() {
  adb shell am start -W -n "$pkg/io.github.namanwtf.kaon.testing.EditorTestActivity" > /dev/null
  wait_keyboard
}

# Waits up to 20 s until the copy holds [needle].
wait_copy() {
  for _ in $(seq 1 20); do read_copy | grep -q -- "$1" && return 0; sleep 1; done
  return 1
}

restart_locked() {
  log "restarting the emulator"
  # bigger log buffers, kept over the restart where the image allows it (the streamed boot log does not depend on it)
  adb logcat -G 16M > /dev/null 2>&1 || true
  adb shell setprop persist.logd.size 16M > /dev/null 2>&1 || true
  local kept
  kept="$(adb shell getprop persist.logd.size | tr -d '\r')"
  log "$1: log buffers over the restart: ${kept:-not settable from adb shell on this image (the emulator sets its own size at boot; the streamed boot log does not depend on it)}"
  adb reboot
  if ! wait_boot "$1"; then fail "$1: the emulator did not come back after the restart"; return 1; fi
  # (the log is not cleared, and is streamed to a file from the start of the phone: the keyboard's very first start is in it)
  log "$1: back up; crypto type $(adb shell getprop ro.crypto.type | tr -d '\r'), user state $(user_state)"
  if [ "$(user_state)" != RUNNING_LOCKED ]; then
    fail "$1: the user is not locked after the restart ($(user_state)): nothing before the first unlock can be checked here"
    return 1
  fi
  # wake up and bring up the password box (the bouncer): the steps that brought it up with its keyboard on 6fb3d2d6
  adb shell input keyevent KEYCODE_WAKEUP
  sleep 2
  adb shell wm dismiss-keyguard
  adb shell input keyevent KEYCODE_MENU
  return 0
}

# The lock screen's password box as the accessibility tree has it (one line: its focus and how many characters it holds),
# empty when there is none on the screen.
password_box() {
  adb shell uiautomator dump /data/local/tmp/kaon-ui.xml > /dev/null 2>&1 || return 0
  adb shell cat /data/local/tmp/kaon-ui.xml 2>/dev/null | tr -d '\r' | grep -o '<node [^>]*password="true"[^>]*>' | head -1 \
    | grep -o -E '(text|resource-id|focused)="[^"]*"' | tr '\n' ' '
}

# Taps the middle of the lock screen's password box, as a person would when no keyboard is shown (its bounds from one
# uiautomator dump). 1 when the box was not found.
tap_password_box() {
  local b
  adb shell uiautomator dump /data/local/tmp/kaon-ui.xml > /dev/null 2>&1 || return 1
  b="$(adb shell cat /data/local/tmp/kaon-ui.xml 2>/dev/null | tr -d '\r' | grep -o '<node [^>]*password="true"[^>]*>' | head -1 \
    | grep -o -E 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | grep -o -E '[0-9]+' | tr '\n' ' ')"
  set -- $b
  [ $# -eq 4 ] || return 1
  adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}

keyguard_showing() {
  adb shell dumpsys window 2>/dev/null | tr -d '\r' | grep -q -E 'isKeyguardShowing=true|mKeyguardShowing=true|KeyguardShowing=true' && return 0
  adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -q -E 'mKeyguardShowing=true|keyguardShowing=true'
}

# Brings the lock screen's password box (the bouncer) up again when no keyboard is shown on it, without uiautomator (each
# dump starts a VM, slow on the emulator): wake, dismiss the keyguard, the menu key; up to about 20 s.
bouncer() {
  for _ in 1 2 3 4; do
    keyboard_shown && return 0
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell wm dismiss-keyguard
    adb shell input keyevent KEYCODE_MENU
    for _ in 1 2 3 4 5; do keyboard_shown && return 0; sleep 1; done
  done
  return 1
}

# Before typing the password: when the lock screen's password box is not focused (the emulator's lock screen sometimes
# falls back to the notification shade while it waits, and then the typed keys go nowhere), swipe the lock screen up and tap
# the box, as a person would. Only the typing is helped: whether Kaon was shown on the lock screen is checked before.
focus_password_box() {
  local box size w h
  box="$(password_box)"
  case "$box" in *'focused="true"'*) return 0 ;; esac
  if [ -z "$box" ]; then
    size="$(adb shell wm size 2>/dev/null | tr -d '\r' | grep -o -E '[0-9]+x[0-9]+' | tail -1)"
    w="${size%x*}"; h="${size#*x}"
    if [ -n "$w" ] && [ -n "$h" ]; then
      adb shell input swipe $((w / 2)) $((h * 9 / 10)) $((w / 2)) $((h * 3 / 10)) 300
      sleep 2
    fi
  fi
  if tap_password_box; then
    sleep 2
    log "unlock, try $1: the password box was not focused: tapped it [$(password_box)]"
  else
    log "unlock, try $1: the password box was not focused and could not be found to tap"
  fi
}

# What the log says about the lock screen and the injected keys, in the job's own output (for an unlock that did not work).
unlock_diag() {
  log "--- the lock screen: password box [$(password_box)], keyguard $(keyguard_showing && echo shown || echo gone), focus: $(adb shell dumpsys window 2>/dev/null | tr -d '\r' | grep -m1 -E 'mCurrentFocus' | sed 's/^ *//')"
  adb logcat -d -b all 2>/dev/null | tr -d '\r' \
    | grep -i -E 'LockSettings|KeyguardSecurity|KeyguardPassword|KeyguardViewMediator|KeyguardUpdateMonitor|PasswordTextView|BouncerView|InputDispatcher|PrimaryBouncer|AuthenticationRequired|credential' \
    | tail -30
}

# Types the password with key events into the lock screen's password box, Enter, and waits for the user to be unlocked.
# 0: the typed password unlocked the phone. The box is emptied before each try (a key typed before the box was ready may be in
# it), what it holds is logged, and the injection is tried up to three times (an emulator under load may drop injected keys;
# each try is a real attempt in the box, and a wrong one would count as one). 1: not by typing; locksettings unlocked the
# user's storage instead (a failure for the caller: only the rest of the checks can go on). 2: not unlocked at all.
unlock() {
  local try
  for try in 1 2 3; do
    bouncer || log "unlock, try $try: no keyboard is shown on the password box (typing anyway: the keys go to the focused box)"
    focus_password_box "$try"
    adb shell input keyevent KEYCODE_MOVE_END $(for _ in $(seq 1 16); do printf 'KEYCODE_DEL '; done)
    adb shell input text "$password"
    sleep 1
    log "unlock, try $try: typed into the password box [$(password_box)]"
    adb shell input keyevent KEYCODE_ENTER
    for _ in $(seq 1 15); do [ "$(user_state)" = RUNNING_UNLOCKED ] && return 0; sleep 2; done
    log "unlock, try $try: still $(user_state)"
    unlock_diag
  done
  # the password typed into the lock screen's box must unlock the phone: unlocking another way only lets the rest go on
  adb shell locksettings verify --old "$password" > /dev/null 2>&1
  for _ in $(seq 1 15); do [ "$(user_state)" = RUNNING_UNLOCKED ] && return 1; sleep 2; done
  return 2
}

# After an unlock the lock screen must be gone before an app is opened (behind it an app is paused and shows no keyboard).
# After a typed unlock it goes by itself; after locksettings the lock screen still asks for the password, so the password
# is removed (set again before the next restart) and the lock screen dismissed, only so that the rest can be checked.
password_set=1
past_keyguard() {
  local how="$1"
  if [ "$how" != 0 ] && [ "$password_set" = 1 ]; then
    adb shell locksettings clear --old "$password" > /dev/null 2>&1 && password_set=0
  fi
  for _ in $(seq 1 15); do
    keyguard_showing || return 0
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell wm dismiss-keyguard > /dev/null 2>&1
    sleep 2
  done
  return 1
}

cleanup() {
  stop_boot_log
  [ "$password_set" = 1 ] && adb shell locksettings clear --old "$password" > /dev/null 2>&1 || true
  adb shell dumpsys input_method > "$out/dumpsys-input-method.txt" 2>&1 || true
}
trap cleanup EXIT

adb wait-for-device
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard

log "installing $apk"
adb uninstall "$pkg" > /dev/null 2>&1 || true
adb install -r "$apk" || { fail "adb install failed"; exit 1; }
select_kaon
log "default keyboard: $(adb shell settings get secure default_input_method | tr -d '\r'); enabled: $(adb shell ime list -s | tr -d '\r' | tr '\n' ' ')"

# ---- 1: on (the default) ----------------------------------------------------------------------------------------------
# a look and layout the user chose, and private choices that must never reach the copy
cat > "$out/prefs-on.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="enabled_layouts">en_qwerty,de_qwertz</string>
    <string name="current_layout">en_qwerty</string>
    <int name="key_height_percent" value="125" />
    <string name="theme_mode">dark</string>
    <boolean name="remember_app_language" value="true" />
    <boolean name="learn_personal" value="true" />
    <boolean name="clipboard_suggest" value="true" />
</map>
EOF
write_settings "$out/prefs-on.xml"
adb logcat -c
open_editor || fail "on: the keyboard did not show in the app"
[ "$(current_ime)" = "$ime" ] || fail "on: Kaon is not the keyboard in the app before the restart (current: $(current_ime))"
wait_copy key_height_percent || fail "on: the look and layout settings were not copied to device-protected storage"
check_copy on
for k in enabled_layouts key_height_percent theme_mode; do
  case " $copy_keys" in *" $k "*) ;; *) fail "on: '$k' (set by the user) is not in the copy: $copy_keys" ;; esac
done
for k in remember_app_language learn_personal clipboard_suggest; do
  case " $copy_keys" in *" $k "*) fail "on: the private setting '$k' is in the copy" ;; esac
done
grep -q 'name="work_before_unlock" value="true"' "$out/copy-on.xml" || fail "on: the switch is not in the copy"
[ "$failures" -eq 0 ] || diag "on, before the restart"
adb shell input keyevent KEYCODE_HOME
adb shell locksettings set-password "$password" || fail "could not set a password"

if restart_locked on; then
  shown=0
  # the process as soon as the phone is back (before any wait), and again when Kaon is seen on the lock screen
  early="$(process_id)"
  before=""
  for i in $(seq 1 30); do
    if keyboard_shown && [ "$(current_ime)" = "$ime" ]; then shown=1; before="$(process_id)"; break; fi
    # no keyboard on the lock screen after 15 s: bring the password box up again (once)
    [ "$i" = 15 ] && { log "on: no keyboard on the lock screen yet: bringing the password box up again"; bouncer > /dev/null; }
    sleep 1
  done
  if [ "$shown" = 0 ]; then
    # what a person does when no keyboard is shown: one tap on the box (as for the other keyboard below; the emulator's lock
    # screen sometimes shows no keyboard until then, whichever keyboard it is)
    if tap_password_box; then log "on: no keyboard shown after 30 s (current: $(current_ime)): tapped the password box once"
    else log "on: no keyboard shown after 30 s (current: $(current_ime)) and the password box was not found to tap"; fi
    for _ in $(seq 1 10); do
      if keyboard_shown && [ "$(current_ime)" = "$ime" ]; then shown=2; before="$(process_id)"; break; fi
      sleep 1
    done
    [ "$shown" = 2 ] && echo "::warning::direct boot: on: Kaon was shown on the lock screen only after a tap on the password box"
  fi
  [ -n "$before" ] || before="$(process_id)"
  log "on: Kaon's process when the phone was back: ${early:-none}; when looked for on the lock screen: ${before:-none}"
  if [ -n "$early" ] && [ -n "$before" ] && [ "$early" != "$before" ]; then fail "on: Kaon's process changed before the unlock ($early -> $before)"; fi
  adb shell screencap -p /data/local/tmp/kaon-locked.png && adb pull /data/local/tmp/kaon-locked.png "$out/on-lock-screen.png" > /dev/null 2>&1
  log "on, before the unlock: keyboard $(current_ime), shown $(case $shown in 1) echo yes ;; 2) echo "only after a tap" ;; *) echo no ;; esac), process $before, user $(user_state)"
  [ "$shown" != 0 ] || fail "on: Kaon is not the keyboard shown on the lock screen before the first unlock, also after a tap (current: $(current_ime))"
  [ -n "$before" ] || fail "on: Kaon's process is not running before the first unlock"
  [ "$(user_state)" = RUNNING_LOCKED ] || fail "on: the user was unlocked before the password was typed"
  [ "$failures" -eq 0 ] || diag "on, before the unlock"
  locked_log "$out/logcat-on-locked.txt"
  if crashed "$out/logcat-on-locked.txt"; then fail "on: crash before the unlock (log read from the start of the phone)"; fi
  if grep -q "KaonStorage" "$out/logcat-on-locked.txt"; then fail "on: credential-encrypted storage was asked for before the unlock: $(grep -m3 KaonStorage "$out/logcat-on-locked.txt")"; fi
  grep -q "KaonDirectBoot.*working with the copy" "$out/logcat-on-locked.txt" || fail "on: the keyboard did not say it started for before the unlock with the copy"
  [ "$(adb shell pidof "$pkg" | tr -d '\r' | wc -w)" -le 1 ] || fail "on: more than one process of Kaon"
  unlock; how=$?
  case $how in
    0) log "on: the password typed into the lock screen's box unlocked the phone" ;;
    1) fail "on: the password typed into the lock screen's box did not unlock the phone (locksettings did)" ;;
    *) fail "on: the phone could not be unlocked" ;;
  esac
  past_keyguard "$how" || fail "on: the lock screen is still shown after the unlock"
  sleep 3
  after="$(process_id)"
  log "on, after the unlock: keyboard $(current_ime), process $before -> $after"
  if [ -n "$before" ] && [ "$before" != "$after" ]; then fail "on: Kaon's process changed over the unlock ($before -> $after): it died and was restarted"; fi
  adb logcat -c
  open_editor || fail "on: the keyboard did not show in an app after the unlock"
  [ "$(current_ime)" = "$ime" ] || fail "on: Kaon is not the keyboard after the unlock (current: $(current_ime))"
  adb shell input keyevent KEYCODE_HOME
  adb logcat -d -b all > "$out/logcat-on-unlocked.txt"
  if crashed "$out/logcat-on-unlocked.txt"; then fail "on: crash after the unlock"; fi
  check_copy on-after
fi

# ---- 2: off ---------------------------------------------------------------------------------------------------------------
cat > "$out/prefs-off.xml" <<'EOF'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="enabled_layouts">en_qwerty,de_qwertz</string>
    <int name="key_height_percent" value="125" />
    <string name="theme_mode">dark</string>
    <boolean name="work_before_unlock" value="false" />
</map>
EOF
write_settings "$out/prefs-off.xml"
adb logcat -c
open_editor || fail "off: the keyboard did not show in the app"
[ "$(current_ime)" = "$ime" ] || fail "off: Kaon is not the keyboard in the app before the restart (current: $(current_ime))"
wait_copy 'name="work_before_unlock" value="false"' || fail "off: the switch was not written to device-protected storage"
check_copy off
[ "$copy_keys" = "work_before_unlock " ] || fail "off: the copy must hold only the switch, it holds: $copy_keys"
adb shell input keyevent KEYCODE_HOME

# (set again when it was removed to get past the lock screen after an unlock that was not typed)
if [ "$password_set" != 1 ]; then
  if adb shell locksettings set-password "$password" > /dev/null; then password_set=1; else fail "could not set the password again"; fi
fi
other="$(adb shell ime list -s | tr -d '\r' | grep -v "^$pkg/" | head -1)"
if [ -z "$other" ]; then
  log "off: no other keyboard is enabled on this emulator: Kaon stays with its defaults (DirectBootServiceTest covers it)"
elif restart_locked off; then
  off_shown=0
  for i in $(seq 1 30); do
    cur="$(current_ime)"; [ -n "$cur" ] && [ "$cur" != "$ime" ] && keyboard_shown && { off_shown=1; break; }
    [ "$i" = 15 ] && { log "off: no keyboard on the lock screen yet: bringing the password box up again"; bouncer > /dev/null; }
    sleep 1
  done
  if [ "$off_shown" = 1 ]; then
    log "off: the other keyboard was shown on the password box without a tap"
  else
    # what a person does when no keyboard is shown: one tap on the box
    if tap_password_box; then log "off: no keyboard shown after 30 s (current: $(current_ime)): tapped the password box once"
    else log "off: no keyboard shown after 30 s (current: $(current_ime)) and the password box was not found to tap"; fi
    for _ in $(seq 1 10); do
      cur="$(current_ime)"; [ -n "$cur" ] && [ "$cur" != "$ime" ] && keyboard_shown && { off_shown=2; break; }
      sleep 1
    done
    # a known limit, not a silent pass: the hand-over is made once Kaon's keyboard is shown, so this should not happen
    [ "$off_shown" = 2 ] && echo "::warning::direct boot: off: the other keyboard was shown on the lock screen only after a tap on the password box (known limit)"
  fi
  adb shell screencap -p /data/local/tmp/kaon-locked.png && adb pull /data/local/tmp/kaon-locked.png "$out/off-lock-screen.png" > /dev/null 2>&1
  log "off, before the unlock: keyboard $(current_ime), shown $(case $off_shown in 1) echo yes ;; 2) echo "only after a tap" ;; *) echo no ;; esac)"
  [ "$(current_ime)" != "$ime" ] && [ -n "$(current_ime)" ] || fail "off: Kaon did not hand the lock screen to another keyboard (current: $(current_ime))"
  [ "$off_shown" != 0 ] || fail "off: no other keyboard was shown on the lock screen's password box, also after a tap (current: $(current_ime))"
  [ "$failures" -eq 0 ] || diag "off, before the unlock"
  locked_log "$out/logcat-off-locked.txt"
  # Kaon started before the unlock, read the switch (off) and handed the field over; its idle process may be reclaimed
  grep -q -E "am_proc_start: .*$pkg" "$out/logcat-off-locked.txt" || fail "off: Kaon was not started before the unlock (it must read the switch itself)"
  grep -q "KaonDirectBoot.*switch off, handing over" "$out/logcat-off-locked.txt" || fail "off: the keyboard did not say it read the switch (off) before the unlock"
  if crashed "$out/logcat-off-locked.txt" reclaimed; then fail "off: crash before the unlock (log read from the start of the phone)"; fi
  if grep -q "KaonStorage" "$out/logcat-off-locked.txt"; then fail "off: credential-encrypted storage was asked for before the unlock: $(grep -m3 KaonStorage "$out/logcat-off-locked.txt")"; fi
  unlock; how=$?
  case $how in
    0) log "off: the password typed into the lock screen's box unlocked the phone" ;;
    1) fail "off: the password typed into the lock screen's box did not unlock the phone (locksettings did)" ;;
    *) fail "off: the phone could not be unlocked" ;;
  esac
  past_keyguard "$how" || fail "off: the lock screen is still shown after the unlock"
  sleep 3
  adb logcat -c
  open_editor || fail "off: no keyboard showed in an app after the unlock"
  log "off, after the unlock: keyboard $(current_ime), default $(adb shell settings get secure default_input_method | tr -d '\r')"
  [ "$(current_ime)" = "$ime" ] || fail "off: Kaon is not the keyboard again after the unlock (current: $(current_ime))"
  [ "$(adb shell settings get secure default_input_method | tr -d '\r')" = "$ime" ] || fail "off: the selected keyboard is no longer Kaon after the unlock"
  adb shell input keyevent KEYCODE_HOME
  adb logcat -d -b all > "$out/logcat-off-unlocked.txt"
  if crashed "$out/logcat-off-unlocked.txt" reclaimed; then fail "off: crash after the unlock"; fi
fi

if [ "$failures" -ne 0 ]; then diag "at the end"; log "FAILED ($failures)"; exit 1; fi
log "ok"
