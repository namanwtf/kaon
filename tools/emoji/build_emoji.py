#!/usr/bin/env python3
"""Builds Kaon's emoji data files (app/src/main/assets/emoji/) from the Unicode emoji data and the CLDR annotations.

    python3 tools/emoji/build_emoji.py                 # downloads (and caches) the pinned sources, writes the assets
    python3 tools/emoji/build_emoji.py --cache DIR     # keep the downloaded sources in DIR (default: a temp folder)
    python3 tools/emoji/build_emoji.py --check         # build into memory and fail if the committed files differ

Only the Python standard library is used. The output is deterministic: the same sources give the same bytes, so the
committed files can be verified with --check (CI does not need network access for that, only a maintainer who
regenerates the data).

Sources, both from the unicode-org/cldr repository at the tag below (the emoji data file is the copy CLDR keeps for its
own build; the same file is published by Unicode as emoji-test.txt). Licence of both: Unicode License v3
(SPDX Unicode-3.0), a permissive licence: permission is granted to use, copy, modify, merge, publish and distribute the
data files provided the copyright and permission notice appear with the copies or in the documentation. The notice is in
app/src/main/assets/emoji/NOTICE.txt and docs/EMOJI.md. Nothing is taken from any keyboard or from any other emoji list.

  * tools/cldr-code/src/main/resources/org/unicode/cldr/util/data/emoji/emoji-test.txt (Unicode emoji 18.0 test data):
    the emoji, their order, the groups, the English names and which skin tones exist.
  * common/annotations/en.xml and common/annotationsDerived/en.xml (CLDR 49, English annotations): the search keywords of
    every emoji.

Output files (all UTF-8, LF, tab separated; lines starting with '#' are comments):

  emoji.txt       the emoji, in the order the panel shows them, by category:
                    "=smileys"            starts a category (smileys people animals food activities travel objects symbols flags)
                    "<emoji>"             an emoji without skin tones
                    "<emoji>\\t<v1> <v2> <v3> <v4> <v5>"  an emoji with its five uniform skin-tone variants (light .. dark)
                  Only fully-qualified emoji of the Unicode emoji data are listed. Variants whose people have different
                  skin tones (a handshake of a light and a dark hand) are left out, only the five uniform ones are kept.
  names_<lang>.txt  one line per emoji of emoji.txt, in the same order (so the files line up without repeating the emoji):
                    "<name>\\t<keyword>|<keyword>|..."
                  The first non-comment line is "set <n> <hash>": the number of emoji of emoji.txt and the first 12 hex
                  digits of the SHA-1 of its emoji list, so a names file for a different emoji.txt is noticed.
                  Another language is another names file: add its code to LANGS (the CLDR file must exist) and rebuild.
  suggest_<lang>.txt  the words that suggest an emoji while typing (the "Suggest emoji" setting), one line per word:
                    "<word>\t<index> [<index>]"   one or two emoji, as zero-based positions in emoji.txt, best first
                  The first non-comment line is "set <n> <hash>" like the names file. Words are folded (lower case, accents
                  and apostrophes removed, at least 3 letters). The lists come from tools/emoji/curated_suggest_<lang>.txt
                  (written for Kaon, CC0: authoritative, used first) and from the English names and keywords, by the rules
                  in derive_suggestions(): a word that is the whole name of an emoji, the last word of a name, or a keyword
                  that few emoji share. People, symbols and very common words are left out. Another language: add
                  curated_suggest_<lang>.txt (optional) and its code to LANGS.
"""
import argparse
import hashlib
import os
import re
import sys
import tempfile
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET

CLDR_TAG = "release-49"
RAW = "https://raw.githubusercontent.com/unicode-org/cldr/" + CLDR_TAG + "/"
EMOJI_TEST = ("tools/cldr-code/src/main/resources/org/unicode/cldr/util/data/emoji/emoji-test.txt",
              "795882e52a15dfb97e2cbc42037b7ebf58fc58d4bf17af28db6a3bd84c4ad79b")
# language code -> [(CLDR path, sha-256), ...]: the annotations and the derived annotations (hair colours, gendered and
# right-facing variants that CLDR derives from the others), the later file does not override the earlier
LANGS = {
    "en": [
        ("common/annotations/en.xml", "14d0e9bb5003c085250df4ac7bd7ba1e26d92e74174d7a3a2f42dc16e07fb155"),
        ("common/annotationsDerived/en.xml", "a4a6c1a4c341d94179cb116623c5f44c47400a5bc55da483423ef7430ecf622e"),
    ],
}
UNICODE_VERSION = "18.0"

