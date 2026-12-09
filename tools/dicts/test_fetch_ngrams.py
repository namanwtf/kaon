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
        self.assertIn("^\tx\t5\t0", rows)

    def test_casing_rows_are_written_and_read_back(self):
        rows = fn.table(collections.Counter(), collections.Counter(), collections.Counter(),
                        casing={"merkel": ("Merkel", 40, 41, 1, 0), "wochen": ("Wochen", 50, 50, 40, 30)})
        self.assertIn("=\tMerkel\t40\t41\t1", rows)  # no numbers before it: no num column
        self.assertIn("=\tWochen\t50\t50\t40\t30", rows)

    def test_count_records_casing_skips_elided_starters_and_bench_sentences(self):
        vocab = {w: 200 for w in "le chat est noir c paris aime il".split()}
        real = fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere
        try:
            fn.dictionary_words = lambda lang: (vocab, set(vocab))
            fn.excluded_sentences = lambda but=lambda n: False: {fn.loose("Le chat est noir.")}
            fn.held_out_anywhere = lambda line: False
            lines = ["Il aime Paris.", "Le chat aime Paris.", "C'est Paris.", "le chat est noir", "Le chat aime Paris !",
                     "Il aime le chat. Le chat est noir !"]
            used, n, _, _, pairs, totals, starts, casing, _ = fn.count("fr", lines)
        finally:
            fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere = real
        self.assertEqual(used, 3)  # the bench sentence (in any case or punctuation, alone or in a longer line) and the near-duplicate are not counted
        self.assertEqual(starts, collections.Counter({"il": 1, "le": 1}))  # "est" of "C'est" does not start a sentence
        self.assertEqual(pairs["aime\tparis"], 2)
        self.assertEqual(casing["paris"], ("Paris", 3, 3, 0, 0))
        self.assertNotIn("chat", casing)

    def test_german_counts_a_number_or_numeral_before_a_noun_as_a_determiner(self):
        vocab = {w: 200 for w in "er sie es war ist vor wochen drei monate im sechsten lebensjahr meines erachtens mit hans da "
                                 "hier dort".split()}
        real = fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere
        try:
            fn.dictionary_words = lambda lang: (vocab, set(vocab))
            fn.excluded_sentences = lambda but=lambda n: False: set()
            fn.held_out_anywhere = lambda line: False
            lines = [p + " " + s + "." for s in ("vor 3 Wochen da", "drei Monate da", "im sechsten Lebensjahr",
                                                 "meines Erachtens da", "mit Hans da")
                     for p in ("Er war", "Sie war", "Es ist")] + ["Er war vor Wochen hier.", "Sie war vor Wochen dort."]
            casing = fn.count("de", lines)[7]
        finally:
            fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere = real
        self.assertEqual(casing["wochen"], ("Wochen", 5, 5, 3, 3))  # after a number, not after "vor"
        self.assertEqual(casing["monate"], ("Monate", 3, 3, 3, 3))
        self.assertEqual(casing["lebensjahr"], ("Lebensjahr", 3, 3, 3, 3))
        self.assertEqual(casing["erachtens"], ("Erachtens", 3, 3, 3, 0))  # after a determiner, not a number
        self.assertEqual(casing["hans"], ("Hans", 3, 3, 0, 0))

    def test_a_german_name_is_rarely_after_a_determiner_and_all_but_never_written_small(self):
        import build_dicts

        real = build_dicts.names_elsewhere
        try:
            five = {"en", "fr", "es", "it", "nl"}
            build_dicts.names_elsewhere = lambda: {"gold": five, "ludwig": five, "hans": five, "stahl": {"en", "fr", "nl"}}
            casing = {"wochen": ("Wochen", 1750, 1750, 1484, 1464), "hans": ("Hans", 1662, 1662, 95, 0),
                      "ludwig": ("Ludwig", 1255, 1255, 173, 0), "gold": ("Gold", 1123, 1199, 141, 40),
                      "stahl": ("Stahl", 384, 394, 30, 0), "hälfte": ("Hälfte", 49, 100, 0, 0),
                      "uwe": ("Uwe", 144, 144, 5, 1), "jochen": ("Jochen", 138, 138, 40, 39)}
            self.assertFalse(build_dicts.proper_noun("de", casing, "wochen"))  # after a determiner or number most of the time
            self.assertTrue(build_dicts.proper_noun("de", casing, "hans"))
            self.assertTrue(build_dicts.proper_noun("de", casing, "ludwig"))  # a name elsewhere, never written small
            self.assertFalse(build_dicts.proper_noun("de", casing, "gold"))  # a name elsewhere, but written small at times
            self.assertFalse(build_dicts.proper_noun("de", casing, "stahl"))
            self.assertFalse(build_dicts.proper_noun("de", casing, "hälfte"))
            # a surname may still follow a first name that now and then follows a number ("der zweite Uwe", "zwei Jochen")
            self.assertFalse(build_dicts.proper_noun("de", casing, "uwe") or build_dicts.proper_noun("de", casing, "jochen"))
            self.assertTrue(build_dicts.may_be_first_name("de", casing, "uwe") and build_dicts.may_be_first_name("de", casing, "jochen"))
            self.assertTrue(build_dicts.may_be_first_name("de", casing, "gold"))  # written small at times: no matter here
        finally:
            build_dicts.names_elsewhere = real

    def test_english_function_words_follow_only_where_they_are_words_of_the_language(self):
        import build_dicts

        self.assertEqual(build_dicts.english_followers_dropped("en"), frozenset())
        de = build_dicts.english_followers_dropped("de")
        self.assertTrue({"the", "of", "and", "you", "for"} <= de)  # "Zeitung The", "Museum of"
        self.assertFalse({"in", "was", "so", "an"} & de)  # German words too
        self.assertFalse({"of", "is", "was", "we"} & build_dicts.english_followers_dropped("nl"))
        self.assertFalse({"a", "in", "no"} & build_dicts.english_followers_dropped("it"))
        self.assertFalse({"a", "no", "me", "has"} & build_dicts.english_followers_dropped("es"))
        self.assertFalse({"a", "or", "as", "on", "over"} & build_dicts.english_followers_dropped("fr"))
        self.assertFalse({"i", "to", "do", "by"} & build_dicts.english_followers_dropped("pl"))
        self.assertFalse({"his", "her"} & build_dicts.english_followers_dropped("tr"))
        self.assertFalse({"or", "all", "so"} & build_dicts.english_followers_dropped("ca"))
        self.assertFalse({"is", "for"} & build_dicts.english_followers_dropped("sv"))
        self.assertIn("the", build_dicts.english_followers_dropped("fr"))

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

    def test_formal_text_is_counted_apart_and_written_next_to_the_count(self):
        vocab = {w: 200 for w in "il aime paris le chat".split()}
        real = fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere
        try:
            fn.dictionary_words = lambda lang: (vocab, set(vocab))
            fn.excluded_sentences = lambda but=lambda n: False: set()
            fn.held_out_anywhere = lambda line: False
            lines = [("Il aime Paris.", True), ("Il aime le chat.", False), ("Il aime Paris !", True), "Il aime le chat !",
                     ("Le chat aime Paris.", False)]
            used, n, _, _, pairs, totals, starts, casing, everyday = fn.count("fr", lines)
        finally:
            fn.dictionary_words, fn.excluded_sentences, fn.held_out_anywhere = real
        self.assertEqual(pairs["aime\tparis"], 1 + 0 + 1)  # "Il aime Paris !" is a near-duplicate of the first
        self.assertEqual(everyday["aime\tparis"], 1)
        self.assertEqual(everyday["aime\tle"], 1)
        self.assertEqual(starts["il"], 2)
        self.assertEqual(everyday["^\til"], 1)
        rows = fn.table(pairs + collections.Counter({"aime\tle": 1}), totals, starts, n, everyday=everyday)
        self.assertIn("aime\tle\t2\t1", rows)
        self.assertIn("^\til\t2\t1", rows)

    def test_formal_files_and_scripture(self):
        for name in ("wiki.de.txt", "europarl-v7-pl.txt", "setimes.txt", "dogc.txt", "gencat_web.txt"):
            self.assertTrue(fn.FORMAL_FILE.search(name) or fn.PARLIAMENT.search(name), name)
        for name in ("sentence-collector.txt", "frasi.txt", "ukrlib.com.ua-sampled-sentences.txt", "covost2-ca.txt"):
            self.assertFalse(fn.FORMAL_FILE.search(name), name)
        self.assertTrue(fn.scripture_line("أفحسب الذين كفروا أن يتخذوا عبادي من دوني أولياء", "ar"))
        self.assertTrue(fn.scripture_line("يا عِبادِيَ الَّذينَ آمَنوا إِنَّ أَرضي واسِعَةٌ", "ar"))
        self.assertFalse(fn.scripture_line("أحتاج مساعدة طبية.", "ar"))
        self.assertFalse(fn.scripture_line("كفروا", "fa"))
        part = ["p%d" % i for i in range(1000)]
        rest = ["r%d" % i for i in range(100)]
        kept = fn.capped(part, rest, 0.25)
        self.assertLess(abs(len(kept) / (len(kept) + len(rest)) - 0.25), 0.05)
        self.assertEqual(fn.capped(part[:10], rest, 0.25), part[:10])
        # verses written without their vowels, by their words
        self.assertTrue(fn.scripture_line("الذين كذبوا بآياتنا", "ar"))
        self.assertTrue(fn.scripture_line("فيها زفير", "ar"))
        self.assertFalse(fn.scripture_line("قالوا إنهم ذاهبون إلى المدرسة", "ar"))


