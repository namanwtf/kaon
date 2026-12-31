#!/usr/bin/env python3
"""The releases the app downloads files from on a tap (docs/UPDATES.md, "Publishing the downloads"), and their pins.

Ten catalogs compiled into the app pin every file the app downloads, and name the release that carries them on their
`release` line; an eleventh pins the files the app's build downloads (onnxruntime):

  models   translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv   translate-models-N
  engine   translate/src/main/resources/io/github/namanwtf/kaon/translate/engine.tsv   translate-engine-N
  packs    app/src/main/assets/langpacks.tsv                                          language-packs-N
  prediction  app/src/main/assets/predictionpacks.tsv                                 prediction-packs-N
  emoji    app/src/main/assets/emojipacks.tsv                                         emoji-packs-N
  voice    app/voicemodels.tsv                                                        voice-models-N (N >= 2; voice-models-1,
           the base speech model, is the release workflow's, pinned in tools/voice/models.sha256)
  speech   app/src/main/assets/voice/speechpacks.tsv                                  speech-packs-N
  writing  writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv     writing-help-N
  stickers app/src/main/assets/stickers.tsv                                           stickers-N
  ui       app/src/main/assets/uipacks.tsv                                            ui-translations-N
  onnxruntime  tools/onnxruntime/onnxruntime.tsv                                      onnxruntime-N: not a download of the
           app; ONNX Runtime with the swipe model's operators only, which the build of the APK fetches and checks
           (tools/onnxruntime/build.sh, docs/DECISIONS.md "The APK's size")

A release is published once and never changed: a phone with this build asks that tag for exactly these files. So a pin that
changes needs a new tag. tools/downloads/manifests/<tag>.tsv records, once and for good, the files of each tag (name, SHA-256,
bytes); `check` fails when a catalog's pins are not its tag's manifest, so a changed pin with an unchanged tag fails CI.

Usage:
  downloads.py tag KIND                  the catalog's release tag
  downloads.py pins KIND                 its pinned files: name<TAB>sha256<TAB>bytes, each once
  downloads.py extras KIND               the release's other files (notes, licences), one per line: never taken from the
                                         prepared files by the publish job, written again there from the checkout
  downloads.py verify KIND DIR           DIR holds every pinned file, exactly, and nothing else but the release's notes and
                                         licences (what the publish workflow uploads)
  downloads.py verify-release KIND       downloads every pinned file back from github.com and checks it (after publishing)
  downloads.py write-manifest KIND       writes manifests/<tag>.tsv for a new tag (refuses to change an existing one)
  downloads.py check [--base REF] [--online]
                                         every catalog's pins are its tag's manifest, and every `fallback` line of the
                                         packs' and the models' catalogs is a file of that earlier tag's manifest with the
                                         same pin; with
                                         --base, no manifest that REF has was changed; with --online, a release that
                                         exists on GitHub has those files
  downloads.py unpublished               the releases the app's catalogs name that do not exist yet on GitHub: KIND<TAB>tag
                                         (<TAB>earlier tag, for the packs and the models, when their fallback release is
                                         published)
Only the standard library; the network only for verify-release, check --online and unpublished (api.github.com and
github.com, with GITHUB_TOKEN or GH_TOKEN when set).
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
MANIFESTS = os.path.join(ROOT, "tools", "downloads", "manifests")
REPO = os.environ.get("KAON_REPO", "namanwtf/kaon")

RES = "translate/src/main/resources/io/github/namanwtf/kaon/translate/"
KINDS = {
    # kind: (catalog, tag prefix, columns of name, sha256 and bytes, files a release carries besides the pinned ones)
    "models": (RES + "models.tsv", "translate-models", (3, 4, 5), {"LICENSE-models.txt", "notes.md"}),
    "engine": (RES + "engine.tsv", "translate-engine", (1, 2, 3), {"NOTICE-engine.txt", "notes.md"}),
    "packs": ("app/src/main/assets/langpacks.tsv", "language-packs", (3, 4, 5),
              {"NOTICE-dictionaries.txt", "NOTICE-emoji.txt", "notes.md"}),
    # the "Better suggestions" downloads (docs/PREDICTION_PACKS.md): their own catalog and releases
    "prediction": ("app/src/main/assets/predictionpacks.tsv", "prediction-packs", (3, 4, 5), {"NOTICE-prediction.txt", "notes.md"}),
    # "Emoji in your languages" (docs/EMOJI.md): the phrase and topic emoji of languages other than English, their own releases
    "emoji": ("app/src/main/assets/emojipacks.tsv", "emoji-packs", (3, 4, 5), {"NOTICE-emoji.txt", "notes.md"}),
    # "More accurate voice" (docs/VOICE.md): the optional larger speech model, fetched at a pinned Hugging Face commit
    "voice": ("app/voicemodels.tsv", "voice-models", (0, 1, 2), {"LICENSE-whisper.txt", "notes.md"}),
    # "Voice packs" (docs/VOICE.md): the speech engine of each ABI, TinyASR's voice detector and its language packs
    "speech": ("app/src/main/assets/voice/speechpacks.tsv", "speech-packs", (2, 3, 4), {"LICENSE-tinyasr.txt", "notes.md"}),
    # writing help (docs/WRITING_HELP.md): the model and the engine of each ABI, one catalog, one release
    "writing": ("writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv", "writing-help", (2, 3, 4),
                {"LICENSE-model.txt", "NOTICE-engine.txt", "notes.md"}),
    # stickers (docs/STICKERS.md): the optional sticker pack, one zip of WebP pictures
    "stickers": ("app/src/main/assets/stickers.tsv", "stickers", (2, 3, 4), {"NOTICE-stickers.txt", "notes.md"}),
    # "Kaon in <language>" (docs/TRANSLATIONS.md): the tables of Kaon's own texts, one per language
    "ui": ("app/src/main/assets/uipacks.tsv", "ui-translations", (3, 4, 5), {"notes.md"}),
    # ONNX Runtime with the swipe encoder's operators only (tools/onnxruntime/build.sh): a library per ABI that the APK's
    # build fetches, never the app
    "onnxruntime": ("tools/onnxruntime/onnxruntime.tsv", "onnxruntime", (1, 2, 3), {"NOTICE-onnxruntime.txt", "notes.md"}),
}
# the releases of the build, not of the app: a phone never asks them, so the release notes never call them "not available yet"
BUILD_KINDS = ("onnxruntime",)
# the catalogs that may name files an earlier release of theirs carries byte for byte (`fallback` lines, docs/UPDATES.md)
FALLBACK_KINDS = ("packs", "models")
# the catalogs that may name the older version of a file an earlier release of theirs carries (`older` lines, docs/UPDATES.md,
# "Updating keeps what is on the phone"): a phone that has it keeps using it, the pinned version is offered as an update
OLDER_FILE_KINDS = ("packs", "prediction", "emoji", "ui")
PIN = re.compile(r"^[0-9a-f]{64}$")
NAME = re.compile(r"^[A-Za-z0-9._-]+$")


def fail(msg):
    print("error: " + msg, file=sys.stderr)
    sys.exit(1)


def read_catalog(kind, text=None):
    """(tag, [(name, sha256, bytes)]) of a catalog: every pinned file once, in the catalog's order."""
    return read_catalog_fallbacks(kind, text)[:2]


