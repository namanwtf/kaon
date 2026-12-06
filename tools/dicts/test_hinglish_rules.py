#!/usr/bin/env python3
"""Checks of the romanisation rules: python3 -I test_hinglish_rules.py (no third-party packages needed)."""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hinglish_rules as R  # noqa: E402


def top(word, n=3):
    return [s for s, _ in R.variants(word, n)]


class RulesTest(unittest.TestCase):
    def test_schwa_deletion(self):
        self.assertEqual("kamal", top("कमल")[0])
        self.assertEqual("karna", top("करना")[0])
        self.assertEqual("ladki", top("लड़की")[0])
        self.assertEqual("samajhna", top("समझना")[0])
        self.assertEqual("bahut", top("बहुत")[0])

    def test_nasal_keeps_the_vowel(self):
        self.assertEqual("kampani", top("कंपनी")[0])
        self.assertEqual("zindagi", top("ज़िंदगी")[0])
        self.assertEqual("hindi", top("हिंदी")[0])

    def test_long_vowels(self):
        self.assertEqual("baat", top("बात")[0])
        self.assertEqual("kya", top("क्या")[0])
        self.assertEqual("tha", top("था")[0])
        self.assertIn("bhi", top("भी"))

    def test_nasal_endings_and_variants(self):
        self.assertIn("nahi", top("नहीं"))
        self.assertIn("nahin", top("नहीं"))
        self.assertEqual("hain", top("हैं")[0])
        self.assertIn("kahan", top("कहाँ"))
        self.assertEqual("logon", top("लोगों")[0])

    def test_glides(self):
        self.assertEqual("liye", top("लिए")[0])
        self.assertEqual("gaye", top("गए")[0])
        self.assertIn("aaye", top("आए"))

    def test_conjuncts(self):
        self.assertIn("achha", top("अच्छा"))
        self.assertIn("accha", top("अच्छा"))
        self.assertIn("baccha", top("बच्चा"))
        self.assertEqual("satya", top("सत्य")[0])
        self.assertEqual("gyaan", top("ज्ञान")[0])
        self.assertEqual("kshama", top("क्षमा")[0])

    def test_unknown_characters_give_nothing(self):
        self.assertEqual([], R.variants("abc"))
        self.assertEqual([], R.variants("१२३"))

    def test_probabilities(self):
        for w in ("नहीं", "अच्छा", "वहाँ", "ज़रूर"):
            self.assertTrue(0.99 <= sum(p for _, p in R.variants(w, 24)) <= 1.0001, w)


if __name__ == "__main__":
    unittest.main()
