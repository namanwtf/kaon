#!/usr/bin/env python3
"""Tests for the permission policy in privacy_check.py. Run: python3 -I tools/test_privacy_check.py"""
import importlib.util
import os
import unittest

_spec = importlib.util.spec_from_file_location(
    "privacy_check", os.path.join(os.path.dirname(os.path.abspath(__file__)), "privacy_check.py"))
pc = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(pc)

REC = "android.permission.RECORD_AUDIO"
NET = "android.permission.INTERNET"
VIB = "android.permission.VIBRATE"


class PermissionPolicy(unittest.TestCase):
    def test_keyboard_may_vibrate(self):
        self.assertEqual([], pc.permission_problems({VIB}))

    def test_keyboard_must_not_record(self):
        self.assertTrue(pc.permission_problems({REC}))

    def test_voice_addon_may_record(self):
        self.assertEqual([], pc.permission_problems({REC}, voice=True))

    def test_voice_addon_may_declare_nothing_else(self):
        self.assertTrue(pc.permission_problems({REC, VIB}, voice=True))

    def test_internet_rejected_for_keyboard_and_addon(self):
        self.assertTrue(pc.permission_problems({NET}))
        self.assertTrue(pc.permission_problems({NET, REC}, voice=True))

    def test_internet_cannot_be_allowed_by_flag(self):
        self.assertTrue(pc.permission_problems({NET}, extra=[NET]))
        self.assertTrue(pc.permission_problems({NET}, voice=True, extra=[NET]))

    def test_allow_flag_cannot_grant_recording_to_the_keyboard(self):
        self.assertTrue(pc.permission_problems({REC}, extra=[REC]))
        self.assertTrue(pc.permission_problems({REC, VIB}, extra=[REC]))

    def test_allow_flag_still_works_for_other_permissions(self):
        self.assertEqual([], pc.permission_problems({VIB, "android.permission.CAMERA"}, extra=["android.permission.CAMERA"]))

    def test_network_state_rejected(self):
        self.assertTrue(pc.permission_problems({"android.permission.ACCESS_NETWORK_STATE"}))

    def test_androidx_dynamic_receiver_permission_is_ignored(self):
        p = "io.github.namanwtf.kaon.voice.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        self.assertEqual([], pc.permission_problems({p, REC}, voice=True))


XMLTREE = """N: android=http://schemas.android.com/apk/res/android (line=2)
  E: manifest (line=2)
    A: package="io.github.namanwtf.kaon.voice" (Raw: "io.github.namanwtf.kaon.voice")
      E: application (line=25)
        A: http://schemas.android.com/apk/res/android:label(0x01010001)=@0x7f040001
          E: service (line=39)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="io.github.namanwtf.kaon.voice.service.VoiceService" (Raw: "io.github.namanwtf.kaon.voice.service.VoiceService")
            A: http://schemas.android.com/apk/res/android:exported(0x01010010)=true
          E: activity (line=43)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="io.github.namanwtf.kaon.voice.ui.OnboardingActivity" (Raw: "io.github.namanwtf.kaon.voice.ui.OnboardingActivity")
              E: intent-filter (line=46)
                  E: action (line=47)
                    A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.intent.action.MAIN" (Raw: "android.intent.action.MAIN")
"""


class ComponentPolicy(unittest.TestCase):
    def test_parses_components_and_ignores_intent_filter_children(self):
        comps = pc.parse_components(XMLTREE)
        self.assertEqual(["service", "activity"], [c[0] for c in comps])
        self.assertEqual("io.github.namanwtf.kaon.voice.service.VoiceService", comps[0][1])
        self.assertEqual("io.github.namanwtf.kaon.voice.ui.OnboardingActivity", comps[1][1])

    def test_the_addons_own_components_are_fine(self):
        self.assertEqual([], pc.component_problems(pc.parse_components(XMLTREE)))

    def test_boot_receiver_is_rejected(self):
        extra = XMLTREE + """          E: receiver (line=60)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="x.BootReceiver" (Raw: "x.BootReceiver")
"""
        problems = pc.component_problems(pc.parse_components(extra))
        self.assertEqual(1, len(problems))
        self.assertIn("receiver", problems[0])

    def test_extra_service_and_provider_are_rejected(self):
        extra = XMLTREE + """          E: service (line=60)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="x.Other" (Raw: "x.Other")
          E: provider (line=64)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="x.P" (Raw: "x.P")
"""
        self.assertEqual(2, len(pc.component_problems(pc.parse_components(extra))))

    def test_foreground_service_type_is_rejected(self):
        tree = XMLTREE.replace(
            "A: http://schemas.android.com/apk/res/android:exported(0x01010010)=true",
            "A: http://schemas.android.com/apk/res/android:foregroundServiceType(0x01010599)=128")
        problems = pc.component_problems(pc.parse_components(tree))
        self.assertEqual(1, len(problems))
        self.assertIn("foreground", problems[0])


if __name__ == "__main__":
    unittest.main()
