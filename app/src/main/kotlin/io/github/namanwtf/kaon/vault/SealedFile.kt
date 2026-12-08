package io.github.namanwtf.kaon.vault

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Collections

/** The learned-data file can never be opened again (damaged, or its key is gone): the store starts it fresh. */
class LearnedDataDamaged(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * One learned-data file kept encrypted, for a store that reads and writes whole files through two functions: pass [read] and
 * [write] in place of `File::readBytes` and an atomic write. Bytes in, bytes out; the store's own format inside is unchanged.
 *
 *  - [write] seals the bytes ([Sealer], label [label]) and writes them through `<name>.tmp`, synced to the disk, and an atomic
 *    rename.
 *  - [read] opens a sealed file. A plain file written before encryption is accepted only when it is exactly what the store
 *    writes: valid UTF-8 that starts with [plainHeader] (the store's own first line). It is returned as it is and, once, written
 *    back sealed in its place. Anything else that is not sealed (a truncated, zeroed or foreign file) is damaged, never
 *    re-sealed as if it were the user's data.
 *  - A file that can never be opened again (the key is gone, it is damaged) throws [LearnedDataDamaged], an [IOException]: the
 *    store starts fresh, and its next save replaces the file.
 *  - A file that cannot be opened right now (the Keystore failed, or the file is there but reading it failed) throws another
 *    [IOException], and is then **held**: [write]
 *    refuses to replace it (with an [IOException], which a store treats as "try again later") until a later [read] of it works,
 *    so a passing Keystore error never costs the user what was learned. Held files are remembered for the whole process (any
 *    [SealedFile] of the same path), not per object.
 *
 * Thread safe.
 */
class SealedFile(private val sealer: Sealer, private val label: String, private val plainHeader: String) {

    /** The plain contents of [file], see the class comment. */
    @Throws(IOException::class)
    fun read(file: File): ByteArray {
        val path = file.absolutePath
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            // there but not readable now (a passing storage error): as precious as a file the Keystore could not open
            if (file.exists()) held += path
            throw e
        }
        if (!SealedFormat.isSealed(bytes)) {
            if (!isPlainFile(bytes)) {
                held -= path
                throw LearnedDataDamaged("learned data file is damaged")
            }
            // written before encryption: keep it, and store it sealed now (a failure leaves the plain file for the next try)
            runCatching { write(file, bytes) }
            return bytes
        }
        return try {
            sealer.open(bytes, label).also { held -= path }
        } catch (e: VaultUnavailable) {
            held += path
            throw IOException("learned data cannot be opened now", e)
        } catch (e: SealedDataLost) {
            held -= path
            throw LearnedDataDamaged("learned data can no longer be opened", e)
        }
    }

    /** Seals [bytes] and writes them to [file] atomically; refuses a file that could not be opened now (see the class comment). */
    @Throws(IOException::class)
    fun write(file: File, bytes: ByteArray) {
        if (file.absolutePath in held) throw IOException("not replacing a file that could not be opened")
        val sealed = try {
            sealer.seal(bytes, label)
        } catch (e: VaultUnavailable) {
            throw IOException("learned data cannot be sealed now", e)
        }
        writeAtomically(file, sealed)
    }

    /**
     * The store deleted [file] because the user asked (a reset, clear everything): nothing is left there to protect, so a
     * file that was held may be written again.
     */
    fun deleted(file: File) {
        held -= file.absolutePath
    }

    /** Strictly the store's own plain format: valid UTF-8 starting with [plainHeader] and a line break. */
    private fun isPlainFile(bytes: ByteArray): Boolean {
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            return false
        }
        return text.startsWith(plainHeader + "\n") || text.startsWith(plainHeader + "\r\n") || text == plainHeader
    }

    companion object {
        /** Paths that could not be opened now, for the whole process. */
        private val held: MutableSet<String> = Collections.synchronizedSet(HashSet())

        /**
         * A sealed file for the learned data of this app ([Vault.sealer]); [label] binds the file to its use (e.g. "touch"),
         * [plainHeader] is the first line of the store's plain format (e.g. "KAON-TOUCH 1").
         */
        fun of(context: Context, label: String, plainHeader: String): SealedFile = SealedFile(Vault.sealer(context), label, plainHeader)

        /** Writes [bytes] to [target] through `<name>.tmp`, synced to the disk, and a rename, so a crash never leaves half a file. */
        fun writeAtomically(target: File, bytes: ByteArray) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            syncDirectory(target.parentFile)
        }

        /**
         * Syncs the folder [dir] to the disk, so that a rename into it survives a power cut. Opening a folder as a channel works
         * on Linux JVMs; Android's libcore may refuse it (an exception), and then the rename is durable once the file system
         * commits its journal (ext4 and f2fs do so within seconds): nothing more can be done from Java there.
         */
        fun syncDirectory(dir: File?) {
            if (dir == null) return
            try {
                java.nio.channels.FileChannel.open(dir.toPath(), java.nio.file.StandardOpenOption.READ).use { it.force(true) }
            } catch (e: Exception) {
                // not possible on this platform: see above
            }
        }
    }
}
