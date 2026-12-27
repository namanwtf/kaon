#!/usr/bin/env python3
"""Fail if a Kaon APK could reach the network (beyond the keyboard's one allowed use), track the user, or run in the background.

Usage: privacy_check.py [--aapt2 PATH] [--voice | --updater | --offline] [--debug] [--allow PERMISSION]... APK...

Checks, per APK:
  * the permission list contains only the permissions in ALLOWED_PERMISSIONS
    (no ACCESS_NETWORK_STATE, no WAKE_LOCK, no FOREGROUND_SERVICE ...);
  * INTERNET and REQUEST_INSTALL_PACKAGES are allowed for exactly one thing: what the user taps in the keyboard's settings, "Check
    for updates" and "Download add-on" / "Update add-on" in Voice typing (docs/UPDATES.md; the add-on download is the same updater
    code and the same hosts, for the add-on's file). They are accepted only for the keyboard, only when --updater is given, and then
    BOTH must be declared. Never for the Kaon Voice add-on itself (--voice, which cannot be combined with --updater: the add-on
    stays offline whatever the keyboard can download), and --allow cannot grant them;
  * with --offline (the keyboard's offline edition, -Pkaon.edition=offline, docs/UPDATES.md "The offline edition"): neither INTERNET
    nor REQUEST_INSTALL_PACKAGES may be declared, no class at all may reference a network class (not even in the updater
    package), and the updater's connection class (UrlConnectionClient) must not be in the dex files: give it the minified release
    build, where R8 removed what nothing refers to. It cannot be combined with --updater or --voice;
  * with --updater: usesCleartextTraffic is "false" and a network security config forbids cleartext traffic and trusts only
    system certificate authorities;
  * network classes (java.net connections and sockets, javax.net, okhttp, android.net connectivity, WebView, DownloadManager,
    URL.openConnection) are referenced from no class of the dex files except the updater's own package
    (io.github.namanwtf.kaon.updater, only with --updater), found with the SDK's dexdump; no class of the keyboard (service,
    view, gestures, dictation, settings prefs) may reach the updater, the update glue or the Updates screen, directly or through
    any chain of helper classes (the transitive closure of the class reference graph), and the string URLs in the updater's
    classes must be https URLs to the allowed GitHub hosts;
  * no native library (.so) imports socket, connect, getaddrinfo and the like (readelf --dyn-syms; every APK, voice included,
    and with --native the loose libraries the app downloads: the translation engine, docs/TRANSLATE.md);
  * RECORD_AUDIO is allowed for the keyboard (voice typing is built in since the owner's decision of 2026-12-06,
    docs/DECISIONS.md: the microphone is opened only while the user dictates with the keyboard on screen) and for the
    Kaon Voice add-on (--voice, which may then declare RECORD_AUDIO and nothing else); --allow cannot grant it. What would
    let either record in the background is never allowed, not even with --allow: FOREGROUND_SERVICE (any type),
    SYSTEM_ALERT_WINDOW, WAKE_LOCK, RECEIVE_BOOT_COMPLETED;
  * with --voice, the manifest may contain only the add-on's dictation service and its onboarding activity: no
    receivers (boot or otherwise), no providers, no other services, and no foreground-service types;
  * for the keyboard, the manifest declares exactly: the input method service, the spell checker service (guarded by
    BIND_TEXT_SERVICE), the settings activity, voice typing's setup activity (which must not be exported), androidx start-up's
    provider (with the profile installer as its only initializer), the profile install receiver, the file provider that
    hands recorded swipes to the share sheet on the user's tap (which must not be exported and must grant access per share
    only: docs/GESTURES.md, "Recorded swipes"), and the file provider that serves the stickers, only the two sticker folders,
    to the app being typed in or picked in the share sheet (not exported, a grant per picture: docs/STICKERS.md), and nothing else (--debug adds the debug-only test and tooling activities of
    the debug build); no component of either APK has a foreground-service type;
  * only the keyboard's input method service is android:directBootAware (it runs before the first unlock after a restart,
    with nothing of the app's credential-encrypted storage, see docs/PRIVACY.md), and the application sets neither
    directBootAware nor defaultToDeviceProtectedStorage;
  * every APK sets android:allowBackup="false";
  * no analytics / crash-reporting / ad SDK class names appear in the dex files;
  * no class of ours changes the clipboard or listens to it (setPrimaryClip, clearPrimaryClip, addPrimaryClipChangedListener,
    and setText of android.content.ClipboardManager or the older android.text.ClipboardManager):
    the keyboard only reads the clipboard when it opens in a field, and, with the opt-in clipboard history, when its
    Clipboard panel opens (ime/ClipboardChip.kt, held to that by BackgroundFactsTest). Library classes are not held to it (Compose's text fields can copy text the user selects in the settings).
"""
import argparse
import glob
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

