package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.voicecleanup.CleanOptions
import io.github.namanwtf.kaon.voicecleanup.TranscriptCleaner
import kotlin.test.Test
import kotlin.test.assertEquals

class DictationTextTest {
    private val addonCleaner = TranscriptCleaner(CleanOptions()) // what the add-on runs before it sends a transcript

    private val samples = listOf(
        "um so i i want to go to the market tomorrow" to "en",
        "meet me at five thirty, no wait, six" to "en",
        "the quick brown fox jumps over the lazy dog" to "en",
        "hello, how are you? i am fine." to "en",
        "visit example.com or mail me at me@example.com" to "en",
        "the price is 3.5 dollars (about 4 euros)" to "en",
        "मैं कल बाज़ार जाऊँगा। तुम कब आओगे" to "hi",
        "hola, ¿cómo estás? muy bien, gracias" to "es",
        "I'll call you at 5 p.m. e.g. after lunch" to "en",
    )

    @Test
    fun textTheAddonAlreadyCleanedComesOutUnchanged() {
        for ((raw, lang) in samples) {
            val cleaned = addonCleaner.cleanText(raw, lang)
            assertEquals(cleaned, DictationText.prepare(cleaned, lang, multiLine = true), "changed '$cleaned'")
        }
    }

    @Test
    fun speechModelArtefactsAreStrippedAndAnEmptyResultIsEmpty() {
        assertEquals("Hello there.", DictationText.prepare("[BLANK_AUDIO] Hello there. (music)", "en", true))
        assertEquals("", DictationText.prepare("[BLANK_AUDIO]", "en", true))
        assertEquals("", DictationText.prepare("   ", "en", true))
        assertEquals("", DictationText.prepare("", null, true))
    }

    @Test
    fun thePassDoesNotChangeWhatWasSaid() {
        // no fillers removed, no corrections applied, no capitals or ending punctuation added: that is the add-on's job
        assertEquals("um so i went there", DictationText.prepare("um so i went there", "en", true))
        assertEquals("at five, no wait, six", DictationText.prepare("at five, no wait, six", "en", true))
    }

    @Test
    fun lineBreaksBecomeSpacesInASingleLineFieldAndStayInAMultiLineOne() {
        assertEquals("Line one.\nLine two.", DictationText.prepare("Line one.\nLine two.", "en", multiLine = true))
        assertEquals("Line one. Line two.", DictationText.prepare("Line one.\nLine two.", "en", multiLine = false))
        assertEquals("a b", DictationText.prepare("a\r\n\r\nb", "en", multiLine = false))
    }

    @Test
    fun anUnknownOrAutoLanguageStillWorks() {
        assertEquals("Hello.", DictationText.prepare("Hello.", "auto", true))
        assertEquals("Hello.", DictationText.prepare("Hello.", "xx", true))
        assertEquals("Hello.", DictationText.prepare("Hello.", null, true))
    }
}
