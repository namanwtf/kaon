#!/usr/bin/env python3
"""Build the table behind "Hindi (Latin to Devanagari)": Hindi typed in Latin letters, written in Devanagari.

    python build_translit.py          # writes ../../app/src/main/assets/translit/hi.tsv
    python build_translit.py --check  # exit 1 if the committed table differs from a fresh build

Needs only the `regex` package of requirements.txt (through build_hinglish.py); it does not need wordfreq, because it reads the
committed hi.kdic for the Hindi words and their frequencies.

Inputs (all licences in README.md and app/src/main/assets/dicts/NOTICE.txt):

* the Hindi words and frequencies of the shipped hi.kdic (wordfreq 3.1.1, CC BY-SA 4.0); offensive words are left out;
* the spellings of each word that build_hinglish.py gives the Hinglish dictionary: the rules of hinglish_rules.py (CC0) mixed
  with what native speakers wrote in Dakshina (hinglish/dakshina_hi_pairs.tsv.gz, CC BY-SA 4.0) and the hand-written chat
  spellings (hinglish/chat_words.tsv, CC0), here with a few more spellings per word (MAX_SPELLINGS, MIN_SHARE);
* hinglish/translit_extra.tsv: chat shorthand that has a Devanagari word (nhi, bht, kr, rha), written for Kaon (CC0).

Left out, so they are never offered, completed, written by a space or swiped (the rules may still write one typed in full, as
the Hinglish layout keeps a word typed in full):

* offensive words: a word flagged in hi.kdic; a word of offensive/hi.extra.txt (Devanagari); a word whose best spelling is on
  offensive/hi.txt (romanised, less the everyday words build_hinglish.UNFLAG_HINGLISH keeps); and any pair whose spelling is
  flagged offensive in hi-latn.kdic (the Hinglish dictionary's own judgement, English words included: "chut", "paki");
* fragments, not words: one consonant with a virama (क्, व्, श्), a lone vowel with a nasal sign (एं, ओं, अं), and any word
  with the abbreviation sign or a Devanagari digit (ई०).

PREFER puts a word first for a spelling where the word frequencies give the other order than chat does ("usse" is उससे).

The table is the other direction of the Hinglish dictionary: for every Latin spelling, the Devanagari words written that way,
each with the frequency of that word written that way (the word's frequency times the spelling's share of it), on the
dictionaries' scale (32 x zipf, 1..255). So "hai" gives है far ahead of हैं, and "mein" and "me" give में.

Format (UTF-8, one line per spelling, sorted by the spelling's bytes, so the keyboard can search it in place):

    latin<TAB>devanagari<SPACE>freq[<TAB>devanagari<SPACE>freq]...      best first, at most MAX_WORDS

Lines starting with # are comments. Read by prediction/.../TranslitTable.kt.
"""
import argparse
import collections
import math
import os
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import build_dicts  # noqa: E402
import build_hinglish  # noqa: E402
import hinglish_rules  # noqa: E402
import kdic  # noqa: E402

DICTS = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "dicts")
OUT_DEFAULT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "translit", "hi.tsv")
EXTRA = os.path.join(HERE, "hinglish", "translit_extra.tsv")

MAX_SPELLINGS = 4      # spellings kept per Devanagari word (the Hinglish dictionary keeps 3)
MIN_SHARE = 0.08       # ...each with at least this share of the word (the Hinglish dictionary: 0.12)
EVIDENCE_PSEUDO = build_hinglish.EVIDENCE_PSEUDO
CHAT_SHARE = 0.8       # a word of chat_words.tsv: its hand-written spellings get this share, the rules and annotators the rest
CHAT_BOOST = build_hinglish.CHAT_BOOST
EXTRA_SHARE = 0.3      # a chat shorthand of translit_extra.tsv gets this share of its word's frequency
MAX_WORDS = 4          # Devanagari words kept per spelling
MIN_FREQ = 40          # a (spelling, word) below this (zipf 1.25) is dropped
MAX_LEN = 20
OFFENSIVE_DIR = os.path.join(HERE, "offensive")

# spelling -> the word it is written for first in chat, where the word list's frequencies say otherwise (usse: उसे is "use",
# far more frequent in the web text, but "usse" in chat is उससे; उसे is "use" or "usey"). The word must be one of the
# spelling's words; it gets the first place and the first word's frequency.
PREFER = {
    "usse": "उससे",
    "ka": "का",
}


