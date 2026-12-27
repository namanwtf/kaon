package io.github.namanwtf.kaon.ime

import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.TranslateBarView
import io.github.namanwtf.kaon.translation.TranslationProtocol
import io.github.namanwtf.kaon.translation.TranslationProtocol.Kind
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The keyboard's translation bar: where it is offered, what it reads from the field (the field's own text, nothing else), what
 * it sends, and that Replace writes the translation as one edit that is never learned.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslateBarTest {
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

    /** Stands in for the translation service: records what is sent; the test answers. */
    private class FakeRequests : TranslateBar.Requests {
        val sent = ArrayList<Triple<String, String, String>>()
        var cancelled = 0
        var released = 0
        private var id = 0
        override fun translate(text: String, from: String, to: String): Int {
            sent += Triple(text, from, to)
            return ++id
        }
        override fun cancel() { cancelled++ }
        override fun release() { released++ }
        val lastId: Int get() = id
    }

    private class Host : TranslateBar.Host {
        var language: String? = "en"
        var changed = 0
        var replaced = 0
        override fun keyboardLanguage(): String? = language
        override fun barChanged() { changed++ }
        override fun textReplaced() { replaced++ }
        var low = false
        override fun lowMemory() = low
    }

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val provider = Provider()
    private val logic = InputLogic(provider, Recorder()) { 10_000L }
    private val requests = FakeRequests()
    private var answer: ((TranslationProtocol.Answer) -> Unit)? = null
    private val host = Host()
    private val bar = TranslateBar(context, logic, host) { cb -> answer = cb; requests }
    private val view = TranslateBarView(context).also { bar.attach(it) }
    private val plain = InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0)

    private fun field(text: String, cursor: Int = text.length): FakeTextEditor {
        val ed = FakeTextEditor(text, cursor)
        ed.capsEnabled = false
        logic.startInput(ed, plain)
        logic.onSelectionUpdate(cursor, cursor, -1, -1)
        return ed
    }

    private fun reply(text: String, kind: Kind = Kind.DONE, id: Int = requests.lastId) = answer!!(TranslationProtocol.Answer(id, kind, text))

    private fun tapTranslate() = view.findTextView(context.getString(io.github.namanwtf.kaon.R.string.translate_bar_go)).performClick()
    private fun tapReplace() = view.findTextView(context.getString(io.github.namanwtf.kaon.R.string.translate_bar_replace)).performClick()
    private fun tapLive() = view.findTextView(context.getString(io.github.namanwtf.kaon.R.string.translate_bar_live)).performClick()

    private fun View.findTextView(text: String): View {
        if (this is android.widget.TextView && this.text.toString() == text) return this
        if (this is android.view.ViewGroup) for (i in 0 until childCount) runCatching { return getChildAt(i).findTextView(text) }
        error("no view with the text '$text'")
    }

    // ---- where it is offered ----

    @Test
    fun translationIsOfferedOnlyWhereTheKeyboardMayLearnAndOnlyThenIsTheDiskAsked() {
        var asked = 0
        fun allowed(p: InputProfile, incognito: Boolean = false, locked: Boolean = false, button: Boolean = true, installed: List<String> = listOf("hi")) =
            TranslateBar.allowedIn(p, incognito, locked, button, supported = { asked++; true }, installed = { asked++; installed })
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
        assertFalse(allowed(plain, button = false), "the Translate button switch off")
        assertEquals(0, asked, "with any of those, nothing is read from the disk")
        assertFalse(allowed(plain, installed = emptyList()), "no language on the phone: the toolbar of 0.1.30")
        assertTrue(allowed(plain))
        assertTrue(allowed(InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, 0, null, 0)))
    }

    // ---- the bar ----

    @Test
    fun theBarStartsFromTheKeyboardsLanguageWhenItIsOnThePhone() {
        host.language = "hi"
        bar.toggle(listOf("hi", "es"))
        assertTrue(bar.open)
        assertEquals(View.VISIBLE, view.visibility)
        field("namaste")
        tapTranslate()
        assertEquals(Triple("namaste", "hi", "en"), requests.sent.single())
        bar.close()
        assertFalse(bar.open)
        assertEquals(View.GONE, view.visibility)
        // a language the bar does not have: from English into the first one
        host.language = "de"
        val other = TranslateBar(context, logic, host) { cb -> answer = cb; requests }
        val v2 = TranslateBarView(context).also { other.attach(it) }
        other.toggle(listOf("es", "hi"))
        field("hello")
        v2.findTextView(context.getString(io.github.namanwtf.kaon.R.string.translate_bar_go)).performClick()
        assertEquals(Triple("hello", "en", "es"), requests.sent.last())
    }

    @Test
    fun translateReadsTheWholeFieldAndReplaceWritesTheTranslationAsOneEditThatIsNotLearned() {
        val ed = field("see you tomorrow", cursor = 4)
        bar.toggle(listOf("hi"))
        tapTranslate()
        assertEquals(Triple("see you tomorrow", "en", "hi"), requests.sent.single(), "the field's text, before and after the caret")
        assertEquals("see |you tomorrow", ed.dump(), "reading changes nothing")
        reply("कल मिलते हैं")
        val batches = ed.maxBatchDepth
        tapReplace()
        assertEquals("कल मिलते हैं|", ed.dump())
        assertTrue(ed.maxBatchDepth >= maxOf(batches, 1), "one batch edit")
        assertEquals(1, host.replaced)
        assertTrue(provider.committed.isEmpty(), "nothing of the translation is learned: ${provider.committed}")
        // the next word typed is the user's own: learned, but not with the translation's last word before it
        for (c in " ok ") if (c == ' ') logic.onSpace() else logic.onText(c.toString())
        assertEquals(listOf<Pair<String, String?>>("ok" to null), provider.committed)
        // and the word after that has the user's own word before it again
        for (c in "fine ") if (c == ' ') logic.onSpace() else logic.onText(c.toString())
        assertEquals("fine" to "ok", provider.committed.last())
    }

    @Test
    fun aSelectionIsTranslatedAndReplacedAlone() {
        val ed = field("I said hello there")
        ed.selStart = 7
        ed.selEnd = 12
        logic.onSelectionUpdate(7, 12, -1, -1)
        bar.toggle(listOf("es"))
        tapTranslate()
        assertEquals("hello", requests.sent.single().first)
        reply("hola")
        tapReplace()
        assertEquals("I said hola| there", ed.dump())
    }

    @Test
    fun replaceIsRefusedWhenTheTextChangedMeanwhile() {
        val ed = field("good morning")
        bar.toggle(listOf("hi"))
        tapTranslate()
        reply("सुप्रभात")
        ed.commitText("!")
        tapReplace()
        assertEquals("good morning!|", ed.dump(), "nothing is overwritten")
        assertEquals(0, host.replaced)
    }

    @Test
    fun emptyAndTooLongTextsAreNotSent() {
        field("   ")
        bar.toggle(listOf("hi"))
        tapTranslate()
        assertTrue(requests.sent.isEmpty())
        field("a".repeat(2001))
        tapTranslate()
        assertTrue(requests.sent.isEmpty(), "more than 2000 characters is refused, not cut")
        field("a".repeat(2000))
        tapTranslate()
        assertEquals(1, requests.sent.size)
    }

    @Test
    fun anOlderAnswerIsIgnoredAndAFailureIsNotATranslation() {
        val ed = field("one")
        bar.toggle(listOf("hi"))
        tapTranslate()
        val first = requests.lastId
        tapTranslate()
        reply("पुराना", id = first)
        tapReplace()
        assertEquals("one|", ed.dump(), "the answer to an older request is not shown")
        reply("", kind = Kind.FAILED)
        tapReplace()
        assertEquals("one|", ed.dump())
    }

    @Test
    fun asITypeTranslatesAgainAfterAPause() {
        val ed = field("hel")
        bar.toggle(listOf("hi"))
        tapLive()
        assertEquals(1, requests.sent.size, "turning it on translates at once")
        reply("हेल")
        ed.commitText("lo")
        bar.fieldChanged()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TranslateBar.PAUSE_MS - 100))
        assertEquals(1, requests.sent.size, "not while typing goes on")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals("hello", requests.sent.last().first)
        // the same text again is not sent again
        bar.fieldChanged()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TranslateBar.PAUSE_MS + 10))
        assertEquals(2, requests.sent.size)
        reply("नमस्ते")
        tapReplace()
        // after Replace "As I type" is off: the translation is not translated back
        bar.fieldChanged()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TranslateBar.PAUSE_MS + 10))
        assertEquals(2, requests.sent.size)
    }

    @Test
    fun closingForgetsTheTextAndReleaseLetsTheServiceGo() {
        field("hello")
        bar.toggle(listOf("hi"))
        tapTranslate()
        bar.close()
        assertTrue(requests.cancelled >= 1)
        reply("नमस्ते")
        bar.toggle(listOf("hi"))
        tapReplace()
        assertEquals(0, host.replaced, "an answer that came after the bar closed is dropped")
        bar.release()
        assertEquals(1, requests.released)
        assertFalse(bar.open)
    }

    @Test
    fun withoutAnyLanguageTheBarDoesNotOpen() {
        bar.toggle(emptyList())
        assertFalse(bar.open)
        assertNull(answer, "and the service is never asked for")
    }

    @Test
    fun aPhoneShortOfMemoryOffersNoAsIType() {
        host.low = true
        bar.toggle(listOf("hi"))
        val live = view.findTextView(context.getString(io.github.namanwtf.kaon.R.string.translate_bar_live))
        assertEquals(View.GONE, live.visibility, "the button is not shown")
        field("hello")
        tapLive()
        bar.fieldChanged()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(TranslateBar.PAUSE_MS * 3))
        assertTrue(requests.sent.isEmpty(), "and nothing translates at a pause: only on Translate")
        tapTranslate()
        assertEquals(1, requests.sent.size)
        // with memory to spare it is there
        host.low = false
        bar.close()
        bar.toggle(listOf("hi"))
        assertEquals(View.VISIBLE, live.visibility)
    }

    /** A word being typed on a Latin layout is the field's text already: Translate sends it and leaves it being typed. */
    @Test
    fun aLatinWordBeingTypedIsTranslatedAsItIsAndStaysComposing() {
        val ed = field("good ")
        for (c in "mor") logic.onText(c.toString())
        bar.toggle(listOf("hi"))
        assertFalse(logic.readingPending)
        tapTranslate()
        assertEquals("good mor", requests.sent.single().first)
        assertTrue(logic.isComposing, ed.dump())
    }
}