def read_catalog_fallbacks(kind, text=None):
    """(tag, pins, fallbacks) of a catalog; fallbacks: [(tag, name, sha256, bytes)], the files of the language packs or the
    translation models the app may also fetch from an earlier release while its own is not published (`fallback` lines,
    docs/UPDATES.md)."""
    path, prefix, (n, s, b), _ = KINDS[kind]
    if text is None:
        with open(os.path.join(ROOT, path), encoding="utf-8") as f:
            text = f.read()
    tags = []
    files = {}
    fallbacks = []
    directions = {}  # the models' files by direction, for their fallback lines (which name a direction)
    model_fallbacks = []
    for line in text.splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        f = line.split("\t")
        if f[0] == "release":
            tags.append(f[1] if len(f) == 2 else "")
            continue
        if f[0] == "lang" and kind == "speech":
            # lang<TAB>kaon language<TAB>pack<TAB>TinyASR code: which pack a language uses (no file of its own)
            continue
        if f[0] == "older" and kind == "engine":
            # older<TAB>translate-engine-M<TAB>abi name sha256 bytes: an engine a phone may still have (read_older_engines)
            continue
        if f[0] == "older" and kind in OLDER_FILE_KINDS:
            # older<TAB>tag<TAB>name sha256 bytes unpacked_bytes: a file's older version a phone may still have (read_older_files)
            continue
        if f[0] == "fallback" and kind == "models":
            # fallback<TAB>translate-models-N<TAB>direction: every file of that direction, as pinned below
            if len(f) != 3 or not re.match(r"^%s-[1-9][0-9]{0,3}$" % prefix, f[1]):
                fail("%s: malformed fallback line %r" % (path, line))
            model_fallbacks.append((f[1], f[2]))
            continue
        if f[0] == "fallback":
            if kind not in FALLBACK_KINDS or len(f) != 5 or not re.match(r"^%s-[1-9][0-9]{0,3}$" % prefix, f[1]) or not NAME.match(f[2]) \
                    or not PIN.match(f[3]) or not f[4].isdigit():
                fail("%s: malformed fallback line %r" % (path, line))
            fallbacks.append((f[1], f[2], f[3], int(f[4])))
            continue
        name, sha, size = f[n], f[s], int(f[b])
        if not NAME.match(name) or not PIN.match(sha) or size <= 0:
            fail("%s: malformed line %r" % (path, line))
        if name in files and files[name] != (sha, size):
            fail("%s: %s is pinned twice differently" % (path, name))
        files[name] = (sha, size)
        if kind == "models":
            directions.setdefault(f[0], []).append(name)
    for ftag, d in model_fallbacks:
        if d not in directions:
            fail("%s: a fallback line for %s, which has no files" % (path, d))
        for name in directions[d]:
            fallbacks.append((ftag, name) + files[name])
    if len(tags) != 1 or not re.match(r"^%s-[1-9][0-9]{0,3}$" % prefix, tags[0]):
        fail("%s: needs exactly one line 'release<TAB>%s-N', has %r" % (path, prefix, tags))
    return tags[0], [(k, v[0], v[1]) for k, v in files.items()], fallbacks


