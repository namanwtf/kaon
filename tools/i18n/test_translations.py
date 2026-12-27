#!/usr/bin/env python3
"""Tests of tools/i18n/translations.py: the checks a translation must pass (placeholders, line breaks, markup, plurals,
Android's escapes) and the packs it makes (the same bytes from the same sources, a text Kotlin reads back as it was)."""
import gzip
import os
import shutil
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import translations as t  # noqa: E402

ENGLISH = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="ui_hello">Hello</string>
    <string name="ui_count">%1$s of %2$d words</string>
    <string name="ui_lines">One\\nTwo</string>
    <string name="ui_quote">Kaon\\'s \\"word\\"</string>
    <string name="ui_kw_x">word, other word</string>
    <string name="ui_fixed" translatable="false">Kaon</string>
    <plurals name="ui_n">
        <item quantity="one">%d word</item>
        <item quantity="other">%d words</item>
    </plurals>
</resources>
"""


class Tree:
    """A repository of its own: English texts, an offline edition, and the translations given."""

    def __init__(self, files):
        self.root = tempfile.mkdtemp()
        self.saved = {k: getattr(t, k) for k in ("ENGLISH", "ENGLISH_OFFLINE", "SOURCES", "PACKS", "CATALOG", "LOCALES", "ROOT")}
        t.ROOT = self.root
        t.ENGLISH = os.path.join(self.root, "en")
        t.ENGLISH_OFFLINE = os.path.join(self.root, "en-offline")
        t.SOURCES = os.path.join(self.root, "ui")
        t.PACKS = os.path.join(self.root, "packs")
        t.CATALOG = os.path.join(self.root, "uipacks.tsv")
        t.LOCALES = os.path.join(self.root, "locales_config.xml")
        self.write("en/strings.xml", ENGLISH)
        self.write("en-offline/strings_offline_edition.xml",
                   '<resources><string name="ui_hello">Hello, offline</string></resources>')
        for path, text in files.items():
            self.write(path, text)

    def write(self, path, text):
        full = os.path.join(self.root, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as f:
            f.write(text)

    def close(self):
        for k, v in self.saved.items():
            setattr(t, k, v)
        shutil.rmtree(self.root)


def res(*items):
    return '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + "\n".join(items) + "\n</resources>\n"


class LintTest(unittest.TestCase):
    def lint(self, lang, text, offline=None):
        files = {"ui/%s/strings.xml" % lang: text}
        if offline:
            files["ui/%s/offline/strings_offline_edition.xml" % lang] = offline
        tree = Tree(files)
        try:
            return t.lint_language(lang)
        finally:
            tree.close()

    def test_a_good_translation_makes_its_table(self):
        problems, table = self.lint("es", res(
            '<string name="ui_hello">Hola</string>',
            '<string name="ui_count">%2$d palabras de %1$s</string>',
            '<string name="ui_lines">Uno\\nDos</string>',
            '<string name="ui_quote">La \\"palabra\\" de Kaon</string>',
            '<plurals name="ui_n"><item quantity="one">%d palabra</item><item quantity="many">%d de palabras</item>'
            '<item quantity="other">%d palabras</item></plurals>'))
        self.assertEqual([], problems)
        self.assertEqual("Hola", table["ui_hello"])
        self.assertEqual("%2$d palabras de %1$s", table["ui_count"], "numbered placeholders may move")
        self.assertEqual("Uno\nDos", table["ui_lines"])
        self.assertEqual('La "palabra" de Kaon', table["ui_quote"])
        self.assertEqual("%d palabra", table["ui_n#one"])
        self.assertEqual("", table["offline:ui_hello"], "an offline text not translated is English (empty)")

    def test_a_lost_or_changed_placeholder_fails(self):
        for text in ("%1$s palabras", "%1$s de %2$s palabras", "%1$s de %2$d de %3$d", "%s de %d palabras", "100%% palabras"):
            problems, table = self.lint("es", res('<string name="ui_count">%s</string>' % text))
            self.assertIsNone(table, text)
            self.assertTrue(any("placeholders" in p for p in problems), problems)

    def test_a_lost_line_break_fails(self):
        problems, _ = self.lint("es", res('<string name="ui_lines">Uno Dos</string>'))
        self.assertTrue(any("line breaks" in p for p in problems), problems)

    def test_markup_fails(self):
        problems, _ = self.lint("es", res('<string name="ui_hello"><b>Hola</b></string>'))
        self.assertTrue(any("markup" in p for p in problems), problems)
        problems, _ = self.lint("es", res('<string name="ui_hello">&lt;b&gt;Hola</string>'))
        self.assertTrue(any("'<'" in p for p in problems), problems)

    def test_an_apostrophe_must_be_escaped(self):
        problems, _ = self.lint("fr", res("<string name=\"ui_hello\">Aujourd'hui</string>"))
        self.assertTrue(any("apostrophe" in p for p in problems), problems)
        problems, table = self.lint("fr", res("<string name=\"ui_hello\">Aujourd\\'hui</string>"))
        self.assertEqual([], problems)
        self.assertEqual("Aujourd'hui", table["ui_hello"])

    def test_unknown_untranslatable_empty_and_keyword_problems(self):
        problems, _ = self.lint("es", res('<string name="ui_nope">x</string>', '<string name="ui_fixed">Kaon</string>',
                                          '<string name="ui_hello"></string>', '<string name="ui_kw_x">palabra,, otra</string>'))
        text = "\n".join(problems)
        self.assertIn("ui_nope is not a text", text)
        self.assertIn('ui_fixed is translatable="false"', text)
        self.assertIn("ui_hello is empty", text)
        self.assertIn("empty search keyword", text)

    def test_plural_forms_follow_the_language(self):
        # Japanese has only 'other'
        problems, _ = self.lint("ja", res('<plurals name="ui_n"><item quantity="one">%d 語</item><item quantity="other">%d 語</item></plurals>'))
        self.assertTrue(any("does not have" in p for p in problems), problems)
        # Russian needs 'other' and may have one, few, many; its 'one' is also 21: it keeps %d
        problems, _ = self.lint("ru", res('<plurals name="ui_n"><item quantity="one">одно слово</item><item quantity="other">%d слов</item></plurals>'))
        self.assertTrue(any("placeholders" in p for p in problems), problems)
        # German's 'one' is 1 alone: it may say the number in words
        problems, table = self.lint("de", res('<plurals name="ui_n"><item quantity="one">ein Wort</item><item quantity="other">%d Wörter</item></plurals>'))
        self.assertEqual([], problems)
        self.assertEqual("ein Wort", table["ui_n#one"])
        # Arabic has all six; 'other' is required
        problems, _ = self.lint("ar", res('<plurals name="ui_n"><item quantity="few">%d كلمات</item></plurals>'))
        self.assertTrue(any("no 'other'" in p for p in problems), problems)

    def test_offline_words_are_their_own_keys(self):
        problems, table = self.lint("es", res('<string name="ui_hello">Hola</string>'),
                                    offline=res('<string name="ui_hello">Hola, sin conexión</string>'))
        self.assertEqual([], problems)
        self.assertEqual("Hola", table["ui_hello"])
        self.assertEqual("Hola, sin conexión", table["offline:ui_hello"])

    def test_a_file_english_does_not_have_fails(self):
        tree = Tree({"ui/es/strings_nope.xml": res('<string name="ui_hello">Hola</string>')})
        try:
            problems, _ = t.lint_language("es")
        finally:
            tree.close()
        self.assertTrue(any("no such file" in p for p in problems), problems)


class PackTest(unittest.TestCase):
    def test_the_same_sources_make_the_same_bytes_and_the_catalog_pins_them(self):
        tree = Tree({"ui/es/strings.xml": res('<string name="ui_hello">Hola\\tamigo \\\\ fin</string>')})
        try:
            self.assertEqual(0, t.cmd_write(None))
            first = open(os.path.join(t.PACKS, "es.kui.gz"), "rb").read()
            self.assertEqual(0, t.cmd_write(None))
            self.assertEqual(first, open(os.path.join(t.PACKS, "es.kui.gz"), "rb").read())
            self.assertEqual(0, t.cmd_check())
            raw = gzip.decompress(first).decode("utf-8")
            self.assertTrue(raw.startswith("kaon-ui\t1\tes\n"))
            self.assertIn("ui_hello\tHola\\tamigo \\\\ fin\n", raw)
            rows = t.parse_catalog(open(t.CATALOG, encoding="utf-8").read())
            self.assertEqual([["es", "es", "strings", "es.kui.gz", t.sha256(first), str(len(first)),
                               t.sha256(raw.encode("utf-8")), str(len(raw.encode("utf-8"))), "tools/i18n/packs/es.kui.gz"]], rows)
            self.assertIn('<locale android:name="es" />', open(t.LOCALES, encoding="utf-8").read())
            # a changed translation and an unchanged pack: check fails
            tree.write("ui/es/strings.xml", res('<string name="ui_hello">Buenas</string>'))
            self.assertEqual(1, t.cmd_check())
        finally:
            tree.close()


class RepositoryTest(unittest.TestCase):
    def test_the_unescaping_matches_androids_for_kaons_own_texts(self):
        en_s, en_p, _, _, _ = t.english()
        self.assertGreater(len(en_s), 1000)
        self.assertEqual("Phone's language (%1$s)", en_s["ui_applang_phone"])

    def test_every_language_has_its_plural_rules_and_tag(self):
        for lang, tag in t.LANGUAGES:
            self.assertIn("other", t.plural_forms(lang))
            self.assertTrue(tag.split("-")[0] == lang, tag)


if __name__ == "__main__":
    unittest.main()
