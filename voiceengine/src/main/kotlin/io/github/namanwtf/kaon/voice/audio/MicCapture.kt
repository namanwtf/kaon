package io.github.namanwtf.kaon.voice.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.namanwtf.kaon.voice.session.AudioSource

/**
 * 16 kHz mono microphone capture. The only wake-lock-like thing in the add-on is this open [AudioRecord];
 * it is created in [start] and released in [stop], so the microphone (and the system's mic indicator) is on
 * only while a dictation is running.
 */
class MicCapture : AudioSource {
    @Volatile private var record: AudioRecord? = null
    private var floatMode = true
    private var shorts = ShortArray(0)

    @Suppress("MissingPermission") // RECORD_AUDIO is checked by the caller; SecurityException is handled below
    override fun start(): Boolean {
        record = create(AudioFormat.ENCODING_PCM_FLOAT)?.also { floatMode = true }
            ?: create(AudioFormat.ENCODING_PCM_16BIT)?.also { floatMode = false }
        val r = record ?: return false
        return try {
            r.startRecording()
            r.recordingState == AudioRecord.RECORDSTATE_RECORDING
        } catch (e: IllegalStateException) {
            stop()
            false
        }
    }

    @Suppress("MissingPermission")
    private fun create(encoding: Int): AudioRecord? {
        val bytesPerSample = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, encoding)
        if (min <= 0) return null
        // About one second of buffer: absorbs a busy moment of the capture thread without overruns.
        val size = maxOf(min, SAMPLE_RATE * bytesPerSample)
        return try {
            // VOICE_RECOGNITION: the source Android documents for speech recognition. By the compatibility rules it comes without
            // the phone's automatic gain and noise suppression, and nothing about it changes the phone's audio routing or mode
            // (VOICE_COMMUNICATION would). Its level is the true level, so a voice at arm's length is quiet: SpeechGain lifts it,
            // in software, and the platform's AutomaticGainControl effect is not added on top (two gain loops in a row pump).
            val r = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(encoding)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(size)
                .build()
            if (r.state == AudioRecord.STATE_INITIALIZED) r else { r.release(); null }
        } catch (e: UnsupportedOperationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }

    override fun read(buffer: FloatArray, count: Int): Int {
        val r = record ?: return -1
        if (floatMode) return r.read(buffer, 0, count, AudioRecord.READ_BLOCKING)
        if (shorts.size < count) shorts = ShortArray(count)
        val n = r.read(shorts, 0, count, AudioRecord.READ_BLOCKING)
        for (i in 0 until n) buffer[i] = shorts[i] / 32768f
        return n
    }

    /** Makes a blocked [read] return (from any thread) without releasing the device; [stop] releases it. */
    override fun abort() {
        val r = record ?: return
        try { r.stop() } catch (_: IllegalStateException) {}
    }

    @Synchronized
    override fun stop() {
        val r = record ?: return
        record = null
        try { r.stop() } catch (_: IllegalStateException) {}
        r.release()
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
    }
}