NUKTA = "़"
VIRAMA = "्"
NASALS = "ँंः"  # candrabindu, anusvara, visarga


def is_mark(c):
    return "ऀ" <= c <= "ः" or "ऺ" <= c <= "ॏ" or "॑" <= c <= "ॗ" or c in "ॢॣ"


def well_formed(w):
    """Devanagari letters only, and no sign doubled or stacked where Hindi has none (हैैं, मेंं): two signs in a row only as a
    nukta before another sign, or a vowel sign before a nasal sign or the visarga. Such words are typos of the web text the
    word list comes from; never worth offering."""
    if not w or not all("ऀ" <= c <= "ॿ" for c in w) or is_mark(w[0]):
        return False
    for a, b in zip(w, w[1:]):
        if is_mark(a) and is_mark(b) and not (a == NUKTA or (b in NASALS and a not in NASALS and a != VIRAMA)):
            return False
    return True


def is_fragment(w):
    """A piece of a word, not a word: one consonant (with a nukta) and a virama (क्, क़्), a lone vowel letter with nasal signs
    only (एं, ओं, अं), or anything with the abbreviation sign or a digit (ई०, written with a zero)."""
    if any(c == "॰" or "०" <= c <= "९" for c in w):
        return True
    core = w.replace(NUKTA, "")
    if len(core) == 2 and core[1] == VIRAMA:
        return True
    return len(w) >= 2 and "ऄ" <= w[0] <= "औ" and all(c in NASALS for c in w[1:])


def offensive_sets(dicts=DICTS):
    """(Latin spellings never to write, Devanagari words never to offer): see the module's docstring."""
    hl = kdic.KdicFile(open(os.path.join(dicts, "hi-latn.kdic"), "rb").read())
    latin = {w for w, _, fl in hl.words if fl & kdic.FLAG_OFFENSIVE}
    listed = set(build_dicts.load_list(os.path.join(OFFENSIVE_DIR, "hi.txt"))) | set(build_hinglish.FLAG_HINGLISH)
    listed -= set(build_hinglish.UNFLAG_HINGLISH)
    deva = {unicodedata.normalize("NFC", w) for w in build_dicts.load_list(os.path.join(OFFENSIVE_DIR, "hi.extra.txt"))}
    return latin | listed, listed, deva


def mixed(word, evidence, max_spellings=MAX_SPELLINGS, min_share=MIN_SHARE):
    """[(spelling, share)] from the rules and the annotators, as build_hinglish.spellings mixes them, best first."""
    rules = hinglish_rules.variants(word, 6)
    ev = evidence.get(word, {})
    total_ev = sum(ev.values())
    score = collections.Counter()
    a = 0.0
    if rules:
        norm = sum(p for _, p in rules)
        a = EVIDENCE_PSEUDO / (EVIDENCE_PSEUDO + total_ev)
        for s, p in rules:
            score[s] += a * p / norm
    if total_ev:
        for s, c in ev.items():
            if len(s) > MAX_LEN or (c < 2 and s not in score):
                continue
            score[s] += (1 - a) * c / total_ev
    if not score:
        return []
    tot = sum(score.values())
    ranked = sorted(score.items(), key=lambda kv: (-kv[1], kv[0]))
    kept = [(s, v / tot) for s, v in ranked[:max_spellings] if v / tot >= min_share or s == ranked[0][0]]
    t = sum(v for _, v in kept)
    return [(s, v / t) for s, v in kept]


def spellings(word, evidence, chat):
    """[(spelling, share)] of a Devanagari word for the table, best first (shares sum to 1)."""
    base = mixed(word, evidence)
    if word not in chat:
        return base
    sp = chat[word][:4]
    w = [1.0 / (1.6 ** i) for i in range(len(sp))]
    t = sum(w)
    out = collections.Counter()
    for s, x in zip(sp, w):
        out[s] += CHAT_SHARE * x / t
    for s, v in base:
        out[s] += (1 - CHAT_SHARE) * v
    tot = sum(out.values())
    return sorted(((s, v / tot) for s, v in out.items()), key=lambda kv: (-kv[1], kv[0]))


