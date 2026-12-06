#!/usr/bin/env python3
"""Checks tools/ci/crash_patterns.py against realistic logcat lines (tools/ci/samples). Run: python3 -I tools/test_crash_patterns.py"""
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent / "ci"))
from crash_patterns import find_crashes  # noqa: E402

SAMPLES = pathlib.Path(__file__).resolve().parent / "ci" / "samples"
PKG = "io.github.namanwtf.kaon.qa"


def sample(name):
    return (SAMPLES / name).read_text()


class CrashPatterns(unittest.TestCase):
    def test_java_crash(self):
        found = find_crashes(sample("java_crash.txt"), PKG)
        self.assertTrue(any("FATAL EXCEPTION" in f for f in found), found)

    def test_native_crash_in_every_form_the_log_shows_it(self):
        found = find_crashes(sample("native_crash.txt"), PKG)
        self.assertTrue(any("Fatal signal 4" in f for f in found), found)
        self.assertTrue(any(">>> io.github.namanwtf.kaon.qa <<<" in f for f in found), found)
        self.assertTrue(any("has died" in f for f in found), found)

    def test_fatal_signal_alone_is_enough_it_names_the_process_by_a_shortened_name(self):
        self.assertEqual(1, len(find_crashes(sample("native_signal_only.txt"), PKG)))

    def test_another_process_fatal_signal_is_not_ours(self):
        other = "12-06 06:15:08.000  4100  4150 F libc    : Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 4150 (RenderThread), pid 4100 (ogle.android.gms)\n"
        self.assertEqual([], find_crashes(other, PKG))
        # ... and the same line for our process is
        self.assertEqual(1, len(find_crashes(other.replace("ogle.android.gms", "amanwtf.kaon.qa"), PKG)))

    def test_events_log(self):
        self.assertEqual(1, len(find_crashes(sample("events_crash.txt"), PKG)))
        self.assertEqual(1, len(find_crashes(sample("events_died.txt"), PKG)))

    def test_anr(self):
        self.assertEqual(1, len(find_crashes(sample("anr.txt"), PKG)))

    def test_a_clean_run_and_other_apps_are_not_crashes(self):
        # including another package that merely starts with ours, and another app's FATAL EXCEPTION
        self.assertEqual([], find_crashes(sample("clean_run.txt"), PKG))

    def test_the_debug_package_is_found_by_its_own_name_only(self):
        self.assertEqual([], find_crashes(sample("java_crash.txt"), "io.github.namanwtf.kaon.debug"))
        self.assertTrue(find_crashes(sample("java_crash.txt").replace(".kaon.qa", ".kaon.debug"), "io.github.namanwtf.kaon.debug"))

    def test_empty_log(self):
        self.assertEqual([], find_crashes("", PKG))


if __name__ == "__main__":
    unittest.main()
