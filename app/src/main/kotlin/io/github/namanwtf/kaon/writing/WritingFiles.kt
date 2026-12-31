package io.github.namanwtf.kaon.writing

import android.content.Context
import android.os.Build
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.translation.TranslationModels
import java.io.File

/**
 * Where writing help's download is on the phone and whether it is complete (docs/WRITING_HELP.md). The folder is
 * `no_backup/writing/` in the app's credential-encrypted storage: private to Kaon, left out of Android's backup, deleted by
 * Settings, Writing help. Nothing here goes online: the download is the settings' (`updates/WritingHelpController`).
 *
 * The keyboard asks [installed] when it shows its toolbar, to know whether the Writing help button is offered. The answer is
 * kept in memory: for a phone without the download (everyone who never tapped Download) it is one lookup of a folder that does
 * not exist; with it, two small reads, once. A download or a deletion in this process calls [changed].
 */
object WritingFiles {
    const val FOLDER = "writing"

    fun folder(context: Context): File = File(AppStorage.noBackupFilesDir(context), FOLDER)

    fun store(context: Context): WritingStore = WritingStore(folder(context), WritingCatalog.BUILT_IN, engineAbi(context))

    /** The ABI of the engine this app loads (see TranslationModels.processAbi), when the phone can run it; else null. */
    fun engineAbi(context: Context): String? =
        TranslationModels.processAbi(context.applicationInfo?.nativeLibraryDir, Build.SUPPORTED_64_BIT_ABIS.toList()).takeIf { supported(context) }

    /**
     * Whether this phone can run the engine: Android 9 or later, a 64-bit process whose native code is x86-64 or 64-bit ARM, and
     * on ARM the dot product instructions (ARMv8.2, `asimddp`: phones from about 2018 on) the engine is built with.
     */
    fun supported(context: Context): Boolean = supported(
        Build.VERSION.SDK_INT,
        android.os.Process.is64Bit(),
        TranslationModels.processAbi(context.applicationInfo?.nativeLibraryDir, Build.SUPPORTED_64_BIT_ABIS.toList()),
        ::cpuFeatures,
    )

    internal fun supported(sdk: Int, is64Bit: Boolean, abi: String?, features: () -> Set<String>): Boolean =
        sdk >= MIN_SDK && is64Bit && when (abi) {
            "x86_64" -> true
            "arm64-v8a" -> "asimddp" in features()
            else -> false
        }

    /** The processor's features as /proc/cpuinfo lists them (its first "Features" line), read once. */
    private val features: Set<String> by lazy {
        runCatching {
            File("/proc/cpuinfo").useLines { lines -> lines.firstOrNull { it.startsWith("Features") }?.substringAfter(':') }
        }.getOrNull()?.trim()?.split(Regex("\\s+"))?.toSet() ?: emptySet()
    }

    private fun cpuFeatures(): Set<String> = features

    const val MIN_SDK = 28

    @Volatile
    private var cached: Boolean? = null

    /** The kinds of help of the model found by [installed] (all of them when none was). */
    @Volatile
    private var kinds: Set<WritingStyle>? = null

    /** The emulator test's answer to [installed] (it puts no model on the phone); null everywhere else. */
    @Volatile
    internal var installedForTests: Boolean? = null

    /** The model and the engine are on the phone and verified for this build (cheap: notes and sizes), asked once. */
    fun installed(context: Context): Boolean {
        installedForTests?.let { return it }
        cached?.let { return it }
        val folder = folder(context)
        val store = runCatching { store(context) }.getOrNull()
        val found = folder.isDirectory && supported(context) && store != null && runCatching { store.installed() }.getOrDefault(false)
        kinds = if (found) runCatching { store?.installedModel()?.styles }.getOrNull() else null
        cached = found
        return found
    }

    /** The kinds of help the panel offers: those of the model on the phone ([WritingModelPin.styles]); asked after [installed]. */
    fun styles(context: Context): Set<WritingStyle> {
        if (installedForTests != null) return WritingStyle.entries.toSet()
        if (cached == null) installed(context)
        return kinds ?: WritingStyle.entries.toSet()
    }

    /** What Download fetches on this phone (the small model and the engine), in bytes; 0 where the phone cannot run it. */
    fun downloadBytes(context: Context): Long =
        engineAbi(context)?.let { abi -> runCatching { WritingCatalog.BUILT_IN.downloadBytes(abi) }.getOrNull() } ?: 0L

    /** The download arrived or was deleted in this process: the next question reads the folder again. */
    fun changed() {
        cached = null
        kinds = null
    }

    /**
     * The threads the model runs on: half the phone's cores, at least two and at most four (more threads finish a request
     * sooner but the little cores of a phone add little; four keep the rest of the phone responsive).
     */
    fun threads(cores: Int = Runtime.getRuntime().availableProcessors()): Int = (cores / 2).coerceIn(2, 4)
}