# The keyboard needs vibration, and the microphone for voice typing (built in: the owner's decision of 2026-12-06 in
# docs/DECISIONS.md; asked for on the first mic tap, used only while the user dictates). Anything else must be allowed
# explicitly per run with --allow, so a regression cannot slip through.
ALLOWED_PERMISSIONS = {
    "android.permission.VIBRATE",
    "android.permission.RECORD_AUDIO",
}
# The Kaon Voice add-on (--voice) may use the microphone and nothing else.
VOICE_PERMISSIONS = {"android.permission.RECORD_AUDIO"}
# The keyboard's user-tapped update check (--updater): it asks GitHub for the latest release, downloads the APK when the user
# taps again and hands it to Android's installer when the user taps a third time. Both permissions or neither.
UPDATER_PERMISSIONS = {"android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"}
# Never allowed, not even with --allow.
NEVER_ALLOWED = {
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_NETWORK_STATE",
    "android.permission.CHANGE_WIFI_STATE",
}
# What would let an app with the microphone keep it, or start, while the user is not looking: never allowed, not even with
# --allow. Voice typing records only while the keyboard is on screen and the user dictates.
NEVER_IN_BACKGROUND = {
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.WAKE_LOCK",
    "android.permission.RECEIVE_BOOT_COMPLETED",
}
NEVER_IN_BACKGROUND_PREFIX = "android.permission.FOREGROUND_SERVICE_"
# The only components the Kaon Voice add-on may declare (matched on the class name's tail, so the debug build's
# package suffix does not matter).
VOICE_COMPONENTS = {
    "service": (".service.VoiceService",),
    "activity": (".ui.OnboardingActivity",),
}
# The components the keyboard APK may declare. Matched on the class name's tail so the debug build's package suffix
# does not matter. Anything that is not listed here fails the check; not everything listed has to be there (see
# KEYBOARD_REQUIRED_COMPONENTS), so that a harmless dependency change does not break a release.
# The input method service: the one component that may run before the first unlock after a restart.
KEYBOARD_IME = ".ime.KaonInputMethodService"
# Kaon as Android's spell checker (docs/SPELLCHECK.md): allowed, not required; only Android may bind it (BIND_TEXT_SERVICE),
# and it is never direct boot aware.
KEYBOARD_SPELL_CHECKER = ".spell.KaonSpellCheckerService"
SPELL_CHECKER_PERMISSION = "android.permission.BIND_TEXT_SERVICE"
# Offline translation's engine (docs/TRANSLATE.md): a bound service in its own process, allowed, not required, never exported.
KEYBOARD_TRANSLATION = ".translation.TranslationService"
# Writing help's engine (docs/WRITING_HELP.md): the same, in its own process (:writing), allowed, not required, never exported.
KEYBOARD_WRITING = ".writing.WritingService"
# "Record my swipes to improve swipe typing" (docs/GESTURES.md, "Recorded swipes"): a FileProvider that serves only the file
# made when the user taps Share, to the app picked in the share sheet, for that share (grantUriPermissions). Never exported.
# Matched by its full class name (never a look-alike in another package), with the authority ${applicationId}.swipes, no
# permission or process of its own, and one meta-data: FILE_PROVIDER_PATHS, a file of exactly one <cache-path path="swipe-export/">.
KEYBOARD_SWIPE_EXPORT = "io.github.namanwtf.kaon.ime.swipe.SwipeExportProvider"
SWIPE_EXPORT_AUTHORITY_SUFFIX = ".swipes"
FILE_PROVIDER_PATHS = "android.support.FILE_PROVIDER_PATHS"
SWIPE_EXPORT_PATH = ("cache-path", "swipe-export/")
# Stickers (docs/STICKERS.md): a FileProvider that serves only the sticker pictures, to the app being typed in (rich content)
# or the app picked in the share sheet, with a read grant per picture (grantUriPermissions). Never exported. The authority is
# ${applicationId}.stickers, no permission or process of its own, and its paths file holds exactly the two sticker folders.
KEYBOARD_STICKERS = "io.github.namanwtf.kaon.keyboard.stickers.StickerProvider"
STICKERS_AUTHORITY_SUFFIX = ".stickers"
STICKERS_PATHS = [("files-path", "stickers/pack/"), ("files-path", "stickers/own/")]
# The file providers of the keyboard: class, authority suffix, the exact entries of its paths file, how messages name it.
FILE_PROVIDERS = (
    (KEYBOARD_SWIPE_EXPORT, SWIPE_EXPORT_AUTHORITY_SUFFIX, [SWIPE_EXPORT_PATH], "the swipe export provider"),
    (KEYBOARD_STICKERS, STICKERS_AUTHORITY_SUFFIX, STICKERS_PATHS, "the sticker provider"),
)
KEYBOARD_COMPONENTS = {
    "service": (KEYBOARD_IME, KEYBOARD_SPELL_CHECKER, KEYBOARD_TRANSLATION, KEYBOARD_WRITING),
    "activity": (".ui.SettingsActivity", ".ui.VoiceSetupActivity"),
    "provider": ("androidx.startup.InitializationProvider", KEYBOARD_SWIPE_EXPORT, KEYBOARD_STICKERS),
    "receiver": ("androidx.profileinstaller.ProfileInstallReceiver",),
}
# What a keyboard APK cannot work without: the input method service and the settings screen that enables it. The start-up
# provider and the profile installer's receiver come from dependencies and are only allowed, not required.
KEYBOARD_REQUIRED_COMPONENTS = {
    "service": (KEYBOARD_IME,),
    "activity": (".ui.SettingsActivity",),
}
# Components of the keyboard that only Kaon itself may start.
KEYBOARD_NOT_EXPORTED = (".ui.VoiceSetupActivity", KEYBOARD_TRANSLATION, KEYBOARD_WRITING, KEYBOARD_SWIPE_EXPORT, KEYBOARD_STICKERS)
# Added by the debug build only (--debug): the bare editor of the emulator tests, Compose's preview host and the
# empty activity of ui-test-manifest.
KEYBOARD_DEBUG_COMPONENTS = {
    "activity": (".testing.EditorTestActivity", "androidx.compose.ui.tooling.PreviewActivity", "androidx.activity.ComponentActivity"),
}
# androidx start-up initializers the keyboard may run at process start. EmojiCompat (may fetch a font from a
# system provider) and ProcessLifecycle are removed in the manifest; anything new must be reviewed.
ALLOWED_INITIALIZERS = {"androidx.profileinstaller.ProfileInstallerInitializer"}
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


