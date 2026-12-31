package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.dictation.SpeechPackCatalog
import io.github.namanwtf.kaon.dictation.dictationLanguage

/** One voice pack that one or more of the user's languages can use (Settings, Voice typing, "Voice packs"). */
class VoicePackOffer(
    val pack: String,
    /** The user's languages it serves, as the keyboard dictates them ("hi", "en", [SpeechPackCatalog.HINGLISH]). */
    val languages: List<String>,
    /** About the room it takes on the phone, with the engine and voice detector of a first pack. */
    val megabytes: Int,
    /** Its files as the offline edition names them (release and name). */
    val files: List<ReleaseFile>,
    val host: SpeechModelHost,
)

/** What "Voice packs" shows: a pack for each of the user's languages that has one, and the languages that stay on Whisper. */
class VoicePacks(val offers: List<VoicePackOffer>, val whisperOnly: List<String>) {
    companion object {
        val NONE = VoicePacks(emptyList(), emptyList())

        /**
         * The dictation language of each enabled layout ([layouts], "hi_inscript", "hi_latn_qwerty", "nb_qwerty"), as the keyboard
         * asks for it ([dictationLanguage]; the Hinglish layout as [SpeechPackCatalog.HINGLISH]), each once, in their order.
         */
        fun languagesOf(layouts: List<String>): List<String> = layouts.mapNotNull { id ->
            val parts = id.lowercase().split('_')
            when {
                parts.size >= 2 && parts[0] == "hi" && parts[1] == "latn" -> SpeechPackCatalog.HINGLISH
                parts[0] in NOT_LANGUAGES -> null
                else -> dictationLanguage(parts[0], auto = false).takeIf { it != "auto" }
            }
        }.distinct()

        /** For [languages]: the packs that serve them (pack id to its languages, in order) and the languages no pack serves. */
        fun plan(languages: List<String>, catalog: SpeechPackCatalog): Pair<Map<String, List<String>>, List<String>> {
            val packs = LinkedHashMap<String, MutableList<String>>()
            val whisper = ArrayList<String>()
            for (l in languages) {
                val route = catalog.route(l, if (l == SpeechPackCatalog.HINGLISH) l else null)
                if (route == null) whisper += l else packs.getOrPut(route.pack) { ArrayList() } += l
            }
            return packs to whisper
        }

        private val NOT_LANGUAGES = setOf("numeric", "phone", "symbols1", "symbols2")
    }
}