def read_older_engines(text=None):
    """[(tag, name, sha256, bytes)]: the engines of earlier releases the app still accepts on a phone (engine.tsv's `older`
    lines, docs/TRANSLATE.md): never downloaded by themselves, used where they are on the phone already."""
    path = KINDS["engine"][0]
    if text is None:
        with open(os.path.join(ROOT, path), encoding="utf-8") as f:
            text = f.read()
    older = []
    for line in text.splitlines():
        f = line.split("\t")
        if f[0] != "older":
            continue
        if len(f) != 6 or not re.match(r"^translate-engine-[1-9][0-9]{0,3}$", f[1]) or f[3] != "libkaontranslate-%s.so" % f[2] \
                or not PIN.match(f[4]) or not f[5].isdigit():
            fail("%s: malformed older line %r" % (path, line))
        older.append((f[1], f[3], f[4], int(f[5])))
    return older


def read_older_files(kind, text=None):
    """[(tag, name, sha256, bytes)]: the older versions of files of a catalog per language (langpacks.tsv, predictionpacks.tsv,
    ...) that the app still accepts on a phone (`older<TAB>tag<TAB>name<TAB>sha256<TAB>bytes<TAB>unpacked_bytes` lines,
    docs/UPDATES.md): used where an earlier Kaon put them, the pinned version offered as an update; downloaded from their own
    release only while the catalog's release is not published (or, in the offline edition, imported)."""
    path, prefix, _, _ = KINDS[kind]
    if text is None:
        with open(os.path.join(ROOT, path), encoding="utf-8") as f:
            text = f.read()
    older = []
    for line in text.splitlines():
        f = line.split("\t")
        if f[0] != "older":
            continue
        if kind not in OLDER_FILE_KINDS or len(f) != 6 or not re.match(r"^%s-[1-9][0-9]{0,3}$" % prefix, f[1]) \
                or not NAME.match(f[2]) or not PIN.match(f[3]) or not f[4].isdigit() or not f[5].isdigit() or int(f[5]) <= 0:
            fail("%s: malformed older line %r" % (path, line))
        older.append((f[1], f[2], f[3], int(f[4])))
    return older


