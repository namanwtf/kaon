#!/usr/bin/env python3
"""Kaon in the user's language (docs/TRANSLATIONS.md): the translations of Kaon's own texts, checked, and packed into the
optional per-language download "Kaon in <language>".

Android keeps string resources in resources.arsc, which an APK stores uncompressed: one more language there costs some 150 KB
(Latin letters) to 500 KB (Devanagari) of APK for every phone. So the translations are never in the APK. Each language is a
download of its own, on a tap, pinned like every other download:

  tools/i18n/ui/<lang>/*.xml           the translations, Android's string format, one file per file of app/src/main/res/values
                                       (same names), and offline/*.xml for the offline edition's own words
  tools/i18n/packs/<lang>.kui.gz       what the phone downloads: one table, text keyed by resource name (written by --write,
                                       gzip with no name and time stamp 0, so the same sources always give the same bytes)
  app/src/main/assets/uipacks.tsv      the catalog compiled into the app: the SHA-256 and size of every pack, and the release
                                       that carries them (ui-translations-N; a changed pack needs a new tag and manifest,
                                       tools/downloads/downloads.py)
  app/src/main/res/xml/locales_config.xml  the languages Android 13 and later offers for Kaon (Settings, Apps, Kaon,
                                       Language): English and every language with a pack

The table (unpacked, UTF-8): a first line `kaon-ui<TAB>1<TAB><lang>`, then one `key<TAB>value` line per text, sorted; a value
is the text exactly as Android returns it (escapes and quotes resolved), with backslash, newline and tab written `\\`, `\\n`,
`\\t`. A plural's forms are `name#one`, `name#other`, ...; the offline edition's words are `offline:name` (empty: that text is
not translated yet, the phone shows Kaon's own English, never the standard edition's wording). A text the table lacks is shown
in English, so a partial translation is never a broken screen.

`lint` checks every translation against the English text it translates, and fails (CI) when one does not keep exactly:
  * its placeholders (%1$s, %2$d, %d, %%): the same ones, each as often (numbered ones may move; unnumbered ones keep order)
  * its line breaks (\\n) and its markup (none of Kaon's texts has any: a tag is an error)
  * its plurals: the forms the language has (CLDR), `other` always
  * a valid Android string: an apostrophe outside quotes is escaped (\\'), names exist in English and are not
    translatable="false", nothing is empty, a search keyword list (ui_kw_*) has no empty item

Usage:
  tools/i18n/translations.py lint [LANG...]        the checks above (CI)
  tools/i18n/translations.py write [--release TAG] the packs and the catalog from the translations
  tools/i18n/translations.py check                 lint, and the packs and catalog are what write would make (CI)
  tools/i18n/translations.py regenerate            lint, write (same tag) and the tag's manifest again: the one step
                                                   after texts changed, only while that release is not published
  tools/i18n/translations.py todo LANG [--since REF]  the English texts LANG lacks (and, with REF, those changed since)
  tools/i18n/translations.py status                per language: texts translated of all, what is missing
  tools/i18n/translations.py stage DIR             the release's files and notes (no upload)
  tools/i18n/translations.py extras DIR            only the notes
  tools/i18n/translations.py names                 the release's file names

Only the standard library; nothing here goes online.
"""
import argparse
import gzip
import hashlib
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ENGLISH = os.path.join(ROOT, "app", "src", "main", "res", "values")
ENGLISH_OFFLINE = os.path.join(ROOT, "app", "src", "offline", "res", "values")
SOURCES = os.path.join(ROOT, "tools", "i18n", "ui")
PACKS = os.path.join(ROOT, "tools", "i18n", "packs")
CATALOG = os.path.join(ROOT, "app", "src", "main", "assets", "uipacks.tsv")
LOCALES = os.path.join(ROOT, "app", "src", "main", "res", "xml", "locales_config.xml")
TAG_PATTERN = re.compile(r"^ui-translations-[1-9][0-9]{0,3}$")
FIRST_TAG = "ui-translations-1"
HEADER = "# pack\tlayouts\tkind\tname\tsha256\tbytes\tunpacked_sha256\tunpacked_bytes\tpath"
FORMAT = "kaon-ui\t1\t"

