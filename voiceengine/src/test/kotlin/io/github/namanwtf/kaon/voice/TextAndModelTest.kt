package io.github.namanwtf.kaon.voice

import io.github.namanwtf.kaon.voice.engine.WhisperContext
import io.github.namanwtf.kaon.voice.model.ModelFiles
import io.github.namanwtf.kaon.voice.session.ThreadPolicy
import io.github.namanwtf.kaon.voice.text.DefaultDictationCleaner
import io.github.namanwtf.kaon.voice.text.WhisperArtifacts
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WhisperArtifactsTest {
    @Test fun removesSoundTags() {
        assertEquals("", WhisperArtifacts.strip("[BLANK_AUDIO]"))
        assertEquals("", WhisperArtifacts.strip(" [ Silence ] "))
        assertEquals("hello there", WhisperArtifacts.strip("[Music] hello there (applause)"))
        assertEquals("hello", WhisperArtifacts.strip("♪ hello ♪"))
        assertEquals("", WhisperArtifacts.strip("(speaking in foreign language)"))
    }

    @Test fun keepsOrdinaryParentheses() {
        assertEquals("call me (tomorrow) please", WhisperArtifacts.strip("call me (tomorrow) please"))
    }

    @Test fun dropsSubtitleCredits() {
        assertEquals("", WhisperArtifacts.strip("Subtitles by the Amara.org community"))
        assertEquals("good morning", WhisperArtifacts.strip("good morning"))
    }

    @Test fun keepsNonLatinSpeech() {
        assertEquals("नमस्ते दुनिया", WhisperArtifacts.strip("नमस्ते  दुनिया"))
    }

    @Test fun cleanerPipelineStripsThenCleans() {
        val seen = mutableListOf<String>()
        val languages = mutableListOf<String?>()
        val c = DefaultDictationCleaner { text, lang -> seen += text; languages += lang; text.uppercase() }
        assertEquals("HELLO", c.clean("[Music] hello", "en"))
        assertEquals(listOf("hello"), seen)
        assertEquals(listOf<String?>("en"), languages)
        assertEquals("", c.clean("[BLANK_AUDIO]", null))
        assertEquals(1, seen.size) // nothing left, so the cleaner is not even called
    }

    @Test fun defaultCleanerUsesTheModuleCleaner() {
        // the module's rules: filler removed, sentence capitalised
        assertEquals("Hello world", DefaultDictationCleaner().clean("  um hello world ", "en"))
    }
}

class ModelFilesTest {
    @Test fun sha256OfKnownInput() {
        val h = ModelFiles.sha256(ByteArrayInputStream("abc".toByteArray()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", h.sha256)
        assertEquals(3, h.size)
    }

    @Test fun sha256CopiesToSinkAndReportsProgress() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        var last = 0L
        val h = ModelFiles.sha256(ByteArrayInputStream(data), out) { last = it }
        assertEquals(data.toList(), out.toByteArray().toList())
        assertEquals(data.size.toLong(), last)
        assertEquals(data.size.toLong(), h.size)
    }

    @Test fun recognisesGgmlHeader() {
        assertTrue(ModelFiles.looksLikeGgml(byteArrayOf(0x6c, 0x6d, 0x67, 0x67, 1, 2)))
        assertFalse(ModelFiles.looksLikeGgml(byteArrayOf(0x47, 0x47, 0x55, 0x46)))
        assertFalse(ModelFiles.looksLikeGgml(byteArrayOf()))
    }

    @Test fun parsesPinsAndSkipsUnpinned() {
        val good = "a".repeat(64)
        val pins = ModelFiles.parsePins(
            """
            # comment
            UNPINNED  ggml-base-q5_1.bin
            $good  ggml-silero-v6.2.0.bin   # trailing comment
            nothex  broken.bin
            """.trimIndent(),
        )
        assertEquals(mapOf("ggml-silero-v6.2.0.bin" to good), pins)
    }

    @Test fun abbreviatesHashes() {
        assertEquals("01234567…89abcdef", ModelFiles.abbreviate("01234567" + "0".repeat(48) + "89abcdef"))
    }
}

class ThreadPolicyTest {
    @Test fun explicitRequestWinsWithinBounds() {
        assertEquals(3, ThreadPolicy.resolve(3, 8))
        assertEquals(8, ThreadPolicy.resolve(64, 8))
    }

    @Test fun automaticUsesHalfTheCoresBetweenTwoAndFour() {
        assertEquals(2, ThreadPolicy.resolve(0, 2))
        assertEquals(2, ThreadPolicy.resolve(0, 4))
        assertEquals(4, ThreadPolicy.resolve(0, 8))
        assertEquals(4, ThreadPolicy.resolve(0, 16))
    }

    @Test fun partialEncoderWindowScalesWithAudio() {
        assertEquals(384, WhisperContext.fastAudioContext(16_000)) // 1 s: floor
        assertEquals(850, WhisperContext.fastAudioContext(16_000 * 15)) // 15 s: 750 + 100
        assertEquals(1500, WhisperContext.fastAudioContext(16_000 * 40)) // never above the full window
    }
}
