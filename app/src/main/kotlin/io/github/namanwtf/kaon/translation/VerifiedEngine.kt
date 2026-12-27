package io.github.namanwtf.kaon.translation

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import io.github.namanwtf.kaon.translate.EnginePin
import io.github.namanwtf.kaon.translate.EngineStore
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * The downloaded engine, opened once and checked through that open file (docs/TRANSLATE.md, "The engine is a download"): its
 * size and SHA-256 are the pin's and nobody may write it. What is then loaded is [fdPath], `/proc/self/fd/N`: the dynamic
 * linker opens the very file that was hashed, so nothing can change the file between the check and the load (opening that
 * path again gives the same file, not whatever has the name meanwhile). Android's linker resolves it to the file's real
 * path, in the app's private folder, which the app may load code from.
 *
 * Should a phone's linker refuse the `/proc/self/fd` path, [samePath] gives the file's own path, but only while that path is
 * still the file that was checked (the same device and inode, still read-only); otherwise nothing is loaded. Kept open until
 * the library is loaded, then [close]d.
 */
internal class VerifiedEngine private constructor(
    /** The pin the file matched: the catalog's, or an older engine's it still accepts ([EngineStore.installedPin]). */
    val pin: EnginePin,
    private val pfd: ParcelFileDescriptor,
    private val file: File,
    private val device: Long,
    private val inode: Long,
) : Closeable {

    val fdPath: String get() = "/proc/self/fd/${pfd.fd}"

    /** The file's own path, while it is still the file that was checked; null when it is not (then nothing else is loaded). */
    fun samePath(): String? = try {
        val st = Os.stat(file.path)
        if (st.st_dev == device && st.st_ino == inode && st.st_mode and WRITE_BITS == 0) file.absolutePath else null
    } catch (_: ErrnoException) {
        null
    }

    override fun close() {
        try {
            pfd.close()
        } catch (_: IOException) {
        }
    }

    companion object {
        private const val WRITE_BITS = 0b010_010_010 // S_IWUSR | S_IWGRP | S_IWOTH

        /**
         * The engine of [store], open and verified; null when it is not on the phone or is not exactly the pinned file (or an
         * older engine the catalog still accepts: translate-engine-1, kept from 0.1.37).
         */
        fun open(store: EngineStore): VerifiedEngine? {
            val pin = store.installedPin() ?: return null
            val f = java.io.File(store.dir, pin.name)
            // read-only, as the download left it: applied again (a no-op unless something changed it), then checked below
            f.setReadOnly()
            val pfd = try {
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (_: IOException) {
                return null
            }
            try {
                val st = Os.fstat(pfd.fileDescriptor)
                if (st.st_size != pin.bytes || st.st_mode and WRITE_BITS != 0) return null.also { pfd.close() }
                // FileInputStream on a descriptor it does not own: reading moves the shared offset, closing it would not close
                // the descriptor; the linker opens /proc/self/fd/N afresh, from the start of the file
                val sha = EngineStore.sha256(FileInputStream(pfd.fileDescriptor))
                if (sha != pin.sha256) return null.also { pfd.close() }
                return VerifiedEngine(pin, pfd, f, st.st_dev, st.st_ino)
            } catch (_: ErrnoException) {
                pfd.close()
            } catch (_: IOException) {
                pfd.close()
            }
            return null
        }
    }
}
