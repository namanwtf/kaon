#!/usr/bin/env python3
"""Tests of downloads.py without the network: catalogs, manifests and the files the publish workflow hands on."""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import downloads  # noqa: E402

A = "a" * 64
B = "b" * 64
class CatalogTest(unittest.TestCase):
    def test_release_line_and_pins(self):
        text = "release\ttranslate-engine-2\narm64-v8a\tlib-arm64.so\t%s\t10\nx86_64\tlib-x86_64.so\t%s\t12\n" % (A, B)
        tag, pins = downloads.read_catalog("engine", text)
        self.assertEqual("translate-engine-2", tag)
        self.assertEqual([("lib-arm64.so", A, 10), ("lib-x86_64.so", B, 12)], pins)

    def test_exactly_one_release_line_of_its_kind(self):
        for text in ("arm64-v8a\tlib.so\t%s\t10\n" % A,
                     "release\ttranslate-engine-1\nrelease\ttranslate-engine-2\n",
                     "release\tlanguage-packs-1\n",
                     "release\ttranslate-engine-0\n"):
            with self.assertRaises(SystemExit, msg=text):
                downloads.read_catalog("engine", text)

    def test_a_file_pinned_twice_differently_fails(self):
        text = "release\ttranslate-engine-1\na\tlib.so\t%s\t10\nb\tlib.so\t%s\t10\n" % (A, B)
        with self.assertRaises(SystemExit):
            downloads.read_catalog("engine", text)

    def test_the_real_catalogs_parse(self):
        for kind in downloads.KINDS:
            tag, pins = downloads.read_catalog(kind)
            self.assertTrue(tag.startswith(downloads.KINDS[kind][1] + "-"))
            self.assertTrue(pins)

    def test_onnx_runtime_pins_a_library_of_each_abi_the_apk_has(self):
        tag, pins = downloads.read_catalog("onnxruntime")
        self.assertEqual("onnxruntime-1", tag)
        self.assertEqual(["libonnxruntime-%s.so" % a for a in ("arm64-v8a", "armeabi-v7a", "x86_64")], sorted(p[0] for p in pins))
        # a release of the build, never one the release notes call "not available yet" to users
        self.assertEqual(("onnxruntime",), downloads.BUILD_KINDS)


class ManifestTest(unittest.TestCase):
    def test_same_pins_pass(self):
        pins = [("x.bin", A, 3), ("y.bin", B, 4)]
        self.assertIsNone(downloads.compare("packs", "language-packs-1", pins, downloads.manifest_text("language-packs-1", pins)))

    def test_a_changed_pin_with_the_same_tag_fails(self):
        old = downloads.manifest_text("language-packs-1", [("x.bin", A, 3), ("y.bin", B, 4)])
        problem = downloads.compare("packs", "language-packs-1", [("x.bin", B, 3), ("y.bin", B, 4)], old)
        self.assertIn("x.bin", problem)
        self.assertNotIn("y.bin", problem)

    def test_an_added_file_with_the_same_tag_fails(self):
        old = downloads.manifest_text("language-packs-1", [("x.bin", A, 3)])
        self.assertIn("z.bin", downloads.compare("packs", "language-packs-1", [("x.bin", A, 3), ("z.bin", B, 1)], old))

    def test_the_committed_manifests_match(self):
        for kind in downloads.KINDS:
            tag, pins = downloads.read_catalog(kind)
            with open(downloads.manifest_path(tag), encoding="utf-8") as f:
                self.assertIsNone(downloads.compare(kind, tag, pins, f.read()), kind)


