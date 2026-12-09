#!/usr/bin/env python3
"""Build hi-latn.kdic: Hinglish (Hindi written in Latin letters) with the most frequent English words in one list.

    venv/bin/python build_hinglish.py              # writes ../../app/src/main/assets/dicts/hi-latn.kdic
    venv/bin/python build_dicts.py --langs hi-latn # the same, and keeps manifest.tsv in step

Inputs (all licences in README.md and app/src/main/assets/dicts/NOTICE.txt):

* the Hindi word list and frequencies that hi.kdic is built from (wordfreq 3.1.1, filtered by build_dicts.py);
* Dakshina (hinglish/dakshina_hi_pairs.tsv.gz, hinglish/dakshina_hi_bigrams.tsv.gz): how native speakers wrote the
  Hindi words in Latin letters (CC BY-SA 4.0; derived by fetch_dakshina.py);
* the romanisation rules of hinglish_rules.py (written for Kaon, CC0);
* hinglish/chat_words.tsv: the chat spellings of the most frequent words, and a few chat words that have no Devanagari
  form (written for Kaon, CC0);
* the English words and frequencies of the shipped en.kdic (the same wordfreq data);
* the offensive-word list (LDNOOBW, CC BY 4.0; its Hindi list is already romanised) and offensive/hi.extra.txt;
* curated/hinglish_bigrams.txt (written for Kaon, CC0) and the Dakshina bigrams for next-word prediction.

How a word gets its frequency: every Hindi word w has the frequency f(w) = 10^zipf. Its spellings come from (a) the rules,
(b) what Dakshina annotators wrote, mixed by how much evidence there is (a word seen 4 times by annotators counts half
rules, half evidence), or (c) the hand-written chat spelling list, which replaces both. Each spelling gets its share of
f(w); the few best spellings are kept. English words come in with ENGLISH_SHARE of their own frequency, because in
Hinglish chat English words are about a quarter of what is typed. A string that is both (me, to, hi, is, main, bas) adds
the two parts. The sum is turned back into the file's 0..255 frequency scale.
"""
import argparse
import collections
import gzip
import hashlib
import math
import os
import sys

import build_dicts
import fetch_ngrams
import hinglish_rules
import kdic

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "hinglish")
OUT_DEFAULT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "dicts")

LANG = "hi-latn"
ENGLISH_WORDS = 30000        # the most frequent words of en.kdic that are considered
ENGLISH_SHARE = 0.15         # English frequency is multiplied by this (about 0.8 zipf points lower)
# English words that Hindi grammar replaces (articles, prepositions, auxiliaries): people hardly type them in a Hinglish
# message, yet they head every English word list. Their share is cut again.
ENGLISH_FUNCTION = frozenset('''a an the of and in to that for with as at by from on or but if so than then there their
them they this these those was were been being be is are am has have had having do does did done would could should
shall will may might must can his her him she he it its we you your our my me us not no into about which who whom whose
what when where why how also just only more most some any each other such very too out up over under between
through during before after above below again further once here both few own same all'''.split())
ENGLISH_FUNCTION_SHARE = 0.35
EVIDENCE_PSEUDO = 4.0        # rules count as this many observations when mixed with Dakshina
MIN_SHARE = 0.12             # a spelling below this share of its word's frequency is dropped...
MAX_SPELLINGS = 3            # ...and at most this many are kept (curated words: as many as listed, up to 4)
ENGLISH_FLOOR_FROM = 100     # an English word this frequent in en.kdic (zipf 3.1)...
ENGLISH_FLOOR = 109          # ...is shipped with at least this frequency (zipf 3.4 = PredictionConfig.validWordProtectZipf), so that a
                             # valid English word is never auto-corrected into a Hindi look-alike (yay -> yah, noon -> hoon)
MIN_FREQ = 88                # file frequency (32 x zipf) below which a word is not shipped (zipf 2.75)
MAX_LEN = 20
# On the offensive list, but ordinary Hindi for most people who type it. The rule (also in README.md): a strongly abusive word is
# flagged in every spelling variant; an ordinary word that is only sometimes used as an insult is not flagged in any variant.
# chod (leave), maal (goods), jhat (at once), kutta (dog), suar (pig), saala (brother-in-law), kamina (scoundrel).
UNFLAG_HINGLISH = frozenset([
    'chod', 'chodo', 'chodna', 'chodta', 'chodte', 'maal', 'jhat', 'tatti', 'hawas', 'laura', 'pataka',
    'kutta', 'kutte', 'kuttiya', 'kutiya', 'suar', 'suwar', 'saala', 'sala', 'saale', 'sale', 'saali', 'sali',
    'kamina', 'kamine', 'kaminey', 'kamini', 'bakchodi'])
