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
  chat_<lang>.txt  chat words and short phrases from tools/emoji/curated_chat_<lang>.txt (CC0, see its header):
                    "<word> [<word>...]\t<index> [<index>] [p<n>] [t] [w]"   "t": a topic (its emoji stays for a few more words
                    of the sentence); "w" as in suggest_<lang>.txt; "p<n>" on a phrase: its last word may be offered from its
                    first n letters, worked out for that word as for suggest_<lang>.txt (see phrase_starts()); a phrase with
                    "x" and no emoji ("rain check") offers nothing and keeps a topic word in it from counting as one.
                    The first non-comment line is "set <n> <hash>".
  suggest_<lang>.txt  the words that suggest an emoji while typing (the "Suggest emoji" setting), one line per word:
                    "<word>\t<index> [<index>] [p<n>]"   one or two emoji, as zero-based positions in emoji.txt, best first;
                    "p<n>" (optional): the word may already be suggested after its first n letters (see prefix_starts())
                    "w" (optional): the word begins another common word ("late", later): offered after its space, not while typed
                    (see waiting_words()); Kaon 0.1.6's rules ("Fewer emoji suggestions") do not read it
                  The first non-comment line is "set <n> <hash>" like the names file. Words are folded (lower case, accents
                  and apostrophes removed). A word gets a suggestion only if
                    - tools/emoji/curated_suggest_<lang>.txt (written for Kaon, CC0) lists it: every common word is there on purpose, or
                    - it is the whole name of an emoji ("pizza", "taco": derive_suggestions()), is not among the most frequent
                      words of the language (swipe/src/test/resources/swipe/en_wordfreq_50k.tsv, top 2,000), and the emoji is not a
                      person, a symbol or a flag.
                  Nothing is derived from keywords or from parts of names. tools/emoji/deny_suggest_<lang>.txt (religion, sexual
                  orientation, health, death and violence, drugs and drink, countries and flags, insults, and everyday words with
                  another meaning) removes any word, and the generator stops if the curated file names one. Those emoji stay in
                  the panel and in the search. Another language: add curated_suggest_<lang>.txt, deny_suggest_<lang>.txt and its
                  code to LANGS.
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
COMMON_WORDS = "swipe/src/test/resources/swipe/en_wordfreq_50k.tsv"
COMMON_TOP = 2000

TIER_CATS_SKIP = ("people", "symbols", "flags")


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


def read_word_list(path):
    """A word list file: words separated by spaces, comment lines start with '# '. Returns the folded words."""
    out = set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("# ") and line != "#":
                out.update(fold_word(w) for w in line.split())
    return out


def common_words(path, limit):
    """The first [limit] words of the English test lexicon (most frequent first), folded."""
    out = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            out.append(fold_word(line.split("\t")[0].split()[0]))
            if len(out) >= limit:
                break
    return set(out)


def derive_suggestions(order, cat_of, names, deny, common):
    """Words -> up to two emoji indices, derived from the English names: only the words that are the whole name of an
    emoji ("pizza", "taco", "banana"), as a plain single word, and only for things, animals, food, places and activities.
    Nothing is derived from keywords or from parts of names, from people, symbols or flags, from the deny list
    (tools/emoji/deny_suggest_<lang>.txt) or from the most frequent words of the language: those are suggested only when
    the curated file names them, so every common word has been looked at by a person."""
    out = {}
    for i in range(len(order)):
        if cat_of[i] in TIER_CATS_SKIP or ":" in names[i]:
            continue
        nw = words_of(names[i])
        if len(nw) != 1 or fold_word(names[i]) != nw[0]:
            continue
        w = nw[0]
        if w in STOP or w in deny or w in common:
            continue
        out.setdefault(w, [])
        if len(out[w]) < 2:
            out[w].append(i)
    return out


PREFIX_MIN = 4
ENDINGS = ("", "s", "es", "d", "ed", "ing", "er", "ers", "y", "ies")


def prefix_starts(words, lexicon):
    """word -> the shortest typed prefix (at least PREFIX_MIN letters, shorter than the word) at which the word may already be
    suggested, or no entry. A prefix qualifies only if no word of [lexicon] (the 50,000 most frequent words) starts with it
    unless that word is the suggested word with an ending ("birthd" for birthday: only birthday and birthdays begin with it),
    so a common word that merely begins like the suggested one ("compa" for company, compass) never shows its emoji."""
    out = {}
    lex = sorted(lexicon)
    for w in words:
        for n in range(PREFIX_MIN, len(w)):
            pre = w[:n]
            clash = False
            for c in lex:
                if c.startswith(pre) and not (c.startswith(w) and c[len(w):] in ENDINGS):
                    clash = True
                    break
            if not clash:
                out[w] = n
                break
    return out


