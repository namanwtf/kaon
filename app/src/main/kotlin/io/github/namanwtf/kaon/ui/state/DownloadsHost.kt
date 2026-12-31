package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.langpacks.PackFileKind

/** One thing Kaon downloaded on a tap and keeps on the phone (Settings, Updates, "What's downloaded"). */
sealed interface DownloadItem {
    /** The room it takes on the phone. */
    val bytes: Long

    /** The release it came from (`language-packs-1`, ...): what the list says it is from. */
    val release: String

    /** A language pack (docs/MULTILANGUAGE.md): its id (`bn`) and what it holds. */
    data class Pack(val id: String, val kinds: List<PackFileKind>, override val bytes: Long, override val release: String = "") : DownloadItem

    /**
     * A translation language (both directions with English) and how many files it is. [needsEngine]: its models are on the
     * phone but the engine is not (it translates once the engine is downloaded again). [engineGoesToo]: deleting it deletes the
     * engine as well, that many bytes (the last language with the engine on the phone); 0 when not.
     */
    data class Translation(
        val code: String,
        val files: Int,
        override val bytes: Long,
        override val release: String = "",
        val needsEngine: Boolean = false,
        val engineGoesToo: Long = 0L,
    ) : DownloadItem

    /** The translation engine of this phone's ABI. */
    data class Engine(val abi: String, override val bytes: Long, override val release: String = "") : DownloadItem

    /**
     * A "Better suggestions" next-word model of one language (docs/PREDICTION_PACKS.md): its language (`en`); with [emoji], the
     * "Emoji in your languages" lists of one language instead (docs/EMOJI.md).
     */
    data class Prediction(val id: String, override val bytes: Long, override val release: String = "", val emoji: Boolean = false) : DownloadItem

    /** "Kaon in <language>" (docs/TRANSLATIONS.md): its language tag (`es`, `zh-Hans`) and its id. */
    data class Translated(val tag: String, override val bytes: Long, override val release: String = "", val id: String = tag) : DownloadItem

    /** Writing help: its model and this phone's engine (docs/WRITING_HELP.md), deleted together. */
    data class Writing(override val bytes: Long, override val release: String = "") : DownloadItem

    /** The sticker pack (docs/STICKERS.md); the user's own stickers are not a download and stay. */
    data class Stickers(override val bytes: Long, override val release: String = "") : DownloadItem

    /**
     * One voice pack ("Voice packs", docs/VOICE.md) for its languages ([languages], `lang` keys): its own file, with the speech
     * engine and voice detectors when it is the only pack on the phone (deleting it deletes them too). Independent of [Speech].
     */
    data class VoicePack(val pack: String, val languages: List<String>, override val bytes: Long, override val release: String = "") : DownloadItem

    /** Voice typing's speech model (its two files). */
    data class Speech(override val bytes: Long, override val release: String = io.github.namanwtf.kaon.updater.VoiceModelSource.TAG) : DownloadItem
}

/** What the list of downloads needs: the items on the phone now (Compose state) and Delete. */
interface DownloadsHost {
    val items: List<DownloadItem>

    /** Deletes [item] from the phone. */
    fun remove(item: DownloadItem)

    /** Looks at the files again (when the screen comes back). */
    fun refresh()
}

/** A stand-in for previews and tests: nothing downloaded. */
object NoDownloads : DownloadsHost {
    override val items: List<DownloadItem> = emptyList()
    override fun remove(item: DownloadItem) {}
    override fun refresh() {}
}
