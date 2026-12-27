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
INSTALL = "android.permission.REQUEST_INSTALL_PACKAGES"
VIB = "android.permission.VIBRATE"


class PermissionPolicy(unittest.TestCase):
    def test_keyboard_may_vibrate(self):
        self.assertEqual([], pc.permission_problems({VIB}))

    def test_keyboard_may_record_for_its_built_in_voice_typing(self):
        # changed on purpose: the owner's decision of 2026-12-06 (docs/DECISIONS.md) put voice typing into the keyboard
        self.assertEqual([], pc.permission_problems({REC}))
        self.assertEqual([], pc.permission_problems({VIB, REC}))
        self.assertEqual([], pc.permission_problems({VIB, REC, NET, INSTALL}, updater=True))

    def test_keyboard_with_the_microphone_gets_no_other_new_permission(self):
        for p in ("CAMERA", "READ_CONTACTS", "ACCESS_FINE_LOCATION", "POST_NOTIFICATIONS", "READ_EXTERNAL_STORAGE",
                  "MODIFY_AUDIO_SETTINGS", "BLUETOOTH_CONNECT", "REQUEST_DELETE_PACKAGES"):
            self.assertTrue(pc.permission_problems({VIB, REC, NET, INSTALL, "android.permission." + p}, updater=True), p)

    def test_nothing_that_records_or_runs_in_the_background_is_ever_allowed(self):
        for p in ("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE", "FOREGROUND_SERVICE_DATA_SYNC", "SYSTEM_ALERT_WINDOW",
                  "WAKE_LOCK", "RECEIVE_BOOT_COMPLETED"):
            perm = "android.permission." + p
            for kwargs in ({}, {"updater": True}, {"voice": True}):
                base = {VIB, REC, NET, INSTALL} if kwargs.get("updater") else ({REC} if kwargs.get("voice") else {VIB, REC})
                problems = pc.permission_problems(base | {perm}, extra=[perm], **kwargs)
                self.assertTrue(problems, (p, kwargs))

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
        self.assertTrue(pc.permission_problems({NET, INSTALL, VIB}, extra=[NET, INSTALL]))

    def test_allow_flag_cannot_grant_internet_or_the_installer_permission_to_the_keyboard(self):
        # `--allow android.permission.INTERNET` on a keyboard APK (with or without --updater's other effects) is not a way in
        for perm in (NET, INSTALL):
            self.assertTrue(pc.permission_problems({VIB, perm}, extra=[perm]), perm)
            self.assertTrue(pc.permission_problems({VIB, NET, INSTALL}, extra=[perm]), perm)
            self.assertTrue(pc.permission_problems({REC, perm}, voice=True, extra=[perm]), perm)

    def test_the_keyboard_with_its_update_check_may_have_internet_and_the_installer_permission(self):
        self.assertEqual([], pc.permission_problems({VIB, NET, INSTALL}, updater=True))

    def test_the_update_check_needs_both_permissions_and_the_flag_cannot_hide_a_missing_one(self):
        for perms in ({VIB}, {VIB, NET}, {VIB, INSTALL}):
            self.assertTrue(pc.permission_problems(perms, updater=True), perms)

    def test_nothing_else_is_allowed_with_the_update_check(self):
        self.assertTrue(pc.permission_problems({VIB, NET, INSTALL, "android.permission.WAKE_LOCK"}, updater=True))
        for p in ("ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "CHANGE_NETWORK_STATE", "CHANGE_WIFI_STATE"):
            self.assertTrue(pc.permission_problems({VIB, NET, INSTALL, "android.permission." + p}, updater=True, extra=["android.permission." + p]), p)

    def test_the_voice_addon_never_gets_internet_or_the_installer_permission(self):
        self.assertTrue(pc.permission_problems({REC, NET}, voice=True))
        self.assertTrue(pc.permission_problems({REC, INSTALL}, voice=True))
        self.assertTrue(pc.permission_problems({REC, NET, INSTALL}, voice=True, updater=True))

    def test_without_the_flag_the_keyboard_has_neither(self):
        self.assertTrue(pc.permission_problems({VIB, NET, INSTALL}))
        self.assertTrue(pc.permission_problems({VIB, INSTALL}))

    def test_the_offline_edition_has_neither_network_permission(self):
        self.assertEqual([], pc.permission_problems({VIB, REC}, offline=True))
        for perms in ({VIB, REC, NET}, {VIB, REC, INSTALL}, {VIB, REC, NET, INSTALL}):
            problems = pc.permission_problems(perms, offline=True)
            self.assertTrue(problems, perms)
            self.assertTrue(all("offline edition" in p for p in problems), problems)
        # not even --allow can give it back
        self.assertTrue(pc.permission_problems({VIB, NET}, offline=True, extra=[NET]))

    def test_offline_cannot_be_combined_with_the_update_check_or_the_addon(self):
        self.assertTrue(pc.permission_problems({VIB}, offline=True, updater=True))
        self.assertTrue(pc.permission_problems({REC}, offline=True, voice=True))

    def test_allow_flag_cannot_open_a_way_to_record_in_the_background(self):
        wake = "android.permission.WAKE_LOCK"
        self.assertTrue(pc.permission_problems({REC, wake}, voice=True, extra=[wake]))
        self.assertTrue(pc.permission_problems({VIB, REC, wake}, extra=[wake]))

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

    SWIPE_EXPORT = f"""          E: provider (line=70)
            A: {NS}name(0x01010003)="io.github.namanwtf.kaon.ime.swipe.SwipeExportProvider" (Raw: "x")
            A: {NS}exported(0x01010010)=false
            A: {NS}authorities(0x01010018)="io.github.namanwtf.kaon.swipes" (Raw: "x")
            A: {NS}grantUriPermissions(0x0101001b)=true
              E: meta-data (line=75)
                A: {NS}name(0x01010003)="android.support.FILE_PROVIDER_PATHS" (Raw: "x")
                A: {NS}resource(0x01010025)=@0x7f150004
"""

    def swipe(self, tree):
        return pc.swipe_provider_problems(tree)

    def test_the_swipe_export_provider_passes_the_provider_checks(self):
        problems, refs = self.swipe(keyboard_tree(extra=self.SWIPE_EXPORT))
        self.assertEqual([], problems)
        self.assertEqual(["@0x7f150004"], refs)

    def test_a_look_alike_swipe_export_provider_in_another_package_fails(self):
        for name in ("com.evil.ime.swipe.SwipeExportProvider", "evilio.github.namanwtf.kaon.ime.swipe.SwipeExportProvider",
                     "io.github.namanwtf.kaon.ime.swipe.SwipeExportProvider2"):
            tree = keyboard_tree(extra=self.SWIPE_EXPORT.replace('"io.github.namanwtf.kaon.ime.swipe.SwipeExportProvider"', f'"{name}"'))
            problems = self.problems(tree)
            self.assertTrue(any("unexpected provider" in p and name in p for p in problems), (name, problems))

    def test_a_provider_without_a_name_fails(self):
        line = f'            A: {NS}name(0x01010003)="io.github.namanwtf.kaon.ime.swipe.SwipeExportProvider" (Raw: "x")\n'
        self.assertIn(line, self.SWIPE_EXPORT)
        problems = self.problems(keyboard_tree(extra=self.SWIPE_EXPORT.replace(line, "")))
        self.assertTrue(any("(no name)" in p for p in problems), problems)

    def test_the_swipe_export_authority_must_be_the_application_id_and_swipes(self):
        for other in ("io.github.namanwtf.kaon.files", "com.other.swipes", "io.github.namanwtf.kaon.swipes.x"):
            problems, _ = self.swipe(keyboard_tree(extra=self.SWIPE_EXPORT.replace('"io.github.namanwtf.kaon.swipes"', f'"{other}"')))
            self.assertTrue(any("authority" in p for p in problems), (other, problems))

    def test_the_swipe_export_provider_sets_no_permission_or_process(self):
        for attr, rid in (("readPermission", "0x01010007"), ("writePermission", "0x01010008"), ("permission", "0x01010006"), ("process", "0x01010011")):
            extra = self.SWIPE_EXPORT.replace(f"            A: {NS}grantUriPermissions", f'            A: {NS}{attr}({rid})="x.y" (Raw: "x.y")\n            A: {NS}grantUriPermissions')
            problems, _ = self.swipe(keyboard_tree(extra=extra))
            self.assertTrue(any(attr in p for p in problems), (attr, problems))

    def test_other_meta_data_under_the_swipe_export_provider_fails(self):
        more = self.SWIPE_EXPORT + (f"              E: meta-data (line=78)\n"
                                    f'                A: {NS}name(0x01010003)="something.Else" (Raw: "x")\n'
                                    f'                A: {NS}value(0x01010024)="x" (Raw: "x")\n')
        problems, _ = self.swipe(keyboard_tree(extra=more))
        self.assertTrue(any("exactly one meta-data" in p for p in problems), problems)
        renamed = self.SWIPE_EXPORT.replace('"android.support.FILE_PROVIDER_PATHS"', '"androidx.startup"')
        problems, refs = self.swipe(keyboard_tree(extra=renamed))
        self.assertTrue(problems)
        self.assertEqual([], refs)
        no_resource = self.SWIPE_EXPORT.replace(f"                A: {NS}resource(0x01010025)=@0x7f150004\n", "")
        problems, refs = self.swipe(keyboard_tree(extra=no_resource))
        self.assertTrue(any("names no resource" in p for p in problems), problems)

    STICKERS = f"""          E: provider (line=80)
            A: {NS}name(0x01010003)="io.github.namanwtf.kaon.keyboard.stickers.StickerProvider" (Raw: "x")
            A: {NS}exported(0x01010010)=false
            A: {NS}authorities(0x01010018)="io.github.namanwtf.kaon.stickers" (Raw: "x")
            A: {NS}grantUriPermissions(0x0101001b)=true
              E: meta-data (line=85)
                A: {NS}name(0x01010003)="android.support.FILE_PROVIDER_PATHS" (Raw: "x")
                A: {NS}resource(0x01010025)=@0x7f150005
"""
    STICKER_PATHS = ('E: paths (line=3)\n'
                     '  E: files-path (line=4)\n'
                     '    A: name="pack" (Raw: "pack")\n'
                     '    A: path="stickers/pack/" (Raw: "stickers/pack/")\n'
                     '  E: files-path (line=5)\n'
                     '    A: name="own" (Raw: "own")\n'
                     '    A: path="stickers/own/" (Raw: "stickers/own/")\n')

    def stickers(self, tree):
        return pc.swipe_provider_problems(tree, pc.KEYBOARD_STICKERS, pc.STICKERS_AUTHORITY_SUFFIX, "the sticker provider")

    def test_the_sticker_provider_passes_the_provider_checks(self):
        tree = keyboard_tree(extra=self.SWIPE_EXPORT + self.STICKERS)
        self.assertEqual([], self.problems(tree))
        problems, refs = self.stickers(tree)
        self.assertEqual([], problems)
        self.assertEqual(["@0x7f150005"], refs)
        self.assertEqual([], pc.file_provider_paths_problems(self.STICKER_PATHS, pc.STICKERS_PATHS, "the sticker provider"))

    def test_an_exported_or_ungranting_sticker_provider_fails(self):
        exported = self.STICKERS.replace("exported(0x01010010)=false", "exported(0x01010010)=true")
        self.assertTrue(any("must not be exported" in p for p in self.problems(keyboard_tree(extra=exported))))
        ungranting = self.STICKERS.replace("grantUriPermissions(0x0101001b)=true", "grantUriPermissions(0x0101001b)=false")
        self.assertTrue(any("grantUriPermissions" in p for p in self.problems(keyboard_tree(extra=ungranting))))
        other = self.STICKERS.replace('"io.github.namanwtf.kaon.stickers"', '"io.github.namanwtf.kaon.swipes"')
        problems, _ = self.stickers(keyboard_tree(extra=other))
        self.assertTrue(any("authority" in p for p in problems), problems)

    def test_the_sticker_provider_serves_only_the_two_sticker_folders(self):
        label = "the sticker provider"
        for tree in (
            self.STICKER_PATHS.replace('"stickers/own/"', '"."'),
            self.STICKER_PATHS.replace('"stickers/pack/"', '"stickers/"'),
            self.STICKER_PATHS.replace("files-path", "root-path", 1),
            self.STICKER_PATHS + '  E: files-path (line=6)\n    A: name="learned" (Raw: "x")\n    A: path="learned/" (Raw: "x")\n',
            self.PATHS_OK,
            "",
        ):
            self.assertTrue(pc.file_provider_paths_problems(tree, pc.STICKERS_PATHS, label), tree)
        # and the swipe export provider's file may not be the stickers'
        self.assertTrue(pc.file_provider_paths_problems(self.STICKER_PATHS))

    PATHS_OK = ('E: paths (line=3)\n'
                '  E: cache-path (line=4)\n'
                '    A: name="swipes" (Raw: "swipes")\n'
                '    A: path="swipe-export/" (Raw: "swipe-export/")\n')
    PATHS_RESOURCES = ('resource 0x7f150004 xml/swipe_export_paths\n'
                       '      () (file) res/Xy.xml type=XML\n')

    def test_the_shipped_paths_file_passes(self):
        self.assertEqual([], pc.file_provider_paths_problems(self.PATHS_OK))
        read = lambda p: self.PATHS_OK if p == "res/Xy.xml" else None
        self.assertEqual([], pc.swipe_paths_problems(self.PATHS_RESOURCES, ["@0x7f150004"], read))

    def test_a_broad_or_extra_path_fails(self):
        files_all = '  E: files-path (line=5)\n    A: name="all" (Raw: "all")\n    A: path="." (Raw: ".")\n'
        second = '  E: cache-path (line=5)\n    A: name="more" (Raw: "more")\n    A: path="swipe-export/" (Raw: "swipe-export/")\n'
        broad = (
            self.PATHS_OK.replace("cache-path", "root-path"),
            self.PATHS_OK.replace("cache-path", "files-path").replace('"swipe-export/"', '"."'),
            self.PATHS_OK.replace('"swipe-export/"', '"."'),
            self.PATHS_OK.replace('"swipe-export/"', '"/"'),
            self.PATHS_OK.replace("cache-path", "external-cache-path"),
            self.PATHS_OK + files_all,
            self.PATHS_OK + second,
            "E: paths (line=3)\n",
            "",
        )
        for tree in broad:
            self.assertTrue(pc.file_provider_paths_problems(tree), tree)

    def test_a_namespaced_path_fails(self):
        ns = self.PATHS_OK.replace('    A: path="swipe-export/"', f'    A: {NS}path(0x01010000)="swipe-export/"')
        self.assertNotEqual(ns, self.PATHS_OK)
        self.assertTrue(pc.file_provider_paths_problems(ns))
        both = self.PATHS_OK + f'    A: {NS}path(0x01010000)="." (Raw: ".")\n'
        self.assertTrue(pc.file_provider_paths_problems(both))

    def test_every_configuration_of_the_paths_file_is_checked(self):
        dump = ('resource 0x7f150004 xml/swipe_export_paths\n'
                '      () (file) res/Xy.xml type=XML\n'
                '      v24 (file) res/Xz.xml type=XML\n')
        self.assertEqual(["res/Xy.xml", "res/Xz.xml"], pc.resource_files(dump, "@0x7f150004"))
        root = self.PATHS_OK.replace("cache-path", "root-path")
        trees = {"res/Xy.xml": self.PATHS_OK, "res/Xz.xml": root}
        problems = pc.swipe_paths_problems(dump, ["@0x7f150004"], trees.get)
        self.assertTrue(any("res/Xz.xml" in p for p in problems), problems)
        self.assertEqual([], pc.swipe_paths_problems(dump, ["@0x7f150004"], lambda p: self.PATHS_OK))

    def test_the_look_for_a_file_stops_at_the_next_resource(self):
        dump = ('resource 0x7f150004 xml/swipe_export_paths\n'
                '      () @0x7f150005\n'
                '    resource 0x7f150005 xml/decoy\n'
                '      () (file) res/xml/decoy.xml type=XML\n')
        self.assertEqual([], pc.resource_files(dump, "@0x7f150004"))
        self.assertIsNone(pc.resource_file(dump, "@0x7f150004"))
        problems = pc.swipe_paths_problems(dump, ["@0x7f150004"], lambda p: self.PATHS_OK)
        self.assertTrue(any("could not find" in p for p in problems), problems)

    def test_exported_as_a_resource_reference_counts_as_exported(self):
        tree = keyboard_tree(extra=self.SWIPE_EXPORT.replace("exported(0x01010010)=false", "exported(0x01010010)=@0x7f050001"))
        problems = self.problems(tree)
        self.assertTrue(any("must not be exported" in p for p in problems), problems)
        comps = [("service", "io.github.namanwtf.kaon.translation.TranslationService", {"directBootAware": "@0x7f050002"})]
        self.assertTrue(pc.direct_boot_problems(comps, {}))
        self.assertTrue(pc.direct_boot_problems([], {"defaultToDeviceProtectedStorage": "@0x7f050003"}))

    def test_a_missing_paths_resource_fails(self):
        self.assertTrue(pc.swipe_paths_problems(self.PATHS_RESOURCES, ["@0x7f150009"], lambda p: self.PATHS_OK))
        self.assertTrue(pc.swipe_paths_problems(self.PATHS_RESOURCES, ["@0x7f150004"], lambda p: None))

    def test_the_swipe_export_provider_is_allowed_and_its_meta_data_is_no_initializer(self):
        self.assertEqual([], self.problems(keyboard_tree(extra=self.SWIPE_EXPORT)))

    def test_the_swipe_export_provider_must_not_be_exported(self):
        problems = self.problems(keyboard_tree(extra=self.SWIPE_EXPORT.replace("exported(0x01010010)=false", "exported(0x01010010)=true")))
        self.assertEqual(1, len(problems), problems)
        self.assertIn("must not be exported", problems[0])

    def test_the_swipe_export_provider_must_grant_per_share(self):
        problems = self.problems(keyboard_tree(extra=self.SWIPE_EXPORT.replace("grantUriPermissions(0x0101001b)=true", "grantUriPermissions(0x0101001b)=false")))
        self.assertEqual(1, len(problems), problems)
        self.assertIn("grantUriPermissions", problems[0])

    def test_an_initializer_after_the_swipe_export_provider_is_still_checked(self):
        tree = keyboard_tree(extra=self.SWIPE_EXPORT, initializers=("androidx.emoji2.text.EmojiCompatInitializer",))
        self.assertEqual(1, len(self.problems(tree)))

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

    SETUP = """          E: activity (line=60)
            A: {ns}name(0x01010003)="io.github.namanwtf.kaon.ui.VoiceSetupActivity" (Raw: "x")
            A: {ns}exported(0x01010010)={exported}
"""

    def test_the_voice_setup_activity_is_allowed_only_when_not_exported(self):
        self.assertEqual([], self.problems(keyboard_tree(extra=self.SETUP.format(ns=NS, exported="false"))))
        problems = self.problems(keyboard_tree(extra=self.SETUP.format(ns=NS, exported="true")))
        self.assertEqual(1, len(problems), problems)
        self.assertIn("must not be exported", problems[0])
        self.assertTrue(self.problems(keyboard_tree(extra=self.SETUP.format(ns=NS, exported="(type 0x12)0xffffffff"))))

    def test_the_voice_setup_activity_is_not_required(self):
        # a keyboard without voice typing still passes
        self.assertEqual([], self.problems(keyboard_tree()))

    def test_debug_activities_are_only_allowed_with_the_debug_flag(self):
        extra = f"""          E: activity (line=99)
            A: {NS}name(0x01010003)="io.github.namanwtf.kaon.testing.EditorTestActivity" (Raw: "x")
"""
        self.assertTrue(self.problems(keyboard_tree(extra=extra)))
        self.assertEqual([], self.problems(keyboard_tree(extra=extra), debug=True))

    TRANSLATION = """          E: service (line=70)
            A: {ns}name(0x01010003)="io.github.namanwtf.kaon.translation.TranslationService" (Raw: "x")
            A: {ns}exported(0x01010010)={exported}
            A: {ns}process(0x01010011)=":translate" (Raw: ":translate")
"""

    def test_the_translation_service_is_allowed_only_when_not_exported(self):
        self.assertEqual([], self.problems(keyboard_tree(extra=self.TRANSLATION.format(ns=NS, exported="false"))))
        problems = self.problems(keyboard_tree(extra=self.TRANSLATION.format(ns=NS, exported="true")))
        self.assertEqual(1, len(problems), problems)
        self.assertIn("must not be exported", problems[0])
        self.assertIn("TranslationService", problems[0])
        # and a keyboard without translation still passes
        self.assertEqual([], self.problems(keyboard_tree()))

    WRITING = """          E: service (line=72)
            A: {ns}name(0x01010003)="io.github.namanwtf.kaon.writing.WritingService" (Raw: "x")
            A: {ns}exported(0x01010010)={exported}
            A: {ns}process(0x01010011)=":writing" (Raw: ":writing")
"""

    def test_the_writing_help_service_is_allowed_only_when_not_exported(self):
        self.assertEqual([], self.problems(keyboard_tree(extra=self.WRITING.format(ns=NS, exported="false"))))
        problems = self.problems(keyboard_tree(extra=self.WRITING.format(ns=NS, exported="true")))
        self.assertEqual(1, len(problems), problems)
        self.assertIn("must not be exported", problems[0])
        self.assertIn("WritingService", problems[0])
        both = self.TRANSLATION.format(ns=NS, exported="false") + self.WRITING.format(ns=NS, exported="false")
        self.assertEqual([], self.problems(keyboard_tree(extra=both)))

    SPELL = """          E: service (line=50)
            A: {ns}name(0x01010003)="io.github.namanwtf.kaon.spell.KaonSpellCheckerService" (Raw: "x")
            A: {ns}exported(0x01010010)=true
{permission}              E: intent-filter (line=55)
                  E: action (line=56)
                    A: {ns}name(0x01010003)="android.service.textservice.SpellCheckerService" (Raw: "x")
"""

    def spell(self, permission="android.permission.BIND_TEXT_SERVICE", extra=""):
        line = f'            A: {NS}permission(0x01010006)="{permission}" (Raw: "{permission}")\n' if permission else ""
        return self.SPELL.format(ns=NS, permission=line + extra)

    def test_the_spell_checker_is_allowed_and_not_required(self):
        self.assertEqual([], self.problems(keyboard_tree(extra=self.spell())))
        self.assertEqual([], self.problems(keyboard_tree()))

    def test_the_spell_checker_must_be_bound_by_android_only(self):
        for permission in (None, "android.permission.BIND_INPUT_METHOD"):
            problems = self.problems(keyboard_tree(extra=self.spell(permission)))
            self.assertEqual(1, len(problems), (permission, problems))
            self.assertIn("BIND_TEXT_SERVICE", problems[0])

    def test_the_spell_checker_may_not_run_before_the_first_unlock(self):
        tree = keyboard_tree(extra=self.spell(extra=self.DIRECT_BOOT.replace("        A:", "            A:")))
        problems = pc.direct_boot_problems(pc.parse_components(tree), pc.parse_application(tree)[0])
        self.assertEqual(1, len(problems), problems)
        self.assertIn("KaonSpellCheckerService", problems[0])

    def test_the_spell_checker_does_not_stand_in_for_the_keyboard(self):
        problems = self.problems(keyboard_tree(drop=("service",), extra=self.spell()))
        self.assertTrue(any("missing" in p and "KaonInputMethodService" in p for p in problems), problems)

    DIRECT_BOOT = f"        A: {NS}directBootAware(0x01010505)=true\n"

    def test_only_the_keyboard_service_may_run_before_the_first_unlock(self):
        tree = keyboard_tree().replace(
            'KaonInputMethodService" (Raw: "x")\n', 'KaonInputMethodService" (Raw: "x")\n  ' + self.DIRECT_BOOT)
        comps = pc.parse_components(tree)
        attrs, _ = pc.parse_application(tree)
        self.assertEqual([], pc.direct_boot_problems(comps, attrs))
        self.assertEqual([], self.problems(tree))
        # the settings activity (or anything else) direct boot aware: refused
        tree2 = tree.replace('SettingsActivity" (Raw: "x")\n', 'SettingsActivity" (Raw: "x")\n  ' + self.DIRECT_BOOT)
        problems = pc.direct_boot_problems(pc.parse_components(tree2), pc.parse_application(tree2)[0])
        self.assertEqual(1, len(problems), problems)
        self.assertIn("SettingsActivity", problems[0])

    def test_the_application_may_not_move_to_device_protected_storage(self):
        for attr in ("directBootAware", "defaultToDeviceProtectedStorage"):
            tree = keyboard_tree().replace("        A: " + NS + "label", f"        A: {NS}{attr}(0x01010000)=true\n        A: {NS}label")
            problems = pc.direct_boot_problems(pc.parse_components(tree), pc.parse_application(tree)[0])
            self.assertEqual(1, len(problems), (attr, problems))
            self.assertIn(attr, problems[0])

    def test_voice_addon_backup_is_checked_too(self):
        attrs, _ = pc.parse_application(XMLTREE_VOICE_NO_BACKUP)
        self.assertTrue(pc.backup_problems(attrs))


XMLTREE_VOICE_NO_BACKUP = XMLTREE


CONFIG_OK = """E: network-security-config (line=4)
    E: base-config (line=5)
      A: cleartextTrafficPermitted=false
        E: trust-anchors (line=6)
            E: certificates (line=7)
              A: src="system" (Raw: "system")
"""

RESOURCES = """resource 0x7f0c0000 xml/method
      () (file) res/xml/method.xml type=XML
    resource 0x7f0c0001 xml/network_security_config
      () (file) res/8G.xml type=XML
    resource 0x7f0d0000 raw/other
      () (file) res/raw/other.bin type=FILE
"""


class NetworkConfigPolicy(unittest.TestCase):
    def test_cleartext_must_be_switched_off_and_a_config_named(self):
        ok = {"usesCleartextTraffic": "false", "networkSecurityConfig": "@0x7f0c0001"}
        self.assertEqual([], pc.cleartext_problems(ok))
        self.assertTrue(pc.cleartext_problems({**ok, "usesCleartextTraffic": "true"}))
        self.assertTrue(pc.cleartext_problems({"networkSecurityConfig": "@0x7f0c0001"}))
        self.assertTrue(pc.cleartext_problems({"usesCleartextTraffic": "false"}))

    def test_finds_the_config_file_even_when_resource_paths_are_shortened(self):
        self.assertEqual("res/8G.xml", pc.resource_file(RESOURCES, "@0x7f0c0001"))
        self.assertEqual("res/xml/method.xml", pc.resource_file(RESOURCES, "@0x7f0c0000"))
        self.assertIsNone(pc.resource_file(RESOURCES, "@0x7f0c0002"))

    def test_the_shipped_config_passes(self):
        self.assertEqual([], pc.network_security_config_problems(CONFIG_OK))

    def test_cleartext_anywhere_fails(self):
        self.assertTrue(pc.network_security_config_problems(CONFIG_OK.replace("=false", "=true")))
        extra = CONFIG_OK + """    E: domain-config (line=12)
      A: cleartextTrafficPermitted=true
"""
        problems = pc.network_security_config_problems(extra)
        self.assertTrue(any("domain-config" in p for p in problems))
        self.assertTrue(any("cleartext" in p for p in problems))

    def test_the_base_config_must_say_false_itself(self):
        self.assertTrue(pc.network_security_config_problems(CONFIG_OK.replace("      A: cleartextTrafficPermitted=false\n", "")))
        self.assertTrue(pc.network_security_config_problems("E: network-security-config (line=4)\n"))

    def test_user_certificates_debug_overrides_and_pinning_fail(self):
        self.assertTrue(pc.network_security_config_problems(CONFIG_OK.replace('"system" (Raw: "system")', '"user" (Raw: "user")')))
        self.assertTrue(pc.network_security_config_problems(CONFIG_OK + "    E: debug-overrides (line=9)\n"))


def dexdump(*classes):
    """A fragment shaped like `dexdump -d`: (descriptor, [instruction lines]) per class."""
    out = []
    for desc, lines in classes:
        out.append(f"  Class descriptor  : '{desc}'")
        out += [f"      {l}" for l in lines]
    return out


UPD = "Lio/github/namanwtf/kaon/updater/Fetcher;"
CONN = "invoke-virtual {v1}, Ljava/net/HttpURLConnection;.disconnect:()V // method@1eb9"


def scan(*classes):
    s = pc.DexScan()
    s.feed(dexdump(*classes))
    return s


class DexPolicy(unittest.TestCase):
    def problems(self, *classes, updater=True, voice=False):
        return pc.dex_problems(scan(*classes), updater=updater, voice=voice)

    def test_connections_in_the_updater_package_are_fine(self):
        self.assertEqual([], self.problems((UPD, [CONN]), ("Lio/github/namanwtf/kaon/ui/screens/UpdatesScreen;", ["invoke-interface {v0}, Lio/github/namanwtf/kaon/ui/state/UpdatesHost;.check:()V"])))

    def test_a_connection_anywhere_else_fails(self):
        for cls in ("Lio/github/namanwtf/kaon/ime/KaonInputMethodService;", "Lio/github/namanwtf/kaon/updates/UpdateController;", "La/b;", "Lcom/somelib/Http;"):
            problems = self.problems((UPD, [CONN]), (cls, [CONN]))
            self.assertEqual(1, len(problems), (cls, problems))
            self.assertIn(cls[1:-1], problems[0])

    def test_without_the_flag_not_even_the_updater_package_may(self):
        self.assertTrue(self.problems((UPD, [CONN]), updater=False))

    def test_sockets_okhttp_webview_and_url_connections_are_network_classes(self):
        for ref in ("Ljava/net/InetAddress;", "Ljava/net/Inet6Address;", "Ljava/net/InetSocketAddress;", "Ljava/net/Proxy;",
                    "Ljava/net/Proxy$Type;", "Ljava/net/ProxySelector;", "Ljava/net/CookieManager;",
                    "Ljava/net/Socket;", "Ljava/net/ServerSocket;", "Ljavax/net/ssl/SSLSocketFactory;", "Lokhttp3/OkHttpClient;", "Lokhttp3/OkHttpClient$Builder;",
                    "Landroid/webkit/WebView;", "Landroid/net/ConnectivityManager;", "Landroid/net/http/HttpEngine;", "Landroid/app/DownloadManager;",
                    "Ljava/nio/channels/SocketChannel;", "Ljava/net/HttpURLConnection;", "Ljava/net/URLConnection;"):
            self.assertTrue(self.problems((UPD, []), ("Lx/Y;", [f"const-class v0, {ref} // type@1"])), ref)
        self.assertTrue(self.problems((UPD, []), ("Lx/Y;", ["invoke-virtual {v0}, Ljava/net/URL;.openConnection:()Ljava/net/URLConnection; // method@1"])))
        self.assertTrue(self.problems((UPD, []), ("Lx/Y;", ["invoke-virtual {v0}, Ljava/net/URL;.openStream:()Ljava/io/InputStream; // method@1"])))

    def test_harmless_types_are_not_flagged(self):
        for ref in ("Landroid/net/Uri;", "Ljava/net/URI;", "Ljava/net/URL;", "Ljava/net/UnknownHostException;", "Ljava/net/URLEncoder;", "Ljava/net/URISyntaxException;"):
            self.assertEqual([], self.problems(("Lx/Y;", [f"const-class v0, {ref} // type@1"]), (UPD, [])), ref)

    def test_library_helpers_of_unminified_builds_are_exempt_but_our_calls_to_them_are_not(self):
        lib = ("Landroidx/core/net/DatagramSocketWrapper;", ["iget-object v0, v0, Ljava/net/Socket;.x"])
        self.assertEqual([], self.problems((UPD, []), lib))
        ours = ("Lio/github/namanwtf/kaon/ime/Foo;", ["invoke-static {v0}, Landroidx/core/net/ConnectivityManagerCompat;.isMetered:(Landroid/net/ConnectivityManager;)Z"])
        self.assertTrue(self.problems((UPD, []), ours))

    def test_the_offline_edition_has_no_network_class_and_no_connection_class_at_all(self):
        conn_class = "Lio/github/namanwtf/kaon/updater/UrlConnectionClient;"
        # what its release build is: the updater's verifying code, without the connection class
        self.assertEqual([], pc.dex_problems(scan((UPD, []), ("Lio/github/namanwtf/kaon/updater/PickedFilesClient;", [])), offline=True))
        # a network reference anywhere, the updater package included, fails
        self.assertTrue(pc.dex_problems(scan((UPD, [CONN])), offline=True))
        # the connection class present, even with nothing in it that looks like a connection (a debug build, or a reference)
        problems = pc.dex_problems(scan((UPD, []), (conn_class, [])), offline=True)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("UrlConnectionClient", problems[0])

    def test_the_voice_addon_is_held_to_it_for_its_own_classes(self):
        self.assertTrue(self.problems(("Lio/github/namanwtf/kaon/voice/Foo;", [CONN]), updater=False, voice=True))
        self.assertEqual([], self.problems(("Lkotlin/Lib;", [CONN]), updater=False, voice=True))

    def test_reading_a_clip_is_fine_but_changing_or_watching_the_clipboard_is_not(self):
        read = "invoke-virtual {v0}, Landroid/content/ClipboardManager;.getPrimaryClipDescription:()Landroid/content/ClipDescription; // method@1"
        self.assertEqual([], self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ime/ClipboardChip;", [read])))
        for m in ("setPrimaryClip:(Landroid/content/ClipData;)V", "clearPrimaryClip:()V",
                  "addPrimaryClipChangedListener:(Landroid/content/ClipboardManager$OnPrimaryClipChangedListener;)V",
                  "setText:(Ljava/lang/CharSequence;)V"):
            line = f"invoke-virtual {{v0, v1}}, Landroid/content/ClipboardManager;.{m} // method@2"
            problems = self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ime/KaonInputMethodService;", [line]))
            self.assertEqual(1, len(problems), (m, problems))
            self.assertIn("clipboard", problems[0])
        old = "invoke-virtual {v0, v1}, Landroid/text/ClipboardManager;.setText:(Ljava/lang/CharSequence;)V // method@4"
        self.assertEqual(1, len(self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ime/Foo;", [old]))))
        # a library's own copy action (Compose text fields in the settings) is not ours
        lib = ("Landroidx/compose/ui/platform/AndroidClipboardManager;", ["invoke-virtual {v0, v1}, Landroid/content/ClipboardManager;.setPrimaryClip:(Landroid/content/ClipData;)V // method@3"])
        self.assertEqual([], self.problems((UPD, []), lib))

    def test_the_keyboard_must_not_reach_the_updater(self):
        for ref in ("Lio/github/namanwtf/kaon/updater/UpdateEngine;", "Lio/github/namanwtf/kaon/updates/UpdateController;",
                    "Lio/github/namanwtf/kaon/ui/state/UpdatesHost;", "Lio/github/namanwtf/kaon/ui/screens/UpdatesScreenKt;"):
            for cls in ("ime/KaonInputMethodService", "keyboard/KeyboardView", "gesture/FlickCase", "dictation/DictationController", "settings/KaonPrefs"):
                problems = self.problems((UPD, []), (f"Lio/github/namanwtf/kaon/{cls};", [f"new-instance v0, {ref} // type@3"]))
                self.assertEqual(1, len(problems), (cls, ref, problems))

    def test_one_helper_between_the_keyboard_and_the_updater_does_not_hide_the_way(self):
        # the case a direct-reference check misses: ime.TextUtil -> ui.state.ProbeHook -> updates.UpdateController
        helper = ("Lio/github/namanwtf/kaon/ui/state/ProbeHook;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/updates/UpdateController;.get:()V"])
        caller = ("Lio/github/namanwtf/kaon/ime/TextUtil;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/ui/state/ProbeHook;.run:()V"])
        problems = self.problems((UPD, []), caller, helper, ("Lio/github/namanwtf/kaon/updates/UpdateController;", []))
        self.assertEqual(1, len(problems), problems)
        self.assertIn("ime/TextUtil -> io/github/namanwtf/kaon/ui/state/ProbeHook -> io/github/namanwtf/kaon/updates/UpdateController", problems[0])

    def test_a_long_chain_and_a_cycle_are_followed(self):
        def link(i, nxt):
            return (f"Lio/github/namanwtf/kaon/ui/state/H{i};", [f"invoke-static {{v0}}, {nxt};.x:()V"])
        chain = [("Lio/github/namanwtf/kaon/gesture/Start;", [f"invoke-static {{v0}}, Lio/github/namanwtf/kaon/ui/state/H0;.x:()V"])]
        chain += [link(i, f"Lio/github/namanwtf/kaon/ui/state/H{i + 1}") for i in range(6)]
        chain += [link(6, "Lio/github/namanwtf/kaon/ui/state/H0"), link(7, "Lio/github/namanwtf/kaon/ui/screens/UpdatesScreenKt")]
        chain[7] = ("Lio/github/namanwtf/kaon/ui/state/H6;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/ui/state/H0;.x:()V",
                                                              "invoke-static {v0}, Lio/github/namanwtf/kaon/ui/state/H7;.x:()V"])
        problems = self.problems((UPD, []), *chain)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("gesture/Start", problems[0])
        self.assertIn("UpdatesScreenKt", problems[0])

    def test_a_superclass_or_interface_counts_as_a_reference(self):
        lines = ["Superclass        : 'Lio/github/namanwtf/kaon/ui/state/Base;'"]
        base = ("Lio/github/namanwtf/kaon/ui/state/Base;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/updater/UpdateEngine;.x:()V"])
        self.assertEqual(1, len(self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ime/Sub;", lines), base)))

    def test_an_allowed_intermediate_class_is_not_walked_through(self):
        refs = {"Lio/github/namanwtf/kaon/ime/A;": {"Lio/github/namanwtf/kaon/ui/state/Shared;"},
                "Lio/github/namanwtf/kaon/ui/state/Shared;": {"Lio/github/namanwtf/kaon/updates/UpdateController;"}}
        self.assertTrue(pc.keyboard_reaches_forbidden(refs))
        self.assertEqual([], pc.keyboard_reaches_forbidden(refs, allow={"Lio/github/namanwtf/kaon/ui/state/Shared;"}))
        self.assertEqual(frozenset(), pc.TRANSITIVE_ALLOW)  # nothing is allowed today: a change here is a decision to review

    def test_the_settings_screens_and_the_glue_may_use_the_updater(self):
        self.assertEqual([], self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ui/SettingsApp;", ["new-instance v0, Lio/github/namanwtf/kaon/updates/UpdateController;"]),
                                           ("Lio/github/namanwtf/kaon/updates/UpdateController;", ["new-instance v0, Lio/github/namanwtf/kaon/updater/UpdateEngine;"])))

    def test_the_add_on_download_glue_and_screen_are_settings_side_only(self):
        # Voice typing downloads the add-on through the same updater: its glue (package updates) and its card (ui.screens) may use it
        glue = ("Lio/github/namanwtf/kaon/updates/SessionInstallerGateway;", ["new-instance v0, Lio/github/namanwtf/kaon/updater/UpdateTarget;"])
        card = ("Lio/github/namanwtf/kaon/ui/screens/VoiceAddonCardKt;", ["invoke-interface {v0}, Lio/github/namanwtf/kaon/ui/state/UpdatesHost;.download:()V"])
        self.assertEqual([], self.problems((UPD, []), glue, card, ("Lio/github/namanwtf/kaon/ui/SettingsApp;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/ui/screens/VoiceAddonCardKt;.x:()V"])))
        # but nothing of the keyboard may reach the card (it holds the host interface) or the glue, directly or through a helper
        for target in ("Lio/github/namanwtf/kaon/ui/screens/VoiceAddonCardKt;", "Lio/github/namanwtf/kaon/updates/UpdateController;"):
            direct = ("Lio/github/namanwtf/kaon/dictation/DictationController;", [f"invoke-static {{v0}}, {target}.x:()V"])
            self.assertEqual(1, len(self.problems((UPD, []), direct, glue, card)), target)
        helper = ("Lio/github/namanwtf/kaon/ui/state/AddonHelper;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/ui/screens/VoiceAddonCardKt;.x:()V"])
        via = ("Lio/github/namanwtf/kaon/ime/KaonInputMethodService;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/ui/state/AddonHelper;.x:()V"])
        self.assertEqual(1, len(self.problems((UPD, []), via, helper, card)))

    def test_the_keyboard_may_read_the_add_ons_state_without_reaching_the_updater(self):
        # dictation asks "is the add-on installed" through ui.state.VoiceAddonStatus: a plain interface and enum, no updater
        self.assertEqual([], self.problems((UPD, []), ("Lio/github/namanwtf/kaon/dictation/KaonVoiceAddonStatus;", [
            "invoke-static {v0}, Lio/github/namanwtf/kaon/ui/state/VoiceAddonState;.values:()V",
            "invoke-static {v0}, Lio/github/namanwtf/kaon/ui/state/VoiceAddon;.x:()V"])))

    def test_the_add_on_stays_offline_whatever_the_keyboard_can_download(self):
        self.assertTrue(pc.permission_problems({REC, NET, INSTALL}, voice=True))
        self.assertTrue(pc.permission_problems({REC, NET}, voice=True, extra=[NET]))
        # a voice APK with the updater's classes in it is held to the no-network rule for its own classes
        self.assertTrue(self.problems(("Lio/github/namanwtf/kaon/voice/Download;", [CONN]), updater=False, voice=True))
        self.assertEqual(frozenset({"android.permission.RECORD_AUDIO"}), frozenset(pc.VOICE_PERMISSIONS))

    def test_the_keyboards_permissions_are_the_same_with_the_add_on_download(self):
        # the download needs no permission beyond the two the update check already declares
        self.assertEqual({"android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"}, set(pc.UPDATER_PERMISSIONS))
        self.assertEqual([], pc.permission_problems({VIB, NET, INSTALL}, updater=True))
        self.assertTrue(pc.permission_problems({VIB, NET, INSTALL, "android.permission.READ_EXTERNAL_STORAGE"}, updater=True))
        self.assertTrue(pc.permission_problems({VIB, NET, INSTALL, "android.permission.REQUEST_DELETE_PACKAGES"}, updater=True))

    def test_the_keyboard_may_use_the_settings_hooks_that_are_not_the_updater(self):
        self.assertEqual([], self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ime/KaonPrediction;", ["invoke-static {v0}, Lio/github/namanwtf/kaon/ui/state/Hooks;.x"])))

    def test_an_obfuscated_build_fails_closed(self):
        problems = self.problems(("La;", [CONN]))
        self.assertTrue(any("no class of the updater package" in p for p in problems))
        self.assertTrue(any("outside the updater package" in p for p in problems))

    def test_urls_in_the_updater_must_be_https_to_the_allowed_hosts(self):
        def with_url(u):
            return self.problems((UPD, [f'const-string v0, "{u}" // string@1']))
        for u in ("https://api.github.com/repos/namanwtf/kaon/releases/latest", "https://github.com/namanwtf/kaon/releases/download/",
                  "https://objects.githubusercontent.com/", "https://release-assets.githubusercontent.com", "https://github.com"):
            self.assertEqual([], with_url(u), u)
        for u in ("http://api.github.com/x", "https://example.com/x", "https://github.com.evil.example/", "https://evil.example/github.com",
                  "ftp://github.com/x", "https://raw.githubusercontent.com/x", "https://user@github.com/x"):
            self.assertTrue(with_url(u), u)

    def test_a_plain_http_string_anywhere_in_our_code_fails(self):
        problems = self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ui/state/Credits;", ['const-string v0, "http://example.com/" // string@1']))
        self.assertTrue(any("http://" in p for p in problems))
        self.assertEqual([], self.problems((UPD, []), ("Lio/github/namanwtf/kaon/ui/state/Credits;", ['const-string v0, "https://example.com/" // string@1'])))


class NativeLibraries(unittest.TestCase):
    READELF = """Symbol table '.dynsym' contains 4 entries:
   Num:    Value          Size Type    Bind   Vis      Ndx Name
     0: 0000000000000000     0 NOTYPE  LOCAL  DEFAULT  UND\x20
     1: 0000000000000000     0 FUNC    GLOBAL DEFAULT  UND malloc@LIBC (2)
     2: 0000000000000000     0 FUNC    GLOBAL DEFAULT  UND %s
     3: 0000000000001000    40 FUNC    GLOBAL DEFAULT   12 %s
"""

    def test_libraries_that_import_networking_functions_fail(self):
        for sym in ("socket", "connect", "getaddrinfo@LIBC (2)", "curl_easy_init", "SSL_connect", "sendto", "gethostbyname"):
            self.assertTrue(pc.native_symbol_problems("lib/x/libfoo.so", self.READELF % (sym, "ok")), sym)

    def test_a_library_that_only_defines_such_a_name_or_imports_harmless_ones_passes(self):
        self.assertEqual([], pc.native_symbol_problems("lib/x/libfoo.so", self.READELF % ("memcpy@LIBC (2)", "connect")))

    def test_the_three_libraries_of_the_keyboard_pass_when_a_build_is_at_hand(self):
        import glob
        import shutil
        apks = glob.glob(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "build", "outputs", "apk", "*", "*.apk"))
        if not apks or not shutil.which("readelf"):
            self.skipTest("no built keyboard APK or no readelf here; CI runs the check on the real APKs")
        for apk in apks:
            self.assertEqual([], pc.native_problems(apk), apk)


class HostListsAgree(unittest.TestCase):
    def test_the_hosts_the_dex_check_allows_are_the_hosts_the_updater_may_call(self):
        http = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "updater", "src", "main", "kotlin",
                            "io", "github", "namanwtf", "kaon", "updater", "Http.kt")
        import re
        with open(http, encoding="utf-8") as f:
            text = f.read()
        block = re.search(r"val GITHUB = HostPolicy\(\s*setOf\((.*?)\)\s*,?\s*\)", text, re.S)
        self.assertTrue(block, "HostPolicy.GITHUB was not found in Http.kt: update this test with it")
        hosts = set(re.findall(r'"([^"]+)"', block.group(1)))
        self.assertEqual(hosts, pc.ALLOWED_HOSTS)


if __name__ == "__main__":
    unittest.main()
