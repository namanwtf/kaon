package io.github.namanwtf.kaon.dictation

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.engine.TinyAsrContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * The catalog of voice packs (docs/VOICE.md, "Voice packs"): app/src/main/assets/voice/speechpacks.tsv, compiled into the app. It
 * pins every file of the release it names (`speech-packs-N`): the speech engine of each ABI (`libkaontinyasr-<abi>.so`, built by
 * tools/voice/build_tinyasr.sh from TinyASR's sources), TinyASR's voice detector, and the packs, each pack one TinyASR model of
 * one family of languages. Its `lang` lines say which of Kaon's languages a pack is used for, and under which TinyASR code: only
 * the languages where the pack was measured to make fewer mistakes than Kaon's Whisper models (docs/VOICE.md has the tables);
 * every other language stays on Whisper.
 */
data class SpeechPackCatalog(
    val tag: String,
    /** The engine of each ABI. */
    val engines: Map<String, PackFile>,
    val vad: PackFile?,
    /** The packs by id ("hi-mr-ur"). */
    val packs: Map<String, PackFile>,
    /**
     * Kaon's dictation language ("hi", "no", or [HINGLISH]), or a language with the layout's script or region ("sr-Latn",
     * "zh-TW"), to its pack id and TinyASR code.
     */
    val languages: Map<String, PackLanguage>,
) {
    /** One pinned file: its name in the release, the SHA-256 and size of those bytes, and the size it unpacks to (0: kept as is). */
    data class PackFile(val name: String, val sha256: String, val bytes: Long, val unpackedBytes: Long) {
        /** The name of the finished file on the phone ("hi-mr-ur.tzf" for "hi-mr-ur.tzf.gz"). */
        val localName: String get() = if (unpackedBytes > 0) name.removeSuffix(".gz") else name

        /** The room the finished file takes. */
        val localBytes: Long get() = if (unpackedBytes > 0) unpackedBytes else bytes
    }

    data class PackLanguage(val pack: String, val code: String)

    val offered: Boolean get() = tag.isNotEmpty() && vad != null && packs.isNotEmpty()

    /**
     * The pack and TinyASR code for a dictation in [language] ("hi"; "auto" has none: TinyASR hears one language at a time) with
     * the clean-up language [textLanguage] ("hinglish" on the Hinglish layout, where Whisper is asked for "en": TinyASR is asked
     * for Hindi, and the keyboard writes its Devanagari words in Latin letters as for Whisper's) on a layout of [locale]: the
     * most specific `lang` line of [keysFor] (a Serbian Latin layout's "sr-Latn" before "sr"). Null: Whisper.
     */
    fun route(language: String, textLanguage: String?, locale: String? = null): PackLanguage? = key(language, textLanguage, locale)
        ?.let { languages.getValue(it) }

    /**
     * The `lang` key [route] uses, null when no pack serves the dictation. The most specific line there is decides: a line whose
     * pack is "-" keeps that script on Whisper ("zh-TW": Traditional characters were not measured) before the language's line.
     */
    fun key(language: String, textLanguage: String?, locale: String? = null): String? {
        val keys = if (textLanguage == HINGLISH) listOf(HINGLISH) else keysFor(language, locale)
        val k = keys.firstOrNull { it in languages } ?: return null
        return k.takeIf { languages.getValue(it).pack in packs }
    }

    companion object {
        /**
         * The `lang` keys a dictation in [language] on a layout of [locale] may use, the most specific first: "sr-Latn-RS" gives
         * sr-Latn-RS, sr-Latn, sr; "nb-NO" (dictated as "no") gives no-NO, no. A locale of another language adds nothing.
         */
        fun keysFor(language: String, locale: String?): List<String> {
            if (language == "auto" || language.isEmpty()) return emptyList()
            val tags = locale.orEmpty().replace('_', '-').split('-').filter { it.isNotEmpty() }
            val out = ArrayList<String>()
            if (tags.size >= 2 && dictationLanguage(tags[0], auto = false) == language) {
                val rest = tags.drop(1).map { t ->
                    when (t.length) {
                        4 -> t.lowercase().replaceFirstChar { it.uppercaseChar() }
                        2 -> t.uppercase()
                        else -> t.lowercase()
                    }
                }
                for (n in rest.size downTo 1) out += (listOf(language) + rest.take(n)).joinToString("-")
            }
            out += language
            return out
        }

        const val ASSET = "voice/speechpacks.tsv"
        const val HINGLISH = "hinglish"

        /** The pack of a `lang` line that keeps its key on Whisper. */
        const val WHISPER = "-"
        private val PIN = Regex("[0-9a-f]{64}")
        private val NAME = Regex("[A-Za-z0-9._-]{1,80}")
        private val TAG = Regex("speech-packs-[1-9][0-9]{0,3}")

        val EMPTY = SpeechPackCatalog("", emptyMap(), null, emptyMap(), emptyMap())

        /** Reads the catalog; anything malformed makes it [EMPTY] (no pack is offered or used), never half a catalog. */
        fun parse(text: String): SpeechPackCatalog {
            var tag = ""
            val engines = LinkedHashMap<String, PackFile>()
            var vad: PackFile? = null
            val packs = LinkedHashMap<String, PackFile>()
            val languages = LinkedHashMap<String, PackLanguage>()
            for (raw in text.lineSequence()) {
                if (raw.isBlank() || raw.startsWith("#")) continue
                val f = raw.split('\t')
                when (f[0]) {
                    "release" -> {
                        if (f.size != 2 || !TAG.matches(f[1]) || tag.isNotEmpty()) return EMPTY
                        tag = f[1]
                    }
                    "lang" -> {
                        // a pack of "-": Whisper for this key (its code is "-" too)
                        if (f.size != 4 || f[1].isEmpty() || f[2].isEmpty() || f[3].isEmpty()) return EMPTY
                        if (f[2] != WHISPER && f[3] == WHISPER) return EMPTY
                        languages[f[1]] = PackLanguage(f[2], f[3])
                    }
                    "engine", "vad", "pack" -> {
                        if (f.size != 6 || !NAME.matches(f[2]) || !PIN.matches(f[3])) return EMPTY
                        val bytes = f[4].toLongOrNull() ?: return EMPTY
                        val unpacked = f[5].toLongOrNull() ?: return EMPTY
                        if (bytes <= 0 || unpacked < 0 || (unpacked > 0) != f[2].endsWith(".gz")) return EMPTY
                        val file = PackFile(f[2], f[3], bytes, unpacked)
                        when (f[0]) {
                            "engine" -> engines[f[1]] = file
                            "vad" -> vad = file
                            else -> packs[f[1]] = file
                        }
                    }
                    else -> return EMPTY
                }
            }
            if (tag.isEmpty()) return EMPTY
            return SpeechPackCatalog(tag, engines, vad, packs, languages)
        }

        @Volatile private var loaded: SpeechPackCatalog? = null

        /** The app's catalog, read once from its asset (off the main thread: the first use is on a session's decode thread). */
        fun of(context: Context): SpeechPackCatalog = loaded ?: synchronized(this) {
            loaded ?: (try {
                context.applicationContext.assets.open(ASSET).use { parse(it.readBytes().toString(Charsets.UTF_8)) }
            } catch (_: IOException) {
                EMPTY
            }).also { loaded = it }
        }
    }
}

/**
 * Where the voice packs live on the phone, whether a pack is ready, and how one is loaded for a dictation. Nothing here goes
 * online: the download is the settings side's (updates/SpeechPackController). The files are in voice typing's private no-backup
 * folder ([VoiceModels.folder]), in a folder of their own ([FOLDER]), each with the downloader's pin note, as the speech models.
 *
 * The engine is native code that came as a download, so it is handled as the translation engine is (docs/TRANSLATE.md, "The
 * engine is a download"): read-only, opened once, its size and full SHA-256 checked through that open file, and the very file
 * that was hashed is what gets loaded (`/proc/self/fd/N`). Once per process, on the decode thread of the first dictation that
 * uses a pack. That descriptor then stays open for the life of the process: Android's runtime knows a loaded library by the
 * name it was loaded under, and a later `/proc/self/fd/N` of another engine in the same process with the same number would be
 * taken for this one and not loaded (on a phone translation and writing help have processes of their own; E2E's test process
 * loads the translation engine too). The other way round, a name left by an engine loaded earlier from a descriptor
 * since closed, is caught by [TinyAsrContext.loadLibrary], which checks that the engine's own code answers; the file's own
 * path, checked to be the same file, is then loaded instead.
 *
 * A pack works on its own, without the speech model: with it come the engine, TinyASR's voice detector, and the session's
 * voice detector ([detectorFile], Silero, the very file of voice-models-1 the speech model brings, linked from there when it
 * is already on the phone), so that a dictation on a pack ends when the user stops speaking exactly as one on Whisper. The
 * shared files go with the last pack ([remove]); the speech model's removal never touches this folder.
 */
class SpeechPacks(
    val dir: File,
    val catalog: () -> SpeechPackCatalog,
    private val abis: Array<String> = Build.SUPPORTED_ABIS,
    /** The pin of the session's voice detector ([detectorFile]): the speech model's own, of voice-models-1. */
    private val detectorPin: String = VoiceModels.VAD_SHA256,
) {
    constructor(context: Context) : this(File(VoiceModels.folder(context), FOLDER), { SpeechPackCatalog.of(context) })

    /** The engine of this phone's first ABI the catalog has (VOICE_ABIS only). */
    fun engine(c: SpeechPackCatalog = catalog()): SpeechPackCatalog.PackFile? =
        abis.firstOrNull { it in VOICE_ABIS && it in c.engines }?.let { c.engines[it] }

    /**
     * The files a pack needs on this phone: the engine, TinyASR's voice detector, the session's voice detector and the pack
     * itself (empty: none for this phone).
     */
    fun filesFor(pack: String, c: SpeechPackCatalog = catalog()): List<SpeechPackCatalog.PackFile> {
        val engine = engine(c) ?: return emptyList()
        val vad = c.vad ?: return emptyList()
        val file = c.packs[pack] ?: return emptyList()
        return listOf(engine, vad, detectorFile(), file)
    }

    /** The session's voice detector as a pack brings it: the speech model's Silero file of voice-models-1, with its pin. */
    fun detectorFile(): SpeechPackCatalog.PackFile = SpeechPackCatalog.PackFile(VoiceModels.VAD_FILE, detectorPin, DETECTOR_BYTES, 0)

    /** Where that file is (a path, nothing is read). */
    val detector: File get() = File(dir, VoiceModels.VAD_FILE)

    /** The session's voice detector is in place here, verified. */
    fun detectorReady(): Boolean = PIN.matches(detectorPin) && verified(detectorFile())

    /**
     * Before a pack's download: the speech model's verified voice detector, when it is on the phone, is linked into this folder
     * (the same bytes, no room taken twice, nothing fetched), with its pin note. Either folder can then be removed alone.
     */
    fun adoptDetector(models: VoiceModels) {
        if (detectorReady() || !models.vadReady) return
        try {
            // only the very file this pin names
            if (File(models.dir, VoiceModels.VAD_FILE + VoiceModels.NOTE_SUFFIX).readText().trim().lowercase() != detectorPin) return
            dir.mkdirs()
            val target = detector
            if (target.exists()) target.delete()
            java.nio.file.Files.createLink(target.toPath(), models.vad.toPath())
            File(dir, VoiceModels.VAD_FILE + VoiceModels.NOTE_SUFFIX).writeText(detectorPin)
        } catch (_: Exception) {
            // another file system, or links refused: the download fetches it
        }
    }

    /** The packs whose own file is on the phone (finished or not verified yet), in the catalog's order: a file lookup each. */
    fun onPhone(c: SpeechPackCatalog = catalog()): List<String> = c.packs.filter { (_, f) -> File(dir, f.localName).isFile }.keys.toList()

    /** Every file of [pack] is in place, verified for this build (a pin note equal to the catalog's pin). */
    fun ready(pack: String, c: SpeechPackCatalog = catalog()): Boolean {
        val files = filesFor(pack, c)
        return files.isNotEmpty() && files.all { verified(it) }
    }

    /** The packs on the phone, verified. */
    fun readyPacks(c: SpeechPackCatalog = catalog()): List<String> = c.packs.keys.filter { ready(it, c) }

    /** Bytes [pack]'s own file takes, with the shared engine and voice detector when no other pack is on the phone. */
    fun bytesOnDisk(pack: String, c: SpeechPackCatalog = catalog()): Long {
        val own = c.packs[pack] ?: return 0L
        val others = c.packs.keys.any { it != pack && File(dir, c.packs.getValue(it).localName).isFile }
        val shared = if (others) emptyList() else listOfNotNull(engine(c), c.vad, detectorFile())
        return (listOf(own) + shared).sumOf { File(dir, it.localName).takeIf(File::isFile)?.length() ?: 0L }
    }

    /** Deletes [pack] (and the engine and voice detectors when no other pack needs them; the speech model's folder is not touched). */
    fun remove(pack: String, c: SpeechPackCatalog = catalog()): Boolean {
        val own = c.packs[pack] ?: return true
        var ok = delete(own)
        val others = c.packs.keys.any { it != pack && File(dir, c.packs.getValue(it).localName).isFile }
        if (!others) {
            dir.listFiles()?.forEach { if (it.isFile && !it.delete()) ok = false }
            if (dir.isDirectory && !dir.delete()) ok = false
        }
        return ok
    }

    private fun delete(f: SpeechPackCatalog.PackFile): Boolean {
        var ok = true
        for (name in listOf(f.localName, f.localName + VoiceModels.NOTE_SUFFIX, f.name + PART)) {
            val file = File(dir, name)
            if (file.exists() && !file.delete()) ok = false
        }
        return ok
    }

    private fun verified(f: SpeechPackCatalog.PackFile): Boolean {
        val file = File(dir, f.localName)
        if (!file.isFile || file.length() != f.localBytes) return false
        val note = File(dir, f.localName + VoiceModels.NOTE_SUFFIX)
        return try {
            note.isFile && note.length() <= 256 && note.readText().trim().lowercase() == f.sha256
        } catch (_: IOException) {
            false
        }
    }

    /** The pack that serves a dictation (see [load] for "auto"), null: none does, or "auto" is Whisper's. */
    fun routeFor(language: String, textLanguage: String?, locale: String?, whisperDetects: Boolean, c: SpeechPackCatalog = catalog()): SpeechPackCatalog.PackLanguage? =
        c.route(spokenLanguage(language, locale, whisperDetects) ?: return null, textLanguage, locale)

    /** A verified pack serves this dictation (file lookups and a pin note's read: the keyboard asks off its main thread, or once on a tap). */
    fun serves(language: String, textLanguage: String?, locale: String?, whisperDetects: Boolean): Boolean {
        val c = catalog()
        return routeFor(language, textLanguage, locale, whisperDetects, c)?.let { ready(it.pack, c) } ?: false
    }

    /**
     * The recogniser for a dictation in [language] / [textLanguage] on a layout of [locale] when a verified pack serves it,
     * loaded now (the session's decode thread); null when no pack serves it, a file is missing, or the engine or the pack does
     * not load: the dictation then loads Whisper as before.
     *
     * "Detect the language" ([language] "auto") is Whisper's when the speech model is on the phone ([whisperDetects]): TinyASR
     * hears one language at a time. With only packs, the dictation is in the language of the layout being typed on ([locale]):
     * the calmer of the two choices (docs/VOICE.md, "Voice packs"), nothing to download and nothing asked.
     */
    fun load(language: String, textLanguage: String?, locale: String?, threads: Int, whisperDetects: Boolean = true): Recognizer? {
        val c = catalog()
        val spoken = spokenLanguage(language, locale, whisperDetects) ?: return null
        val route = c.route(spoken, textLanguage, locale) ?: return null
        if (!ready(route.pack, c)) return null
        val engine = engine(c) ?: return null
        if (!loadEngine(File(dir, engine.localName), engine)) return null
        val pack = c.packs.getValue(route.pack)
        val vad = c.vad ?: return null
        return TinyAsrContext.load(
            File(dir, pack.localName).path, File(dir, vad.localName).path, route.code, spoken, threads,
        )
    }

    companion object {
        const val FOLDER = "tinyasr"

        /** The size of voice-models-1's ggml-silero-v6.2.0.bin (VoiceModelSource.VAD), exact. */
        const val DETECTOR_BYTES = 885_098L
        private val PIN = Regex("[0-9a-f]{64}")

        /** The language a pack is asked for: [language], or for "auto" without Whisper the layout's ([locale]); null: none. */
        internal fun spokenLanguage(language: String, locale: String?, whisperDetects: Boolean): String? = when {
            language != "auto" -> language
            whisperDetects || locale.isNullOrBlank() -> null
            else -> dictationLanguage(locale, auto = false).takeIf { it != "auto" }
        }
        private const val PART = ".part"
        private const val WRITE_BITS = 0b010_010_010 // S_IWUSR | S_IWGRP | S_IWOTH

        @Volatile private var engineLoaded = false

        /** The descriptor the engine was loaded through, open for the life of the process (see the class's KDoc). */
        private var engineDescriptor: ParcelFileDescriptor? = null

        /** The engine checked and loaded, once per process; false when it is not exactly the pinned file or does not load. */
        @Synchronized
        internal fun loadEngine(file: File, pin: SpeechPackCatalog.PackFile): Boolean {
            if (engineLoaded) return true
            // read-only, as after the download: applied again (a no-op unless something changed it), then checked below
            file.setReadOnly()
            val pfd = try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (_: IOException) {
                return false
            }
            try {
                val st = Os.fstat(pfd.fileDescriptor)
                if (st.st_size != pin.bytes || st.st_mode and WRITE_BITS != 0) return false
                // a stream on a descriptor it does not own: closing it would not close the descriptor (see VerifiedEngine)
                if (sha256(FileInputStream(pfd.fileDescriptor)) != pin.sha256) return false
                var ok = TinyAsrContext.loadLibrary("/proc/self/fd/${pfd.fd}")
                if (!ok) {
                    // a linker that refuses the /proc path: the file's own path, only while it is still the file that was checked
                    val now = try { Os.stat(file.path) } catch (_: ErrnoException) { null }
                    if (now != null && now.st_dev == st.st_dev && now.st_ino == st.st_ino && now.st_mode and WRITE_BITS == 0) {
                        ok = TinyAsrContext.loadLibrary(file.absolutePath)
                    }
                }
                if (ok) engineDescriptor = pfd
                engineLoaded = ok
                return ok
            } catch (_: ErrnoException) {
                return false
            } catch (_: IOException) {
                return false
            } finally {
                if (engineDescriptor !== pfd) try { pfd.close() } catch (_: IOException) {}
            }
        }

        private fun sha256(input: FileInputStream): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/** One of the user's languages as the keyboard dictates it (DictationOptions' language, textLanguage and locale). */
data class SpokenLanguage(val language: String, val textLanguage: String?, val locale: String?)

private val NOT_LANGUAGES = setOf("numeric", "phone", "symbols1", "symbols2")

/**
 * How the layout [id] ("hi_inscript", "hi_latn_qwerty", "sr_latn_qwertz") is dictated: its dictation language
 * ([dictationLanguage]), its [locale] (the layout's `locale:`, "sr-Latn-RS"; null when unknown, then the id's language), and the
 * Hinglish layout's clean-up language. Null for a layout that is no language (numbers, symbols).
 */
fun spokenLanguageOf(id: String, locale: String?): SpokenLanguage? {
    val parts = id.lowercase().split('_')
    if (parts[0] in NOT_LANGUAGES) return null
    val loc = locale?.takeIf { it.isNotBlank() }
    val language = dictationLanguage(loc ?: parts[0], auto = false).takeIf { it != "auto" } ?: return null
    val hinglish = language == "hi" && (parts.getOrNull(1) == "latn" || loc?.split('-')?.getOrNull(1)?.lowercase() == "latn")
    return SpokenLanguage(language, if (hinglish) SpeechPackCatalog.HINGLISH else null, loc)
}
