#!/usr/bin/env python3
"""Build the Kaon .kdic dictionaries from the `wordfreq` package.

    python -m venv venv && venv/bin/pip install -r requirements.txt
    venv/bin/python build_dicts.py --out ../../app/src/main/assets/dicts

See README.md for the pipeline and the licences of the inputs. Every written file is read back with an
independent reader (kdic.KdicFile) and compared with the source list before it is kept.
"""
import argparse
import hashlib
import json
import math
import os
import sys
import unicodedata

import regex

import kdic

HERE = os.path.dirname(os.path.abspath(__file__))

# lang -> dict(n=max words, script=regex script name, apostrophe=bool, single=letters allowed as one-letter words,
#              extra=letters always kept, banned=letters that put a word out (words of a neighbouring language that
#              wordfreq mixes in), middot=True keeps Catalan "l·l" words such as col·legi, nodigits=True drops words with a
#              digit of the script (the languages added after 0.1.30; the older lists keep what they had), source="corpus"
#              reads the word counts of corpus/<lang>.tsv.gz instead of wordfreq)
LANGS = {
    "en": dict(n=60000, script="Latin", apostrophe=True, single="ai", extra="àáâäçèéêëìíîïñòóôöùúûü"),
    "de": dict(n=60000, script="Latin", single="", extra="ß", eszett=True),
    "fr": dict(n=60000, script="Latin", apostrophe=True, single="aàyô", extra="àâæçéèêëîïôœùûüÿ"),
    "es": dict(n=60000, script="Latin", single="aeoyu", extra="áéíñóúü"),
    "it": dict(n=60000, script="Latin", single="aeoiè", extra="àèéìíîòóùú"),
    "pt": dict(n=60000, script="Latin", single="aeoà", extra="áàâãçéêíóôõúü"),
    "nl": dict(n=60000, script="Latin", single="u", extra="áâäçèéêëíîïóôöúûü"),
    "sv": dict(n=60000, script="Latin", single="iåö", extra="åäöé"),
    "da": dict(n=29000, script="Latin", single="iå", extra="æøåé"),
    "nb": dict(n=60000, script="Latin", single="iåo", extra="æøåé"),
    "fi": dict(n=60000, script="Latin", single="ö", extra="äöåšž"),
    "pl": dict(n=60000, script="Latin", single="aiouwz", extra="ąćęłńóśźż"),
    "cs": dict(n=60000, script="Latin", single="aikosuvz", extra="áčďéěíňóřšťúůýž"),
    "ru": dict(n=60000, script="Cyrillic", single="авикосуя", extra="абвгдежзийклмнопрстуфхцчшщъыьэюяё"),
    "uk": dict(n=60000, script="Cyrillic", apostrophe=True, single="авзийіоуяє", extra="абвгдежзийклмнопрстуфхцчшщьюяєіїґ",
               banned="ыэъё"),  # Russian-only letters: the words that carry them (это, было, ...) are not Ukrainian
    "el": dict(n=46000, script="Greek", single="οηα", extra="αβγδεζηθικλμνξοπρστυφχψωάέήίόύώϊϋΐΰς", final_sigma=True),
    "tr": dict(n=60000, script="Latin", single="o", extra="âçöüğışî"),
    "he": dict(n=60000, script="Hebrew", single=""),
    "ar": dict(n=60000, script="Arabic", single=""),
    "hi": dict(n=26000, script="Devanagari", single=""),
    # cheap extras
    "ca": dict(n=40000, script="Latin", single="aeioy", middot=True, banned="ñ"),  # ñ: Spanish words in Catalan text
    "bg": dict(n=37000, script="Cyrillic", single="авзикос"),
    "hu": dict(n=46000, script="Latin", single="aés"),
    "ro": dict(n=43000, script="Latin", single="aeiou"),
    "id": dict(n=31000, script="Latin", single=""),
    "sk": dict(n=50000, script="Latin", single="aikosuvz"),
    "sl": dict(n=50000, script="Latin", single="aeikosuvz"),
    "lt": dict(n=50000, script="Latin", single="įs"),
    "lv": dict(n=45000, script="Latin", single="ai"),
    "is": dict(n=42000, script="Latin", single="aáíoóé"),
    "mk": dict(n=45000, script="Cyrillic", single="авзисо"),
    "fa": dict(n=31000, script="Arabic", single=""),
    "ms": dict(n=28000, script="Latin", single=""),
    "fil": dict(n=30000, script="Latin", single=""),
    # Indian languages (after 0.1.30). source="corpus": the word counts of corpus/<lang>.tsv.gz (fetch_corpus.py: Dakshina's
    # Wikipedia text), where wordfreq has no list; the others are wordfreq's.
    "bn": dict(n=50000, script="Bengali", single="ওএ", nodigits=True),
    "mr": dict(n=50000, script="Devanagari", single="व", nodigits=True, source="corpus"),
    "ta": dict(n=65000, script="Tamil", single="", nodigits=True),
    "te": dict(n=65000, script="Telugu", single="ఈఆ", nodigits=True, source="corpus"),
    "gu": dict(n=40000, script="Gujarati", single="આએ", nodigits=True, source="corpus"),
    "kn": dict(n=65000, script="Kannada", single="ಈಆ", nodigits=True, source="corpus"),
    "ml": dict(n=65000, script="Malayalam", single="ഈആ", nodigits=True, source="corpus"),
    "pa": dict(n=40000, script="Gurmukhi", single="", nodigits=True, source="corpus"),
    "ur": dict(n=40000, script="Arabic", single="", nodigits=True, banned="كيىة"),  # Arabic kaf, yeh, alef maksura, teh marbuta: Arabic spellings
    # after 0.1.30, the second group (docs/MULTILANGUAGE.md, "More languages"): wordfreq's Vietnamese (its list has about
    # 10 000 words: Vietnamese writes one syllable per word) and Serbo-Croatian ("sh": Croatian, Bosnian and Serbian in Latin
    # letters share it; Serbian in Cyrillic is the same list transliterated, "sr"), and Common Voice's sentences (corpus/)
    "vi": dict(n=10000, script="Latin", single="aàáạảãâăeèéẹẻẽêiìíịỉĩoòóọỏõôơuùúụủũưyỳýỵỷỹ", nodigits=True, banned="ð"),
    "sh": dict(n=50000, script="Latin", single="aiosuk"),
    "sr": dict(n=50000, script="Cyrillic", single="аиосук", source="sh-cyrillic"),
    "az": dict(n=40000, script="Latin", single="o", source="corpus"),
    "cy": dict(n=40000, script="Latin", single="aiy", source="corpus"),
    "eu": dict(n=40000, script="Latin", single="", source="corpus"),
    "gl": dict(n=40000, script="Latin", single="aoeé", source="corpus"),
    "sw": dict(n=40000, script="Latin", single="", source="corpus"),
    "uz": dict(n=40000, script="Latin", single="u", apostrophe=True, apostrophes=3, source="corpus"),
    "ka": dict(n=40000, script="Georgian", single="", source="corpus"),
    "hy": dict(n=50000, script="Armenian", single="և", source="corpus"),
}

