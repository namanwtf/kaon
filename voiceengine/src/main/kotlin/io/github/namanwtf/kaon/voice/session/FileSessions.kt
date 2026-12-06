package io.github.namanwtf.kaon.voice.session

import io.github.namanwtf.kaon.voice.audio.LazyDetector
import io.github.namanwtf.kaon.voice.audio.MicCapture
import io.github.namanwtf.kaon.voice.audio.SpeechDetector
import io.github.namanwtf.kaon.voice.engine.ModelSource
import io.github.namanwtf.kaon.voice.engine.Recognizer
import io.github.namanwtf.kaon.voice.engine.SileroVad
import io.github.namanwtf.kaon.voice.engine.WhisperContext
import io.github.namanwtf.kaon.voice.text.DefaultDictationCleaner
import io.github.namanwtf.kaon.voice.text.DictationTextCleaner
import java.io.File

/**
 * A [DictationSession] whose models are plain files (the keyboard keeps them in its private no-backup folder after the
 * one-time download). Nothing native is touched here: the voice detector is opened on the capture thread at the first audio
 * ([LazyDetector]) and the speech model on the decode thread while the microphone already records, so the thread that starts
 * a dictation (the keyboard's main thread) never waits for a library or a model file. Both are freed when the session ends.
 */
object FileSessions {
    fun create(
        speech: File,
        vad: File?,
        config: SessionConfig,
        listener: SessionListener,
        cleaner: DictationTextCleaner = DefaultDictationCleaner(),
        audio: AudioSource = MicCapture(),
        cores: Int = Runtime.getRuntime().availableProcessors(),
        loadSpeech: (File) -> Recognizer? = { WhisperContext.load(ModelSource.File(it.path)) },
        loadVad: (File) -> SpeechDetector? = { SileroVad.load(ModelSource.File(it.path)) },
    ): DictationSession {
        val detector = LazyDetector(SileroVad.FRAME) { vad?.takeIf { it.isFile }?.let(loadVad) }
        return DictationSession(
            config = config.copy(threads = ThreadPolicy.resolve(config.threads, cores)),
            audio = audio,
            detector = detector,
            loadRecognizer = { if (speech.isFile) loadSpeech(speech) else null },
            cleaner = cleaner,
            listener = listener,
            onClose = { detector.close() },
        )
    }
}
