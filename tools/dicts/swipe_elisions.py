#!/usr/bin/env python3
"""Write the word lists of "Elided words in one swipe" (French, Italian, Catalan: "l'homme", "c'est", "dell'arte" swiped in one
stroke) from openly licensed text, reproducibly:

    python swipe_elisions.py --cache /path/to/cache     # clones the pinned Common Voice text as fetch_ngrams.py does

It is NOT needed to build the app: its output, swipe/src/main/kotlin/io/github/namanwtf/kaon/swipe/SwipeElisionData.kt, is
committed. Run it only to make the lists again (`--check` compares instead of writing).

The keyboard adds to the swipe words of these languages, for each elision head ("l", "qu", "dell"...), the word after it glued
to it: "l'" + "homme", at the frequency of "homme" in the dictionary lowered by the head's offset (32 units are a factor of 10,
the dictionary's scale). What this script decides, from how often each head comes before each word in Common Voice:

* Heads before nouns ("l", "d"; in Italian also "dell", "all", "nell", "dall", "sull", "un", "quest", "quell") take any word
  that starts with a vowel or an h (unless their offset, below, is under OPEN_MIN_OFFSET: they then take only the words seen
  after them, as the other heads; so every Italian one but "l" and "dell"), except the words of NEVER: frequent words (counted COMMON times or more) that come after
  none of these heads in more than SHARE of their uses ("et", "avec", "il"; "anche", "è"). French and Catalan "l" and "d" get
  a NEVER list each (NEVER_OF_HEAD): "l'" is also a pronoun before a verb ("l'a", "l'ont"), which "d'" never is.
* The other heads ("c", "j", "n", "qu"...) take only the words listed for them: those seen after the head at least MIN_PAIR
  times and in at least SHARE of their uses ("c'est", "c'était"; "j'ai", "j'espère"; "qu'il", "qu'on").
* The offset of a head is the median share (over its words counted COMMON times or more, the listed ones) of the word's uses
  that come after the head, as 32 * log10(share).
* A head that is in the dictionary as a word of its own but is far more often a head than a word (seen alone in less than
  ALONE of its uses as a head: "qu", "jusqu", "dell", "all") is not offered as a swipe on its own any more ("qui" was read as
  "qu").
* A glued form on the same keys as a word of the dictionary ("l'a" and "la", "l'on" and "lon") comes one frequency step
  after that word, unless the text shows the glued form more often than the word (the word is then listed in BEHIND:
  "cest", "lune", "quil"), where it comes one step before it.

Text: Mozilla Common Voice (CC0 1.0), server/data/<locale>/*.txt at the commit fetch_ngrams.py pins, the lines fetch_ngrams.py
counts (the list files left out, parliament cut to a quarter), but never a line of the held-out or tuning buckets (0 and 1)
nor one with a sentence of the bench's files in it (fetch_ngrams.held_out_anywhere, excluded_sentences): the swipe bench
measures on bucket 0 and chooses on bucket 1.

Written for Kaon (CC0).
"""
import argparse
import collections
import math
import os
import statistics
import sys
import unicodedata

import fetch_ngrams as F
from kdic import KdicFile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, "..", ".."))
OUT = os.path.join(REPO, "swipe", "src", "main", "kotlin", "io", "github", "namanwtf", "kaon", "swipe", "SwipeElisionData.kt")

# the heads before a noun, whose words are every word with a vowel or an h first but NEVER
# the heads before a noun with a NEVER list of their own (French and Catalan "l'" is also a pronoun before a verb: "l'a", "l'ont")
NEVER_OF_HEAD = {"fr": {"l", "d"}, "ca": {"l", "d"}}
NOUN_HEADS = {
    "fr": ["l", "d"],
    "it": ["l", "dell", "all", "d", "un", "nell", "dall", "sull", "quest", "quell"],
    "ca": ["l", "d"],
}
VOWELS = set("aeiouyhàâäéèêëîïôöùûüœæáíóúìòï")
COMMON = 300       # a word counted this often is judged by its share
SHARE = 0.002      # the share of its uses after a head that a word needs
MIN_PAIR = 5       # a listed word was seen after the head this often
ALONE = 0.10       # a head seen alone in less than this share of its uses as a head is not a swipe on its own
MIN_HEAD = 100     # a head seen fewer times before a word is left out
OPEN_MIN_OFFSET = -64  # a head before a noun this rare before its words takes only the words seen after it (Italian "all'")
EXTRA_FRAGMENTS = {"fr": ["aujourd"]}  # the first part of a word with an apostrophe inside ("aujourd'hui"), never a word