# Unicode group name -> Kaon category, in the order the panel shows them.
GROUPS = [
    ("Smileys & Emotion", "smileys"),
    ("People & Body", "people"),
    ("Animals & Nature", "animals"),
    ("Food & Drink", "food"),
    ("Activities", "activities"),
    ("Travel & Places", "travel"),
    ("Objects", "objects"),
    ("Symbols", "symbols"),
    ("Flags", "flags"),
]
GROUP_TO_CAT = dict(GROUPS)
TONES = [0x1F3FB, 0x1F3FC, 0x1F3FD, 0x1F3FE, 0x1F3FF]
VS16 = 0xFE0F

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "emoji")


def fetch(rel, sha, cache):
    os.makedirs(cache, exist_ok=True)
    path = os.path.join(cache, rel.replace("/", "_"))
    if not os.path.exists(path):
        req = urllib.request.Request(RAW + rel, headers={"User-Agent": "kaon-emoji-build"})
        with urllib.request.urlopen(req, timeout=60) as r, open(path, "wb") as f:
            f.write(r.read())
    with open(path, "rb") as f:
        data = f.read()
    got = hashlib.sha256(data).hexdigest()
    if got != sha:
        sys.exit("%s: sha-256 is %s, expected %s (delete %s to download it again, or update the pin deliberately)" % (rel, got, sha, path))
    return data.decode("utf-8")


def text_of(cps):
    return "".join(chr(c) for c in cps)


def norm(cps):
    """The emoji without variation selectors and skin tones: how a base emoji and its variants are matched."""
    return tuple(c for c in cps if c != VS16 and c not in TONES)


def parse_emoji_test(src):
    """Returns {category: [(cps, name, {tone_index: cps})]} for the fully-qualified emoji, variants folded into their base."""
    cats = {c: [] for _, c in GROUPS}
    group = None
    entries = {c: [] for _, c in GROUPS}  # category -> [(cps, name)] in file order, tone variants included
    for line in src.splitlines():
        m = re.match(r"# group: (.+)$", line)
        if m:
            group = m.group(1).strip()
            continue
        if not line or line.startswith("#"):
            continue
        m = re.match(r"([0-9A-F ]+?)\s*;\s*(\S+)\s*# \S+ E[0-9.]+ (.+)$", line)
        if not m:
            sys.exit("unreadable line: " + line)
        cps = tuple(int(x, 16) for x in m.group(1).split())
        status, name = m.group(2), m.group(3)
        if status != "fully-qualified" or group not in GROUP_TO_CAT:
            continue  # components (skin tone swatches, hair), minimally-qualified and unqualified forms
        entries[GROUP_TO_CAT[group]].append((cps, name))
    for cat, items in entries.items():
        bases = {}  # normalised key -> index in cats[cat]
        for cps, name in items:
            tones = [c for c in cps if c in TONES]
            if not tones:
                bases[norm(cps)] = len(cats[cat])
                cats[cat].append([cps, name, {}])
        for cps, name in items:
            tones = [c for c in cps if c in TONES]
            if not tones:
                continue
            if len(set(tones)) != 1:
                continue  # people of different skin tones: not offered
            idx = bases.get(norm(cps))
            if idx is None:
                sys.exit("skin tone variant without a base emoji: " + text_of(cps))
            cats[cat][idx][2][TONES.index(tones[0])] = cps
    for cat, items in cats.items():
        for cps, name, variants in items:
            if variants and sorted(variants) != [0, 1, 2, 3, 4]:
                sys.exit("%s has %d uniform skin tone variants, expected 5" % (text_of(cps), len(variants)))
    return cats


def parse_annotations(src):
    """CLDR annotations: {emoji without variation selectors: [keywords]} (CLDR already removes U+FE0F from its keys)."""
    root = ET.fromstring(src)
    out = {}
    for a in root.iter("annotation"):
        if a.get("type") == "tts":
            continue
        cp = a.get("cp", "").replace(text_of([VS16]), "")
        out[cp] = [k.strip() for k in (a.text or "").split("|") if k.strip()]
    return out