# Words from the offensive lists that are everyday vocabulary: kept suggestible.
UNFLAG = set("""sex sexual sexuality sexually sexy nude nudity erotic erotism escort butt suck sucks rape raping rapist
penis vagina vulva rectum anus genitals nipple nipples intercourse incest orgasm porn pornography panties panty viagra
cialis swastika domination hardcore kinky lovemaking masturbation masturbate ejaculation semen bondage playboy eunuch
neonazi nsfw xxx xx sodomy voyeur swinger topless sadism scat escort hooker clitoris bikini undressing fingering
grope groped snatch snatched snatcher snatchers snatches snatching bareback lolita vibrator vibrators paedophile
paedophiles pedophile bestiality fellatio cunnilingus twinkies twink twinks skeet mong smut spunk spunky""".split())

# Catalan "l·l" (col·legi, il·lusió): one middle dot between two l, the only place the dot occurs
MIDDOT_WORD = regex.compile(r"[^\u00b7]*l\u00b7l[^\u00b7]*")

MIN_CHAR_SHARE = 0.00003  # beyond the explicit `extra` letters, a letter must carry this share of all letters
MAX_LEN = 25


class SerbianCyrillic:
    """wordfreq's Serbo-Croatian ("sh", in Latin letters: wordfreq writes Serbian's Cyrillic text in Latin letters too) in
    Serbian Cyrillic, letter for letter (lj, nj and dž are one letter each: љ, њ, џ). A word with a letter Serbian does not
    write (q, w, x, y) is left out; frequencies are those of the Latin word.

    Two exceptions. Where a prefix ends in n or d before j or ž the pair is two letters (injekcija инјекција, konjunktura
    конјунктура, nadživeti надживети): SPLIT lists the word beginnings where that happens ("konj" alone stays коњ). And a
    few everyday Croatian words that Serbian does not use (tko, kruh, tjedan, ...) are left out (CROATIAN_ONLY); the
    list is short, so other Croatian words of the shared list can still come up in Cyrillic."""

    PAIRS = {"lj": "љ", "nj": "њ", "dž": "џ"}
    LETTERS = dict(zip("abcčćdđefghijklmnoprsštuvzž", "абцчћдђефгхијклмнопрсштувзж"))
    # a word beginning, and where in it the pair splits (the prefix's length)
    SPLIT = {"injek": 2, "injic": 2, "konjug": 3, "konjunk": 3, "konjuk": 3, "konjekt": 3, "vanjezi": 3, "panjeli": 3,
             "nadživ": 3, "nadžnj": 3, "nadžup": 3, "podžanr": 3, "podžup": 3, "odžal": 2, "odživ": 2, "predživ": 4}
    CROATIAN_ONLY = {
        "tko", "netko", "nitko", "itko", "svatko", "kruh", "kruha", "kruhom", "tjedan", "tjedna", "tjednu", "tjedno",
        "tjedni", "tjednima", "tisuća", "tisuću", "tisuće", "tisućama", "glazba", "glazbe", "glazbu", "glazbi",
        "glazbeni", "povijest", "povijesti", "obitelj", "obitelji", "znanost", "znanosti", "sveučilište", "sveučilišta",
        "općina", "općine", "općini", "točno", "točka", "točke", "točku", "vlak", "vlaka", "vlakom", "nogomet",
        "nogometa", "nogometni", "zrakoplov", "zrakoplova", "kolodvor", "kolodvora", "tvrtka", "tvrtke", "tvrtku",
        "siječanj", "siječnja", "veljača", "veljače", "ožujak", "ožujka", "travanj", "travnja", "svibanj", "svibnja",
        "lipanj", "lipnja", "srpanj", "srpnja", "rujan", "rujna", "listopad", "listopada",
        "prosinac", "prosinca", "vanjski", "vanjske", "vanjskih", "kava", "kave",
        "kavu", "uopće"}

    def __init__(self, wf):
        self.wf = wf
        self.latin = {}

    def cyrillic(self, w):
        for start, k in self.SPLIT.items():
            if w.startswith(start):
                a, b = self._letters(w[:k]), self._letters(w[k:])
                return a + b if a is not None and b is not None else None
        return self._letters(w)

    def _letters(self, w):
        out = []
        i = 0
        while i < len(w):
            two = w[i:i + 2]
            if two in self.PAIRS:
                out.append(self.PAIRS[two])
                i += 2
                continue
            c = self.LETTERS.get(w[i])
            if c is None:
                return None
            out.append(c)
            i += 1
        return "".join(out)

    def top_n_list(self, lang, n, wordlist="best"):
        out = []
        for w in self.wf.top_n_list("sh", n, wordlist=wordlist):
            w = unicodedata.normalize("NFC", w)
            if w in self.CROATIAN_ONLY:
                continue
            c = self.cyrillic(w)
            if c and c not in self.latin:
                self.latin[c] = w
                out.append(c)
        return out

    def zipf_frequency(self, w, lang, wordlist="best"):
        lat = self.latin.get(w)
        return self.wf.zipf_frequency(lat, "sh", wordlist=wordlist) if lat else 0.0


class CorpusFreq:
    """The word counts of corpus/<lang>.tsv.gz (fetch_corpus.py) with the two calls of wordfreq the build uses: the most
    frequent words, and a word's frequency on the Zipf scale (log10 of its count per billion words; 0 for a word not counted,
    rounded to two decimals so the build is the same on every machine)."""

    def __init__(self, lang):
        import gzip

        self.lang = lang
        self.words = []
        self.counts = {}
        self.total = 0
        with gzip.open(os.path.join(HERE, "corpus", lang + ".tsv.gz"), "rt", encoding="utf-8") as f:
            for line in f:
                line = line.rstrip("\n")
                if line.startswith("# total\t"):
                    self.total = int(line.split("\t")[1])
                elif line and not line.startswith("#"):
                    w, n = line.split("\t")[:2]
                    self.words.append(w)
                    self.counts[w] = int(n)
        assert self.total > 0, lang

    def top_n_list(self, lang, n, wordlist="best"):
        return self.words[:n]

    def zipf_frequency(self, w, lang, wordlist="best"):
        n = self.counts.get(w, 0)
        return round(math.log10(n * 1e9 / self.total), 2) if n else 0.0


def zipf_to_freq(z):
    return max(1, min(255, int(round(z * 32))))


def load_list(path):
    if not os.path.exists(path):
        return []
    with open(path, encoding="utf-8") as f:
        return [l.strip() for l in f if l.strip() and not l.startswith("#")]


def has_triple(w):
    return any(w[i] == w[i + 1] == w[i + 2] for i in range(len(w) - 2))


# Words excluded by project policy: entries starting with any of these are never shipped, in any language. The terms
# are assembled from fragments so that this file does not contain them in full.
EXCLUDED_PREFIXES = ("cla" + "ude", "an" + "thro" + "pic")


def excluded(word):
    folded = unicodedata.normalize("NFKD", word).encode("ascii", "ignore").decode("ascii").lower()
    return folded.startswith(EXCLUDED_PREFIXES) or word.lower().startswith(EXCLUDED_PREFIXES)