def permission_problems(perms, voice=False, extra=(), updater=False, offline=False):
    """Returns a list of problem strings for a set of declared permissions."""
    if voice and updater:
        return ["--voice and --updater cannot be combined: the add-on never gets INTERNET"]
    if offline and (voice or updater):
        return ["--offline cannot be combined with --voice or --updater: the offline edition is the keyboard without INTERNET"]
    # RECORD_AUDIO, INTERNET and REQUEST_INSTALL_PACKAGES can only ever be granted by the policy or their own flag, never by
    # --allow; nor can anything that would run in the background.
    granted_extra = {p for p in set(extra) - NEVER_ALLOWED - VOICE_PERMISSIONS - UPDATER_PERMISSIONS - NEVER_IN_BACKGROUND
                     if not p.startswith(NEVER_IN_BACKGROUND_PREFIX)}
    allowed = (VOICE_PERMISSIONS if voice else ALLOWED_PERMISSIONS | (UPDATER_PERMISSIONS if updater else set())) | granted_extra
    problems = []
    for perm in sorted(perms):
        if DYNAMIC_RECEIVER.search(perm):
            continue
        if perm in NEVER_ALLOWED:
            problems.append(f"network permission is never allowed: {perm}")
        elif perm in NEVER_IN_BACKGROUND or perm.startswith(NEVER_IN_BACKGROUND_PREFIX):
            problems.append(f"background permission is never allowed (no recording, no work while hidden): {perm}")
        elif perm in UPDATER_PERMISSIONS and offline:
            problems.append(f"{perm} is declared, but the offline edition must have no network permission at all "
                            "(app/src/offline/AndroidManifest.xml removes it)")
        elif perm in UPDATER_PERMISSIONS and not updater:
            problems.append(f"{perm} is only allowed in the keyboard, for its user-tapped update check (--updater); "
                            "the Kaon Voice add-on never gets it")
        elif perm not in allowed:
            problems.append(f"permission not allowed: {perm}")
    if updater:
        for perm in sorted(UPDATER_PERMISSIONS - set(perms)):
            problems.append(f"--updater was given but {perm} is not declared: drop the flag or restore the permission")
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


def component_problems(components, allowed_components=None, what="the voice add-on", required=None):
    """Problems with the manifest components: each must be in [allowed_components] (default: the voice add-on's, see
    VOICE_COMPONENTS), and each one in [required] (same shape) must be there."""
    allowed_components = VOICE_COMPONENTS if allowed_components is None else allowed_components
    problems = []
    seen = set()
    for kind, name, attrs in components:
        allowed = allowed_components.get(kind, ())
        # ".x.Y" is a class of the app (any package the build gives it); a full name must be that class exactly
        match = next((tail for tail in allowed if (name.endswith(tail) if tail.startswith(".") else name == tail)), None)
        if match is None:
            problems.append(f"unexpected {kind} in {what}: {name or '(no name)'}")
            continue
        seen.add((kind, match))
        if "foregroundServiceType" in attrs:
            problems.append(f"foreground service type is not allowed: {name}")
    for kind, tails in (required or {}).items():
        for tail in tails:
            if (kind, tail) not in seen:
                problems.append(f"expected {kind} is missing from {what}: {tail}")
    return problems


def keyboard_problems(components, debug=False):
    """Problems with the keyboard APK's components: the service and the settings activity must be there, and nothing
    outside KEYBOARD_COMPONENTS (plus the debug build's test activities when [debug]) may be."""
    allowed = {k: tuple(v) for k, v in KEYBOARD_COMPONENTS.items()}
    if debug:
        for k, v in KEYBOARD_DEBUG_COMPONENTS.items():
            allowed[k] = allowed.get(k, ()) + v
    problems = component_problems(components, allowed, "the keyboard", required=KEYBOARD_REQUIRED_COMPONENTS)
    for kind, name, attrs in components:
        if name.endswith(KEYBOARD_NOT_EXPORTED) and _maybe_true(attrs.get("exported", "false")):
            problems.append(f"{kind} must not be exported: {name}")
        if kind == "service" and name.endswith(KEYBOARD_SPELL_CHECKER) and attrs.get("permission", "").strip('"') != SPELL_CHECKER_PERMISSION:
            problems.append(f"the spell checker must be guarded by {SPELL_CHECKER_PERMISSION}: {name}")
        if kind == "provider" and name.endswith(KEYBOARD_SWIPE_EXPORT) and not _is_true(attrs.get("grantUriPermissions", "false")):
            problems.append(f"the swipe export provider must grant access per share (grantUriPermissions): {name}")
        if kind == "provider" and name.endswith(KEYBOARD_STICKERS) and not _is_true(attrs.get("grantUriPermissions", "false")):
            problems.append(f"the sticker provider must grant access per picture (grantUriPermissions): {name}")
    return problems


def manifest_package(xmltree):
    """The package (application id) of the manifest in the text of `aapt2 dump xmltree`, or None."""
    m = re.search(r'^\s*A: package="([^"]+)"', xmltree, re.M)
    return m.group(1) if m else None


def parse_providers(xmltree):
    """Every <provider> of the text of `aapt2 dump xmltree --file AndroidManifest.xml`: (android:name, {other android
    attributes}, [{attributes of each <meta-data> child}])."""
    providers = []
    cur = None
    meta = None
    in_provider = None
    for line in xmltree.splitlines():
        m = re.match(r"^(\s*)E: (\S+)", line)
        if m:
            indent, tag = len(m.group(1)), m.group(2)
            meta = None
            if in_provider is not None and indent <= in_provider:
                in_provider, cur = None, None
            if tag == "provider":
                cur = {"name": "", "attrs": {}, "meta": []}
                providers.append(cur)
                in_provider = indent
            elif tag == "meta-data" and cur is not None:
                meta = {}
                cur["meta"].append(meta)
            elif cur is not None and in_provider is not None and indent > in_provider:
                cur.setdefault("children", []).append(tag)
            continue
        a = re.match(r"^\s*A: (?:http://schemas\.android\.com/apk/res/android:)?([A-Za-z0-9_.:-]+?)(?:\(0x[0-9a-f]+\))?=(.*)$", line)
        if not a or cur is None:
            continue
        value = a.group(2)
        q = re.match(r'^"(.*?)"(?: \(Raw:.*)?$', value)
        value = q.group(1) if q else value
        if meta is not None:
            meta[a.group(1)] = value
        elif a.group(1) == "name":
            cur["name"] = value
        else:
            cur["attrs"][a.group(1)] = value
    return [(p["name"], p["attrs"], p["meta"], p.get("children", [])) for p in providers]