# The languages, most used first: the folder (and pack) name, and the language tag the pack is written in. Simplified Chinese
# is `zh` (the phone offers it for zh-Hans, zh-CN, zh-SG and plain zh, never for Traditional Chinese).
LANGUAGES = [
    ("es", "es"), ("pt", "pt-BR"), ("fr", "fr"), ("de", "de"), ("it", "it"), ("hi", "hi"), ("id", "id"), ("ru", "ru"),
    ("tr", "tr"), ("ar", "ar"), ("ja", "ja"), ("ko", "ko"), ("zh", "zh-Hans"), ("bn", "bn"), ("ur", "ur"), ("vi", "vi"),
    ("pl", "pl"), ("nl", "nl"), ("fa", "fa"), ("he", "he"), ("uk", "uk"), ("th", "th"), ("ms", "ms"), ("sv", "sv"),
]
TAGS = dict(LANGUAGES)

# CLDR plural categories of each language (cardinals): a translation's plurals use only these, and always `other`.
PLURALS = {
    "one_other": {"one", "other"},
    "other": {"other"},
    "slavic": {"one", "few", "many", "other"},
    "romance": {"one", "many", "other"},
}
PLURAL_OF = {
    "es": "romance", "pt": "romance", "fr": "romance", "it": "romance",
    "de": "one_other", "hi": "one_other", "tr": "one_other", "bn": "one_other", "ur": "one_other", "nl": "one_other",
    "fa": "one_other", "sv": "one_other",
    "id": "other", "ja": "other", "ko": "other", "zh": "other", "vi": "other", "th": "other", "ms": "other",
    "ru": "slavic", "pl": "slavic", "uk": "slavic",
}
EXTRA_PLURALS = {"ar": {"zero", "one", "two", "few", "many", "other"}, "he": {"one", "two", "other"}}

# The languages whose 'one' is the number 1 alone (CLDR): only there may 'one' say "one" in words instead of %d.
ONE_IS_ONE = {"es", "it", "de", "nl", "sv", "tr", "ur", "pl", "he", "ar"}

# Java's format placeholders as Kaon writes them (no space flag: "100% is" is a percent sign and a word, never a placeholder)
PLACEHOLDER = re.compile(r"%(?:(\d+)\$)?[-#+0,(]*\d*(?:\.\d+)?([bBhHsScCdoxXeEfgGaAn%])")


def plural_forms(lang):
    return EXTRA_PLURALS.get(lang) or PLURALS[PLURAL_OF.get(lang, "one_other")]


class Problem(Exception):
    pass


def unescape(raw):
    """The text Android returns for a string resource whose XML text is [raw] (aapt2's rules): runs of white space outside
    double quotes become one space and are trimmed at both ends, double quotes are removed and keep the white space inside
    them, a backslash escapes the next character (\\n newline, \\t tab, \\uXXXX), and an apostrophe outside quotes must be
    escaped (aapt2 refuses the string otherwise)."""
    out = []
    quoted = False
    space = False
    i = 0
    while i < len(raw):
        c = raw[i]
        if c == "\\":
            if i + 1 >= len(raw):
                raise Problem("ends with a lone backslash")
            n = raw[i + 1]
            if n == "u":
                hexa = raw[i + 2:i + 6]
                if not re.match(r"^[0-9a-fA-F]{4}$", hexa):
                    raise Problem("bad \\u escape")
                ch = chr(int(hexa, 16))
                i += 6
            else:
                ch = {"n": "\n", "t": "\t"}.get(n, n)
                i += 2
            if space and out:
                out.append(" ")
            space = False
            out.append(ch)
            continue
        if c == '"':
            quoted = not quoted
            if space and out:
                out.append(" ")
            space = False
            i += 1
            continue
        if not quoted and c in " \t\n\r":
            space = True
            i += 1
            continue
        if c == "'" and not quoted:
            raise Problem("an apostrophe that is not escaped (write \\')")
        if space and out:
            out.append(" ")
        space = False
        out.append(c)
        i += 1
    if quoted:
        raise Problem("a double quote is not closed (write \\\" for a quote mark)")
    return "".join(out)


