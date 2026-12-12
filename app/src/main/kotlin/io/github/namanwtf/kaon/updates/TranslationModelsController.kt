package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.translate.CatalogFile
import io.github.namanwtf.kaon.translate.ModelCatalog
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.translation.TranslationModels
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.ui.state.TranslationHost
import io.github.namanwtf.kaon.ui.state.TranslationLanguage
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.TranslationModelSource
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The downloads of translation's models, for Settings, Translation (docs/TRANSLATE.md). One per process, made by that screen,
 * never by the keyboard service: the keyboard only asks [TranslationModels] which languages are on the phone.
 *
 * A language is its two directions with English, three files each, from Kaon's release `translate-models-1` on github.com
 * ([TranslationModelSource]) with the updater's [ModelDownloader]: HTTPS to the allowed hosts only, each file checked against
 * the SHA-256 compiled into the app ([ModelCatalog]) before it is unpacked and kept, an interrupted download continued on the
 * next tap. One language at a time, on its own thread, only after a tap: no service, no job, nothing scheduled.
 */
class TranslationModelsController(
    private val store: ModelStore,
    private val catalog: ModelCatalog,
    private val downloader: (dir: File, files: List<ModelFile>) -> ModelDownloader,
    /** The downloads, one after the other. */
    private val background: Executor,
    private val onMain: (() -> Unit) -> Unit,
    override val supported: Boolean,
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

    private var token: CancelToken? = null
    private var downloading: String? = null

    init {
        for (l in catalog.languages) states[l.code] = LanguageModelState.Missing
        publish()
        disk.execute { val read = readAll(); onMain { take(read) } }
    }

    private fun readAll(): Map<String, LanguageModelState> = catalog.languages.associate { l ->
        l.code to if (store.languageInstalled(l.code)) LanguageModelState.Ready(store.bytesOnDisk(l.code)) else LanguageModelState.Missing
    }

    /** The disk's answer, for every language that is not being downloaded and shows no error. */
    private fun take(read: Map<String, LanguageModelState>) {
        for ((code, s) in read) {
            val now = states[code]
            if (now is LanguageModelState.Downloading || now is LanguageModelState.Failed || now is LanguageModelState.NotPublished) continue
            states[code] = s
        }
        publish()
    }

    private fun publish() {
        languages = catalog.languages.map { TranslationLanguage(it.code, it.downloadBytes, it.diskBytes, states[it.code] ?: LanguageModelState.Missing) }
    }

    override fun refresh() {
        disk.execute { val read = readAll(); onMain { take(read) } }
    }

    override fun download(code: String) {
        val lang = catalog.language(code) ?: return
        if (!supported || downloading != null) return
        val t = CancelToken()
        token = t
        downloading = code
        val total = lang.downloadBytes
        states[code] = LanguageModelState.Downloading(0, total)
        publish()
        background.execute {
            var shown = -1L
            var arrived = false
            // the language's very first file is the first one asked for: a 404 for it means the release is not there yet
            val first = lang.directions.first()
            val fromTheStart = downloader(store.dir(first.direction), first.files.map(::modelFile)).missing().firstOrNull()?.name ==
                first.files.first().name
            val result: LanguageModelState = try {
                var before = 0L
                for (m in lang.directions) {
                    val files = m.files.map(::modelFile)
                    downloader(store.dir(m.direction), files).download(t) { done, _ ->
                        if (done > 0) arrived = true
                        val all = (before + done).coerceAtMost(total)
                        val permille = if (total > 0) all * 1000 / total else 0
                        if (permille != shown) {
                            shown = permille
                            onMain { if (token === t) { states[code] = LanguageModelState.Downloading(all, total); publish() } }
                        }
                    }
                    before += m.downloadBytes
                }
                if (store.languageInstalled(code)) LanguageModelState.Ready(store.bytesOnDisk(code))
                else LanguageModelState.Failed(UpdateError(ErrorKind.STORAGE, "verify"))
            } catch (e: UpdateException) {
                when {
                    e.error.kind == ErrorKind.CANCELLED -> LanguageModelState.Missing
                    notPublished(e.error, fromTheStart, arrived) -> LanguageModelState.NotPublished
                    else -> LanguageModelState.Failed(e.error)
                }
            } catch (e: Throwable) {
                LanguageModelState.Failed(UpdateError(if (t.isCancelled) ErrorKind.CANCELLED else ErrorKind.STORAGE, e.javaClass.simpleName))
            }
            onMain {
                if (token === t) {
                    token = null
                    downloading = null
                    states[code] = if (result is LanguageModelState.Failed && result.error.kind == ErrorKind.CANCELLED) LanguageModelState.Missing else result
                    publish()
                    if (result is LanguageModelState.Ready) runCatching(onChanged)
                }
            }
        }
    }

    override fun cancel() {
        val t = token ?: return
        val code = downloading
        token = null
        downloading = null
        t.cancel()
        if (code != null) states[code] = LanguageModelState.Missing
        publish()
        // the download thread deletes its part file when it sees the cancel; anything left is removed after it
        val lang = code?.let(catalog::language) ?: return
        background.execute {
            for (m in lang.directions) runCatching { downloader(store.dir(m.direction), m.files.map(::modelFile)).cleanPartials() }
        }
    }

    override fun remove(code: String) {
        // the language being downloaded is deleted after its (cancelled) download has stopped writing; any other at once
        val after = if (downloading == code) background else disk
        if (downloading == code) cancel()
        after.execute {
            runCatching { store.remove(code) }
            runCatching(onChanged)
            val read = readAll()
            onMain { take(read) }
        }
    }

    override fun dismiss(code: String) {
        if (states[code] is LanguageModelState.Failed || states[code] is LanguageModelState.NotPublished) {
            states[code] = LanguageModelState.Missing
            publish()
            refresh()
        }
    }

    companion object {
        /**
         * The release has no files yet (it is not published): HTTP 404 for the language's first file, asked for first, before
         * a byte of it arrived. A 404 later on (one file missing from a release that exists) stays an error.
         */
        internal fun notPublished(error: UpdateError, firstFileFirst: Boolean, arrived: Boolean): Boolean =
            error.kind == ErrorKind.HTTP && error.detail == "404" && firstFileFirst && !arrived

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
            return TranslationModelsController(
                store = TranslationModels.store(app),
                catalog = ModelCatalog.BUILT_IN,
                downloader = { dir, files -> ModelDownloader(Fetcher(UrlConnectionClient()), dir, files, TranslationModelSource::url) },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-translate-models").apply { isDaemon = true } },
                disk = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-translate-files").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
                supported = TranslationModels.supported(),
                onChanged = TranslationModels::changed,
            )
        }
    }
}
