package io.github.namanwtf.kaon.updates

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.keyboard.stickers.StickerFiles
import io.github.namanwtf.kaon.keyboard.stickers.StickerImport
import io.github.namanwtf.kaon.keyboard.stickers.StickerPack
import io.github.namanwtf.kaon.keyboard.stickers.StickerPins
import io.github.namanwtf.kaon.keyboard.stickers.StickerThumbs
import io.github.namanwtf.kaon.ui.state.AddResult
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.ui.state.StickersHost
import io.github.namanwtf.kaon.ui.state.WritingHelpState
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.StickersSource
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Settings, Stickers (docs/STICKERS.md): the one-time download of the sticker pack, from Kaon's release named in stickers.tsv
 * ([StickersSource]), with the updater's [ModelDownloader] (in the offline edition: from the file the user picked), checked
 * against the SHA-256 compiled into the app and then unpacked ([StickerPack]); and the user's own stickers ([StickerImport]).
 * One per process, made by Settings, never by the keyboard service; on its own thread, only after a tap: no service, no job,
 * nothing scheduled. A release that is not published yet (HTTP 404 on the first byte) says so calmly and leaves nothing behind.
 */
class StickersController(
    private val filesDir: File,
    private val pins: StickerPins?,
    private val downloader: (dir: File, files: List<ModelFile>) -> ModelDownloader,
    private val resolver: ContentResolver?,
    private val background: Executor,
    private val onMain: (() -> Unit) -> Unit,
) : StickersHost {

    override var state: WritingHelpState by mutableStateOf(WritingHelpState.Missing)
        private set
    override var own: List<File> by mutableStateOf(emptyList())
        private set
    override var adding: Boolean by mutableStateOf(false)
        private set
    override var added: AddResult? by mutableStateOf(null)
        private set

    private var token: CancelToken? = null

    override val packBytes: Long get() = pins?.bytes ?: 0L
    override val packCount: Int get() = pins?.count ?: 0

    override val releaseFiles: List<ReleaseFile>
        get() {
            val p = pins ?: return emptyList()
            if (!Edition.OFFLINE || state is WritingHelpState.Ready) return emptyList()
            return listOf(ReleaseFile(p.name, p.release))
        }

    init {
        read()
    }

    /** Two small directory reads: on the caller's thread, as when the screen first opens. */
    private fun read() {
        state = if (StickerFiles.packInstalled(filesDir)) WritingHelpState.Ready(StickerPack.bytes(filesDir)) else WritingHelpState.Missing
        own = StickerFiles.ownFiles(filesDir)
    }

    override fun refresh() {
        if (state.busy || state is WritingHelpState.Failed || state is WritingHelpState.NotPublished) {
            own = StickerFiles.ownFiles(filesDir)
            return
        }
        if (token == null) read()
    }

    private fun packFile(p: StickerPins) =
        ModelFile(name = p.name, sha256 = p.sha256, approxBytes = p.bytes, maxBytes = p.bytes + SLACK, exactBytes = p.bytes)

    override fun download() {
        val p = pins ?: return
        if (state.busy) return
        val t = CancelToken()
        token = t
        state = WritingHelpState.Downloading(0, p.bytes)
        background.execute {
            val result = fetch(p, t)
            onMain {
                if (token === t) {
                    token = null
                    if (result is WritingHelpState.Ready) read() else state = result
                }
            }
        }
    }

    private fun fetch(p: StickerPins, t: CancelToken): WritingHelpState {
        val dir = StickerFiles.download(filesDir)
        val file = packFile(p)
        val dl = downloader(dir, listOf(file))
        var arrived = false
        var shown = -1L
        return try {
            if (dl.missing().isNotEmpty()) {
                dl.probe(t)
                dl.download(t) { done, total ->
                    if (done > 0) arrived = true
                    val permille = if (total > 0) done * 1000 / total else 0
                    if (permille != shown) {
                        shown = permille
                        onMain { if (token === t) state = WritingHelpState.Downloading(done, total, p.name) }
                    }
                }
            }
            t.throwIfCancelled()
            if (StickerPack.install(File(dir, p.name), filesDir, p.sha256)) {
                dir.deleteRecursively() // the pin note and anything else of the download
                WritingHelpState.Ready(StickerPack.bytes(filesDir))
            } else {
                dir.deleteRecursively()
                WritingHelpState.Failed(UpdateError(ErrorKind.STORAGE, "unpack"))
            }
        } catch (e: UpdateException) {
            when {
                e.error.kind == ErrorKind.CANCELLED -> WritingHelpState.Missing
                e.error.kind == ErrorKind.HTTP && e.error.detail == "404" && !arrived -> WritingHelpState.NotPublished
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
        val p = pins ?: return
        background.execute {
            runCatching { downloader(StickerFiles.download(filesDir), listOf(packFile(p))).cleanPartials() }
            onMain { if (token == null) read() }
        }
    }

    override fun remove() {
        cancel()
        background.execute {
            runCatching { StickerPack.remove(filesDir) }
            onMain { if (token == null) read() }
        }
    }

    override fun dismiss() {
        if (state is WritingHelpState.Failed || state is WritingHelpState.NotPublished) read()
    }

    override fun addOwn(uris: List<Uri>) {
        val r = resolver ?: return
        if (uris.isEmpty() || adding) return
        adding = true
        added = null
        background.execute {
            var ok = 0
            var bad = 0
            var full = 0
            for (u in uris) {
                when (runCatching { StickerImport.add({ r.openInputStream(u) ?: throw java.io.IOException("no stream") }, filesDir) }
                    .getOrDefault(StickerImport.Result.UNREADABLE)) {
                    StickerImport.Result.ADDED -> ok++
                    StickerImport.Result.UNREADABLE -> bad++
                    StickerImport.Result.FULL -> full++
                }
            }
            val list = StickerFiles.ownFiles(filesDir)
            onMain {
                adding = false
                added = AddResult(ok, bad, full)
                own = list
            }
        }
    }

    override fun removeOwn(file: File) {
        background.execute {
            StickerImport.remove(file, filesDir)
            val list = StickerFiles.ownFiles(filesDir)
            onMain {
                own = list
                added = null
            }
        }
    }

    override fun thumbnail(file: File, px: Int): android.graphics.Bitmap? = StickerThumbs.decode(file, px)

    companion object {
        private const val SLACK = 1L shl 20

        @Volatile
        private var instance: StickersController? = null

        fun get(context: Context): StickersController = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        /** The pins compiled into the app, or null when this build has none. */
        fun pins(context: Context): StickerPins? =
            runCatching { context.assets.open(StickerPins.ASSET).use { StickerPins.parse(it) } }.getOrNull()

        private fun create(app: Context): StickersController {
            val main = Handler(Looper.getMainLooper())
            val pins = pins(app)
            val release = pins?.release ?: "stickers-1"
            return StickersController(
                filesDir = io.github.namanwtf.kaon.directboot.AppStorage.filesDir(app),
                pins = pins,
                // the edition's transport: GitHub in the standard edition, the files the user picked in the offline edition
                downloader = { dir, files -> ModelDownloader(Fetcher(Transport.forFiles(files)), dir, files, { StickersSource.url(release, it) }) },
                resolver = app.contentResolver,
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-stickers").apply { isDaemon = true } },
                onMain = { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) },
            )
        }
    }
}