def swipe_provider_problems(xmltree, provider=KEYBOARD_SWIPE_EXPORT, suffix=SWIPE_EXPORT_AUTHORITY_SUFFIX, label="the swipe export provider"):
    """Problems with the swipe export provider (if there is one), and the resource references of its paths file: the authority
    must be the application id + ".swipes", no permission, readPermission, writePermission or process, and exactly one
    meta-data, android.support.FILE_PROVIDER_PATHS with a resource. (Not exported and granting per share: keyboard_problems.)
    The same for another file provider ([provider], its authority [suffix], named [label] in the messages)."""
    problems, refs = [], []
    package = manifest_package(xmltree)
    for name, attrs, meta, children in parse_providers(xmltree):
        if name != provider:
            continue
        want = f"{package}{suffix}" if package else None
        if attrs.get("authorities") != want:
            problems.append(f"{label}'s authority must be {want}: {attrs.get('authorities')}")
        for attr in ("permission", "readPermission", "writePermission", "process"):
            if attr in attrs:
                problems.append(f"{label} must not set android:{attr}")
        other = [c for c in children if c != "meta-data"]
        if other:
            problems.append(f"{label} may hold only its paths meta-data, not {other}")
        if len(meta) != 1 or meta[0].get("name") != FILE_PROVIDER_PATHS:
            problems.append(f"{label} must have exactly one meta-data, {FILE_PROVIDER_PATHS}: {[m.get('name') for m in meta]}")
        for m in meta:
            if m.get("name") == FILE_PROVIDER_PATHS:
                ref = str(m.get("resource", ""))
                if ref.startswith("@"):
                    refs.append(ref)
                else:
                    problems.append(f"{label}'s {FILE_PROVIDER_PATHS} names no resource")
    return problems, refs


def file_provider_paths_problems(xmltree, expected=None, label="the swipe export provider"):
    """Problems with the text of `aapt2 dump xmltree` of the swipe export provider's paths file: it must serve exactly one
    folder, <cache-path path="swipe-export/">, and nothing else (no root-path, files-path, external path, second entry).
    Another provider's file must hold exactly its [expected] entries, in order."""
    expected = [SWIPE_EXPORT_PATH] if expected is None else expected
    entries = []
    current = None
    saw_paths = False
    for line in xmltree.splitlines():
        m = re.match(r"^\s*E: (\S+)", line)
        if m:
            tag = m.group(1)
            if tag == "paths":
                saw_paths = True
                current = None
            else:
                current = {"tag": tag, "path": None}
                entries.append(current)
            continue
        a = re.match(r"^\s*A: (http://schemas\.android\.com/apk/res/android:)?([A-Za-z0-9_.:-]+?)(?:\(0x[0-9a-f]+\))?=(.*)$", line)
        if a and current is not None and a.group(2) == "path":
            if a.group(1):
                # FileProvider reads only the plain `path`: an android:path is ignored, and alone it would serve the whole root
                current["android_path"] = True
                continue
            value = a.group(3)
            q = re.match(r'^"(.*?)"(?: \(Raw:.*)?$', value)
            current["path"] = q.group(1) if q else value
    first = expected[0]
    wanted = " and ".join(f'<{t} path="{p}">' for t, p in expected)
    if not saw_paths:
        return [f"{label}'s paths file has no <paths>"]
    if any(e.get("android_path") for e in entries):
        return [f'{label}\'s paths file uses android:path, which FileProvider ignores: write path="{first[1]}"']
    if [(e["tag"], e["path"]) for e in entries] != list(expected):
        shown = ", ".join(f'<{e["tag"]} path="{e["path"]}">' for e in entries) or "nothing"
        return [f'{label} must serve only {wanted}, not {shown}']
    return []


def swipe_paths_problems(resources_dump, refs, read_tree, expected=None, label="the swipe export provider"):
    """The paths file of each reference in [refs], found in the text of `aapt2 dump resources` and read with [read_tree]
    (a file path to the text of its xmltree, or None), checked by file_provider_paths_problems."""
    problems = []
    for ref in refs:
        paths = resource_files(resources_dump, ref)
        if not paths:
            problems.append(f"could not find {label}'s paths file {ref}")
        # every configuration's file: Android may pick any of them (res/xml-v24/... on a newer phone)
        for path in paths:
            tree = read_tree(path)
            if not tree:
                problems.append(f"could not read {label}'s paths file {path} ({ref})")
                continue
            problems += [f"{p} ({path})" for p in file_provider_paths_problems(tree, expected, label)]
    return problems


def swipe_export_problems(aapt2, apk, xmltree):
    """Every file provider of the keyboard (FILE_PROVIDERS): its manifest entry and its paths file."""
    problems, dump = [], None

    def read(path):
        t = subprocess.run([aapt2, "dump", "xmltree", "--file", path, apk], capture_output=True, text=True)
        return t.stdout if t.returncode == 0 else None

    for provider, suffix, expected, label in FILE_PROVIDERS:
        found, refs = swipe_provider_problems(xmltree, provider, suffix, label)
        problems += found
        if not refs:
            continue
        if dump is None:
            dump = subprocess.run([aapt2, "dump", "resources", apk], capture_output=True, text=True, check=True).stdout
        problems += swipe_paths_problems(dump, refs, read, expected, label)
    return problems


def direct_boot_problems(components, app_attrs):
    """Only the input method service may run before the first unlock after a restart (android:directBootAware): it opens
    nothing of the app's credential-encrypted storage then, only a copy of its look and layout settings (docs/PRIVACY.md,
    "Before the first unlock"). No other component may, and the app may not move its storage to device-protected storage."""
    problems = []
    for kind, name, attrs in components:
        if _maybe_true(attrs.get("directBootAware", "false")) and not (kind == "service" and name.endswith(KEYBOARD_IME)):
            problems.append(f"only the keyboard service may be directBootAware, not {kind} {name}")
    for attr in ("directBootAware", "defaultToDeviceProtectedStorage"):
        if _maybe_true(app_attrs.get(attr, "false")):
            problems.append(f"android:{attr} must not be set on the application")
    return problems


