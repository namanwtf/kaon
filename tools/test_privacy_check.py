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


NS = "http://schemas.android.com/apk/res/android:"


def keyboard_tree(backup="false", initializers=("androidx.profileinstaller.ProfileInstallerInitializer",), extra="", drop=()):
    """The shape of `aapt2 dump xmltree` for the keyboard's release manifest (what the real tool prints)."""
    meta = "".join(f"""              E: meta-data (line=67)
                A: {NS}name(0x01010003)="{i}" (Raw: "{i}")
                A: {NS}value(0x01010024)="androidx.startup" (Raw: "androidx.startup")
""" for i in initializers)
    backup_line = f"        A: {NS}allowBackup(0x01010280)={backup}\n" if backup is not None else ""
    parts = {
        "service": f"""          E: service (line=37)
            A: {NS}name(0x01010003)="io.github.namanwtf.kaon.ime.KaonInputMethodService" (Raw: "x")
            A: {NS}exported(0x01010010)=true
              E: intent-filter (line=42)
                  E: action (line=43)
                    A: {NS}name(0x01010003)="android.view.InputMethod" (Raw: "x")
              E: meta-data (line=46)
                A: {NS}name(0x01010003)="android.view.im" (Raw: "android.view.im")
""",
        "activity": f"""          E: activity (line=51)
            A: {NS}name(0x01010003)="io.github.namanwtf.kaon.ui.SettingsActivity" (Raw: "x")
""",
        "provider": f"""          E: provider (line=63)
            A: {NS}name(0x01010003)="androidx.startup.InitializationProvider" (Raw: "x")
{meta}""",
        "receiver": f"""          E: receiver (line=85)
            A: {NS}name(0x01010003)="androidx.profileinstaller.ProfileInstallReceiver" (Raw: "x")
""",
    }
    body = "".join(v for k, v in parts.items() if k not in drop)
    return f"""N: android={NS[:-1]} (line=2)
  E: manifest (line=2)
    A: package="io.github.namanwtf.kaon" (Raw: "io.github.namanwtf.kaon")
      E: application (line=28)
        A: {NS}label(0x01010001)=@0x7f090003
{backup_line}{body}{extra}"""


class KeyboardPolicy(unittest.TestCase):
    def problems(self, tree, debug=False):
        comps = pc.parse_components(tree)
        attrs, inits = pc.parse_application(tree)
        return pc.keyboard_problems(comps, debug=debug) + pc.backup_problems(attrs) + pc.initializer_problems(inits)

    def test_the_expected_keyboard_manifest_passes(self):
        self.assertEqual([], self.problems(keyboard_tree()))

    def test_backup_enabled_or_unset_fails(self):
        self.assertTrue(self.problems(keyboard_tree(backup="true")))
        self.assertTrue(self.problems(keyboard_tree(backup=None)))

    def test_an_extra_component_fails(self):
        for kind, name in (("receiver", "x.BootReceiver"), ("service", "x.Sync"), ("provider", "x.P"), ("activity", "x.A")):
            extra = f"""          E: {kind} (line=99)
            A: {NS}name(0x01010003)="{name}" (Raw: "x")
"""
            problems = self.problems(keyboard_tree(extra=extra))
            self.assertEqual(1, len(problems), (kind, problems))
            self.assertIn(name, problems[0])

    def test_a_missing_service_or_settings_activity_fails(self):
        for kind in ("service", "activity"):
            problems = self.problems(keyboard_tree(drop=(kind,)))
            self.assertTrue(any("missing" in p for p in problems), (kind, problems))

    def test_dependency_components_may_be_absent(self):
        # a future AndroidX change may drop the start-up provider or the profile installer's receiver
        for kind in ("provider", "receiver"):
            self.assertEqual([], self.problems(keyboard_tree(drop=(kind,), initializers=())), kind)
        self.assertEqual([], self.problems(keyboard_tree(drop=("provider", "receiver"), initializers=())))

    def test_a_present_dependency_component_is_still_allowed(self):
        self.assertEqual([], self.problems(keyboard_tree()))

    def test_anything_outside_the_allow_list_still_fails_when_dependency_components_are_absent(self):
        extra = f"""          E: receiver (line=99)
            A: {NS}name(0x01010003)="x.BootReceiver" (Raw: "x")
"""
        problems = self.problems(keyboard_tree(drop=("receiver",), extra=extra))
        self.assertEqual(1, len(problems), problems)
        self.assertIn("x.BootReceiver", problems[0])

    def test_emoji_and_process_lifecycle_initializers_fail(self):
        problems = self.problems(keyboard_tree(initializers=(
            "androidx.emoji2.text.EmojiCompatInitializer",
            "androidx.lifecycle.ProcessLifecycleInitializer",
            "androidx.profileinstaller.ProfileInstallerInitializer")))
        self.assertEqual(2, len(problems))
        self.assertTrue(any("Emoji" in p for p in problems))
        self.assertTrue(any("ProcessLifecycle" in p for p in problems))

    def test_the_service_meta_data_is_not_taken_for_an_initializer(self):
        _, inits = pc.parse_application(keyboard_tree())
        self.assertEqual(["androidx.profileinstaller.ProfileInstallerInitializer"], inits)

    def test_debug_activities_are_only_allowed_with_the_debug_flag(self):
        extra = f"""          E: activity (line=99)
            A: {NS}name(0x01010003)="io.github.namanwtf.kaon.testing.EditorTestActivity" (Raw: "x")
"""
        self.assertTrue(self.problems(keyboard_tree(extra=extra)))
        self.assertEqual([], self.problems(keyboard_tree(extra=extra), debug=True))

    def test_voice_addon_backup_is_checked_too(self):
        attrs, _ = pc.parse_application(XMLTREE_VOICE_NO_BACKUP)
        self.assertTrue(pc.backup_problems(attrs))


XMLTREE_VOICE_NO_BACKUP = XMLTREE


if __name__ == "__main__":
    unittest.main()
