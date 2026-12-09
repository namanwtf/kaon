#!/usr/bin/env python3
"""Build the word table that voice typing uses to write Hindi in Latin letters on the Hinglish layout.

    tools/dicts/venv/bin/python tools/voice/build_hinglish_voice.py

(the same virtual environment as tools/dicts/build_dicts.py: it needs wordfreq 3.1.1, tools/dicts/requirements.txt).

Writes:

* app/src/main/assets/voice/hi-latn-voice.tsv: `devanagari<TAB>latin` for every Hindi word of the Hinglish dictionary whose
  dictionary spelling is not what the rules (tools/dicts/hinglish_rules.py) give on their own: "meeting" for मीटिंग,
  "accha" for अच्छा, "phone" for फ़ोन. The other words are spelled by the rules, ported to Kotlin
  (voicecleanup/.../DevanagariRules.kt), so the table only holds the exceptions. The spelling is the word's best spelling
  as tools/dicts/build_hinglish.py computes it for hi-latn.kdic (the rules mixed with what native speakers wrote in
  Dakshina, and the hand-written chat spellings): the same data, so it is under the same licence, CC BY-SA 4.0 (see
  tools/dicts/hinglish/README.md and app/src/main/assets/dicts/NOTICE.txt).
* voicecleanup/src/test/resources/hinglish/rules_top1.tsv.gz: every word of the list (the table's words too) with the rules'
  first choice, empty where the rules give none, which the Kotlin port of the rules must reproduce (DevanagariRulesTest).
  Words with the dictionary's Hindi spellings, so under the same licence as the table (see README.md beside it).

Nothing here reads the sentences of tools/voice/hinglish/ (dev.tsv, heldout.tsv): they are only used to measure.
"""
import gzip
import os
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "tools", "dicts"))

import build_hinglish  # noqa: E402
import hinglish_rules  # noqa: E402

TABLE = os.path.join(ROOT, "app", "src", "main", "assets", "voice", "hi-latn-voice.tsv")
FIXTURE = os.path.join(ROOT, "voicecleanup", "src", "test", "resources", "hinglish", "rules_top1.tsv.gz")

HEADER = """# Hinglish voice typing: Devanagari words and how Kaon's Hinglish dictionary (hi-latn.kdic) spells them, for the words
# whose spelling is not the one the spelling rules give on their own. Written by tools/voice/build_hinglish_voice.py from
# the data of tools/dicts/build_hinglish.py: the Hindi word list of wordfreq 3.1.1, the rules of
# tools/dicts/hinglish_rules.py (CC0), the hand-written chat spellings of tools/dicts/hinglish/chat_words.tsv (CC0), and the
# spellings that native speakers wrote in the Dakshina dataset (Roark et al., LREC 2020,
# https://github.com/google-research-datasets/dakshina, CC BY-SA 4.0; changed: reduced to counts, see
# tools/dicts/hinglish/README.md). This table is licensed CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/).
"""


def is_word_char(c):
    """A letter or sign of a Devanagari word: the block without the danda, the digits and the abbreviation sign."""
    o = ord(c)
    return 0x900 <= o <= 0x97F and c not in "\u0964\u0965\u0970" and not 0x966 <= o <= 0x96F


def main():
    evidence = build_hinglish.load_evidence()
    chat, _ = build_hinglish.load_chat()
    table = []
    fixture = []
    seen = set()
    for word, _zipf in build_hinglish.hindi_words():
        w = unicodedata.normalize("NFC", word)
        if w in seen or not all(is_word_char(c) for c in w):
            continue  # a word with a Devanagari digit or sign of punctuation (ई०) is not a word of speech
        seen.add(w)
        sp = build_hinglish.spellings(word, evidence, chat)
        if not sp:
            continue
        best = sp[0][0]
        rules = hinglish_rules.variants(w, 1)
        top = rules[0][0] if rules else None
        if top != best:
            table.append((w, best))
        fixture.append((w, top or ""))
    os.makedirs(os.path.dirname(TABLE), exist_ok=True)
    with open(TABLE, "w", encoding="utf-8", newline="\n") as f:
        f.write(HEADER)
        for w, s in table:
            f.write("%s\t%s\n" % (w, s))
    os.makedirs(os.path.dirname(FIXTURE), exist_ok=True)
    body = "".join("%s\t%s\n" % (w, s) for w, s in fixture).encode("utf-8")
    with open(FIXTURE, "wb") as f:
        # mtime 0: the same input gives the same bytes
        with gzip.GzipFile(fileobj=f, mode="wb", mtime=0, filename="") as g:
            g.write(body)
    print("table: %d words (%d bytes), rules fixture: %d words" % (len(table), os.path.getsize(TABLE), len(fixture)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