def _maybe_true(value):
    """For a switch that must be off (exported, directBootAware...): true, or a resource reference (`@0x7f050001`, a
    `@bool/...` whose value can differ by configuration), which is taken as true so that it fails."""
    return _is_true(value) or value.strip().strip('"').startswith("@")


def _is_true(value):
    """An android boolean attribute as aapt2 prints it: true, "true", or the resource form (type 0x12)0xffffffff."""
    v = value.strip().strip('"').lower()
    return v == "true" or v.endswith("0xffffffff")


def _indent(line):
    return len(line) - len(line.lstrip())


def parse_application(xmltree):
    """Returns (android attributes of <application>, android:name of every <meta-data> of androidx start-up's provider, which
    are its initializers) from the text of `aapt2 dump xmltree --file AndroidManifest.xml`. Another provider's meta-data (the
    swipe export provider's FILE_PROVIDER_PATHS) is not an initializer."""
    attrs = {}
    initializers = []
    section = None  # "application" | "provider" | "provider-meta" | None
    in_provider = None  # indentation of the provider element
    provider_name = None
    for line in xmltree.splitlines():
        m = re.match(r"^(\s*)E: (\S+)", line)
        if m:
            indent, tag = len(m.group(1)), m.group(2)
            if in_provider is not None and indent <= in_provider:
                in_provider = None
            if tag == "application":
                section = "application"
            elif tag == "provider":
                section, in_provider, provider_name = "provider", indent, None
            elif tag == "meta-data" and in_provider is not None and indent > in_provider:
                # aapt2 prints a provider's attributes before its children: its name is known here
                section = "provider-meta" if provider_name is None or provider_name.endswith("InitializationProvider") else None
            else:
                section = None
            continue
        a = re.match(r"^\s*A: (?:http://schemas\.android\.com/apk/res/android:)?([A-Za-z0-9_.:-]+?)(?:\(0x[0-9a-f]+\))?=(.*)$", line)
        if not a:
            continue
        value = a.group(2)
        q = re.match(r'^"(.*?)"(?: \(Raw:.*)?$', value)
        value = q.group(1) if q else value
        if section == "application":
            attrs[a.group(1)] = value
        elif section == "provider" and a.group(1) == "name":
            provider_name = value
        elif section == "provider-meta" and a.group(1) == "name":
            initializers.append(value)
    return attrs, initializers


def backup_problems(app_attrs):
    """allowBackup must be explicitly false: an app's data (including what Kaon learned) must not be copied to a cloud backup."""
    if app_attrs.get("allowBackup") != "false":
        return [f'android:allowBackup must be "false" (it is {app_attrs.get("allowBackup", "not set, which means true")})']
    return []


def initializer_problems(initializers):
    return [f"androidx start-up initializer not allowed: {i}" for i in initializers if i not in ALLOWED_INITIALIZERS]


# ---- network: cleartext, network security config, and which classes may reach network classes ----------------------------------

# The only hosts the updater talks to (https only): GitHub's API, and github.com with the hosts it redirects release downloads
# to. tools/privacy_check.py and updater/.../Http.kt (HostPolicy) must say the same; the dex check below enforces it.
ALLOWED_HOSTS = {
    "api.github.com",
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
}
# The one package that may open connections. Class names are kept by app/proguard-rules.pro so that this works on minified APKs.
UPDATER_PREFIX = "Lio/github/namanwtf/kaon/updater/"
# Only the settings screens and the glue (packages ui and updates) may use the updater. The keyboard (service, view, gestures,
# dictation, prediction) must not refer to the updater, the glue, the Updates screen or its host interface.
KEYBOARD_PREFIXES = (
    "Lio/github/namanwtf/kaon/ime/", "Lio/github/namanwtf/kaon/keyboard/", "Lio/github/namanwtf/kaon/gesture/",
    "Lio/github/namanwtf/kaon/dictation/", "Lio/github/namanwtf/kaon/settings/",
)
OWN_PREFIX = "Lio/github/namanwtf/kaon/"
# Library classes of UNMINIFIED builds that mention sockets or URL.openConnection without anything of ours calling them
# (androidx.core's traffic stats and link helpers, Kotlin's URL.readText, kotlinx.coroutines' service loader). R8 removes them from
# the minified builds; if one of our own classes started to call them it would reference the network type itself and fail.
LIBRARY_EXEMPT_PREFIXES = (
    "Landroidx/core/net/", "Landroidx/core/text/util/LinkifyCompat", "Lkotlin/io/", "Lkotlinx/coroutines/internal/FastServiceLoader",
)

