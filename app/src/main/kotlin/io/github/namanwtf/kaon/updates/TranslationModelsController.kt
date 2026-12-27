package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.translate.CatalogFile
import io.github.namanwtf.kaon.translate.EngineCatalog
import io.github.namanwtf.kaon.translate.EnginePin
import io.github.namanwtf.kaon.translate.EngineStore
import io.github.namanwtf.kaon.translate.ModelCatalog
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.translate.OlderEngine
import io.github.namanwtf.kaon.translation.TranslationModels
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.ui.state.TranslationEngineInfo
import io.github.namanwtf.kaon.ui.state.TranslationHost
import io.github.namanwtf.kaon.ui.state.TranslationLanguage
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.TranslationEngineSource
import io.github.namanwtf.kaon.updater.TranslationModelSource
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The downloads of translation's models, for Settings, Translation (docs/TRANSLATE.md). One per process, made by that screen,
 * never by the keyboard service: the keyboard only asks [TranslationModels] which languages are on the phone.
 *
 * A language is its two directions with English, three files each, from Kaon's release named in models.tsv on github.com
 * ([TranslationModelSource]) with the updater's [ModelDownloader]: HTTPS to the allowed hosts only, each file checked against
 * the SHA-256 compiled into the app ([ModelCatalog]) before it is unpacked and kept, an interrupted download continued on the
 * next tap. One language at a time, on its own thread, only after a tap: no service, no job, nothing scheduled.
 */
