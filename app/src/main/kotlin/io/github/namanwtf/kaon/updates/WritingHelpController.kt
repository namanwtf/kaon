package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.ui.state.WritingHelpHost
import io.github.namanwtf.kaon.ui.state.WritingHelpState
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.WritingHelpSource
import io.github.namanwtf.kaon.writing.WritingFiles
import io.github.namanwtf.kaon.writing.WritingStore
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The one-time download of writing help (docs/WRITING_HELP.md): the model and this phone's engine, from Kaon's release named in
 * writing.tsv ([WritingHelpSource]), with the updater's [ModelDownloader] (in the offline edition: from the files the user picked,
 * [Transport]): HTTPS to the allowed hosts only, each file checked
 * against the SHA-256 compiled into the app before it is kept, an interrupted download continued on the next tap. One per
 * process, made by Settings, Writing help, never by the keyboard service. On its own thread, only after a tap: no service, no
 * job, nothing scheduled.
 *
 * The model's release is asked for its first byte before anything is downloaded ([ModelDownloader.probe]): a release that is
 * not published yet (HTTP 404) says so calmly ([WritingHelpState.NotPublished]) and leaves nothing behind. Then the engine
 * (a few MB), then the model.
 *
 * The model is the catalog's first, or its larger one when [select]ed (Settings, Writing help, Larger model): one is kept on the
 * phone, the other is deleted once a switch has arrived (a switch that stops keeps the model there).
 */