_NET_TYPES = (
    r"java/net/(?:Http|Https)?URLConnection|java/net/(?:Server|Datagram|Multicast)?Socket|java/net/DatagramPacket|"
    r"java/net/(?:InetAddress|Inet4Address|Inet6Address|InetSocketAddress|SocketAddress|Proxy|ProxySelector|CookieHandler|CookieManager|ResponseCache)|"
    r"javax/net/[\w/$]+|"
    r"android/net/(?:ConnectivityManager|Network|NetworkInfo|NetworkCapabilities|NetworkRequest|TrafficStats|LocalSocket|LocalServerSocket|"
    r"http/[\w/$]+|wifi/[\w/$]+|nsd/[\w/$]+)|"
    r"okhttp3?/[\w/$]+|com/squareup/okhttp/[\w/$]+|android/webkit/WebView|android/app/DownloadManager|"
    r"java/nio/channels/(?:Socket|ServerSocket|Datagram|AsynchronousSocket|AsynchronousServerSocket)\w*"
)
NET_REF = re.compile(r"L(" + _NET_TYPES + r")(?:\$[\w$]+)?;|(Ljava/net/URL;)\.(?:openConnection|openStream|getContent)\b")
# Changing the clipboard or listening to it: none of our classes may (reading a recent clip when the keyboard opens is allowed).
# android.text.ClipboardManager is the older class (setText writes the clipboard); android.content.ClipboardManager extends it.
CLIP_WRITE_REF = re.compile(r"Landroid/(?:content|text)/ClipboardManager;\.(setPrimaryClip|clearPrimaryClip|addPrimaryClipChangedListener|setText)\b")
CLASS_DESCRIPTOR = re.compile(r"Class descriptor\s+:\s+'([^']+)'")
CONST_STRING = re.compile(r'const-string(?:/jumbo)?\s+\w+,\s+"((?:[^"\\]|\\.)*)"')
# Every class of ours that a class mentions anywhere (calls, fields, types, constants, superclass, interfaces).
KAON_CLASS_REF = re.compile(r"(Lio/github/namanwtf/kaon/[\w/$]+;)")
# What the keyboard must never reach, directly or through any chain of classes: the updater, the glue, the Updates screen and
# its host interface.
FORBIDDEN_FOR_KEYBOARD = (
    UPDATER_PREFIX, "Lio/github/namanwtf/kaon/updates/", "Lio/github/namanwtf/kaon/ui/state/UpdatesHost",
    "Lio/github/namanwtf/kaon/ui/state/NoUpdates", "Lio/github/namanwtf/kaon/ui/screens/UpdatesScreen",
)
# Intermediate classes the closure does not walk through (there are none: the keyboard's packages and the shared ones do not
# lead to the updater at all). Adding a class here is a decision to review: it says "this class is shared and never calls the
# updater", and docs/UPDATES.md names it.
TRANSITIVE_ALLOW = frozenset()


# Imports of C library networking in a .so. Native code of ours cannot use the Java network classes the dex check looks for, so
# this looks at what the libraries ask the system for. (Checked by name, so it is a tripwire, not a proof: a library can also make
# system calls without importing any of these.)
NATIVE_NET_SYMBOLS = frozenset({
    "socket", "socketpair", "connect", "bind", "listen", "accept", "accept4", "sendto", "sendmsg", "sendmmsg", "recvfrom", "recvmsg",
    "recvmmsg", "getaddrinfo", "freeaddrinfo", "gethostbyname", "gethostbyname2", "gethostbyaddr", "getnameinfo", "getsockname",
    "getpeername", "getsockopt", "setsockopt", "android_getaddrinfofornet", "android_getaddrinfofornetcontext",
})
NATIVE_NET_PREFIXES = ("curl_", "SSL_", "ares_", "nghttp2_")


def native_symbol_problems(lib_name, dyn_syms_output):
    """Problems with one library, from the text of `readelf --dyn-syms -W`: networking functions it imports (undefined symbols)."""
    hits = set()
    for line in dyn_syms_output.splitlines():
        cols = line.split()
        # Num: Value Size Type Bind Vis Ndx Name
        if len(cols) >= 8 and cols[6] == "UND":
            name = cols[7].split("@")[0]
            if name in NATIVE_NET_SYMBOLS or name.startswith(NATIVE_NET_PREFIXES):
                hits.add(name)
    return [f"native library {lib_name} imports networking functions: {', '.join(sorted(hits))}"] if hits else []