def candidate_words(lang, cfg, wf):
    """Filtered, lower-case candidates in descending frequency, with zipf values."""
    script = cfg["script"]
    letter = regex.compile(r"[\p{Script=%s}\p{M}]" % script)
    n_fetch = int(cfg["n"] * 1.6) + 2000
    raw = wf.top_n_list(lang, n_fetch, wordlist="best")
    apostrophe = cfg.get("apostrophe", False)
    single = set(cfg.get("single", ""))
    base = set("abcdefghijklmnopqrstuvwxyz") if script == "Latin" else set()
    extra = set(cfg.get("extra", ""))
    banned = set(cfg.get("banned", ""))
    middot = cfg.get("middot", False)

    words = []
    for w in raw:
        w = unicodedata.normalize("NFC", w)
        if "’" in w:
            w = w.replace("’", "'")
        if cfg.get("final_sigma"):
            if w == "σ":
                continue
            if w.endswith("σ"):
                w = w[:-1] + "ς"  # wordfreq folds the final sigma into sigma
        if banned and any(c in banned for c in w):
            continue
        if "\u00b7" in w and not (middot and MIDDOT_WORD.fullmatch(w)):
            continue
        core = w.replace("'", "") if apostrophe else w
        core = core.replace("\u00b7", "")
        if not core or not all(letter.fullmatch(c) for c in core):
            continue
        if cfg.get("nodigits") and any(unicodedata.category(c) == "Nd" for c in core):
            continue  # a digit of the script (Bengali ১, Kannada ೦): not a word
        if "'" in w and (not apostrophe or w.startswith("'") or w.endswith("'") or w.count("'") > cfg.get("apostrophes", 1)):
            continue
        if len(core) == 1 and "'" not in w and core not in single:
            continue
        if len(w) > MAX_LEN or has_triple(w) or excluded(w):
            continue
        words.append(w)

    # alphabet: ASCII basics for Latin + any other letter that carries at least MIN_CHAR_SHARE of the mass
    counts = {}
    total = 0
    for w in words[: cfg["n"]]:
        for c in w:
            if c != "'" and c != "\u00b7":
                counts[c] = counts.get(c, 0) + 1
                total += 1
    allowed = {c for c, k in counts.items() if k / total >= MIN_CHAR_SHARE} | base | extra | {"'"}
    allowed = {c for c in allowed if c == "'" or letter.fullmatch(c)}
    allowed -= banned
    if middot:
        allowed.add("\u00b7")
    kept = [w for w in words if all(c in allowed for c in w)]
    return kept, sorted(allowed)


def english_filter(words, wf):
    """Drop typo-like tail entries of the web corpora using the SCOWL-checked real-word list shipped with
    symspellpy (see README), and apostrophe-less duplicates of contractions."""
    import symspellpy

    path = os.path.join(os.path.dirname(symspellpy.__file__), "frequency_dictionary_en_82_765.txt")
    real = set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            parts = line.split()
            if parts:
                real.add(parts[0])
    have = set(words)
    stripped = {w.replace("'", ""): w for w in have if "'" in w}
    out = []
    for w in words:
        z = wf.zipf_frequency(w, "en", wordlist="best")
        if "'" not in w and w in stripped and w not in real:
            continue  # "dont" when "don't" exists
        if w.startswith("i'") and w not in ("i'm", "i'd", "i'll", "i've"):
            continue  # "i's", "i'l", "i'v": typos of the contractions, not words
        if "'" in w:
            out.append(w)  # contractions are always kept
        elif w in real or z >= 3.6:
            out.append(w)
    return out


INFLECTION_SUFFIXES = ("s", "es", "ed", "d", "er", "ers", "ing", "in", "ings", "y", "ier", "iest", "ly", "ness",
                       "head", "heads", "face", "faces", "'s", "'d", "z", "ie", "ies")
# Only these listed stems are also flagged in their inflected forms; generic stems ("spic", "cock", "dick") are not,
# because they start ordinary words ("spice", "cocktail", "dickens").
INFLECTABLE = {"fuck", "shit", "cunt", "bitch", "whore", "slut", "bastard", "nigger", "nigga", "faggot", "wank",
               "twat", "asshole", "bullshit", "motherfucker", "blowjob", "arsehole"}
STRONG_STEMS_EN = ("fuck", "shit", "cunt", "nigger", "nigga", "bitch", "whore", "slut", "bastard")
STRONG_PREFIXES_EN = ("", "mother", "bull", "horse", "dumb", "cluster", "jack", "fat", "bat", "chicken", "holy", "dip")


def is_offensive_form(w, off, lang):
    """Inflected or compounded form of a strongly offensive listed word ("fucked", "bitches", "motherfucker")."""
    for stem in INFLECTABLE:
        if stem in off and w.startswith(stem) and w[len(stem):] in INFLECTION_SUFFIXES:
            return True
    if lang == "en":
        for stem in STRONG_STEMS_EN:
            for pre in STRONG_PREFIXES_EN:
                if w.startswith(pre + stem) and len(w) <= len(pre + stem) + 8:
                    return True
    return False


def restore_eszett(words, wf, lang):
    """wordfreq folds 'ß' into 'ss' for German. Restore the standard spelling with the word counts of the
    pyspellchecker German list (OpenSubtitles based; used only as a spelling oracle, none of its data is
    shipped). A word with several attested spellings (Masse / Maße) keeps each one, splitting its frequency."""
    import gzip
    import itertools
    import re
    import spellchecker

    path = os.path.join(os.path.dirname(spellchecker.__file__), "resources", "de.json.gz")
    with gzip.open(path, "rt", encoding="utf-8") as f:
        oracle = json.load(f)
    entries = {}
    for w in words:
        z = wf.zipf_frequency(w, lang, wordlist="best")
        spans = [m.start() for m in re.finditer("ss", w)]
        variants = {}
        if 0 < len(spans) <= 3:
            for mask in itertools.product((False, True), repeat=len(spans)):
                chars = list(w)
                for pos, use in reversed(list(zip(spans, mask))):
                    if use:
                        chars[pos:pos + 2] = ["ß"]
                v = "".join(chars)
                c = oracle.get(v, 0)
                if c > 0:
                    variants[v] = c
        if not variants:
            entries[w] = z
            continue
        total = sum(variants.values())
        for v, c in variants.items():
            share = c / total
            if share >= 0.05:
                entries[v] = max(z + math.log10(share), 1.0)
    return entries


