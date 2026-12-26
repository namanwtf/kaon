package io.github.namanwtf.kaon.updater

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * A file the user picked on the phone (Android's file picker, in the offline edition: docs/UPDATES.md, "The offline edition"):
 * its [name] as the picker shows it, its [size] (-1 when unknown) and how to read it. Nothing is read until a download asks
 * for it; its SHA-256 is computed at most once ([sha256]).
 */
class PickedFile(val name: String, val size: Long, private val open: () -> InputStream) {
    @Volatile
    private var digest: String? = null

    fun open(): InputStream = open.invoke()

    /** The file's SHA-256 in lower-case hex, read once; null when it cannot be read (gone, or no longer allowed). */
    fun sha256(): String? = digest ?: try {
        open().use { Checksums.sha256(it) }.also { digest = it }
    } catch (_: IOException) {
        null
    } catch (_: UpdateException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

/**
 * The transport of the offline edition: instead of asking GitHub, a "download" of a file of [files] is served from one of the
 * files the user picked ([picked]), the one whose SHA-256 is that file's pin. The name a browser saved it under does not matter
 * (a renamed `name (1).bin` is found too); only the bytes do. The [ModelDownloader] then verifies the pin again, unpacks and keeps
 * the file exactly as it does for a download: the same code, the same checks. No connection is ever opened.
 *
 * A file that is not among the picked ones is [ErrorKind.NOT_IMPORTED] (with its name), never an HTTP error, so no screen says
 * "not published yet" for it. A picked file that cannot be read while it is copied is [ErrorKind.NOT_IMPORTED] too.
 */
class PickedFilesClient(
    private val files: List<ModelFile>,
    private val picked: () -> List<PickedFile>,
) : HttpClient {

    override fun get(url: String, headers: Map<String, String>): HttpResponse {
        val name = url.substringBefore('?').substringAfterLast('/')
        val file = files.firstOrNull { it.name == name } ?: throw UpdateException(ErrorKind.NOT_IMPORTED, name)
        val match = find(file) ?: throw UpdateException(ErrorKind.NOT_IMPORTED, name)
        val input = try {
            match.open()
        } catch (e: IOException) {
            throw UpdateException(ErrorKind.NOT_IMPORTED, name, e)
        } catch (e: SecurityException) {
            throw UpdateException(ErrorKind.NOT_IMPORTED, name, e)
        }
        // a Range request (a part left by an earlier try) is answered with the whole file: the downloader starts the part over
        return Local(input, match.size, name)
    }

    /**
     * The picked file whose SHA-256 is [file]'s pin: those of its exact size first (the catalogs know the sizes, so normally only
     * the right file is read), then any other that is not too big. Null: none of them.
     */
    private fun find(file: ModelFile): PickedFile? {
        if (!file.pinned) return null
        val all = picked().distinct()
        val bySize = all.filter { it.size == file.approxBytes }
        val rest = all.filter { it.size != file.approxBytes && it.size <= file.maxBytes }
        return (bySize + rest).firstOrNull { it.sha256().equals(file.sha256, ignoreCase = true) }
    }

    private class Local(input: InputStream, size: Long, private val name: String) : HttpResponse {
        /** Closed by a cancel ([CancelToken] closes the response): a read that fails then is the cancel, left to the [Fetcher]. */
        @Volatile
        private var closed = false
        override val status: Int = 200
        override val contentLength: Long = size
        override fun header(name: String): String? = null
        override val body: InputStream = object : FilterInputStream(input) {
            // a file that cannot be read any more is "not imported" (not a network error)
            override fun read(): Int = guard { super.read() }
            override fun read(b: ByteArray, off: Int, len: Int): Int = guard { super.read(b, off, len) }
        }

        private inline fun <T> guard(block: () -> T): T = try {
            block()
        } catch (e: IOException) {
            if (closed) throw e
            throw UpdateException(ErrorKind.NOT_IMPORTED, name, e)
        } catch (e: SecurityException) {
            throw UpdateException(ErrorKind.NOT_IMPORTED, name, e)
        }

        override fun close() {
            closed = true
            body.close()
        }
    }
}
