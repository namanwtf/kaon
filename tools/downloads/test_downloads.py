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