def counts(lang, cache):
    """(glued counts {(head, word): n}, word counts {word: n}) over the counted lines; a word after a head counts as itself too,
    as the dictionary (wordfreq) counts it."""
    excl = F.excluded_sentences()
    glued = collections.Counter()
    plain = collections.Counter()
    for line, _ in F.counted_cv_lines(lang, lang, cache):
        if F.held_out_anywhere(line) or F.loose(line) in excl:
            continue
        for m in F.TOKEN.finditer(line.replace("’", "'")):
            t = m.group(0)
            if t in F.SENTENCE_END or t == "\n":
                continue
            t = t.strip("'").lower()
            if not t:
                continue
            if "'" in t:
                head, _, tail = t.partition("'")
                if head in F.ELISION[lang] and tail:
                    glued[(head, tail)] += 1
                    plain[tail] += 1
                    continue
            plain[t] += 1
    return glued, plain


def path(word):
    """The keys a finger passes on a layout of the letters a to z (as the keyboard folds a word: accents and apostrophes off)."""
    out = []
    for ch in unicodedata.normalize("NFD", word.lower()):
        if "a" <= ch <= "z":
            out.append(ch)
        elif ch in FOLD:
            out.append(FOLD[ch])
    return "".join(out)


FOLD = {"ß": "ss", "æ": "ae", "œ": "oe", "ø": "o", "ł": "l", "đ": "d", "ı": "i"}


def rules(lang, glued, plain, words):
    """The heads of [lang] as (head, offset, words or None for every word but its NEVER list), the NEVER lists (by head, or
    "" for all the heads before a noun), the heads not offered alone, the words a glued form on the same keys goes before."""
    lower = {w.lower() for w in words if "'" not in w}
    by_head = collections.defaultdict(collections.Counter)
    for (h, t), c in glued.items():
        by_head[h][t] += c
    nouns = NOUN_HEADS[lang]
    own = NEVER_OF_HEAD.get(lang, set())
    group = collections.Counter()
    for h in nouns:
        if h not in own:
            group.update(by_head[h])
    starts = sorted(w for w in lower if w[:1] in VOWELS)
    nevers = {}
    if any(h not in own for h in nouns):
        nevers[""] = [w for w in starts if plain.get(w, 0) >= COMMON and group[w] / plain[w] < SHARE]
    for h in nouns:
        if h in own:
            nevers[h] = [w for w in starts if plain.get(w, 0) >= COMMON and by_head[h][w] / plain[w] < SHARE]
    heads = []
    for h in sorted(by_head, key=lambda h: (-sum(by_head[h].values()), h)):
        cnt = by_head[h]
        if sum(cnt.values()) < MIN_HEAD:
            continue
        listed = None
        if h in nouns:
            never = set(nevers[h if h in own else ""])
            shares = [cnt[w] / plain[w] for w in starts if plain.get(w, 0) >= COMMON and w not in never and cnt[w] / plain[w] >= SHARE]
        if h in nouns and shares and 32 * math.log10(statistics.median(shares)) >= OPEN_MIN_OFFSET:
            pass
        else:
            listed = [w for w in starts if cnt[w] >= MIN_PAIR and cnt[w] / plain.get(w, 1) >= SHARE]
            shares = [cnt[w] / plain[w] for w in listed if plain.get(w, 0) >= COMMON] or [cnt[w] / plain[w] for w in listed]
            if not listed:
                continue
        offset = round(32 * math.log10(statistics.median(shares))) if shares else -64
        heads.append((h, max(-96, min(0, offset)), listed))
    alone = sorted(h for h in by_head if h in lower and plain.get(h, 0) < ALONE * sum(by_head[h].values()))
    alone += [w for w in EXTRA_FRAGMENTS.get(lang, []) if w in lower]
    # a word on the same keys as a glued form that is less common than it in the text ("cest", "lune": "c'est", "l'une")
    by_path = collections.defaultdict(list)
    for w in lower:
        by_path[path(w)].append(w)
    prefer = set()
    for (h, t), c in glued.items():
        if c < MIN_PAIR:
            continue
        for w in by_path.get(path(h + t), []):
            if plain.get(w, 0) < c:
                prefer.add(w)
    return heads, nevers, sorted(set(alone)), sorted(prefer - set(alone))


