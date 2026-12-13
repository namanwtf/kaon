package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.langpacks.PackFileKind

/** One thing Kaon downloaded on a tap and keeps on the phone (Settings, Updates, "What's downloaded"). */
sealed interface DownloadItem {
    /** The room it takes on the phone. */
    val bytes: Long

    /** A language pack (docs/MULTILANGUAGE.md): its id (`bn`) and what it holds. */
    data class Pack(val id: String, val kinds: List<PackFileKind>, override val bytes: Long) : DownloadItem

    /** A translation language (both directions with English) and how many files it is. */
    data class Translation(val code: String, val files: Int, override val bytes: Long) : DownloadItem

    /** The translation engine of this phone's ABI. */
    data class Engine(val abi: String, override val bytes: Long) : DownloadItem

    /** Voice typing's speech model (its two files). */
    data class Speech(override val bytes: Long) : DownloadItem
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
