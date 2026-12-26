package io.github.namanwtf.kaon.ui.state

import android.net.Uri
import java.io.File

/**
 * What Settings, Stickers needs (docs/STICKERS.md): the optional pack's download (its state is the same as writing help's),
 * and the user's own stickers, added from Android's photo picker and removed one by one. Everything happens on a tap; nothing
 * here runs in the keyboard service.
 */
interface StickersHost {
    /** Backed by Compose state: reading it in a composable observes it. */
    val state: WritingHelpState

    /** The pack's archive (what is downloaded) and its number of stickers. */
    val packBytes: Long
    val packCount: Int

    /** The offline edition: the file to pick and its release, named in the confirmation. Empty in the standard edition. */
    val releaseFiles: List<ReleaseFile> get() = emptyList()

    /** The user's own stickers, newest first (Compose state). */
    val own: List<File>

    /** Pictures are being turned into stickers. */
    val adding: Boolean

    /** What the last adding said: how many were added, could not be read, or did not fit (Compose state); null: nothing to say. */
    val added: AddResult?

    fun download()
    fun cancel()
    fun remove()
    fun dismiss()
    fun refresh()
    fun addOwn(uris: List<Uri>)
    fun removeOwn(file: File)

    /** A small picture of the user's sticker [file] for the list, decoded at [px] (call off the main thread). */
    fun thumbnail(file: File, px: Int): android.graphics.Bitmap? = null
}

/** The outcome of adding pictures: [added] of them became stickers, [unreadable] could not be read, [full] did not fit. */
data class AddResult(val added: Int, val unreadable: Int, val full: Int)

/** A stand-in for previews and tests: nothing on the phone, nothing happens. */
object NoStickers : StickersHost {
    override val state: WritingHelpState = WritingHelpState.Missing
    override val packBytes: Long = 0
    override val packCount: Int = 0
    override val own: List<File> = emptyList()
    override val adding: Boolean = false
    override val added: AddResult? = null
    override fun download() {}
    override fun cancel() {}
    override fun remove() {}
    override fun dismiss() {}
    override fun refresh() {}
    override fun addOwn(uris: List<Uri>) {}
    override fun removeOwn(file: File) {}
}
