#!/usr/bin/env python3
"""Fail if a Kaon APK could reach the network, track the user, or run in the background.

Usage: privacy_check.py [--aapt2 PATH] [--voice] [--allow PERMISSION]... APK...

Checks, per APK:
  * the permission list contains only the permissions in ALLOWED_PERMISSIONS
    (no INTERNET, no ACCESS_NETWORK_STATE, no WAKE_LOCK, no FOREGROUND_SERVICE ...);
  * INTERNET is never allowed, for any APK, whatever else is passed;
  * RECORD_AUDIO is allowed only for the Kaon Voice add-on, and only when --voice is given (--allow cannot
    grant it); the add-on may then declare RECORD_AUDIO and nothing else;
  * with --voice, the manifest may contain only the add-on's dictation service and its onboarding activity: no
    receivers (boot or otherwise), no providers, no other services, and no foreground-service types;
  * no analytics / crash-reporting / ad SDK class names appear in the dex files.
"""
import argparse
import glob
import os
import re
import subprocess
import sys
import zipfile

# The keyboard needs nothing but vibration. Anything else must be allowed explicitly per run with --allow,
# so a regression cannot slip through.
ALLOWED_PERMISSIONS = {
    "android.permission.VIBRATE",
}
# The Kaon Voice add-on (--voice) may use the microphone and nothing else.
VOICE_PERMISSIONS = {"android.permission.RECORD_AUDIO"}
# Never allowed, not even with --allow.
NEVER_ALLOWED = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_NETWORK_STATE",
}
# The only components the Kaon Voice add-on may declare (matched on the class name's tail, so the debug build's
# package suffix does not matter).
VOICE_COMPONENTS = {
    "service": (".service.VoiceService",),
    "activity": (".ui.OnboardingActivity",),
}
COMPONENT_KINDS = ("activity", "activity-alias", "service", "receiver", "provider")
# Package-private permission added by AndroidX for non-exported receivers.
DYNAMIC_RECEIVER = re.compile(r"\.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION$")

TRACKER_MARKERS = [
    b"com/google/firebase", b"com/google/android/gms", b"com/crashlytics", b"io/sentry",
    b"com/flurry", b"com/appsflyer", b"com/adjust/sdk", b"com/mixpanel", b"com/amplitude",
    b"com/facebook/appevents", b"ch/acra", b"org/acra", b"com/bugsnag", b"io/fabric",
]


def find_aapt2(explicit):
    if explicit:
        return explicit
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    found = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "aapt2")))
    if not found:
        sys.exit("aapt2 not found; pass --aapt2 or set ANDROID_HOME")
    return found[-1]


def permissions(aapt2, apk):
    out = subprocess.run([aapt2, "dump", "permissions", apk], capture_output=True, text=True, check=True).stdout
    perms = set()
    for line in out.splitlines():
        m = re.match(r"^(?:uses-permission|uses-permission-sdk-23)(?:-sdk-\d+)?: name='([^']+)'", line)
        if m:
            perms.add(m.group(1))
    if not perms and "uses-permission" in out:
        sys.exit(f"could not parse the permission list of {apk}")
    return perms


def permission_problems(perms, voice=False, extra=()):
    """Returns a list of problem strings for a set of declared permissions."""
    # RECORD_AUDIO can only ever be granted by --voice, never by --allow.
    granted_extra = set(extra) - NEVER_ALLOWED - VOICE_PERMISSIONS
    allowed = (VOICE_PERMISSIONS if voice else ALLOWED_PERMISSIONS) | granted_extra
    problems = []
    for perm in sorted(perms):
        if DYNAMIC_RECEIVER.search(perm):
            continue
        if perm in NEVER_ALLOWED:
            problems.append(f"network permission is never allowed: {perm}")
        elif perm == "android.permission.RECORD_AUDIO" and not voice:
            problems.append("RECORD_AUDIO is only allowed in the Kaon Voice add-on (--voice)")
        elif perm not in allowed:
            problems.append(f"permission not allowed: {perm}")
    return problems


def parse_components(xmltree):
    """Extracts (kind, android:name, {other android attributes}) of every activity/service/receiver/provider
    from the text of `aapt2 dump xmltree --file AndroidManifest.xml`."""
    comps = []
    cur = None
    for line in xmltree.splitlines():
        m = re.match(r"^\s*E: (\S+)", line)
        if m:
            cur = None
            if m.group(1) in COMPONENT_KINDS:
                cur = {"kind": m.group(1), "name": "", "attrs": {}}
                comps.append(cur)
            continue
        a = re.match(r"^\s*A: (?:http://schemas\.android\.com/apk/res/android:)?([A-Za-z0-9_.:-]+?)(?:\(0x[0-9a-f]+\))?=(.*)$", line)
        if a and cur is not None:
            value = a.group(2)
            q = re.match(r'^"(.*?)"(?: \(Raw:.*)?$', value)
            value = q.group(1) if q else value
            if a.group(1) == "name":
                cur["name"] = value
            else:
                cur["attrs"][a.group(1)] = value
    return [(c["kind"], c["name"], c["attrs"]) for c in comps]


def component_problems(components):
    """Problems with the manifest components of the Kaon Voice add-on (see VOICE_COMPONENTS)."""
    problems = []
    for kind, name, attrs in components:
        allowed = VOICE_COMPONENTS.get(kind, ())
        if not any(name.endswith(tail) for tail in allowed):
            problems.append(f"unexpected {kind} in the voice add-on: {name or '(no name)'}")
        elif "foregroundServiceType" in attrs:
            problems.append(f"foreground service type is not allowed: {name}")
    return problems


def manifest_components(aapt2, apk):
    out = subprocess.run([aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk],
                         capture_output=True, text=True, check=True).stdout
    if "E: manifest" not in out:
        sys.exit(f"could not read the manifest of {apk}")
    return parse_components(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--aapt2")
    ap.add_argument("--voice", action="store_true", help="this is the Kaon Voice add-on: RECORD_AUDIO is allowed, nothing else")
    ap.add_argument("--allow", action="append", default=[], help="extra permission to allow (never INTERNET or RECORD_AUDIO)")
    ap.add_argument("apks", nargs="+")
    args = ap.parse_args()
    aapt2 = find_aapt2(args.aapt2)
    failed = False
    for apk in args.apks:
        problems = permission_problems(permissions(aapt2, apk), voice=args.voice, extra=args.allow)
        if args.voice:
            problems += component_problems(manifest_components(aapt2, apk))
        with zipfile.ZipFile(apk) as z:
            for name in z.namelist():
                if name.endswith(".dex"):
                    data = z.read(name)
                    for marker in TRACKER_MARKERS:
                        if marker in data:
                            problems.append(f"tracker/analytics class prefix {marker.decode()} in {name}")
        if problems:
            failed = True
            print(f"FAIL {apk}")
            for p in problems:
                print("  -", p)
        else:
            print(f"ok   {apk}: {sorted(permissions(aapt2, apk))}")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
