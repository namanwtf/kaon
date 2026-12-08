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
        val o = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false).options(base, readsTextLanguage = true)
        assertEquals(base.copy(language = "en", prompt = HinglishVoice.PROMPT, textLanguage = "hinglish"), o)
        assertTrue(HinglishVoice.PROMPT.length <= 200, "the protocol's limit for a prompt")
        assertTrue(HinglishVoice.PROMPT.all { it.code < 128 }, "the prompt is in Latin letters")
    }

    @Test
    fun anEngineThatIgnoresTheTextLanguageGetsTheRequestOf0113AndOnlyTheTextIsWrittenInLatinLetters() {
        // the Kaon Voice add-on of 0.1.13 would clean English-tagged Hinglish as English: it is asked for Hindi, as before
        val style = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(base, style.options(base, readsTextLanguage = false))
        assertEquals("Kal meeting hai.", style.text("कल मीटिंग है।"))
    }

    @Test
    fun withDetectTheLanguageOnTheModelIsAskedAsTheUserChoseAndOnlyTheTextIsWrittenInLatinLetters() {
        val style = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = true)
        val auto = base.copy(language = "auto")
        assertEquals(auto, style.options(auto, readsTextLanguage = true))
        assertNull(style.options(auto, readsTextLanguage = true).prompt)
        assertEquals("Meeting kal hai.", style.text("मीटिंग कल है।"))
    }

    @Test
    fun devanagariInTheTranscriptIsWrittenAsTheDictionarySpellsIt() {
        val style = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Kal meeting hai.", style.text("कल मीटिंग है।"))
        assertEquals("Kal office mein meeting hai, ok?", style.text("Kal office mein meeting hai, ok?"))
        assertEquals("Haan, meeting kal hai", style.text("Haan, मीटिंग kal है"))
    }

    @Test
    fun untilTheTableIsReadTheRulesAloneAreUsedAndItIsReadOnce() {
        val v = voice(later)
        val style = v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Achha hai.", style.text("अच्छा है।")) // the rules' own spelling
        v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(1, queued.size, "one read at a time")
        queued.removeAt(0).run()
        assertEquals("Accha hai.", style.text("अच्छा है।"))
        v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertTrue(queued.isEmpty(), "read once")
        assertEquals(1, loads)
    }

    @Test
    fun aTableThatCannotBeReadLeavesTheRulesAndIsTriedAgainNextTime() {
        var tries = 0
        val v = voice { tries++; error("no asset") }
        val style = v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Achha", style.text("अच्छा"))
        v.style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals(2, tries)
    }

    private val latin get() = voice().style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)

    @Test
    fun theWholePromptComingBackIsDropped() {
        assertEquals("", latin.text(HinglishVoice.PROMPT))
        assertEquals("", latin.text("Yeh Hindi aur English mein likha hai, jaise chat mein likhte hain. Kuch words English mein hi rehte hain."))
        // twice, as Whisper sometimes writes it
        assertEquals("", latin.text("${HinglishVoice.PROMPT} ${HinglishVoice.PROMPT}"))
    }

    @Test
    fun theLastSentenceOrTheLastSentencesOfThePromptAreDropped() {
        assertEquals("", latin.text("Kuch words English mein hi rehte hain."))
        assertEquals("", latin.text("Jaise chat mein likhte hain. Kuch words English mein hi rehte hain."))
        assertEquals("", latin.text("jaise chat mein likhte hain kuch words english mein hi rehte hain"))
    }

    @Test
    fun anySentenceOrClauseOfThePromptOnItsOwnIsDropped() {
        assertEquals("", latin.text("Yeh Hindi aur English mein likha hai."))
        assertEquals("", latin.text("Jaise chat mein likhte hain."))
        assertEquals("", latin.text("Yeh Hindi aur English mein likha hai. Kuch words English mein hi rehte hain."))
    }

    @Test
    fun theEndOfThePromptCutMidSentenceIsDropped() {
        assertEquals("", latin.text("English mein hi rehte hain."))
        assertEquals("", latin.text("words English mein hi rehte hain"))
    }

    @Test
    fun anEchoInOtherSpellingsOrInDevanagariIsDropped() {
        assertEquals("", latin.text("Kuchh words English me hi rehte hai."))
        assertEquals("", latin.text("Ye Hindi aur English me likha he, jaise chat me likhte hai."))
        assertEquals("", latin.text("कुछ words English में ही रहते हैं।"))
        assertEquals("", latin.text("KUCH WORDS ENGLISH MEIN HI REHTE HAIN!"))
    }

    @Test
    fun wordsOfThePromptInsideAnythingElseAreKept() {
        assertEquals("Kuch words English mein bolo.", latin.text("Kuch words English mein bolo."))
        assertEquals("Rehte hain.", latin.text("Rehte hain."))
        assertEquals("Mein likhte hain.", latin.text("Mein likhte hain."))
        assertEquals("Hi rehte hain", latin.text("Hi rehte hain")) // three words: too short to be sure
        assertEquals("Haan. Kuch words English mein hi rehte hain.", latin.text("Haan. Kuch words English mein hi rehte hain."))
        assertEquals("Chat mein likhte hain.", latin.text("Chat mein likhte hain."))
        assertEquals("Kal milte hain.", latin.text("Kal milte hain."))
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
    fun theOldPromptIsNoLongerAnEcho() {
        // 0.1.13 had no prompt on this layout; the first version of this feature had a sendable one. Its words are text now.
        assertEquals("Kal office mein meeting hai.", latin.text("Kal office mein meeting hai."))
    }

    @Test
    fun theShippedTableIsTheOneTheKeyboardReads() {
        val file = File("src/main/assets/${HinglishVoice.TABLE_ASSET}")
        assertTrue(file.isFile, file.absolutePath)
        val t = file.inputStream().use { HinglishRomaniser.readTable(it) }
        val style = HinglishVoice({ t }, now).style("hi-Latn-IN", "latin", latin = true, autoLanguage = false)
        assertEquals("Kal milte hain.", style.text("कल मिलते हैं।"))
        assertEquals("Mujhe nahi pata, accha.", style.text("मुझे नहीं पता, अच्छा।"))
        assertEquals("Phone par message kar do.", style.text("फोन पर मैसेज कर दो।"))
    }
}