# Spellings of strongly abusive words that LDNOOBW lists in one spelling only (bhadva): flagged like their siblings.
FLAG_HINGLISH = frozenset(['bhadwa', 'bhadwe', 'bhadwaa'])
CHAT_BOOST = 3.0            # the words of chat_words.tsv are conversational; the Hindi word list is mostly Wikipedia and news
TOP_SCALE = 0.5             # Hinglish-TOP pairs: probability scaled by this (requests to an assistant, not chat)
TOP_MIN_COUNT = 3
BIGRAM_FIRSTS = 4000        # next-word table: only the most frequent words get followers (the table is about a third of the file otherwise)


def read_tsv_gz(name):
    with gzip.open(os.path.join(DATA, name), "rt", encoding="utf-8") as f:
        for line in f:
            if line.strip():
                yield line.rstrip("\n").split("\t")


def load_evidence():
    ev = collections.defaultdict(collections.Counter)
    for native, roman, lex, sent in read_tsv_gz("dakshina_hi_pairs.tsv.gz"):
        ev[native][roman] += int(lex) + int(sent)
    return ev


def load_chat():
    """chat_words.tsv -> ({devanagari: [spelling, ...]}, {latin word: zipf}, {devanagari: [spelling] to add to the rules})."""
    deva, latin = {}, {}
    path = os.path.join(DATA, "chat_words.tsv")
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            key, _, rest = line.partition("\t")
            if key.startswith("+"):
                latin[key[1:]] = float(rest.split()[0])
            else:
                deva[key] = rest.split()
    return deva, latin


def hindi_words():
    import wordfreq as wf

    words, _ = build_dicts.candidate_words("hi", build_dicts.LANGS["hi"], wf)
    words = words[: build_dicts.LANGS["hi"]["n"]]
    return [(w, wf.zipf_frequency(w, "hi", wordlist="best")) for w in words]


def spellings(word, evidence, chat):
    """[(spelling, share)] of a Devanagari word, best first (shares sum to 1)."""
    if word in chat:
        sp = chat[word][:4]
        w = [1.0 / (1.6 ** i) for i in range(len(sp))]
        t = sum(w)
        return [(s, x / t) for s, x in zip(sp, w)]
    rules = hinglish_rules.variants(word, 6)
    ev = evidence.get(word, {})
    total_ev = sum(ev.values())
    score = collections.Counter()
    if rules:
        norm = sum(p for _, p in rules)
        a = EVIDENCE_PSEUDO / (EVIDENCE_PSEUDO + total_ev)
        for s, p in rules:
            score[s] += a * p / norm
    else:
        a = 0.0
    if total_ev:
        for s, c in ev.items():
            if len(s) > MAX_LEN or (c < 2 and s not in score):
                continue
            score[s] += (1 - a) * c / total_ev
    if not score:
        return []
    tot = sum(score.values())
    ranked = sorted(score.items(), key=lambda kv: (-kv[1], kv[0]))
    kept = [(s, v / tot) for s, v in ranked[:MAX_SPELLINGS] if v / tot >= MIN_SHARE or s == ranked[0][0]]
    t = sum(v for _, v in kept)
    return [(s, v / t) for s, v in kept]


def english_words(out_dir):
    path = os.path.join(out_dir, "en.kdic")
    r = kdic.KdicFile(open(path, "rb").read())
    words = sorted(r.words, key=lambda t: (-t[1], t[0]))
    out = {}
    for w, f, fl in words[:ENGLISH_WORDS]:
        if "'" in w:
            continue
        if len(w) == 1 and w not in ("a", "i"):
            continue
        if not all("a" <= c <= "z" for c in w) or len(w) > MAX_LEN:
            continue
        out[w] = (f, fl)
    # apostrophe-less spellings of the contractions, as people type them in chat (dont, im, cant)
    for w, f, fl in words[:ENGLISH_WORDS]:
        if "'" in w and w.count("'") == 1 and w.endswith(("n't", "'m", "'ve", "'re", "'ll", "'d")):
            s = w.replace("'", "")
            if s not in out and s.isalpha():
                out[s] = (f, fl)
    return out, r


def en_reader_words(reader):
    return {w for w, _, _ in reader.words}