class TranslationModelsController(
    private val store: ModelStore,
    private val catalog: ModelCatalog,
    private val downloader: (dir: File, files: List<ModelFile>) -> ModelDownloader,
    /**
     * The engine of this phone's ABI (docs/TRANSLATE.md, "The engine is a download"), fetched after the models of a language
     * whenever it is not on the phone, with [engineDownloader] (Kaon's release named in engine.tsv). Null: no engine for
     * this phone (translation is not [supported]); nothing of it is ever fetched.
     */
    private val engineStore: EngineStore? = null,
    private val engineDownloader: (dir: File, files: List<ModelFile>) -> ModelDownloader = downloader,
    /**
     * An older engine's download from its own release (translate-engine-1, [EngineStore.older]): asked only for a language of
     * the first release when no engine is on the phone and the pinned engine's release is not there (or, in the offline
     * edition, not among the files picked), as the models fall back to translate-models-1. Null: never.
     */
    private val olderEngineDownloader: ((release: String, dir: File, files: List<ModelFile>) -> ModelDownloader)? = null,
    /** The downloads, one after the other. */
    private val background: Executor,
    private val onMain: (() -> Unit) -> Unit,
    override val supported: Boolean,
    /** The engine's release (engine.tsv's release line), for the screens that say where it came from. */
    private val engineRelease: String = "",
    /** A language arrived or went: the keyboard looks again at its next field. */
    private val onChanged: () -> Unit = {},
    /**
     * Reading the disk and deleting a language: never queued behind a running download (of another language), so Delete and
     * the sizes answer at once.
     */
    private val disk: Executor = background,
) : TranslationHost {

    private val states = HashMap<String, LanguageModelState>()

    override var languages: List<TranslationLanguage> by mutableStateOf(emptyList())
        private set

    override var engine: TranslationEngineInfo? by mutableStateOf(null)
        private set

    override val release: String get() = catalog.release

    /** What the disk said last: which languages have all their model files, and whether the engine is there. */
    private var modelsOnPhone: Set<String> = emptySet()
    private var modelsBytes: Map<String, Long> = emptyMap()
    private var engineOnPhone = false
    private var engineDisk = 0L
    /** The engine on the phone is an older one (translate-engine-1, kept from 0.1.37): it works, the pinned one is an update. */
    private var engineOlder: OlderEngine? = null
    /** Where the engine's update is ([updateEngine]): Missing when none runs (and none failed). */
    private var engineUpdate: LanguageModelState = LanguageModelState.Missing

    private var token: CancelToken? = null
    private var downloading: String? = null

    /**
     * The language whose download thread is running (set by that thread, under [lock]). Deleting the last language takes the
     * engine with it only when no download is running ([remove] runs on [disk], beside a download on [background]): the two
     * never overlap on the engine's folder.
     */
    private val lock = Any()
    private var active: String? = null

    init {
        for (l in catalog.languages) states[l.code] = LanguageModelState.Missing
        publish()
        disk.execute { val read = readAll(); onMain { take(read) } }
    }

    /** What is on the disk: per language its state, which languages have their models (and their bytes), and the engine. */
    private class DiskState(
        val states: Map<String, LanguageModelState>,
        val models: Map<String, Long>,
        val engine: Boolean,
        val engineBytes: Long,
        val older: OlderEngine?,
    )

    private fun readAll(): DiskState {
        val pin = engineStore?.installedPin()
        val older = engineStore?.olderInstalled()
        val models = catalog.languages.filter { store.languageInstalled(it.code) }.associate { it.code to store.bytesOnDisk(it.code) }
        val states = catalog.languages.associate { l ->
            // a language translates only with an engine that can run it: without one, it is offered for download (the engine
            // only); the older engine of 0.1.37 runs the languages it ran then
            val runs = pin != null && (older == null || catalog.inFirstRelease(l.code))
            l.code to if (l.code in models && runs) LanguageModelState.Ready(models.getValue(l.code)) else LanguageModelState.Missing
        }
        return DiskState(states, models, pin != null, if (pin != null) engineStore?.bytesOnDisk() ?: 0L else 0L, older)
    }

    /** The engine has to come with [code]'s download: none on the phone, or the older one, which does not run [code]. */
    private fun engineComesWith(code: String): Boolean = !engineOnPhone || (engineOlder != null && !catalog.inFirstRelease(code))

    /** The disk's answer, for every language that is not being downloaded and shows no error. */
    private fun take(read: DiskState) {
        modelsOnPhone = read.models.keys
        modelsBytes = read.models
        engineOnPhone = read.engine
        engineDisk = read.engineBytes
        engineOlder = read.older
        for ((code, s) in read.states) {
            val now = states[code]
            if (now is LanguageModelState.Downloading || now is LanguageModelState.Failed || now is LanguageModelState.NotPublished ||
                now is LanguageModelState.EngineNotPublished
            ) continue
            states[code] = s
        }
        publish()
    }

    private fun publish() {
        languages = catalog.languages.map {
            TranslationLanguage(
                it.code, it.downloadBytes, it.diskBytes, states[it.code] ?: LanguageModelState.Missing,
                files = it.directions.sumOf { d -> d.files.size }, modelsOnPhone = it.code in modelsOnPhone,
                modelsBytes = modelsBytes[it.code] ?: 0L,
                // the files to import, named only in the offline edition
                releaseFiles = if (Edition.OFFLINE) it.directions.flatMap { d -> d.files.map { f -> ReleaseFile(f.name, catalog.release, catalog.fallbackFor(f)) } } else emptyList(),
                runsOnOlderEngine = catalog.inFirstRelease(it.code),
            )
        }
        engine = engineStore?.pin?.let {
            TranslationEngineInfo(
                it.abi, it.name, it.bytes, engineOnPhone, engineDisk, engineRelease,
                older = engineOlder != null,
                // the release of the older engine a first-release language may bring while the pinned one is not there
                olderRelease = engineStore.older.firstOrNull()?.release?.takeIf { olderEngineDownloader != null },
                update = engineUpdate,
            )
        }
    }

    override fun refresh() {
        disk.execute { val read = readAll(); onMain { take(read) } }
    }

    /** The engine as the downloader sees it: its release name, its pin and its exact size, kept as downloaded. */
    private fun engineFile(): ModelFile? = engineStore?.pin?.let(::engineFile)

    private fun engineFile(it: EnginePin) = ModelFile(name = it.name, sha256 = it.sha256, approxBytes = it.bytes, maxBytes = it.bytes, exactBytes = it.bytes)

    override fun download(code: String) {
        val lang = catalog.language(code) ?: return
        if (!supported || downloading != null) return
        val engineFiles = engineStore ?: return
        val engineFile = engineFile() ?: return
        val t = CancelToken()
        token = t
        downloading = code
        // the dialog named what comes: the models unless they are on the phone, and the engine when it is missing (or only
        // the older one is there, which does not run this language)
        val modelsBytes = if (code in modelsOnPhone) 0L else lang.downloadBytes
        states[code] = LanguageModelState.Downloading(0, modelsBytes + if (engineComesWith(code)) engineFile.approxBytes else 0L)
        publish()
        background.execute {
            synchronized(lock) { active = code }
            try {
                val result = fetch(code, lang, engineFiles, engineFile, modelsBytes, t)
                val read = readAll()
                onMain {
                    if (token === t) {
                        token = null
                        downloading = null
                        states[code] = if (result is LanguageModelState.Failed && result.error.kind == ErrorKind.CANCELLED) LanguageModelState.Missing else result
                        take(read)
                        if (result is LanguageModelState.Ready) runCatching(onChanged)
                    }
                }
            } finally {
                synchronized(lock) { active = null }
            }
        }
    }

    /**
     * The download itself, on [background]: the models of both directions first, then the engine when it is not on the phone.
     * The models come first so that a release that is not there yet (HTTP 404 for the language's first file) leaves nothing
     * behind, not an engine without a language; an engine that does not come leaves the models, which say so and can be
     * deleted ([TranslationLanguage.modelsOnPhone]). Before the models, the engine's release is asked for one byte of the engine
     * when it is missing ([ModelDownloader.probe]), so that an engine not published yet stops the tap before the models come.
     */
    private fun fetch(
        code: String,
        lang: io.github.namanwtf.kaon.translate.CatalogLanguage,
        engineFiles: EngineStore,
        engineFile: ModelFile,
        modelsBytes: Long,
        t: CancelToken,
    ): LanguageModelState {
        // the disk decides, not what the screen saw last: the engine may have gone since (Delete, the last language deleted).
        // The older engine of 0.1.37 stays for the languages it ran; another language brings the pinned one.
        val onPhone = engineFiles.installedPin()
        val older = engineFiles.olderInstalled()
        val withEngine = onPhone == null || (older != null && !catalog.inFirstRelease(code))
        // while the pinned engine's release is not there, a language of the first release may bring the older engine instead
        val fallback = if (onPhone == null && catalog.inFirstRelease(code)) engineFiles.older.firstOrNull { it.pin.abi == engineFiles.pin?.abi } else null
        var engineGet = engineFile
        var engineFrom: (dir: File, files: List<ModelFile>) -> ModelDownloader = engineDownloader
        val total = modelsBytes + if (withEngine) engineFile.approxBytes else 0L
        var shown = -1L
        var file: String? = null
        var arrived = false
        // the language's very first file is the first one asked for: a 404 for it means the release is not there yet
        val first = lang.directions.first()
        val fromTheStart = downloader(store.dir(first.direction), first.files.map(::modelFile)).missing().firstOrNull()?.name ==
            first.files.first().name
        var before = 0L
        fun report(done: Long) {
            if (done > 0) arrived = true
            val all = (before + done).coerceAtMost(total)
            val permille = if (total > 0) all * 1000 / total else 0
            if (permille != shown) {
                shown = permille
                val name = file
                onMain { if (token === t) { states[code] = LanguageModelState.Downloading(all, total, name); publish() } }
            }
        }
        fun starts(f: ModelFile) {
            file = f.name
            val name = f.name
            val all = before.coerceAtMost(total)
            onMain { if (token === t) { states[code] = LanguageModelState.Downloading(all, total, name); publish() } }
        }
        var inEngine = false
        return try {
            if (withEngine) {
                // the engine's release asked first, for one byte (the same tap): an engine not published yet is found before
                // tens of MB of models are downloaded for nothing. The downloads themselves stay models first, engine last.
                inEngine = true
                try {
                    engineDownloader(engineFiles.dir, listOf(engineFile)).probe(t)
                } catch (e: UpdateException) {
                    val olderFrom = olderEngineDownloader
                    val absent = notPublished(e.error, true, false) || e.error.kind == ErrorKind.NOT_IMPORTED
                    if (fallback == null || olderFrom == null || !absent) throw e
                    val file = engineFile(fallback.pin)
                    val from: (File, List<ModelFile>) -> ModelDownloader = { dir, files -> olderFrom(fallback.release, dir, files) }
                    // the older engine is not there either: what is said is about the pinned one
                    try {
                        from(engineFiles.dir, listOf(file)).probe(t)
                    } catch (_: UpdateException) {
                        throw e
                    }
                    engineGet = file
                    engineFrom = from
                }
                inEngine = false
            }
            for (m in lang.directions) {
                val files = m.files.map(::modelFile)
                downloader(store.dir(m.direction), files).download(t, ::starts) { done, _ -> report(done) }
                if (modelsBytes > 0) before += m.downloadBytes
            }
            if (withEngine && !runs(engineFiles, code)) {
                inEngine = true
                arrived = false // what counts for the engine's 404 is whether a byte of the engine arrived
                engineFrom(engineFiles.dir, listOf(engineGet)).download(t, ::starts) { done, _ -> report(done) }
                // code is loaded from this file: no one may change it (Android 14 refuses writable code for apps that load it
                // with a class loader, and asks the same of native libraries)
                engineFiles.file?.setReadOnly()
            }
            if (store.languageInstalled(code) && runs(engineFiles, code)) LanguageModelState.Ready(store.bytesOnDisk(code))
            else LanguageModelState.Failed(UpdateError(ErrorKind.STORAGE, "verify"))
        } catch (e: UpdateException) {
            when {
                e.error.kind == ErrorKind.CANCELLED -> LanguageModelState.Missing
                // the engine's release (one file) is not published: the models stay if they are on the phone (then they say
                // so); asked before the models, nothing was downloaded
                inEngine && notPublished(e.error, true, arrived) ->
                    if (store.languageInstalled(code)) LanguageModelState.EngineNotPublished else LanguageModelState.NotPublished
                // the models' release is not published (their first file asked first): nothing was downloaded
                !inEngine && notPublished(e.error, fromTheStart, arrived) -> LanguageModelState.NotPublished
                else -> LanguageModelState.Failed(e.error)
            }
        } catch (e: Throwable) {
            LanguageModelState.Failed(UpdateError(if (t.isCancelled) ErrorKind.CANCELLED else ErrorKind.STORAGE, e.javaClass.simpleName))
        }
    }

    /** The engine on the phone runs [code]: the pinned one runs every language, the older one those of the first release. */
    private fun runs(engineFiles: EngineStore, code: String): Boolean {
        val pin = engineFiles.installedPin() ?: return false
        return pin == engineFiles.pin || catalog.inFirstRelease(code)
    }

    /**
     * Replaces the older engine (translate-engine-1, kept from 0.1.37) with the pinned one, on a tap in Settings, Translation:
     * a language switch then keeps both models open, and a route through English no longer loads them one after the other.
     * Nothing else changes; the older engine stays until the new one is verified, so a failed download leaves translation as
     * it was. Never started by anything but that tap.
     */
    override fun updateEngine() {
        if (!supported || downloading != null || engineOlder == null) return
        val engineFiles = engineStore ?: return
        val file = engineFile() ?: return
        val t = CancelToken()
        token = t
        downloading = ENGINE
        engineUpdate = LanguageModelState.Downloading(0, file.approxBytes)
        publish()
        background.execute {
            synchronized(lock) { active = ENGINE }
            try {
                var arrived = false
                var shown = -1L
                val result = try {
                    engineDownloader(engineFiles.dir, listOf(file)).download(t) { done, all ->
                        if (done > 0) arrived = true
                        // the screen hears of it once per thousandth, as for a language
                        val permille = if (all > 0) done * 1000 / all else 0
                        if (permille != shown) {
                            shown = permille
                            onMain { if (token === t) { engineUpdate = LanguageModelState.Downloading(done, all, file.name); publish() } }
                        }
                    }
                    engineFiles.file?.setReadOnly()
                    if (engineFiles.installed()) LanguageModelState.Ready(engineFiles.bytesOnDisk()) else LanguageModelState.Failed(UpdateError(ErrorKind.STORAGE, "verify"))
                } catch (e: UpdateException) {
                    when {
                        e.error.kind == ErrorKind.CANCELLED -> LanguageModelState.Missing
                        notPublished(e.error, true, arrived) -> LanguageModelState.NotPublished
                        else -> LanguageModelState.Failed(e.error)
                    }
                } catch (e: Throwable) {
                    LanguageModelState.Failed(UpdateError(if (t.isCancelled) ErrorKind.CANCELLED else ErrorKind.STORAGE, e.javaClass.simpleName))
                }
                val read = readAll()
                onMain {
                    if (token === t) {
                        token = null
                        downloading = null
                        engineUpdate = if (result is LanguageModelState.Ready) LanguageModelState.Missing else result
                        take(read)
                        if (result is LanguageModelState.Ready) runCatching(onChanged)
                    }
                }
            } finally {
                synchronized(lock) { active = null }
            }
        }
    }

    override fun cancel() {
        val t = token ?: return
        val code = downloading
        token = null
        downloading = null
        t.cancel()
        if (code == ENGINE) engineUpdate = LanguageModelState.Missing
        else if (code != null) states[code] = LanguageModelState.Missing
        publish()
        // the download thread deletes its part file when it sees the cancel; anything left is removed after it
        val lang = code?.let(catalog::language)
        if (lang == null && code != ENGINE) return
        background.execute {
            if (lang != null) for (m in lang.directions) runCatching { downloader(store.dir(m.direction), m.files.map(::modelFile)).cleanPartials() }
            val e = engineStore
            val f = engineFile()
            if (e != null && f != null) runCatching { engineDownloader(e.dir, listOf(f)).cleanPartials() }
        }
    }

    override fun remove(code: String) {
        // the language being downloaded is deleted after its (cancelled) download has stopped writing; any other at once
        val after = if (downloading == code) background else disk
        // another language on its way keeps the engine (it may already have fetched it)
        val anotherComing = downloading != null && downloading != code
        if (downloading == code) cancel()
        after.execute {
            runCatching { store.remove(code) }
            // the last language gone: the engine goes too (nothing could use it; the next language brings it back), unless a
            // download started meanwhile: it is checked under the lock the download thread holds while it says it runs
            synchronized(lock) {
                if (!anotherComing && active == null && catalog.languages.none { store.languageInstalled(it.code) }) {
                    runCatching { engineStore?.remove() }
                }
            }
            runCatching(onChanged)
            val read = readAll()
            onMain { take(read) }
        }
    }

    override fun removeEngine() {
        val running = downloading
        val after = if (running != null) background else disk
        if (running != null) cancel()
        after.execute {
            runCatching { engineStore?.remove() }
            runCatching(onChanged)
            val read = readAll()
            onMain { take(read) }
        }
    }

    override fun dismiss(code: String) {
        if (code == ENGINE) {
            if (engineUpdate !is LanguageModelState.Downloading) engineUpdate = LanguageModelState.Missing
            publish()
            return
        }
        val s = states[code]
        if (s is LanguageModelState.Failed || s is LanguageModelState.NotPublished || s is LanguageModelState.EngineNotPublished) {
            states[code] = LanguageModelState.Missing
            publish()
            refresh()
        }
    }

    companion object {
        /** What [downloading] holds while the engine alone is updated ([updateEngine]): never a language's code. */
        private const val ENGINE = TranslationHost.ENGINE

        /**
         * The release has no files yet (it is not published): HTTP 404 for the language's first file, asked for first, before
         * a byte of it arrived. A 404 later on (one file missing from a release that exists) stays an error.
         */
        internal fun notPublished(error: UpdateError, firstFileFirst: Boolean, arrived: Boolean): Boolean =
            error.kind == ErrorKind.HTTP && error.detail == "404" && firstFileFirst && !arrived

        /**
         * Where else the file [name] may come from when the catalog's release answers "not found": the earlier release that
         * carries it byte for byte (the catalog's `fallback` lines, the models of translate-models-1), or null for a model new in
         * the catalog's release. The bytes are checked against the same pin.
         */
        fun fallbackUrl(catalog: ModelCatalog, name: String): String? =
            catalog.file(name)?.let(catalog::fallbackFor)?.let { TranslationModelSource.url(it, name) }

        /** Room for a file that grew a little at its source; a bigger one is refused (and could not match its pin anyway). */
        private const val SLACK = 1L shl 20

        /** The downloader's view of a catalog file: its release name and pin, unpacked into its local name, at most its size. */
        fun modelFile(f: CatalogFile): ModelFile = ModelFile(
            name = f.name,
            sha256 = f.sha256,
            approxBytes = f.bytes,
            maxBytes = f.bytes + SLACK,
            unpackTo = f.localName,
            maxUnpackedBytes = f.unpackedBytes,
            exactBytes = f.unpackedBytes, // a file cut short or changed on the phone is fetched again (as ModelStore checks)
        )

        @Volatile
        private var instance: TranslationModelsController? = null

        fun get(context: Context): TranslationModelsController = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(app: Context): TranslationModelsController {
            val main = Handler(Looper.getMainLooper())
            val supported = TranslationModels.supported(app)
            val models = ModelCatalog.BUILT_IN.release
            val engine = EngineCatalog.BUILT_IN.release
            return TranslationModelsController(
                store = TranslationModels.store(app),
                catalog = ModelCatalog.BUILT_IN,
                downloader = { dir, files ->
                    ModelDownloader(
                        Fetcher(Transport.forFiles(files)), dir, files, { TranslationModelSource.url(models, it) },
                        fallbackUrl = { fallbackUrl(ModelCatalog.BUILT_IN, it) },
                    )
                },
                engineStore = TranslationModels.engine(app).takeIf { supported && it.pin != null },
                engineDownloader = { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { TranslationEngineSource.url(engine, it) }) },
                olderEngineDownloader = { release, dir, files ->
                    ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { TranslationEngineSource.url(release, it) })
                },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-translate-models").apply { isDaemon = true } },
                disk = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-translate-files").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                supported = supported && TranslationModels.engine(app).pin != null,
                engineRelease = engine,
                onChanged = TranslationModels::changed,
            )
        }
    }
}