# Words that are too common (function words, very general words) to suggest an emoji, in every language file the same
# English list is applied to the derived entries only; the curated file is trusted.
STOP = set("""
the and for with from that this these those there their them they then than what when where which while who whom whose why
how all any are was were has have had not but you your yours our ours his her hers its out off over under into onto upon
about above across after against along among around before behind below beside between beyond down during except inside
near next outside past since through throughout till toward towards until upward within without can could would should
will shall may might must did does doing done get got let just also very too only own same such some more most much many
few other another each every both either neither one two three four five six seven eight nine ten first second third last
new old big small little long short high low top bottom left right front back side face man woman men women person people
boy girl male female adult child children mark sign symbol button square circle shape sign key mark point line
type kind part whole piece thing stuff item object way use used using make made making take took taken give gave given
come came going went gone see saw seen look looks looking want like need let say said tell told ask asked
now here still even ever never always often again once soon already yet maybe really quite rather
bag bags arrow drops drop print root level hail ring mean well light talk hands hand location easy clearly creative suit
links link seat worker trim watch list mild wonder cards card shot drip beat wave float search action glow shine cycle
energy plant queen speak silence stress fail rage memo pin fork forest mercy neck feelings convenience comfortable
casual danger beauty disease writing paying worldwide classical manual liquid cooked cooking creative colorful
relaxed suspicious annoyed uneven grateful clouds stunned dying lust troops shedding sting wonder zest arrivals
hands story paper plate cover house home work room place table door window floor road street city town world
free open close closed open full empty fresh clean hard soft hot cold warm cool dry wet fast slow quick
good bad best better worse worst nice great fine true false real fake safe sure ready busy
time day days week month year years night morning evening today tomorrow yesterday hour minute
call calls help love like play game games point score win lose private bar view round extra send weight gear opening bare force mistake evidence repairs flash incoming outdoors
""".split())

# tier C is for concrete things: smileys keywords are fuzzy, the curated file covers those
TIER_C_SKIP = ("smileys", "people", "symbols", "flags")

TIER_CATS_SKIP = ("people", "symbols")


def fold_word(w):
    """The folded form of a word: lower case, accents and apostrophes removed, a trailing possessive dropped.
    Kaon's Kotlin side (TextFold) folds typed words the same way."""
    w = unicodedata.normalize("NFD", w.lower())
    w = "".join(c for c in w if not unicodedata.combining(c))
    for suffix in ("'s", "’s", "ʼs"):
        if w.endswith(suffix):
            w = w[: -len(suffix)]
    for a in ("'", "’", "ʼ", "`"):
        w = w.replace(a, "")
    return w


def words_of(text):
    out = []
    for raw in re.split(r"[^\w'’ʼ]+", text):
        w = fold_word(raw)
        if len(w) >= 3 and re.fullmatch(r"[a-z0-9]+", w):
            out.append(w)
    return out


def derive_suggestions(order, cat_of, names, kws):
    """Words -> up to two emoji indices, derived from the English names and keywords.

    Tier A: the word is the whole name of an emoji ("pizza", "taco").
    Tier B: the word is the last word of a name and at most four names end with it ("birthday cake" -> "cake").
    Tier C: the word is a name word or keyword of at most two emoji and has 4 or more letters.
    People and symbols are never derived (the curated file can name them). Tier A wins over B over C, then panel order.
    """
    use = {}   # word -> set of emoji that carry it as a name word or keyword
    last = {}  # word -> emoji whose name ends with it
    for i in range(len(order)):
        if cat_of[i] in TIER_CATS_SKIP:
            continue
        ws = set(words_of(names[i])) | set(w for k in kws[i] for w in words_of(k))
        for w in ws:
            use.setdefault(w, set()).add(i)
        nw = words_of(names[i])
        if nw:
            last.setdefault(nw[-1], []).append(i)
    cand = {}  # word -> [(tier, index)]
    for i in range(len(order)):
        if cat_of[i] in TIER_CATS_SKIP:
            continue
        name = names[i]
        if cat_of[i] == "flags":
            m = re.match(r"flag: ([A-Za-zÀ-ɏ' ]+)$", name)
            if m and " " not in m.group(1).strip():
                w = fold_word(m.group(1))
                if len(w) >= 4:
                    cand.setdefault(w, []).append((0, i))
            continue
        nw = words_of(name)
        if len(nw) == 1 and ":" not in name:
            cand.setdefault(nw[0], []).append((0, i))
    for w, idxs in last.items():
        if len(idxs) <= 4:
            for i in idxs:
                if cat_of[i] != "flags":
                    cand.setdefault(w, []).append((1, i))
    for w, idxs in use.items():
        if len(w) >= 4 and len(idxs) <= 2:
            for i in idxs:
                if cat_of[i] not in TIER_C_SKIP:
                    cand.setdefault(w, []).append((2, i))
    out = {}
    for w, items in cand.items():
        if w in STOP:
            continue
        seen, picked = set(), []
        for tier, i in sorted(items):
            if i not in seen:
                seen.add(i)
                picked.append((tier, i))
        best = picked[0][0]
        picked = [p for p in picked if p[0] == best][:2]
        out[w] = [i for _, i in picked]
    return out