def check_older(tag, pins, older, kind="engine"):
    """What is wrong with the older files (the engines, or a catalog's per language): each of an earlier release than [tag]
    that has a manifest, exactly a file of that manifest, a file the catalog pins under that name (an engine: of its ABI), and
    not one of the current pins (which a new release replaces)."""
    problems = []
    current = {(p[1], p[2]) for p in pins}
    names = {p[0] for p in pins}
    what = "older engine" if kind == "engine" else "older file"
    for otag, name, sha, size in older:
        if not earlier_release(otag, tag):
            problems.append("%s: %s %s of %s, which is not earlier than %s" % (kind, what, name, otag, tag))
            continue
        mp = manifest_path(otag)
        if not os.path.exists(mp):
            problems.append("%s: older release %s has no manifest" % (kind, otag))
            continue
        with open(mp, encoding="utf-8") as f:
            if (name, sha, size) not in set(read_manifest(f.read())):
                problems.append("%s: older %s is not exactly the file of %s's manifest" % (kind, name, otag))
        if (sha, size) in current:
            problems.append("%s: older %s of %s is a current pin" % (kind, name, otag))
        if name not in names:
            problems.append("%s: older %s of %s is not a file the catalog pins" % (kind, name, otag))
    if len({(o[0], o[1]) for o in older}) != len(older):
        problems.append("%s: an %s is named twice" % (kind, what))
    return problems


def check_fallbacks(kind, tag, pins, fallbacks):
    """What is wrong with the catalog's fallback lines: each names an earlier release (a lower N of the same tag prefix) that
    has a manifest, and a file pinned above whose name, SHA-256 and size are exactly that release's (so a phone verifies a
    fallback file against the same pin); a file has at most one fallback line."""
    problems = []
    pinned = {p[0]: p for p in pins}
    manifests = {}
    seen = set()
    for ftag, name, sha, size in fallbacks:
        if name in seen:
            problems.append("%s: fallback %s is named twice" % (kind, name))
            continue
        seen.add(name)
        if ftag == tag:
            problems.append("%s: a fallback to its own release %s" % (kind, ftag))
            continue
        if not earlier_release(ftag, tag):
            problems.append("%s: fallback release %s is not earlier than %s" % (kind, ftag, tag))
            continue
        if ftag not in manifests:
            mp = manifest_path(ftag)
            if not os.path.exists(mp):
                problems.append("%s: fallback release %s has no manifest" % (kind, ftag))
                manifests[ftag] = None
                continue
            with open(mp, encoding="utf-8") as f:
                manifests[ftag] = set(read_manifest(f.read()))
        have = manifests[ftag]
        if have is None:
            continue
        if pinned.get(name) != (name, sha, size):
            problems.append("%s: fallback %s is not pinned so in the catalog" % (kind, name))
        if (name, sha, size) not in have:
            problems.append("%s: fallback %s is not exactly the file of %s's manifest" % (kind, name, ftag))
    return problems


def earlier_release(older, tag):
    """Whether [older] is an earlier release of the same series as [tag]: language-packs-1 before language-packs-2."""
    a, b = older.rpartition("-"), tag.rpartition("-")
    return a[0] == b[0] and a[2].isdigit() and b[2].isdigit() and int(a[2]) < int(b[2])


def manifest_path(tag):
    return os.path.join(MANIFESTS, tag + ".tsv")


def manifest_text(tag, pins):
    out = ["# The files of Kaon's release %s, as the app pins them: name, SHA-256, bytes. Written once by" % tag,
           "# tools/downloads/downloads.py write-manifest and never changed: a pin that changes needs a new release tag."]
    out += ["%s\t%s\t%d" % p for p in sorted(pins)]
    return "\n".join(out) + "\n"


def read_manifest(text):
    return sorted((f[0], f[1], int(f[2])) for f in (l.split("\t") for l in text.splitlines() if l and not l.startswith("#")))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def token():
    return os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")


def api(path):
    """GET api.github.com/<path>: the decoded JSON, or None for 404."""
    req = urllib.request.Request("https://api.github.com/" + path, headers={"Accept": "application/vnd.github+json"})
    if token():
        req.add_header("Authorization", "Bearer " + token())
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        raise