class WritingHelpController(
    private val store: WritingStore?,
    private val downloader: (dir: File, files: List<ModelFile>) -> ModelDownloader,
    private val background: Executor,
    private val onMain: (() -> Unit) -> Unit,
    override val supported: Boolean,
    /** Writing help arrived or went: the keyboard looks again at its next field. */
    private val onChanged: () -> Unit = {},
) : WritingHelpHost {

    override var state: WritingHelpState by mutableStateOf(WritingHelpState.Missing)
        private set

    override var modelMissing: Boolean by mutableStateOf(true)
        private set
    override var engineMissing: Boolean by mutableStateOf(true)
        private set

    private var token: CancelToken? = null

    /** The model Download fetches: the larger one or the first (follows the model on the phone, see [read]). */
    override var larger: Boolean by mutableStateOf(false)
        private set

    override val largerBytes: Long get() = store?.catalog?.larger?.bytes ?: 0L
    override val usingLarger: Boolean get() = store?.let { s -> s.catalog.larger != null && installed == s.catalog.larger } ?: false

    /** The model on the phone, as last read. */
    private var installed: io.github.namanwtf.kaon.writing.WritingModelPin? by mutableStateOf(null)

    private fun chosen(s: WritingStore) = (if (larger) s.catalog.larger else null) ?: s.catalog.model

    override fun select(larger: Boolean) {
        if (state.busy) return
        val s = store ?: return
        this.larger = larger && s.catalog.larger != null
        modelMissing = !s.modelInstalled(chosen(s))
    }

    override val abi: String get() = store?.engine?.pin?.abi.orEmpty()
    override val modelBytes: Long get() = store?.let { chosen(it).bytes } ?: 0L
    override val engineBytes: Long get() = store?.engine?.pin?.bytes ?: 0L
    override val downloadBytes: Long get() = (if (modelMissing) modelBytes else 0L) + (if (engineMissing) engineBytes else 0L)
    override val diskBytes: Long get() = modelBytes + engineBytes

    /** The offline edition only: the files still missing, named with their release for the confirmation (none in the standard edition). */
    override val releaseFiles: List<ReleaseFile>
        get() {
            val s = store ?: return emptyList()
            if (!Edition.OFFLINE) return emptyList()
            return listOfNotNull(
                chosen(s).name.takeIf { modelMissing },
                s.engine.pin?.name?.takeIf { engineMissing },
            ).map { ReleaseFile(it, s.catalog.release) }
        }

    init {
        read()
    }

    private fun read() {
        val s = store
        val on = s?.installedModel()
        installed = on
        larger = s != null && on != null && on == s.catalog.larger
        modelMissing = s == null || on == null
        engineMissing = s == null || !s.engine.installed()
        state = if (s != null && !modelMissing && !engineMissing) WritingHelpState.Ready(s.bytesOnDisk()) else WritingHelpState.Missing
    }

    override fun refresh() {
        if (state.busy || state is WritingHelpState.Failed || state is WritingHelpState.NotPublished) return
        // two small reads (the pin notes and the sizes): on the caller's thread, as when the screen first opens
        if (token == null) read()
    }

    private fun modelFile(s: WritingStore) = chosen(s).let {
        ModelFile(name = it.name, sha256 = it.sha256, approxBytes = it.bytes, maxBytes = it.bytes + SLACK, exactBytes = it.bytes)
    }

    private fun engineFile(s: WritingStore): ModelFile? = s.engine.pin?.let {
        ModelFile(name = it.name, sha256 = it.sha256, approxBytes = it.bytes, maxBytes = it.bytes + SLACK, exactBytes = it.bytes)
    }

    override fun download() {
        val s = store ?: return
        val engine = engineFile(s) ?: return
        if (!supported || state.busy) return
        val t = CancelToken()
        token = t
        state = WritingHelpState.Downloading(0, downloadBytes)
        background.execute {
            val result = fetch(s, engine, t)
            onMain {
                if (token === t) {
                    token = null
                    if (result is WritingHelpState.Ready) {
                        read()
                        runCatching(onChanged)
                    } else {
                        state = result
                    }
                }
            }
        }
    }

    private fun fetch(s: WritingStore, engine: ModelFile, t: CancelToken): WritingHelpState {
        val model = modelFile(s)
        val engineDl = downloader(s.engine.dir, listOf(engine))
        val modelDl = downloader(s.root, listOf(model))
        val withEngine = engineDl.missing().isNotEmpty()
        val withModel = modelDl.missing().isNotEmpty()
        val total = (if (withEngine) engine.approxBytes else 0L) + (if (withModel) model.approxBytes else 0L)
        var before = 0L
        var shown = -1L
        var file: String? = null
        var arrived = false
        fun report(done: Long) {
            if (done > 0) arrived = true
            val all = (before + done).coerceAtMost(total)
            val permille = if (total > 0) all * 1000 / total else 0
            if (permille != shown) {
                shown = permille
                val name = file
                onMain { if (token === t) state = WritingHelpState.Downloading(all, total, name) }
            }
        }
        fun starts(f: ModelFile) {
            file = f.name
        }
        return try {
            // the release asked first, for one byte of its first missing file: not published yet, nothing is downloaded
            (if (withModel) modelDl else engineDl).probe(t)
            if (withEngine) {
                engineDl.download(t, ::starts) { done, _ -> report(done) }
                // code is loaded from this file: no one may change it
                s.engine.file?.setReadOnly()
                before += engine.approxBytes
            }
            if (withModel) modelDl.download(t, ::starts) { done, _ -> report(done) }
            val pin = chosen(s)
            if (s.modelInstalled(pin) && s.engine.installed()) {
                // a switch arrived: the other model goes
                s.removeOtherModels(pin)
                WritingHelpState.Ready(s.bytesOnDisk())
            } else {
                WritingHelpState.Failed(UpdateError(ErrorKind.STORAGE, "verify"))
            }
        } catch (e: UpdateException) {
            when {
                e.error.kind == ErrorKind.CANCELLED -> WritingHelpState.Missing
                e.error.kind == ErrorKind.HTTP && e.error.detail == "404" && !arrived && before == 0L -> WritingHelpState.NotPublished
                else -> WritingHelpState.Failed(e.error)
            }
        } catch (e: Throwable) {
            WritingHelpState.Failed(UpdateError(if (t.isCancelled) ErrorKind.CANCELLED else ErrorKind.STORAGE, e.javaClass.simpleName))
        }
    }

    override fun cancel() {
        val t = token ?: return
        token = null
        t.cancel()
        state = WritingHelpState.Missing
        val s = store ?: return
        // the download thread deletes its part file when it sees the cancel; anything left is removed after it
        background.execute {
            runCatching { downloader(s.root, listOf(modelFile(s))).cleanPartials() }
            engineFile(s)?.let { f -> runCatching { downloader(s.engine.dir, listOf(f)).cleanPartials() } }
            onMain { if (token == null) read() }
        }
    }

    override fun remove() {
        cancel()
        val s = store ?: return
        background.execute {
            runCatching { s.remove() }
            runCatching(onChanged)
            onMain { if (token == null) read() }
        }
    }

    override fun dismiss() {
        if (state is WritingHelpState.Failed || state is WritingHelpState.NotPublished) read()
    }

    companion object {
        /** Room for a file that grew a little at its source; a bigger one is refused (and could not match its pin anyway). */
        private const val SLACK = 1L shl 20

        @Volatile
        private var instance: WritingHelpController? = null

        fun get(context: Context): WritingHelpController = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(app: Context): WritingHelpController {
            val main = Handler(Looper.getMainLooper())
            val supported = WritingFiles.supported(app)
            val store = WritingFiles.store(app).takeIf { supported && it.engine.pin != null }
            val release = io.github.namanwtf.kaon.writing.WritingCatalog.BUILT_IN.release
            return WritingHelpController(
                store = store,
                // the edition's transport: GitHub in the standard edition, the files the user picked in the offline edition
                downloader = { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { WritingHelpSource.url(release, it) }) },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-writing-help").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                supported = store != null,
                onChanged = WritingFiles::changed,
            )
        }
    }
}