class VisibleRulesTest(unittest.TestCase):
    """build_dicts.visible_rules: which pairs and starters a table may offer (the lists are those of curated/)."""

    def rules(self, lang, ranked, everyday):
        import build_dicts

        return build_dicts.visible_rules(lang, ranked, everyday)

    def test_formal_text_alone_offers_only_common_next_words(self):
        ranked = ["de", "la", "el"] + ["w%d" % i for i in range(3000)]
        first_ok, pair_ok, starter_ok = self.rules("es", ranked, {("de", "w2999"): 1, ("^", "w2999"): 1})
        self.assertTrue(pair_ok("de", "la"))  # formal text, among the most frequent words
        self.assertFalse(pair_ok("de", "w2000"))  # formal text only, a rarer word
        self.assertTrue(pair_ok("de", "w2999"))  # seen in everyday text
        self.assertTrue(starter_ok("el") and starter_ok("w2999") and not starter_ok("w2000"))

    def test_sensitive_words_stay_in_their_corner(self):
        ranked = ["personas", "miles", "murieron", "víctimas", "muertos", "iglesia", "la", "de"]
        everyday = {(a, b): 1 for a in ranked for b in ranked}
        everyday.update({("^", w): 1 for w in ranked})
        first_ok, pair_ok, starter_ok = self.rules("es", ranked, everyday)
        self.assertFalse(pair_ok("personas", "murieron"))  # harm after an ordinary word
        self.assertFalse(pair_ok("miles", "muertos"))
        self.assertTrue(pair_ok("víctimas", "muertos"))  # harm after harm
        self.assertFalse(pair_ok("víctimas", "de"))  # a harm word is followed only by harm words
        self.assertFalse(pair_ok("la", "iglesia") or first_ok("iglesia"))  # identity: neither a next word nor a first
        self.assertFalse(starter_ok("murieron") or starter_ok("iglesia"))
        self.assertTrue(pair_ok("personas", "de") and first_ok("personas") and starter_ok("la"))

    def test_pairs_of_the_never_next_list(self):
        ranked = ["al", "qaeda", "ayodhya", "vivad", "kayda", "hai"]
        everyday = {(a, b): 1 for a in ranked for b in ranked}
        _, pair_ok, _ = self.rules("hi-latn", ranked, everyday)
        self.assertFalse(pair_ok("ayodhya", "vivad"))
        self.assertFalse(pair_ok("al", "kayda"))
        self.assertTrue(pair_ok("ayodhya", "hai"))
        _, pair_ok, _ = self.rules("pt", ["al", "qaeda"], {("al", "qaeda"): 1})
        self.assertFalse(pair_ok("al", "qaeda"))  # an identity word of every language too

    def test_devanagari_variants_are_one(self):
        import build_dicts

        harm, identity = build_dicts.sensitive_for("hi")
        self.assertTrue(identity("हिंदू") and identity("हिन्दू"))
        self.assertFalse(harm("जाती") or identity("जाती"))  # the passive "is done", not caste
        self.assertFalse(harm("जानें"))  # "know", and "lives" only after a harm word

    def test_a_nukta_or_a_long_vowel_is_another_word_for_the_sensitive_lists(self):
        import build_dicts

        harm, identity = build_dicts.sensitive_for("hi")
        self.assertTrue(harm("सज़ा") and not harm("सजा"))  # a sentence; decorated
        self.assertTrue(identity("सिख") and not identity("सीख"))  # a Sikh; a lesson
        self.assertTrue(harm("ख़ून") and harm("खून"))  # both spellings are listed
        self.assertEqual(build_dicts.sense_key("हिन्दू"), build_dicts.sense_key("हिंदू"))

    def test_everyday_words_are_not_sensitive(self):
        import build_dicts

        for lang, words in {"de": ["gott", "verwundert", "kriegst", "kämpfen"], "es": ["dios", "juicio", "granada", "robot"],
                            "pt": ["deus", "preso", "negro", "cadeia"], "fr": ["dieu", "tiré"], "tr": ["parti", "kurban",
                            "hayatını", "arapça", "allah", "nazik", "şiddetli"], "it": ["attaccare", "esercitare", "giudicare"],
                            "pl": ["granatowy", "ranny", "pochwalić"], "uk": ["заручини", "бог"], "id": ["mati", "cina", "arab",
                            "tuhan", "tembakau"], "he": ["ערבית", "צבא"], "ar": ["حكم", "النار"], "cs": ["židle"],
                            "is": ["moskvu", "skotlandi"], "sl": ["zapored"], "ro": ["furtună", "violet"],
                            "hi-latn": ["party", "judge", "chor", "allah"], "hi": ["भगवान", "अल्लाह"]}.items():
            harm, identity = build_dicts.sensitive_for(lang)
            for w in words:
                self.assertFalse(harm(w) or identity(w), lang + " " + w)
        harm, identity = build_dicts.sensitive_for("it")
        self.assertTrue(harm("attacco") and harm("esercito") and harm("giudice"))
        harm, identity = build_dicts.sensitive_for("pt")
        self.assertTrue(identity("asiáticas"))

    def test_a_capitalised_word_after_a_name_is_its_surname(self):
        import build_dicts

        casing = {"eichel": ("Eichel", 90, 100, 1), "ist": ("ist", 0, 100, 0), "hälfte": ("Hälfte", 49, 100, 0)}
        self.assertTrue(build_dicts.capitalised(casing, "eichel", build_dicts.SURNAME_SHARE))
        self.assertFalse(build_dicts.capitalised(casing, "ist", build_dicts.SURNAME_SHARE))
        self.assertFalse(build_dicts.capitalised(casing, "hälfte", build_dicts.SURNAME_SHARE))
        self.assertFalse(build_dicts.capitalised(casing, "unknown", build_dicts.SURNAME_SHARE))


if __name__ == "__main__":
    unittest.main()