def read_xml(path):
    """(strings, plurals, untranslatable) of an Android resource file: name to raw text, name to {quantity: raw text}, names
    marked translatable="false". A tag inside a text (markup) is a Problem."""
    try:
        tree = ET.parse(path)
    except ET.ParseError as e:
        raise Problem("%s: not valid XML: %s" % (os.path.relpath(path, ROOT), e))
    strings, plurals, fixed = {}, {}, set()
    for el in tree.getroot():
        name = el.get("name")
        if el.tag == "string":
            if len(el):
                raise Problem("%s: %s has markup (<%s>), which Kaon's texts never have" % (os.path.relpath(path, ROOT), name, el[0].tag))
            if name in strings:
                raise Problem("%s: %s is there twice" % (os.path.relpath(path, ROOT), name))
            strings[name] = el.text or ""
            if el.get("translatable") == "false":
                fixed.add(name)
        elif el.tag == "plurals":
            forms = {}
            for item in el:
                if len(item):
                    raise Problem("%s: %s has markup" % (os.path.relpath(path, ROOT), name))
                forms[item.get("quantity")] = item.text or ""
            plurals[name] = forms
    return strings, plurals, fixed


def read_folder(folder, only_xml=True):
    strings, plurals, fixed, origin = {}, {}, set(), {}
    if not os.path.isdir(folder):
        return strings, plurals, fixed, origin
    for name in sorted(os.listdir(folder)):
        if not name.endswith(".xml"):
            continue
        s, p, f = read_xml(os.path.join(folder, name))
        for k in list(s) + list(p):
            if k in origin:
                raise Problem("%s is in %s and %s" % (k, origin[k], name))
            origin[k] = name
        strings.update(s)
        plurals.update(p)
        fixed |= f
    return strings, plurals, fixed, origin


def english():
    """The English texts: (main strings, main plurals, untranslatable names, offline strings, offline plurals), unescaped."""
    s, p, fixed, _ = read_folder(ENGLISH)
    os_, op, _, _ = read_folder(ENGLISH_OFFLINE)
    def un(d):
        return {k: unescape(v) for k, v in d.items()}
    return un(s), {k: un(v) for k, v in p.items()}, fixed, un(os_), {k: un(v) for k, v in op.items()}


def placeholders(text):
    """The placeholders of [text]: numbered ones as a sorted list, unnumbered ones in order, and the count of %%."""
    numbered, plain, percent = [], [], 0
    for m in PLACEHOLDER.finditer(text):
        if m.group(2) == "%":
            percent += 1
        elif m.group(1):
            numbered.append(m.group(0))
        else:
            plain.append(m.group(0))
    return sorted(numbered), plain, percent


def compare(name, en, tr):
    """What is wrong with the translation [tr] of the English [en] (both unescaped), as a list of messages."""
    out = []
    if not tr.strip():
        out.append("%s is empty" % name)
        return out
    pe, pt = placeholders(en), placeholders(tr)
    if pe != pt:
        out.append("%s: placeholders %s, English has %s" % (name, describe(pt), describe(pe)))
    if en.count("\n") != tr.count("\n"):
        out.append("%s: %d line breaks, English has %d" % (name, tr.count("\n"), en.count("\n")))
    if name.startswith("ui_kw_") and any(not w.strip() for w in tr.split(",")):
        out.append("%s: an empty search keyword (two commas, or one at an end)" % name)
    if "<" in tr and "<" not in en:
        out.append("%s: a '<' the English text does not have (markup?)" % name)
    return out


def describe(p):
    numbered, plain, percent = p
    items = numbered + plain + ["%%"] * percent
    return "[" + " ".join(items) + "]" if items else "none"


def languages_present():
    if not os.path.isdir(SOURCES):
        return []
    have = set(os.listdir(SOURCES))
    return [l for l, _ in LANGUAGES if l in have]


def read_language(lang):
    """(strings, plurals, offline strings, offline plurals) of a translation, raw."""
    folder = os.path.join(SOURCES, lang)
    s, p, _, _ = read_folder(folder)
    os_, op, _, _ = read_folder(os.path.join(folder, "offline"))
    return s, p, os_, op


