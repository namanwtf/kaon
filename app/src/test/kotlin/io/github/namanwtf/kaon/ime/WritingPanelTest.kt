package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.WritingPanelView
import io.github.namanwtf.kaon.writing.WritingHelper
import io.github.namanwtf.kaon.writing.WritingProtocol
import io.github.namanwtf.kaon.writing.WritingProtocol.Kind
import io.github.namanwtf.kaon.writing.WritingStyle
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The keyboard's writing help panel (docs/WRITING_HELP.md) with a stand-in for the service: where it is offered, that opening it
 * sends nothing, what it reads and sends, that the field changes only on Replace (one edit, never learned), Cancel, and that it
 * forgets everything when it closes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WritingPanelTest {
    private class Provider : SuggestionProvider {
        val committed = ArrayList<Pair<String, String?>>()
        override fun suggest(request: SuggestionRequest): List<Candidate> =
            if (request.composing.isEmpty()) emptyList() else listOf(Candidate(request.composing, CandidateKind.TYPED))

        override fun onWordCommitted(word: String, previousWord: String?, languageId: String) {
            committed += word to previousWord
        }
    }

    private class Recorder : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {}
        override fun onAutoShift(shift: AutoShift) {}
    }

    private class FakeRequests : WritingPanel.Requests {
        val sent = ArrayList<Pair<String, WritingStyle>>()
        val variants = ArrayList<Int>()
        /** Per request: sent with *Check suggestions* off. */
        val plain = ArrayList<Boolean>()
        var cancelled = 0
        var released = 0
        private var id = 0
        override fun rewrite(text: String, style: WritingStyle): Int {
            sent += text to style
            variants += 0
            plain += false
            return ++id
        }
        override fun rewrite(text: String, style: WritingStyle, variant: Int): Int {
            sent += text to style
            variants += variant
            plain += false
            return ++id
        }
        override fun rewritePlain(text: String, style: WritingStyle, variant: Int): Int {
            sent += text to style
            variants += variant
            plain += true
            return ++id
        }
        override fun cancel() { cancelled++ }
        override fun release() { released++ }
        val lastId: Int get() = id
    }

    private class Host : WritingPanel.Host {
        var changed = 0
        var replaced = 0
        var changes = false
        var again = false
        var kinds = WritingStyle.entries.toSet()
        var checks = false
        var offer: String? = null
        var opened = 0
        override fun downloadOffer() = offer
        override fun openDownload() { opened++ }
        override fun checkSuggestions() = checks
        override fun showChanges() = changes
        override fun tryAgain() = again
        override fun styles() = kinds
        override fun panelChanged() { changed++ }
        override fun textReplaced() { replaced++ }
    }

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val provider = Provider()
    private val logic = InputLogic(provider, Recorder()) { 10_000L }
    private val requests = FakeRequests()
    private var made = 0
    private var answer: ((WritingProtocol.Answer) -> Unit)? = null
    private val host = Host()
    private val panel = WritingPanel(context, logic, host) { cb -> made++; answer = cb; requests }
    private val view = WritingPanelView(context).also { panel.attach(it) }
    private val plain = InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0)

    private fun field(text: String, cursor: Int = text.length): FakeTextEditor {
        val ed = FakeTextEditor(text, cursor)
        ed.capsEnabled = false
        logic.startInput(ed, plain)
        logic.onSelectionUpdate(cursor, cursor, -1, -1)
        return ed
    }

    private fun reply(text: String, kind: Kind = Kind.DONE, id: Int = requests.lastId) = answer!!(WritingProtocol.Answer(id, kind, text))

    private fun tap(text: String) = view.findTextView(text).performClick()
    private fun tapStyle(s: WritingStyle) = tap(context.getString(WritingPanelView.labelOf(s)))
    private fun tapReplace() = tap(context.getString(R.string.writing_panel_replace))
    private fun shown(): String = view.texts().joinToString(" | ")
    private fun replaceShown(): Boolean = view.findTextView(context.getString(R.string.writing_panel_replace)).visibility == View.VISIBLE

    private fun View.findTextView(text: String): View {
        if (this is android.widget.TextView && this.text.toString() == text) return this
        if (this is android.view.ViewGroup) for (i in 0 until childCount) runCatching { return getChildAt(i).findTextView(text) }
        error("no view with the text '$text'")
    }

    private fun View.texts(): List<String> = when {
        visibility != View.VISIBLE -> emptyList()
        this is android.widget.TextView -> listOf(text.toString())
        this is android.view.ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
        else -> emptyList()
    }

    @Test
    fun writingHelpIsOfferedOnlyWhereTheKeyboardMayLearnAndOnlyThenIsTheDiskAsked() {
        var asked = 0
        fun allowed(p: InputProfile, incognito: Boolean = false, locked: Boolean = false, button: Boolean = true, installed: Boolean = true) =
            WritingPanel.allowedIn(p, incognito, locked, button, installed = { asked++; installed })
        val password = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0, null, 0)
        val webPassword = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0, null, 0)
        val numberPassword = InputProfile.from(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0, null, 0)
        val incognitoField = InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, 0)
        val noSuggestions = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0, null, 0)
        val email = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0, null, 0)
        val url = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, 0, null, 0)
        val number = InputProfile.from(InputType.TYPE_CLASS_NUMBER, 0, null, 0)
        val phone = InputProfile.from(InputType.TYPE_CLASS_PHONE, 0, null, 0)
        val postal = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS, 0, null, 0)
        val name = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME, 0, null, 0)
        for (p in listOf(password, webPassword, numberPassword, incognitoField, noSuggestions, email, url, number, phone, postal, name)) {
            assertFalse(allowed(p), "$p")
        }
        assertFalse(allowed(plain, incognito = true), "Kaon's incognito switch")
        assertFalse(allowed(plain, locked = true), "before the first unlock")
        assertFalse(allowed(plain, button = false), "the switch off")
        assertEquals(0, asked, "the disk is never asked where the answer is no anyway")
        assertFalse(allowed(plain, installed = false), "not downloaded: the toolbar of 0.1.36")
        assertTrue(allowed(plain))
        // Show it before the download: offered without the download where the phone can run it, never where it cannot
        fun before(p: InputProfile, supported: Boolean, button: Boolean = true) =
            WritingPanel.allowedIn(p, false, false, button, installed = { false }, beforeDownload = true, supported = { supported })
        assertTrue(before(plain, supported = true))
        assertFalse(before(plain, supported = false), "a phone that cannot run it")
        assertFalse(before(plain, supported = true, button = false), "the Writing help button off: no button at all")
        assertFalse(before(password, supported = true))
        assertFalse(WritingPanel.allowedIn(plain, false, false, true, installed = { false }, beforeDownload = false, supported = { true }), "off: as in 0.1.38")
        assertTrue(allowed(InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, 0, null, 0)))
    }

    @Test
    fun openingSendsNothingAndAStyleSendsTheTrimmedFieldThenReplaceWritesItAsOneEditNeverLearned() {
        val ed = field("  we has a apple ", cursor = 5)
        panel.toggle()
        assertTrue(panel.open)
        assertEquals(1, host.changed)
        assertEquals(0, made, "opening the panel binds nothing: only a tap on a kind of help does")
        assertTrue(shown().contains(context.getString(R.string.writing_panel_hint)), shown())
        tapStyle(WritingStyle.PROOFREAD)
        assertEquals(listOf("we has a apple" to WritingStyle.PROOFREAD), requests.sent)
        assertTrue(shown().contains(context.getString(R.string.writing_panel_working)), shown())
        assertTrue(shown().contains(context.getString(R.string.writing_panel_cancel)), "Cancel while it works: ${shown()}")
        assertEquals("  we |has a apple ", ed.dump(), "reading changes nothing")
        reply("We have an apple.")
        assertTrue(shown().contains("We have an apple."), shown())
        assertEquals("  we |has a apple ", ed.dump(), "the suggestion is only shown: nothing changes before Replace")
        val batches = ed.maxBatchDepth
        tapReplace()
        assertEquals("  We have an apple. |", ed.dump(), "the space around the text stays")
        assertTrue(ed.maxBatchDepth >= maxOf(batches, 1), "one batch edit")
        assertEquals(1, host.replaced)
        assertTrue(provider.committed.isEmpty(), "nothing of the suggestion is learned: ${provider.committed}")
        assertTrue(shown().contains(context.getString(R.string.writing_panel_replaced)), shown())
    }

    @Test
    fun aSelectionIsRewrittenAndReplacedAlone() {
        val ed = field("I said hello there")
        ed.selStart = 7
        ed.selEnd = 12
        logic.onSelectionUpdate(7, 12, -1, -1)
        panel.toggle()
        tapStyle(WritingStyle.FRIENDLIER)
        assertEquals("hello" to WritingStyle.FRIENDLIER, requests.sent.single())
        reply("hi!")
        tapReplace()
        assertEquals("I said hi!| there", ed.dump())
    }

    @Test
    fun replaceIsRefusedWhenTheTextChangedAndAChangeDropsTheSuggestion() {
        val ed = field("good morning")
        panel.toggle()
        tapStyle(WritingStyle.FORMAL)
        reply("Good morning.")
        ed.commitText("!")
        tapReplace()
        assertEquals("good morning!|", ed.dump(), "nothing is overwritten")
        assertEquals(0, host.replaced)
        // a change of the field while a suggestion is shown drops it
        tapStyle(WritingStyle.FORMAL)
        reply("Good morning!")
        ed.commitText("?")
        panel.fieldChanged()
        assertFalse(shown().contains("Good morning!"), shown())
    }

    @Test
    fun emptyAndTooLongTextsAreNotSentAndNoChangeIsSaidAsSuch() {
        field("   ")
        panel.toggle()
        tapStyle(WritingStyle.CLEARER)
        assertTrue(requests.sent.isEmpty())
        assertTrue(shown().contains(context.getString(R.string.writing_panel_empty)), shown())
        field("a".repeat(WritingHelper.MAX_CHARS + 1))
        tapStyle(WritingStyle.CLEARER)
        assertTrue(requests.sent.isEmpty(), "too long is refused, not cut")
        assertTrue(shown().contains(context.getString(R.string.writing_panel_too_long, WritingHelper.MAX_CHARS)), shown())
        field("a".repeat(WritingHelper.MAX_CHARS))
        tapStyle(WritingStyle.CLEARER)
        assertEquals(1, requests.sent.size)
        reply("", kind = Kind.NO_CHANGE)
        assertTrue(shown().contains(context.getString(R.string.writing_panel_no_change)), shown())
        assertFalse(replaceShown(), "nothing to replace: ${shown()}")
    }

    @Test
    fun cancelStopsTheRequestAndALateAnswerIsIgnored() {
        val ed = field("one two")
        panel.toggle()
        tapStyle(WritingStyle.SHORTER)
        tap(context.getString(R.string.writing_panel_cancel))
        assertEquals(1, requests.cancelled)
        reply("one")
        assertFalse(replaceShown(), shown())
        assertEquals("one two|", ed.dump())
        // a failure is said, never shown as a suggestion
        tapStyle(WritingStyle.SHORTER)
        reply("", kind = Kind.FAILED)
        assertTrue(shown().contains(context.getString(R.string.writing_panel_failed)), shown())
        tapStyle(WritingStyle.SHORTER)
        reply("", kind = Kind.NOT_INSTALLED)
        assertTrue(shown().contains(context.getString(R.string.writing_panel_missing)), shown())
    }

    @Test
    fun closingForgetsTheTextAndReleaseLetsTheServiceGo() {
        field("hello")
        panel.toggle()
        tapStyle(WritingStyle.PROOFREAD)
        panel.close()
        assertFalse(panel.open)
        assertEquals(View.GONE, view.visibility)
        assertEquals(1, requests.cancelled, "a running request is stopped")
        assertEquals(1, requests.released, "the model stays open only while the panel is")
        reply("Hello.")
        panel.toggle()
        assertFalse(shown().contains("Hello."), "nothing is kept: ${shown()}")
        panel.release()
        assertEquals(2, requests.released)
        assertFalse(panel.open)
        panel.release()
        assertEquals(3, requests.released, "the keyboard hidden lets it go whatever the panel")
    }

    private fun againShown(): Boolean =
        runCatching { view.findTextView("↻").visibility == View.VISIBLE }.getOrDefault(false)

    private fun marks(): List<String> {
        val tv = view.findTextView("We have an apple at 8.") as android.widget.TextView
        val sp = tv.text as? android.text.Spanned ?: return emptyList()
        return sp.getSpans(0, sp.length, android.text.style.BackgroundColorSpan::class.java).map { sp.subSequence(sp.getSpanStart(it), sp.getSpanEnd(it)).toString() }
    }

    /** The small model: Proofread alone, and the hint says where the other kinds are; the larger one: all five, as before. */
    @Test
    fun withTheSmallModelOnlyProofreadIsOffered() {
        field("we has a apple")
        host.kinds = setOf(WritingStyle.PROOFREAD)
        panel.toggle()
        val labels = WritingStyle.entries.map { context.getString(WritingPanelView.labelOf(it)) }
        assertEquals(listOf(labels[0]), labels.filter { it in view.texts() }, shown())
        assertTrue(shown().contains(context.getString(R.string.writing_panel_hint_small)), shown())
        panel.toggle()
        host.kinds = WritingStyle.entries.toSet()
        panel.toggle()
        assertEquals(labels, labels.filter { it in view.texts() }, shown())
        assertTrue(shown().contains(context.getString(R.string.writing_panel_hint)), shown())
    }

    @Test
    fun withTheSwitchesOffThePanelIsAsItWas() {
        field("we has a apple at 8")
        panel.toggle()
        tapStyle(WritingStyle.PROOFREAD)
        reply("We have an apple at 8.")
        assertFalse(againShown(), "no Try again: ${shown()}")
        assertEquals(emptyList(), marks(), "plain text")
        assertEquals(listOf(0), requests.variants)
        assertEquals(listOf(true), requests.plain, "the prompt and cleaning as they first came")
        assertFalse(shown().contains("leaves out"), shown())
        // Check suggestions on: the request asks for the checks
        host.checks = true
        tapStyle(WritingStyle.SHORTER)
        assertEquals(listOf(true, false), requests.plain)
    }

    @Test
    fun showWhatChangedMarksTheChangedWordsAndWarnsOfALostNumber() {
        host.changes = true
        field("we has a apple at 8")
        panel.toggle()
        tapStyle(WritingStyle.PROOFREAD)
        reply("We have an apple at 8.")
        assertEquals(listOf("We have an", "8."), marks())
        assertFalse(shown().contains(context.getString(R.string.writing_panel_check, "8")), shown())
        tapStyle(WritingStyle.SHORTER)
        reply("An apple at nine.")
        assertTrue(shown().contains(context.getString(R.string.writing_panel_check, "8")), shown())
    }

    @Test
    fun tryAgainAsksForTheNextVersionOfTheSameTextAndKind() {
        host.again = true
        val ed = field("we has a apple")
        panel.toggle()
        assertFalse(againShown(), "nothing to try again yet")
        tapStyle(WritingStyle.FRIENDLIER)
        assertFalse(againShown(), "not while it writes")
        reply("We have an apple!")
        assertTrue(againShown(), shown())
        tap("↻")
        assertEquals(listOf(0, 1), requests.variants)
        reply("We've got an apple!")
        tap("↻")
        assertEquals(listOf(0, 1, 2), requests.variants)
        reply("An apple, we have!")
        // no suggestion this time: ↻ asks for the next version all the same
        tapStyle(WritingStyle.SHORTER)
        assertEquals(0, requests.variants.last())
        reply("", Kind.NOTHING)
        assertTrue(shown().contains(context.getString(R.string.writing_panel_nothing)), shown())
        assertTrue(againShown(), shown())
        tap("↻")
        assertEquals(1, requests.variants.last())
        reply("Apple.")
        // another kind starts again from its first suggestion
        tapStyle(WritingStyle.FORMAL)
        assertEquals(0, requests.variants.last())
        reply("We possess an apple.")
        tapReplace()
        assertEquals("We possess an apple.|", ed.dump())
        assertFalse(againShown(), "nothing to try again after Replace")
    }

    /** A Hinglish or Hindi text with nothing to show says why (with the checks on); off, and for English, the message as before. */
    @Test
    fun nothingForHinglishOrHindiSaysWhy() {
        for ((text, checks, why) in listOf(
            Triple("Chutiya hai kya tu bhai?", true, true),
            Triple("तू पागल है क्या? मेरी बात सुन", true, true),
            Triple("are you stupid or what", true, false),
            Triple("Chutiya hai kya tu bhai?", false, false),
        )) {
            host.checks = checks
            field(text)
            if (!panel.open) panel.toggle()
            tapStyle(WritingStyle.FORMAL)
            reply("", Kind.NOTHING)
            val want = context.getString(if (why) R.string.writing_panel_nothing_hindi else R.string.writing_panel_nothing)
            assertTrue(shown().contains(want), "$text checks=$checks: ${shown()}")
        }
    }

    /** Before the download (*Show it before the download*): the panel offers it with its size, asks nothing of the service. */
    @Test
    fun beforeTheDownloadThePanelOffersItAndSendsNothing() {
        field("we has a apple")
        host.offer = context.getString(R.string.writing_panel_offer, "105.6 MB")
        panel.toggle()
        assertTrue(panel.open)
        assertTrue(shown().contains("105.6 MB"), shown())
        val labels = WritingStyle.entries.map { context.getString(WritingPanelView.labelOf(it)) }
        assertTrue(labels.none { it in view.texts() }, "no kinds of help before the download: ${shown()}")
        tap(context.getString(R.string.ui_writing_download))
        assertEquals(1, host.opened, "Download opens Writing help's confirmation in the settings")
        assertFalse(panel.open, "the panel closes")
        assertEquals(0, made, "the service is never started")
        assertTrue(requests.sent.isEmpty())
        // once it is on the phone: the panel as before
        host.offer = null
        panel.toggle()
        assertEquals(labels, labels.filter { it in view.texts() }, shown())
        assertFalse(context.getString(R.string.ui_writing_download) in view.texts())
    }
}
