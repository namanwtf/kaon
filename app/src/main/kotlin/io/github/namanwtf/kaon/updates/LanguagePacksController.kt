package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.BuildConfig
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.ime.PackNotice
import io.github.namanwtf.kaon.langpacks.LanguagePack
import io.github.namanwtf.kaon.langpacks.LanguagePackStore
import io.github.namanwtf.kaon.langpacks.LanguagePacks
import io.github.namanwtf.kaon.langpacks.PackFile
import io.github.namanwtf.kaon.langpacks.EmojiPacks
import io.github.namanwtf.kaon.langpacks.PredictionPacks
import io.github.namanwtf.kaon.langpacks.UiPacks
import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.PackRow
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.LanguagePackSource
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.EmojiPackSource
import io.github.namanwtf.kaon.updater.PredictionPackSource
import io.github.namanwtf.kaon.updater.UiPackSource
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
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
    /**
     * "Next-word suggestions in downloaded languages" (`KaonPrefs.nextWordPackLanguages`): off, a pack's next-word table is
     * neither downloaded nor offered as an update.
     */
    private val nextWords: () -> Boolean = { true },
    /**
     * The download of an older version of a file from its own release (the catalog's `older` lines, e.g. prediction-packs-1's
     * English model): asked only when the catalog's release answers "not found" for the file before a byte of it arrived, or, in
     * the offline edition, when it is not among the imported files. The bytes are checked against the older pin. Null: never.
     */
    private val olderDownloader: ((release: String, dir: File, files: List<ModelFile>) -> ModelDownloader)? = null,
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

    private fun readAll(): Map<String, PackState> = catalog.packs.associate { p -> p.id to stateOf(p.id) }

    /** The files of [pack] the user gets: all of them, but the next-word table only while its switch is on ([nextWords]). */
    private fun wanted(pack: LanguagePack): List<PackFile> {
        val tables = nextWords()
        return pack.files.filter { tables || it.kind != PackFileKind.NEXT_WORDS }
    }

    /** On the phone: ready, with what a newer release added and the pack lacks (of the [wanted] files); else missing. */
    private fun stateOf(id: String): PackState {
        val pack = catalog.pack(id) ?: return PackState.Missing
        if (!store.usable(id)) return PackState.Missing
        val want = wanted(pack).toSet()
        val missing = store.missing(id).filter { it in want }
        // a file kept in an older release's version is used as it is; its newer version is the update, on a tap
        val older = missing.filter { store.olderInPlace(it) != null }.map { it.kind }.distinct()
        return PackState.Ready(store.bytesOnDisk(id), missing.sumOf { it.bytes }, missing.map { it.kind }.distinct(), older = older)
    }

    private fun take(read: Map<String, PackState>) {
        for ((id, s) in read) {
            val now = states[id]
            if (now is PackState.Downloading || now is PackState.Failed || now is PackState.NotPublished) continue
            // what the last try said about the missing files stays while they are still the missing ones
            states[id] = if (now is PackState.Ready && s is PackState.Ready && s.missing == now.missing && s.missing.isNotEmpty()) {
                s.copy(notPublished = now.notPublished, error = now.error)
            } else {
                s
            }
        }
        publish()
    }

    private fun publish() {
        packs = catalog.packs.map {
            val want = wanted(it)
            PackRow(it.id, it.layouts, want.map { f -> f.kind }.distinct(), want.size, want.sumOf { f -> f.bytes }, want.sumOf { f -> f.unpackedBytes },
                states[it.id] ?: PackState.Missing,
                // the files to import, named only in the offline edition (none are listed in the standard edition's build)
                // (a file of an `older` line may also be the earlier release's version: the import accepts either)
                if (Edition.OFFLINE) want.map { f -> ReleaseFile(f.name, catalog.release, catalog.fallbackFor(f) ?: catalog.olderFor(f).firstOrNull()?.release) } else emptyList())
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
        val want = wanted(pack)
        // the files the layout asked for cannot do without (a Latin-letters layout: its table), else those of every layout;
        // the rest (the next-word table, the Latin-letters files for another layout) only adds and may be missing
        // the required files only the catalog's release has come first: when it is not published yet, the first of them is "not
        // found" before a file of the older release (its fallback) arrived, and nothing is left behind half installed
        val required = (if (thenAdd != null && thenAdd in pack.layouts) pack.neededFor(thenAdd) else pack.core).filter { it in want }
            .sortedBy { catalog.fallbackFor(it) != null }
        val optional = want - required.toSet()
        // a pack already there but for what a newer release added: only that is downloaded (the downloader skips the rest)
        val total = (states[id] as? PackState.Ready)?.update?.takeIf { it > 0 } ?: want.sumOf { it.bytes }
        states[id] = PackState.Downloading(0, total)
        publish()
        background.execute {
            synchronized(lock) { active = id }
            try {
                fetch(id, pack, required, optional, total, t, thenAdd)
            } finally {
                synchronized(lock) { active = null }
            }
        }
    }

    /**
     * The download of [pack], on [background]: the [required] files, then each [optional] one, then [thenAdd] switched on once
     * the required ones are on the phone and verified. Whether a release is published is decided per file: "not found" for a
     * file before a byte of it arrived means it is not published yet. For a required file that is [PackState.NotPublished] (a pack
     * that was usable stays [PackState.Ready], with the note), and the files this download brought are deleted again unless the
     * pack can type with them; for an optional file it is only noted ([PackState.Ready.notPublished]). Any other failure of an
     * optional file is noted too ([PackState.Ready.error]): the pack types without it and its layout is added.
     */
    private fun fetch(id: String, pack: LanguagePack, required: List<PackFile>, optional: List<PackFile>, total: Long, t: CancelToken, thenAdd: String?) {
        val before = pack.files.filter(store::inPlace).toSet()
        var arrived = false
        var fileArrived = false
        var fileStart = 0L
        var last = 0L
        var file: String? = null
        var shown = -1L
        var base = 0L
        var optionalNotPublished = false
        var optionalError: UpdateError? = null
        var requiredDone = false
        // the release did not have a required file (or it was not imported): what came instead is the older version
        var olderInstead: UpdateError? = null
        val onFile: (ModelFile) -> Unit = { f ->
            file = f.name
            fileArrived = false
            fileStart = last
            val name = f.name
            onMain { if (token === t) { states[id] = PackState.Downloading((states[id] as? PackState.Downloading)?.done ?: 0, total, name); publish() } }
        }
        val progress: (Long, Long) -> Unit = { done, _ ->
            last = done
            if (done > 0) arrived = true
            if (done > fileStart) fileArrived = true
            val all = (base + done).coerceAtMost(total)
            val permille = if (total > 0) all * 1000 / total else 0
            if (permille != shown) {
                shown = permille
                val name = file
                onMain { if (token === t) { states[id] = PackState.Downloading(all, total, name); publish() } }
            }
        }
        val result: PackState = try {
            val d = downloader(store.root, required.map(::modelFile))
            val todo = d.missing().sumOf { it.approxBytes }
            try {
                d.download(t, onFile, progress)
            } catch (e: UpdateException) {
                if (!olderInstead(e.error, fileArrived) || !fetchOlder(required, t, onFile, progress)) throw e
                olderInstead = e.error
            }
            requiredDone = true
            base += todo
            for (f in optional) {
                val one = downloader(store.root, listOf(modelFile(f)))
                if (one.missing().isEmpty()) continue
                last = 0L
                try {
                    one.download(t, onFile, progress)
                } catch (e: UpdateException) {
                    if (e.error.kind == ErrorKind.CANCELLED) throw e
                    // its older version, when the release does not have it and the phone has none
                    if (olderInstead(e.error, fileArrived)) runCatching { fetchOlder(listOf(f), t, onFile, progress) }.onFailure { if (t.isCancelled) throw it }
                    // a file only a newer release has, which is not published yet, or one that did not come: the pack types without it
                    if (TranslationModelsController.notPublished(e.error, true, fileArrived)) optionalNotPublished = true else optionalError = e.error
                }
                base += f.bytes
            }
            val instead = olderInstead
            if (store.usable(id) && required.all(store::usableFile)) {
                // with an older version instead, its update says why it did not come (not published yet, or not imported)
                val notPublished = optionalNotPublished || (instead != null && instead.kind != ErrorKind.NOT_IMPORTED)
                val error = optionalError ?: instead?.takeIf { it.kind == ErrorKind.NOT_IMPORTED }
                (stateOf(id) as? PackState.Ready)?.copy(notPublished = notPublished, error = error)
                    ?: PackState.Failed(UpdateError(ErrorKind.STORAGE, "verify"))
            } else {
                PackState.Failed(UpdateError(ErrorKind.STORAGE, "verify"))
            }
        } catch (e: UpdateException) {
            val usable = stateOf(id) as? PackState.Ready
            when {
                e.error.kind == ErrorKind.CANCELLED -> usable ?: PackState.Missing
                TranslationModelsController.notPublished(e.error, true, fileArrived) -> usable?.copy(notPublished = true) ?: PackState.NotPublished
                else -> usable?.copy(error = e.error) ?: PackState.Failed(e.error)
            }
        } catch (e: Throwable) {
            val error = UpdateError(if (t.isCancelled) ErrorKind.CANCELLED else ErrorKind.STORAGE, e.javaClass.simpleName)
            (stateOf(id) as? PackState.Ready)?.copy(error = error) ?: PackState.Failed(error)
        }
        if (result is PackState.NotPublished && arrived) {
            // a pack that cannot type keeps nothing of a release not published yet (a file another pack uses stays)
            val brought = pack.files.filter { it !in before && store.inPlace(it) }.map { it.localName }.toSet()
            if (brought.isNotEmpty()) synchronized(lock) { runCatching { store.remove(id, only = brought) } }
        }
        // what the layout needs came (an optional file that did not is only noted on the row)
        val came = requiredDone && !t.isCancelled && result is PackState.Ready && required.all(store::usableFile)
        // the keyboard lets go of what it read once the pack it can type with changed (not for a refused, unusable download)
        if (result is PackState.Ready && arrived) runCatching(onChanged)
        if (came) runCatching { onPublished(null) }
        if (result is PackState.NotPublished || (result is PackState.Ready && result.notPublished && !came)) runCatching { onPublished(catalog.release) }
        onMain {
            if (token === t) {
                token = null
                downloading = null
                states[id] = if (result is PackState.Failed && result.error.kind == ErrorKind.CANCELLED) PackState.Missing else result
                publish()
                // only now, with every file it needs on the phone and verified, is the layout added
                if (came && thenAdd != null && io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds.baseOf(thenAdd) in pack.layouts) runCatching { addLayout(thenAdd) }
            }
        }
    }

    /**
     * Whether [error] (for a file of the catalog's release) lets an older version come instead: "not found" before a byte of it
     * arrived (the release is not published yet), or a file not among the imported ones (the offline edition).
     */
    private fun olderInstead(error: UpdateError, arrived: Boolean): Boolean = olderDownloader != null &&
        (TranslationModelsController.notPublished(error, true, arrived) || error.kind == ErrorKind.NOT_IMPORTED)

    /**
     * The [files] not usable on the phone, each from where it can come while the catalog's release cannot give it: its older
     * version from that version's release (`older` lines, checked against the older pin), a file without one as before (the
     * catalog's release, or the release of its `fallback` line). False when a file has neither or did not come; a cancel is
     * thrown. An older version already on the phone is kept as it is.
     */
    private fun fetchOlder(files: List<PackFile>, t: CancelToken, onFile: (ModelFile) -> Unit, progress: (Long, Long) -> Unit): Boolean {
        val from = olderDownloader ?: return false
        val lacking = files.filterNot(store::usableFile)
        // nothing older can help: the error stays the catalog release's
        if (lacking.isNotEmpty() && lacking.none { catalog.olderFor(it).isNotEmpty() }) return false
        return try {
            for (f in files) {
                if (store.usableFile(f)) continue
                val older = catalog.olderFor(f).firstOrNull()
                if (older != null) from(older.release, store.root, listOf(olderFile(f, older))).download(t, onFile, progress)
                else downloader(store.root, listOf(modelFile(f))).download(t, onFile, progress)
            }
            files.all(store::usableFile)
        } catch (e: UpdateException) {
            if (e.error.kind == ErrorKind.CANCELLED) throw e
            false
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
        background.execute {
            runCatching { downloader(store.root, pack.files.map(::modelFile)).cleanPartials() }
            // a pack that was there before its update was cancelled is shown as there again
            val read = readAll()
            onMain { take(read) }
        }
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
        val s = states[id]
        if (s is PackState.Failed || s is PackState.NotPublished) {
            states[id] = PackState.Missing
            publish()
            refresh()
        } else if (s is PackState.Ready && (s.notPublished || s.error != null)) {
            states[id] = s.copy(notPublished = false, error = null)
            publish()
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

        /** The downloader's view of the older version [older] of [f]: its release name, the older pin and sizes. */
        fun olderFile(f: PackFile, older: io.github.namanwtf.kaon.langpacks.LanguagePackCatalog.Older): ModelFile = ModelFile(
            name = f.name,
            sha256 = older.sha256,
            approxBytes = older.bytes,
            maxBytes = older.bytes + SLACK,
            unpackTo = f.localName,
            maxUnpackedBytes = older.unpackedBytes,
            exactBytes = older.unpackedBytes,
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

        @Volatile
        private var translations: LanguagePacksController? = null

        /**
         * The downloads of "Kaon in <language>" (docs/TRANSLATIONS.md): the same machinery with their own catalog, folder and
         * releases ([UiPackSource]). A translation adds no layout; one that arrives or goes changes Kaon's texts
         * ([UiPacks.changed]: the settings and the keyboard show it at once).
         */
        fun ui(context: Context): LanguagePacksController = translations ?: synchronized(this) {
            translations ?: run {
                val app = context.applicationContext
                val main = Handler(Looper.getMainLooper())
                val store = UiPacks.store(app)
                val release = store.catalog.release
                LanguagePacksController(
                    store = store,
                    downloader = { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { UiPackSource.url(release, it) }) },
                    background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-ui-packs").apply { isDaemon = true } },
                    onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                    addLayout = {},
                    onChanged = UiPacks::changed,
                )
            }.also { translations = it }
        }

        private fun createPredictions(app: Context): LanguagePacksController =
            createOwn(PredictionPacks.store(app), PredictionPackSource::url, "prediction", PredictionPacks::changed)

        @Volatile
        private var emoji: LanguagePacksController? = null

        /**
         * The "Emoji in your languages" downloads (docs/EMOJI.md): the same machinery with their own catalog, folder and releases
         * ([EmojiPackSource]). A list adds no layout; one that arrives or goes makes the keyboard read its emoji data again
         * ([EmojiPacks.changed]).
         */
        fun emoji(context: Context): LanguagePacksController = emoji ?: synchronized(this) {
            emoji ?: createOwn(EmojiPacks.store(context.applicationContext), EmojiPackSource::url, "emoji", EmojiPacks::changed).also { emoji = it }
        }

        /** A download per language with its own catalog and releases, that adds no layout. */
        private fun createOwn(store: LanguagePackStore, url: (String, String) -> String, name: String, changed: () -> Unit): LanguagePacksController {
            val main = Handler(Looper.getMainLooper())
            val release = store.catalog.release
            return LanguagePacksController(
                store = store,
                downloader = { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { url(release, it) }) },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-$name-packs").apply { isDaemon = true } },
                disk = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-$name-files").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                addLayout = {},
                onChanged = changed,
                olderDownloader = { tag, dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { url(tag, it) }) },
            )
        }

        private fun create(app: Context): LanguagePacksController {
            val main = Handler(Looper.getMainLooper())
            val prefs = KaonPrefs.from(app)
            val store = LanguagePacks.store(app)
            val catalog = store.catalog
            val release = catalog.release
            val pins = catalog.packs.flatMap { it.files }.associateBy { it.name }
            return LanguagePacksController(
                store = store,
                downloader = { dir, files ->
                    ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { LanguagePackSource.url(release, it) },
                        fallbackUrl = { name -> pins[name]?.let(catalog::fallbackFor)?.let { LanguagePackSource.url(it, name) } })
                },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-language-packs").apply { isDaemon = true } },
                disk = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-language-files").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                addLayout = { layout -> if (layout !in prefs.enabledLayouts) prefs.enabledLayouts = prefs.enabledLayouts + layout },
                onChanged = LanguagePacks::changed,
                onPublished = { PackNotice.from(app, BuildConfig.VERSION_CODE).markUnpublished(it) },
                nextWords = { prefs.nextWordPackLanguages },
                olderDownloader = { tag, dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { LanguagePackSource.url(tag, it) }) },
            )
        }
    }
}
