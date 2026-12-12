package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import io.github.namanwtf.kaon.settings.FakeSharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.state.Credits
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.NoLearnedData
import io.github.namanwtf.kaon.ui.state.NotInstalledVoiceAddon
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.state.VoiceAddonState
import io.github.namanwtf.kaon.ui.theme.KaonPalette
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiThemeSpecTest {
    @Test
    fun systemModeFollowsTheSystem() {
        assertTrue(UiThemeSpec.resolve(ThemeMode.SYSTEM, true, false, false, 34).dark)
        assertFalse(UiThemeSpec.resolve(ThemeMode.SYSTEM, false, false, false, 34).dark)
    }

    @Test
    fun explicitModesIgnoreTheSystem() {
        assertTrue(UiThemeSpec.resolve(ThemeMode.DARK, false, false, false, 34).dark)
        assertFalse(UiThemeSpec.resolve(ThemeMode.LIGHT, true, false, false, 34).dark)
    }

    @Test
    fun dynamicColourNeedsAndroid12() {
        assertFalse(UiThemeSpec.resolve(ThemeMode.DARK, true, dynamicPref = true, amoledPref = false, sdk = 30).dynamic)
        assertTrue(UiThemeSpec.resolve(ThemeMode.DARK, true, dynamicPref = true, amoledPref = false, sdk = 31).dynamic)
        assertFalse(UiThemeSpec.resolve(ThemeMode.DARK, true, dynamicPref = false, amoledPref = false, sdk = 36).dynamic)
    }

    @Test
    fun pureBlackOnlyInDarkMode() {
        assertTrue(UiThemeSpec.resolve(ThemeMode.DARK, false, false, amoledPref = true, sdk = 34).amoled)
        assertFalse(UiThemeSpec.resolve(ThemeMode.LIGHT, true, false, amoledPref = true, sdk = 34).amoled)
        assertTrue(UiThemeSpec.resolve(ThemeMode.SYSTEM, true, false, amoledPref = true, sdk = 34).amoled)
        assertFalse(UiThemeSpec.resolve(ThemeMode.SYSTEM, false, false, amoledPref = true, sdk = 34).amoled)
    }
}

class PaletteContrastTest {
    private fun check(name: String, set: KaonPalette.Set) {
        for ((fg, bg, min) in set.textPairs()) {
            val ratio = KeyboardThemes.contrast(fg, bg)
            assertTrue(ratio >= min, "$name: ${"%08X".format(fg)} on ${"%08X".format(bg)} has contrast $ratio, needs $min")
        }
    }

    @Test
    fun darkTextIsReadable() = check("dark", KaonPalette.dark)

    @Test
    fun amoledTextIsReadable() = check("amoled", KaonPalette.amoled)

    @Test
    fun lightTextIsReadable() = check("light", KaonPalette.light)

    @Test
    fun theBrandColoursMatchTheKeyboard() {
        assertEquals(KeyboardThemes.NAVY, KaonPalette.NAVY)
        assertEquals(KeyboardThemes.BLUE, KaonPalette.BLUE)
        assertEquals(KeyboardThemes.VIOLET, KaonPalette.VIOLET)
        assertEquals(KaonPalette.NAVY, KaonPalette.dark.background)
        assertEquals(0xFF000000.toInt(), KaonPalette.amoled.background)
    }

    @Test
    fun darkCardsStepUpFromTheBackground() {
        for (set in listOf(KaonPalette.dark, KaonPalette.amoled)) {
            val l = listOf(set.background, set.containerLow, set.container, set.containerHigh, set.containerHighest)
                .map { KeyboardThemes.luminance(it) }
            assertEquals(l.sorted(), l, "dark surfaces get lighter with elevation")
        }
    }
}

class PrefsModelTest {
    @Test
    fun everyChangeBumpsTheTick() {
        val prefs = KaonPrefs(FakeSharedPreferences())
        val model = PrefsModel(prefs)
        prefs.addListener(model.listener)
        val before = model.tick
        prefs.autoCorrect = !prefs.autoCorrect
        assertEquals(before + 1, model.tick)
        prefs.keyHeightPercent = 120
        assertEquals(before + 2, model.tick)
    }

    @Test
    fun readReturnsTheCurrentValue() {
        val prefs = KaonPrefs(FakeSharedPreferences())
        val model = PrefsModel(prefs)
        assertEquals(KaonPrefs.Defaults.KEY_HEIGHT_PERCENT, model.read { keyHeightPercent })
        prefs.keyHeightPercent = 80
        assertEquals(80, model.read { keyHeightPercent })
    }

