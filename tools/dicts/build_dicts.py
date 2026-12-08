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
#              wordfreq mixes in), middot=True keeps Catalan "l·l" words such as col·legi)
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
        if "'" in w and (not apostrophe or w.startswith("'") or w.endswith("'") or w.count("'") != 1):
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
    if lang == "en":
        bigrams, starts = english_bigrams(entries, flags)
    else:
        bigrams, starts = corpus_bigrams(lang, entries, flags)

    triples = [(w, entries[w], flags[w]) for w in entries]
    blob = kdic.write_kdic(lang, triples, bigrams or None, starts or None, cased or None)
    verify(blob, lang, triples, bigrams, starts, cased)
    path = os.path.join(out_dir, lang + ".kdic")
    with open(path, "wb") as f:
        f.write(blob)
    info = dict(lang=lang, words=len(entries), bytes=len(blob), offensive=n_off, cased=len(cased),
                bigram_firsts=len(bigrams), alphabet="".join(alphabet),
                sha256=hashlib.sha256(blob).hexdigest())
    return info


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


# Sexual words in any language, by their stem (sexual, sexuel, homosexualité, seksualny, pornografía, порно): never a next word of
# a corpus table (corpus_bigrams), as the sexual words of curated/never_unprompted.txt in English.
SEXUAL = regex.compile(r"sexu|seksu|σεξ|секс|^porn|^порн|^πορν")

# see corpus_bigrams: a word among this many of the language's most frequent ones is never treated as another language's slur
OWN_COMMON = 1000


def offensive_anywhere():
    """Every word of every offensive list (offensive/*.txt, NFC, lower case), less the everyday words of UNFLAG."""
    import glob

    out = set()
    for p in sorted(glob.glob(os.path.join(HERE, "offensive", "*.txt"))):
        out.update(unicodedata.normalize("NFC", w.lower()) for w in load_list(p))
    return out - UNFLAG


def merged_counts(lang):
    """Pairs, totals and sentence starters of the language's corpus tables (ngrams/<lang>.tsv.gz; for Hindi also the
    Dakshina pairs of the Hindi Wikipedia, hinglish/dakshina_hi_bigrams.tsv.gz)."""
    import fetch_ngrams

    pairs, totals, starts = fetch_ngrams.read_table(lang)
    if lang == "hi":
        import gzip

        extra = {}
        with gzip.open(os.path.join(HERE, "hinglish", "dakshina_hi_bigrams.tsv.gz"), "rt", encoding="utf-8") as f:
            for line in f:
                a, b, n = line.rstrip("\n").split("\t")
                extra.setdefault(a, {})[b] = int(n)
        for a, d in extra.items():
            have = dict(pairs.get(a, []))
            for b, n in d.items():
                have[b] = have.get(b, 0) + n
            pairs[a] = list(have.items())
            totals[a] = totals.get(a, 0) + sum(d.values())
    return pairs, totals, starts


def corpus_bigrams(lang, entries, flags):
    """Next-word table from the counts of openly licensed text (fetch_ngrams.py). Both words must be in the dictionary and
    not offensive, and the next word not on the never-unprompted lists. Empty when the language has no counts."""
    pairs, totals, starts_raw = merged_counts(lang)
    if not pairs and not starts_raw:
        return {}, []
    ok = {w for w in entries if not flags[w] & kdic.FLAG_OFFENSIVE}
    ranked = sorted(ok, key=lambda w: (-entries[w], w))
    # a word on the offensive list of any language is never a next word either (many languages have no list of their own,
    # and a slur is often borrowed), unless it is one of the language's own most common words ("con" is "with" in Spanish)
    follower_ok = ok - never_unprompted_for(lang) - (offensive_anywhere() - set(ranked[:OWN_COMMON]))
    follower_ok = {w for w in follower_ok if not SEXUAL.search(w)}
    firsts = set(ranked[:CORPUS_FIRSTS])
    table = {}
    for a, lst in pairs.items():
        tot = totals.get(a, 0)
        if a not in firsts or tot <= 0:
            continue
        kept = sorted(((b, c) for b, c in lst if b in follower_ok and b != a and c >= CORPUS_MIN_COUNT), key=lambda t: (-t[1], t[0]))
        if not kept:
            continue
        top = kept[:CORPUS_FOLLOWERS]
        letters = {b[0] for b, _ in top}
        for b, c in kept[CORPUS_FOLLOWERS:]:
            if c / tot < EXTRA_MIN_SHARE:
                break
            if b[0] not in letters:
                top.append((b, c))
                letters.add(b[0])
        table[a] = [(b, _enc(c / tot)) for b, c in top]
    starts_ok = [(w, c) for w, c in starts_raw if w in follower_ok][:CORPUS_STARTERS]
    n = sum(c for _, c in starts_raw) or 1
    starts = [(w, _enc(c / n)) for w, c in starts_ok]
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
            info = build_one(lang, cfg, wf, args.out, cache)
        infos.append(info)
        print("%-4s %6d words %8d bytes  off=%d cased=%d bigramFirsts=%d  alphabet=%s" % (
            lang, info["words"], info["bytes"], info["offensive"], info["cased"], info["bigram_firsts"],
            info["alphabet"]))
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
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
