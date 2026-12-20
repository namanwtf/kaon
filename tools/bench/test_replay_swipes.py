#!/usr/bin/env python3
"""Tests of replay_swipes.py: the file format of recorded swipes is read and checked (the sample is the line
SwipeRecordsTest in the swipe module's tests writes, so the Kotlin writer and this reader agree)."""

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import replay_swipes as rs  # noqa: E402

SAMPLE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "testdata", "recorded_swipes_sample.jsonl")


class ReplaySwipes(unittest.TestCase):
    def write(self, text):
        fd, path = tempfile.mkstemp(suffix=".jsonl")
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(text)
        self.addCleanup(os.remove, path)
        return path

    def sample_lines(self):
        with open(SAMPLE, encoding="utf-8") as f:
            return f.read().splitlines()

    def test_the_sample_reads(self):
        records = rs.read(SAMPLE)
        self.assertEqual(1, len(records))
        r = records[0]
        self.assertEqual("were", r["word"])
        self.assertEqual(["were", "we're", "wee"], r["offered"])
        self.assertEqual(12, len(r["pts"]))
        self.assertIn("1 swipes", rs.summary(records))
        self.assertIn("languages: en 1", rs.summary(records))

    def test_no_header_fails(self):
        with self.assertRaises(rs.FormatError):
            rs.read(self.write(self.sample_lines()[1] + "\n"))

    def test_another_version_fails(self):
        with self.assertRaises(rs.FormatError):
            rs.read(self.write('{"format":"kaon-swipes","version":2}\n'))

    def test_a_bad_line_fails_with_its_number(self):
        header, line = self.sample_lines()
        obj = json.loads(line)
        for change in (lambda o: o.pop("word"), lambda o: o.update(word=""), lambda o: o.update(pts=[1, 2]),
                       lambda o: o.update(cx=[0.5]), lambda o: o.update(box=[0, 1]), lambda o: o.update(pts=[1, 1, 5, 2, 2, 4])):
            bad = dict(obj)
            change(bad)
            with self.assertRaises(rs.FormatError) as e:
                rs.read(self.write(header + "\n" + line + "\n" + json.dumps(bad) + "\n"))
            self.assertIn("line 3", str(e.exception))

    def test_check_only_does_not_run_the_bench(self):
        self.assertEqual(0, rs.main([SAMPLE, "--check-only"]))
        self.assertEqual(2, rs.main([self.write("nothing\n"), "--check-only"]))


if __name__ == "__main__":
    unittest.main()