    @Test
    fun removingTheListenerStopsTheUpdates() {
        val fake = FakeSharedPreferences()
        val prefs = KaonPrefs(fake)
        val model = PrefsModel(prefs)
        prefs.addListener(model.listener)
        prefs.removeListener(model.listener)
        val before = model.tick
        prefs.haptics = false
        assertEquals(before, model.tick)
        assertEquals(0, fake.listenerCount)
    }
}

class UiPrefsAndHooksTest {
    @Test
    fun onboardingFlagIsRememberedAndSeparateFromKeyboardSettings() {
        val file = FakeSharedPreferences()
        val ui = UiPrefs(file)
        assertFalse(ui.onboardingDone)
        ui.onboardingDone = true
        assertTrue(UiPrefs(file).onboardingDone)

        // resetting every keyboard setting does not bring the first-run setup back
        KaonPrefs(FakeSharedPreferences()).resetAll()
        assertTrue(UiPrefs(file).onboardingDone)
    }

    @Test
    fun defaultsAreHonest() {
        assertEquals(VoiceAddonState.NOT_INSTALLED, NotInstalledVoiceAddon.state())
        assertNull(NotInstalledVoiceAddon.onboardingIntent())
        assertFalse(NoLearnedData.isAvailable)
        assertNull(NoLearnedData.learnedWordCount())
        assertEquals(DataActionResult.NotAvailable, NoLearnedData.clear())
        assertEquals(DataActionResult.NotAvailable, NoLearnedData.export(ByteArrayOutputStream()))
        assertEquals(DataActionResult.NotAvailable, NoLearnedData.import(ByteArrayInputStream(ByteArray(0))))
    }
}

class CreditsTest {
    @Test
    fun everyCreditIsComplete() {
        assertTrue(Credits.all.isNotEmpty())
        for (c in Credits.all) {
            assertTrue(c.name.isNotBlank() && c.licence.isNotBlank() && c.usedFor.isNotBlank(), c.name)
            assertTrue(c.url.startsWith("https://"), "${c.name} links over https")
        }
        assertEquals(Credits.all.size, Credits.all.map { it.name }.toSet().size)
    }

    @Test
    fun theRequiredCreditsArePresentWithTheirLicences() {
        val byName = Credits.all.associateBy { it.name }
        for (n in listOf("CleverKeys", "ONNX Runtime", "whisper.cpp", "Silero VAD", "wordfreq")) assertTrue(n in byName, n)
        assertEquals("CC BY-SA 4.0", byName.getValue("wordfreq").licence)
        assertEquals("GPL-3.0", Credits.APP_LICENCE)
    }

    @Test
    fun theTranslationEngineIsCreditedAndItsNoticeShipsEveryLicenceText() {
        val byName = Credits.all.associateBy { it.name }
        for ((n, licence) in listOf(
            "Firefox Translations (Bergamot)" to "MPL-2.0", "Firefox Translations models" to "MPL-2.0", "Marian" to "MIT",
            "SentencePiece" to "Apache-2.0", "PCRE2" to "BSD-3-Clause", "intgemm" to "MIT", "ruy" to "Apache-2.0",
            "cpuinfo" to "BSD-2-Clause", "ssplit-cpp" to "Apache-2.0", "simd_utils" to "BSD-2-Clause",
        )) {
            assertEquals(licence, byName[n]?.licence, n)
        }
        assertTrue("69c16b73f5e907466799d79e14b8df2241479c41" in byName.getValue("Firefox Translations (Bergamot)").url, "the MPL source, by commit")
        // written from the engine's sources by tools/translate/make_notice.py (CI checks it is up to date)
        val notice = java.io.File("src/main/assets/translate/NOTICE.txt").readText()
        for (n in listOf("Bergamot", "Marian", "SentencePiece", "PCRE2", "intgemm", "ruy", "cpuinfo", "ssplit-cpp", "simd_utils",
            "Eigen", "Firefox Translations models")) {
            assertTrue(n in notice, n)
        }
        assertTrue("Mozilla Public License Version 2.0" in notice && "Apache License" in notice && "TERMS AND CONDITIONS" in notice)
        assertTrue("Copyright (c) 2016 Marcin Junczys-Dowmunt" in notice, "Marian's MIT notice")
        assertTrue("PCRE2 LICENCE" in notice)
    }
}
