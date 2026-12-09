package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voicecleanup.HinglishRomaniser
import java.io.File
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Voice typing on the Hinglish layout (docs/VOICE.md, "Hinglish in Latin letters"). */
class HinglishVoiceTest {
    private val table = mapOf("मीटिंग" to "meeting", "अच्छा" to "accha")
    private var loads = 0
    private val queued = ArrayList<Runnable>()
    private val later = Executor { queued += it }
    private val now = Executor { it.run() }
    private fun voice(executor: Executor = now, load: () -> Map<String, String> = { loads++; table }) = HinglishVoice(load, executor)

    private val base = DictationOptions(language = "hi", partials = false, continuous = false, maxSeconds = 60, quietSpeech = false)

    @Test
    fun onlyTheHinglishLayoutWithLatinLettersChosenHasAStyle() {
        val v = voice()
        assertSame(DictationStyle.PLAIN, v.style("en-US", "latin", latin = true, autoLanguage = false))
        assertSame(DictationStyle.PLAIN, v.style("hi-IN", "devanagari", latin = true, autoLanguage = false)) // the Hindi layout
        assertSame(DictationStyle.PLAIN, v.style("hi-Latn-IN", "latin", latin = false, autoLanguage = false)) // Devanagari chosen
        assertEquals(0, loads, "nothing is read for anyone else")
        assertTrue(v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false) !== DictationStyle.PLAIN)
        assertEquals(1, loads)
    }

    @Test
    fun theHinglishLayoutIsHindiOnLatinLetters() {
        assertTrue(HinglishVoice.isHinglish("hi-Latn-IN", "latin"))
        assertTrue(HinglishVoice.isHinglish("hi_IN", "Latin"))
        assertFalse(HinglishVoice.isHinglish("hi-IN", "devanagari"))
        assertFalse(HinglishVoice.isHinglish("en-IN", "latin"))
        assertFalse(HinglishVoice.isHinglish("", "latin"))
    }

    @Test
    fun theModelIsAskedForLatinLettersWithThePromptAndTheRestIsKept() {
        val o = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false).options(base) { true }
        assertEquals(base.copy(language = "en", prompt = HinglishVoice.PROMPT, textLanguage = "hinglish"), o)
        assertTrue(HinglishVoice.PROMPT.length <= 200, "the protocol's limit for a prompt")
        assertTrue(HinglishVoice.PROMPT.all { it.code < 128 }, "the prompt is in Latin letters")
    }

    @Test
    fun anEngineThatIgnoresTheTextLanguageGetsTheRequestOf0113AndOnlyTheTextIsWrittenInLatinLetters() {
        // the Kaon Voice add-on of 0.1.13 would clean English-tagged Hinglish as English: it is asked for Hindi, as before
        val style = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(base, style.options(base) { false })
        assertEquals("Kal meeting hai.", style.text("कल मीटिंग है।", final = true))
    }

    @Test
    fun withDetectTheLanguageOnTheModelIsAskedAsTheUserChoseAndOnlyTheTextIsWrittenInLatinLetters() {
        val style = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = true)
        val auto = base.copy(language = "auto")
        assertEquals(auto, style.options(auto) { true })
        assertNull(style.options(auto) { true }.prompt)
        assertEquals("Meeting kal hai.", style.text("मीटिंग कल है।", final = true))
    }

    @Test
    fun devanagariInTheTranscriptIsWrittenAsTheDictionarySpellsIt() {
        val style = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Kal meeting hai.", style.text("कल मीटिंग है।", final = true))
        assertEquals("Kal office mein meeting hai, ok?", style.text("Kal office mein meeting hai, ok?", final = true))
        assertEquals("Haan, meeting kal hai", style.text("Haan, मीटिंग kal है", final = true))
    }

    @Test
    fun untilTheTableIsReadTheRulesAloneAreUsedAndItIsReadOnce() {
        val v = voice(later)
        val style = v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Achha hai.", style.text("अच्छा है।", final = true)) // the rules' own spelling
        v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(1, queued.size, "one read at a time")
        queued.removeAt(0).run()
        assertEquals("Accha hai.", style.text("अच्छा है।", final = true))
        v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertTrue(queued.isEmpty(), "read once")
        assertEquals(1, loads)
    }

    @Test
    fun aTableThatCannotBeReadLeavesTheRulesAndIsTriedAgainNextTime() {
        var tries = 0
        val v = voice { tries++; error("no asset") }
        val style = v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Achha", style.text("अच्छा", final = true))
        v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(2, tries)
    }

    /** The Hinglish style of a dictation whose options sent the prompt (the built-in engine, or a new add-on). */
    private fun sent(): DictationStyle =
        voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false).also { it.options(base) { true } }

    private val last = "Hindi ke words Roman spelling mein, English ke words English spelling mein."

    @Test
    fun theWholePromptOrItsLastSentenceComingBackIsDropped() {
        assertTrue(HinglishVoice.PROMPT.endsWith(" $last"), "the prompt's last sentence")
        assertEquals("", sent().text(HinglishVoice.PROMPT, final = true))
        assertEquals("", sent().text("Yeh Hindi aur English mein likha hai, jaise chat mein likhte hain. $last", final = true))
        assertEquals("", sent().text(last, final = true))
        assertEquals("", sent().text("$last $last", final = true), "repeated, as Whisper sometimes writes it")
        assertEquals("", sent().text("${HinglishVoice.PROMPT} ${HinglishVoice.PROMPT}", final = true))
        assertEquals("", sent().text("$last ${HinglishVoice.PROMPT}", final = true))
    }

    @Test
    fun anEchoInOtherSpellingsCapitalsOrDevanagariIsDropped() {
        assertEquals("", sent().text("hindi ke words roman spelling me english ke words english spelling me", final = true))
        assertEquals("", sent().text("HINDI KE WORDS ROMAN SPELLING MEIN, ENGLISH KE WORDS ENGLISH SPELLING MEIN!", final = true))
        assertEquals("", sent().text("हिंदी के words Roman spelling में, English के words English spelling में।", final = true))
        assertEquals("", sent().text("$last \uD83D\uDE42", final = true), "an emoji around words that all match is not read")
    }

    @Test
    fun earlierSentencesClausesAndPartsOfThePromptAreSpeechAndKept() {
        for (t in listOf(
            "Yeh Hindi aur English mein likha hai.",
            "Jaise chat mein likhte hain.",
            "Yeh Hindi aur English mein likha hai, jaise chat mein likhte hain.",
            "English ke words English spelling mein.", // part of the last sentence
            "Hindi ke words Roman spelling mein.",
            "Main hi rehte hain.",
            "Hum English mein hi rehte hain.",
            "Kal milte hain.",
            "$last Kal milte hain.", // the last sentence with real speech after it
            "Haan. $last",
        )) assertEquals(t, sent().text(t, final = true), t)
    }

    @Test
    fun nothingIsDroppedWhenNoPromptWasSent() {
        // "Detect the language" on: the model is asked as before, with no prompt, so nothing can come back
        val auto = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = true)
        auto.options(base.copy(language = "auto")) { true }
        val clause = "यह हिंदी और इंग्लिश में लिखा है।" // the prompt's first clause, as Hindi speech asked for "auto" can come out
        assertEquals(HinglishRomaniser(table).romanise(clause), auto.text(clause, final = true))
        assertEquals(HinglishVoice.PROMPT, auto.text(HinglishVoice.PROMPT, final = true))
        // the add-on of 0.1.13: asked for Hindi, with no prompt
        val old = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(base, old.options(base) { false })
        assertEquals(last, old.text(last, final = true))
        assertEquals(HinglishRomaniser(table).romanise(clause), old.text(clause, final = true))
        // a style whose options were never asked for sent nothing either
        val unasked = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(last, unasked.text(last, final = true))
    }

    @Test
    fun aPartialIsNeverDropped() {
        val style = sent()
        assertEquals(last, style.text(last, final = false), "the strip does not blank for a moment")
        assertEquals("", style.text(last, final = true))
    }

    @Test
    fun theEngineIsOnlyAskedWhenTheStyleNeedsToKnow() {
        var asked = 0
        val ask = { asked++; true }
        DictationStyle.PLAIN.options(base, ask)
        voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = true).options(base, ask)
        voice().style("en-US", "latin", latin = true, autoLanguage = false).options(base, ask)
        assertEquals(0, asked)
        voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false).options(base, ask)
        assertEquals(1, asked)
    }

    @Test
    fun spellingsOfOneWordFoldTogetherForTheComparisonOnly() {
        for ((a, b) in listOf("theek" to "thik", "mein" to "me", "hain" to "hai", "hai" to "he", "yeh" to "ye", "kuchh" to "kuch", "accha" to "acha", "rehte" to "rahte")) {
            assertEquals(HinglishVoice.fold(a), HinglishVoice.fold(b), "$a / $b")
        }
        assertTrue(HinglishVoice.fold("kal") != HinglishVoice.fold("kaam"))
        assertTrue(HinglishVoice.fold("words") != HinglishVoice.fold("word"))
    }

    @Test
    fun earlierPromptsAreNoLongerEchoes() {
        // the first version of this feature had a sendable prompt, the second a last sentence people could say
        assertEquals("Kal office mein meeting hai.", sent().text("Kal office mein meeting hai.", final = true))
        assertEquals("Kuch words English mein hi rehte hain.", sent().text("Kuch words English mein hi rehte hain.", final = true))
    }

    @Test
    fun theShippedTableIsTheOneTheKeyboardReads() {
        val file = File("src/main/assets/${HinglishVoice.TABLE_ASSET}")
        assertTrue(file.isFile, file.absolutePath)
        val t = file.inputStream().use { HinglishRomaniser.readTable(it) }
        val style = HinglishVoice({ t }, now).style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Kal milte hain.", style.text("कल मिलते हैं।", final = true))
        assertEquals("Mujhe nahi pata, accha.", style.text("मुझे नहीं पता, अच्छा।", final = true))
        assertEquals("Phone par message kar do.", style.text("फोन पर मैसेज कर दो।", final = true))
    }
}
