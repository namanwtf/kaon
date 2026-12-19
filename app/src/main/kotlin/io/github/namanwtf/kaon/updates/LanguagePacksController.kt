package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.BuildConfig
import io.github.namanwtf.kaon.ime.PackNotice
import io.github.namanwtf.kaon.langpacks.LanguagePack
import io.github.namanwtf.kaon.langpacks.LanguagePackStore
import io.github.namanwtf.kaon.langpacks.LanguagePacks
import io.github.namanwtf.kaon.langpacks.PackFile
import io.github.namanwtf.kaon.langpacks.PredictionPacks
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.LanguagePackSource
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.PredictionPackSource
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The downloads of the language packs, for Settings, Languages (docs/MULTILANGUAGE.md, "Language packs"). One per process,
 * made by the settings, never by the keyboard service: the keyboard only reads the packs on the phone ([LanguagePacks]).
 *
 * A pack is the files of one language added after 0.1.30 (its dictionary, Latin-letters table and rules, emoji names), from
 * the Kaon release its catalog names on github.com ([LanguagePackSource]) with the updater's [ModelDownloader]: HTTPS to the
 * allowed hosts only, each file checked against the SHA-256 compiled into the app before it is unpacked and kept. One pack at
 * a time, on its own thread, only after a tap. The layout the user asked for is switched on only once every file of its pack
 * is on the phone ([addLayout]); a download that fails or is cancelled adds nothing.
 */