def native_problems(apk, readelf=None):
    readelf = readelf or shutil.which("readelf") or shutil.which("llvm-readelf")
    problems = []
    with zipfile.ZipFile(apk) as z:
        libs = sorted(n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so"))
        if libs and not readelf:
            return ["readelf (binutils) was not found: the native libraries cannot be checked for networking imports"]
        with tempfile.TemporaryDirectory() as tmp:
            for n in libs:
                path = os.path.join(tmp, "lib.so")
                with open(path, "wb") as f:
                    f.write(z.read(n))
                out = subprocess.run([readelf, "--dyn-syms", "-W", path], capture_output=True, text=True)
                if out.returncode != 0 or "Symbol table" not in out.stdout:
                    problems.append(f"could not read the symbols of {n} with readelf: {out.stderr.strip()[:120]}")
                else:
                    problems += native_symbol_problems(n, out.stdout)
    return problems


def loose_native_problems(path, readelf=None):
    """The same check for a library that is not in an APK (the translation engine, downloaded with the first language)."""
    readelf = readelf or shutil.which("readelf") or shutil.which("llvm-readelf")
    if not readelf:
        return ["readelf (binutils) was not found: the native libraries cannot be checked for networking imports"]
    out = subprocess.run([readelf, "--dyn-syms", "-W", path], capture_output=True, text=True)
    if out.returncode != 0 or "Symbol table" not in out.stdout:
        return [f"could not read the symbols of {path} with readelf: {out.stderr.strip()[:120]}"]
    return native_symbol_problems(os.path.basename(path), out.stdout)


def find_dexdump(aapt2):
    path = os.path.join(os.path.dirname(aapt2), "dexdump")
    if not os.path.exists(path):
        sys.exit(f"dexdump not found next to aapt2 ({path}): the dex checks need the SDK build-tools")
    return path


def cleartext_problems(app_attrs):
    """The manifest must switch cleartext traffic off and point at a network security config."""
    problems = []
    if app_attrs.get("usesCleartextTraffic") != "false":
        problems.append(f'android:usesCleartextTraffic must be "false" (it is {app_attrs.get("usesCleartextTraffic", "not set")})')
    if not str(app_attrs.get("networkSecurityConfig", "")).startswith("@"):
        problems.append("android:networkSecurityConfig is not set: the app needs a config that forbids cleartext traffic")
    return problems


def resource_files(resources_dump, resource_ref):
    """Every file of a resource reference (`@0x7f0c0001`), one per configuration (`()`, `v24`, `night`...), from the text of
    `aapt2 dump resources`; only the lines of that resource count (the look stops at the next resource, type or package), so a
    resource that is an alias of another has no file here."""
    wanted = resource_ref.lstrip("@")
    lines = resources_dump.splitlines()
    for i, line in enumerate(lines):
        m = re.match(r"^\s*resource (0x[0-9a-f]+)(?:\s|$)", line)
        if m and m.group(1) == wanted:
            files = []
            for follow in lines[i + 1:]:
                if re.match(r"^\s*(?:resource|type|package) ", follow):
                    break
                f = re.search(r"\(file\) (\S+) type=XML", follow)
                if f:
                    files.append(f.group(1))
            return files
    return []


def resource_file(resources_dump, resource_ref):
    """The file of a resource reference (`@0x7f0c0001`) from the text of `aapt2 dump resources` (its first configuration's), or None."""
    files = resource_files(resources_dump, resource_ref)
    return files[0] if files else None


def network_security_config_problems(xmltree):
    """Problems with the text of `aapt2 dump xmltree` of the network security config: cleartext off everywhere (the base config
    must say so itself), no domain rules, no debug overrides or pinning, system certificate authorities only."""
    problems = []
    current = None
    base_says_false = False
    saw_base = False
    for line in xmltree.splitlines():
        m = re.match(r"^\s*E: (\S+)", line)
        if m:
            current = m.group(1)
            saw_base = saw_base or current == "base-config"
            if current in ("domain-config", "debug-overrides", "pin-set"):
                problems.append(f"network security config has <{current}>: the base config must be the only rule")
            continue
        a = re.match(r"^\s*A: (?:http://schemas\.android\.com/apk/res/android:)?([A-Za-z0-9_.:-]+?)(?:\(0x[0-9a-f]+\))?=(.*)$", line)
        if not a:
            continue
        name, value = a.group(1), a.group(2).strip()
        if name == "cleartextTrafficPermitted":
            if value != "false":
                problems.append(f"network security config permits cleartext traffic ({value})")
            elif current == "base-config":
                base_says_false = True
        elif name == "src" and not value.startswith('"system"'):
            problems.append(f"network security config trusts certificates other than the system's: {value}")
    if not saw_base:
        problems.append("network security config has no <base-config>")
    elif not base_says_false:
        problems.append('network security config\'s <base-config> does not say cleartextTrafficPermitted="false"')
    return problems


def network_config_problems(aapt2, apk, app_attrs):
    ref = str(app_attrs.get("networkSecurityConfig", ""))
    if not ref.startswith("@"):
        return []  # cleartext_problems already reports it
    dump = subprocess.run([aapt2, "dump", "resources", apk], capture_output=True, text=True, check=True).stdout
    path = resource_file(dump, ref)
    if path is None:
        return [f"could not find the network security config {ref} in {apk}"]
    tree = subprocess.run([aapt2, "dump", "xmltree", "--file", path, apk], capture_output=True, text=True)
    if tree.returncode != 0 or "network-security-config" not in tree.stdout:
        return [f"could not read the network security config {path} of {apk}"]
    return network_security_config_problems(tree.stdout)


class DexScan:
    """What the dex files of an APK say about network use: which classes reference network types, which of ours use the
    updater, the URLs in the updater's own strings."""

    def __init__(self):
        self.classes = 0
        self.updater_classes = 0
        self.network_refs = {}      # class descriptor -> set of network type names
        self.references = {}        # our class -> the set of our other classes it mentions (the graph the closure walks)
        self.updater_urls = []      # (class, string) of every string constant with "://" in the updater package
        self.own_cleartext = []     # (class, string) of every http:// string constant in one of our classes
        self.own_clip_writes = []   # (class, method) of every call of ours that changes or watches the clipboard
        self.descriptors = set()    # every class descriptor in the dex files

    def feed(self, lines):
        cls = None
        for line in lines:
            m = CLASS_DESCRIPTOR.search(line)
            if m:
                cls = m.group(1)
                self.classes += 1
                self.descriptors.add(cls)
                if cls.startswith(UPDATER_PREFIX):
                    self.updater_classes += 1
                continue
            if cls is None:
                continue
            for n in NET_REF.finditer(line):
                self.network_refs.setdefault(cls, set()).add((n.group(1) or "java/net/URL.open*"))
            if cls.startswith(OWN_PREFIX):
                for w in CLIP_WRITE_REF.finditer(line):
                    self.own_clip_writes.append((cls, w.group(1)))
                refs = self.references.setdefault(cls, set())
                for r in KAON_CLASS_REF.finditer(line):
                    if r.group(1) != cls:
                        refs.add(r.group(1))
                c = CONST_STRING.search(line)
                if c:
                    text = c.group(1)
                    if "://" in text and cls.startswith(UPDATER_PREFIX):
                        self.updater_urls.append((cls, text))
                    if text.startswith("http://"):
                        self.own_cleartext.append((cls, text))


def keyboard_reaches_forbidden(references, allow=TRANSITIVE_ALLOW):
    """Chains from a keyboard class to something it must not reach, following every reference of our classes (the transitive
    closure, not only direct references: a helper class between the two does not hide the way). Returns one chain per
    forbidden class that is reachable, as a list of descriptors starting at a keyboard class."""
    roots = sorted(c for c in references if c.startswith(KEYBOARD_PREFIXES))
    parent = {c: None for c in roots}
    queue = list(roots)
    chains = []
    seen_forbidden = set()
    while queue:
        cur = queue.pop(0)
        for nxt in sorted(references.get(cur, ())):
            if nxt in parent or nxt in allow:
                continue
            parent[nxt] = cur
            if nxt.startswith(FORBIDDEN_FOR_KEYBOARD):
                if nxt not in seen_forbidden:
                    seen_forbidden.add(nxt)
                    chain = [nxt]
                    while parent[chain[-1]] is not None:
                        chain.append(parent[chain[-1]])
                    chains.append(chain[::-1])
                continue  # no need to look beyond it
            queue.append(nxt)
    return chains


def scan_dex(dexdump, apk):
    scan = DexScan()
    with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as tmp:
        for name in sorted(n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)):
            path = os.path.join(tmp, name)
            with open(path, "wb") as f:
                f.write(z.read(name))
            proc = subprocess.Popen([dexdump, "-d", path], stdout=subprocess.PIPE, text=True, errors="replace")
            scan.feed(proc.stdout)
            if proc.wait() != 0:
                sys.exit(f"dexdump failed on {name} of {apk}")
    return scan