# the "p<n>" and "w" marks are worked out against the test lexicon (COMMON_WORDS); the shipped files say so
LEXICON_NOTE = ("# p<n> and w are worked out from the most frequent English words in %s, derived from wordfreq data "
                "(https://github.com/rspeer/wordfreq, CC BY-SA 4.0) via the CleverKeys lexicon; no word list is shipped." % COMMON_WORDS)

WAIT_TOP = 20000
# endings after which a longer word is still the same word ("pizzas", "coolest"); not "y": "read" and "ready" are two words
WAIT_ENDINGS = ("", "s", "es", "d", "ed", "ing", "er", "ers", "est", "ier", "iest")


WAIT_MARGIN = 10


def word_frequencies(path, limit):
    """{folded word: frequency (0..255, a log scale)} of the first [limit] words of the English test lexicon."""
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            parts = line.rstrip("\n").split("\t")
            w = fold_word(parts[0].split()[0])
            out.setdefault(w, int(parts[1]) if len(parts) > 1 and parts[1].strip().isdigit() else 0)
            if len(out) >= limit:
                break
    return out


def waiting_words(words, freq):
    """The words that begin another common word about as frequent as themselves ([freq], the 20,000 most frequent words, on
    its log scale within WAIT_MARGIN): "late" (later), "hi" (him), "cat" (catch), "star" (start). While such a word is typed it
    may well become the other word, so its emoji waits for the space ("w" in the file). A word followed only by an ending
    ("pizzas", "coolest"), or whose longer words are much rarer than itself ("lol": lola, "love": lovely), does not wait."""
    import bisect
    lex = sorted(freq)
    out = set()
    for w in words:
        own = freq.get(w, 0)
        i = bisect.bisect_left(lex, w)
        while i < len(lex) and lex[i].startswith(w):
            c = lex[i]
            if c != w and c[len(w):] not in WAIT_ENDINGS and freq[c] >= own - WAIT_MARGIN:
                out.add(w)
                break
            i += 1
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


CHAT_MAX_WORDS = 4


def phrase_starts(keys, lexicon):
    """phrase -> the letters of its last word from which the phrase may be offered while that word is typed (as prefix_starts()
    works it out for a single word: never where a common word, the typed letters themselves included, merely begins like it:
    "have a good week" is not "have a good weekend"). Single words and blocking phrases get none."""
    lasts = sorted({k.split(" ")[-1] for k in keys if " " in k})
    starts = prefix_starts(lasts, lexicon)
    return {k: starts[k.split(" ")[-1]] for k in keys if " " in k and k.split(" ")[-1] in starts}


