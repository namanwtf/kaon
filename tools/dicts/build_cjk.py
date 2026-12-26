#!/usr/bin/env python3
"""The data of the Korean, Japanese and Chinese layouts (docs/CJK.md), built from pinned open sources.

  ko  app/src/main/assets/dicts/ko.kdic   Korean words, each stored as the keys it is typed with on the 2-set layout
                                          (가방 as ㄱㅏㅂㅏㅇ), so a syllable half typed finds its words. From the Korean list
                                          of FrequencyWords (OpenSubtitles 2018 word counts, CC BY-SA 4.0).
  ja  app/src/main/assets/dicts/ja.kconv  Kana to kanji: Mozc's open dictionary (IPAdic and the Okinawa dictionary, BSD-3 and
                                          the NAIST/ICOT notices) with its parts of speech and connection costs.
  zh  app/src/main/assets/dicts/zh.kconv  Pinyin to Simplified Chinese: rime-ice's base word list and 8105-character table
                                          (GPL-3.0), with the words also by their syllables' initials and, where Pinyin
                                          writes one, with the apostrophe between syllables (xi'an).
      app/src/main/assets/dicts/zh-hant.kconv  Simplified to Traditional characters: OpenCC's STPhrases and STCharacters
                                          (Apache-2.0), for the Traditional Chinese layout.

Every source is downloaded from a pinned commit and checked against its SHA-256 before it is read; nothing else is fetched.
The files are written exactly the same way on every machine (sorted, no time stamps), so CI rebuilds them and compares.

Usage:
  python3 -I build_cjk.py [--cache DIR] [ko ja zh zh-hant]           # writes the files (all by default)
  python3 -I build_cjk.py --check [--cache DIR] [ko ja zh zh-hant]   # exit 1 if a committed file is not what the sources give
"""
import argparse
import hashlib
import math
import os
import sys
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "dicts")
sys.path.insert(0, HERE)
import kdic  # noqa: E402  (the KDIC writer next to this file)

RAW = "https://raw.githubusercontent.com/"

# name: (url, sha256)
SOURCES = {
    "ko_50k.txt": (RAW + "hermitdave/FrequencyWords/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018/ko/ko_50k.txt",
                   "8d00401b6728c8d6feeaa5455583c1a33408dd020aae4aa55609b25004d1d99d"),
}
MOZC = RAW + "google/mozc/83e3c2bc7dd937cdfaeefc12dffce68a1e4a58bb/src/data/dictionary_oss/"
for _i, _sha in enumerate([
    "5b81c3daccdb4cd61606d61f136ed1f553df64ffde3f3ebcb586e389fb298f83", "1cc98c17fb138adacfa380074519923b3509fa6b153eb2bb71ca0889e090c80a",
    "5541d559213a80dfd63c81b1e6976f20d5321342103cdb1e3b8aeb727fb4f99f", "2f40116c3fc09edea0989f2856f556a34d25f1cc239b56e7243e175c30290a8f",
    "1b08889c527afc3dad403f89452d1fc60187fed8131eb1101ffadb0ecb82bc9a", "614b4b8246173e68d80bfaae897dfb4990eac3ee9c8bb2eedc3c1f2a3d681d00",
    "f22dd6184e46e49ec302b42746626af3d4e0ecd269b3b96316e57343af777c34", "d05ecfb3d4e4ae721637dba56ff63057255ebb8e350b0e2996796df9323a5755",
    "b5446c22b68efed2f8b070abd8b127d352a74c21398e59ab40dbf5b4f8ae8906", "1258bf824c44186917a6501884f336b7c04aad1983e7d7e60573800ef39aa886",
]):
    SOURCES["mozc-dictionary%02d.txt" % _i] = (MOZC + "dictionary%02d.txt" % _i, _sha)
SOURCES["mozc-connection_single_column.txt"] = (MOZC + "connection_single_column.txt",
                                               "07aa59453223ecbff74739b5219da7bfdc6a3691a6f8a13a56fc2d4d509432c5")
