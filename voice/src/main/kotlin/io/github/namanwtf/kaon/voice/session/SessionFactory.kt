package io.github.namanwtf.kaon.voice.session

import android.content.Context
import io.github.namanwtf.kaon.voice.audio.EnergyVad
import io.github.namanwtf.kaon.voice.audio.MicCapture
import io.github.namanwtf.kaon.voice.engine.SileroVad
import io.github.namanwtf.kaon.voice.engine.WhisperContext
import io.github.namanwtf.kaon.voice.model.ModelStore
import io.github.namanwtf.kaon.voice.text.DefaultDictationCleaner
import io.github.namanwtf.kaon.voice.text.DictationTextCleaner

/** Wires a [DictationSession] to the real microphone, the bundled/imported models and the text cleaner. */
object SessionFactory {

    /** Returns null when no speech model is installed. */
    fun create(
        context: Context,
        config: SessionConfig,
        listener: SessionListener,
        cleaner: DictationTextCleaner = DefaultDictationCleaner(),
    ): DictationSession? {
        val store = ModelStore(context.applicationContext)
        val speech = store.speechSource() ?: return null
        val vad: SileroVad? = store.vadSource()?.let { SileroVad.load(it) }
        val threads = ThreadPolicy.resolve(config.threads, Runtime.getRuntime().availableProcessors())
        return DictationSession(
            config = config.copy(threads = threads),
            audio = MicCapture(),
            detector = vad ?: EnergyVad(),
            // The model is loaded on the session's decode thread, after the microphone is already recording.
            loadRecognizer = { WhisperContext.load(speech) },
            cleaner = cleaner,
            listener = listener,
            onClose = { vad?.close() },
        )
    }
}