def kotlin_string(words):
    return '"' + " ".join(words).replace("\\", "\\\\").replace('"', '\\"') + '"'


def wrap(words, indent, width=120):
    """A space-separated string literal of [words] split into lines of at most [width] characters, joined with +."""
    lines, cur = [], []
    for w in words:
        if cur and len(indent) + 3 + len(" ".join(cur + [w])) > width:
            lines.append(cur)
            cur = []
        cur.append(w)
    if cur:
        lines.append(cur)
    if not lines:
        return '""'
    parts = []
    for i, l in enumerate(lines):
        s = " ".join(l) + (" " if i < len(lines) - 1 else "")
        parts.append('"' + s + '"')
    return (" +\n" + indent).join(parts)


def render(per_lang):  # noqa: C901 (one file, written top to bottom)
    out = [
        "/*",
        " * SPDX-License-Identifier: GPL-3.0-only",
        " */",
        "package io.github.namanwtf.kaon.swipe",
        "",
        "// Written by tools/dicts/swipe_elisions.py from Mozilla Common Voice (CC0 1.0); do not edit by hand.",
        "",
        "/** The word lists of [SwipeElisions], per dictionary language. */",
        "internal object SwipeElisionData {",
        "    /** language -> (head, offset, the words it takes: null for every word but [NEVER]). */",
        "    val HEADS: Map<String, List<Triple<String, Int, String?>>> = mapOf(",
    ]
    for lang, (heads, nevers, alone, prefer) in per_lang.items():
        out.append('        "%s" to listOf(' % lang)
        for h, off, listed in heads:
            if listed is None:
                out.append('            Triple("%s", %d, null),' % (h, off))
            else:
                out.append('            Triple(')
                out.append('                "%s", %d,' % (h, off))
                out.append("                " + wrap(listed, "                ") + ",")
                out.append("            ),")
        out.append("        ),")
    out.append("    )")
    out.append("")
    out.append("    /**")
    out.append("     * \"language/head\" (or \"language\" for all its heads before a noun that have none of their own) -> the frequent words with a")
    out.append("     * vowel or an h first that come after it in almost none of their uses.")
    out.append("     */")
    out.append("    val NEVER: Map<String, String> = mapOf(")
    for lang, (heads, nevers, alone, prefer) in per_lang.items():
        for key, never in nevers.items():
            out.append('        "%s" to' % (lang + ("/" + key if key else "")))
            out.append("            " + wrap(never, "            ") + ",")
    out.append("    )")
    out.append("")
    out.append("    /** language -> heads (and parts of words) in the dictionary that are far more often a head than a word. */")
    out.append("    val ALONE: Map<String, String> = mapOf(")
    for lang, (heads, nevers, alone, prefer) in per_lang.items():
        out.append('        "%s" to %s,' % (lang, kotlin_string(alone)))
    out.append("    )")
    out.append("")
    out.append("    /** language -> words on the same keys as a glued form that is more common in the text (\"cest\", \"lune\"). */")
    out.append("    val BEHIND: Map<String, String> = mapOf(")
    for lang, (heads, nevers, alone, prefer) in per_lang.items():
        out.append('        "%s" to' % lang)
        out.append("            " + wrap(prefer, "            ") + ",")
    out.append("    )")
    out.append("}")
    return "\n".join(out) + "\n"


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--cache", required=True, help="where the pinned Common Voice checkout is kept")
    ap.add_argument("--check", action="store_true", help="compare with the committed file instead of writing it")
    args = ap.parse_args()
    per_lang = {}
    for lang in ["fr", "it", "ca"]:
        with open(os.path.join(REPO, "app", "src", "main", "assets", "dicts", lang + ".kdic"), "rb") as f:
            words = [w for w, _, _ in KdicFile(f.read()).words]
        glued, plain = counts(lang, args.cache)
        per_lang[lang] = rules(lang, glued, plain, words)
        heads, nevers, alone, prefer = per_lang[lang]
        print("%s: %d heads, %d listed words, NEVER %s, alone %s, behind %d" % (
            lang, len(heads), sum(len(l or []) for _, _, l in heads), {k: len(v) for k, v in nevers.items()}, alone, len(prefer)),
            file=sys.stderr)
    text = render(per_lang)
    if args.check:
        with open(OUT, encoding="utf-8") as f:
            if f.read() != text:
                raise SystemExit("SwipeElisionData.kt differs from what swipe_elisions.py writes")
        return
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(text)


if __name__ == "__main__":
    main()