def lint_language(lang, en=None):
    """Every problem of the translation [lang], as messages; and the table it makes (key to text) when there are none."""
    en_s, en_p, fixed, en_os, en_op = en or english()
    problems = []
    try:
        s, p, os_, op = read_language(lang)
    except Problem as e:
        return [str(e)], None
    stray = set(os.listdir(os.path.join(SOURCES, lang))) - {f for f in os.listdir(ENGLISH) if f.endswith(".xml")} - {"offline"}
    for f in sorted(stray):
        problems.append("%s/%s: no such file in app/src/main/res/values" % (lang, f))
    forms = plural_forms(lang)
    table = {}

    def take(prefix, strings, plurals, en_strings, en_plurals, where):
        for name, raw in strings.items():
            if name not in en_strings:
                problems.append("%s%s: %s is not a text of %s" % (lang, where, name, "the offline edition" if prefix else "Kaon"))
                continue
            if name in fixed:
                problems.append("%s: %s is translatable=\"false\"" % (lang, name))
                continue
            try:
                text = unescape(raw)
            except Problem as e:
                problems.append("%s%s: %s: %s" % (lang, where, name, e))
                continue
            found = compare(name, en_strings[name], text)
            problems.extend("%s%s: %s" % (lang, where, m) for m in found)
            if not found:
                table[prefix + name] = text
        for name, items in plurals.items():
            if name not in en_plurals:
                problems.append("%s%s: %s is not a plural of Kaon" % (lang, where, name))
                continue
            if "other" not in items:
                problems.append("%s%s: %s has no 'other' form" % (lang, where, name))
            bad = sorted(set(items) - forms)
            if bad:
                problems.append("%s%s: %s has forms %s, which %s does not have (it has %s)" % (lang, where, name, bad, lang, sorted(forms)))
            en_other = en_plurals[name].get("other", "")
            for q, raw in items.items():
                try:
                    text = unescape(raw)
                except Problem as e:
                    problems.append("%s%s: %s[%s]: %s" % (lang, where, name, q, e))
                    continue
                # every form keeps the placeholders of English's 'other'; a form for exactly zero, one or two things
                # (never Russian's 'one', which is also 21, 31 ..., nor French's, which is also 0) may name the number in
                # words and leave a placeholder out (never add one)
                found = compare("%s[%s]" % (name, q), en_other, text)
                if (q in ("zero", "two") or (q == "one" and lang in ONE_IS_ONE)) and found:
                    pe, pt = placeholders(en_other), placeholders(text)
                    if set(pt[0]) <= set(pe[0]) and all(x in pe[1] for x in pt[1]) and pt[2] <= pe[2]:
                        found = [m for m in found if "placeholders" not in m]
                problems.extend("%s%s: %s" % (lang, where, m) for m in found)
                if not found and not bad:
                    table["%s%s#%s" % (prefix, name, q)] = text

    take("", s, p, en_s, en_p, "")
    take("offline:", os_, op, en_os, en_op, "/offline")
    # every text the offline edition words differently has a line in the table, empty when not translated yet: the phone then
    # shows that edition's English, never the standard edition's translation (which would say "download")
    for name in en_os:
        table.setdefault("offline:" + name, "")
    for name, items in en_op.items():
        for q in plural_forms(lang):
            table.setdefault("offline:%s#%s" % (name, q), "")
    return problems, (None if problems else table)


def escape(text):
    return text.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")


def table_bytes(lang, table):
    lines = [FORMAT + lang]
    lines += ["%s\t%s" % (k, escape(v)) for k, v in sorted(table.items())]
    return ("\n".join(lines) + "\n").encode("utf-8")


def pack(raw):
    return gzip.compress(raw, compresslevel=9, mtime=0)


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def release(text=None):
    if text is None:
        if not os.path.isfile(CATALOG):
            return FIRST_TAG
        with open(CATALOG, encoding="utf-8") as f:
            text = f.read()
    for line in text.splitlines():
        if line.startswith("release\t"):
            tag = line.split("\t", 1)[1]
            if not TAG_PATTERN.match(tag):
                raise ValueError("bad release tag in the catalog: %r" % tag)
            return tag
    return FIRST_TAG


