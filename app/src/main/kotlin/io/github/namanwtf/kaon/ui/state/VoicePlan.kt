package io.github.namanwtf.kaon.ui.state

/**
 * What voice typing recommends for the user's languages (Settings, Voice typing, "Voice typing for your languages", and the
 * setup screen's download step): the best choice per language, so that nobody has to choose between engines. A language
 * with a voice pack gets its pack; the languages without one get the speech model. "Detect the language" adds nothing (as in
 * 0.1.39: with only packs a dictation is in the keyboard's language, and the speech model stays a choice the user makes, under
 * "More voice options" or "Speech model instead"; [detectNeedsModel] says so). With "Use voice packs" off ([packsOn] false)
 * every language gets the speech model, exactly as the switch has always meant. Only the
 * presentation follows this: every download still happens on a tap, through the same hosts.
 *
 * [get] is what of that is not on the phone yet (missing, downloading, or stopped), packs first; [megabytes] is the room it
 * takes, each shared file counted once (the packs' engine and voice detectors with the first pack only, and none of the voice
 * detector the speech model brings when it is on the phone).
 */
class VoicePlan(
    /** The user's languages as the packs name them ("hi", "en", [io.github.namanwtf.kaon.dictation.SpeechPackCatalog.HINGLISH]), each once; empty when unknown. */
    val languages: List<String>,
    val get: List<Item>,
    val megabytes: Int,
    /** The languages the speech model is for: those no pack serves (every one without packs). */
    val modelFor: List<String> = languages,
    /**
     * "Detect the language" is on, packs serve every language and the speech model is not on the phone: detecting needs the
     * speech model, which is not asked for (the setup screen says so in one calm sentence, as 0.1.39 did).
     */
    val detectNeedsModel: Boolean = false,
) {
    /** One recommended download: the speech model, or a voice pack. */
    sealed interface Item {
        val host: SpeechModelHost

        /** The speech model (about [MODEL_MEGABYTES] with its voice detector). */
        class Model(override val host: SpeechModelHost) : Item

        class Pack(val offer: VoicePackOffer) : Item {
            override val host: SpeechModelHost get() = offer.host
        }
    }

    /** Everything recommended is on the phone. */
    val ready: Boolean get() = get.isEmpty()

    /** The recommended downloads running now. */
    val running: List<Item> get() = get.filter { it.host.state is SpeechModelState.Downloading }

    /** The first recommended download that stopped, if one did. */
    val failed: Item? get() = get.firstOrNull { it.host.state is SpeechModelState.Failed }

    /** How far the running downloads are together; null while their size is not known. */
    val fraction: Float?
        get() {
            val states = running.map { it.host.state as SpeechModelState.Downloading }
            val total = states.sumOf { it.total }
            return if (states.isEmpty() || states.any { it.total <= 0 }) null else (states.sumOf { it.done }.toFloat() / total).coerceIn(0f, 1f)
        }

    /** The languages the missing downloads are for (each once, in the user's order). */
    val missingFor: List<String>
        get() {
            val wanted = get.filterIsInstance<Item.Pack>().flatMap { it.offer.languages } + if (get.any { it is Item.Model }) modelFor else emptyList()
            return languages.filter { it in wanted }.ifEmpty { wanted.distinct() }
        }

    /** Only voice packs are missing and the speech model is on the phone: voice typing works, a pack would make it better. */
    fun onlyBetter(speech: SpeechModelState): Boolean =
        get.isNotEmpty() && get.all { it is Item.Pack } && speech is SpeechModelState.Ready

    companion object {
        /** The speech model's size as the screens give it (its file and its voice detector, about). */
        const val MODEL_MEGABYTES: Int = io.github.namanwtf.kaon.dictation.VoiceModels.APPROX_MEGABYTES

        fun of(speech: SpeechModelHost, packs: VoicePacks, packsOn: Boolean, detectLanguage: Boolean): VoicePlan {
            val offers = if (packsOn) packs.offers else emptyList()
            val languages = (packs.offers.flatMap { it.languages } + packs.whisperOnly).distinct()
            // the speech model: for the languages no pack serves, and for everything without packs; never only for "Detect the
            // language" (0.1.39's choice: a phone whose languages all have their pack stays light)
            val modelWanted = offers.isEmpty() || packs.whisperOnly.isNotEmpty()
            val modelReady = speech.state is SpeechModelState.Ready
            val packsToGet = offers.filter { it.host.state !is SpeechModelState.Ready }
            val get = ArrayList<Item>()
            packsToGet.mapTo(get) { Item.Pack(it) }
            if (modelWanted && !modelReady) get += Item.Model(speech)
            var mb = packsToGet.sumOf { it.ownMegabytes }
            if (packsToGet.isNotEmpty() && offers.none { it.host.state is SpeechModelState.Ready }) {
                // the engine and the voice detectors come once, with the first pack; the speech model's detector is reused
                val first = packsToGet.first()
                mb += first.megabytes - first.ownMegabytes
                if (modelReady || get.any { it is Item.Model }) mb -= first.sharedWithModelMegabytes
            }
            if (get.any { it is Item.Model }) mb += MODEL_MEGABYTES
            val modelFor = if (offers.isEmpty()) languages else packs.whisperOnly
            return VoicePlan(languages, get, mb.coerceAtLeast(0), modelFor, detectNeedsModel = detectLanguage && !modelWanted && !modelReady)
        }
    }
}