def build(out_dir, verbose=True):
    evidence = load_evidence()
    chat, chat_latin = load_chat()
    mass = collections.defaultdict(float)     # romanisation -> frequency mass
    offensive_deva = set(build_dicts.load_list(os.path.join(HERE, "offensive", "hi.extra.txt")))
    hindi_mass = collections.defaultdict(float)
    primary = {}                              # devanagari word -> best spelling
    skipped = 0
    for w, z in hindi_words():
        sp = spellings(w, evidence, chat)
        if not sp:
            skipped += 1
            continue
        f = 10 ** z * (CHAT_BOOST if w in chat else 1.0)
        primary[w] = sp[0][0]
        for s, share in sp:
            mass[s] += f * share
            hindi_mass[s] += f * share
    for w, z in chat_latin.items():
        mass[w] += 10 ** z
        hindi_mass[w] += 10 ** z
    en, en_reader = english_words(out_dir)
    en_all = en_reader_words(en_reader)
    contraction_forms = {w for w in en if w not in en_all}  # im, dont: written without the apostrophe
    en_cased = en_reader.cased_forms()
    en_flags = {}
    for w, (f, fl) in en.items():
        mass[w] += ENGLISH_SHARE * (ENGLISH_FUNCTION_SHARE if w in ENGLISH_FUNCTION else 1.0) * 10 ** (f / 32.0)
        en_flags[w] = fl

    # the romanised Hindi list of LDNOOBW, plus the romanisations of hi.extra.txt. A listed string that is also an ordinary
    # English word (land) or an everyday Hindi word (UNFLAG_HINGLISH) is not flagged: the flag only hides a word from
    # suggestions, and hiding "land" or "chod" (छोड़, leave) would be a loss for nothing.
    offensive = set(build_dicts.load_list(os.path.join(HERE, "offensive", "hi.txt")))
    for deva in offensive_deva:
        offensive.update(s for s, _ in spellings(deva, evidence, chat))

    entries = {}
    flags = {}
    for w, m in mass.items():
        if not w or len(w) > MAX_LEN or build_dicts.excluded(w) or build_dicts.has_triple(w):
            continue
        if len(w) == 1 and w not in ("a", "i", "o"):
            continue
        freq = build_dicts.zipf_to_freq(math.log10(m))
        if w in en and en[w][0] >= ENGLISH_FLOOR_FROM:
            freq = max(freq, ENGLISH_FLOOR)
        if freq < MIN_FREQ:
            continue
        entries[w] = freq
        fl = 0
        english_word_ok = w in en_flags and not en_flags[w] & kdic.FLAG_OFFENSIVE
        listed = (w in offensive or w in FLAG_HINGLISH) and not english_word_ok and w not in UNFLAG_HINGLISH
        if listed or (en_flags.get(w, 0) & kdic.FLAG_OFFENSIVE and hindi_mass.get(w, 0) < 0.2 * m):
            fl |= kdic.FLAG_OFFENSIVE
        # capitalisation of English proper nouns and acronyms, unless the same letters are also a Hindi word
        if w in en_flags and hindi_mass.get(w, 0) < 0.1 * m and w not in contraction_forms:
            fl |= en_flags[w] & (kdic.FLAG_PROPER | kdic.FLAG_ACRONYM)
        flags[w] = fl
    bigrams, starts = hinglish_bigrams(entries, flags, primary, en_reader)
    cased = {w: en_cased[w] for w in entries if w in en_cased and w in en_flags and w not in contraction_forms and hindi_mass.get(w, 0) < 0.1 * mass[w]}
    triples = [(w, entries[w], flags[w]) for w in entries]
    blob = kdic.write_kdic(LANG, triples, bigrams or None, starts or None, cased or None)
    build_dicts.verify(blob, LANG, triples, bigrams, starts, cased)
    path = os.path.join(out_dir, LANG + ".kdic")
    with open(path, "wb") as f:
        f.write(blob)
    info = dict(lang=LANG, words=len(entries), bytes=len(blob), offensive=sum(1 for v in flags.values() if v & 1),
                cased=len(cased), bigram_firsts=len(bigrams), alphabet="".join(sorted({c for w in entries for c in w})),
                sha256=hashlib.sha256(blob).hexdigest())
    if verbose:
        print("hindi words skipped by the rules:", skipped, " hindi forms:", len(hindi_mass), " english:", len(en))
    return info, entries, primary


