package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SearchIndexSource
import io.github.namanwtf.kaon.ui.state.SearchItem
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingsIndex
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun item(id: String, title: String, summary: String? = null, vararg keywords: String, route: Route = Route.TYPING) =
    SearchItem(id, route, title, summary, keywords.toList(), title, SettingEntry.Kind.SETTING)

/** The matching and ranking on small made-up items: no Android, no resources. */
class SettingsIndexRankingTest {
    @Test
    fun foldingKeepsLengthAndRemovesCaseAndAccents() {
        val s = "Éléphant Ünï ÇA"
        assertEquals("elephant uni ca", SettingsIndex.fold(s))
        assertEquals(s.length, SettingsIndex.fold(s).length)
    }

    @Test
    fun aTitleBeatsADescriptionBeatsASynonym() {
        val index = SettingsIndex(
            listOf(
                item("syn", "Alpha", "Nothing", "buzz"),
                item("desc", "Beta", "Makes the phone buzz when you tap"),
                item("title", "Buzz strength"),
            ),
        )
        assertEquals(listOf("title", "desc", "syn"), index.search("buzz").map { it.item.id })
    }

    @Test
    fun theBandsDoNotOverlapEvenForTheBestOfALowerBand() {
        // the best possible description match (a whole first word) must stay below the weakest title match (inside a word)
        val index = SettingsIndex(listOf(item("d", "Zzz", "buzz"), item("t", "Rebuzzed")))
        assertEquals(listOf("t", "d"), index.search("buzz").map { it.item.id })
    }

    @Test
    fun everyWordTypedHasToMatchSomewhere() {
        val index = SettingsIndex(listOf(item("a", "Key sound"), item("b", "Key height"), item("c", "Click volume", null, "sound")))
        assertEquals(listOf("a"), index.search("key sound").map { it.item.id })
        assertEquals(setOf("a", "b"), index.search("key").map { it.item.id }.toSet())
    }

    @Test
    fun aWordTypedHalfWayStillFindsIt() {
        val index = SettingsIndex(listOf(item("a", "Vibrate on key press")))
        assertEquals(listOf("a"), index.search("vib").map { it.item.id })
        assertEquals(listOf("a"), index.search("  VIBRA ").map { it.item.id })
    }

    @Test
    fun oneWrongLetterStillFindsFromFourLettersUp() {
        val index = SettingsIndex(listOf(item("a", "Vibrate on key press"), item("b", "Haptics", null, "buzz")))
        assertEquals(listOf("a"), index.search("vibrte").map { it.item.id }) // a letter missing
        assertEquals(listOf("a"), index.search("vibrtae").map { it.item.id }) // two letters swapped
        assertEquals(listOf("b"), index.search("bizz").map { it.item.id }) // a letter changed, in a synonym
        assertTrue(index.search("vbi").isEmpty(), "three letters are too few to guess")
    }

    @Test
    fun anUnrelatedWordFindsNothingAndAnEmptyQueryFindsNothing() {
        val index = SettingsIndex(listOf(item("a", "Auto-correct")))
        assertTrue(index.search("zebra").isEmpty())
        assertTrue(index.search("").isEmpty())
        assertTrue(index.search("   ,,, ").isEmpty())
    }

    @Test
    fun accentsAreIgnoredBothWays() {
        val index = SettingsIndex(listOf(item("a", "Français"), item("b", "Cafe")))
        assertEquals(listOf("a"), index.search("francais").map { it.item.id })
        assertEquals(listOf("b"), index.search("café").map { it.item.id })
    }

    @Test
    fun theMatchedLettersAreReportedForHighlighting() {
        val index = SettingsIndex(listOf(item("a", "Vibrate on key press", "Buzz when you press a key")))
        val hit = index.search("key").single()
        assertEquals(listOf(11..13), hit.titleMarks)
        val both = index.search("vib press").single()
        assertEquals(listOf(0..2, 15..19), both.titleMarks)
    }

    @Test
    fun equalScoresKeepTheShorterTitleFirstThenTheRegistryOrder() {
        val index = SettingsIndex(listOf(item("long", "Sound and more"), item("short", "Sound"), item("same", "Sound")))
        assertEquals(listOf("short", "same", "long"), index.search("sound").map { it.item.id })
    }

    @Test
    fun resultsAreCapped() {
        val index = SettingsIndex((1..80).map { item("i$it", "Sound $it") })
        assertEquals(SettingsIndex.MAX_RESULTS, index.search("sound").size)
    }

    @Test
    fun withinOneLetter() {
        assertTrue(SettingsIndex.within("vibrate", "vibrte"))
        assertTrue(SettingsIndex.within("vibrate", "vibrates"))
        assertTrue(SettingsIndex.within("vibrate", "vibrtae"))
        assertTrue(SettingsIndex.within("sound", "sount"))
        assertTrue(!SettingsIndex.within("sound", "sunds"))
        assertTrue(!SettingsIndex.within("sound", "snd"))
    }
}

