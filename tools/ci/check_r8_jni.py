#!/usr/bin/env python3
"""The minified (R8) app can still call the downloaded translation engine: a static check, no emulator.

libkaontranslate.so finds its Java side by name: each `Java_io_github_namanwtf_kaon_translateengine_BergamotNative_<m>` it
exports is the native method <m> of that class. R8 renames and drops what nothing keeps (and its mapping file leaves out the
members it kept as they were), so this reads the APK's dex itself with the SDK's dexdump: the class must be there under its
own name, with a native method of each name the library exports a JNI symbol for (translateengine/consumer-rules.pro keeps
them). A runtime load of the downloaded engine by the minified APK itself is not done here (it would need the app to
download it); TranslationEngineDeviceTest loads it in the debug build on the emulators.

Usage: check_r8_jni.py APK LIBRARY.so   (dexdump: $ANDROID_HOME/build-tools/<newest>/dexdump, or --dexdump PATH)
"""
import argparse
import glob
import os
import re
import subprocess
import sys
import tempfile
import zipfile

CLASS = "io.github.namanwtf.kaon.translateengine.BergamotNative"
DESCRIPTOR = "L" + CLASS.replace(".", "/") + ";"
PREFIX = "Java_" + CLASS.replace("_", "_1").replace(".", "_") + "_"


def find_dexdump(explicit):
    if explicit:
        return explicit
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    found = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", "dexdump")),
                   key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", p.split(os.sep)[-2])])
    if not found:
        sys.exit("error: dexdump not found under $ANDROID_HOME/build-tools")
    return found[-1]


def native_methods(dexdump, apk):
    """The native methods of CLASS in the APK's dex, or None when the class is not there under its name."""
    found = False
    natives = set()
    with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as tmp:
        for name in z.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            path = z.extract(name, tmp)
            out = subprocess.run([dexdump, path], capture_output=True, text=True, errors="replace", check=True).stdout
            inside = False
            method = None
            for line in out.splitlines():
                s = line.strip()
                if s.startswith("Class descriptor"):
                    inside = s.endswith("'" + DESCRIPTOR + "'")
                    found = found or inside
                    method = None
                elif inside and s.startswith("name") and ":" in s:
                    method = s.split(":", 1)[1].strip().strip("'")
                elif inside and s.startswith("access") and method and "NATIVE" in s:
                    natives.add(method)
    return natives if found else None


def jni_methods(library):
    out = subprocess.run(["nm", "-D", "--defined-only", library], capture_output=True, text=True, check=True).stdout
    names = set()
    for line in out.splitlines():
        parts = line.split()
        if parts and parts[-1].startswith(PREFIX):
            names.add(parts[-1][len(PREFIX):].split("__")[0])
    return names


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("apk")
    ap.add_argument("library")
    ap.add_argument("--dexdump")
    a = ap.parse_args()
    exported = jni_methods(a.library)
    if not exported:
        sys.exit("error: %s exports no JNI method of %s" % (a.library, CLASS))
    natives = native_methods(find_dexdump(a.dexdump), a.apk)
    if natives is None:
        sys.exit("error: %s has no class %s: R8 renamed or removed it (see translateengine/consumer-rules.pro)" % (a.apk, CLASS))
    missing = sorted(exported - natives)
    if missing:
        sys.exit("error: %s lost the native methods %s of %s, which the engine calls by name" % (a.apk, ", ".join(missing), CLASS))
    print("%s: %s keeps its native methods %s, the JNI symbols of %s" % (
        os.path.basename(a.apk), CLASS, ", ".join(sorted(exported)), os.path.basename(a.library)))


if __name__ == "__main__":
    main()