def release_of(tag):
    return api("repos/%s/releases/tags/%s" % (REPO, tag))


def cmd_verify(kind, folder):
    tag, pins = read_catalog(kind)
    extras = KINDS[kind][3]
    present = set(os.listdir(folder))
    problems = []
    for name, sha, size in pins:
        p = os.path.join(folder, name)
        if name not in present:
            problems.append("%s is missing" % name)
        elif os.path.getsize(p) != size or sha256_file(p) != sha:
            problems.append("%s is not the pinned file" % name)
    pinned = {p[0] for p in pins}
    for name in sorted(present - pinned):
        if name not in extras:
            problems.append("%s is not a file of %s (allowed besides the pins: %s)" % (name, tag, ", ".join(sorted(extras))))
    for name in sorted(extras - present):
        problems.append("%s is missing" % name)
    if problems:
        fail("%s in %s:\n  %s" % (tag, folder, "\n  ".join(problems)))
    print("%s: %d pinned files match, plus %s" % (tag, len(pins), ", ".join(sorted(extras))))


def cmd_verify_release(kind):
    tag, pins = read_catalog(kind)
    with tempfile.TemporaryDirectory() as tmp:
        for name, sha, size in pins:
            url = "https://github.com/%s/releases/download/%s/%s" % (REPO, tag, name)
            out = os.path.join(tmp, name)
            subprocess.run(["curl", "--fail", "--location", "--silent", "--show-error", "--proto", "=https", "--proto-redir",
                            "=https", "--retry", "3", "--max-time", "600", "--output", out, url], check=True)
            if os.path.getsize(out) != size or sha256_file(out) != sha:
                fail("published %s does not match its pin" % name)
            os.remove(out)
    print("%s: every one of the %d published files matches its pin" % (tag, len(pins)))