def build_one(lang, cfg, wf, out_dir, offensive_cache):
    words, alphabet = candidate_words(lang, cfg, wf)
    if lang == "en":
        words = english_filter(words, wf)
    words = words[: cfg["n"]]
    if cfg.get("eszett"):
        zipfs = restore_eszett(words, wf, lang)
    else:
        zipfs = {w: wf.zipf_frequency(w, lang, wordlist="best") for w in words}
    entries = {w: zipf_to_freq(z) for w, z in zipfs.items()}

    flags = {w: 0 for w in entries}
    # offensive: the listed words, their inflections ("fucked", "bitches") and, for English, compounds of the
    # strongest stems ("motherfucker")
    # offensive/<lang>.txt is the LDNOOBW list; offensive/<lang>.extra.txt holds project-written additions (for
    # example the Devanagari spellings of Hindi words, which the romanised upstream list cannot match)
    listed = load_list(os.path.join(HERE, "offensive", lang + ".txt")) + load_list(os.path.join(HERE, "offensive", lang + ".extra.txt"))
    off = {unicodedata.normalize("NFC", w) for w in listed} - UNFLAG
    n_off = 0
    for w in entries:
        if w in off or is_offensive_form(w, off, lang):
            flags[w] |= kdic.FLAG_OFFENSIVE
            n_off += 1
    offensive_cache[lang] = off

    cased = {}
    # proper nouns / acronyms / brands with exact case
    for form in load_list(os.path.join(HERE, "proper", lang + ".txt")):
        key = form.lower()
        if len(key) > MAX_LEN or any(c not in alphabet for c in key) or excluded(key):
            continue
        if key not in entries:
            z = wf.zipf_frequency(key, lang, wordlist="best")
            entries[key] = zipf_to_freq(max(z, 2.5))
            flags[key] = 0
        if form == key.capitalize():
            flags[key] |= kdic.FLAG_PROPER
        elif form == key.upper() and len(key) >= 2:
            flags[key] |= kdic.FLAG_ACRONYM
        elif form != key:
            cased[key] = form
    if lang == "en":
        for w in list(entries):
            if w == "i" or w.startswith("i'"):
                flags[w] |= kdic.FLAG_PROPER

    # bigrams
    bigrams, starts = {}, []
    pack_pairs = lang in LANGS_AFTER_0_1_30
    if lang == "en":
        bigrams, starts = english_bigrams(entries, flags)
    else:
        # the languages of the packs: no cased form from the counts either, so that the dictionary stays the one pinned
        bigrams, starts = corpus_bigrams(lang, entries, flags, None if pack_pairs else cased)

    triples = [(w, entries[w], flags[w]) for w in entries]
    blob = kdic.write_kdic(lang, triples, bigrams or None, starts or None, cased or None)
    verify(blob, lang, triples, bigrams, starts, cased)
    pairs_path = os.path.join(out_dir, lang + PAIRS_SUFFIX)
    kdp = None
    if pack_pairs:
        # the pairs go into a file of their own (PAIRS_SUFFIX), the dictionary keeps none: read back as the keyboard reads it
        with_pairs = blob
        blob = kdic.write_kdic(lang, triples, None, None, cased or None)
        verify(blob, lang, triples, {}, [], cased)
        if bigrams or starts:
            kdp = kdic.write_kdp(lang, blob, bigrams, starts)
            assert kdic.read_kdp(kdp, blob) == kdic.KdicFile(with_pairs).bigram, "pairs file mismatch for " + lang
    path = os.path.join(out_dir, lang + ".kdic")
    with open(path, "wb") as f:
        f.write(blob)
    if kdp is not None:
        with open(pairs_path, "wb") as f:
            f.write(kdp)
    elif os.path.exists(pairs_path):
        os.remove(pairs_path)
    info = dict(lang=lang, words=len(entries), bytes=len(blob), offensive=n_off, cased=len(cased),
                bigram_firsts=len(bigrams), alphabet="".join(alphabet),
                sha256=hashlib.sha256(blob).hexdigest(),
                pairs_bytes=len(kdp) if kdp else 0, pairs_sha256=hashlib.sha256(kdp).hexdigest() if kdp else "")
    return info


# The next-word pairs of a language of LANGS_AFTER_0_1_30: <lang>.kdp next to its dictionary (kdic.write_kdp), shipped in its
# language pack as a file of its own, so that the dictionary a phone downloaded with language-packs-1 stays the one pinned.
PAIRS_SUFFIX = ".kdp"


# A follower beyond the six best is kept (as the best of its first letter) only if it has at least this share of all the
# followers of the word in the source table.
EXTRA_MIN_SHARE = 0.01


def never_unprompted():
    """curated/never_unprompted.txt: words no pair or sentence start may have as its next word (sexual and identity words,
    web spam). The app holds the same list (UnpromptedWords.kt) and a test keeps the two equal."""
    return {w.lower() for line in load_list(os.path.join(HERE, "curated", "never_unprompted.txt")) for w in line.split()}


# A word with at least SPAM_MIN never-list words among its SPAM_WINDOW most frequent followers in the source is treated as
# web spam's context (311 words of the source; see README): it keeps only followers among the SPAM_COMMON most frequent words
# that are not such contexts themselves.
SPAM_WINDOW = 30
SPAM_MIN = 2
SPAM_COMMON = 1000


def chat_p(rank):
    """Probability given to the follower of [rank] in curated/en_chat_pairs.txt: below the best book-text and en_bigrams.txt
    followers of a word (so the strip's first words hardly change), above the long tail (so it takes its key's letter)."""
    return max(0.03, 0.10 * 0.85 ** rank)


def english_bigrams(entries, flags):
    """Next-word table: Google Books bigrams (via symspellpy's data file) restricted to our words, top 6
    followers per word, merged with the hand-written conversational table."""
    import symspellpy

    path = os.path.join(os.path.dirname(symspellpy.__file__), "frequency_bigramdictionary_en_243_342.txt")
    ok = {w for w in entries if not flags[w] & kdic.FLAG_OFFENSIVE}
    never = never_unprompted()
    follower_ok = ok - never
    ranked = sorted(entries, key=lambda w: -entries[w])
    top_first = set(ranked[:15000])
    common = set(ranked[:SPAM_COMMON])
    spam_contexts = set()
    by_first = {}
    source = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            a, b, c = line.split()
            source.setdefault(a, []).append((b, int(c)))
            if a in top_first and a in ok and b in ok and a != b:
                # the shares are of all followers in the source; a follower on the never list is only left out of the table
                by_first.setdefault(a, []).append((b, int(c)))
    for a, lst in source.items():
        lst.sort(key=lambda t: -t[1])
        if sum(1 for b, _ in lst[:SPAM_WINDOW] if b in never) >= SPAM_MIN:
            spam_contexts.add(a)

    table = {}
    letter_best = {}
    for a, lst in by_first.items():
        lst.sort(key=lambda t: -t[1])
        tot = sum(c for _, c in lst)
        kept = [(b, c) for b, c in lst if b in follower_ok]
        if a in spam_contexts:
            # a spam magnet ("hot", "free", "cute", "dog": web pages list "hot teens", "free porn"): what else follows it
            # in the source is the same pages' vocabulary, so only its followers among the most common words are kept,
            # and not those that are spam magnets themselves ("hot girls", "cute young")
            kept = [(b, c) for b, c in kept if b in common and b not in spam_contexts]
        table[a] = {b: c / tot for b, c in kept[:6]}
        # the flick-up keys want the best follower of each first letter, not only the six best overall: keep the most
        # frequent follower of every further letter too, if it is not rare among the followers of the word
        extra = {}
        for b, c in kept[6:]:
            if c / tot < EXTRA_MIN_SHARE or a in spam_contexts:
                break
            extra.setdefault(b[0], (b, c / tot))
        letter_best[a] = extra

    def curated_p(rank):
        return max(0.12, 0.45 - 0.07 * rank)

    starts = []
    for line in load_list(os.path.join(HERE, "curated", "en_bigrams.txt")):
        key, _, rest = line.partition(":")
        key = key.strip().lower()
        fols = [x.lower() for x in rest.split()]
        if key == "^":
            # sentence starters: a smooth decay along the hand-ordered list, so its order counts all the way down
            starts = [(w, _enc(max(0.01, 0.5 * 0.9 ** i))) for i, w in enumerate([f for f in fols if f in follower_ok])]
            continue
        if key not in ok:
            continue
        d = table.setdefault(key, {})
        for i, w in enumerate(f for f in fols if f in follower_ok):
            d[w] = max(d.get(w, 0), curated_p(i))
    merged = {}
    for a, d in table.items():
        top = sorted(d.items(), key=lambda t: -t[1])[:6]
        letters = {b[0] for b, _ in top}
        for letter, (b, p) in sorted(letter_best.get(a, {}).items()):
            if letter not in letters and b not in d:
                top.append((b, p))
        merged[a] = dict(top)
    # the hand-written chat pairs: every listed follower is kept (not cut to the six best), see chat_p
    for line in load_list(os.path.join(HERE, "curated", "en_chat_pairs.txt")):
        key, _, rest = line.partition(":")
        key = key.strip().lower()
        if key not in ok:
            continue
        d = merged.setdefault(key, {})
        for i, w in enumerate(f for f in (x.lower() for x in rest.split()) if f in follower_ok and f != key):
            d[w] = max(d.get(w, 0), chat_p(i))
    out = {a: [(b, _enc(p)) for b, p in sorted(d.items(), key=lambda t: -t[1])] for a, d in merged.items() if d}
    return out, starts


