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

    def test_bucket_is_stable_and_ignores_spacing_case_and_punctuation(self):
        self.assertEqual(fn.bucket("Don’t  stop."), fn.bucket("Don't stop."))
        self.assertEqual(fn.bucket("Ein ganz normaler Satz."), fn.bucket("ein ganz normaler Satz"))
        self.assertEqual(fn.bucket("Ein ganz normaler Satz."), fn.bucket("»Ein ganz normaler Satz!«"))
        self.assertEqual(fn.loose("Ein  ganz, normaler Satz."), "ein ganz normaler satz")
        self.assertNotEqual(fn.loose("Ein ganz normaler Satz."), fn.loose("Ein ganz anderer Satz."))
        counts = collections.Counter(fn.bucket("sentence %d" % i) for i in range(20000))
        self.assertEqual(set(counts), set(range(fn.BUCKETS)))
        self.assertTrue(all(800 <= c <= 1200 for c in counts.values()), counts)

    def test_a_line_with_a_held_out_sentence_in_it_is_not_counted(self):
        held = next("Satz %d." % i for i in range(1000) if fn.bucket("Satz %d." % i) == fn.HELDOUT)
        other = [("Zeile %d." % i) for i in range(1000) if fn.bucket("Zeile %d." % i) not in (fn.HELDOUT, fn.TUNE)]
        free = next(o for o in other if fn.bucket(o + " " + other[0]) not in (fn.HELDOUT, fn.TUNE))
        self.assertTrue(fn.held_out_anywhere(held))
        self.assertFalse(fn.held_out_anywhere(free + " " + other[0]))
        line = next(o + " " + held for o in other if fn.bucket(o + " " + held) not in (fn.HELDOUT, fn.TUNE))
        self.assertTrue(fn.held_out_anywhere(line))

    def test_kept_share_keeps_about_that_share_and_always_the_same_lines(self):
        lines = ["line %d" % i for i in range(20000)]
        kept = [l for l in lines if fn.kept_share(l, 0.25)]
        self.assertTrue(4500 <= len(kept) <= 5500, len(kept))
        self.assertEqual(kept, [l for l in lines if fn.kept_share(l, 0.25)])

    def test_table_keeps_the_best_followers_and_one_per_further_letter(self):
        pairs = collections.Counter()
        totals = collections.Counter()
        # twelve followers starting with "a" and further ones with other first letters
        for i in range(12):
            pairs["x\ta%02d" % i] = 100 - i
        pairs["x\tbig"] = 30  # a further letter: kept
        pairs["x\tbog"] = 29  # the same further letter again: not kept
        pairs["x\tcat"] = 2  # a further letter below EXTRA_SHARE of the followers: not kept
        pairs["x\tzz"] = 1  # below MIN_PAIR
        for k, c in pairs.items():
            totals["x"] += c
        totals["x"] += 300  # followers that are not in the table
        self.assertLess(2 / totals["x"], fn.EXTRA_SHARE)
        rows = fn.table(pairs, totals, collections.Counter({"x": 5}), n_sentences=9)
        fol = [r.split("\t")[1] for r in rows if r.startswith("x\t") and not r.startswith("x\t*")]
        self.assertEqual(fol, ["a%02d" % i for i in range(fn.MAX_FOLLOWERS)] + ["big"])
        self.assertIn("x\t*\t%d" % totals["x"], rows)
        self.assertIn("^\t*\t9", rows)
        self.assertIn("^\tx\t5", rows)

    def test_casing_rows_are_written_and_read_back(self):
        rows = fn.table(collections.Counter(), collections.Counter(), collections.Counter(), casing={"merkel": ("Merkel", 40, 41, 1)})
        self.assertIn("=\tMerkel\t40\t41\t1", rows)

    def test_count_records_casing_skips_elided_starters_and_bench_sentences(self):
        vocab = {w: 200 for w in "le chat est noir c paris aime il".split()}
        real = fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere
        try:
            fn.dictionary_words = lambda lang: (vocab, set(vocab))
            fn.excluded_sentences = lambda but=lambda n: False: {fn.loose("Le chat est noir.")}
            fn.held_out_anywhere = lambda line: False
            lines = ["Il aime Paris.", "Le chat aime Paris.", "C'est Paris.", "le chat est noir", "Le chat aime Paris !",
                     "Il aime le chat. Le chat est noir !"]
            used, n, _, _, pairs, totals, starts, casing = fn.count("fr", lines)
        finally:
            fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere = real
        self.assertEqual(used, 3)  # the bench sentence (in any case or punctuation, alone or in a longer line) and the near-duplicate are not counted
        self.assertEqual(starts, collections.Counter({"il": 1, "le": 1}))  # "est" of "C'est" does not start a sentence
        self.assertEqual(pairs["aime\tparis"], 2)
        self.assertEqual(casing["paris"], ("Paris", 3, 3, 0))
        self.assertNotIn("chat", casing)

    def test_a_colon_typed_as_a_visarga_is_the_word_before_it(self):
        vocab = {"दिल्ली": 200, "अतः": 150, "अत": 10}
        self.assertEqual(fn.visarga_colon("दिल्लीः", vocab), "दिल्ली")
        self.assertEqual(fn.visarga_colon("अतः", vocab), "अतः")  # a real visarga ending stays

    def test_bench_samples_are_excluded_unless_left_out_by_name(self):
        every = fn.excluded_sentences()
        with open(os.path.join(fn.REPO, "prediction", "src", "test", "resources", "bench", "cv_it.txt"), encoding="utf-8") as f:
            it = [fn.loose(l) for l in f if l.strip() and not l.startswith("#")]
        self.assertTrue(it)
        self.assertTrue(set(it) <= every)
        self.assertEqual(fn.excluded_sentences(but=lambda name: True), set())
        no_cv_it = fn.excluded_sentences(but=lambda name: name == "cv_it.txt")
        self.assertFalse(set(it) & no_cv_it)
        self.assertEqual(every - set(it), no_cv_it - set(it))

    def test_hindi_headline_questions_give_no_sentence_starter(self):
        for line in ["जानिए, कौन है मसरत आलम?", "क्या भाजपा को मिलेगा फायदा?", "आखिर क्यों हुआ ऐसा?",
                     "शहडोल लोकसभा सीट: क्या उपचुनाव की हार का बदला ले पाएगी कांग्रेस?"]:
            self.assertTrue(fn.headline_question(line, "hi"), line)
        for line in ["आप कहाँ रहते हैं?", "भारत की जनसंख्या क्या है?", "तुम वापस कब आओगे?", "मैं घर जा रहा हूँ।"]:
            self.assertFalse(fn.headline_question(line, "hi"), line)
        self.assertFalse(fn.headline_question("Was ist das: ein Test?", "de"))
        # (a line of the held-out buckets is never counted: the counted ones are picked)
        heads = [l for l in ("क्या भाजपा को मिलेगा फायदा?", "क्या कांग्रेस को मिलेगा फायदा?", "क्या मोदी को मिलेगा फायदा?")
                 if not fn.held_out_anywhere(fn.norm(l))]
        asks = [l for l in ("क्या आप कल आओगे?", "क्या तुम कल आओगे?", "क्या वे कल आएँगे?", "क्या हम कल चलें?")
                if not fn.held_out_anywhere(fn.norm(l))]
        self.assertTrue(heads and asks)
        self.assertEqual(0, fn.count("hi", heads)[6]["क्या"])
        self.assertEqual(len(asks), fn.count("hi", asks)[6]["क्या"])

if __name__ == "__main__":
    unittest.main()
