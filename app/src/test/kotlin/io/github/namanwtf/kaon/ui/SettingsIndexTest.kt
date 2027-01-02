package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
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
    fun rowsThatMatchEveryWordTypedComeFirstAndAloneWhenThereAreSome() {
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

    /** Thai has no spaces: a query of several words in one run finds the rows that name only some of them. */
    @Test
    fun thaiWordsTypedTogetherAreFoundApart() {
        val index = SettingsIndex(
            listOf(
                item("kb", "แป้นพิมพ์", null, "ความสูงของแป้นพิมพ์"),
                item("color", "ธีมและสี"),
                item("sound", "เสียงเมื่อกดแป้น"),
            ),
        )
        // "change the keyboard": one run, two words
        assertEquals("kb", index.search("เปลี่ยนแป้นพิมพ์").first().item.id)
        // "colour" is two letters: found as a word of a run, not inside เสียง (sound), which begins with the same two letters
        assertEquals(listOf("color"), index.search("สี").map { it.item.id })
        assertTrue("sound" in index.search("เสียง").map { it.item.id })
        assertEquals(listOf("เปลี่ยนแป้นพิมพ์", "เปลี่ยน", "แป้น", "พิมพ์"), SettingsIndex.terms("เปลี่ยนแป้นพิมพ์"))
    }

    /** Other scripts are matched exactly as before: two-letter Latin words still find nothing inside a word. */
    @Test
    fun onlyThaiGetsTheShortInsideMatch() {
        val index = SettingsIndex(listOf(item("a", "Vibrate")))
        assertTrue(index.search("ib").isEmpty())
        assertEquals(listOf("key", "sound"), SettingsIndex.terms("Key sound"))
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
        SearchIndexSource.buildIndex(SettingsRegistry.entries, { context.getString(it) }, io.github.namanwtf.kaon.ui.state.SearchEnv(sdk, voice, context), layouts)

    private fun titles(query: String, idx: SettingsIndex = index()) = idx.search(query).map { it.item.title }

    /** With the Thai translation on the phone, Thai queries find Kaon's settings by their Thai titles and synonyms. */
    @Test
    fun thaiQueriesFindTheThaiSettings() {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null && !java.io.File(dir, "tools/i18n").isDirectory) dir = dir.parentFile
        val file = java.io.File(kotlin.test.assertNotNull(dir), "tools/i18n/packs/th.kui.gz")
        val text = java.util.zip.GZIPInputStream(file.inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8)
        val th = io.github.namanwtf.kaon.langpacks.UiResources(context.resources, io.github.namanwtf.kaon.langpacks.UiTable.read(text, "th", "th"))
        val idx = SearchIndexSource.buildIndex(SettingsRegistry.entries, { th.getString(it) }, io.github.namanwtf.kaon.ui.state.SearchEnv(35, true, context), emptyList())
        val vibrate = th.getString(R.string.ui_ap_haptics)
        // "vibrate" (สั่น) is written inside longer words; "change the vibration" is typed as one run
        assertTrue(vibrate in titles("สั่น", idx), titles("สั่น", idx).toString())
        assertTrue(vibrate in titles("เปลี่ยนการสั่น", idx), titles("เปลี่ยนการสั่น", idx).toString())
        assertTrue(idx.search("ธีม").isNotEmpty())
    }

    @Test
    fun vibrateFindsHaptics() {
        assertEquals("Vibrate on key press", titles("vibrate").first())
        assertTrue("Vibration strength" in titles("vibration"))
    }

    @Test
    fun theLighterKeyboardIsFoundByWhatItTurnsOff() {
        for (q in listOf("vibration", "haptic", "sound", "key sound", "battery saver")) assertTrue("Lighter keyboard" in titles(q), "$q: ${titles(q)}")
        // and the settings themselves still come first
        assertEquals("Vibrate on key press", titles("vibrate").first())
        assertTrue(titles("vibration").indexOf("Vibration strength") < titles("vibration").indexOf("Lighter keyboard"))
        assertTrue(titles("key sound").indexOf("Lighter keyboard") > 0, "${titles("key sound")}")
    }

    @Test
    fun darkFindsTheThemeAndPureBlack() {
        val t = titles("dark")
        assertEquals("Theme", t.first())
        assertTrue("Pure black" in t)
    }

    /** The gallery moved to its own page (0.1.9 review): its rows are found there, and the page by its name. */
    @Test
    fun themesAndThePhotoOpenTheThemesPage() {
        val hits = index().search("themes").map { it.item }
        val page = hits.first { it.id == "page.themes" }
        assertEquals(Route.THEMES, page.route)
        assertEquals("All themes", page.title)
        for (id in listOf("appearance.gallery", "appearance.key_borders", "appearance.photo_choose", "appearance.photo_dim")) {
            val e = SettingsRegistry.entries.single { it.id == id }
            assertEquals(Route.THEMES, e.route, id)
        }
        val photo = index().search("photo").map { it.item }
        assertTrue("Choose a photo" in photo.map { it.title }.take(3), "${photo.map { it.title }}")
        for (hit in photo.filter { it.id.startsWith("appearance.photo") }) assertEquals(Route.THEMES, hit.route, hit.id)
    }

    @Test
    fun apostrophesAndContractionsFindTheFixMissingApostrophesSwitch() {
        for (q in listOf("apostrophe", "apostrophes", "contraction", "dont", "don't", "cant")) {
            assertEquals("typing.fix_apostrophes", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("autocorrect").any { it.item.id == "typing.fix_apostrophes" }, titles("autocorrect").toString())
    }

    @Test
    fun swipedApostrophesFindTheSwitchForSwipedWords() {
        for (q in listOf("swiped words", "apostrophe swipe", "swipe apostrophe", "swiped apostrophes")) {
            assertEquals("typing.fix_apostrophes_swipe", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("apostrophe").any { it.item.id == "typing.fix_apostrophes_swipe" }, titles("apostrophe").toString())
    }

    @Test
    fun spellCheckerFindsTheLearnedWordsSwitch() {
        for (q in listOf("spell checker", "spell check", "red underline")) {
            assertEquals("privacy.spell_accept_learned", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("learned words").any { it.item.id == "privacy.spell_accept_learned" }, titles("learned words").toString())
    }

    @Test
    fun itsOrItsFindsTheItsBySentenceSwitch() {
        for (q in listOf("its or it's", "pick its", "possessive", "its it's", "it's or its")) {
            assertEquals("typing.its_by_sentence", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("apostrophe").any { it.item.id == "typing.its_by_sentence" }, titles("apostrophe").toString())
        // the words that found the apostrophe switches before it still find them first
        assertEquals("typing.fix_apostrophes", index().search("apostrophe").firstOrNull()?.item?.id, titles("apostrophe").toString())
        assertEquals("typing.fix_apostrophes_swipe", index().search("swiped words").firstOrNull()?.item?.id, titles("swiped words").toString())
    }

    @Test
    fun fastTypingFindsTheStrongCorrectionSwitch() {
        for (q in listOf("stronger correction", "fast typing", "missed space", "words run together", "several typos", "catch slips")) {
            assertEquals("typing.strong_correct", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        // the words that found where you tap before still find it first
        assertEquals("typing.spatial_correct", index().search("where you tap").firstOrNull()?.item?.id, titles("where you tap").toString())
    }

    /**
     * "Catch slips when typing quickly" takes no first place it did not ask for: every word of its title, summary and
     * synonyms, and the searches that found the correction settings before it, still find first what they found before it
     * existed; it is still among the results for "correction".
     */
    @Test
    fun theStrongCorrectionSwitchTakesNoOneElsesFirstPlace() {
        val before = SearchIndexSource.buildIndex(
            SettingsRegistry.entries.filter { it.id != "typing.strong_correct" }, { context.getString(it) },
            io.github.namanwtf.kaon.ui.state.SearchEnv(35, true, context), emptyList(),
        )
        val now = index()
        val own = setOf("stronger correction", "fast typing", "typing fast", "missed space", "words run together", "several typos", "joined words", "aggressive autocorrect", "stronger autocorrect", "catch slips", "slips", "fast", "type fast", "quickly", "typing quickly", "stronger", "slipped", "missed")
        val texts = listOf(R.string.ui_strong_correct, R.string.ui_strong_correct_summary, R.string.ui_kw_strong_correct).map { context.getString(it) }
        val words = texts.flatMap { t -> t.lowercase().split(Regex("[^\\p{L}0-9]+")).filter { it.length > 1 } } +
            texts.last().split(',').map { it.trim().lowercase() } +
            listOf("sloppy typing", "correction", "autocorrect", "auto correct", "typos", "typo", "space bar", "spelling", "fat fingers", "wrong key", "space", "tap", "fix", "more", "fits", "works", "french", "english", "spanish", "italian", "portuguese")
        val moved = ArrayList<String>()
        for (q in words.distinct()) {
            if (q in own) continue
            val was = before.search(q).firstOrNull()?.item?.id ?: continue
            val got = now.search(q).firstOrNull()?.item?.id
            if (was != got) moved += "$q: $was -> $got"
        }
        assertEquals(emptyList(), moved)
        assertTrue(now.search("correction").any { it.item.id == "typing.strong_correct" }, titles("correction").toString())
    }

    @Test
    fun hurriedTypingFindsTheHurriedCorrectionSwitch() {
        for (q in listOf("hurried typing", "in a hurry", "rushed typing", "german nouns", "heavier slips", "more slips caught")) {
            assertEquals("typing.hurried_correct", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        // the words that found the switches next to it before still find them first
        assertEquals("typing.strong_correct", index().search("catch slips").firstOrNull()?.item?.id, titles("catch slips").toString())
        assertEquals("typing.spatial_correct", index().search("where you tap").firstOrNull()?.item?.id, titles("where you tap").toString())
    }

    /**
     * "More slips caught when typing in a hurry" takes no first place it did not ask for: every word of its title, summary and
     * synonyms, and the searches that found the correction settings before it, still find first what they found before it
     * existed; it is still among the results for "correction".
     */
    @Test
    fun theHurriedCorrectionSwitchTakesNoOneElsesFirstPlace() {
        val before = SearchIndexSource.buildIndex(
            SettingsRegistry.entries.filter { it.id != "typing.hurried_correct" }, { context.getString(it) },
            io.github.namanwtf.kaon.ui.state.SearchEnv(35, true, context), emptyList(),
        )
        val now = index()
        val own = setOf("hurried typing", "in a hurry", "typing in a hurry", "rushed typing", "heavier slips", "rare words", "german nouns",
            "capitalised nouns", "capitalized nouns", "noun capitals", "hurry", "hurried", "rushed", "heavier", "nouns", "noun", "capitalised",
            "capitalized", "rarer", "rare", "misspelt", "slipped", "several", "agree", "more slips", "caught")
        val texts = listOf(R.string.ui_hurried_correct, R.string.ui_hurried_correct_summary, R.string.ui_kw_hurried_correct).map { context.getString(it) }
        val words = texts.flatMap { t -> t.lowercase().split(Regex("[^\\p{L}0-9]+")).filter { it.length > 1 } } +
            texts.last().split(',').map { it.trim().lowercase() } +
            listOf("sloppy typing", "correction", "autocorrect", "auto correct", "typos", "typo", "fast typing", "catch slips", "spelling",
                "fat fingers", "wrong key", "where you tap", "german", "names", "short words")
        val moved = ArrayList<String>()
        for (q in words.distinct()) {
            if (q in own) continue
            val was = before.search(q).firstOrNull()?.item?.id ?: continue
            val got = now.search(q).firstOrNull()?.item?.id
            if (was != got) moved += "$q: $was -> $got"
        }
        assertEquals(emptyList(), moved)
        assertTrue(now.search("correction").any { it.item.id == "typing.hurried_correct" }, titles("correction").toString())
    }

    @Test
    fun confusedWordsAndGrammarFindTheirSwitches() {
        for (q in listOf("we're or were", "then or than", "lose or loose", "affect or effect", "confused words")) {
            assertEquals("typing.pairs_by_sentence", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("light grammar", "an apple", "should of", "alot", "doubled word")) {
            assertEquals("typing.light_grammar", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("grammar").any { it.item.id == "typing.light_grammar" }, titles("grammar").toString())
        // the German and French pairs
        for (q in listOf("das or dass", "quant à", "son or sont", "seid or seit", "french pairs", "german pairs")) {
            assertEquals("typing.pairs_de_fr", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        // the words that found its or it's before still find it first
        assertEquals("typing.its_by_sentence", index().search("its or it's").firstOrNull()?.item?.id, titles("its or it's").toString())
        assertEquals("typing.fix_apostrophes", index().search("apostrophe").firstOrNull()?.item?.id, titles("apostrophe").toString())
    }

    @Test
    fun shortSwipedWordsFindTheShortWordsSwitch() {
        for (q in listOf("short words", "better short words", "short swiped words")) {
            assertEquals("gestures.swipe_short_words", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("swipe accuracy", "two letter words", "short swipe")) {
            assertTrue(index().search(q).any { it.item.id == "gestures.swipe_short_words" }, "$q: ${titles(q)}")
        }
        // the words that found the sharper matching still find it first
        assertEquals("gestures.swipe_sharper", index().search("doubled letters").firstOrNull()?.item?.id, titles("doubled letters").toString())
    }

    @Test
    fun theWordsBeforeASwipeFindTheModelContextSwitch() {
        for (q in listOf("two words before", "next-word model swipe", "better suggestions swipe")) {
            assertEquals("gestures.swipe_model_context", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("swipe accuracy", "wrong swiped word", "previous words")) {
            assertTrue(index().search(q).any { it.item.id == "gestures.swipe_model_context" }, "$q: ${titles(q)}")
        }
        // the words that found the switches next to it still find them first
        assertEquals("gestures.swipe_long_words", index().search("long words").firstOrNull()?.item?.id, titles("long words").toString())
    }

    @Test
    fun swipeThroughEveryKeyIsFound() {
        for (q in listOf("swipe through every key", "inscript swipe", "matra", "virama")) {
            assertEquals("gestures.swipe_indic_keys", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("glide typing").any { it.item.id == "gestures.swipe_indic_keys" }, titles("glide typing").toString())
        // the words that found the switches next to it still find them first
        assertEquals("gestures.swipe_learn_offset", index().search("learn where you swipe").firstOrNull()?.item?.id, titles("learn where you swipe").toString())
        assertEquals("gestures.swipe_record", index().search("record swipes").firstOrNull()?.item?.id, titles("record swipes").toString())
    }

    @Test
    fun elidedWordsInOneSwipeIsFound() {
        for (q in listOf("elided words", "elision", "glued words")) {
            assertEquals("gestures.swipe_elisions", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        // the words that found the switches next to it still find them first
        assertEquals("gestures.swipe_learn_offset", index().search("learn where you swipe").firstOrNull()?.item?.id, titles("learn where you swipe").toString())
        assertEquals("gestures.swipe_record", index().search("record swipes").firstOrNull()?.item?.id, titles("record swipes").toString())
        assertEquals("typing.fix_apostrophes", index().search("fix missing apostrophes").firstOrNull()?.item?.id, titles("fix missing apostrophes").toString())
    }

    @Test
    fun swipeWordChoiceAndOffsetAreFound() {
        for (q in listOf("word choice", "sharper word choice", "swipe ranking")) {
            assertEquals("gestures.swipe_word_choice", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("learn where you swipe", "swipe offset", "swipe calibration", "swipe lands low")) {
            assertEquals("gestures.swipe_learn_offset", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("swipe accuracy", "wrong swiped word")) {
            assertTrue(index().search(q).any { it.item.id == "gestures.swipe_word_choice" }, "$q: ${titles(q)}")
        }
        assertTrue(index().search("swipe accuracy").any { it.item.id == "gestures.swipe_learn_offset" }, titles("swipe accuracy").toString())
        // the words that found the switches before them still find them first
        assertEquals("gestures.swipe_long_words", index().search("long words").firstOrNull()?.item?.id, titles("long words").toString())
        assertEquals("gestures.swipe_record", index().search("record swipes").firstOrNull()?.item?.id, titles("record swipes").toString())
        assertEquals("typing.learn_touch", index().search("learn how you type").firstOrNull()?.item?.id, titles("learn how you type").toString())
    }

    @Test
    fun longSwipedWordsFindTheLongWordsSwitch() {
        for (q in listOf("long words", "better long words", "long swiped words")) {
            assertEquals("gestures.swipe_long_words", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("swipe accuracy", "long swipe", "longer words")) {
            assertTrue(index().search(q).any { it.item.id == "gestures.swipe_long_words" }, "$q: ${titles(q)}")
        }
        // the words that found the switches before it still find them first
        assertEquals("gestures.swipe_short_words", index().search("short words").firstOrNull()?.item?.id, titles("short words").toString())
        assertEquals("gestures.swipe_sharper", index().search("doubled letters").firstOrNull()?.item?.id, titles("doubled letters").toString())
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
    fun theFloatingKeyboardIsFoundByWhatPeopleCallIt() {
        for (q in listOf("floating keyboard", "float", "move keyboard", "drag keyboard", "undock", "resize keyboard", "movable")) {
            assertTrue("Floating keyboard" in titles(q).take(3), "$q: ${titles(q)}")
        }
        assertEquals("Floating keyboard", titles("floating keyboard").first())
        assertTrue("Reset position and size" in titles("reset position").take(3), titles("reset position").toString())
        // one-handed mode is still found by its own words
        assertEquals("One-handed mode", titles("one-handed mode").first())
    }

    @Test
    fun theBeforeUnlockSwitchIsFoundByWhatPeopleCallIt() {
        val title = "Work before first unlock after a restart"
        for (q in listOf("lock screen", "before unlock", "direct boot", "restart", "reboot", "first unlock", "locked")) {
            assertTrue(title in titles(q).take(3), "$q: ${titles(q)}")
        }
        assertEquals(title, titles("work before first unlock").first())
    }

    @Test
    fun theDigitsOnTheTopRowAreFoundByWhatPeopleCallThem() {
        for (q in listOf("numbers on keys", "small numbers", "hide numbers", "top row numbers", "digits on keys")) {
            assertTrue("Show numbers on the top row" in titles(q).take(3), "$q: ${titles(q)}")
        }
        assertEquals("Show numbers on the top row", titles("show numbers on the top row").first())
        // and the number row is still found by its own words
        assertTrue("Number row" in titles("digits"))
        assertEquals("Number row", titles("number row").first())
    }

    @Test
    fun theCurrentNamesStillFindThemselvesFirst() {
        for (e in SettingsRegistry.entries.filter { it.searchable && offeredByThisBuild(it, context) }) {
            val title = context.getString(e.title)
            val hits = titles(title)
            assertTrue(title in hits.take(3), "searching for '$title' (${e.id}) did not put it in the first three: ${hits.take(5)}")
        }
    }

    @Test
    fun everySearchableEntryCanBeFoundByAWordOfItsTitle() {
        val idx = index()
        for (e in SettingsRegistry.entries.filter { it.searchable && offeredByThisBuild(it, context) }) {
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
        // the language names people type are English ones ("french"), the layout names are native ("Français")
        assertEquals("Français (AZERTY)", idx.search("french").first().item.title)
        assertEquals("Français (AZERTY)", idx.search("azerty").first { it.item.id.startsWith("layout.") }.item.title)
    }

    private fun realLayouts() = io.github.namanwtf.kaon.keyboard.LayoutRepository(io.github.namanwtf.kaon.keyboard.AssetLayoutSource(context.assets)).languages()

    @Test
    fun everyLanguageIsFoundByItsEnglishNameAsWellAsItsOwn() {
        val layouts = realLayouts()
        assertTrue(layouts.size > 20, "the layouts were not read: $layouts")
        val idx = index(layouts = layouts)
        val expected = mapOf("french" to "fr_azerty", "german" to "de_qwertz", "spanish" to "es_qwerty", "russian" to "ru_jcuken", "arabic" to "ar_standard", "hindi" to "hi_inscript", "greek" to "el_greek", "hebrew" to "he_standard", "ukrainian" to "uk_jcuken", "turkish" to "tr_q", "polish" to "pl_qwerty", "dutch" to "nl_qwerty", "swedish" to "sv_qwerty", "portuguese" to "pt_qwerty", "italian" to "it_qwerty")
        for ((word, id) in expected) {
            val hits = idx.search(word, limit = 50).map { it.item.id }
            assertTrue("layout.$id" in hits, "'$word' does not find the layout $id: $hits")
        }
        // and by the name the layout shows
        assertTrue(idx.search("deutsch").first().item.id == "layout.de_qwertz")
        assertTrue(idx.search("francais").first().item.id == "layout.fr_azerty")
    }

    @Test
    fun theWordLanguageDoesNotAnswerWithEveryLayout() {
        val idx = index(layouts = realLayouts())
        val layoutHits = idx.search("language", limit = 100).count { it.item.id.startsWith("layout.") }
        assertEquals(0, layoutHits, "generic words belong to the Languages entry, not to thirty near-identical layouts")
        assertTrue(idx.find("language").total < SettingsIndex.MAX_RESULTS, "'language' should not hit the cap of ${SettingsIndex.MAX_RESULTS}")
    }

    @Test
    fun aQuestionFindsTheSettingItAsksAbout() {
        assertTrue(titles("turn off vibration").take(3).containsAll(listOf("Vibrate on key press", "Vibration strength")), "the switch and its strength: ${titles("turn off vibration")}")
        assertEquals("Theme", titles("how to change the theme").first())
        assertTrue("Key height" in titles("make the keyboard taller please"))
        assertTrue("Vibrate on key press" in titles("vibrate zzzzzz"), "a word that means nothing here does not hide the answer")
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

    @Test
    fun translateFindsTheTranslationScreenAndItsButton() {
        assertTrue(index().search("hindi to english").any { it.item.id == "page.translation" }, titles("hindi to english").toString())
        for (q in listOf("translation", "translator", "offline translation")) {
            assertEquals("page.translation", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        // "translate" is the button's own word: the button, then its screen
        assertEquals(listOf("translation.button", "page.translation"), index().search("translate").take(2).map { it.item.id }, titles("translate").toString())
        assertEquals("translation.button", index().search("translate button").firstOrNull()?.item?.id, titles("translate button").toString())
        assertTrue(index().search("download language").any { it.item.id == "translation.languages" }, titles("download language").toString())
    }

    /** Writing help (docs/WRITING_HELP.md): its screen by the words people use, its button by its own name. */
    @Test
    fun writingHelpIsFoundByTheWordsPeopleUse() {
        for (q in listOf("writing help", "proofread", "grammar", "rewrite")) {
            assertTrue(index().search(q).take(3).any { it.item.id == "page.writing" || it.item.id == "writing.button" }, "$q: ${titles(q)}")
        }
        assertEquals("writing.button", index().search("writing help button").firstOrNull()?.item?.id, titles("writing help button").toString())
        assertTrue(index().search("download writing help").any { it.item.id == "writing.download" }, titles("download writing help").toString())
        assertEquals("writing.show_changes", index().search("show what changed").firstOrNull()?.item?.id, titles("show what changed").toString())
        assertTrue(index().search("try again").take(3).any { it.item.id == "writing.try_again" }, titles("try again").toString())
        assertTrue(index().search("selected text").take(3).any { it.item.id == "writing.selection_first" }, titles("selected text").toString())
        assertTrue(index().search("check suggestions").take(3).any { it.item.id == "writing.check_suggestions" }, titles("check suggestions").toString())
        assertTrue(index().search("before the download").take(3).any { it.item.id == "writing.before_download" }, titles("before the download").toString())
    }

    /** Stickers (docs/STICKERS.md): the screen by the words people use, the switch and the pack by their own. */
    @Test
    fun stickersAreFoundByTheWordsPeopleUse() {
        for (q in listOf("stickers", "sticker pack", "gif")) {
            assertTrue(index().search(q).take(3).any { it.item.id.startsWith("page.stickers") || it.item.id.startsWith("stickers.") }, "$q: ${titles(q)}")
        }
        assertEquals("stickers.switch", index().search("stickers tab").firstOrNull()?.item?.id, titles("stickers tab").toString())
        assertTrue(index().search("download stickers").any { it.item.id == "stickers.download" }, titles("download stickers").toString())
        assertTrue(index().search("my stickers").any { it.item.id == "stickers.own" }, titles("my stickers").toString())
    }

    /** The "Better suggestions" downloads (docs/PREDICTION_PACKS.md): found by their title and the words people use. */
    @Test
    fun betterSuggestionsIsFoundByTheWordsPeopleUse() {
        for (q in listOf("better suggestions", "prediction pack", "better predictions", "next-word model")) {
            assertTrue(index().search(q).take(3).any { it.item.id == "typing.better_suggestions" }, "$q: ${titles(q)}")
        }
    }

    @Test
    fun theWhileDictatingSwitchesAreFoundByTheWordsPeopleUse() {
        for (q in listOf("stop button", "recording indicator", "stop dictating")) {
            assertEquals("voice.stop_button", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("keep the screen on", "screen timeout", "screen turns off")) {
            assertEquals("voice.keep_screen_on", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("interrupted", "lost words", "power button")) {
            assertEquals("voice.keep_interrupted", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        // no voice rows where voice typing is not offered
        assertTrue(index(voice = false).search("stop button").none { it.item.id.startsWith("voice.") })
        // the words that found the voice switches before still find them first
        assertEquals("voice.quiet_speech", index().search("hear quieter speech").firstOrNull()?.item?.id, titles("hear quieter speech").toString())
    }

    @Test
    fun recordingSwipesFindsTheRecordSwitch() {
        for (q in listOf("record swipes", "record my swipes", "share swipes", "export swipes", "swipe data")) {
            assertEquals("gestures.swipe_record", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("delete swipes").any { it.item.id == "gestures.swipe_record" }, titles("delete swipes").toString())
        assertEquals("gestures.swipe_long_words", index().search("long words").firstOrNull()?.item?.id, titles("long words").toString())
    }

    @Test
    fun theWordAfterFindsTheNextWordSwitch() {
        for (q in listOf("fix the word before", "following word", "swiped pair")) {
            assertEquals("typing.pairs_word_after", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertEquals("typing.pairs_by_sentence", index().search("lose or loose").firstOrNull()?.item?.id, titles("lose or loose").toString())
    }

    @Test
    fun theJapaneseAndChineseSwitchesAreFoundByTheWordsPeopleUse() {
        for (q in listOf("learn conversions", "kanji order", "remember my choice kanji")) {
            assertEquals("languages.cjk_learn", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("pinyin initials", "jianpin", "chinese apostrophe")) {
            assertEquals("languages.zh_shortcuts", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
    }

    @Test
    fun telexAndThePacksNextWordSwitchAreFoundByTheWordsPeopleUse() {
        for (q in listOf("telex", "vietnamese tones", "unikey")) {
            assertEquals("languages.vietnamese_telex", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        for (q in listOf("next word downloaded languages", "welsh next word", "language packs next word")) {
            assertEquals("typing.next_word_pack_languages", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
    }

    @Test
    fun theLanguageMixIsFoundByTheWordsPeopleUse() {
        for (q in listOf("suggest in all my languages", "all my languages", "type in two languages", "spanglish")) {
            assertEquals("languages.mix_languages", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
    }

    @Test
    fun clipboardHistoryFindsItsSwitch() {
        for (q in listOf("clipboard history", "clipboard manager", "copy history")) {
            assertEquals("privacy.clipboard_history", index().search(q).firstOrNull()?.item?.id, "$q: ${titles(q)}")
        }
        assertTrue(index().search("clipboard").any { it.item.id == "privacy.clipboard_history" }, titles("clipboard").toString())
    }

    @Test
    fun theWordsAsISpeakSwitchAndTheAccurateVoiceAreFoundByTheWordsPeopleUse() {
        for (q in listOf("show words as i speak", "type as i speak", "live typing", "words in the text box")) {
            assertTrue(index().search(q).take(3).any { it.item.id == "voice.live_in_text" }, "$q: ${titles(q)}")
        }
        for (q in listOf("more accurate voice", "better recognition", "bigger voice model", "misheard words")) {
            assertTrue(index().search(q).take(3).any { it.item.id == "voice.accurate" }, "$q: ${titles(q)}")
        }
        assertTrue(index(voice = false).search("type as i speak").none { it.item.id.startsWith("voice.") })
    }

    @Test
    fun theVoiceDownloadsAreFoundByTheWordsPeopleUse() {
        for (q in listOf("voice pack", "voice packs", "use voice packs")) {
            assertTrue(index().search(q).take(3).any { it.item.id == "voice.packs" }, "$q: ${titles(q)}")
        }
        for (q in listOf("speech model", "remove speech model")) {
            assertTrue(index().search(q).take(3).any { it.item.id == "voice.speech_model" }, "$q: ${titles(q)}")
        }
        for (q in listOf("download voice typing", "offline voice")) {
            assertTrue(index().search(q).take(3).any { it.item.id == "voice.languages" }, "$q: ${titles(q)}")
        }
    }
}


/** Fallback matching, filler words, folding and the size of a result, on small made-up items. */
class SettingsIndexQueryTest {
    private fun ids(index: SettingsIndex, q: String) = index.search(q).map { it.item.id }

    @Test
    fun whenNoRowMatchesEveryWordTheRowsThatMatchTheMostWordsAreReturned() {
        val index = SettingsIndex(listOf(item("x", "Key theme"), item("y", "Key height"), item("z", "Theme")))
        assertEquals(listOf("x"), ids(index, "key theme"), "a row that matches both words beats rows that match one")
        assertEquals(listOf("x"), ids(index, "key theme zzzz"), "a word that matches nothing is skipped")
        assertEquals(listOf("z", "x"), ids(index, "theme zzzz"), "rows with the one word that matches, the shorter title first")
        assertEquals(emptyList(), ids(index, "zzzz qqqq"))
    }

    @Test
    fun fillerWordsAreLeftOutUnlessNothingElseWasTyped() {
        val index = SettingsIndex(listOf(item("v", "Vibration", null, "buzz"), item("o", "Turn off the lights")))
        assertEquals(listOf("v"), ids(index, "how do I turn off vibration"))
        assertEquals(listOf("o"), ids(index, "turn off"), "only filler words: they are taken as typed")
        assertEquals(listOf("v"), ids(index, "the buzz"))
        assertEquals(listOf("a", "the", "to"), SettingsIndex.searchTerms("a the to"))
    }

    @Test
    fun theTotalIsReportedWhenTheListIsCut() {
        val index = SettingsIndex((1..40).map { item("l$it", "Layout $it") })
        val r = index.find("layout", limit = 30)
        assertEquals(30, r.hits.size)
        assertEquals(40, r.total)
        assertEquals(40, index.find("layout", limit = Int.MAX_VALUE).hits.size)
        assertEquals(0, index.find("   ").total)
    }

    @Test
    fun lettersThatAreNotAccentsFoldToThePlainLetter() {
        assertEquals("soren lodz dorde strase", SettingsIndex.fold("Søren Łódź Đorđe Straße"))
        assertEquals("aoo", SettingsIndex.fold("æœø"))
        val index = SettingsIndex(listOf(item("a", "Søren"), item("b", "Łódź")))
        assertEquals(listOf("a"), ids(index, "soren"))
        assertEquals(listOf("b"), ids(index, "lodz"))
    }

    @Test
    fun aWordWithCombiningMarksIsOneWord() {
        // Devanagari vowel signs and the virama, Arabic diacritics: not letters on their own, but part of the word before them
        val hindi = "हिन्दी"
        val arabic = "عَرَبِيّ"
        assertEquals(listOf(hindi), SettingsIndex.terms(hindi))
        assertEquals(listOf(arabic), SettingsIndex.terms(arabic))
        assertEquals(listOf(hindi, "typing"), SettingsIndex.terms("$hindi, typing"))
        val index = SettingsIndex(listOf(item("h", hindi), item("t", "Typing")))
        assertEquals(listOf("h"), ids(index, hindi))
        assertEquals(listOf("h"), ids(index, "हिन्"), "half a word still finds it")
    }

    @Test
    fun aVeryLongQueryIsCut() {
        assertEquals(SettingsIndex.MAX_QUERY, SettingsIndex.terms("a".repeat(500)).single().length)
        assertEquals(6, SettingsIndex.terms((1..30).joinToString(" ") { "w$it" }).size)
    }
}
