package io.github.namanwtf.kaon.updates

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import io.github.namanwtf.kaon.updater.PickedFile
import java.io.FileNotFoundException

/**
 * The files the user picked with Android's file picker in the offline edition (docs/UPDATES.md, "The offline edition"): what
 * its downloads are served from ([Transport]). Only references are kept, in memory, for this process: nothing is copied until a
 * download asks for a file, and then only the file whose SHA-256 is that file's pin, into Kaon's private storage. The picker
 * grants Kaon read access to exactly the files picked, nothing else; no storage permission is asked for.
 *
 * Picks add up (the newest first), so a translation language whose engine was forgotten needs only the engine picked next
 * time. At most [MAX] are remembered.
 */
object ImportedFiles {
    private const val MAX = 64
    private val lock = Any()
    private val entries = LinkedHashMap<String, Lazy<PickedFile?>>()

    /** Adds what the picker returned. Their names and sizes are read later, on the download's thread. */
    fun add(resolver: ContentResolver, uris: List<Uri>) {
        for (uri in uris) put(uri.toString(), lazy { describe(resolver, uri) })
    }

    /** Adds one file directly (tests). */
    internal fun add(key: String, file: PickedFile) = put(key, lazyOf(file))

    private fun put(key: String, entry: Lazy<PickedFile?>) = synchronized(lock) {
        entries.remove(key)
        entries[key] = entry
        while (entries.size > MAX) entries.remove(entries.keys.first())
    }

    /** Every picked file that can still be described, the newest first. Reads the picker's provider: call it off the main thread. */
    fun all(): List<PickedFile> = synchronized(lock) { entries.values.toList() }.asReversed().mapNotNull { runCatching { it.value }.getOrNull() }

    /** Forgets every pick (tests). */
    internal fun clear() = synchronized(lock) { entries.clear() }

    private fun describe(resolver: ContentResolver, uri: Uri): PickedFile? {
        var name = uri.lastPathSegment ?: "?"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(OpenableColumns.SIZE)
                if (n >= 0 && !c.isNull(n)) name = c.getString(n)
                if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
            }
        } // no answer from the provider: the name from the address, an unknown size; the pin still decides
        return PickedFile(name, size) { resolver.openInputStream(uri) ?: throw FileNotFoundException(name) }
    }
}