RIME_ICE = RAW + "iDvel/rime-ice/1b6b7d8f02889df9a7fb17e6597bcb4b3835c8f9/cn_dicts/"
SOURCES["rime-ice-8105.dict.yaml"] = (RIME_ICE + "8105.dict.yaml", "1f9a42b91dea6982baee2551981780271aeffd78876662b9c9f324e56b37b120")
SOURCES["rime-ice-base.dict.yaml"] = (RIME_ICE + "base.dict.yaml", "1de30492140ebe050d221f29af612f8ec3c1e8045487c8777c89c131c8e715cb")
OPENCC = RAW + "BYVoid/OpenCC/556ed22496d650bd0b13b6c163be9814637970ae/data/dictionary/"  # the tag ver.1.1.9
SOURCES["opencc-STCharacters.txt"] = (OPENCC + "STCharacters.txt", "ed1d268e0ad028511dcf5b0089faed0a980ad332449ec11d481ceefde6879f41")
SOURCES["opencc-STPhrases.txt"] = (OPENCC + "STPhrases.txt", "17fece21a28f3db2dc32397abd73d21ae73261c3f295fa6a3fe64b5e8d8b554b")


def fetch(name, cache):
    url, pin = SOURCES[name]
    path = os.path.join(cache, name)
    if not os.path.isfile(path):
        os.makedirs(cache, exist_ok=True)
        tmp = path + ".part"
        with urllib.request.urlopen(url, timeout=120) as r, open(tmp, "wb") as f:
            while True:
                b = r.read(1 << 20)
                if not b:
                    break
                f.write(b)
        os.replace(tmp, path)
    with open(path, "rb") as f:
        data = f.read()
    got = hashlib.sha256(data).hexdigest()
    if got != pin:
        raise SystemExit("error: %s has SHA-256 %s, pinned %s (delete %s to fetch it again)" % (name, got, pin, path))
    return data


# ---- Korean ----

HANGUL_BASE = 0xAC00
INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
FINALS = "ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
SPLIT = {"ㅘ": "ㅗㅏ", "ㅙ": "ㅗㅐ", "ㅚ": "ㅗㅣ", "ㅝ": "ㅜㅓ", "ㅞ": "ㅜㅔ", "ㅟ": "ㅜㅣ", "ㅢ": "ㅡㅣ",
         "ㄳ": "ㄱㅅ", "ㄵ": "ㄴㅈ", "ㄶ": "ㄴㅎ", "ㄺ": "ㄹㄱ", "ㄻ": "ㄹㅁ", "ㄼ": "ㄹㅂ", "ㄽ": "ㄹㅅ", "ㄾ": "ㄹㅌ",
         "ㄿ": "ㄹㅍ", "ㅀ": "ㄹㅎ", "ㅄ": "ㅂㅅ"}
KO_MAX_KEYS = 30  # the engine searches words of up to 38 letters (TrieSearch.MAX_DEPTH - 2); a long eojeol is rare anyway
KO_MIN_COUNT = 3