def build_all():
    """lang to (raw table, packed) for every translation; exits on a problem."""
    en = english()
    out, problems = {}, []
    for lang in languages_present():
        found, table = lint_language(lang, en)
        problems += found
        if table is not None:
            raw = table_bytes(lang, table)
            out[lang] = (raw, pack(raw))
    if problems:
        raise SystemExit("error: the translations have problems:\n  " + "\n  ".join(problems))
    return out


def locales_text(built):
    tags = ["en"] + [TAGS[lang] for lang, _ in LANGUAGES if lang in built]
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Written by tools/i18n/translations.py: English and each language "Kaon in <language>" has a translation for\n'
            '     (docs/TRANSLATIONS.md). Android 13 and later offers them in its own settings for Kaon. -->\n'
            '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n' +
            "".join('    <locale android:name="%s" />\n' % t for t in tags) + "</locale-config>\n")


def catalog_text(built, tag=None):
    tag = tag or release()
    out = [
        "# Kaon in the user's language (docs/TRANSLATIONS.md): a table of Kaon's own texts per language, downloaded on a tap.",
        "# Written by tools/i18n/translations.py from tools/i18n/ui/ (never in the APK); the files are attached to Kaon's release",
        "# named on the release line. The app downloads a file only from that release and keeps it only if its SHA-256 is the one",
        "# here. Files that change need a new release tag (CI compares the pins with tools/downloads/manifests/<tag>.tsv).",
        "release\t" + tag,
        HEADER,
    ]
    for lang, _ in LANGUAGES:
        if lang not in built:
            continue
        raw, packed = built[lang]
        name = lang + ".kui.gz"
        out.append("\t".join([lang, TAGS[lang], "strings", name, sha256(packed), str(len(packed)), sha256(raw), str(len(raw)),
                              "tools/i18n/packs/" + name]))
    return "\n".join(out) + "\n"


LINE = re.compile(r"^([a-z]{2})\t[A-Za-z-]+\tstrings\t(\1\.kui\.gz)\t([0-9a-f]{64})\t([0-9]+)\t([0-9a-f]{64})\t([0-9]+)"
                  r"\ttools/i18n/packs/\2$")


def parse_catalog(text):
    rows = []
    for line in text.splitlines():
        if not line or line.startswith("#") or line.startswith("release\t"):
            continue
        if not LINE.match(line):
            raise ValueError("malformed catalog line: %r" % line)
        rows.append(line.split("\t"))
    return rows


def cmd_lint(langs):
    en = english()
    langs = langs or languages_present()
    problems = []
    for lang in langs:
        if lang not in TAGS:
            raise SystemExit("error: %s is not one of the languages (%s)" % (lang, ", ".join(TAGS)))
        problems += lint_language(lang, en)[0]
    if problems:
        print("error: %d problems in the translations:\n  %s" % (len(problems), "\n  ".join(problems)), file=sys.stderr)
        return 1
    print("translations: %d languages, every text keeps its placeholders, line breaks and plurals" % len(langs))
    return 0


def cmd_write(tag):
    built = build_all()
    os.makedirs(PACKS, exist_ok=True)
    for name in os.listdir(PACKS):
        if name.endswith(".kui.gz") and name[:-7] not in built:
            os.remove(os.path.join(PACKS, name))
    for lang, (_, packed) in built.items():
        path = os.path.join(PACKS, lang + ".kui.gz")
        if not os.path.isfile(path) or open(path, "rb").read() != packed:
            with open(path, "wb") as f:
                f.write(packed)
    with open(CATALOG, "w", encoding="utf-8") as f:
        f.write(catalog_text(built, tag))
    with open(LOCALES, "w", encoding="utf-8") as f:
        f.write(locales_text(built))
    print("wrote %d packs and %s" % (len(built), os.path.relpath(CATALOG, ROOT)))
    return 0