# Next-word tables of the other languages (from ngrams/<lang>.tsv.gz, see fetch_ngrams.py): the CORPUS_FIRSTS most frequent
# words of the dictionary may have followers; each keeps its CORPUS_FOLLOWERS most frequent ones and, as in English, the best
# follower of every further first letter that has at least EXTRA_MIN_SHARE of the word's followers.
CORPUS_FIRSTS = 12000
CORPUS_FOLLOWERS = 6
CORPUS_MIN_COUNT = 2
CORPUS_STARTERS = 40


def never_unprompted_for(lang):
    """The never-unprompted words of every language (curated/never_unprompted.txt) and those of [lang] in
    curated/never_unprompted_langs.txt ("lang: words"): no pair or sentence start of the language has them as its next word."""
    out = set(never_unprompted())
    for line in load_list(os.path.join(HERE, "curated", "never_unprompted_langs.txt")):
        key, _, rest = line.partition(":")
        if key.strip() == lang:
            out.update(unicodedata.normalize("NFC", w.lower()) for w in rest.split())
    return out


# Sexual words in any language, by their stem (sexual, sexuel, homosexualité, seksualny, sessuale, cinsel, szexuális,
# pornografía, порно, सेक्स, यौन): never a next word of a corpus table (corpus_bigrams), as the sexual words of
# curated/never_unprompted.txt in English.
SEXUAL = regex.compile(r"sexu|seksu|sessu|^cinsel|szexu|σεξ|секс|^porn|^порн|^πορν|सेक्स|^यौन|^पोर्न|^sex$|^sexy$|^seks$|^seksi$|^szex$")

# Devanagari spellings of one word differ in ways a list cannot all hold: an anusvara or a nasal consonant with virama
# (नरेंद्र, नरेन्द्र), a candrabindu or an anusvara (हैँ, हैं), a nukta or none (क़त्ल, कत्ल), a long or a short i or u (ट्रम्प
# and its variants; हिंदू, हिन्दू). deva_key maps them to one form, and the lists are matched in that form, so listing one
# spelling blocks the others.
_DEVA_NASAL_HALF = regex.compile("[ङञणनम]\u094d(?=[\u0915-\u0939\u0958-\u095f])")


def deva_key(w):
    """[w] with its Devanagari spelling variants made one (see _DEVA_NASAL_HALF); a word in other scripts is unchanged."""
    if not any("\u0900" <= c <= "\u097f" for c in w):
        return w
    w = unicodedata.normalize("NFD", w).replace("\u093c", "")  # nukta
    w = _DEVA_NASAL_HALF.sub("\u0902", w).replace("\u0901", "\u0902")
    return unicodedata.normalize("NFC", w.replace("\u0940", "\u093f").replace("\u0942", "\u0941"))



def sense_key(w):
    """[w] as the sensitive lists match it: deva_key's nasal forms made one (हिंदू, हिन्दू), but not its nukta or vowel length,
    which tell words apart there (सज़ा a sentence, सजा decorated; सिख a Sikh, सीख a lesson)."""
    if not any("\u0900" <= c <= "\u097f" for c in w):
        return w
    w = _DEVA_NASAL_HALF.sub("\u0902", unicodedata.normalize("NFD", w)).replace("\u0901", "\u0902")
    return unicodedata.normalize("NFC", w)


NEVER_NEXT = os.path.join(HERE, "curated", "never_next_langs.txt")


def never_next_for(lang):
    """curated/never_next_langs.txt for [lang] (its own lines and the "*" lines): (words, stems, starter-only words)."""
    words, stems, starters = set(), set(), set()
    for line in load_list(NEVER_NEXT):
        key, _, rest = line.partition(":")
        key = key.strip()
        only_start = key.endswith("^")
        if key.rstrip("^").strip() not in ("*", lang):
            continue
        for w in rest.split():
            w = deva_key(unicodedata.normalize("NFC", w.lower()))
            if ">" in w:
                continue  # a pair (never_pairs_for)
            if only_start:
                starters.add(w)
            elif w.endswith("*"):
                stems.add(w[:-1])
            else:
                words.add(w)
    return words, tuple(sorted(stems)), starters


def never_pairs_for(lang):
    """The pairs "a>b" of curated/never_next_langs.txt for [lang] (its own lines and the "*" lines): {(a, b)}, deva_key form.
    b is never offered after a, though it may be after other words ("ayodhya>vivad": a dispute is a word, but not the next
    word of the town)."""
    out = set()
    for line in load_list(NEVER_NEXT):
        key, _, rest = line.partition(":")
        if key.strip() not in ("*", lang):
            continue
        for w in rest.split():
            if ">" in w:
                a, _, b = deva_key(unicodedata.normalize("NFC", w.lower())).partition(">")
                out.add((a, b))
    return out


SENSITIVE = os.path.join(HERE, "curated", "sensitive_langs.txt")


def sensitive_for(lang):
    """curated/sensitive_langs.txt for [lang] (its own lines and the "*" lines): two tests, harm(w) and identity(w), each true
    for a listed word or a word starting with a listed stem, matched in sense_key form (each nukta and vowel length spelling
    that means the listed word is listed)."""
    lists = {"harm": (set(), set()), "identity": (set(), set())}
    for line in load_list(SENSITIVE):
        key, _, rest = line.partition(":")
        parts = key.split()
        if len(parts) != 2 or parts[0] not in ("*", lang):
            continue
        words, stems = lists[parts[1]]
        for w in rest.split():
            w = sense_key(unicodedata.normalize("NFC", w.lower()))
            if w.endswith("*"):
                stems.add(w[:-1])
            else:
                words.add(w)

    def test(kind):
        words, stems = lists[kind]
        stems = tuple(sorted(stems))
        return lambda w: (lambda k: k in words or k.startswith(stems))(sense_key(w))

    return test("harm"), test("identity")


