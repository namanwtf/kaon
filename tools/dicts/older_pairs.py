#!/usr/bin/env python3
"""The word pairs a language had in Kaon 0.1.16, for the setting "Next-word suggestions from the new language data" off.

Hinglish had a table of word pairs and sentence starters before the new language data; the new data changed it. With the
setting off the keyboard reads the table of 0.1.16 instead, kept in a small file of its own next to the dictionary:
app/src/main/assets/dicts/older/<lang>.kdp. Its words are those of the shipped dictionary (the word list did not change), so
the file holds only the bigram section of the 0.1.16 dictionary and the CRC-32 of the word trie it belongs to; the keyboard
refuses it if the trie is another one (`KdicDictionary.withPairsFrom`).

The pairs of 0.1.16 that the blocklists of today (build_dicts.next_word_blocked) find violent are left out of it: DROPPED
below, the only difference from 0.1.16.

Format of a .kdp file (little-endian): "KDPS", version 1, the language (length byte + ASCII), the CRC-32 of the trie section
of the dictionary (uint32), the length of the bigram section (uint32), the section (as in a KDIC file), then the CRC-32 of
every byte before it (uint32).

The source is the dictionary of 0.1.16 itself, read from git (or --old) and checked against its SHA-256 in the 0.1.16
manifest. Also written: the unfiltered 0.1.16 section, as a test resource (app/src/test/resources/next-word/), so the tests
can rebuild the 0.1.16 dictionary byte for byte and compare.

    python3 older_pairs.py            # write the files
    python3 older_pairs.py --check    # exit 1 if a file differs from what this writes
"""
import argparse
import hashlib
import os
import struct
import subprocess
import sys
import zlib

import kdic

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "dicts")
TEST_RESOURCES = os.path.join(ROOT, "app", "src", "test", "resources", "next-word")

# language -> (the commit of Kaon 0.1.16, the SHA-256 of its dictionary in that version's manifest.tsv)
OLDER = {
    "hi-latn": ("7fd58cb4", "c85484ffb4784f14e1ea8a25dd6336c184adfb240d61b1530637504e8f03ade2"),
}

# 0.1.16 pairs (first word, next word) left out of the file: a corpse, shooting, hanging, a death, a terrorist's name and one
# religion against a caste, as the shipped tables keep them out (curated/never_next_langs.txt).
DROPPED = {
    "hi-latn": [
        ("aapki", "lash"), ("goli", "maar"), ("anusar", "fansi"), ("unki", "mrityu"), ("uski", "mrityu"),
        ("bin", "laden"), ("hindu", "dalit"),
    ],
}

MAGIC = b"KDPS"
VERSION = 1


def old_dictionary(lang, path=None):
    """The bytes of [lang]'s dictionary in 0.1.16, checked against its SHA-256."""
    rev, sha = OLDER[lang]
    if path:
        data = open(path, "rb").read()
    else:
        data = subprocess.run(["git", "-C", ROOT, "show", "%s:app/src/main/assets/dicts/%s.kdic" % (rev, lang)],
                              check=True, capture_output=True).stdout
    if hashlib.sha256(data).hexdigest() != sha:
        sys.exit("%s: not the dictionary of 0.1.16 (SHA-256 differs)" % lang)
    return data


def pairs_file(lang, old_bytes, current_bytes):
    """(the .kdp file, the unfiltered 0.1.16 section) for [lang]."""
    old = kdic.KdicFile(old_bytes)
    cur = kdic.KdicFile(current_bytes)
    if old.trie != cur.trie or old.alphabet != cur.alphabet or old.word_count != cur.word_count:
        sys.exit("%s: the word list changed since 0.1.16; its pairs no longer fit" % lang)
    starts, table = old.bigram_table()
    ids = {w: i for i, (w, _, _) in enumerate(cur.words)}
    if kdic.bigram_section(ids, table, starts) != old.bigram:
        sys.exit("%s: the 0.1.16 section does not read back the same" % lang)
    for a, b in DROPPED.get(lang, []):
        fols = table.get(a, [])
        if b not in {w for w, _ in fols}:
            sys.exit("%s: %s %s is not a pair of 0.1.16" % (lang, a, b))
        table[a] = [(w, wt) for w, wt in fols if w != b]
    section = kdic.bigram_section(ids, table, starts)
    lang_b = lang.encode("ascii")
    out = bytearray(MAGIC) + bytes([VERSION, len(lang_b)]) + lang_b
    out += struct.pack("<II", zlib.crc32(cur.trie) & 0xFFFFFFFF, len(section)) + section
    out += struct.pack("<I", zlib.crc32(bytes(out)) & 0xFFFFFFFF)
    return bytes(out), old.bigram


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="exit 1 if a file differs from what would be written")
    ap.add_argument("--old", help="the 0.1.16 dictionary file instead of git (one language only)")
    args = ap.parse_args()
    bad = False
    for lang in OLDER:
        cur = open(os.path.join(ASSETS, lang + ".kdic"), "rb").read()
        kdp, section = pairs_file(lang, old_dictionary(lang, args.old), cur)
        targets = [(os.path.join(ASSETS, "older", lang + ".kdp"), kdp),
                   (os.path.join(TEST_RESOURCES, lang + "-0.1.16.pairs"), section)]
        for path, data in targets:
            have = open(path, "rb").read() if os.path.exists(path) else None
            if args.check:
                if have != data:
                    print("%s: differs" % os.path.relpath(path, ROOT))
                    bad = True
                else:
                    print("%s: same (%d bytes)" % (os.path.relpath(path, ROOT), len(data)))
            else:
                os.makedirs(os.path.dirname(path), exist_ok=True)
                with open(path, "wb") as f:
                    f.write(data)
                print("%s: %d bytes" % (os.path.relpath(path, ROOT), len(data)))
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
