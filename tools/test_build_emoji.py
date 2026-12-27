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
        # four letters at least, and shorter than the word: a four-letter word is only ever matched whole
        self.assertEqual(be.prefix_starts(["cake", "sun"], ["cake"]), {})

    def test_a_five_letter_word_may_be_offered_from_four_letters(self):
        self.assertEqual(be.prefix_starts(["sushi"], ["sushi"]), {"sushi": 4})
        self.assertNotIn("pizza", be.prefix_starts(["pizza"], ["pizza", "pizzeria"]))


class WaitTest(unittest.TestCase):
    FREQ = {"late": 210, "later": 213, "lately": 193, "love": 219, "lovely": 199, "lol": 205, "lola": 174, "pizza": 190,
            "pizzas": 170, "read": 214, "ready": 209, "cool": 207, "coolest": 178}

    def test_a_word_that_begins_a_word_about_as_common_waits_for_its_space(self):
        w = be.waiting_words(["late", "read"], self.FREQ)
        self.assertEqual(w, {"late", "read"})

    def test_much_rarer_longer_words_and_endings_do_not_make_a_word_wait(self):
        self.assertEqual(be.waiting_words(["love", "lol", "pizza", "cool"], self.FREQ), set())


ORDER_CHAT = [("🎂", "birthday cake"), ("🎉", "party popper"), ("😴", "sleeping face"), ("🍻", "clinking beer mugs"),
              ("👌", "OK hand"), ("☀\ufe0f", "sun")]


def chat_file(text):
    f = tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8")
    f.write(text)
    f.close()
    return f.name


class ChatTest(unittest.TestCase):
    def test_phrases_topics_and_folding(self):
        path = chat_file("# comment\nHappy Birthday = 🎂 🎉\nso tired = 😴 topic\ngood morning = ☀ \n")
        try:
            out, allowed = be.parse_chat(path, ORDER_CHAT, set())
        finally:
            os.unlink(path)
        self.assertEqual(out["happy birthday"], ([0, 1], False))
        self.assertEqual(out["so tired"], ([2], True))
        self.assertEqual(out["good morning"], ([5], False), "a variation selector may be left out")
        self.assertEqual(allowed, set())

    def test_a_deny_word_needs_the_mark_and_the_mark_needs_a_deny_word(self):
        for text in ("cheers = 🍻\n", "!happy birthday = 🎂\n", "five words are too many here = 🎂\n", "x = 🙂\n"):
            path = chat_file(text)
            try:
                with self.assertRaises(SystemExit, msg=text):
                    be.parse_chat(path, ORDER_CHAT, {"cheers"})
            finally:
                os.unlink(path)
        path = chat_file("!cheers = 🍻\n")
        try:
            out, allowed = be.parse_chat(path, ORDER_CHAT, {"cheers"})
        finally:
            os.unlink(path)
        self.assertEqual(allowed, {"cheers"})

    def test_a_blocking_phrase(self):
        path = chat_file("rain check = -\nrain = 🎂 topic\n")
        try:
            out, _ = be.parse_chat(path, ORDER_CHAT, set())
        finally:
            os.unlink(path)
        self.assertEqual(out["rain check"], ([], False))
        path = chat_file("rain = -\n")
        try:
            with self.assertRaises(SystemExit):
                be.parse_chat(path, ORDER_CHAT, set())
        finally:
            os.unlink(path)

    def test_a_phrase_is_offered_early_only_where_its_last_word_is_not_a_beginning_of_a_common_word(self):
        lex = {"week", "weekend", "weekends", "weekly", "birth", "birthday", "birthdays", "birthplace", "holiday", "holidays"}
        starts = be.phrase_starts(["have a good weekend", "happy birthday", "happy holidays", "hbd"], lex)
        self.assertEqual(starts["have a good weekend"], 5, "not from week, a word of its own")
        self.assertEqual(starts["happy birthday"], 6)
        self.assertNotIn("happy holidays", starts, "holiday is a word of its own: only the whole phrase")
        self.assertNotIn("hbd", starts, "single words are matched whole")

    def test_the_committed_chat_list_is_small_has_no_ok_hand_and_marks_its_deny_words(self):
        here = os.path.join(_here, "emoji")
        text = open(os.path.join(here, "curated_chat_en.txt"), encoding="utf-8").read()
        self.assertNotIn("👌", text)
        deny = be.read_word_list(os.path.join(here, "deny_suggest_en.txt"))
        entries = [l for l in text.splitlines() if l.strip() and not l.startswith("#")]
        self.assertLessEqual(len(entries), 300)
        marked = sorted(l.split(" = ")[0].lstrip("!") for l in entries if l.startswith("!"))
        self.assertEqual(marked, ["cheers", "merry christmas", "oh my god"], "each exception to the deny list is looked at")
        for l in entries:
            words = l.split(" = ")[0].lstrip("!").split()
            if not l.startswith("!"):
                self.assertFalse(any(be.fold_word(w) in deny for w in words), l)