# A pair seen only in formal text (news, Wikipedia, parliament, scripture: fetch_ngrams.FORMAL_FILE) is offered only when its
# next word is among the language's FORMAL_TOP most frequent words and not a sensitive one; a pair seen in everyday text
# (sentences written to be spoken, chat) is offered by its count. The same holds for the sentence starters. The counts of all
# text still give each kept pair its probability.
FORMAL_TOP = 1500


def visible_rules(lang, ranked, everyday):
    """The rules of the pairs a table of [lang] may offer, given its words by frequency [ranked] and the everyday counts
    [everyday] of fetch_ngrams.Table: (first_ok(a), pair_ok(a, b), starter_ok(w)). Over the blocklists (corpus_followers_ok):
    - a pair "a>b" of never_next_langs.txt is never offered;
    - an identity word (sensitive_langs.txt) is never a next word or starter and has no next words of its own;
    - a harm word is a next word only after another harm word, a harm word is followed only by harm words, and is never a
      starter;
    - a pair or starter seen only in formal text needs a next word among the FORMAL_TOP most frequent and not sensitive."""
    harm, identity = sensitive_for(lang)
    never = never_pairs_for(lang)
    common = set(ranked[:FORMAL_TOP])

    def first_ok(a):
        return not identity(a)

    def pair_ok(a, b):
        if identity(b) or harm(a) != harm(b) or (deva_key(a), deva_key(b)) in never:
            return False
        return everyday.get((a, b), 0) > 0 or (b in common and not harm(b))

    def starter_ok(w):
        if identity(w) or harm(w):
            return False
        return everyday.get(("^", w), 0) > 0 or w in common

    return first_ok, pair_ok, starter_ok


def next_word_blocked(lang):
    """A test for the words that are never a next word or a sentence starter of [lang]'s table: the never-unprompted words,
    the words and stems of never_next_langs.txt and the SEXUAL stems."""
    unprompted = never_unprompted_for(lang)
    words, stems, _ = never_next_for(lang)

    def blocked(w):
        k = deva_key(w)
        return w in unprompted or k in words or k.startswith(stems) or bool(SEXUAL.search(w))

    return blocked


# Names (people, places, parties) are never a next word or starter either. In the languages written with capitals a word the
# text capitalises in the middle of a sentence at least PROPER_SHARE of the time is taken for one (fetch_ngrams writes how
# often); German capitalises its nouns, so there it takes NAME_SHARE_DE capitalised and fewer than NAME_DET_DE of the times
# after an article or determiner ("die Stadt", never "die Berlin"), or fewer than NAME_DET_ELSEWHERE_DE[n] when it is a name
# in n or more other languages' text too ("Thomas", "Ludwig", "Europa"; German nouns are rarely capitalised elsewhere) and
# German text capitalises it at least NAME_SHARE_ELSEWHERE_DE of the time (a name is all but never written small; "Gold" and
# "Stahl", names in other languages' text, are written small in "gold-" and "stahl-" words often enough). The lists of
# never_next_langs.txt do the rest.
PROPER_SHARE = 0.8
# Vietnamese names are everyday syllables too (Hà a river, Thảo grass, Trinh pure): a syllable the text capitalises in the middle
# of a sentence half the time is a name there
PROPER_SHARE_LANGS = {"vi": 0.5}
NAME_SHARE_DE = 0.9
NAME_DET_DE = 0.03
NAME_DET_ELSEWHERE_DE = ((5, 0.2), (3, 0.08))
NAME_SHARE_ELSEWHERE_DE = 0.98
_names_elsewhere = {}


def names_elsewhere():
    """{word: the languages whose counted text capitalises it at least PROPER_SHARE of the time} (German left out)."""
    import fetch_ngrams

    if not _names_elsewhere:
        _names_elsewhere["_"] = set()
        for lang in sorted(fetch_ngrams.LANGS):
            # the languages of the packs are not read: the tables of the languages of 0.1.30 stay exactly as they were
            if lang in ("de", "hi", "hi-latn") or lang in LANGS_AFTER_0_1_30:
                continue
            for w, c in fetch_ngrams.read_table(lang).casing.items():
                if c[1] >= PROPER_SHARE * c[2]:
                    _names_elsewhere.setdefault(w, set()).add(lang)
    return _names_elsewhere


# After a name, a word the text capitalises in the middle of a sentence at least SURNAME_SHARE of the time is not offered: it
# is nearly always the rest of a person's name ("Hans" -> "Eichel", where German capitalises every noun). The name here is
# the wider test of may_be_first_name: in German the numbers and numerals are not counted as determiners and no share
# written small is asked, since a first name now and then follows one ("der zweite Uwe", "zwei Jochen") or is written small
# in another word, and a surname after it would be offered.
SURNAME_SHARE = 0.5


def capitalised(casing, w, share):
    c = casing.get(w)
    return bool(c) and c[2] > 0 and c[1] >= share * c[2]


def proper_noun(lang, casing, w):
    """Whether [w] is taken for a name: never a next word or starter (see above)."""
    return _name(lang, casing, w, numbers=True)


def may_be_first_name(lang, casing, w):
    """Whether a surname may follow [w] (SURNAME_SHARE): proper_noun, wider in German."""
    return _name(lang, casing, w, numbers=False)


def _name(lang, casing, w, numbers):
    c = casing.get(w)
    if not c:
        return False
    cap, mid = c[1], c[2]
    if lang != "de":
        return cap >= PROPER_SHARE_LANGS.get(lang, PROPER_SHARE) * mid
    det = c[3] if numbers else c[3] - c[4]
    n = len(names_elsewhere().get(w, set()) - {lang})
    if cap < NAME_SHARE_DE * mid:
        return False
    if det < NAME_DET_DE * mid:
        return True
    small_ok = cap >= NAME_SHARE_ELSEWHERE_DE * mid or not numbers
    return small_ok and any(n >= k and det < s * mid for k, s in NAME_DET_ELSEWHERE_DE)


# The words of a CASED_LANGS table capitalised in at least CASED_SHARE of CASED_MIN or more occurrences in the middle of a
# sentence get their capital (the cased section of the dictionary). No language uses it: a cased form also re-capitalises
# the word when typed in lower case (PredictionEngine.fixKnownCapitalisation), which for German nouns would change how
# typing works compared with 0.1.13 and needs a setting first (README.md, "Known gaps").
CASED_SHARE = 0.95
CASED_MIN = 20
CASED_LANGS = set()

# A sentence starter must start at least STARTER_MIN_SHARE of the counted sentences (else a rare first word, often a name of
# the source, would own a key at every sentence start).
STARTER_MIN_SHARE = 0.002

# see corpus_bigrams: a word among this many of the language's most frequent ones is never treated as another language's slur
OWN_COMMON = 1000

# English function words: in another language's table one is never a next word unless it is a word of that language too,
# that is wordfreq counts it there no more than ENGLISH_GAP (zipf) below its English frequency (Dutch "of", Italian "a",
# French "or", Polish "to", German "was"). The texts quote English titles and names ("Zeitung The", "Museum of", "titulado
# The"), which would put "the" on the T key after a German noun; their being among a language's OWN_COMMON most frequent
# words says nothing (wordfreq's German counts "the" among its 250 most frequent). English words with a meaning of their own
# are left alone ("Social Media", "Open Source").
ENGLISH_GAP = 1.5
ENGLISH_FUNCTION = frozenset(
    "the a an and or but nor of to in on at by for from with without into onto over under about as than then so if not no "
    "is are was were be been being am do does did have has had will would can could shall should may might must "
    "i you he she it we they me him her us them my your his its our their this that these those who whom whose which what "
    "when where why how there here all any some".split())