def hangul_keys(word):
    """The keys of the 2-set layout [word] is typed with (Hangul.keys in the app): 값 is ㄱㅏㅂㅅ."""
    out = []
    for c in word:
        i = ord(c) - HANGUL_BASE
        if not 0 <= i < 11172:
            return None
        out.append(INITIALS[i // 588])
        v = VOWELS[(i // 28) % 21]
        out.append(SPLIT.get(v, v))
        t = i % 28
        if t:
            f = FINALS[t - 1]
            out.append(SPLIT.get(f, f))
    return "".join(out)


def build_ko(cache):
    text = fetch("ko_50k.txt", cache).decode("utf-8")
    counts = {}
    for line in text.splitlines():
        parts = line.split(" ")
        if len(parts) != 2:
            continue
        word, n = parts[0], int(parts[1])
        if n < KO_MIN_COUNT:
            continue
        keys = hangul_keys(word)
        if keys is None or len(keys) > KO_MAX_KEYS:
            continue  # a word with anything but Hangul syllables (Latin letters, digits, a lone jamo) is left out
        counts[keys] = counts.get(keys, 0) + n
    total = sum(counts.values())
    offensive = []
    with open(os.path.join(HERE, "offensive", "ko.extra.txt"), encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#"):
                offensive.append(hangul_keys(line))
    words = []
    for keys, n in counts.items():
        zipf = math.log10(n * 1e9 / total)
        freq = max(1, min(255, int(round(zipf * 32))))
        flags = kdic.FLAG_OFFENSIVE if any(o in keys for o in offensive) else 0
        words.append((keys, freq, flags))
    KDIC_WORDS["ko"] = len(words)
    return {"ko.kdic": kdic.write_kdic("ko", words)}


KDIC_WORDS = {}  # language: the words of its .kdic just built, for its line in dicts/manifest.tsv


def manifest_line(lang, data):
    return "\t".join([lang, str(KDIC_WORDS[lang]), str(len(data)), hashlib.sha256(data).hexdigest()])


def manifest_ok(lang, data, write):
    """The dictionaries' manifest (dicts/manifest.tsv, written by build_dicts.py) has a line for every .kdic of the folder:
    [lang]'s is kept here. Returns whether it was right."""
    path = os.path.join(ASSETS, "manifest.tsv")
    with open(path, encoding="utf-8") as f:
        lines = f.read().splitlines()
    want = manifest_line(lang, data)
    have = [l for l in lines if l.split("\t")[0] == lang]
    if have == [want]:
        return True
    if write:
        lines = [l for l in lines if l.split("\t")[0] != lang] + [want]
        with open(path, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    return False


# ---- the conversion dictionary (KCNV), for Japanese and Chinese ----
#
# A reading (hiragana for Japanese, toneless Pinyin letters for Chinese) to the words written for it, each with a cost (lower is
# likelier), and for Japanese each word's part of speech on its left and right side (Mozc's ids) with Mozc's table of what one
# part of speech costs after another. Read by ime/cjk/ConversionDictionary.kt straight from the file (memory-mapped: nothing is
# copied onto the heap). Little-endian:
#   header (24 bytes): "KCNV", u16 version (1), u16 flags (bit 0: parts of speech and the connection table), u32 number of
#     readings N, u32 offset of the records, u32 offset of the connection table (0: none), u16 its size D, u16 its scale
#   index: N x u32, the offset of each reading's record from the start of the records, readings sorted by UTF-16 code units
#   record: u8 reading length, the reading (UTF-16 code units), u8 number of words, then per word: u16 cost, [u16 left id,
#     u16 right id], u8 length, the word (UTF-16 code units); cheapest first
#   connection table: D x D bytes, row the right id of a word, column the left id of the next (0: the sentence's start or
#     end); the cost is the byte times the scale
KCNV_MAX_WORDS = 24


def write_kcnv(entries, connection=None, dim=0, scale=0):
    """entries: {reading: [(word, cost, left, right)]} -> bytes; connection: dim*dim bytes or None."""
    import struct
    pos = connection is not None
    keys = sorted(entries, key=lambda k: k.encode("utf-16-be"))
    records = bytearray()
    index = []
    for k in keys:
        words = sorted(entries[k], key=lambda w: (w[1], w[0].encode("utf-16-be"), w[2], w[3]))[:KCNV_MAX_WORDS]
        ku = k.encode("utf-16-le")
        assert 0 < len(ku) // 2 <= 255, k
        index.append(len(records))
        records += struct.pack("<B", len(ku) // 2) + ku + struct.pack("<B", len(words))
        for w, c, left, right in words:
            wu = w.encode("utf-16-le")
            assert 0 < len(wu) // 2 <= 255, w
            records += struct.pack("<H", max(0, min(65535, c)))
            if pos:
                records += struct.pack("<HH", left, right)
            records += struct.pack("<B", len(wu) // 2) + wu
    start = 24 + 4 * len(keys)
    table = start + len(records) if pos else 0
    head = b"KCNV" + struct.pack("<HHIIIHH", 1, 1 if pos else 0, len(keys), start, table, dim, scale)
    out = head + struct.pack("<%dI" % len(index), *index) + records
    if pos:
        assert len(connection) == dim * dim
        out += connection
    return bytes(out)


# ---- Japanese ----

JA_MAX_COST = 6400       # Mozc's costs: about 500 x -ln(p); the cheapest ~15% of its 1.28 million entries
JA_SHORT_MAX_COST = 7600  # a reading of one or two kana keeps more words (particles, endings, single kanji)
JA_MAX_READING = 24


def is_kana_reading(r):
    return all("\u3041" <= c <= "\u3096" or c in "ー" for c in r)


JA_CONNECTION_SCALE = 64  # Mozc's connection costs go to 15 281: in steps of 64 they fit a byte


def build_ja(cache):
    entries = {}
    for i in range(10):
        text = fetch("mozc-dictionary%02d.txt" % i, cache).decode("utf-8")
        for line in text.splitlines():
            p = line.split("\t")
            if len(p) != 5:
                continue
            reading, left, right, cost, word = p[0], int(p[1]), int(p[2]), int(p[3]), p[4]
            if not reading or len(reading) > JA_MAX_READING or not is_kana_reading(reading) or len(word) > 64:
                continue
            if cost > (JA_SHORT_MAX_COST if len(reading) <= 2 else JA_MAX_COST):
                continue
            words = entries.setdefault(reading, {})
            key = (word, left, right)
            if cost < words.get(key, 1 << 30):
                words[key] = cost
    lines = fetch("mozc-connection_single_column.txt", cache).decode("ascii").split()
    dim = int(lines[0])
    costs = lines[1:]
    assert len(costs) == dim * dim
    table = bytes(min(255, (int(c) + JA_CONNECTION_SCALE // 2) // JA_CONNECTION_SCALE) for c in costs)
    flat = {r: [(w, c, left, right) for (w, left, right), c in ws.items()] for r, ws in entries.items()}
    return {"ja.kconv": write_kcnv(flat, table, dim, JA_CONNECTION_SCALE)}


# ---- Chinese (Simplified) ----

ZH_MIN_WEIGHT = 1000     # rime-ice's word weights (its frequencies): the ~240 000 likeliest words of its 540 000
ZH_CHAR_SCALE = 0.01     # the character table's weights are counted on another scale (characters of a 2.5 billion character
                         # corpus): a hundredth puts a single character where a word of that frequency would be
ZH_MAX_READING = 40      # letters (Converter.MAX_WORD_CHINESE)
ZH_COST_SCALE = 500      # cost = 500 x -ln(the word's share of all the weights), as Mozc's for Japanese


ZH_INITIALS_MIN = 2       # words of 2 or 3 syllables are also kept by their initials (zg: 中国), in capitals (ZG), a reading
ZH_INITIALS_MAX = 3       # (4: 0.7 MB more to download); the app looks up only when everything typed is consonants
ZH_INITIALS_WORDS = 8     # the likeliest words of each initials
ZH_INITIALS_COST = 1000   # initials say less than syllables: a little dearer than the word typed in full
VOWELS_START = "aoe"      # Pinyin writes an apostrophe before a syllable that starts with one of these (xi'an, fang'an)


def rime_rows(text):
    """The (word, syllables, weight) of a rime dictionary: after its "..." line, word TAB syllables TAB weight; # is a comment."""
    body = text.split("\n...\n", 1)[-1]
    for line in body.splitlines():
        if not line or line.startswith("#"):
            continue
        p = line.split("\t")
        if len(p) < 3 or not p[2].strip().isdigit():
            continue
        letters = p[1].replace(" ", "")
        if not letters.isascii() or not letters.isalpha() or not letters.islower():
            continue
        yield p[0], tuple(p[1].split(" ")), int(p[2])


def build_zh(cache):
    import math
    weights = {}
    for word, syllables, w in rime_rows(fetch("rime-ice-base.dict.yaml", cache).decode("utf-8")):
        if w >= ZH_MIN_WEIGHT and len("".join(syllables)) <= ZH_MAX_READING and len(word) <= 32:
            weights[(syllables, word)] = max(weights.get((syllables, word), 0), w)
    for word, syllables, w in rime_rows(fetch("rime-ice-8105.dict.yaml", cache).decode("utf-8")):
        if len("".join(syllables)) <= ZH_MAX_READING:
            weights[(syllables, word)] = max(weights.get((syllables, word), 0), int(w * ZH_CHAR_SCALE))
    total = sum(weights.values())
    entries = {}
    initials = {}
    for (syllables, word), w in weights.items():
        cost = int(round(ZH_COST_SCALE * math.log(total / max(1, w))))
        letters = "".join(syllables)
        entries.setdefault(letters, []).append((word, cost, 0, 0))
        # the reading with the apostrophe Pinyin writes before a syllable starting with a, o or e (xi'an: 西安, not 先)
        split = syllables[0] + "".join(("'" + x) if x[0] in VOWELS_START else x for x in syllables[1:])
        if split != letters and len(split) <= ZH_MAX_READING:
            entries.setdefault(split, []).append((word, cost, 0, 0))
        if ZH_INITIALS_MIN <= len(syllables) <= ZH_INITIALS_MAX and all(x[0] not in VOWELS_START + "iuv" for x in syllables):
            initials.setdefault("".join(x[0] for x in syllables).upper(), []).append((word, cost + ZH_INITIALS_COST, 0, 0))
    for key, words in initials.items():
        entries[key] = sorted(words, key=lambda w: (w[1], w[0].encode("utf-16-be")))[:ZH_INITIALS_WORDS]
    return {"zh.kconv": write_kcnv(entries)}


# ---- Traditional Chinese: OpenCC's Simplified to Traditional table ----

ZH_HANT_MAX_PHRASE = 16  # Variant.MAX_PHRASE in the app


def opencc_rows(text):
    """OpenCC's dictionary lines: simplified TAB traditional [SPACE other traditional ...]; the first is OpenCC's default."""
    for line in text.splitlines():
        p = line.split("\t")
        if len(p) == 2 and p[0] and p[1]:
            yield p[0], p[1].split(" ")[0]


def opencc_convert(text, table):
    """OpenCC's conversion (Variant.convert in the app): from the start, the longest phrase of [table] the text starts with."""
    out = []
    i = 0
    while i < len(text):
        for n in range(min(ZH_HANT_MAX_PHRASE, len(text) - i), 0, -1):
            t = table.get(text[i:i + n])
            if t is not None:
                out.append(t)
                i += n
                break
        else:
            out.append(text[i])
            i += 1
    return "".join(out)


def build_zh_hant(cache):
    chars = dict(opencc_rows(fetch("opencc-STCharacters.txt", cache).decode("utf-8")))
    phrases = dict(opencc_rows(fetch("opencc-STPhrases.txt", cache).decode("utf-8")))
    assert max(len(p) for p in phrases) <= ZH_HANT_MAX_PHRASE
    full = dict(chars)
    full.update(phrases)
    # only what changes the text: a character written the same, and a phrase that its characters (and the phrases kept) already
    # convert the same way, are left out; the rest converts every OpenCC phrase exactly as OpenCC's full table does
    table = {s: t for s, t in chars.items() if s != t}
    while True:
        added = {s: t for s, t in phrases.items() if s not in table and opencc_convert(s, table) != t}
        if not added:
            break
        table.update(added)
    for s, t in phrases.items():
        assert opencc_convert(s, table) == opencc_convert(s, full), s
    return {"zh-hant.kconv": write_kcnv({s: [(t, 0, 0, 0)] for s, t in table.items()})}


BUILDERS = {"ko": build_ko, "ja": build_ja, "zh": build_zh, "zh-hant": build_zh_hant}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--cache", default=os.path.join(ROOT, "build", "cjk-sources"))
    ap.add_argument("langs", nargs="*", default=sorted(BUILDERS))
    args = ap.parse_args()
    bad = 0
    for lang in args.langs:
        for name, data in BUILDERS[lang](args.cache).items():
            path = os.path.join(ASSETS, name)
            if args.check:
                with open(path, "rb") as f:
                    same = f.read() == data
                if same and name.endswith(".kdic") and not manifest_ok(lang, data, write=False):
                    print("DIFF dicts/manifest.tsv has no right line for %s" % lang)
                    same = False
                print("%s %s (%d bytes)" % ("ok  " if same else "DIFF", name, len(data)))
                bad += 0 if same else 1
            else:
                with open(path, "wb") as f:
                    f.write(data)
                if name.endswith(".kdic"):
                    manifest_ok(lang, data, write=True)
                print("wrote %s (%d bytes)" % (name, len(data)))
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
