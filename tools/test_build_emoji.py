#!/usr/bin/env python3
"""Tests for the emoji suggestion rules in tools/emoji/build_emoji.py (no network). Run: python3 -I tools/test_build_emoji.py"""
import importlib.util
import os
import tempfile
import unittest

_here = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("build_emoji", os.path.join(_here, "emoji", "build_emoji.py"))
be = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(be)

ORDER = [("🍕", "pizza"), ("🌮", "taco"), ("🛶", "canoe"), ("🦁", "lion"), ("🏠", "house"), ("🇮🇳", "flag: India"),
         ("🪦", "headstone"), ("😀", "grinning face"), ("🎂", "birthday cake"), ("👨", "man")]
CATS = ["food", "food", "travel", "animals", "travel", "flags", "objects", "smileys", "food", "people"]
NAMES = [n for _, n in ORDER]


def derive(deny=(), common=()):
    return be.derive_suggestions(ORDER, CATS, NAMES, set(deny), set(common))


class DeriveTest(unittest.TestCase):
    def test_only_whole_single_word_names(self):
        d = derive()
        self.assertEqual(d["pizza"], [0])
        self.assertEqual(d["lion"], [3])
        self.assertNotIn("cake", d, "the last word of a name is not enough")
        self.assertNotIn("grinning", d)
        self.assertNotIn("face", d)

    def test_no_people_symbols_or_flags(self):
        d = derive()
        self.assertNotIn("man", d)
        self.assertNotIn("india", d)

    def test_the_deny_list_wins_even_for_an_exact_name(self):
        d = derive(deny=["headstone", "lion"])
        self.assertNotIn("headstone", d)
        self.assertNotIn("lion", d)
        self.assertIn("pizza", d)

    def test_a_very_common_word_is_never_derived(self):
        d = derive(common=["house", "pizza"])
        self.assertNotIn("house", d)
        self.assertNotIn("pizza", d)
        self.assertIn("taco", d)


class WordListTest(unittest.TestCase):
    def test_every_word_of_a_line_counts_and_comments_do_not(self):
        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8") as f:
            f.write("# a comment line\nCancer die  Dead\n\n# another\nwine\n")
        try:
            self.assertEqual(be.read_word_list(f.name), {"cancer", "die", "dead", "wine"})
        finally:
            os.unlink(f.name)

    def test_the_committed_deny_list_covers_the_sensitive_areas(self):
        deny = be.read_word_list(os.path.join(_here, "emoji", "deny_suggest_en.txt"))
        for w in ("muslim", "christian", "jewish", "hindu", "lesbian", "queer", "trans", "pride", "cancer", "die", "blood",
                  "drunk", "beer", "weed", "flag", "india", "fat", "suicide"):
            self.assertIn(w, deny)

    def test_the_committed_curated_list_does_not_use_the_deny_list_or_the_ok_hand(self):
        deny = be.read_word_list(os.path.join(_here, "emoji", "deny_suggest_en.txt"))
        text = open(os.path.join(_here, "emoji", "curated_suggest_en.txt"), encoding="utf-8").read()
        self.assertNotIn("👌", text)
        for line in text.splitlines():
            if line.strip() and not line.startswith("#"):
                self.assertNotIn(be.fold_word(line.split()[0]), deny, line)


class PrefixTest(unittest.TestCase):
    def test_a_prefix_that_no_common_word_shares_is_allowed(self):
        p = be.prefix_starts(["birthday"], ["birthday", "birthdays", "birthplace", "birth"])
        self.assertEqual(p["birthday"], 6)

    def test_a_word_that_other_common_words_start_like_gets_no_prefix(self):
        p = be.prefix_starts(["compass"], ["compass", "compassion", "company", "compare"])
        self.assertNotIn("compass", p)

    def test_short_words_have_no_prefix_state(self):
        self.assertEqual(be.prefix_starts(["pizza", "cake"], ["pizza"]), {})


if __name__ == "__main__":
    unittest.main()