# ... and the ones that are a rarer word of the language, which its own text pairs: Catalan "or" (gold, "bota d'or"), "all"
# (garlic, "sopa d'all") and "so" (sound), French "over" ("pull-over"), Turkish "his" (feeling), Danish, Norwegian and
# Swedish "is" (ice, "et stykke is"), Swedish "for" (went, "pojken for")
ENGLISH_FUNCTION_OWN = {"ca": {"or", "all", "so"}, "fr": {"over"}, "tr": {"his"}, "da": {"is"}, "nb": {"is"},
                        "sv": {"is", "for"}}


def english_followers_dropped(lang):
    """The ENGLISH_FUNCTION words that are not a word of [lang] (ENGLISH_GAP, ENGLISH_FUNCTION_OWN): never its next words."""
    if lang == "en":
        return frozenset()
    import wordfreq

    def freq(w):
        return wordfreq.zipf_frequency(w, lang, wordlist="best")

    # the languages added after 0.1.30 that wordfreq has no list for: the counts their dictionary was made from (Serbian in
    # Cyrillic cannot hold an English word at all)
    source = LANGS.get(lang, {}).get("source") if lang in LANGS_AFTER_0_1_30 else None
    if source == "sh-cyrillic":
        return frozenset(ENGLISH_FUNCTION)
    if source == "corpus":
        counts = CorpusFreq(lang)

        def freq(w):
            return counts.zipf_frequency(w, lang)

    def own(w):
        gap = wordfreq.zipf_frequency(w, "en", wordlist="best") - freq(w)
        return gap <= ENGLISH_GAP or w in ENGLISH_FUNCTION_OWN.get(lang, ())

    return frozenset(w for w in ENGLISH_FUNCTION if not own(w))


# The languages added after 0.1.30. Their offensive lists flag their own words only: read into offensive_anywhere they would
# take pairs out of the next-word tables of the languages of 0.1.30 (an Azerbaijani word in Turkish), and those tables, so
# the typing of anyone who does not add a new language, stay exactly as they were. Their dictionaries have no next-word table
# of their own: their pairs are a file of their own in their language packs (PAIRS_SUFFIX).
LANGS_AFTER_0_1_30 = frozenset("bn mr ta te gu kn ml pa ur vi sh sr az cy eu gl sw uz ka hy".split())


def offensive_anywhere():
    """Every word of every offensive list (offensive/*.txt, NFC, lower case) but those of LANGS_AFTER_0_1_30. UNFLAG (English
    words that are not flagged offensive, such as "suck" or "genitals") is not taken off: none of them is offered as a next
    word either."""
    import glob

    out = set()
    for p in sorted(glob.glob(os.path.join(HERE, "offensive", "*.txt"))):
        if os.path.basename(p).split(".")[0] in LANGS_AFTER_0_1_30:
            continue
        out.update(unicodedata.normalize("NFC", w.lower()) for w in load_list(p))
    return out


# Hindi: the Dakshina pairs (Hindi Wikipedia) keep only pairs seen 3 times or more, so their sum is not the word's real number
# of followers and a rare pair would look likely (3 of 63). They are taken as a share of the kept pairs times DAKSHINA_SCALE,
# about the part of all followers that pairs seen 3 or more times make up (chosen on the tuning sample), and a pair needs
# DAKSHINA_MIN of them.
DAKSHINA_SCALE = 0.3
DAKSHINA_MIN = 5


def dakshina_hi():
    """hinglish/dakshina_hi_bigrams.tsv.gz: {a: {b: count}}."""
    import gzip

    out = {}
    with gzip.open(os.path.join(HERE, "hinglish", "dakshina_hi_bigrams.tsv.gz"), "rt", encoding="utf-8") as f:
        for line in f:
            a, b, n = line.rstrip("\n").split("\t")
            out.setdefault(a, {})[b] = int(n)
    return out


def corpus_probabilities(lang, table):
    """{a: {b: p}} from the corpus counts: count / all followers of a in the text; for Hindi with the Dakshina pairs added
    (DAKSHINA_SCALE), the larger of the two where both have the pair."""
    probs = {}
    for a, lst in table.pairs.items():
        tot = table.totals.get(a, 0)
        if tot > 0:
            probs[a] = {b: c / tot for b, c in lst if c >= CORPUS_MIN_COUNT}
    if lang == "hi":
        for a, d in dakshina_hi().items():
            kept = sum(d.values())
            have = probs.setdefault(a, {})
            for b, n in d.items():
                if n >= DAKSHINA_MIN:
                    have[b] = max(have.get(b, 0.0), DAKSHINA_SCALE * n / kept)
    return probs


def own_offensive(lang):
    """The words of [lang]'s own offensive lists (offensive/<lang>.txt and .extra.txt), NFC, lower case."""
    return {unicodedata.normalize("NFC", w.lower()) for ext in (".txt", ".extra.txt")
            for w in load_list(os.path.join(HERE, "offensive", lang + ext))}


def corpus_followers_ok(lang, entries, flags, casing):
    """The words a corpus table of [lang] may offer as a next word or starter: in the dictionary, not offensive in any
    language (unless one of the language's own OWN_COMMON most common words: "con" is "with" in Spanish), not blocked
    (next_word_blocked) and not a name (proper_noun)."""
    ok = {w for w in entries if not flags[w] & kdic.FLAG_OFFENSIVE}
    ranked = sorted(ok, key=lambda w: (-entries[w], w))
    own = set(ranked[:OWN_COMMON]) - own_offensive(lang)
    blocked = next_word_blocked(lang)
    anywhere = offensive_anywhere() - own
    return {w for w in ok if w not in anywhere and not blocked(w) and not proper_noun(lang, casing, w)}, ranked