def hinglish_bigrams(entries, flags, primary, en_reader):
    """Next-word table: Dakshina Hindi bigrams (romanised with each word's best spelling), English pairs of en.kdic scaled
    down, and the hand-written chat table. Both words must be in the dictionary and not offensive, and the pair one
    build_dicts.visible_rules allows (the Hindi pairs are formal text)."""
    ok = {w for w in entries if not flags[w] & kdic.FLAG_OFFENSIVE}
    firsts = set(sorted(ok, key=lambda w: (-entries[w], w))[:BIGRAM_FIRSTS])
    table = collections.defaultdict(dict)
    # never offered as a next word or starter: the never-unprompted and never-next lists (curated/), the SEXUAL stems, and
    # the offensive words of every language unless among Hinglish's own most common words (as build_dicts.corpus_followers_ok)
    ranked = sorted(ok, key=lambda w: (-entries[w], w))
    own = set(ranked[:build_dicts.OWN_COMMON]) - build_dicts.own_offensive("hi")  # Hindi's lists are romanised
    anywhere = build_dicts.offensive_anywhere() - own
    blocked = build_dicts.next_word_blocked(LANG)
    follower_ok = {w for w in ok if w not in anywhere and not blocked(w)}
    _, _, starter_only = build_dicts.never_next_for(LANG)
    # the Hindi pairs are filtered in Devanagari too, before they are romanised
    hi_blocked = build_dicts.next_word_blocked("hi")
    hi_off = build_dicts.offensive_anywhere()
    hi_harm, hi_identity = build_dicts.sensitive_for("hi")
    hi_never = build_dicts.never_pairs_for("hi")
    hi_ok = lambda w: w not in hi_off and not hi_blocked(w)
    # and by the sensitive words and never pairs of Hindi (build_dicts.visible_rules) in Devanagari
    hi_pair_ok = lambda a, b: (hi_ok(b) and not hi_identity(a) and not hi_identity(b) and hi_harm(a) == hi_harm(b)
                               and (build_dicts.deva_key(a), build_dicts.deva_key(b)) not in hi_never)
    # the pairs seen in everyday text (Hinglish-TOP, the English pairs, the hand-written table); the Hindi pairs are from
    # Wikipedia and news (formal: build_dicts.FORMAL_TOP)
    everyday = {}

    def put(a, b, p, formal=False):
        if a in firsts and b in follower_ok and a != b:
            table[a][b] = max(table[a].get(b, 0.0), p)
            if not formal:
                everyday[(a, b)] = 1

    hi = collections.defaultdict(collections.Counter)
    for a, b, n in read_tsv_gz("dakshina_hi_bigrams.tsv.gz"):
        if a in primary and b in primary and hi_pair_ok(a, b):
            hi[primary[a]][primary[b]] += int(n)
    # the Hindi pairs of Common Voice (ngrams/hi.tsv.gz, CC0), romanised the same way
    cv_pairs, _, _ = fetch_ngrams.read_table("hi")
    for a, fols in cv_pairs.items():
        for b, n in fols:
            if a in primary and b in primary and hi_pair_ok(a, b):
                hi[primary[a]][primary[b]] += n
    for a, fols in hi.items():
        top = fols.most_common(6)
        tot = sum(n for _, n in top)
        for b, n in top:
            put(a, b, 0.8 * n / tot, formal=True)
    # Hinglish as typed: the code-switched requests of Hinglish-TOP (ngrams/hi-latn.tsv.gz, Apache-2.0). They are requests to
    # an assistant (alarms, reminders, weather), so their pairs come in below the others (TOP_SCALE) and fill gaps
    top_pairs, top_totals, _ = fetch_ngrams.read_table(LANG)
    for a, fols in top_pairs.items():
        tot = top_totals.get(a, 0)
        kept = [(b, n) for b, n in fols if n >= TOP_MIN_COUNT and b in follower_ok and b != a][:6]
        for b, n in kept:
            put(a, b, TOP_SCALE * n / max(tot, 1))
    _, en_table = en_reader.bigram_table()
    for a, fols in en_table.items():
        for b, wt in fols:
            put(a, b, 0.55 * 2 ** ((wt - 255) / 28.0))
    # the rules of build_dicts.visible_rules; the hand-written starters count as everyday text
    first_ok, pair_ok, _ = build_dicts.visible_rules(LANG, ranked, everyday)
    harm, identity = build_dicts.sensitive_for(LANG)
    starter_ok = lambda w: not harm(w) and not identity(w)
    starts = []
    cur = os.path.join(HERE, "curated", "hinglish_bigrams.txt")
    for line in build_dicts.load_list(cur):
        key, _, rest = line.partition(":")
        key = key.strip().lower()
        fols = [x.lower() for x in rest.split()]
        if key == "^":
            starts = [(w, build_dicts._enc(max(0.12, 0.45 - 0.05 * i)))
                      for i, w in enumerate([f for f in fols if f in follower_ok and f not in starter_only
                                             and starter_ok(f)])][:12]
            continue
        for i, w in enumerate(f for f in fols if f in follower_ok):
            if key in firsts and w != key:
                table[key][w] = max(table[key].get(w, 0.0), max(0.12, 0.5 - 0.07 * i))
                everyday[(key, w)] = 1
    out = {}
    for a, d in table.items():
        if not first_ok(a):
            continue
        top = sorted(((b, p) for b, p in d.items() if pair_ok(a, b)), key=lambda t: (-t[1], t[0]))[:6]
        if not top:
            continue
        out[a] = [(b, build_dicts._enc(p)) for b, p in top]
    return out, starts


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=OUT_DEFAULT)
    args = ap.parse_args()
    info, entries, _ = build(args.out)
    print("%-6s %6d words %8d bytes  off=%d cased=%d bigramFirsts=%d" % (
        info["lang"], info["words"], info["bytes"], info["offensive"], info["cased"], info["bigram_firsts"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