class ModelFallbackTest(unittest.TestCase):
    """The translation models' `fallback` lines name a direction: every file of it may come from translate-models-1 while the
    catalog's release is not published, each exactly a file of that release's manifest."""

    def test_the_eleven_first_languages_fall_back_and_no_new_one(self):
        tag, pins, fallbacks = downloads.read_catalog_fallbacks("models")
        self.assertEqual("translate-models-2", tag)
        self.assertEqual([], downloads.check_fallbacks("models", tag, pins, fallbacks))
        with open(downloads.manifest_path("translate-models-1"), encoding="utf-8") as f:
            first = set(downloads.read_manifest(f.read()))
        self.assertEqual(first, {f[1:] for f in fallbacks}, "every file of the first release, and only those")

    def test_a_direction_without_files_or_a_malformed_line_fails(self):
        path = downloads.KINDS["models"][0]
        with open(os.path.join(downloads.ROOT, path), encoding="utf-8") as f:
            text = f.read()
        with self.assertRaises(SystemExit):
            downloads.read_catalog_fallbacks("models", text + "fallback\ttranslate-models-1\ten-xx\n")
        with self.assertRaises(SystemExit):
            downloads.read_catalog_fallbacks("models", text + "fallback\tlanguage-packs-1\ten-hi\n")
        # a new model named as coming from the first release: its files are not in that manifest
        tag, pins, fallbacks = downloads.read_catalog_fallbacks("models", text + "fallback\ttranslate-models-1\ten-ja\n")
        self.assertTrue(downloads.check_fallbacks("models", tag, pins, fallbacks))


class FallbackTest(unittest.TestCase):
    """The language packs' `fallback` lines: files the app may fetch from language-packs-1 while its own release is not
    published, each exactly (name, SHA-256, bytes) a file of that release's manifest and pinned so in the catalog."""

    LP1 = [l.split("\t") for l in open(downloads.manifest_path("language-packs-1"), encoding="utf-8").read().splitlines()
           if l and not l.startswith("#")]

    def test_the_real_fallbacks_are_files_of_the_first_release(self):
        tag, pins, fallbacks = downloads.read_catalog_fallbacks("packs")
        self.assertNotEqual("language-packs-1", tag)
        self.assertTrue(fallbacks)
        self.assertEqual([], downloads.check_fallbacks("packs", tag, pins, fallbacks))
        names = {f[1] for f in fallbacks}
        self.assertFalse(any(n.endswith(".kdp.gz") for n in names), "a next-word table is new: never from the first release")
        self.assertNotIn("ml.tsv.gz", names)
        self.assertNotIn("pa.rules.gz", names)
        self.assertEqual({l[0] for l in self.LP1}, names, "every file of the first release that kept its pin")

    def test_a_pin_other_than_the_manifest_fails(self):
        name, sha, size = self.LP1[0][0], self.LP1[0][1], int(self.LP1[0][2])
        pins = [(name, B, size)]
        problems = downloads.check_fallbacks("packs", "language-packs-2", pins, [("language-packs-1", name, B, size)])
        self.assertTrue(any("manifest" in p for p in problems), problems)
        problems = downloads.check_fallbacks("packs", "language-packs-2", [(name, sha, size)], [("language-packs-1", name, sha, size + 1)])
        self.assertTrue(problems)

    def test_a_fallback_to_its_own_release_or_one_without_manifest_fails(self):
        self.assertTrue(downloads.check_fallbacks("packs", "language-packs-2", [], [("language-packs-2", "x.gz", A, 1)]))
        self.assertTrue(downloads.check_fallbacks("packs", "language-packs-2", [], [("language-packs-9", "x.gz", A, 1)]))

    def test_a_fallback_to_a_later_release_fails(self):
        name, sha, size = self.LP1[0][0], self.LP1[0][1], int(self.LP1[0][2])
        pins = [(name, sha, size)]
        self.assertEqual([], downloads.check_fallbacks("packs", "language-packs-2", pins, [("language-packs-1", name, sha, size)]))
        # the catalog moved back to the first release while naming the second as its fallback: refused, manifest or not
        problems = downloads.check_fallbacks("packs", "language-packs-1", pins, [("language-packs-2", name, sha, size)])
        self.assertTrue(any("not earlier" in p for p in problems), problems)
        problems = downloads.check_fallbacks("packs", "language-packs-2", pins, [("language-packs-10", name, sha, size)])
        self.assertTrue(any("not earlier" in p for p in problems), problems)
        self.assertTrue(downloads.earlier_release("language-packs-9", "language-packs-10"), "by number, not by text")
        self.assertFalse(downloads.earlier_release("translate-models-1", "language-packs-2"))

    def test_a_file_named_twice_fails(self):
        name, sha, size = self.LP1[0][0], self.LP1[0][1], int(self.LP1[0][2])
        pins = [(name, sha, size)]
        twice = [("language-packs-1", name, sha, size)] * 2
        problems = downloads.check_fallbacks("packs", "language-packs-2", pins, twice)
        self.assertTrue(any("named twice" in p for p in problems), problems)

    def test_malformed_fallback_lines_fail(self):
        for line in ("fallback\tlanguage-packs-1\tx.gz\t%s" % A, "fallback\ttranslate-models-1\tx.gz\t%s\t1" % A,
                     "fallback\tlanguage-packs-1\tx.gz\tnope\t1"):
            with self.assertRaises(SystemExit, msg=line):
                downloads.read_catalog_fallbacks("packs", "release\tlanguage-packs-2\n" + line + "\n")


