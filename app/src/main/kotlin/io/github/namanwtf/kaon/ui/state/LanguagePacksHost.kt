package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.langpacks.optionalFor
import io.github.namanwtf.kaon.updater.UpdateError

/** Where a language pack is: not on the phone, downloading, on it, or what went wrong. */
sealed interface PackState {
    data object Missing : PackState

    /** Downloading: bytes so far of about [total]; [file] is the file being fetched now (its name in the release). */
    data class Downloading(val done: Long, val total: Long, val file: String? = null) : PackState {
        val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    /**
     * On the phone and verified; [bytes] is the room it takes. A pack of an older release types as before and lacks the files a
     * newer one added ([missing], e.g. the next-word table): [update] bytes to download them. The last try to get them found
     * them not published yet ([notPublished]) or stopped on [error]; the pack stays usable either way. Of [missing], [older] is
     * on the phone in an older release's version, still used (the catalog's `older` lines): its newer version is the update.
     */
    data class Ready(
        val bytes: Long,
        val update: Long = 0,
        val missing: List<PackFileKind> = emptyList(),
        val notPublished: Boolean = false,
        val error: UpdateError? = null,
        val older: List<PackFileKind> = emptyList(),
    ) : PackState {
        /** What is on the phone of [kinds] (a pack's): all but what is [missing] and not there in an [older] version. */
        fun stored(kinds: List<PackFileKind>): List<PackFileKind> = kinds - (missing - older.toSet()).toSet()
    }

    /** The last download stopped: [error] says why. The language was not added. */
    data class Failed(val error: UpdateError) : PackState

    /**
     * The release answered "not found" for a file the pack cannot do without, before a byte arrived (and the first release,
     * for a file it carries too): the packs are not published yet. Nothing was added.
     */
    data object NotPublished : PackState
}

/**
 * A language pack as Settings shows it: [id] (`bn`, `sr-latn`), the [layouts] it serves, what it holds ([kinds]: dictionary,
 * Latin-letters table and rules, emoji names), [files] files, what it costs to download and to keep, and its [state].
 */
data class PackRow(
    val id: String,
    val layouts: List<String>,
    val kinds: List<PackFileKind>,
    val files: Int,
    val downloadBytes: Long,
    val diskBytes: Long,
    val state: PackState,
    /** The files the user gets, as assets of Kaon's releases: what the offline edition says to fetch and import. */
    val releaseFiles: List<ReleaseFile> = emptyList(),
) {
    /** The layout [layoutId] of this pack can be switched on without a download (a Latin-letters layout needs its table). */
    fun readyFor(layoutId: String): Boolean {
        val s = state as? PackState.Ready ?: return false
        return s.missing.none { !it.optionalFor(layoutId) }
    }
}

/**
 * What Settings, Languages needs from the language packs (docs/MULTILANGUAGE.md, "Language packs"). Everything happens on a
 * tap; the keyboard only reads the packs that are on the phone.
 */
interface LanguagePacksHost {
    /** Every pack of the catalog, in its order. Backed by Compose state. */
    val packs: List<PackRow>

    /** The release the packs come from (the catalog's release line, `language-packs-N`). */
    val release: String get() = io.github.namanwtf.kaon.langpacks.LanguagePackCatalog.FIRST_RELEASE

    /** The pack the layout [layoutId] needs (a layout of the user's own: its base's); null for a layout whose data is in the APK. */
    fun packOf(layoutId: String): PackRow? {
        val id = io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds.baseOf(layoutId)
        return packs.firstOrNull { id in it.layouts }
    }

    /** A download is under way (one at a time). */
    val busy: Boolean get() = packs.any { it.state is PackState.Downloading }

    /**
     * Downloads the pack [id] from Kaon's GitHub release, every file verified against the pins in the app; once all of it is
     * on the phone, the layout [thenAdd] (if any) is switched on. A download that does not finish adds nothing.
     */
    fun download(id: String, thenAdd: String?)

    /** Stops the running download and deletes what it had downloaded; nothing is added. */
    fun cancel()

    /** Deletes the pack [id] (a file another pack on the phone shares stays). Its layouts then type without its data. */
    fun remove(id: String)

    /** Clears an error (or the note that packs are not published yet). */
    fun dismiss(id: String)

    /** Looks at the files again (when the screen comes back). */
    fun refresh()
}

/** A stand-in for previews and tests: no pack on the phone, nothing happens. */
object NoLanguagePacks : LanguagePacksHost {
    override val packs: List<PackRow> = emptyList()
    override fun download(id: String, thenAdd: String?) {}
    override fun cancel() {}
    override fun remove(id: String) {}
    override fun dismiss(id: String) {}
    override fun refresh() {}
}
