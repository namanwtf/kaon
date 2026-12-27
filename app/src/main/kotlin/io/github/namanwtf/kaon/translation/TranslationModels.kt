package io.github.namanwtf.kaon.translation

import android.content.Context
import android.os.Build
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.translate.EngineCatalog
import io.github.namanwtf.kaon.translate.EngineStore
import io.github.namanwtf.kaon.translate.ModelStore
import java.io.File

/**
 * Where translation's models are on the phone and which languages are there (docs/TRANSLATE.md). The folder is
 * `no_backup/translate/` in the app's credential-encrypted storage: private to Kaon, left out of Android's backup, deleted by
 * Settings, Translation. Nothing here goes online: the download is the settings' (`updates/TranslationModelsController`).
 *
 * The keyboard asks [installedLanguages] when a field starts, to know whether its translate button is offered. The answer is
 * kept in memory: for a phone without any model (everyone who never downloaded one) it is one lookup of a folder that does
 * not exist; with models it is a few small reads, once. A download or a deletion in this process (the settings run in the
 * keyboard's process) calls [changed], and the next field reads again.
 */
object TranslationModels {
    const val FOLDER = "translate"

    fun folder(context: Context): File = File(AppStorage.noBackupFilesDir(context), FOLDER)

    fun store(context: Context): ModelStore = ModelStore(folder(context))

    /**
     * The engine of this phone's ABI (docs/TRANSLATE.md, "The engine is a download"): downloaded with the first language into
     * `no_backup/translate/engine/`, next to the models. Its pin is null where translation is not [supported]. An older engine
     * still on the phone (translate-engine-1, from 0.1.37) is accepted as it is ([EngineStore.installedPin]).
     */
    fun engine(context: Context): EngineStore = engineAbi(context).let { abi ->
        EngineStore(folder(context), EngineCatalog.BUILT_IN.pin(abi), EngineCatalog.BUILT_IN.older(abi))
    }

    /**
     * The ABI whose engine this app loads: the ABI its own native code was installed for, when there is an engine for it; null
     * when not [supported]. Not the phone's first 64-bit ABI: on a phone that runs ARM apps through a translation layer (an
     * x86-64 Chromebook or emulator with ARM support), an app installed as arm64-v8a loads only arm64-v8a code, whatever the
     * processor is, and an x86-64 engine would never load there.
     */
    fun engineAbi(context: Context): String? =
        processAbi(context.applicationInfo?.nativeLibraryDir, Build.SUPPORTED_64_BIT_ABIS.toList()).takeIf { supported(context) }

    /**
     * The ABI of this app's native code, from the folder Android installed it into (`.../lib/arm64`, `.../lib/x86_64`: named
     * after the instruction set Android chose for the app). [abis64] (the phone's 64-bit ABIs) only when that folder is not
     * known (a test without an installed app).
     */
    internal fun processAbi(nativeLibraryDir: String?, abis64: List<String>): String? {
        if (nativeLibraryDir.isNullOrEmpty()) return abis64.firstOrNull()
        return when (File(nativeLibraryDir).name) {
            "arm64" -> "arm64-v8a"
            "x86_64" -> "x86_64"
            "arm" -> "armeabi-v7a"
            "x86" -> "x86"
            else -> null
        }
    }

    /**
     * Whether this phone can run the engine: Android 9 or later (Marian's file code needs what Android has from 9) in a 64-bit
     * process whose native code is ARM or x86-64, the ABIs the engine is built for. A 32-bit phone, or the 32-bit APK, says no.
     */
    fun supported(context: Context): Boolean = supported(
        Build.VERSION.SDK_INT,
        android.os.Process.is64Bit(),
        processAbi(context.applicationInfo?.nativeLibraryDir, Build.SUPPORTED_64_BIT_ABIS.toList()),
    )

    internal fun supported(sdk: Int, is64Bit: Boolean, abi: String?): Boolean = sdk >= MIN_SDK && is64Bit && abi in ENGINE_ABIS

    /**
     * A phone short of memory: Android's low-RAM flag (Android Go, about 1 GB) or less than [LOW_MEMORY_BYTES] in all. There
     * the engine runs with a smaller workspace ([LOW_MEMORY_WORKSPACE_MB]) and the bar offers no "As I type": translating again
     * at every pause could make the low-memory killer end the engine's process and the next pause load the model again, over
     * and over.
     */
    fun lowMemory(context: Context): Boolean {
        val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return false
        val info = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return lowMemory(am.isLowRamDevice, info.totalMem)
    }

    internal fun lowMemory(lowRamFlag: Boolean, totalBytes: Long): Boolean = lowRamFlag || (totalBytes in 1 until LOW_MEMORY_BYTES)

    const val LOW_MEMORY_BYTES = 3L * 1024 * 1024 * 1024
    const val LOW_MEMORY_WORKSPACE_MB = 32

    const val MIN_SDK = 28
    val ENGINE_ABIS = setOf("arm64-v8a", "x86_64")

    @Volatile
    private var cached: List<String>? = null

    /**
     * The languages that can be translated on the phone: both directions with English verified, and the engine (without it no
     * language translates), in the catalog's order. Only after the first unlock: before it the caller does not ask (the models
     * are in credential-encrypted storage).
     */
    fun installedLanguages(context: Context): List<String> {
        cached?.let { return it }
        val folder = folder(context)
        val found = if (!folder.isDirectory) {
            emptyList()
        } else {
            runCatching { usable(engine(context), ModelStore(folder)) }.getOrDefault(emptyList())
        }
        cached = found
        return found
    }

    /**
     * The languages of [store] that translate with the engine of [engine] on the phone: none without one, all with the pinned
     * engine, and with an older one (translate-engine-1, kept from 0.1.37) the languages it translated then
     * ([ModelCatalog.inFirstRelease]); the others need the pinned engine, which their download brings.
     */
    internal fun usable(engine: EngineStore, store: ModelStore): List<String> {
        val pin = engine.installedPin() ?: return emptyList()
        val all = store.installedLanguages()
        return if (pin == engine.pin) all else all.filter(store.catalog::inFirstRelease)
    }

    /** A language was downloaded or deleted in this process: the next question reads the folder again. */
    fun changed() {
        cached = null
    }
}
