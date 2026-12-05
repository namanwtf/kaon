package io.github.namanwtf.kaon.voice.model

import android.content.Context
import android.content.res.AssetManager
import android.net.Uri
import android.provider.OpenableColumns
import io.github.namanwtf.kaon.voice.engine.ModelSource
import java.io.File
import java.io.IOException

/** Where the speech and voice-activity models come from. */
class ModelStore(private val context: Context) {

    enum class Kind { BUNDLED, IMPORTED, MISSING }

    data class Status(
        val kind: Kind,
        /** Human-readable model name, e.g. "Whisper base (multilingual, q5_1)". */
        val name: String?,
        val sizeBytes: Long,
        /** SHA-256 of the model file as computed by this app; null while not computed yet (bundled) or unknown. */
        val sha256: String?,
        /** True when the Silero voice-activity model is available (otherwise the energy detector is used). */
        val vad: Boolean,
        /**
         * True only when [sha256] was computed from the file and equals a pin shipped with this app. For the
         * bundled model that needs [bundledSha256] to have run once; until then it is false.
         */
        val verified: Boolean,
    )

    class Prepared(val tempFile: File, val sha256: String, val size: Long, val knownName: String?)

    private val dir: File get() = File(context.filesDir, "models").also { it.mkdirs() }
    private val importedFile: File get() = File(dir, IMPORTED_NAME)
    private val importedHashFile: File get() = File(dir, "$IMPORTED_NAME.sha256")
    private val bundledCacheFile: File get() = File(dir, "bundled-speech.sha256")

    /** The model to use: an imported one wins over the bundled one. */
    fun speechSource(): ModelSource? = when {
        importedFile.isFile -> ModelSource.File(importedFile.absolutePath)
        hasAsset(SPEECH_ASSET) -> ModelSource.Asset(context.assets, SPEECH_ASSET)
        else -> null
    }

    fun vadSource(): ModelSource? = if (hasAsset(VAD_ASSET)) ModelSource.Asset(context.assets, VAD_ASSET) else null

    fun pins(): Map<String, String> = try {
        context.assets.open(PINS_ASSET).bufferedReader().use { ModelFiles.parsePins(it.readText()) }
    } catch (e: IOException) {
        emptyMap()
    }

    /** Cheap: never hashes a model (see [bundledSha256] for that). */
    fun status(): Status {
        val vad = hasAsset(VAD_ASSET)
        val pins = pins()
        if (importedFile.isFile) {
            val sha = importedSha()
            // Only the speech model's pin counts: the Silero VAD pin must never mark a speech model as verified.
            val known = sha != null && sha == pins[SPEECH_FILE]
            return Status(Kind.IMPORTED, if (known) displayName(SPEECH_FILE) else importedFile.name, importedFile.length(), sha, vad, known)
        }
        if (hasAsset(SPEECH_ASSET)) {
            val sha = cachedBundledSha()
            val pin = pins[SPEECH_FILE]
            return Status(Kind.BUNDLED, displayName(SPEECH_FILE), assetSize(SPEECH_ASSET), sha, vad, sha != null && pin != null && sha == pin)
        }
        return Status(Kind.MISSING, null, 0, null, vad, false)
    }

    /** The recorded hash of the imported model, or null if it is missing or does not belong to the current file. */
    private fun importedSha(): String? {
        val f = importedHashFile.takeIf { it.isFile } ?: return null
        val parts = try { f.readText().trim().split(' ') } catch (e: IOException) { return null }
        if (parts.size != 2) return null
        val size = parts[1].toLongOrNull() ?: return null
        return parts[0].takeIf { size == importedFile.length() && it.length == 64 }
    }

    /** What identifies the installed APK: a new build or update invalidates the cached hash. */
    private fun bundledKey(): String {
        val apk = File(context.packageCodePath)
        return "${apk.length()}:${apk.lastModified()}:${assetSize(SPEECH_ASSET)}"
    }

    private fun cachedBundledSha(): String? {
        val f = bundledCacheFile.takeIf { it.isFile } ?: return null
        val lines = try { f.readLines() } catch (e: IOException) { return null }
        return if (lines.size == 2 && lines[0] == bundledKey() && lines[1].length == 64) lines[1] else null
    }

    /**
     * SHA-256 of the speech model inside this APK, streamed from the asset (never held in memory) and cached per
     * installed APK. Blocking (about a second for the base model): call it off the main thread. Null if there is
     * no bundled model or it cannot be read.
     */
    fun bundledSha256(): String? {
        cachedBundledSha()?.let { return it }
        if (!hasAsset(SPEECH_ASSET)) return null
        val sha = try {
            context.assets.open(SPEECH_ASSET, AssetManager.ACCESS_STREAMING).use { ModelFiles.sha256(it).sha256 }
        } catch (e: IOException) {
            return null
        }
        try {
            val tmp = File(dir, "bundled-speech.sha256.tmp")
            tmp.writeText(bundledKey() + "\n" + sha)
            if (!tmp.renameTo(bundledCacheFile)) tmp.delete()
        } catch (_: IOException) {
            // the cache is an optimisation only
        }
        return sha
    }