class LanguagePacksController(
    private val store: LanguagePackStore,
    private val downloader: (dir: File, files: List<ModelFile>) -> ModelDownloader,
    private val background: Executor,
    private val onMain: (() -> Unit) -> Unit,
    /** Switches the layout on (after its pack arrived), on the main thread. */
    private val addLayout: (String) -> Unit,
    /** A pack arrived or went: the keyboard lets go of what it read ([LanguagePacks.changed]). */
    private val onChanged: () -> Unit = {},
    /** Reading the disk and deleting: never queued behind a running download. */
    private val disk: Executor = background,
    /**
     * What the last download learned of the release: its tag when it is not published yet, null once a pack came. The
     * keyboard's notice (ime/PackNotice) then says "not available yet" instead of offering a download that cannot work.
     */
    private val onPublished: (String?) -> Unit = {},
) : LanguagePacksHost {

    private val catalog = store.catalog

    override val release: String get() = catalog.release
    private val states = HashMap<String, PackState>()

    override var packs: List<PackRow> by mutableStateOf(emptyList())
        private set

    private var token: CancelToken? = null
    private var downloading: String? = null

    /**
     * The pack whose download thread is running (set by that thread, under [lock]). A deletion ([remove], on [disk], beside a
     * download on [background]) keeps the files of that pack: Croatian deleted while Bosnian downloads keeps their shared
     * dictionary, which Bosnian's download may have found on the phone and counted as there.
     */
    private val lock = Any()
    private var active: String? = null

    init {
        for (p in catalog.packs) states[p.id] = PackState.Missing
        publish()
        disk.execute { val read = readAll(); onMain { take(read) } }
    }

    private fun readAll(): Map<String, PackState> = catalog.packs.associate { p ->
        p.id to if (store.installed(p.id)) PackState.Ready(store.bytesOnDisk(p.id)) else PackState.Missing
    }

    private fun take(read: Map<String, PackState>) {
        for ((id, s) in read) {
            val now = states[id]
            if (now is PackState.Downloading || now is PackState.Failed || now is PackState.NotPublished) continue
            states[id] = s
        }
        publish()
    }

    private fun publish() {
        packs = catalog.packs.map {
            PackRow(it.id, it.layouts, it.kinds, it.files.size, it.downloadBytes, it.diskBytes, states[it.id] ?: PackState.Missing)
        }
    }

    override fun refresh() {
        disk.execute { val read = readAll(); onMain { take(read) } }
    }

    override fun download(id: String, thenAdd: String?) {
        val pack = catalog.pack(id) ?: return
        if (downloading != null) return
        val t = CancelToken()
        token = t
        downloading = id
        val files = pack.files.map(::modelFile)
        val total = pack.downloadBytes
        states[id] = PackState.Downloading(0, total)
        publish()
        background.execute {
            synchronized(lock) { active = id }
            try {
                fetch(id, pack, files, total, t, thenAdd)
            } finally {
                synchronized(lock) { active = null }
            }
        }
    }

    /** The download of [pack], on [background]: every file, then [thenAdd] switched on once all are on the phone and verified. */
    private fun fetch(id: String, pack: LanguagePack, files: List<ModelFile>, total: Long, t: CancelToken, thenAdd: String?) {
        val d = downloader(store.root, files)
        // the pack's first file asked for first: a 404 for it means the release is not there yet
        val fromTheStart = d.missing().firstOrNull()?.name == files.first().name
        var arrived = false
        var file: String? = null
        var shown = -1L
        val result: PackState = try {
            d.download(t, onFile = { f ->
                file = f.name
                val name = f.name
                onMain { if (token === t) { states[id] = PackState.Downloading((states[id] as? PackState.Downloading)?.done ?: 0, total, name); publish() } }
            }) { done, _ ->
                if (done > 0) arrived = true
                val all = done.coerceAtMost(total)
                val permille = if (total > 0) all * 1000 / total else 0
                if (permille != shown) {
                    shown = permille
                    val name = file
                    onMain { if (token === t) { states[id] = PackState.Downloading(all, total, name); publish() } }
                }
            }
            if (store.installed(id)) PackState.Ready(store.bytesOnDisk(id)) else PackState.Failed(UpdateError(ErrorKind.STORAGE, "verify"))
        } catch (e: UpdateException) {
            when {
                e.error.kind == ErrorKind.CANCELLED -> PackState.Missing
                TranslationModelsController.notPublished(e.error, fromTheStart, arrived) -> PackState.NotPublished
                else -> PackState.Failed(e.error)
            }
        } catch (e: Throwable) {
            PackState.Failed(UpdateError(if (t.isCancelled) ErrorKind.CANCELLED else ErrorKind.STORAGE, e.javaClass.simpleName))
        }
        if (result is PackState.Ready) runCatching(onChanged)
        if (result is PackState.Ready) runCatching { onPublished(null) }
        if (result is PackState.NotPublished) runCatching { onPublished(catalog.release) }
        onMain {
            if (token === t) {
                token = null
                downloading = null
                states[id] = if (result is PackState.Failed && result.error.kind == ErrorKind.CANCELLED) PackState.Missing else result
                publish()
                // only now, with every file on the phone and verified, is the language added
                if (result is PackState.Ready && thenAdd != null && thenAdd in pack.layouts) runCatching { addLayout(thenAdd) }
            }
        }
    }

    override fun cancel() {
        val t = token ?: return
        val id = downloading
        token = null
        downloading = null
        t.cancel()
        if (id != null) states[id] = PackState.Missing
        publish()
        val pack = id?.let(catalog::pack) ?: return
        background.execute { runCatching { downloader(store.root, pack.files.map(::modelFile)).cleanPartials() } }
    }

    override fun remove(id: String) {
        val after = if (downloading == id) background else disk
        if (downloading == id) cancel()
        after.execute {
            // the files of a pack being downloaded stay (checked under the lock its download thread holds while it says so)
            synchronized(lock) { runCatching { store.remove(id, keep = setOfNotNull(active)) } }
            runCatching(onChanged)
            val read = readAll()
            onMain { take(read) }
        }
    }

    override fun dismiss(id: String) {
        if (states[id] is PackState.Failed || states[id] is PackState.NotPublished) {
            states[id] = PackState.Missing
            publish()
            refresh()
        }
    }

    companion object {
        /** Room for a file that grew a little at its source; a bigger one is refused (and could not match its pin anyway). */
        private const val SLACK = 1L shl 20

        /** The downloader's view of a pack file: its release name and pin, unpacked into its local name, exactly its size. */
        fun modelFile(f: PackFile): ModelFile = ModelFile(
            name = f.name,
            sha256 = f.sha256,
            approxBytes = f.bytes,
            maxBytes = f.bytes + SLACK,
            unpackTo = f.localName,
            maxUnpackedBytes = f.unpackedBytes,
            exactBytes = f.unpackedBytes,
        )

        @Volatile
        private var instance: LanguagePacksController? = null

        fun get(context: Context): LanguagePacksController = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        @Volatile
        private var predictions: LanguagePacksController? = null

        /**
         * The downloads of the "Better suggestions" models (docs/PREDICTION_PACKS.md): the same machinery with their own catalog,
         * folder and releases ([PredictionPackSource]). A model adds no layout; one that arrives or goes makes the keyboard build
         * its engine again ([PredictionPacks.changed]).
         */
        fun predictions(context: Context): LanguagePacksController = predictions ?: synchronized(this) {
            predictions ?: createPredictions(context.applicationContext).also { predictions = it }
        }

        private fun createPredictions(app: Context): LanguagePacksController {
            val main = Handler(Looper.getMainLooper())
            val store = PredictionPacks.store(app)
            val release = store.catalog.release
            return LanguagePacksController(
                store = store,
                downloader = { dir, files -> ModelDownloader(Fetcher(UrlConnectionClient()), dir, files, { PredictionPackSource.url(release, it) }) },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-prediction-packs").apply { isDaemon = true } },
                disk = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-prediction-files").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                addLayout = {},
                onChanged = PredictionPacks::changed,
            )
        }

        private fun create(app: Context): LanguagePacksController {
            val main = Handler(Looper.getMainLooper())
            val prefs = KaonPrefs.from(app)
            val store = LanguagePacks.store(app)
            val release = store.catalog.release
            return LanguagePacksController(
                store = store,
                downloader = { dir, files -> ModelDownloader(Fetcher(UrlConnectionClient()), dir, files, { LanguagePackSource.url(release, it) }) },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-language-packs").apply { isDaemon = true } },
                disk = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-language-files").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                addLayout = { layout -> if (layout !in prefs.enabledLayouts) prefs.enabledLayouts = prefs.enabledLayouts + layout },
                onChanged = LanguagePacks::changed,
                onPublished = { PackNotice.from(app, BuildConfig.VERSION_CODE).markUnpublished(it) },
            )
        }
    }
}