def url_host(url):
    m = re.match(r"^([a-z][a-z0-9+.-]*)://([^/:?#@]*)(?::\d+)?(?:[/?#]|$)", url)
    return (m.group(1), m.group(2).lower()) if m else (None, None)


# The updater's one connection class: the offline edition refers to it nowhere, so its minified build must not contain it.
UPDATER_CONNECTION_CLASS = UPDATER_PREFIX + "UrlConnectionClient;"


def dex_problems(scan, updater=False, voice=False, offline=False):
    """Problems found by [scan]: network classes outside the updater package, the keyboard reaching the updater, URLs."""
    problems = []
    if offline and UPDATER_CONNECTION_CLASS in scan.descriptors:
        problems.append("the offline edition contains the updater's connection class (io.github.namanwtf.kaon.updater.UrlConnectionClient): "
                        "something refers to it, or this is not the minified release build")
    allowed = (UPDATER_PREFIX,) if updater else ()
    for cls, types in sorted(scan.network_refs.items()):
        if cls.startswith(allowed) if allowed else False:
            continue
        if cls.startswith(LIBRARY_EXEMPT_PREFIXES):
            continue
        if voice and not cls.startswith(OWN_PREFIX):
            continue  # the add-on's libraries are Kotlin's and its own modules; only its own classes are held to this
        problems.append(f"network class used outside the updater package: {cls[1:-1]} uses {', '.join(sorted(types))}")
    for cls, text in scan.own_cleartext:
        problems.append(f"plain http:// URL in {cls[1:-1]}: {text}")
    for cls, method in scan.own_clip_writes:
        problems.append(f"{cls[1:-1]} changes or watches the clipboard ({method})")
    if updater:
        if scan.updater_classes == 0:
            problems.append("no class of the updater package (io.github.namanwtf.kaon.updater) is in the dex files: its class names must be "
                            "kept (app/proguard-rules.pro) for this check to mean anything, or --updater is wrong")
        for chain in keyboard_reaches_forbidden(scan.references):
            problems.append("the keyboard reaches the updater or the Updates screen (directly or through helper classes): "
                            + " -> ".join(c[1:-1] for c in chain))
        for cls, text in scan.updater_urls:
            scheme, host = url_host(text)
            if scheme != "https" or host not in ALLOWED_HOSTS:
                problems.append(f"URL in {cls[1:-1]} is not https to an allowed host ({', '.join(sorted(ALLOWED_HOSTS))}): {text}")
    return problems



def manifest_text(aapt2, apk):
    out = subprocess.run([aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk],
                         capture_output=True, text=True, check=True).stdout
    if "E: manifest" not in out:
        sys.exit(f"could not read the manifest of {apk}")
    return out


def manifest_components(aapt2, apk):
    return parse_components(manifest_text(aapt2, apk))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--aapt2")
    ap.add_argument("--voice", action="store_true", help="this is the Kaon Voice add-on: RECORD_AUDIO is allowed, nothing else")
    ap.add_argument("--updater", action="store_true",
                    help="this is the keyboard WITH its update check: INTERNET and REQUEST_INSTALL_PACKAGES are allowed and required, "
                         "with the network checks (cleartext off, network classes only in the updater package)")
    ap.add_argument("--offline", action="store_true",
                    help="this is the keyboard's offline edition (minified): no INTERNET, no REQUEST_INSTALL_PACKAGES, no network class "
                         "anywhere and no updater connection class")
    ap.add_argument("--debug", action="store_true", help="this is the debug keyboard: its test and tooling activities are expected")
    ap.add_argument("--allow", action="append", default=[], help="extra permission to allow (never INTERNET or RECORD_AUDIO)")
    ap.add_argument("--native", action="append", default=[],
                    help="a native library outside any APK (the downloaded translation engine): checked for networking imports")
    ap.add_argument("apks", nargs="*")
    args = ap.parse_args()
    if args.voice and args.updater:
        ap.error("--voice and --updater cannot be combined")
    if args.offline and (args.voice or args.updater):
        ap.error("--offline cannot be combined with --voice or --updater")
    if not args.apks and not args.native:
        ap.error("nothing to check: give APKs or --native libraries")
    failed = False
    for lib in args.native:
        problems = loose_native_problems(lib)
        if problems:
            failed = True
            print(f"FAIL {lib}")
            for p in problems:
                print("  -", p)
        else:
            print(f"ok   {lib}: imports no networking function")
    if not args.apks:
        sys.exit(1 if failed else 0)
    aapt2 = find_aapt2(args.aapt2)
    for apk in args.apks:
        problems = permission_problems(permissions(aapt2, apk), voice=args.voice, extra=args.allow, updater=args.updater, offline=args.offline)
        manifest = manifest_text(aapt2, apk)
        components = parse_components(manifest)
        app_attrs, initializers = parse_application(manifest)
        problems += backup_problems(app_attrs)
        if args.voice:
            problems += component_problems(components)
        else:
            problems += keyboard_problems(components, debug=args.debug)
            problems += initializer_problems(initializers)
            problems += direct_boot_problems(components, app_attrs)
            problems += swipe_export_problems(aapt2, apk, manifest)
        if args.updater:
            problems += cleartext_problems(app_attrs)
            problems += network_config_problems(aapt2, apk, app_attrs)
        with zipfile.ZipFile(apk) as z:
            for name in z.namelist():
                if name.endswith(".dex"):
                    data = z.read(name)
                    for marker in TRACKER_MARKERS:
                        if marker in data:
                            problems.append(f"tracker/analytics class prefix {marker.decode()} in {name}")
        problems += dex_problems(scan_dex(find_dexdump(aapt2), apk), updater=args.updater, voice=args.voice, offline=args.offline)
        problems += native_problems(apk)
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