class OlderEngineTest(unittest.TestCase):
    """The engine of 0.1.37 (translate-engine-1) stays accepted on a phone: engine.tsv names it on `older` lines."""

    def test_the_real_older_engines_are_the_files_of_translate_engine_1(self):
        tag, pins = downloads.read_catalog("engine")
        older = downloads.read_older_engines()
        self.assertEqual({"translate-engine-1"}, {o[0] for o in older})
        self.assertEqual({"libkaontranslate-arm64-v8a.so", "libkaontranslate-x86_64.so"}, {o[1] for o in older})
        self.assertEqual([], downloads.check_older(tag, pins, older))

    def test_older_lines_are_not_pins(self):
        text = "release\ttranslate-engine-2\narm64-v8a\tlibkaontranslate-arm64-v8a.so\t%s\t10\n" \
               "older\ttranslate-engine-1\tarm64-v8a\tlibkaontranslate-arm64-v8a.so\t%s\t9\n" % (A, B)
        self.assertEqual([("libkaontranslate-arm64-v8a.so", A, 10)], downloads.read_catalog("engine", text)[1])
        self.assertEqual([("translate-engine-1", "libkaontranslate-arm64-v8a.so", B, 9)], downloads.read_older_engines(text))

    def test_an_older_engine_not_in_its_manifest_or_not_earlier_fails(self):
        tag, pins = downloads.read_catalog("engine")
        self.assertTrue(downloads.check_older(tag, pins, [("translate-engine-1", "libkaontranslate-arm64-v8a.so", A, 7884792)]))
        self.assertTrue(downloads.check_older(tag, pins, [(tag, "libkaontranslate-arm64-v8a.so", A, 1)]))
        with self.assertRaises(SystemExit):
            downloads.read_older_engines("older\ttranslate-engine-1\tarm64-v8a\tother.so\t%s\t9\n" % A)