def cmd_regenerate():
    """The one step after Kaon's English texts or a translation changed, while the release is not published yet: the packs,
    the catalog (same tag), locales_config.xml and the tag's manifest, all written again from the sources."""
    if cmd_lint([]):
        return 1
    tag = release()
    cmd_write(tag)
    built = build_all()
    sys.path.insert(0, os.path.join(ROOT, "tools", "downloads"))
    import downloads  # the manifest's own format, from the script that checks it
    pins = [(lang + ".kui.gz", sha256(packed), len(packed)) for lang, (_, packed) in built.items()]
    path = downloads.manifest_path(tag)
    with open(path, "w", encoding="utf-8") as f:
        f.write(downloads.manifest_text(tag, pins))
    print("wrote %s (%s must not be published yet: a published release is never changed)" % (os.path.relpath(path, ROOT), tag))
    return cmd_check()


def english_at(ref):
    """The English texts (main, flattened as in a pack: name, name#quantity) of the git revision [ref]."""
    import subprocess
    import tempfile
    out = {}
    with tempfile.TemporaryDirectory() as tmp:
        names = subprocess.run(["git", "-C", ROOT, "ls-tree", "--name-only", ref, "app/src/main/res/values/"],
                               capture_output=True, text=True, check=True).stdout.split()
        for name in names:
            if not os.path.basename(name).startswith("strings") or not name.endswith(".xml"):
                continue
            text = subprocess.run(["git", "-C", ROOT, "show", "%s:%s" % (ref, name)], capture_output=True, check=True).stdout
            path = os.path.join(tmp, os.path.basename(name))
            with open(path, "wb") as f:
                f.write(text)
            s, p, fixed = read_xml(path)
            out.update({k: unescape(v) for k, v in s.items() if k not in fixed})
            for k, forms in p.items():
                out.update({k + "#" + q: unescape(v) for q, v in forms.items()})
    return out


