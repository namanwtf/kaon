package io.github.namanwtf.kaon.voicecleanup

/** Turns raw speech-to-text output into clean written text. Real rules land in the voice PR. */
object TranscriptCleaner {
    fun clean(raw: String): String = raw.trim()
}