class OlderFileTest(unittest.TestCase):
    """The files of the published releases whose pin changed since (language-packs-3's zh.kconv.gz, prediction-packs-1's four
    models) stay accepted on a phone: their catalogs name them on `older` lines (docs/UPDATES.md)."""

    def test_the_real_older_files_are_those_of_the_last_published_releases(self):
        for kind, earlier, names in (("packs", "language-packs-3", {"zh.kconv.gz"}),
                                     ("prediction", "prediction-packs-1", {"en.kdlm.gz", "de.kdlm.gz", "fr.kdlm.gz", "pt.kdlm.gz"})):
            tag, pins = downloads.read_catalog(kind)
            older = downloads.read_older_files(kind)
            self.assertEqual({earlier}, {o[0] for o in older})
            self.assertEqual(names, {o[1] for o in older})
            self.assertEqual([], downloads.check_older(tag, pins, older, kind))
        for kind in ("emoji", "ui", "voice"):
            self.assertEqual([], downloads.read_older_files(kind) if kind in downloads.OLDER_FILE_KINDS else [])

    def test_older_lines_are_not_pins(self):
        text = "release\tprediction-packs-2\nen\ten\tprediction\ten.kdlm.gz\t%s\t10\t%s\t20\ttools/dicts/predpacks/en.kdlm.gz\n" \
               "older\tprediction-packs-1\ten.kdlm.gz\t%s\t9\t19\n" % (A, A, B)
        self.assertEqual([("en.kdlm.gz", A, 10)], downloads.read_catalog("prediction", text)[1])
        self.assertEqual([("prediction-packs-1", "en.kdlm.gz", B, 9)], downloads.read_older_files("prediction", text))

    def test_an_older_file_not_exactly_of_an_earlier_manifest_fails(self):
        tag, pins = downloads.read_catalog("prediction")
        good = [o for o in downloads.read_older_files("prediction") if o[1] == "en.kdlm.gz"]
        self.assertEqual([], downloads.check_older(tag, pins, good, "prediction"))
        o = good[0]
        self.assertTrue(downloads.check_older(tag, pins, [(o[0], o[1], A, o[3])], "prediction"))  # another SHA-256
        self.assertTrue(downloads.check_older(tag, pins, [(tag, o[1], o[2], o[3])], "prediction"))  # its own release
        self.assertTrue(downloads.check_older(tag, pins, [("prediction-packs-9", o[1], o[2], o[3])], "prediction"))  # later
        self.assertTrue(downloads.check_older(tag, pins, [(o[0], "xx.kdlm.gz", o[2], o[3])], "prediction"))  # not pinned
        self.assertTrue(downloads.check_older(tag, pins, good + good, "prediction"))  # named twice
        current = [p for p in pins if p[0] == "es.kdlm.gz"][0]
        self.assertTrue(downloads.check_older(tag, pins, [(o[0], "es.kdlm.gz", current[1], current[2])], "prediction"))

    def test_malformed_older_lines_fail(self):
        for line in ("older\tprediction-packs-1\ten.kdlm.gz\t%s\t9\n" % A,  # no unpacked size
                     "older\tlanguage-packs-1\ten.kdlm.gz\t%s\t9\t19\n" % A,  # another catalog's release
                     "older\tprediction-packs-1\ten.kdlm.gz\tnot-a-pin\t9\t19\n"):
            with self.assertRaises(SystemExit):
                downloads.read_older_files("prediction", line)
        with self.assertRaises(SystemExit):
            downloads.read_older_files("voice", "older\tvoice-models-1\ta.bin\t%s\t9\t19\n" % A)


class VerifyTest(unittest.TestCase):
    """The check both publish jobs run on the prepared files: every pin exactly, the release's extras, nothing else."""

    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.files = {"lib.so": b"engine", "NOTICE-engine.txt": b"notice", "notes.md": b"notes"}
        for name, data in self.files.items():
            with open(os.path.join(self.dir.name, name), "wb") as f:
                f.write(data)
        sha = downloads.sha256_file(os.path.join(self.dir.name, "lib.so"))
        self.real = downloads.read_catalog
        downloads.read_catalog = lambda kind, text=None: ("translate-engine-1", [("lib.so", sha, 6)])

    def tearDown(self):
        downloads.read_catalog = self.real
        self.dir.cleanup()

    def write(self, name, data):
        with open(os.path.join(self.dir.name, name), "wb") as f:
            f.write(data)

    def test_exact_files_pass(self):
        downloads.cmd_verify("engine", self.dir.name)

    def test_another_file_fails(self):
        self.write("lib.so", b"enginf")
        with self.assertRaises(SystemExit):
            downloads.cmd_verify("engine", self.dir.name)

    def test_an_extra_file_fails(self):
        self.write("payload.sh", b"x")
        with self.assertRaises(SystemExit):
            downloads.cmd_verify("engine", self.dir.name)

    def test_a_missing_notice_fails(self):
        os.remove(os.path.join(self.dir.name, "NOTICE-engine.txt"))
        with self.assertRaises(SystemExit):
            downloads.cmd_verify("engine", self.dir.name)


if __name__ == "__main__":
    unittest.main()
