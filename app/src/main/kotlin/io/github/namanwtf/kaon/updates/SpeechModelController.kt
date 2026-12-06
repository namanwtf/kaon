package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.SpeechModelHost
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.UrlConnectionClient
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
) : SpeechModelHost {

    override var state: SpeechModelState by mutableStateOf(readState())
        private set

    private var token: CancelToken? = null

    private fun readState(): SpeechModelState =
        if (models.speechReady) SpeechModelState.Ready(models.bytesOnDisk()) else SpeechModelState.Missing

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
                SpeechModelState.Ready(models.bytesOnDisk())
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
            runCatching { models.remove() }
            onMain { if (token == null) state = readState() }
        }
    }

    override fun dismiss() {
        if (state is SpeechModelState.Failed) state = readState()
    }

    companion object {
        @Volatile
        private var instance: SpeechModelController? = null

        fun get(context: Context): SpeechModelController = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(app: Context): SpeechModelController {
            val models = VoiceModels(app)
            return SpeechModelController(
                models = models,
                downloader = {
                    ModelDownloader(
                        Fetcher(UrlConnectionClient()),
                        models.dir,
                        VoiceModelSource.files(VoiceModels.SPEECH_SHA256, VoiceModels.VAD_SHA256),
                    )
                },
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-speech-model").apply { isDaemon = true } },
                onMain = mainThread(),
                // "Use the Kaon Voice app for now" ends once the model is here
                onReady = { KaonPrefs.from(app).voiceUseAddon = false },
            )
        }

        private fun mainThread(): (() -> Unit) -> Unit {
            val main = Handler(Looper.getMainLooper())
            return { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }
        }
    }
}
