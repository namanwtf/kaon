#!/usr/bin/env python3
"""Fail if a Kaon APK could reach the network, track the user, or run in the background.

Usage: privacy_check.py [--aapt2 PATH] [--allow PERMISSION]... APK...

Checks, per APK:
  * the permission list contains only the permissions in ALLOWED_PERMISSIONS
    (no INTERNET, no ACCESS_NETWORK_STATE, no WAKE_LOCK, no FOREGROUND_SERVICE ...);
  * no analytics / crash-reporting / ad SDK class names appear in the dex files.
"""
import argparse
import glob
import os
import re
import subprocess
import sys
import zipfile

# The keyboard needs nothing but vibration. Anything else (the Kaon Voice add-on's microphone, for
# example) must be allowed explicitly per run with --allow, so a regression cannot slip through.
ALLOWED_PERMISSIONS = {
    "android.permission.VIBRATE",
}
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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--aapt2")
    ap.add_argument("--allow", action="append", default=[], help="extra permission to allow")
    ap.add_argument("apks", nargs="+")
    args = ap.parse_args()
    aapt2 = find_aapt2(args.aapt2)
    allowed = ALLOWED_PERMISSIONS | set(args.allow)
    failed = False
    for apk in args.apks:
        problems = []
        for perm in sorted(permissions(aapt2, apk)):
            if perm not in allowed and not DYNAMIC_RECEIVER.search(perm):
                problems.append(f"permission not allowed: {perm}")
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