def cmd_todo(lang, since):
    """What [lang] still needs, as `name<TAB>English` lines (new line and tab written \\n, \\t): the texts it lacks and, with
    [since], those whose English changed after that git revision (the translation is then out of date)."""
    en_s, en_p, fixed, _, _ = english()
    now = {k: v for k, v in en_s.items() if k not in fixed}
    for k, forms in en_p.items():
        now.update({k + "#" + q: v for q, v in forms.items()})
    s, p, _, _ = read_language(lang)
    have = set(s) | {k + "#" for k in p}
    before = english_at(since) if since else {}
    rows = []
    for key, text in now.items():
        name = key.partition("#")[0]
        if name.startswith("subtype_") or name == "app_name":
            continue
        lacks = name not in s and name not in p
        changed = since and before.get(key) is not None and before[key] != text
        if lacks or changed:
            rows.append("%s\t%s" % (key, text.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")))
    print("\n".join(rows))
    print("%s: %d texts to translate" % (lang, len(rows)), file=sys.stderr)
    return 0


def cmd_check():
    built = build_all()
    problems = []
    for lang, (_, packed) in built.items():
        path = os.path.join(PACKS, lang + ".kui.gz")
        if not os.path.isfile(path) or open(path, "rb").read() != packed:
            problems.append("tools/i18n/packs/%s.kui.gz is not what its translation makes" % lang)
    for name in sorted(os.listdir(PACKS)) if os.path.isdir(PACKS) else []:
        if name.endswith(".kui.gz") and name[:-7] not in built:
            problems.append("tools/i18n/packs/%s has no translation" % name)
    with open(CATALOG, encoding="utf-8") as f:
        have = f.read()
    parse_catalog(have)
    if have != catalog_text(built):
        problems.append("app/src/main/assets/uipacks.tsv does not pin the packs")
    if not os.path.isfile(LOCALES) or open(LOCALES, encoding="utf-8").read() != locales_text(built):
        problems.append("app/src/main/res/xml/locales_config.xml does not list the languages")
    if problems:
        print("error: %s; run tools/i18n/translations.py write (a changed pack needs a new release tag: --release)" %
              "; ".join(problems), file=sys.stderr)
        return 1
    print("translations: %d packs match their sources and the catalog" % len(built))
    return 0


def cmd_status():
    en_s, en_p, fixed, en_os, en_op = english()
    total = len([k for k in en_s if k not in fixed]) + len(en_p)
    for lang in languages_present():
        s, p, os_, op = read_language(lang)
        done = len([k for k in s if k in en_s]) + len([k for k in p if k in en_p])
        missing = sorted(k for k in list(en_s) + list(en_p) if k not in fixed and k not in s and k not in p)
        off = len([k for k in os_ if k in en_os]) + len([k for k in op if k in en_op])
        size = ""
        path = os.path.join(PACKS, lang + ".kui.gz")
        if os.path.isfile(path):
            size = ", pack %d bytes" % os.path.getsize(path)
        print("%s\t%d of %d texts, offline edition %d of %d%s%s" % (lang, done, total, off, len(en_os) + len(en_op), size,
              (", missing: " + " ".join(missing[:12]) + (" ..." if len(missing) > 12 else "")) if missing else ""))
    return 0


def rows():
    with open(CATALOG, encoding="utf-8") as f:
        return parse_catalog(f.read())


def cmd_stage(dest):
    os.makedirs(dest, exist_ok=True)
    total = 0
    for lang, _, _, name, sha, size, raw_sha, raw_size, path in rows():
        with open(os.path.join(ROOT, path), "rb") as f:
            packed = f.read()
        if sha256(packed) != sha or len(packed) != int(size):
            raise SystemExit("error: %s is not the file pinned in the catalog (run write)" % path)
        raw = gzip.decompress(packed)
        if sha256(raw) != raw_sha or len(raw) != int(raw_size):
            raise SystemExit("error: %s unpacks to other bytes than the catalog says" % path)
        with open(os.path.join(dest, name), "wb") as f:
            f.write(packed)
        total += len(packed)
    cmd_extras(dest)
    print("Ready in %s: %d files, %d KB, plus notes.md." % (dest, len(rows()), total // 1024))


def cmd_extras(dest):
    os.makedirs(dest, exist_ok=True)
    with open(os.path.join(dest, "notes.md"), "w", encoding="utf-8") as n:
        n.write("\"Kaon in your language\": the texts of Kaon's own screens and keyboard, one table per language. Not an app "
                "release: Kaon downloads the table of one language only when the user taps for it (Settings, Languages, or "
                "the offer on Home), and keeps it only if its SHA-256 is the one compiled into the app "
                "(app/src/main/assets/uipacks.tsv). Without it Kaon is in English, exactly as before.\n\n")
        n.write("The translations were written for Kaon and are part of it (GPL-3.0). They are machine-drafted and await "
                "review by native speakers: docs/TRANSLATIONS.md says how to help.\n\n")
        n.write("| Language | File | SHA-256 | Bytes |\n| --- | --- | --- | --- |\n")
        for lang, tag, _, name, sha, size, *_ in rows():
            n.write("| %s | `%s` | `%s` | %s |\n" % (tag, name, sha, size))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("lint").add_argument("langs", nargs="*")
    w = sub.add_parser("write")
    w.add_argument("--release", metavar="TAG")
    sub.add_parser("check")
    sub.add_parser("regenerate")
    t = sub.add_parser("todo")
    t.add_argument("lang")
    t.add_argument("--since", metavar="REF")
    sub.add_parser("status")
    sub.add_parser("stage").add_argument("dir")
    sub.add_parser("extras").add_argument("dir")
    sub.add_parser("names")
    a = ap.parse_args()
    if a.cmd == "lint":
        return cmd_lint(a.langs)
    if a.cmd == "write":
        if a.release and not TAG_PATTERN.match(a.release):
            ap.error("--release must look like ui-translations-N")
        return cmd_write(a.release)
    if a.cmd == "check":
        return cmd_lint([]) or cmd_check()
    if a.cmd == "regenerate":
        return cmd_regenerate()
    if a.cmd == "todo":
        return cmd_todo(a.lang, a.since)
    if a.cmd == "status":
        return cmd_status()
    if a.cmd == "stage":
        cmd_stage(a.dir)
        return 0
    if a.cmd == "extras":
        cmd_extras(a.dir)
        return 0
    for r in rows():
        print(r[3])
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Problem as e:
        print("error: %s" % e, file=sys.stderr)
        sys.exit(1)