def parse_curated(path, order):
    """tools/emoji/curated_suggest_<lang>.txt: "word emoji [emoji]" lines -> {word: [index]}. Every emoji must exist."""
    pos = {}
    for i, (s, _) in enumerate(order):
        pos.setdefault(s.replace(text_of([VS16]), ""), i)
    out = {}
    if not os.path.exists(path):
        return out
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split()
            w = fold_word(parts[0])
            if len(w) < 2 or not re.fullmatch(r"[a-z0-9]+", w):
                sys.exit("%s:%d: unusable word %r" % (path, n, parts[0]))
            idx = []
            for e in parts[1:3]:
                k = e.replace(text_of([VS16]), "")
                if k not in pos:
                    sys.exit("%s:%d: %r is not in the emoji list" % (path, n, e))
                if pos[k] not in idx:
                    idx.append(pos[k])
            if not idx:
                sys.exit("%s:%d: no emoji" % (path, n))
            out.setdefault(w, idx)  # the first line of a word wins
    return out


def build(cache):
    emoji_src = fetch(EMOJI_TEST[0], EMOJI_TEST[1], cache)
    m = re.search(r"# Version: (\S+)", emoji_src)
    if not m or m.group(1) != UNICODE_VERSION:
        sys.exit("emoji-test.txt is version %s, expected %s" % (m and m.group(1), UNICODE_VERSION))
    cats = parse_emoji_test(emoji_src)

    lines = [
        "# Kaon emoji list, generated by tools/emoji/build_emoji.py. Do not edit by hand.",
        "# Source: Unicode emoji %s (emoji-test.txt) via CLDR %s. Licence: Unicode License v3, see NOTICE.txt." % (UNICODE_VERSION, CLDR_TAG),
        "kaon-emoji 1",
    ]
    order = []  # (emoji text, name)
    cat_of = []
    for _, cat in GROUPS:
        lines.append("=" + cat)
        for cps, name, variants in cats[cat]:
            s = text_of(cps)
            if variants:
                s += "\t" + " ".join(text_of(variants[i]) for i in range(5))
            lines.append(s)
            order.append((text_of(cps), name))
            cat_of.append(cat)
    files = {"emoji.txt": "\n".join(lines) + "\n"}
    digest = hashlib.sha1("\n".join(e for e, _ in order).encode("utf-8")).hexdigest()[:12]

    for lang, sources in sorted(LANGS.items()):
        ann = {}
        for path, sha in sources:
            for k, v in parse_annotations(fetch(path, sha, cache)).items():
                ann.setdefault(k, v)
        out = [
            "# Kaon emoji names and search keywords (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
            "# Source: CLDR %s annotations/%s.xml and Unicode emoji %s. Licence: Unicode License v3, see NOTICE.txt." % (CLDR_TAG, lang, UNICODE_VERSION),
            "set %d %s" % (len(order), digest),
        ]
        missing = 0
        kw_all = []
        for s, name in order:
            kws = ann.get(s.replace(text_of([VS16]), ""))
            if kws is None:
                missing += 1
                kws = []
            kws = [k for k in kws if "\t" not in k and "|" not in k]
            kw_all.append(kws)
            out.append(name + "\t" + "|".join(kws))
        if missing > len(order) // 50:
            sys.exit("%s: %d emoji have no annotation" % (lang, missing))
        print("%s: %d emoji, %d without keywords" % (lang, len(order), missing))
        files["names_%s.txt" % lang] = "\n".join(out) + "\n"

        curated = parse_curated(os.path.join(os.path.dirname(os.path.abspath(__file__)), "curated_suggest_%s.txt" % lang), order)
        derived = derive_suggestions(order, cat_of, [n for _, n in order], kw_all)
        merged = dict(derived)
        merged.update(curated)
        sug = [
            "# Kaon emoji suggestions (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
            "# From tools/emoji/curated_suggest_%s.txt (CC0) and the names and keywords of names_%s.txt (Unicode License v3, see NOTICE.txt)." % (lang, lang),
            "set %d %s" % (len(order), digest),
        ]
        for w in sorted(merged):
            sug.append(w + "\t" + " ".join(str(i) for i in merged[w]))
        print("%s: %d suggestion words (%d curated, %d derived only)" % (lang, len(merged), len(curated), len(set(derived) - set(curated))))
        files["suggest_%s.txt" % lang] = "\n".join(sug) + "\n"
    return files


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cache", default=os.path.join(tempfile.gettempdir(), "kaon-emoji-cache"))
    ap.add_argument("--check", action="store_true", help="compare with the committed files instead of writing")
    args = ap.parse_args()
    files = build(args.cache)
    bad = False
    for name, text in sorted(files.items()):
        path = os.path.join(OUT, name)
        data = text.encode("utf-8")
        if args.check:
            have = open(path, "rb").read() if os.path.exists(path) else None
            if have != data:
                print("DIFFERS: " + path)
                bad = True
        else:
            os.makedirs(OUT, exist_ok=True)
            with open(path, "wb") as f:
                f.write(data)
            print("wrote %s (%d bytes)" % (path, len(data)))
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
