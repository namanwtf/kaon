package io.github.namanwtf.kaon.dictation

import io.github.namanwtf.kaon.ui.state.SpokenLanguage
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Which voice packs are on the phone, for a mic tap ("Voice packs", docs/VOICE.md): read on a background thread when a field
 * starts, as [VoiceReadiness] reads the speech model, so that the tap does no disk work on the main thread. A pack alone is
 * enough for the languages it serves: with one on the phone for the layout's language, the tap dictates without the speech
 * model. [servesForTap] answers from the last read; when that says "no" it looks once more on the disk (a few file lookups in
 * the app's private storage, only on a tap that would otherwise open the setup screen). A pack downloaded or removed in this
 * process is seen at once ([changed], from the pack's download controller).
 */
class PackReadiness(private val packs: SpeechPacks, private val io: Executor) {
    @Volatile
    private var ready: Set<String>? = null

    @Volatile
    private var seen = changes.get()

    fun refresh() {
        val at = changes.get()
        io.execute {
            val r = read()
            if (changes.get() == at) ready = r
        }
    }

    private fun read(): Set<String> = runCatching { packs.readyPacks().toSet() }.getOrDefault(emptySet())

    /** A verified pack serves [spoken] (the layout's language: "Detect the language" without Whisper uses it too). */
    fun servesForTap(spoken: SpokenLanguage): Boolean {
        val pack = runCatching { packs.routeFor(spoken.language, spoken.textLanguage, spoken.locale, whisperDetects = false) }.getOrNull()?.pack
            ?: return false
        val now = changes.get()
        if (now != seen) {
            seen = now
            ready = null
        }
        val known = ready ?: read().also { ready = it }
        if (pack in known) return true
        return runCatching { packs.ready(pack) }.getOrDefault(false).also { if (it) ready = known + pack }
    }

    companion object {
        private val changes = AtomicInteger(0)

        /** A pack was downloaded or removed in this process: every keyboard reads the packs again on its next tap. */
        fun changed() {
            changes.incrementAndGet()
        }
    }
}
