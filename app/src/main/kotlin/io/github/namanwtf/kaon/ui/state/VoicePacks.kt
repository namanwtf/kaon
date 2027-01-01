package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.dictation.SpeechPackCatalog

/** One voice pack that one or more of the user's languages can use (Settings, Voice typing, "Voice packs"). */
class VoicePackOffer(
    val pack: String,
    /** The user's languages it serves, as their `lang` keys ("hi", "en", "sr-Latn", [SpeechPackCatalog.HINGLISH]). */
    val languages: List<String>,
    /** About the room it takes on the phone, with the engine and voice detector of a first pack. */
    val megabytes: Int,
    /** Its files as the offline edition names them (release and name). */
    val files: List<ReleaseFile>,
    val host: SpeechModelHost,
    /** The pack's own file alone (what a second pack adds: the engine and voice detectors are shared). */
    val ownMegabytes: Int = megabytes,
    /** Of the engine and voice detectors, what the speech model already brings when it is on the phone (its voice detector). */
    val sharedWithModelMegabytes: Int = 0,
)

/** One of the user's languages as the keyboard dictates it (in `dictation`: the keyboard reads it too). */
typealias SpokenLanguage = io.github.namanwtf.kaon.dictation.SpokenLanguage

/** What "Voice packs" shows: a pack for each of the user's languages that has one, and the languages that stay on Whisper. */
class VoicePacks(val offers: List<VoicePackOffer>, val whisperOnly: List<String>) {
    /** Every one of the user's languages has a pack: voice typing needs no speech model (but for "Detect the language"). */
    val allCovered: Boolean get() = offers.isNotEmpty() && whisperOnly.isEmpty()

    /** Every offered pack is on the phone, verified. */
    val allReady: Boolean get() = offers.isNotEmpty() && offers.all { it.host.state is SpeechModelState.Ready }

    /** About the room all offered packs take together (the shared engine and voice detectors once). */
    val megabytes: Int get() = if (offers.isEmpty()) 0 else offers.first().let { it.megabytes - it.ownMegabytes } + offers.sumOf { it.ownMegabytes }

    companion object {
        val NONE = VoicePacks(emptyList(), emptyList())

        /**
         * How each enabled layout ([layouts], "hi_inscript", "hi_latn_qwerty", "sr_latn_qwertz") is dictated, each once, in their
         * order: its dictation language ([dictationLanguage]), its locale ([localeOf]: the layout's `locale:`, "sr-Latn-RS"; null
         * when unknown, then the id's language), and the Hinglish layout's clean-up language.
         */
        fun languagesOf(layouts: List<String>, localeOf: (String) -> String? = { null }): List<SpokenLanguage> =
            layouts.mapNotNull { id -> io.github.namanwtf.kaon.dictation.spokenLanguageOf(id, localeOf(id)) }.distinct()

        /**
         * For [languages]: the packs that serve them (pack id to the languages, as the `lang` keys they use: "de", "sr-Latn",
         * "zh-TW", [SpeechPackCatalog.HINGLISH]) and the dictation languages no pack serves, each once.
         */
        fun plan(languages: List<SpokenLanguage>, catalog: SpeechPackCatalog): Pair<Map<String, List<String>>, List<String>> {
            val packs = LinkedHashMap<String, MutableList<String>>()
            val whisper = ArrayList<String>()
            for (l in languages) {
                val key = catalog.key(l.language, l.textLanguage, l.locale)
                if (key == null) { if (l.language !in whisper) whisper += l.language }
                else packs.getOrPut(catalog.languages.getValue(key).pack) { ArrayList() }.let { if (key !in it) it += key }
            }
            return packs to whisper
        }

    }
}

/** The `locale:` line of the app's layout [id] (assets/layouts/<id>.layout, "sr-Latn-RS"); null when there is none. */
fun layoutLocaleOf(context: android.content.Context, id: String): String? = try {
    if (!id.matches(Regex("[a-z0-9_]{1,64}"))) null
    else context.assets.open("layouts/$id.layout").bufferedReader().useLines { lines ->
        lines.take(40).firstOrNull { it.startsWith("locale:") }?.substringAfter(':')?.trim()?.ifEmpty { null }
    }
} catch (_: java.io.IOException) {
    null
}