def parse_chat(path, order, deny):
    """tools/emoji/curated_chat_<lang>.txt: "<one to four words> = <emoji> [<emoji>] [topic]" lines ->
    {folded words joined by one space: ([index], topic)}. Every emoji must exist. "<two to four words> = -" is a phrase that
    offers nothing (an empty index list) and keeps a topic word in it from counting ("rain check"). A line holding a word of the deny list must
    start with "!" (the entry was looked at as a whole); without it the generator stops. Returns (entries, allowed), allowed
    being the entries that needed the "!"."""
    pos = {}
    for i, (s, _) in enumerate(order):
        pos.setdefault(s.replace(text_of([VS16]), ""), i)
    out = {}
    allowed = set()
    if not os.path.exists(path):
        return out, allowed
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if " = " not in line:
                sys.exit("%s:%d: no ' = ' in %r" % (path, n, line))
            left, right = line.split(" = ", 1)
            bang = left.startswith("!")
            words = [fold_word(w) for w in left.lstrip("!").split()]
            if not 1 <= len(words) <= CHAT_MAX_WORDS or any(not re.fullmatch(r"[a-z0-9]+", w) for w in words):
                sys.exit("%s:%d: unusable words %r" % (path, n, left))
            key = " ".join(words)
            denied = [w for w in words if w in deny]
            if denied and not bang:
                sys.exit("%s:%d: %r holds words of the deny list (%s); start the line with '!' if the whole entry is fine"
                         % (path, n, left, ", ".join(denied)))
            if bang and not denied:
                sys.exit("%s:%d: '!' on an entry without a word of the deny list" % (path, n))
            parts = right.split()
            if parts == ["-"]:
                if len(words) < 2:
                    sys.exit("%s:%d: only a phrase can block" % (path, n))
                if key in out:
                    sys.exit("%s:%d: %r is listed twice" % (path, n, key))
                out[key] = ([], False)
                continue
            topic = bool(parts) and parts[-1] == "topic"
            if topic:
                parts = parts[:-1]
            if not 1 <= len(parts) <= 2:
                sys.exit("%s:%d: one or two emoji expected" % (path, n))
            idx = []
            for e in parts:
                k = e.replace(text_of([VS16]), "")
                if k not in pos:
                    sys.exit("%s:%d: %r is not in the emoji list" % (path, n, e))
                if pos[k] not in idx:
                    idx.append(pos[k])
            if key in out:
                sys.exit("%s:%d: %r is listed twice" % (path, n, key))
            out[key] = (idx, topic)
            if bang:
                allowed.add(key)
    return out, allowed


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
        for s, name in order:
            kws = ann.get(s.replace(text_of([VS16]), ""))
            if kws is None:
                missing += 1
                kws = []
            kws = [k for k in kws if "\t" not in k and "|" not in k]
            out.append(name + "\t" + "|".join(kws))
        if missing > len(order) // 50:
            sys.exit("%s: %d emoji have no annotation" % (lang, missing))
        print("%s: %d emoji, %d without keywords" % (lang, len(order), missing))
        files["names_%s.txt" % lang] = "\n".join(out) + "\n"

        curated = parse_curated(os.path.join(os.path.dirname(os.path.abspath(__file__)), "curated_suggest_%s.txt" % lang), order)
        here = os.path.dirname(os.path.abspath(__file__))
        deny = read_word_list(os.path.join(here, "deny_suggest_%s.txt" % lang))
        common = common_words(os.path.join(here, "..", "..", COMMON_WORDS), COMMON_TOP)
        clash = sorted(set(curated) & deny)
        if clash:
            sys.exit("curated_suggest_%s.txt names words of the deny list: %s" % (lang, ", ".join(clash)))
        derived = derive_suggestions(order, cat_of, [n for _, n in order], deny, common)
        merged = dict(derived)
        merged.update(curated)
        sug = [
            "# Kaon emoji suggestions (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
            "# From tools/emoji/curated_suggest_%s.txt (CC0) and the names and keywords of names_%s.txt (Unicode License v3, see NOTICE.txt)." % (lang, lang),
            LEXICON_NOTE,
            "set %d %s" % (len(order), digest),
        ]
        lexicon = common_words(os.path.join(here, "..", "..", COMMON_WORDS), 60000)
        starts = prefix_starts(merged, lexicon)
        wait_lex = word_frequencies(os.path.join(here, "..", "..", COMMON_WORDS), WAIT_TOP)
        waits = waiting_words(merged, wait_lex)
        for w in sorted(merged):
            sug.append(w + "\t" + " ".join(str(i) for i in merged[w]) + (" p%d" % starts[w] if w in starts else "") + (" w" if w in waits else ""))
        print("%s: %d suggestion words (%d curated, %d derived only)" % (lang, len(merged), len(curated), len(set(derived) - set(curated))))
        files["suggest_%s.txt" % lang] = "\n".join(sug) + "\n"

        chat, allowed = parse_chat(os.path.join(here, "curated_chat_%s.txt" % lang), order, deny)
        if chat:
            lines_chat = [
                "# Kaon chat words and phrases that suggest an emoji (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
                "# From tools/emoji/curated_chat_%s.txt (CC0). Words are folded and joined by one space; \"t\" marks a topic, \"w\" a word that waits for its space, \"p<n>\" the letters of a phrase's last word from which it is offered, \"x\" a phrase that offers nothing." % lang,
                LEXICON_NOTE,
                "set %d %s" % (len(order), digest),
            ]
            chat_waits = waiting_words([k for k in chat if " " not in k], wait_lex)
            chat_starts = phrase_starts([k for k in chat if chat[k][0]], lexicon)
            for key in sorted(chat):
                idx, topic = chat[key]
                if not idx:
                    lines_chat.append(key + "\tx")
                    continue
                lines_chat.append(key + "\t" + " ".join(str(i) for i in idx) + (" p%d" % chat_starts[key] if key in chat_starts else "")
                                  + (" t" if topic else "") + (" w" if key in chat_waits else ""))
            print("%s: %d chat entries (%d phrases, %d topics, %d looked at past the deny list: %s)" % (
                lang, len(chat), sum(1 for k in chat if " " in k), sum(1 for v in chat.values() if v[1]), len(allowed),
                ", ".join(sorted(allowed))))
            files["chat_%s.txt" % lang] = "\n".join(lines_chat) + "\n"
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
