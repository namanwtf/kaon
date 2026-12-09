package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.shortcuts.OwnWord
import io.github.namanwtf.kaon.shortcuts.OwnWords
import io.github.namanwtf.kaon.shortcuts.TextShortcut
import io.github.namanwtf.kaon.ui.components.rememberPrefsModel
import io.github.namanwtf.kaon.ui.screens.OwnWordsScreen
import io.github.namanwtf.kaon.ui.screens.filterOwn
import io.github.namanwtf.kaon.ui.screens.ownLanguageLabel
import io.github.namanwtf.kaon.ui.screens.ownLanguages
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.ui.state.LearnedDataActions
import io.github.namanwtf.kaon.ui.state.UiThemeSpec
import io.github.namanwtf.kaon.ui.theme.KaonTheme
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Settings > Typing > Your words and shortcuts: add, edit and remove a shortcut or a word, with what may not be added explained,
 * the language of an entry, delete all, the open editor surviving a fold, and the two switches. Writes pictures of it (light and
 * dark) when `KAON_SCREENSHOTS` is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class OwnWordsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var prefs: KaonPrefs
    private val dark = UiThemeSpec(dark = true, dynamic = false, amoled = false)
    private val light = UiThemeSpec(dark = false, dynamic = false, amoled = false)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KaonPrefs.from(context)
    }

    private class Fake(var own: OwnWords = OwnWords.EMPTY, var readable: Boolean = true, var unreadable: Boolean = false) : LearnedDataActions {
        var cleared = 0
        var failSaves = false
        /** When set, a save waits for it (it is written on another thread). */
        var gate: java.util.concurrent.CountDownLatch? = null
        override val isAvailable = true
        override fun ownWords(): OwnWords? = if (readable && !unreadable) own else null
        override fun ownWordsUnreadable(): Boolean = unreadable
        override fun changeOwnWords(change: (OwnWords) -> OwnWords): DataActionResult {
            gate?.await(5, java.util.concurrent.TimeUnit.SECONDS)
            if (failSaves) return DataActionResult.Failed
            own = change(own)
            return DataActionResult.Done()
        }
        override fun clearOwnWords(): DataActionResult {
            cleared++
            own = OwnWords.EMPTY
            readable = true
            unreadable = false
            return DataActionResult.Done()
        }
    }

    private val omw = TextShortcut("omw", "On my way!")

    private fun show(fake: Fake, spec: UiThemeSpec = dark) {
        rule.setContent { KaonTheme(spec) { OwnWordsScreen(rememberPrefsModel(prefs), fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Add a shortcut").fetchSemanticsNodes().isNotEmpty() }
        // and read: the list (or what could not be read) is shown, not "Loading…"
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Loading…").fetchSemanticsNodes().isEmpty() }
        rule.waitForIdle()
    }

    private fun inDialog(text: String) = rule.onNode(hasText(text) and hasAnyAncestor(isDialog()))
    private fun button(text: String) = rule.onNode(hasText(text) and hasClickAction() and !hasAnyAncestor(isDialog()))
    private fun field(label: String) = rule.onNode(hasSetTextAction() and hasText(label))

    private fun waitFor(text: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aShortcutIsAddedOnlyOnceItIsComplete() {
        val fake = Fake()
        show(fake)
        rule.onNodeWithText("No shortcuts yet.").assertExists()
        rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
        button("Save").assertIsNotEnabled()
        field("Shortcut").performTextInput("omw")
        button("Save").assertIsNotEnabled()
        field("Text it stands for").performTextInput("On my way!")
        button("Save").assertIsEnabled()
        button("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) { fake.own.shortcuts == listOf(omw) }
        waitFor("Saved omw.")
        rule.onNodeWithText("On my way!").assertExists()
    }

    @Test
    fun theEditorStaysOpenWithWhatWasTypedUntilTheSaveIsWritten() {
        val fake = Fake().also { it.failSaves = true }
        show(fake)
        rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
        field("Shortcut").performTextInput("omw")
        field("Text it stands for").performTextInput("On my way!")
        button("Save").performScrollTo().performClick()
        waitFor("Could not save the change. Try again.")
        field("Shortcut").assertExists()
        rule.onNode(hasSetTextAction() and hasText("omw")).assertExists()
        rule.onNode(hasSetTextAction() and hasText("On my way!")).assertExists()
        fake.failSaves = false
        button("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) { fake.own.shortcuts == listOf(omw) }
        waitFor("Saved omw.")
        rule.waitUntil(5_000) { rule.onAllNodes(hasSetTextAction() and hasText("Shortcut")).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aSaveThatEndsLaterDoesNotCloseAnEditorOpenedMeanwhile() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val fake = Fake().also { it.gate = gate }
        show(fake)
        rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
        field("Shortcut").performTextInput("omw")
        field("Text it stands for").performTextInput("On my way!")
        button("Save").performScrollTo().performClick()
        // while it is written, the user leaves that editor and starts adding a word
        button("Cancel").performScrollTo().performClick()
        rule.onNodeWithText("Add a word").performScrollTo().performClick()
        field("Word").performTextInput("Kaonish")
        gate.countDown()
        rule.waitUntil(5_000) { fake.own.shortcuts == listOf(omw) }
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("Kaonish")).assertExists()
    }

    @Test
    fun whatCannotBeAddedIsSaidUnderTheField() {
        val fake = Fake(OwnWords.of(listOf(omw), emptyList()))
        show(fake)
        rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
        field("Shortcut").performTextInput("on my")
        rule.onNodeWithText("Use 2 to 24 letters or digits, starting with a letter, and no spaces.").assertExists()
        field("Shortcut").performTextClearance()
        field("Shortcut").performTextInput("OMW")
        field("Text it stands for").performTextInput("again")
        rule.onNodeWithText("You already have this one for this language.").assertExists()
        button("Save").assertIsNotEnabled()
        field("Shortcut").performTextClearance()
        field("Shortcut").performTextInput("card")
        field("Text it stands for").performTextClearance()
        field("Text it stands for").performTextInput("4111 1111 1111 1111")
        rule.onNodeWithText("This looks like a card number, a code or a key. Kaon never keeps those.").assertExists()
        button("Save").assertIsNotEnabled()
        button("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(listOf(omw), fake.own.shortcuts, "nothing changed")
    }

    @Test
    fun aTapOnAShortcutEditsItInPlace() {
        val fake = Fake(OwnWords.of(listOf(omw, TextShortcut("brb", "be right back")), emptyList()))
        show(fake)
        rule.onNodeWithText("omw").performScrollTo().performClick()
        rule.onNodeWithText("Edit shortcut").assertExists()
        field("Text it stands for").performTextClearance()
        field("Text it stands for").performTextInput("On my way, 5 min")
        button("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) { fake.own.shortcuts.any { it.expansion == "On my way, 5 min" } }
        assertEquals(listOf("brb", "omw"), fake.own.shortcuts.map { it.trigger }.sorted(), "edited, not added")
    }

    @Test
    fun aShortcutIsRemovedAfterAQuestionThatNamesIt() {
        val fake = Fake(OwnWords.of(listOf(omw), listOf(OwnWord("Zorblax"))))
        show(fake)
        rule.onNode(hasContentDescription("Remove omw")).performScrollTo().performClick()
        inDialog("Remove omw?").assertExists()
        inDialog("Cancel").performClick()
        rule.waitForIdle()
        assertEquals(listOf(omw), fake.own.shortcuts)
        rule.onNode(hasContentDescription("Remove omw")).performScrollTo().performClick()
        inDialog("Remove").performClick()
        rule.waitUntil(5_000) { fake.own.shortcuts.isEmpty() }
        assertEquals(listOf(OwnWord("Zorblax")), fake.own.words, "only that one")
        waitFor("Removed omw.")
    }

    @Test
    fun aWordIsAddedAndRemoved() {
        val fake = Fake()
        show(fake)
        rule.onNodeWithText("Add a word").performScrollTo().performClick()
        field("Word").performTextInput("two words")
        rule.onNodeWithText("Use a single word, without spaces or symbols.").assertExists()
        field("Word").performTextClearance()
        field("Word").performTextInput("Zorblax")
        button("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) { fake.own.words == listOf(OwnWord("Zorblax")) }
        rule.onNode(hasContentDescription("Remove Zorblax")).performScrollTo().performClick()
        inDialog("Remove").performClick()
        rule.waitUntil(5_000) { fake.own.words.isEmpty() }
    }

    @Test
    fun deleteAllAsksFirstAndIsOffWhenThereIsNothing() {
        val empty = Fake()
        show(empty)
        rule.onNodeWithText("Delete all your words and shortcuts").performScrollTo()
        rule.onNode(hasText("Delete all your words and shortcuts") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).assertIsNotEnabled()
    }

    @Test
    fun deleteAllRemovesEverythingAfterAsking() {
        val fake = Fake(OwnWords.of(listOf(omw), listOf(OwnWord("Zorblax"))))
        show(fake)
        rule.onNodeWithText("Delete all your words and shortcuts").performScrollTo().performClick()
        inDialog("Delete all your words and shortcuts?").assertExists()
        inDialog("Delete all").performClick()
        rule.waitUntil(5_000) { fake.cleared == 1 }
        assertEquals(OwnWords.EMPTY, fake.own)
        waitFor("Your words and shortcuts are deleted.")
    }

    @Test
    fun withMoreThanOneLanguageAnEntryCanBeForOneOfThem() {
        prefs.enabledLayouts = listOf("en_qwerty", "de_qwertz")
        val fake = Fake()
        show(fake)
        rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
        field("Shortcut").performTextInput("mfg")
        field("Text it stands for").performTextInput("Mit freundlichen Grüßen")
        button("All languages").assertExists()
        button("German").performScrollTo().performClick()
        button("Save").performScrollTo().performClick()
        rule.waitUntil(5_000) { fake.own.shortcuts.isNotEmpty() }
        assertEquals(TextShortcut("mfg", "Mit freundlichen Grüßen", "de"), fake.own.shortcuts.single())
        rule.onNodeWithText("German").assertExists()
    }

    @Test
    fun withOneLanguageTheLanguageChoiceStaysOutOfTheWay() {
        val fake = Fake()
        show(fake)
        rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
        assertTrue(rule.onAllNodes(hasText("All languages")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theOpenEditorSurvivesAFoldOrUnfold() {
        val fake = Fake()
        val restore = StateRestorationTester(rule)
        restore.setContent { KaonTheme(dark) { OwnWordsScreen(rememberPrefsModel(prefs), fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Add a shortcut").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
        field("Shortcut").performTextInput("omw")
        restore.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        field("Shortcut").assertExists()
        rule.onNode(hasSetTextAction() and hasText("omw")).assertExists()
    }

    @Test
    fun theyCannotBeReadNowAndTheScreenSaysSo() {
        val fake = Fake(readable = false)
        show(fake)
        rule.onNodeWithText("Your words and shortcuts cannot be read right now. Unlock the phone and try again.").assertExists()
        rule.onNode(hasText("Add a shortcut") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).assertIsNotEnabled()
    }

    @Test
    fun aFileThatCanNeverBeReadIsSaidAndDeleteAllIsTheWayOut() {
        val fake = Fake(unreadable = true)
        show(fake)
        rule.onNodeWithText("Your words and shortcuts file could not be read", substring = true).assertExists()
        rule.onNode(hasText("Add a shortcut") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).assertIsNotEnabled()
        rule.onNode(hasText("Add a word") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).assertIsNotEnabled()
        rule.onNodeWithText("Delete all your words and shortcuts").performScrollTo()
        rule.onNode(hasText("Delete all your words and shortcuts") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).assertIsEnabled()
        rule.onNodeWithText("Delete all your words and shortcuts").performClick()
        inDialog("Delete all").performClick()
        rule.waitUntil(5_000) { fake.cleared == 1 }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Your words and shortcuts file could not be read", substring = true).fetchSemanticsNodes().isEmpty() }
        rule.onNode(hasText("Add a shortcut") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).assertIsEnabled()
    }

    @Test
    fun aFileHeldForNowCanAlsoBeDeleted() {
        val fake = Fake(readable = false)
        show(fake)
        rule.onNodeWithText("Delete all your words and shortcuts").performScrollTo()
        rule.onNode(hasText("Delete all your words and shortcuts") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).assertIsEnabled()
    }

    @Test
    fun expandOnSpaceIsOnlyThereWhileShortcutsAreOffered() {
        val fake = Fake()
        show(fake)
        rule.onNodeWithText("Expand shortcuts with space").assertExists()
        rule.onNodeWithText("Offer your shortcuts").performClick()
        rule.waitForIdle()
        assertEquals(false, prefs.textShortcuts)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Expand shortcuts with space").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun helpersFilterAndNameLanguages() {
        val own = OwnWords.of(listOf(omw, TextShortcut("brb", "be right back")), listOf(OwnWord("Zorblax")))
        assertEquals(listOf(omw) to emptyList(), filterOwn(own, " WAY "))
        assertEquals(emptyList<TextShortcut>() to listOf(OwnWord("Zorblax")), filterOwn(own, "zor"))
        assertEquals("All languages", ownLanguageLabel("", "All languages"))
        assertEquals("German", ownLanguageLabel("de", "All", Locale.ENGLISH))
        assertEquals(listOf("", "en", "hi-latn"), ownLanguages(listOf("en_qwerty", "en_dvorak", "hi_latn_qwerty")))
        assertEquals(listOf("", "en", "fr"), ownLanguages(listOf("en_qwerty"), also = "fr"))
    }

    // ---- pictures for review (only when KAON_SCREENSHOTS is set) ----

    private fun shot(name: String, dialog: Boolean = false) {
        val dir = System.getenv("KAON_SCREENSHOTS") ?: return
        File(dir).mkdirs()
        val node = if (dialog) rule.onNode(isDialog()) else rule.onRoot()
        val bmp = node.captureToImage().asAndroidBitmap()
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun picturesOfTheEditorInLightAndDark() {
        if (System.getenv("KAON_SCREENSHOTS") == null) return
        prefs.enabledLayouts = listOf("en_qwerty", "hi_latn_qwerty")
        val fake = Fake(
            OwnWords.of(
                listOf(omw, TextShortcut("addr", "221B Baker Street\nLondon NW1 6XE"), TextShortcut("kya", "kya haal hai?", "hi-latn"), TextShortcut("ty", "Thank you so much!")),
                listOf(OwnWord("Kaon"), OwnWord("Pune"), OwnWord("Zorblax")),
            ),
        )
        var theme by mutableStateOf(light)
        rule.setContent { KaonTheme(theme) { OwnWordsScreen(rememberPrefsModel(prefs), fake) {} } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("omw").fetchSemanticsNodes().isNotEmpty() }
        for ((name, spec) in listOf("light" to light, "dark" to dark)) {
            theme = spec
            rule.onNodeWithText("Offer your shortcuts").performScrollTo()
            rule.waitForIdle()
            shot("own_words_$name")
            rule.onNodeWithText("Delete all your words and shortcuts").performScrollTo()
            rule.waitForIdle()
            shot("own_words_${name}_bottom")
            rule.onNodeWithText("Add a shortcut").performScrollTo().performClick()
            field("Shortcut").performTextInput("brb")
            field("Text it stands for").performTextInput("Be right back")
            rule.waitForIdle()
            shot("own_words_${name}_editor")
            field("Shortcut").performTextClearance()
            field("Shortcut").performTextInput("omw")
            rule.waitForIdle()
            shot("own_words_${name}_editor_problem")
            button("Cancel").performScrollTo().performClick()
            rule.waitForIdle()
        }
    }
}
