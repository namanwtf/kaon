#!/usr/bin/env python3
"""Tests of fetch_ngrams.py's text handling (no network): python test_fetch_ngrams.py. Written for Kaon (CC0)."""
import collections
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import fetch_ngrams as fn  # noqa: E402


class FetchNgramsTest(unittest.TestCase):
    def test_sentences_break_where_the_keyboard_starts_again(self):
        self.assertEqual(list(fn.sentences_of("Ça va? Oui, merci. Et toi…", "fr")), [["ça", "va"], ["oui", "merci"], ["et", "toi"]])
        self.assertEqual(list(fn.sentences_of("मैं घर जा रहा हूँ। तुम कहाँ हो?", "hi")), [["मैं", "घर", "जा", "रहा", "हूँ"], ["तुम", "कहाँ", "हो"]])

    def test_numbers_leave_a_gap_and_hyphens_split(self):
        self.assertEqual(list(fn.sentences_of("Ich habe 3 Katzen und eine E-Mail", "de")),
                         [["ich", "habe", "", "katzen", "und", "eine", "e", "mail"]])

    def test_elision_keeps_the_word_after_the_apostrophe(self):
        self.assertEqual(list(fn.sentences_of("De l'homme qu’il aime", "fr")), [["de", "homme", "il", "aime"]])
        self.assertEqual(list(fn.sentences_of("Dell'arte", "it")), [["arte"]])
        self.assertEqual(list(fn.sentences_of("aujourd'hui", "fr")), [["aujourd'hui"]])  # not a head: one word
        self.assertEqual(list(fn.sentences_of("l'homme", "de")), [["l'homme"]])  # no elision outside fr, it, ca

    def test_turkish_lower_case(self):
        self.assertEqual(list(fn.sentences_of("İSTANBUL ILIK", "tr")), [["istanbul", "ılık"]])
        self.assertEqual(list(fn.sentences_of("ILIK", "en")), [["ilik"]])

    def test_bucket_is_stable_and_ignores_spacing_and_apostrophe_shape(self):
        self.assertEqual(fn.bucket("Don’t  stop."), fn.bucket("Don't stop."))
        self.assertEqual(fn.bucket("Ein ganz normaler Satz."), fn.bucket("Ein ganz normaler Satz."))
        counts = collections.Counter(fn.bucket("sentence %d" % i) for i in range(20000))
        self.assertEqual(set(counts), set(range(fn.BUCKETS)))
        self.assertTrue(all(800 <= c <= 1200 for c in counts.values()), counts)

    def test_table_keeps_the_best_followers_and_one_per_further_letter(self):
        pairs = collections.Counter()
        totals = collections.Counter()
        for i, b in enumerate("abcdefghijklmnopq"):
            pairs["x\t" + b + "w"] = 100 - i
            totals["x"] += 100 - i
        pairs["x\tzz"] = 1  # below MIN_PAIR
        totals["x"] += 1
        rows = fn.table(pairs, totals, collections.Counter({"x": 5}))
        fol = [r.split("\t")[1] for r in rows if r.startswith("x\t") and not r.startswith("x\t*")]
        self.assertEqual(fol[: fn.MAX_FOLLOWERS], [c + "w" for c in "abcdefghijkl"[: fn.MAX_FOLLOWERS]])
        self.assertNotIn("zz", fol)
        self.assertIn("x\t*\t%d" % totals["x"], rows)
        self.assertIn("^\tx\t5", rows)
        # every further first letter with at least EXTRA_SHARE of the followers is kept once
        self.assertEqual(len(fol), len(set(f[0] for f in fol)))

    def test_bench_samples_are_excluded_unless_left_out_by_name(self):
        every = fn.excluded_sentences()
        self.assertTrue(every)  # the committed samples of the bench
        self.assertEqual(fn.excluded_sentences(but=lambda name: True), set())
        no_cv_it = fn.excluded_sentences(but=lambda name: name == "cv_it.txt")
        self.assertTrue(no_cv_it < every)


if __name__ == "__main__":
    unittest.main()
