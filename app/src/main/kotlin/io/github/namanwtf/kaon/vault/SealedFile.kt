package io.github.namanwtf.kaon.vault

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Collections

/**
 * One learned-data file kept encrypted, for a store that reads and writes whole files through two functions: pass [read] and
 * [write] in place of `File::readBytes` and an atomic write. Bytes in, bytes out; the store's own format inside is unchanged.
 *
 *  - [write] seals the bytes ([Sealer], label [label]) and writes them through `<name>.tmp` and an atomic rename.
 *  - [read] opens a sealed file. A plain file (written before encryption) is returned as it is and, once, written back sealed
 *    in its place: the move needs nothing from the store, and nothing is lost.
 *  - A file that can never be opened again (the key is gone, it is damaged) throws [IOException]: the store starts fresh, and
 *    its next save replaces the file.
 *  - A file that cannot be opened right now (the Keystore failed) throws [IOException] too, and is then **held**: [write]
 *    refuses to replace it (with an [IOException], which a store treats as "try again later") until a later [read] of it works,
 *    so a passing Keystore error never costs the user what was learned.
 *
 * Thread safe.
 */
class SealedFile(private val sealer: Sealer, private val label: String) {
    private val held: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** The plain contents of [file], see the class comment. */
    @Throws(IOException::class)
    fun read(file: File): ByteArray {
        val bytes = file.readBytes()
        if (!SealedFormat.isSealed(bytes)) {
            // written before encryption: keep it, and store it sealed now (a failure leaves the plain file for the next try)
            runCatching { write(file, bytes) }
            return bytes
        }
        return try {
            sealer.open(bytes, label).also { held -= file.absolutePath }
        } catch (e: VaultUnavailable) {
            held += file.absolutePath
            throw IOException("learned data cannot be opened now", e)
        } catch (e: SealedDataLost) {
            held -= file.absolutePath
            throw IOException("learned data can no longer be opened", e)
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

    companion object {
        /** A sealed file for the learned data of this app ([Vault.sealer]); [label] binds the file to its use (e.g. "touch"). */
        fun of(context: Context, label: String): SealedFile = SealedFile(Vault.sealer(context), label)

        /** Writes [bytes] to [target] through `<name>.tmp` and a rename, so a crash never leaves half a file. */
        fun writeAtomically(target: File, bytes: ByteArray) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeBytes(bytes)
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