def cmd_write_manifest(kind):
    tag, pins = read_catalog(kind)
    path = manifest_path(tag)
    text = manifest_text(tag, pins)
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            if f.read() == text:
                print("%s is up to date" % os.path.relpath(path, ROOT))
                return
        fail("%s exists with other files: a release is never changed; give the catalog a new release tag" %
             os.path.relpath(path, ROOT))
    os.makedirs(MANIFESTS, exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print("wrote %s" % os.path.relpath(path, ROOT))


def git_show(ref, path):
    r = subprocess.run(["git", "-C", ROOT, "show", "%s:%s" % (ref, path)], capture_output=True, text=True)
    return r.stdout if r.returncode == 0 else None


def compare(kind, tag, pins, manifest):
    """None when [pins] are exactly the files of the [manifest] of [tag]; else what is wrong."""
    have = read_manifest(manifest)
    if have == sorted(pins):
        return None
    changed = sorted({p[0] for p in set(have) ^ set(pins)})
    return ("%s: the pins differ from the files of %s (%s): a release is never changed, so give the catalog a new release "
            "tag and write its manifest" % (kind, tag, ", ".join(changed[:8])))


def cmd_check(base, online):
    problems = []
    if base and subprocess.run(["git", "-C", ROOT, "rev-parse", "--verify", "--quiet", base + "^{commit}"],
                               capture_output=True).returncode != 0:
        fail("unknown git ref %s (fetch it first)" % base)
    for kind in KINDS:
        tag, pins, fallbacks = read_catalog_fallbacks(kind)
        problems += check_fallbacks(kind, tag, pins, fallbacks)
        if kind == "engine":
            problems += check_older(tag, pins, read_older_engines())
        older_files = read_older_files(kind) if kind in OLDER_FILE_KINDS else []
        problems += check_older(tag, pins, older_files, kind)
        fallback_names = {f[1] for f in fallbacks}
        problems += ["%s: %s has a fallback and an older line" % (kind, o[1]) for o in older_files if o[1] in fallback_names]
        path = manifest_path(tag)
        rel = os.path.relpath(path, ROOT)
        if not os.path.exists(path):
            problems.append("%s: no manifest %s for its release tag; a new tag needs one (downloads.py write-manifest %s)"
                            % (kind, rel, kind))
            continue
        with open(path, encoding="utf-8") as f:
            problem = compare(kind, tag, pins, f.read())
        if problem:
            problems.append(problem)
        if online:
            rel_info = release_of(tag)
            if rel_info is None:
                print("%s: %s is not published yet" % (kind, tag))
            else:
                assets = {a["name"]: a for a in rel_info.get("assets", [])}
                for name, sha, size in pins:
                    a = assets.get(name)
                    digest = (a or {}).get("digest") or ""
                    if a is None:
                        problems.append("%s: the published %s has no %s" % (kind, tag, name))
                    elif a.get("size") != size or (digest.startswith("sha256:") and digest[7:] != sha):
                        problems.append("%s: the published %s holds another %s than the pin" % (kind, tag, name))
                if not rel_info.get("prerelease"):
                    problems.append("%s: %s is not a pre-release (the update check could take it for an app release)" % (kind, tag))
            # the files the app may fetch from an earlier release (the same file, or its older version): there, as pinned, once
            # that release is published
            earlier = fallbacks + older_files
            for ftag in sorted({f[0] for f in earlier}):
                older = release_of(ftag)
                if older is None:
                    continue
                assets = {a["name"]: a for a in older.get("assets", [])}
                for _, name, sha, size in (f for f in earlier if f[0] == ftag):
                    a = assets.get(name)
                    digest = (a or {}).get("digest") or ""
                    if a is None or a.get("size") != size or (digest.startswith("sha256:") and digest[7:] != sha):
                        problems.append("%s: the published %s has no %s as pinned (a fallback file)" % (kind, ftag, name))
    if base:
        for name in sorted(os.listdir(MANIFESTS)):
            rel = "tools/downloads/manifests/" + name
            old = git_show(base, rel)
            if old is not None:
                with open(os.path.join(MANIFESTS, name), encoding="utf-8") as f:
                    if f.read() != old:
                        problems.append("%s changed since %s: a published release is never changed; use a new tag" % (rel, base))
        r = subprocess.run(["git", "-C", ROOT, "ls-tree", "--name-only", base, "tools/downloads/manifests/"],
                           capture_output=True, text=True)
        for rel in r.stdout.split():
            if not os.path.exists(os.path.join(ROOT, rel)):
                problems.append("%s was deleted: a published release's record stays" % rel)
    if problems:
        fail("the download pins and their release tags:\n  " + "\n  ".join(problems))
    print("download pins: every catalog matches the manifest of its release tag")


def cmd_unpublished():
    """KIND<TAB>tag for each release not published yet; for the language packs a third column names the earlier release
    their fallback files come from when that one is published (the packs then download without the new files)."""
    for kind in KINDS:
        if kind in BUILD_KINDS:
            continue
        tag, _, fallbacks = read_catalog_fallbacks(kind)
        if release_of(tag) is None:
            older = sorted({f[0] for f in fallbacks})
            published = [t for t in older if release_of(t) is not None]
            print("\t".join([kind, tag] + published[:1]))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    for c in ("tag", "pins", "extras", "verify-release", "write-manifest"):
        sub.add_parser(c).add_argument("kind", choices=sorted(KINDS))
    v = sub.add_parser("verify")
    v.add_argument("kind", choices=sorted(KINDS))
    v.add_argument("dir")
    c = sub.add_parser("check")
    c.add_argument("--base", help="a git ref whose manifests must be unchanged (origin/main in CI)")
    c.add_argument("--online", action="store_true", help="also compare with the releases published on GitHub")
    sub.add_parser("unpublished")
    a = ap.parse_args()
    if a.cmd == "tag":
        print(read_catalog(a.kind)[0])
    elif a.cmd == "extras":
        for name in sorted(KINDS[a.kind][3]):
            print(name)
    elif a.cmd == "pins":
        for p in read_catalog(a.kind)[1]:
            print("%s\t%s\t%d" % p)
    elif a.cmd == "verify":
        cmd_verify(a.kind, a.dir)
    elif a.cmd == "verify-release":
        cmd_verify_release(a.kind)
    elif a.cmd == "write-manifest":
        cmd_write_manifest(a.kind)
    elif a.cmd == "check":
        cmd_check(a.base, a.online)
    else:
        cmd_unpublished()


if __name__ == "__main__":
    main()