    /** Removes a half-copied import left behind by a crash or a closed screen. */
    fun cleanupTemp() {
        File(dir, IMPORT_TMP).delete()
    }

    /**
     * Copies the picked file into private storage while hashing it. Throws [IOException] if it is not a ggml
     * model, is larger than [MAX_IMPORT_BYTES], does not fit in the free space, or [onProgress] throws.
     */
    fun prepareImport(uri: Uri, onProgress: ((Long) -> Unit)? = null): Prepared {
        val declared = declaredSize(uri)
        if (declared > MAX_IMPORT_BYTES) throw IOException("the file is larger than ${MAX_IMPORT_BYTES shr 20} MB")
        val needed = maxOf(declared, 0L) + FREE_SPACE_MARGIN
        if (dir.usableSpace < needed) throw IOException("not enough free storage (${needed shr 20} MB needed)")
        val tmp = File(dir, IMPORT_TMP)
        tmp.delete()
        val hashed = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> ModelFiles.sha256(input, out, MAX_IMPORT_BYTES, onProgress) }
            } ?: throw IOException("cannot open the selected file")
        } catch (e: IOException) {
            tmp.delete()
            throw e
        } catch (e: RuntimeException) { // a throwing progress callback (screen closed)
            tmp.delete()
            throw IOException(e.message ?: "import aborted")
        }
        if (!ModelFiles.looksLikeGgml(hashed.header)) {
            tmp.delete()
            throw IOException("this is not a whisper.cpp (ggml) model file")
        }
        val known = SPEECH_FILE.takeIf { pins()[it] == hashed.sha256 }
        return Prepared(tmp, hashed.sha256, hashed.size, known)
    }

    /** The size the provider reports for [uri], or -1 if it does not say. */
    private fun declaredSize(uri: Uri): Long = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
    } catch (e: RuntimeException) {
        -1L
    }

    /**
     * Installs a prepared import. The new file replaces the old one in a single rename, so a failure leaves the
     * previous model untouched; the hash record is dropped first and rewritten atomically afterwards, so a crash
     * in between leaves a model that shows up as unchecked, never one carrying somebody else's hash.
     */
    fun commitImport(p: Prepared): Boolean {
        val oldRecord = importedHashFile.takeIf { it.isFile }?.let { try { it.readText() } catch (_: IOException) { null } }
        importedHashFile.delete()
        if (!p.tempFile.renameTo(importedFile)) {
            oldRecord?.let { try { importedHashFile.writeText(it) } catch (_: IOException) {} }
            return false
        }
        return try {
            val tmp = File(dir, "$IMPORTED_NAME.sha256.tmp")
            tmp.writeText("${p.sha256} ${p.size}")
            if (tmp.renameTo(importedHashFile)) true else { tmp.delete(); false }
        } catch (e: IOException) {
            false // the model is installed; it simply shows as unchecked
        }
    }

    fun discardImport(p: Prepared) {
        p.tempFile.delete()
    }

    fun removeImported() {
        importedHashFile.delete()
        importedFile.delete()
    }

    private fun hasAsset(path: String): Boolean {
        val parent = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        return try {
            context.assets.list(parent)?.contains(name) == true
        } catch (e: IOException) {
            false
        }
    }

    private fun assetSize(path: String): Long = try {
        context.assets.openFd(path).use { it.length }
    } catch (e: IOException) {
        0L
    }

    companion object {
        const val SPEECH_FILE = "ggml-base-q5_1.bin"
        const val VAD_FILE = "ggml-silero-v6.2.0.bin"
        const val SPEECH_ASSET = "models/$SPEECH_FILE"
        const val VAD_ASSET = "models/$VAD_FILE"
        const val PINS_ASSET = "models/models.sha256"
        private const val IMPORTED_NAME = "speech-imported.bin"
        private const val IMPORT_TMP = "import.tmp"

        /** Largest model accepted for import (the biggest quantised multilingual models are around 1 GB). */
        const val MAX_IMPORT_BYTES = 1_600_000_000L

        /** Free space that must remain after the copy. */
        private const val FREE_SPACE_MARGIN = 64L shl 20

        fun displayName(file: String): String = when (file) {
            SPEECH_FILE -> "Whisper base, multilingual (q5_1)"
            else -> file
        }
    }
}