def load_extra(path=EXTRA):
    """translit_extra.tsv -> [(latin, [devanagari, ...])]."""
    out = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            latin, _, rest = line.partition("\t")
            out.append((latin.strip(), [unicodedata.normalize("NFC", d) for d in rest.split()]))
    return out


def build(dicts=DICTS):
    reader = kdic.KdicFile(open(os.path.join(dicts, "hi.kdic"), "rb").read())
    evidence = build_hinglish.load_evidence()
    chat, _ = build_hinglish.load_chat()
    off_latin, off_listed, off_deva = offensive_sets(dicts)
    words = {}
    for w, f, fl in reader.words:
        if fl & kdic.FLAG_OFFENSIVE or not well_formed(w) or is_fragment(w) or w in off_deva:
            continue
        words[w] = f
    mass = collections.defaultdict(lambda: collections.defaultdict(float))
    for w in sorted(words):
        f = 10 ** (words[w] / 32.0) * (CHAT_BOOST if w in chat else 1.0)
        sp = spellings(w, evidence, chat)
        if sp and sp[0][0] in off_listed:
            continue  # the Devanagari form of a word on the offensive list (चुतिया for chutiya)
        for s, share in sp:
            if s in off_latin:
                continue
            if 0 < len(s) <= MAX_LEN and s.isascii() and s.isalpha() and s.islower():
                mass[s][w] += f * share
    for latin, devas in load_extra():
        if latin in off_latin:
            raise SystemExit("translit_extra.tsv: %s is offensive in hi-latn.kdic" % latin)
        for i, d in enumerate(devas):
            if d not in words:
                raise SystemExit("translit_extra.tsv: %s is not a word of hi.kdic (or is flagged)" % d)
            mass[latin][d] += 10 ** (words[d] / 32.0) * EXTRA_SHARE / (i + 1)
    lines = []
    for s in sorted(mass, key=lambda x: x.encode("ascii")):
        ranked = sorted(mass[s].items(), key=lambda kv: (-kv[1], kv[0]))
        if s in PREFER:
            want = PREFER[s]
            if want not in mass[s]:
                raise SystemExit("PREFER: %s is not a word of %s" % (want, s))
            top = ranked[0][1]
            ranked = [(want, max(top, mass[s][want]))] + [kv for kv in ranked if kv[0] != want]
        kept = []
        for d, m in ranked[:MAX_WORDS]:
            freq = max(1, min(255, int(round(32 * math.log10(m)))))
            if freq >= MIN_FREQ:
                kept.append([d, freq])
        if s in PREFER and len(kept) > 1 and kept[0][1] <= kept[1][1]:
            kept[0][1] = min(255, kept[1][1] + 1)  # first, not tied
        if kept:
            lines.append(s + "\t" + "\t".join("%s %d" % (d, f) for d, f in kept))
    return lines


HEADER = """# Hindi typed in Latin letters, written in Devanagari: the table of "Hindi (Latin to Devanagari)". Built by
# tools/dicts/build_translit.py from the Hindi words of hi.kdic (wordfreq 3.1.1, CC BY-SA 4.0), their spellings as Kaon's
# Hinglish dictionary has them (rules written for Kaon, CC0; the spellings native speakers wrote in the Dakshina dataset,
# Roark et al. 2020, CC BY-SA 4.0; hand-written chat spellings, CC0) and hand-written chat shorthand (CC0). Licensed CC BY-SA 4.0,
# see dicts/NOTICE.txt. Format: latin TAB devanagari SPACE frequency (32 x zipf) [TAB ...], best first, sorted by the latin.
"""


def render(lines):
    return HEADER + "\n".join(lines) + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=OUT_DEFAULT)
    ap.add_argument("--check", action="store_true")
    args = ap.parse_args()
    text = render(build())
    if args.check:
        with open(args.out, encoding="utf-8") as f:
            same = f.read() == text
        print("translit table up to date" if same else "translit table differs from a fresh build")
        return 0 if same else 1
    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    with open(args.out, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    n = text.count("\n") - HEADER.count("\n")
    print("%d spellings, %d bytes" % (n, len(text.encode("utf-8"))))
    return 0


if __name__ == "__main__":
    sys.exit(main())