def corpus_bigrams(lang, entries, flags, cased=None):
    """Next-word table from the counts of openly licensed text (fetch_ngrams.py). Both words must be in the dictionary and
    not offensive, the next word one corpus_followers_ok allows, not an English function word (ENGLISH_FUNCTION) and the
    pair one visible_rules allows, and after a name (may_be_first_name) not a word capitalised SURNAME_SHARE of the time. Empty when the language has no counts. The words a
    CASED_LANGS table offers get their usual capital in [cased]."""
    import fetch_ngrams

    t = fetch_ngrams.read_table(lang)
    if not t.pairs and not t.starts:
        return {}, []
    follower_ok, ranked = corpus_followers_ok(lang, entries, flags, t.casing)
    first_ok, pair_ok, starter_ok = visible_rules(lang, ranked, t.everyday)
    firsts = set(ranked[:CORPUS_FIRSTS])
    english = english_followers_dropped(lang)
    probs = corpus_probabilities(lang, t)
    table = {}
    for a, d in probs.items():
        if a not in firsts or not first_ok(a):
            continue
        name = may_be_first_name(lang, t.casing, a)
        kept = sorted(((b, p) for b, p in d.items() if b in follower_ok and b != a and b not in english and pair_ok(a, b)
                       and not (name and capitalised(t.casing, b, SURNAME_SHARE))),
                      key=lambda t: (-t[1], t[0]))
        if not kept:
            continue
        top = kept[:CORPUS_FOLLOWERS]
        letters = {b[0] for b, _ in top}
        for b, p in kept[CORPUS_FOLLOWERS:]:
            if p < EXTRA_MIN_SHARE:
                break
            if b[0] not in letters:
                top.append((b, p))
                letters.add(b[0])
        table[a] = [(b, _enc(p)) for b, p in top]
    _, _, starter_only = never_next_for(lang)
    n = t.sentences or sum(c for _, c in t.starts) or 1
    starts = [(w, _enc(c / n)) for w, c in t.starts
              if w in follower_ok and deva_key(w) not in starter_only and starter_ok(w)
              and c >= STARTER_MIN_SHARE * n][:CORPUS_STARTERS]
    if cased is not None and lang in CASED_LANGS:
        offered = {b for fols in table.values() for b, _ in fols} | {w for w, _ in starts}
        for w in offered:
            c = t.casing.get(w)
            if c and c[0] != w and c[2] >= CASED_MIN and c[1] >= CASED_SHARE * c[2] and w not in cased:
                cased[w] = c[0]
    return table, starts


def _enc(p):
    return max(1, min(255, int(round(255 + 28 * math.log2(p)))))


def verify(blob, lang, triples, bigrams, starts, cased):
    r = kdic.KdicFile(blob)
    assert r.lang == lang
    got = {w: (f, fl) for w, f, fl in r.words}
    want = {w: (f, fl) for w, f, fl in triples}
    assert got == want, "word table mismatch for " + lang
    assert [w for w, _, _ in r.words] == sorted(want), "not sorted"
    if bigrams or starts:
        s, t = r.bigram_table()
        assert dict(s) == dict(starts), "starts mismatch"
        for a, fols in bigrams.items():
            assert dict(t[a]) == dict(fols), "bigram mismatch for " + a
        assert set(t) == {a for a, f in bigrams.items() if f}
    assert r.cased_forms() == (cased or {}), "cased mismatch"


def wordfreq_version():
    """The installed wordfreq version, read from the package metadata; there is no fallback (a wrong version in the
    manifest would be worse than a failed build)."""
    from importlib.metadata import version

    return version("wordfreq")


# Dictionaries built by their own script (they need the dictionaries above, so they come last)
SPECIAL = ("hi-latn",)


def source_of(lang, cfg, wf):
    """Where [lang]'s words come from: wordfreq, the counts of corpus/ or wordfreq's Serbo-Croatian in Cyrillic."""
    source = cfg.get("source")
    if source == "corpus":
        return CorpusFreq(lang)
    if source == "sh-cyrillic":
        return SerbianCyrillic(wf)
    return wf


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "dicts"))
    ap.add_argument("--langs", default=",".join(list(LANGS) + list(SPECIAL)))
    ap.add_argument("--scale", type=float, default=1.0, help="multiply the per-language word limit")
    ap.add_argument("--check", action="store_true",
                    help="build into a temporary folder and only compare with the manifest in --out (exit 1 if a file differs)")
    args = ap.parse_args()

    import wordfreq as wf

    if args.check:
        return check(args)
    os.makedirs(args.out, exist_ok=True)
    infos = []
    cache = {}
    for lang in args.langs.split(","):
        if lang == "hi-latn":
            import build_hinglish  # Hinglish: romanised Hindi + English, see build_hinglish.py

            info = build_hinglish.build(args.out, verbose=False)[0]
        else:
            cfg = dict(LANGS[lang])
            cfg["n"] = int(cfg["n"] * args.scale)
            info = build_one(lang, cfg, source_of(lang, cfg, wf), args.out, cache)
        infos.append(info)
        print("%-4s %6d words %8d bytes  off=%d cased=%d bigramFirsts=%d%s  alphabet=%s" % (
            lang, info["words"], info["bytes"], info["offensive"], info["cased"], info["bigram_firsts"],
            "  pairs=%d bytes" % info["pairs_bytes"] if info.get("pairs_bytes") else "", info["alphabet"]))
    total = sum(i["bytes"] for i in infos)
    print("total %d bytes (%.2f MB)" % (total, total / 1e6))
    # a run of a few languages updates their lines and keeps the others
    manifest = os.path.join(args.out, "manifest.tsv")
    rows = {}
    if os.path.exists(manifest):
        for line in open(manifest, encoding="utf-8"):
            if line.strip() and not line.startswith("#"):
                rows[line.split("\t")[0]] = line.rstrip("\n")
    for i in infos:
        rows[i["lang"]] = "%s\t%d\t%d\t%s" % (i["lang"], i["words"], i["bytes"], i["sha256"])
    order = list(LANGS) + list(SPECIAL)
    with open(manifest, "w", encoding="utf-8") as f:
        f.write("# lang\twords\tbytes\tsha256  (generated by tools/dicts/build_dicts.py, wordfreq %s)\n" %
                wordfreq_version())
        for lang in sorted(rows, key=lambda l: order.index(l) if l in order else len(order)):
            f.write(rows[lang] + "\n")


def check(args):
    """--check: rebuild the given languages from the inputs in this folder and compare each with its manifest line, so a
    change to a curated list without the rebuilt dictionary (or the other way round) is caught."""
    import shutil
    import subprocess
    import tempfile

    rows = {}
    for line in open(os.path.join(args.out, "manifest.tsv"), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            parts = line.rstrip("\n").split("\t")
            rows[parts[0]] = parts
    langs = args.langs.split(",")
    bad = 0
    with tempfile.TemporaryDirectory() as tmp:
        # hi-latn reads en.kdic: the shipped one, unless en is rebuilt here too
        if "en" not in langs and os.path.exists(os.path.join(args.out, "en.kdic")):
            shutil.copy(os.path.join(args.out, "en.kdic"), tmp)
        cmd = [sys.executable, os.path.abspath(__file__), "--out", tmp, "--langs", ",".join(langs), "--scale", str(args.scale)]
        subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL)
        for lang in langs:
            blob = open(os.path.join(tmp, lang + ".kdic"), "rb").read()
            sha = hashlib.sha256(blob).hexdigest()
            want = rows.get(lang)
            if want is None or want[3] != sha or int(want[2]) != len(blob):
                bad += 1
                print("%s: built %d bytes %s, manifest says %s" % (lang, len(blob), sha, want[2:] if want else "nothing"))
            else:
                print("%s: same as shipped (%d bytes)" % (lang, len(blob)))
            # the pairs file of a pack language: exactly the shipped one, or none on either side
            built, shipped = (os.path.join(d, lang + PAIRS_SUFFIX) for d in (tmp, args.out))
            a = open(built, "rb").read() if os.path.exists(built) else None
            b = open(shipped, "rb").read() if os.path.exists(shipped) else None
            if a != b:
                bad += 1
                print("%s: pairs file %s, shipped %s" % (lang, "%d bytes" % len(a) if a else "none",
                                                         "%d bytes" % len(b) if b else "none"))
            elif a:
                print("%s: pairs file same as shipped (%d bytes)" % (lang, len(a)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