ANN = """<ldml><annotations>
<annotation cp="🍕">Essen | Pizza | Pizzastück</annotation>
<annotation cp="🍕" type="tts">Pizza</annotation>
<annotation cp="🌮">↑↑↑</annotation>
<annotation cp="🌮" type="tts">↑↑↑</annotation>
<annotation cp="🛶">Boot | Kanu</annotation>
</annotations></ldml>"""


class OtherNamesTest(unittest.TestCase):
    def setUp(self):
        self.order = [("🍕", None), ("🌮", None), ("🛶", None), ("🦁", None)]
        self.english = {"digest": "abc", "lines": {"🍕": ("pizza", ["cheese"]), "🌮": ("taco", ["mexican"]),
                                                   "🛶": ("canoe", ["boat"]), "🦁": ("lion", ["leo"])}}
        self._fetch = be.fetch
        be.fetch = lambda rel, sha, cache: ANN if rel.endswith("/annotations/de.xml") else "<ldml/>"

    def tearDown(self):
        be.fetch = self._fetch

    def lines(self, locale="de"):
        text = be.other_names("de", locale, "x", "y", self.order, self.english, None)
        return text.splitlines()[4:]

    def test_names_keywords_and_english_where_cldr_has_none(self):
        be.INHERITS_ENGLISH.add("de")
        try:
            lines = self.lines()
        finally:
            be.INHERITS_ENGLISH.discard("de")
        self.assertEqual(lines[0], "Pizza\tEssen|Pizzastück", "the keyword that is the name is left out")
        self.assertEqual(lines[1], "", "inherited (the marker) means: use English")
        self.assertEqual(lines[2], "canoe\tBoot|Kanu", "keywords without a spoken name keep the English name")
        self.assertEqual(lines[3], "", "not in CLDR: English")

    def test_a_language_cldr_hardly_names_is_refused(self):
        with self.assertRaises(SystemExit):
            self.lines()

    def test_lean_keywords_drop_only_what_the_name_says(self):
        self.assertEqual(be.lean_keywords("rotes Herz", ["Herz", "rotes Herz", "Liebe"]), ["Liebe"])
        self.assertEqual(be.lean_keywords("pizza", ["pizzeria"]), ["pizzeria"], "a longer word is kept")

    def test_every_layout_language_is_listed_with_pins(self):
        layouts = os.listdir(os.path.join(_here, "..", "app", "src", "main", "assets", "layouts"))
        langs = set()
        for f in layouts:
            parts = f.split(".")[0].split("_")
            if parts[0] in ("numeric", "phone", "symbols1", "symbols2"):
                continue
            # Japanese and Chinese have no emoji names: English's (EmojiRepository.namesLanguageOf, docs/CJK.md); Korean's
            # come with its emoji download
            if parts[0] in ("ja", "zh"):
                continue
            langs.add(parts[0] + "_latn" if len(parts) > 1 and parts[1] == "latn" else parts[0])
        langs.discard("en")
        self.assertEqual(langs, set(be.NAME_LANGS))
        for lang, entry in be.NAME_LANGS.items():
            for sha in entry[1:]:
                self.assertRegex(sha, "^[0-9a-f]{64}$", lang)


