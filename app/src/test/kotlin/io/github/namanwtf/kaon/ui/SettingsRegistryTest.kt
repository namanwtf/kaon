package io.github.namanwtf.kaon.ui

import android.content.Context
import java.io.File
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingGroups
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The registry is the one list behind settings search: it has to be complete, consistent and readable. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsRegistryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val entries = SettingsRegistry.entries

    @Test
    fun idsAreUniqueAndLookLikeScreenDotName() {
        val ids = entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "duplicate ids: ${ids.groupBy { it }.filterValues { it.size > 1 }.keys}")
        for (id in ids) assertTrue(Regex("[a-z][a-z0-9]*\\.[a-z0-9_]+").matches(id), "id '$id' is not screen.name (lower case, digits and underscores)")
    }

    @Test
    fun everyPreferenceKeyHasExactlyOneEntryAndEveryEntryKeyExists() {
        val keys = entries.mapNotNull { it.prefKey }
        assertEquals(keys.size, keys.toSet().size, "a preference key is on two entries")
        for (key in KaonPrefs.Keys.ALL) assertTrue(key in keys, "KaonPrefs key '$key' has no entry in SettingsRegistry (add one line, see its KDoc)")
        // the keys of the settings app's own preferences are found the way PrefControlCoverageTest finds them: a new one needs no edit here
        val known = KaonPrefs.Keys.ALL.toSet() + uiPrefKeys()
        for (key in keys) assertTrue(key in known, "the registry names the key '$key', which no preference class defines")
    }

    @Test
    fun everyTextTheRegistryNamesExistsAndSaysSomething() {
        for (e in entries) {
            val res = listOfNotNull(e.title, e.summary, e.keywords, e.anchor)
            for (r in res) assertTrue(context.getString(r).isNotBlank(), "${e.id}: empty text ${context.resources.getResourceEntryName(r)}")
        }
    }

    @Test
    fun synonymListsAreCleanLowerCaseAndNotRepeatedWithinAnEntry() {
        for (e in entries) {
            val raw = e.keywords?.let { context.getString(it) } ?: continue
            val words = raw.split(',').map { it.trim() }
            for (w in words) {
                assertTrue(w.isNotEmpty(), "${e.id}: empty synonym in '$raw'")
                assertEquals(w.lowercase(), w, "${e.id}: synonym '$w' is not lower case")
            }
            assertEquals(words.size, words.toSet().size, "${e.id}: a synonym is repeated: $raw")
        }
    }

    @Test
    fun everyScreenHasAPageEntryAndNoPageOpensTwice() {
        val pages = entries.filter { it.kind == SettingEntry.Kind.PAGE }
        val routes = pages.map { it.route }
        assertEquals(routes.size, routes.toSet().size, "two page entries for one screen")
        for (r in Route.entries) {
            if (r == Route.HOME || r == Route.ONBOARDING || r == Route.SEARCH) continue
            assertTrue(r in routes, "screen $r has no page entry, so search cannot open it")
        }
    }

    @Test
    fun theTextToScrollToIsUniqueOnEachScreen() {
        // the jump finds the row by its text, so two rows of one screen with the same text would both be taken
        val seen = HashMap<String, String>()
        for (e in entries) {
            val res = e.anchorRes ?: continue
            val key = "${e.route}|${context.getString(res)}"
            val other = seen.put(key, e.id)
            assertTrue(other == null || other == e.id, "${e.id} and $other both scroll to '${context.getString(res)}' on ${e.route}")
        }
    }

    @Test
    fun revealedByRefersToASwitchOnTheSameScreen() {
        for (e in entries) {
            val r = e.revealedBy ?: continue
            val parent = assertNotNull(SettingsRegistry.byId(r.parentId), "${e.id}: unknown parent ${r.parentId}")
            assertEquals(e.route, parent.route, "${e.id}: the switch that reveals it is on another screen")
            assertEquals(parent.group, e.group, "${e.id}: it and its switch are in different groups")
        }
    }

    @Test
    fun groupsNamedByEntriesExist() {
        val declared = SettingGroups::class.java.declaredFields.filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(null) as String }.toSet()
        for (e in entries) e.group?.let { assertTrue(it in declared, "${e.id}: unknown group '$it'") }
    }

    /** The gesture rows of 0.1.6, whose one-line descriptions say in plain words what the gesture does (a real sentence each). */
    private val plainWordGestureIds = setOf(
        "gestures.swipe_typing", "gestures.flick", "gestures.flick_hints", "gestures.symbols", "gestures.trackpad",
        "gestures.delete", "gestures.undo", "gestures.trackpad_hold",
    )

    @Test
    fun everyDescriptionIsRealText() {
        for (e in entries) {
            val summary = e.summary?.let { context.getString(it) } ?: continue
            assertTrue(summary.isNotBlank() && !summary.contains("TODO"), "${e.id}: the description '$summary' is empty or unfinished")
            // a screen's subtitle on Home is a list of what is inside ("Capitals, corrections") and a button may say a web address
            if (e.kind == SettingEntry.Kind.SETTING) assertTrue(summary.trim().last() in ".!?…", "${e.id}: the description '$summary' does not end like a sentence")
        }
    }

    @Test
    fun theGestureRowsOfThisVersionSayInPlainWordsWhatTheyDo() {
        // only the rows listed above: a gesture another feature adds is held to the rule above, not to a length
        for (id in plainWordGestureIds) {
            val e = assertNotNull(SettingsRegistry.byId(id), "$id is gone from the registry")
            val summary = e.summary?.let { context.getString(it) }
            assertTrue(summary != null && summary.length >= 30, "$id: the description under the gesture is missing or too short to say what it does")
        }
    }

    @Test
    fun theBeforeUnlockSwitchIsOnThePrivacyScreen() {
        val e = assertNotNull(SettingsRegistry.byId("privacy.before_unlock"), "the before-unlock switch has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.PRIVACY, e.route)
        assertEquals(KaonPrefs.Keys.WORK_BEFORE_UNLOCK, e.prefKey)
        assertEquals("Work before first unlock after a restart", context.getString(e.title))
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue("look" in summary && "layout" in summary, "the help says only the look and layout are kept: $summary")
        assertEquals(null, e.revealedBy)
        assertEquals(null, e.group)
        val ids = entries.map { it.id }
        assertEquals(ids.indexOf("privacy.clipboard_suggest") + 1, ids.indexOf("privacy.before_unlock"), "with the other privacy switches")
    }

    @Test
    fun theSpellCheckerLearnedWordsSwitchIsOnThePrivacyScreenAndSaysWhatAppsCouldTell() {
        val e = assertNotNull(SettingsRegistry.byId("privacy.spell_accept_learned"), "the spell checker switch has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.PRIVACY, e.route)
        assertEquals(KaonPrefs.Keys.SPELL_ACCEPT_LEARNED, e.prefKey)
        assertEquals("Spell checker: accept my learned words", context.getString(e.title))
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue("app" in summary && "could" in summary && "taught" in summary, "the help says apps could tell a taught word: $summary")
        assertTrue("never" in summary && "suggestions" in summary, "and that learned words are never suggested: $summary")
        assertEquals(null, e.revealedBy)
        assertEquals(null, e.group)
        val ids = entries.map { it.id }
        assertEquals(ids.indexOf("privacy.before_unlock") + 1, ids.indexOf("privacy.spell_accept_learned"), "with the other privacy switches")
    }

    @Test
    fun theTopRowNumbersSitNextToTheNumberRowOnTheTypingScreen() {
        val e = assertNotNull(SettingsRegistry.byId("typing.top_row_numbers"), "the top row numbers have no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.TYPING, e.route)
        assertEquals(KaonPrefs.Keys.TOP_ROW_NUMBER_HINTS, e.prefKey)
        assertEquals("Show numbers on the top row", context.getString(e.title))
        // dimmed while the number row is on, never hidden: no switch reveals it and no folded group holds it
        assertEquals(null, e.revealedBy)
        assertEquals(null, e.group)
        val ids = entries.map { it.id }
        assertEquals(ids.indexOf("typing.number_row") + 1, ids.indexOf("typing.top_row_numbers"), "right after the number row")
    }

    @Test
    fun fixingMissingApostrophesIsATypingSwitchWithItsKey() {
        val e = assertNotNull(SettingsRegistry.byId("typing.fix_apostrophes"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.FIX_APOSTROPHES, e.prefKey)
        assertEquals(Route.TYPING, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        // right after the other auto-correct switches on its screen
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        assertTrue(typing.indexOf("typing.fix_apostrophes") > typing.indexOf("typing.careful_correct"), "$typing")
    }

    @Test
    fun theFloatingKeyboardSitsAfterOneHandedModeWithItsResetRevealedByIt() {
        val e = assertNotNull(SettingsRegistry.byId("appearance.floating"), "the floating keyboard has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.APPEARANCE, e.route)
        assertEquals(KaonPrefs.Keys.FLOATING_KEYBOARD, e.prefKey)
        assertEquals("Floating keyboard", context.getString(e.title))
        assertEquals(null, e.revealedBy)
        assertEquals(null, e.group)
        val reset = assertNotNull(SettingsRegistry.byId("appearance.floating_place"), "the place of the floating keyboard has no registry line")
        assertEquals(KaonPrefs.Keys.FLOATING_PLACE, reset.prefKey)
        assertEquals(Route.APPEARANCE, reset.route)
        assertEquals("Reset position and size", context.getString(reset.title))
        assertEquals("appearance.floating", reset.revealedBy?.parentId, "shown while the keyboard floats")
        val ids = entries.map { it.id }
        assertEquals(ids.indexOf("appearance.side") + 1, ids.indexOf("appearance.floating"), "after one-handed mode and its side")
        assertEquals(ids.indexOf("appearance.floating") + 1, ids.indexOf("appearance.floating_place"))
    }

    @Test
    fun fixingApostrophesInSwipedWordsIsATypingSwitchRightAfterIt() {
        val e = assertNotNull(SettingsRegistry.byId("typing.fix_apostrophes_swipe"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.FIX_APOSTROPHES_SWIPE, e.prefKey)
        assertEquals(Route.TYPING, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("swipe" in summary.lowercase(), "and that it needs swipe typing: $summary")
        // right under "Fix missing apostrophes"
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        assertEquals(typing.indexOf("typing.fix_apostrophes") + 1, typing.indexOf("typing.fix_apostrophes_swipe"), "$typing")
    }

    @Test
    fun betterShortWordsIsAGesturesSwitchRightAfterSharperMatching() {
        val e = assertNotNull(SettingsRegistry.byId("gestures.swipe_short_words"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.SWIPE_SHORT_WORDS, e.prefKey)
        assertEquals(Route.GESTURES, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        // right under "Sharper swipe matching"
        val gestures = entries.filter { it.route == Route.GESTURES }.map { it.id }
        assertEquals(gestures.indexOf("gestures.swipe_sharper") + 1, gestures.indexOf("gestures.swipe_short_words"), "$gestures")
    }

    @Test
    fun theWordsBeforeWithBetterSuggestionsIsAGesturesSwitchRightAfterTheSentenceContext() {
        val e = assertNotNull(SettingsRegistry.byId("gestures.swipe_model_context"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.SWIPE_MODEL_CONTEXT, e.prefKey)
        assertEquals(Route.GESTURES, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("Better suggestions" in summary, "the description names the download it needs: $summary")
        // right under "Pick swiped words by the sentence"
        val gestures = entries.filter { it.route == Route.GESTURES }.map { it.id }
        assertEquals(gestures.indexOf("gestures.swipe_context") + 1, gestures.indexOf("gestures.swipe_model_context"), "$gestures")
        assertEquals(gestures.indexOf("gestures.swipe_model_context") + 1, gestures.indexOf("gestures.swipe_sharper"), "$gestures")
    }

    @Test
    fun betterLongWordsIsAGesturesSwitchRightAfterShortWords() {
        val e = assertNotNull(SettingsRegistry.byId("gestures.swipe_long_words"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.SWIPE_LONG_WORDS, e.prefKey)
        assertEquals(Route.GESTURES, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        // right under "Better short words"
        val gestures = entries.filter { it.route == Route.GESTURES }.map { it.id }
        assertEquals(gestures.indexOf("gestures.swipe_short_words") + 1, gestures.indexOf("gestures.swipe_long_words"), "$gestures")
    }

    @Test
    fun sharperWordChoiceAndLearnWhereYouSwipeAreGesturesSwitchesRightAfterLongWords() {
        val choice = assertNotNull(SettingsRegistry.byId("gestures.swipe_word_choice"), "the setting is gone from the registry")
        val offset = assertNotNull(SettingsRegistry.byId("gestures.swipe_learn_offset"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.SWIPE_WORD_CHOICE, choice.prefKey)
        assertEquals(KaonPrefs.Keys.SWIPE_LEARN_OFFSET, offset.prefKey)
        for (e in listOf(choice, offset)) {
            assertEquals(Route.GESTURES, e.route)
            assertEquals(SettingEntry.Kind.SETTING, e.kind)
            val summary = context.getString(assertNotNull(e.summary))
            assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        }
        val learn = context.getString(assertNotNull(offset.summary))
        assertTrue("encrypted" in learn && "private fields" in learn, "the description says where it is kept and where it never learns: $learn")
        // right under "Better long words", in this order, then "Record my swipes"
        val gestures = entries.filter { it.route == Route.GESTURES }.map { it.id }
        assertEquals(gestures.indexOf("gestures.swipe_long_words") + 1, gestures.indexOf("gestures.swipe_word_choice"), "$gestures")
        assertEquals(gestures.indexOf("gestures.swipe_word_choice") + 1, gestures.indexOf("gestures.swipe_learn_offset"), "$gestures")
    }

    @Test
    fun itsBySentenceIsATypingSwitchRightAfterTheSwipedApostrophes() {
        val e = assertNotNull(SettingsRegistry.byId("typing.its_by_sentence"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.ITS_BY_SENTENCE, e.prefKey)
        assertEquals(Route.TYPING, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("it's" in summary && "its" in summary, "and what it picks between: $summary")
        // right under "Also for swiped words"
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        assertEquals(typing.indexOf("typing.fix_apostrophes_swipe") + 1, typing.indexOf("typing.its_by_sentence"), "$typing")
    }

    @Test
    fun thePairsAndGrammarSwitchesAreTypingSwitchesRightAfterItsOrIts() {
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        for ((id, key) in listOf("typing.pairs_by_sentence" to KaonPrefs.Keys.PAIRS_BY_SENTENCE, "typing.light_grammar" to KaonPrefs.Keys.LIGHT_GRAMMAR)) {
            val e = assertNotNull(SettingsRegistry.byId(id), "$id is gone from the registry")
            assertEquals(key, e.prefKey)
            assertEquals(Route.TYPING, e.route)
            assertEquals(SettingEntry.Kind.SETTING, e.kind)
            val summary = context.getString(assertNotNull(e.summary))
            assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
            assertTrue("spell checker" in summary, "and that the spell checker follows it: $summary")
        }
        assertTrue("we're" in context.getString(SettingsRegistry.byId("typing.pairs_by_sentence")!!.summary!!))
        assertTrue("a lot" in context.getString(SettingsRegistry.byId("typing.light_grammar")!!.summary!!))
        // right under "Pick its or it's by the sentence", in this order
        assertEquals(typing.indexOf("typing.its_by_sentence") + 1, typing.indexOf("typing.pairs_by_sentence"), "$typing")
        assertEquals(typing.indexOf("typing.pairs_by_sentence") + 1, typing.indexOf("typing.pairs_de_fr"), "$typing")
        // with "Let the next word fix a swiped pair" (after 0.1.33) between them, as it belongs to the pairs
        assertEquals(typing.indexOf("typing.pairs_de_fr") + 2, typing.indexOf("typing.light_grammar"), "$typing")
    }

    @Test
    fun theGermanAndFrenchPairsSwitchIsATypingSwitchRightAfterThePairs() {
        val e = assertNotNull(SettingsRegistry.byId("typing.pairs_de_fr"), "typing.pairs_de_fr is gone from the registry")
        assertEquals(KaonPrefs.Keys.PAIRS_DE_FR, e.prefKey)
        assertEquals(Route.TYPING, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("spell checker" in summary, "and that the spell checker follows it: $summary")
        assertTrue("quant à" in summary && "für das" in summary, "and gives examples of both languages: $summary")
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        assertEquals(typing.indexOf("typing.pairs_by_sentence") + 1, typing.indexOf("typing.pairs_de_fr"), "$typing")
    }

    @Test
    fun theStrongCorrectionSwitchIsATypingSwitchRightAfterWhereYouTap() {
        val e = assertNotNull(SettingsRegistry.byId("typing.strong_correct"), "typing.strong_correct is gone from the registry")
        assertEquals(KaonPrefs.Keys.STRONG_CORRECTION, e.prefKey)
        assertEquals(Route.TYPING, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("of the" in summary, "and names the missed space: $summary")
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        assertEquals(typing.indexOf("typing.spatial_correct") + 1, typing.indexOf("typing.strong_correct"), "$typing")
    }

    @Test
    fun theHurriedCorrectionSwitchIsATypingSwitchRightAfterCatchSlips() {
        val e = assertNotNull(SettingsRegistry.byId("typing.hurried_correct"), "typing.hurried_correct is gone from the registry")
        assertEquals(KaonPrefs.Keys.HURRIED_CORRECTION, e.prefKey)
        assertEquals(Route.TYPING, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("0.1.39" in summary, "and which version off is: $summary")
        assertTrue("German" in summary, "and names the German nouns: $summary")
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        assertEquals(typing.indexOf("typing.strong_correct") + 1, typing.indexOf("typing.hurried_correct"), "$typing")
    }

    // ---- the registry files ----

    private fun registryFiles() = File(repoRoot(), "app/src/main/kotlin/io/github/namanwtf/kaon/ui/state/registry").listFiles { f -> f.name.endsWith("Entries.kt") }!!.toList()

    @Test
    fun everyLineOfTheRegistryPassesItsArgumentsByName() {
        val files = registryFiles()
        assertTrue(files.size >= 9, "found ${files.size} registry files: do the tests run in the module directory?")
        val bad = ArrayList<String>()
        for (f in files) for ((n, line) in f.readLines().withIndex()) {
            val l = line.trim()
            if (!Regex("^(setting|page|action)\\(").containsMatchIn(l)) continue
            for (name in listOf("id", "route", "title", "summary", "keywords")) if (!Regex("[(,]\\s*$name\\s*=").containsMatchIn(l)) bad += "${f.name}:${n + 1} does not pass $name by name"
            if (l.startsWith("setting(") && !Regex(",\\s*key\\s*=").containsMatchIn(l)) bad += "${f.name}:${n + 1} does not pass key by name"
        }
        assertTrue(bad.isEmpty(), "two string resources are both plain Ints: pass them by name so that they cannot be swapped:\n" + bad.joinToString("\n"))
    }

    @Test
    fun everyRegistryFileIsListedInTheRegistry() {
        val registry = File(repoRoot(), "app/src/main/kotlin/io/github/namanwtf/kaon/ui/state/SettingsRegistry.kt").readText()
        val listed = withoutKotlinComments(registry)
        for (f in registryFiles()) {
            val names = Regex("internal val (\\w+): List<SettingEntry>").findAll(f.readText()).map { it.groupValues[1] }.toList()
            assertTrue(names.isNotEmpty(), "${f.name} defines no list of entries")
            for (n in names) assertTrue(Regex("\\b$n,").containsMatchIn(listed), "$n (${f.name}) is not in SettingsRegistry.entries: its rows would be missing from search")
        }
    }

    @Test
    fun theSlotsForOtherFeaturesAreSeparatedByLines() {
        // two features that each replace their own slot comment must not change adjacent lines (that is a merge conflict):
        // between the lists of the slot block there is always a comment line, whether the slot is still open or taken
        val lines = File(repoRoot(), "app/src/main/kotlin/io/github/namanwtf/kaon/ui/state/SettingsRegistry.kt").readLines().map { it.trim() }
        val start = lines.indexOfFirst { it.startsWith("// lines between the slots") }
        val end = lines.indexOfFirst { it.startsWith(").flatten()") }
        assertTrue(start in 0 until end, "the slot block of SettingsRegistry.entries is missing")
        val block = (start + 1 until end).filter { !lines[it].startsWith("//") && lines[it].isNotEmpty() }
        val slotLines = (start + 1 until end).filter { lines[it].startsWith("// slot: ") || it in block }
        assertTrue(slotLines.size >= 4, "the four slots (bigscreen, emoji, stats, predict) are gone")
        for ((a, b) in slotLines.zipWithNext()) assertTrue(b - a >= 2, "'${lines[a]}' and '${lines[b]}' are on adjacent lines")
    }

    @Test
    fun aRowThatNotEveryPhoneHasAsksAPredicateAndNeedsNoEditInTheCore() {
        // the predicate takes whatever it likes from the environment: nothing in the index code names this feature
        val dualScreenOnly = io.github.namanwtf.kaon.ui.state.SettingEntry(
            id = "test.dual", route = Route.TYPING, title = io.github.namanwtf.kaon.R.string.ui_auto_cap,
            available = { env -> env.sdk >= 34 && env.voiceAvailable },
        )
        val items = { sdk: Int, voice: Boolean ->
            io.github.namanwtf.kaon.ui.state.SettingsIndex.resolve(listOf(dualScreenOnly), { context.getString(it) }) { e -> e.available(io.github.namanwtf.kaon.ui.state.SearchEnv(sdk, voice)) }
        }
        assertEquals(1, items(35, true).size)
        assertEquals(0, items(35, false).size)
        assertEquals(0, items(30, true).size)
    }

    @Test
    fun aSwitchThatRevealsRowsMayBeAnyBooleanPreferenceProperty() {
        val prop: kotlin.reflect.KProperty1<KaonPrefs, Boolean> = KaonPrefs::haptics
        assertEquals("a", io.github.namanwtf.kaon.ui.state.SettingEntry.Reveal("a", prop).parentId)
    }

    @Test
    fun theStickersSwitchIsOnItsScreenAndSaysOffIsTheOldPanel() {
        val e = assertNotNull(SettingsRegistry.byId("stickers.switch"), "the Stickers switch has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.STICKERS, e.route)
        assertEquals(KaonPrefs.Keys.STICKERS, e.prefKey)
        assertEquals("Stickers tab", context.getString(e.title))
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue("password" in summary && "incognito" in summary, "the help says where it never is: $summary")
        assertTrue(saysWhatOffDoes(summary), "and what off means: $summary")
        assertEquals(null, e.revealedBy)
        assertNotNull(SettingsRegistry.byId("page.stickers"))
        assertEquals(Route.STICKERS, SettingsRegistry.byId("stickers.download")?.route)
        assertEquals(Route.STICKERS, SettingsRegistry.byId("stickers.own")?.route)
    }

    @Test
    fun kaonsLanguageIsOnTheLanguagesScreenAndSearchFindsIt() {
        val lang = assertNotNull(SettingsRegistry.byId("languages.app_language"), "App language has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, lang.kind)
        assertEquals(Route.LANGUAGES, lang.route)
        assertEquals(KaonPrefs.Keys.UI_LANGUAGE, lang.prefKey)
        assertEquals("App language", context.getString(lang.title))
        val offer = assertNotNull(SettingsRegistry.byId("languages.app_language_suggest"))
        assertEquals(Route.LANGUAGES, offer.route)
        assertEquals(KaonPrefs.Keys.UI_LANGUAGE_OFFER, offer.prefKey)
        assertEquals("Suggest Kaon in the phone's language", context.getString(offer.title))
        assertTrue("without a tap" in context.getString(assertNotNull(offer.summary)), "nothing downloads by itself")
        val words = context.getString(assertNotNull(lang.keywords))
        for (w in listOf("translation", "interface language", "español", "العربية")) assertTrue(w in words, "'$w' finds it")
    }

    @Test
    fun theWritingHelpButtonIsOnItsScreenAndSaysOffIsTheOldToolbar() {
        val e = assertNotNull(SettingsRegistry.byId("writing.button"), "the Writing help button switch has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.WRITING_HELP, e.route)
        assertEquals(KaonPrefs.Keys.WRITING_HELP_BUTTON, e.prefKey)
        assertEquals("Writing help button", context.getString(e.title))
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue("password" in summary && "incognito" in summary, "the help says where it never is: $summary")
        assertTrue("Off: no Writing help button" in summary, "and what off means, in plain words: $summary")
        assertTrue(Regex("\\d+\\.\\d+\\.\\d+").find(summary) == null, "no version numbers: $summary")
        // the panel's extras, each with its own switch on the same screen, each saying what off is
        for ((id, key) in listOf(
            "writing.show_changes" to KaonPrefs.Keys.WRITING_SHOW_CHANGES,
            "writing.try_again" to KaonPrefs.Keys.WRITING_TRY_AGAIN,
            "writing.selection_first" to KaonPrefs.Keys.WRITING_SELECTION_FIRST,
            "writing.check_suggestions" to KaonPrefs.Keys.WRITING_CHECK_SUGGESTIONS,
            "writing.before_download" to KaonPrefs.Keys.WRITING_BUTTON_BEFORE_DOWNLOAD,
        )) {
            val x = assertNotNull(SettingsRegistry.byId(id), "$id has no registry line")
            assertEquals(Route.WRITING_HELP, x.route)
            assertEquals(key, x.prefKey)
            val help = context.getString(assertNotNull(x.summary))
            assertTrue("Off:" in help && Regex("\\d+\\.\\d+\\.\\d+").find(help) == null, "$id: $help")
        }
        assertEquals(null, e.revealedBy)
        assertNotNull(SettingsRegistry.byId("page.writing"))
        assertEquals(Route.WRITING_HELP, SettingsRegistry.byId("writing.download")?.route)
    }

    @Test
    fun theTranslateButtonIsOnTheTranslationScreenAndSaysOffIsTheOldToolbar() {
        val e = assertNotNull(SettingsRegistry.byId("translation.button"), "the Translate button switch has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.TRANSLATION, e.route)
        assertEquals(KaonPrefs.Keys.TRANSLATE_BUTTON, e.prefKey)
        assertEquals("Translate button", context.getString(e.title))
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue("password" in summary && "incognito" in summary, "the help says where it never is: $summary")
        assertTrue(saysWhatOffDoes(summary), "and what off means: $summary")
        assertEquals(null, e.revealedBy)
        assertNotNull(SettingsRegistry.byId("page.translation"))
        assertEquals(Route.TRANSLATION, SettingsRegistry.byId("translation.languages")?.route)
    }

    @Test
    fun thePacksNextWordSwitchFollowsNextWordDataAndTelexIsALanguagesSwitchAndBothSayWhatOffIs() {
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        val packs = assertNotNull(SettingsRegistry.byId("typing.next_word_pack_languages"))
        assertEquals(KaonPrefs.Keys.NEXT_WORD_PACK_LANGUAGES, packs.prefKey)
        assertEquals(SettingEntry.Kind.SETTING, packs.kind)
        assertEquals(typing.indexOf("typing.next_word_data") + 1, typing.indexOf("typing.next_word_pack_languages"), "$typing")
        assertTrue(saysWhatOffDoes(context.getString(assertNotNull(packs.summary))))
        val telex = assertNotNull(SettingsRegistry.byId("languages.vietnamese_telex"))
        assertEquals(KaonPrefs.Keys.VIETNAMESE_TELEX, telex.prefKey)
        assertEquals(Route.LANGUAGES, telex.route)
        assertEquals("Telex", context.getString(telex.title))
        val summary = context.getString(assertNotNull(telex.summary))
        assertTrue(saysWhatOffDoes(summary) && "dd" in summary && "Swiped" in summary, summary)
    }

    @Test
    fun theJapaneseAndChineseSwitchesAreLanguagesSwitchesAndSayWhatOffIs() {
        val learn = assertNotNull(SettingsRegistry.byId("languages.cjk_learn"))
        assertEquals(KaonPrefs.Keys.CJK_LEARN, learn.prefKey)
        assertEquals(Route.LANGUAGES, learn.route)
        assertEquals(SettingEntry.Kind.SETTING, learn.kind)
        val learnSummary = context.getString(assertNotNull(learn.summary))
        assertTrue(saysWhatOffDoes(learnSummary) && "漢字" in learnSummary && "encrypted" in learnSummary, learnSummary)
        val zh = assertNotNull(SettingsRegistry.byId("languages.zh_shortcuts"))
        assertEquals(KaonPrefs.Keys.ZH_SHORTCUTS, zh.prefKey)
        assertEquals(Route.LANGUAGES, zh.route)
        val zhSummary = context.getString(assertNotNull(zh.summary))
        assertTrue(saysWhatOffDoes(zhSummary) && "zg" in zhSummary && "xi'an" in zhSummary, zhSummary)
        val languages = entries.filter { it.route == Route.LANGUAGES }.map { it.id }
        assertEquals(languages.indexOf("languages.cjk_learn") + 1, languages.indexOf("languages.zh_shortcuts"), "$languages")
    }

    @Test
    fun theVoicePacksSwitchIsAVoiceSettingThatSaysWhatOffIs() {
        val e = assertNotNull(SettingsRegistry.byId("voice.packs"), "voice.packs is missing from the registry")
        assertEquals(KaonPrefs.Keys.VOICE_PACKS, e.prefKey)
        assertEquals(Route.VOICE, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("every language uses the speech model" in summary, summary)
        assertTrue("tinyasr" in context.getString(e.keywords!!), "found by the engine's name")
    }

    @Test
    fun theWhileDictatingSwitchesAreVoiceSwitchesRightAfterDetectTheLanguageAndSayWhatOffIs() {
        val voice = entries.filter { it.route == Route.VOICE }.map { it.id }
        val ids = listOf("voice.stop_button" to KaonPrefs.Keys.VOICE_STOP_BUTTON, "voice.keep_screen_on" to KaonPrefs.Keys.VOICE_KEEP_SCREEN_ON,
            "voice.keep_interrupted" to KaonPrefs.Keys.VOICE_KEEP_INTERRUPTED)
        for ((id, key) in ids) {
            val e = assertNotNull(SettingsRegistry.byId(id), "$id is missing from the registry")
            assertEquals(key, e.prefKey)
            assertEquals(Route.VOICE, e.route)
            assertEquals(SettingEntry.Kind.SETTING, e.kind)
            val summary = context.getString(assertNotNull(e.summary))
            assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        }
        assertTrue("wake lock" in context.getString(SettingsRegistry.byId("voice.keep_screen_on")!!.summary!!))
        val kept = context.getString(SettingsRegistry.byId("voice.keep_interrupted")!!.summary!!)
        assertTrue("password" in kept)
        assertTrue("Insert what you said" in kept && "same app" in kept, "it promises the offer, not a write into look-alikes: $kept")
        // in this order, right after "Detect the language"
        assertEquals(voice.indexOf("voice.auto_language") + 1, voice.indexOf("voice.stop_button"), "$voice")
        assertEquals(voice.indexOf("voice.stop_button") + 1, voice.indexOf("voice.keep_screen_on"), "$voice")
        assertEquals(voice.indexOf("voice.keep_screen_on") + 1, voice.indexOf("voice.keep_interrupted"), "$voice")
    }

    @Test
    fun recordSwipesIsAGesturesSwitchRightAfterLearnWhereYouSwipe() {
        val e = assertNotNull(SettingsRegistry.byId("gestures.swipe_record"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.SWIPE_RECORD, e.prefKey)
        assertEquals(Route.GESTURES, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue("phone" in summary && "password" in summary, "the description says it stays on the phone and where it never records: $summary")
        val gestures = entries.filter { it.route == Route.GESTURES }.map { it.id }
        // (after 0.1.39 "Swipe through every key (Indian scripts)" and then "Elided words in one swipe" sit between the two)
        assertEquals(gestures.indexOf("gestures.swipe_elisions") + 1, gestures.indexOf("gestures.swipe_record"), "$gestures")
    }

    @Test
    fun swipeThroughEveryKeyIsAGesturesSwitchRightAfterLearnWhereYouSwipe() {
        val e = assertNotNull(SettingsRegistry.byId("gestures.swipe_indic_keys"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.SWIPE_INDIC_KEYS, e.prefKey)
        assertEquals(Route.GESTURES, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("InScript" in summary && "Hindi" in summary, "the description says which keyboards it is for: $summary")
        val gestures = entries.filter { it.route == Route.GESTURES }.map { it.id }
        assertEquals(gestures.indexOf("gestures.swipe_learn_offset") + 1, gestures.indexOf("gestures.swipe_indic_keys"), "$gestures")
    }

    @Test
    fun elidedWordsInOneSwipeIsAGesturesSwitchRightAfterSwipeThroughEveryKey() {
        val e = assertNotNull(SettingsRegistry.byId("gestures.swipe_elisions"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.SWIPE_ELISIONS, e.prefKey)
        assertEquals(Route.GESTURES, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("l'homme" in summary && "dell'arte" in summary, "the description shows the words it is for: $summary")
        val gestures = entries.filter { it.route == Route.GESTURES }.map { it.id }
        assertEquals(gestures.indexOf("gestures.swipe_indic_keys") + 1, gestures.indexOf("gestures.swipe_elisions"), "$gestures")
    }

    @Test
    fun theNextWordSwitchIsATypingSwitchRightAfterThePairs() {
        val e = assertNotNull(SettingsRegistry.byId("typing.pairs_word_after"), "the setting is gone from the registry")
        assertEquals(KaonPrefs.Keys.PAIRS_WORD_AFTER, e.prefKey)
        assertEquals(Route.TYPING, e.route)
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        val summary = context.getString(assertNotNull(e.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        val typing = entries.filter { it.route == Route.TYPING }.map { it.id }
        // after the German and French pairs (after 0.1.33), which come right after the pairs
        assertEquals(typing.indexOf("typing.pairs_de_fr") + 1, typing.indexOf("typing.pairs_word_after"), "$typing")
    }

    @Test
    fun theClipboardHistoryIsAPrivacySwitchAfterTheOthersWithItsTimeRevealedByIt() {
        val e = assertNotNull(SettingsRegistry.byId("privacy.clipboard_history"), "the clipboard history has no registry line")
        assertEquals(SettingEntry.Kind.SETTING, e.kind)
        assertEquals(Route.PRIVACY, e.route)
        assertEquals(KaonPrefs.Keys.CLIPBOARD_HISTORY, e.prefKey)
        assertEquals("Keep a clipboard history", context.getString(e.title))
        val summary = context.getString(assertNotNull(e.summary))
        for (word in listOf("encrypted", "password", "incognito", "sensitive", "never learned", "deletes")) assertTrue(word in summary, "$word: $summary")
        assertEquals(null, e.revealedBy)
        val keep = assertNotNull(SettingsRegistry.byId("privacy.clipboard_history_keep"))
        assertEquals(KaonPrefs.Keys.CLIPBOARD_HISTORY_KEEP, keep.prefKey)
        assertEquals("privacy.clipboard_history", keep.revealedBy?.parentId)
        val ids = entries.map { it.id }
        assertEquals(ids.indexOf("privacy.spell_accept_learned") + 1, ids.indexOf("privacy.clipboard_history"), "$ids")
        assertEquals(ids.indexOf("privacy.clipboard_history") + 1, ids.indexOf("privacy.clipboard_history_keep"), "$ids")
    }

    /** "Show words as I speak" and "More accurate voice": voice rows; the switch sits right after "Show words while you speak". */
    @Test
    fun theWordsAsISpeakSwitchFollowsLiveTextAndTheAccurateVoiceIsAVoiceButton() {
        val voice = entries.filter { it.route == Route.VOICE }.map { it.id }
        val live = assertNotNull(SettingsRegistry.byId("voice.live_in_text"))
        assertEquals(KaonPrefs.Keys.VOICE_LIVE_IN_TEXT, live.prefKey)
        assertEquals(SettingEntry.Kind.SETTING, live.kind)
        assertEquals(voice.indexOf("voice.live") + 1, voice.indexOf("voice.live_in_text"), "$voice")
        val summary = context.getString(assertNotNull(live.summary))
        assertTrue(saysWhatOffDoes(summary), "the description says what off does: $summary")
        assertTrue("incognito" in summary, "and where the words stay on the strip: $summary")
        val accurate = assertNotNull(SettingsRegistry.byId("voice.accurate"))
        assertEquals(Route.VOICE, accurate.route)
        assertEquals(SettingEntry.Kind.ACTION, accurate.kind)
        assertTrue("download" in context.getString(assertNotNull(accurate.summary)))
    }

    /**
     * Settings, Voice typing after 0.1.39: one card for the user's languages, every other choice under "More voice options";
     * a search for the more accurate voice, a voice pack or the speech model opens that fold.
     */
    @Test
    fun theVoiceChoicesAreFoldedUnderMoreVoiceOptionsAndSearchOpensIt() {
        for (id in listOf("voice.accurate", "voice.packs", "voice.speech_model")) {
            val entry = assertNotNull(SettingsRegistry.byId(id), id)
            assertEquals(Route.VOICE, entry.route, id)
            assertEquals(io.github.namanwtf.kaon.ui.state.SettingGroups.VOICE_MORE, entry.group, id)
        }
        val languages = assertNotNull(SettingsRegistry.byId("voice.languages"))
        assertEquals(null, languages.group, "the one card is never folded")
        assertEquals(KaonPrefs.Keys.VOICE_PACKS, SettingsRegistry.byId("voice.packs")?.prefKey, "the switch keeps its key")
    }

    /** A switch's description says what off does, in words rather than a version number: as before, the earlier way, or as usual. */
    private fun saysWhatOffDoes(summary: String) =
        ("Off" in summary || "off" in summary) && ("before" in summary || "earlier" in summary || "as usual" in summary)
}
