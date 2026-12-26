package io.github.namanwtf.kaon.langpacks

import android.content.Context
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.prediction.KdlmFormatException
import io.github.namanwtf.kaon.prediction.KdlmModel
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicInteger

/**
 * The "Better suggestions" downloads on the phone (docs/PREDICTION_PACKS.md): one next-word model per language, downloaded on
 * a tap in Settings, Typing, into `no_backup/predictionpacks/` (credential-encrypted, private to Kaon, left out of Android's
 * backup), pinned by `assets/predictionpacks.tsv` and its own release (`prediction-packs-N`). Nothing here goes online: the
 * download is the settings' (`updates/PredictionPacksController`).
 *
 * The keyboard asks [model] for its language when it builds its engine, on its loading thread: a verified file is mapped into
 * memory (not read: the pages it touches are loaded by the system and can be dropped again under memory pressure, so a model
 * costs almost no heap) and checked once. Which files are there is asked once and kept, as for the language packs: for whoever
 * never downloaded one it is one lookup of a folder that does not exist. A download or a deletion calls [changed]: the models
 * held are let go and the keyboard builds its engine again.
 */
object PredictionPacks {
    const val FOLDER = "predictionpacks"

    fun folder(context: Context): File = File(AppStorage.noBackupFilesDir(context), FOLDER)

    @Volatile
    private var catalogRead: LanguagePackCatalog? = null

    /** The catalog in the APK (read once, a few hundred bytes). */
    fun catalog(context: Context): LanguagePackCatalog = catalogRead ?: synchronized(this) {
        catalogRead ?: context.applicationContext.assets.open(PackFlavor.PREDICTION.asset)
            .use { LanguagePackCatalog.parse(it, PackFlavor.PREDICTION) }
            .also { catalogRead = it }
    }

    fun store(context: Context): LanguagePackStore = LanguagePackStore(folder(context), catalog(context))

    @Volatile
    private var cached: Map<String, File>? = null

    private val models = HashMap<String, KdlmModel?>()

    private val changes = AtomicInteger()

    /** Counts [changed] calls: the keyboard compares it to build its engine again when a download comes or goes. */
    val version: Int get() = changes.get()

    /** The verified model files by local name (`en.kdlm`); none before the first unlock (credential-encrypted storage). */
    fun files(context: Context): Map<String, File> {
        cached?.let { return it }
        if (!AppStorage.isUnlocked(context)) return emptyMap()
        val found = runCatching { store(context).verifiedFiles() }.getOrDefault(emptyMap())
        cached = found
        return found
    }

    /**
     * The next-word model of the dictionary language [language] (`en`, `de`), or null when it is not on the phone or cannot be
     * read. Mapped and checked on the first question (a few ms, never on the main thread: the keyboard asks on its loading
     * thread), then kept until [changed].
     */
    fun model(context: Context, language: String): KdlmModel? {
        val app = context.applicationContext ?: context
        val file = files(app)["$language$SUFFIX"] ?: return null
        synchronized(models) { if (models.containsKey(language)) return models[language] }
        // mapped and checked outside the lock: release() (the main thread, onTrimMemory) never waits for it
        val epoch = changes.get()
        val m = try {
            map(file).takeIf { it.language == language }
        } catch (e: KdlmFormatException) {
            null // a file that is not a model of this language stays unused until it changes (cached below)
        } catch (e: Exception) {
            return null // could not be read now (I/O): asked again the next time the keyboard builds its engine
        }
        synchronized(models) {
            if (changes.get() != epoch) return m // a download or deletion came meanwhile: not kept, asked again
            return if (models.containsKey(language)) models[language] else { models[language] = m; m }
        }
    }

    /**
     * The model of [language] when one is open now (the keyboard's engine asked [model] for it), else null. Never looks at a
     * file, maps or checks anything: safe on the main thread, and nothing is loaded for whoever does not use the model already
     * (the swipe context, "Read the words before with Better suggestions").
     */
    fun modelIfOpen(language: String): KdlmModel? = synchronized(models) { models[language] }

    /** A download or a deletion in this process: the files are looked at again and the models held are let go. */
    fun changed() {
        cached = null
        synchronized(models) {
            models.clear()
            changes.incrementAndGet()
        }
    }

    /** The system needs memory while the keyboard is hidden: the models held are let go (mapped again when next needed). */
    fun release() {
        synchronized(models) { models.clear() }
    }

    /** Maps [file] read-only and reads a model from it ([KdlmModel.read] checks it whole). */
    fun map(file: File): KdlmModel = RandomAccessFile(file, "r").use { raf ->
        KdlmModel.read(raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()))
    }

    private const val SUFFIX = ".kdlm"
}