class OtherLanguagesTest(unittest.TestCase):
    """The suggestion lists of the languages other than English ("Emoji in your languages", docs/EMOJI.md)."""

    def test_the_wide_fold_is_the_keyboards(self):
        # the same cases as EmojiLanguagesTest.theWideFoldIsTheGeneratorsFold (TextFold.foldWide)
        cases = {"Café": "cafe", "NIÑO": "nino", "Straße": "strasse", "İstanbul": "istanbul", "ılık": "ilik", "Łódź": "lodz",
                 "Всё": "все", "हूँ": "हूं", "ख़ुशी": "खुशी", "t'aime": "taime", "d’accord": "daccord", "사랑해": "사랑해",
                 "ㅋㅋㅋ": "ㅋㅋㅋ", "çok": "cok", "ü": "u", "Œuf": "œuf", "love's": "loves"}
        for typed, folded in cases.items():
            self.assertEqual(be.fold_wide(typed), folded, typed)
        for bad in ("", "e-mail", "a/b", "😀", "x" * (be.MAX_WORD + 1), "#tag"):
            self.assertIsNone(be.fold_wide(bad), bad)

    def test_directives_negations_and_plurals(self):
        order = [("🎂", "birthday cake"), ("😴", "sleeping face"), ("🍀", "four leaf clover")]
        path = chat_file("@not no nunca\n@plural s es\nfeliz cumpleaños = 🎂\ncansado = 😴 topic\n!buena suerte = 🍀\n")
        try:
            out, allowed, directives = be.parse_chat_wide(path, order, {"suerte"})
        finally:
            os.unlink(path)
        self.assertEqual(directives, {"not": ["no", "nunca"], "plural": ["s", "es"]})
        self.assertEqual(out["feliz cumpleanos"], ([0], False))
        self.assertEqual(out["cansado"], ([1], True))
        self.assertEqual(allowed, {"buena suerte"})
        for text in ("@nope x\n", "@not\n", "@not a\n@not b\n", "!feliz = 🎂\n", "suerte = 🍀\n"):
            path = chat_file(text)
            try:
                with self.assertRaises(SystemExit, msg=text):
                    be.parse_chat_wide(path, order, {"suerte"})
            finally:
                os.unlink(path)

    def test_a_language_derives_only_its_own_one_word_names_of_what_english_derives(self):
        order = [("🍕", "pizza"), ("🦁", "lion"), ("🌮", "taco"), ("🏦", "bank")]
        tts = {"🍕": "Pizza", "🦁": "León", "🌮": "taco al pastor", "🏦": "Banco"}
        out = be.derive_other(order, tts, {0, 1, 2, 3}, {"banco"}, {"pizza"})
        self.assertEqual(out, {"leon": [1]}, "common, denied and longer names are left out")

    def test_every_language_has_its_lists_and_common_words_trigger_only_when_curated(self):
        here = os.path.join(_here, "emoji")
        assets = os.path.join(_here, "..", "app", "src", "main", "assets", "emoji")
        for lang, (names, dict_name, _) in sorted(be.SUGGEST_LANGS.items()):
            for f in ("curated_chat_%s.txt", "curated_suggest_%s.txt", "deny_suggest_%s.txt"):
                self.assertTrue(os.path.isfile(os.path.join(here, f % lang)), f % lang)
            self.assertIn(names, be.NAME_LANGS)
            with open(os.path.join(assets, "suggest_%s.txt" % lang), encoding="utf-8") as fh:
                lines = fh.read().splitlines()
            self.assertIn("@fold\twide", lines)
            words = {l.split("\t")[0] for l in lines if "\t" in l and not l.startswith("@") and not l.startswith("# ")}
            curated = set(be.parse_curated_wide(os.path.join(here, "curated_suggest_%s.txt" % lang), be_order()))
            common = list(be.lexicon_of(be.kdic_words(dict_name), be.fold_wide, be.COMMON_TOP))
            triggers = [w for w in common if w in words]
            print("%s: %d of the %d most frequent words suggest an emoji, all hand-picked" % (lang, len(triggers), len(common)))
            self.assertEqual([w for w in triggers if w not in curated], [], lang)


_ORDER = None


def be_order():
    """The emoji list of the APK (app/src/main/assets/emoji/emoji.txt) as the generator orders it: (emoji, name)."""
    global _ORDER
    if _ORDER is None:
        out = []
        with open(os.path.join(_here, "..", "app", "src", "main", "assets", "emoji", "emoji.txt"), encoding="utf-8") as f:
            for line in f:
                line = line.rstrip("\n")
                if not line or line.startswith("=") or line.startswith("kaon-emoji") or line.startswith("# "):
                    continue
                out.append((line.split("\t")[0], ""))
        _ORDER = out
    return _ORDER


if __name__ == "__main__":
    unittest.main()