/** The real registry, with the real texts: the searches the owner asked for, and the search of a whole phone's worth of settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsSearchScenarioTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun index(sdk: Int = 35, voice: Boolean = true, layouts: List<Pair<String, String>> = emptyList()) =
        SearchIndexSource.buildIndex(SettingsRegistry.entries, { context.getString(it) }, sdk, voice, layouts)

    private fun titles(query: String, idx: SettingsIndex = index()) = idx.search(query).map { it.item.title }

    @Test
    fun vibrateFindsHaptics() {
        assertEquals("Vibrate on key press", titles("vibrate").first())
        assertTrue("Vibration strength" in titles("vibration"))
    }

    @Test
    fun darkFindsTheThemeAndPureBlack() {
        val t = titles("dark")
        assertEquals("Theme", t.first())
        assertTrue("Pure black" in t)
    }

    @Test
    fun privacyFindsLearnedDataAndUpdates() {
        val t = titles("privacy")
        assertEquals("Privacy", t.first())
        for (expected in listOf("Clear learned words", "Updates", "What Kaon does in the background", "Never learn")) assertTrue(expected in t, "'$expected' not found by 'privacy': $t")
    }

    @Test
    fun aSynonymFindsTheSettingWithoutItsWord() {
        assertTrue("Auto-correct" in titles("typo"))
        assertTrue("Space-bar trackpad" in titles("cursor"))
        assertTrue("Number row" in titles("digits"))
        assertTrue("One-handed mode" in titles("thumb"))
        assertTrue("Key height" in titles("bigger"))
        assertTrue("Clear learned words" in titles("forget"))
    }

    @Test
    fun theCurrentNamesStillFindThemselvesFirst() {
        for (e in SettingsRegistry.entries.filter { it.searchable }) {
            val title = context.getString(e.title)
            val hits = titles(title)
            assertTrue(title in hits.take(3), "searching for '$title' (${e.id}) did not put it in the first three: ${hits.take(5)}")
        }
    }

    @Test
    fun everySearchableEntryCanBeFoundByAWordOfItsTitle() {
        val idx = index()
        for (e in SettingsRegistry.entries.filter { it.searchable }) {
            val word = SettingsIndex.terms(context.getString(e.title)).maxByOrNull { it.length } ?: continue
            assertTrue(idx.search(word, limit = 100).any { it.item.id == e.id }, "${e.id} is not found by '$word'")
        }
    }

    @Test
    fun languagesAreFoundByName() {
        val idx = index(layouts = listOf("fr_azerty" to "Français (AZERTY)", "en_qwerty" to "English (QWERTY)"))
        val hit = idx.search("francais").first()
        assertEquals("Français (AZERTY)", hit.item.title)
        assertEquals(Route.LANGUAGES, hit.item.route)
        assertEquals("Français (AZERTY)", hit.item.anchor)
        assertTrue(idx.search("language").any { it.item.title == "Languages and layouts" })
    }

    @Test
    fun whatThisPhoneDoesNotHaveIsNotOffered() {
        assertTrue(titles("material you", index(sdk = 35)).contains("Material You colours"))
        assertTrue(!titles("material you", index(sdk = 30)).contains("Material You colours"), "no Material You below Android 12")
        assertTrue(titles("microphone key", index(voice = true)).contains("Microphone key"))
        assertTrue(!titles("microphone key", index(voice = false)).contains("Microphone key"), "no voice rows where voice typing is not offered")
    }

    @Test
    fun aResultForAHiddenRowPointsAtItsSwitchWhileThatIsOff() {
        val prefs = io.github.namanwtf.kaon.settings.KaonPrefs.from(context)
        prefs.resetAll()
        val strength = index().search("vibration strength").first().item
        prefs.haptics = false
        assertEquals("Vibrate on key press", strength.anchorFor(prefs))
        prefs.haptics = true
        assertEquals("Vibration strength", strength.anchorFor(prefs))
    }

    @Test
    fun aResultInAFoldedGroupNamesTheGroup() {
        val prefs = io.github.namanwtf.kaon.settings.KaonPrefs.from(context)
        val item = index().search("swipe left to delete words").first().item
        assertEquals("gestures_advanced", item.groupFor(prefs))
    }

    @Test
    fun theIndexForTheWholeRegistryAnswersFastEvenOnAColdRun() {
        val idx = index(layouts = (1..40).map { "l$it" to "Layout $it" })
        val start = System.nanoTime()
        repeat(200) { idx.search("vib") }
        val perSearchMs = (System.nanoTime() - start) / 200 / 1_000_000.0
        assertTrue(perSearchMs < 5.0, "a search took $perSearchMs ms")
    }
}
