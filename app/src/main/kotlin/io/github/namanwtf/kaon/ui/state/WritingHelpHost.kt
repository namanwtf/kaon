package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.updater.UpdateError

/** Where writing help's download is (docs/WRITING_HELP.md): not on the phone, being downloaded, on it, or what went wrong. */
sealed interface WritingHelpState {
    data object Missing : WritingHelpState

    /** Downloading: bytes so far of [total], [file] the one being fetched. */
    data class Downloading(val done: Long, val total: Long, val file: String? = null) : WritingHelpState {
        val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    /** On the phone and verified; [bytes] is the room it takes. */
    data class Ready(val bytes: Long) : WritingHelpState

    /** The release is not published yet: said calmly, checked again only on a tap. */
    data object NotPublished : WritingHelpState

    /** The last download stopped: [error] says why (a part downloaded is kept, so Try again continues it). */
    data class Failed(val error: UpdateError) : WritingHelpState

    val busy: Boolean get() = this is Downloading
}

/**
 * What Settings, Writing help needs from its download. Everything happens on a tap; nothing here runs in the keyboard service.
 */
interface WritingHelpHost {
    /** The phone can run the engine (64-bit, Android 9 or later, see WritingFiles.supported). */
    val supported: Boolean

    /** Backed by Compose state: reading it in a composable observes it. */
    val state: WritingHelpState

    /** This phone's engine ABI, for the confirmation. */
    val abi: String

    /** What is still to download (the model, the engine, or both) and what the two take on the phone. */
    val downloadBytes: Long
    val modelBytes: Long
    val engineBytes: Long
    val diskBytes: Long

    /** The model is not on the phone (the confirmation names it); the engine likewise. */
    val modelMissing: Boolean
    val engineMissing: Boolean

    /** The offline edition: the missing files and their release, named in the confirmation. Empty in the standard edition. */
    val releaseFiles: List<ReleaseFile> get() = emptyList()

    /** The size of the larger model offered beside the first one (writing.tsv); 0: none is offered. */
    val largerBytes: Long get() = 0L

    /** The larger model is the one Download fetches ([select]); the sizes above are then its. */
    val larger: Boolean get() = false

    /** The larger model is the one on the phone. */
    val usingLarger: Boolean get() = false

    /** Which model the next Download fetches (the first, or the larger one); while nothing downloads. */
    fun select(larger: Boolean) {}

    fun download()
    fun cancel()
    fun remove()
    fun dismiss()
    fun refresh()
}

/** A stand-in for previews and tests: nothing on the phone, nothing happens. */
object NoWritingHelp : WritingHelpHost {
    override val supported: Boolean = true
    override val state: WritingHelpState = WritingHelpState.Missing
    override val abi: String = "arm64-v8a"
    private val catalog get() = io.github.namanwtf.kaon.writing.WritingCatalog.BUILT_IN
    override val modelBytes: Long get() = catalog.model.bytes
    override val engineBytes: Long get() = catalog.engine(abi)?.bytes ?: 0L
    override val downloadBytes: Long get() = modelBytes + engineBytes
    override val diskBytes: Long get() = downloadBytes
    override val modelMissing: Boolean = true
    override val engineMissing: Boolean = true
    override val largerBytes: Long get() = catalog.larger?.bytes ?: 0L
    override fun download() {}
    override fun cancel() {}
    override fun remove() {}
    override fun dismiss() {}
    override fun refresh() {}
}
