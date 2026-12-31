package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.dictation.VoiceReadiness
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.SpeechModelHost
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.VoiceModelSource
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The one-time download of voice typing's speech model, for the settings side (Settings, Voice typing, and the setup screen
 * the keyboard opens on the first mic tap). One per process, created by the first screen that asks, never by the keyboard
 * service: the keyboard only looks whether the verified file is in place ([VoiceModels.speechReady]).
 *
 * The download runs on its own thread only after a tap, and ends with it: no service, no job, nothing scheduled. If Android
 * ends the process meanwhile, the part downloaded so far stays in the private folder and the next tap continues it.
 */
class SpeechModelController(
    private val models: VoiceModels,
    private val downloader: () -> ModelDownloader,
    private val background: Executor,
    private val onMain: (() -> Unit) -> Unit,
    /** The model was downloaded and verified: the mic key goes back to the built-in voice typing (see [create]). */
    private val onReady: () -> Unit = {},
    /** The model files were removed (Settings, Voice typing): the mic key asks for the download again. */
    private val onRemoved: () -> Unit = {},
    /** Which model this controller downloads: the base one (the default) or the more accurate one ([accurate]). */
    private val ready: () -> Boolean = { models.speechReady },
    private val bytes: () -> Long = { models.bytesOnDisk() },
    private val delete: () -> Unit = { models.remove() },
) : SpeechModelHost {

    override var state: SpeechModelState by mutableStateOf(readState())
        private set

    private var token: CancelToken? = null

    private fun readState(): SpeechModelState =
        if (ready()) SpeechModelState.Ready(bytes()) else SpeechModelState.Missing

    override fun refresh() {
        if (state.busy || state is SpeechModelState.Failed) return
        state = readState()
    }

    override fun download() {
        if (state.busy) return
        val t = CancelToken()
        token = t
        state = SpeechModelState.Downloading(0, 0)
        background.execute {
            var shown = -1
            val result: SpeechModelState = try {
                downloader().download(t) { done, all ->
                    // a few hundred updates at most, not one per buffer
                    val permille = if (all > 0) (done * 1000 / all).toInt() else 0
                    if (permille != shown) {
                        shown = permille
                        onMain { if (token === t) state = SpeechModelState.Downloading(done, all) }
                    }
                }
                SpeechModelState.Ready(bytes())
            } catch (e: UpdateException) {
                if (e.error.kind == ErrorKind.CANCELLED) SpeechModelState.Missing else SpeechModelState.Failed(e.error)
            } catch (e: Throwable) {
                SpeechModelState.Failed(UpdateError(if (t.isCancelled) ErrorKind.CANCELLED else ErrorKind.STORAGE, e.javaClass.simpleName))
            }
            onMain {
                if (token === t) {
                    token = null
                    state = if (result is SpeechModelState.Failed && result.error.kind == ErrorKind.CANCELLED) SpeechModelState.Missing else result
                    if (result is SpeechModelState.Ready) runCatching(onReady)
                }
            }
        }
    }

    override fun cancel() {
        val t = token ?: return
        token = null
        t.cancel()
        state = SpeechModelState.Missing
        // the download thread deletes its part file when it sees the cancel; anything left is removed after it
        background.execute { runCatching { downloader().cleanPartials() } }
    }

    override fun remove() {
        cancel()
        background.execute {
            runCatching { delete() }
            runCatching(onRemoved)
            onMain { if (token == null) state = readState() }
        }
    }

    override fun dismiss() {
        if (state is SpeechModelState.Failed) state = readState()
    }

    companion object {
        @Volatile
        private var instance: SpeechModelController? = null

        @Volatile
        private var accurateInstance: SpeechModelController? = null

        fun get(context: Context): SpeechModelController = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        /**
         * The download of the optional, more accurate speech model ("More accurate voice", Settings, Voice typing): the same
         * steps on a tap, into its own folder ([VoiceModels.accurateDir]), from the release its catalog names. Until that release
         * is published the tap's download answers HTTP 404, and the screen says it is not available yet. The offline edition
         * imports the same file from the files the user picked ([Transport]), checked against the same pin. The keyboard needs no
         * word of it: each dictation looks whether the verified file is there, right before it loads a model.
         */
        fun accurate(context: Context): SpeechModelController = accurateInstance ?: synchronized(this) {
            accurateInstance ?: createAccurate(context.applicationContext).also { accurateInstance = it }
        }

        private fun createAccurate(app: Context): SpeechModelController {
            val models = VoiceModels(app)
            val main = mainThread()
            // the base model's card and "What's downloaded" count this folder too (removing the base model removes it)
            val baseChanged = { main { get(app).refresh() } }
            return SpeechModelController(
                models = models,
                downloader = {
                    val files = VoiceModelSource.accurate(VoiceModels.ACCURATE_FILE, VoiceModels.ACCURATE_SHA256, VoiceModels.ACCURATE_BYTES)
                    // the edition's transport: GitHub in the standard edition, the files the user picked in the offline edition
                    ModelDownloader(Fetcher(Transport.forFiles(files)), models.accurateDir, files,
                        url = { VoiceModelSource.accurateUrl(VoiceModels.ACCURATE_TAG, it) })
                },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-accurate-voice").apply { isDaemon = true } },
                onMain = main,
                onReady = baseChanged,
                onRemoved = baseChanged,
                ready = { models.accurateReady },
                bytes = { models.accurateBytesOnDisk() },
                delete = { models.removeAccurate() },
            )
        }

        private fun create(app: Context): SpeechModelController {
            val models = VoiceModels(app)
            return SpeechModelController(
                models = models,
                downloader = {
                    val files = VoiceModelSource.files(VoiceModels.SPEECH_SHA256, VoiceModels.VAD_SHA256)
                    ModelDownloader(Fetcher(Transport.forFiles(files)), models.dir, files)
                },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-speech-model").apply { isDaemon = true } },
                onMain = mainThread(),
                onReady = { downloaded(app) },
                onRemoved = {
                    removed()
                    accurateInstance?.let { a -> mainThread()(a::refresh) }
                    SpeechPackController.refreshAll()
                },
            )
        }

        /**
         * The model was downloaded and verified in this process: "Use the Kaon Voice app for now" ends, and a keyboard that is
         * shown sees the model at its next mic tap (no new field needed).
         */
        internal fun downloaded(app: Context) {
            KaonPrefs.from(app).voiceUseAddon = false
            VoiceReadiness.modelChanged(true)
        }

        /** The model was removed in this process: the mic key asks for the download again at once. */
        internal fun removed() = VoiceReadiness.modelChanged(false)

        private fun mainThread(): (() -> Unit) -> Unit {
            val main = Handler(Looper.getMainLooper())
            return { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }
        }
    }
}
