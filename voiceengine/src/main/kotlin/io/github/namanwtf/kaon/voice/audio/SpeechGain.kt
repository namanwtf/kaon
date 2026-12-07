package io.github.namanwtf.kaon.voice.audio

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * "Hear quieter speech": a small automatic gain for the microphone's samples, applied to each captured chunk before the
 * voice detector, the level meter and the utterance buffer see it.
 *
 * Why: the microphone is opened with Android's `VOICE_RECOGNITION` source, which the Android compatibility rules want
 * unprocessed (no automatic gain, no noise suppression) and calibrated so that a loud 90 dB SPL tone reads about -22 dBFS
 * (RMS 0.076). A voice at arm's length is around 60-65 dB SPL at the phone, so it arrives at RMS 0.002-0.005: under the
 * energy detector's fixed minimum (0.01) and far below what the speech detector and the model were made for.
 *
 * How, per frame of [frameSize] samples (32 ms), with no allocation:
 *  - a noise floor: the quietest frame RMS of the last 1.5 s or so (the minimum over eight blocks of six frames), so it
 *    follows a quieter room at once and a steadily louder one within 1.5 s. Digital silence (a microphone that is still
 *    starting delivers exact zeros) tells nothing about the room and is left out;
 *  - a background: the level a fifth of the frames of the last 2 s stay under. A voice's pauses bring it down to the room;
 *    several people talking at once, or a crowd on a TV, keep it up near their own level;
 *  - a speech level: the median of the last [SPEECH_PEAKS] syllable peaks, so one loud syllable (a cough, a door, the phone
 *    put down) moves it not at all and a voice that changes level is followed within three syllables. A syllable is a run of frames that
 *    stand clearly above the floor ([VOICED_SNR], about 10 dB) and above an absolute minimum ([MIN_VOICED]), that is followed
 *    within [DIP_FRAMES] frames (0.5 s) by a frame at least 6 dB below its peak ([DIP]), and whose peak stands about 10 dB
 *    above the background ([SYLLABLE_SNR]). Speech rises and falls several times a second, a steady noise does not, so a
 *    noise that switches on (a fan) is never taken for a voice; the murmur of many voices does not stand out of its own
 *    background, so it is not either. Pauses and steady noise leave the speech level alone, so they never raise the gain;
 *  - the room's level: the average RMS of the frames that are not clearly above the floor (pauses, breaths, steady noise),
 *    and of the frames of a voiced run that has not dipped for half a second (a noise that switched on, before the floor
 *    has caught up with it);
 *  - a gain that brings that speech level to [TARGET] (the level of the calibration tone above, a loud close voice), never
 *    below 1 (loud and close speech passes untouched, sample for sample), never above [MAX_GAIN] (+24 dB), never so high that
 *    the room would come out above [NOISE_CEILING] (so the pauses are never pumped up towards speech) and never so high that
 *    the frame's peak would pass [PEAK_CEILING];
 *  - a voiced run as long as any syllable ([HOLD_FRAMES], 0.38 s) that has not dipped is held to [NOISE_CEILING] as well,
 *    from that frame on: a noise that switches on just after the user spoke is lifted for that long, and the gain is down
 *    within four more frames (at [FALL] per frame), so about half a second in all;
 *  - the gain moves by at most [RISE] per frame up and [FALL] per frame down, interpolated sample by sample across the frame,
 *    so there is no zipper noise; whatever a sample still overshoots goes through a soft limiter (never louder than 1, never
 *    quieter than the sample was before the gain).
 *
 * It also records, per frame of the last chunk, the level before the gain, the gain, and any syllable it confirmed with
 * where that syllable began, for [TalkerGate], which keeps what the gain lifted from starting or holding open an utterance
 * that is not the user's.
 *
 * Before the first syllable the gain is exactly 1. Nothing is stored: the state is a handful of numbers, gone with the
 * dictation.
 */
class SpeechGain(
    private val frameSize: Int = 512,
    /** The highest gain ([MAX_GAIN]; other values only to measure the choice). */
    private val maxGain: Float = MAX_GAIN,
    /** How far above the background a syllable must peak to count ([SYLLABLE_SNR]; other values only to measure). */
    private val syllableSnr: Float = SYLLABLE_SNR,
    /** Voiced frames without a dip after which the gain is held down ([HOLD_FRAMES]; other values only to measure). */
    private val holdFrames: Int = HOLD_FRAMES,
) {
    /** The gain at the end of the last frame processed. */
    var gain: Float = 1f
        private set

    /** The noise floor estimate (frame RMS), or a negative number before the first frame that is not digital silence. */
    var noiseFloor: Float = -1f
        private set

    /** The speech level estimate (the median of the last syllables' loudest frame RMS), 0 until the first syllable. */
    var speechLevel: Float = 0f
        private set

    /** The room's level: the average RMS of the frames that are not voiced, or a negative number before the first one. */
    var roomLevel: Float = -1f
        private set

    // the syllable being followed: its loudest frame so far (0 = none) and its age in frames
    private var syllablePeak = 0f
    private var syllableAge = 0
    // after a syllable is confirmed its falling edge is not the start of the next one: that starts when the level rises again
    private var falling = false
    private var lastRms = 0f

    // voiced frames since the last dip (or since the last frame that was not voiced): speech dips every syllable, a noise does not
    private var voicedRun = 0

    // what each frame of the last process() call was before the gain, and the syllable confirmed at it (0: none), for TalkerGate
    private var levels = FloatArray(16)
    private var gains = FloatArray(16)
    private var syllables = FloatArray(16)
    private var onsets = IntArray(16)
    private var clarities = FloatArray(16)

    // the last SPEECH_PEAKS syllable peaks (a ring) and a scratch copy to sort for their median
    private val speechPeaks = FloatArray(SPEECH_PEAKS)
    private val sortedPeaks = FloatArray(SPEECH_PEAKS)
    private var speechPeakCount = 0
    private var speechPeakNext = 0

    /** Frames in the last [process] call. */
    var frames = 0
        private set

    /** Frame [k] of the last [process] call: its RMS before the gain. */
    fun frameLevel(k: Int): Float = levels[k]

    /** Frame [k] of the last [process] call: the highest gain applied to it (1: untouched). */
    fun frameGain(k: Int): Float = gains[k]

    /** Frame [k] of the last [process] call: the peak (RMS before the gain) of a syllable confirmed at it, or 0. */
    fun frameSyllable(k: Int): Float = syllables[k]

    /** Frame [k] of the last [process] call: for a syllable confirmed at it, how many frames before it the syllable began. */
    fun frameSyllableOnset(k: Int): Int = onsets[k]

    /** Frame [k] of the last [process] call: for a syllable confirmed at it, its peak over the background (a ratio). */
    fun frameSyllableClarity(k: Int): Float = clarities[k]

    /** Adds a syllable peak and returns the median of the last [SPEECH_PEAKS] (the lower middle one of an even count). */
    private fun speechPeak(p: Float): Float {
        speechPeaks[speechPeakNext] = p
        speechPeakNext = (speechPeakNext + 1) % SPEECH_PEAKS
        if (speechPeakCount < SPEECH_PEAKS) speechPeakCount++
        val n = speechPeakCount
        for (i in 0 until n) { // insertion sort of at most five numbers
            val v = speechPeaks[i]
            var j = i - 1
            while (j >= 0 && sortedPeaks[j] > v) { sortedPeaks[j + 1] = sortedPeaks[j]; j-- }
            sortedPeaks[j + 1] = v
        }
        return sortedPeaks[(n - 1) / 2]
    }

    // the background: the last BACKGROUND_FRAMES frame levels (a ring), and a scratch copy to find their lower quantile
    private val recent = FloatArray(BACKGROUND_FRAMES)
    private val scratch = FloatArray(BACKGROUND_FRAMES)
    private var recentCount = 0
    private var recentNext = 0

    /**
     * The background a syllable must stand out of: the level that a fifth of the last 2 s of frames stay under. Pauses
     * between a voice's syllables and words bring it down to the room; the murmur of several people talking, or a TV, keeps
     * it up near their own level (they never all pause at once), so their syllables do not stand out of it.
     */
    private fun background(): Float {
        val n = recentCount
        if (n == 0) return 0f
        System.arraycopy(recent, 0, scratch, 0, n)
        val k = (n * BACKGROUND_QUANTILE).toInt().coerceAtMost(n - 1)
        // quickselect of the k-th smallest, in place in the scratch copy
        var lo = 0
        var hi = n - 1
        while (lo < hi) {
            val pivot = scratch[(lo + hi) ushr 1]
            var i = lo
            var j = hi
            while (i <= j) {
                while (scratch[i] < pivot) i++
                while (scratch[j] > pivot) j--
                if (i <= j) {
                    val t = scratch[i]; scratch[i] = scratch[j]; scratch[j] = t
                    i++
                    j--
                }
            }
            if (k <= j) hi = j else if (k >= i) lo = i else break
        }
        return scratch[k]
    }

    private fun remember(rms: Float) {
        if (rms < DIGITAL_SILENCE) return
        recent[recentNext] = rms
        recentNext = (recentNext + 1) % BACKGROUND_FRAMES
        if (recentCount < BACKGROUND_FRAMES) recentCount++
    }

    // the noise floor's minimum statistics: the quietest frame of each of the last BLOCKS blocks, and of the current one
    private val blockMin = FloatArray(BLOCKS)
    private var blocks = 0
    private var nextBlock = 0
    private var currentMin = Float.MAX_VALUE
    private var currentFrames = 0

    fun reset() {
        gain = 1f
        noiseFloor = -1f
        speechLevel = 0f
        roomLevel = -1f
        syllablePeak = 0f
        syllableAge = 0
        falling = false
        lastRms = 0f
        voicedRun = 0
        frames = 0
        speechPeakCount = 0
        speechPeakNext = 0
        recentCount = 0
        recentNext = 0
        blocks = 0
        nextBlock = 0
        currentMin = Float.MAX_VALUE
        currentFrames = 0
    }

    private fun updateFloor(rms: Float) {
        if (rms < DIGITAL_SILENCE) return
        if (rms < currentMin) currentMin = rms
        var floor = currentMin
        for (b in 0 until blocks) if (blockMin[b] < floor) floor = blockMin[b]
        noiseFloor = floor
        if (++currentFrames == BLOCK_FRAMES) {
            blockMin[nextBlock] = currentMin
            nextBlock = (nextBlock + 1) % BLOCKS
            if (blocks < BLOCKS) blocks++
            currentMin = Float.MAX_VALUE
            currentFrames = 0
        }
    }

    /** Applies the gain to the first [count] samples of [pcm], in place. */
    fun process(pcm: FloatArray, count: Int) {
        val need = (count + frameSize - 1) / frameSize
        if (need > levels.size) { // only for a chunk larger than any before; the session's are always 4 frames
            levels = FloatArray(need)
            gains = FloatArray(need)
            syllables = FloatArray(need)
            onsets = IntArray(need)
            clarities = FloatArray(need)
        }
        frames = 0
        var base = 0
        while (base < count) {
            val n = minOf(frameSize, count - base)
            processFrame(pcm, base, n, frames++)
            base += n
        }
    }

    private fun processFrame(pcm: FloatArray, base: Int, n: Int, k: Int) {
        var sum = 0.0
        var peak = 0f
        for (i in base until base + n) {
            val s = pcm[i]
            sum += s * s
            val a = abs(s)
            if (a > peak) peak = a
        }
        val rms = sqrt(sum / n).toFloat()

        levels[k] = rms
        syllables[k] = 0f
        onsets[k] = 0
        clarities[k] = 0f
        updateFloor(rms)
        val f = maxOf(noiseFloor, FLOOR_MIN)
        val voiced = noiseFloor >= 0f && rms >= MIN_VOICED && rms >= f * VOICED_SNR
        if (syllablePeak > 0f) {
            syllableAge++
            if (rms <= syllablePeak * DIP) {
                // it fell again: a syllable, not a noise that switched on
                val p = syllablePeak
                val b = background()
                if (p >= f * VOICED_SNR && p >= b * syllableSnr) {
                    // and it stood clearly out of the room: a voice near enough, not the murmur of others further away
                    speechLevel = speechPeak(p)
                    syllables[k] = p
                    onsets[k] = syllableAge
                    clarities[k] = p / maxOf(b, FLOOR_MIN)
                }
                syllablePeak = 0f
                falling = true
                voicedRun = 0
            } else if (syllableAge > DIP_FRAMES) {
                syllablePeak = 0f // no fall within half a second: steady, not speech
            }
        }
        remember(rms)
        if (falling && rms > lastRms) falling = false
        lastRms = rms
        if (voiced) {
            voicedRun++
            if (!falling) {
                if (syllablePeak == 0f) syllableAge = 0
                if (rms > syllablePeak) syllablePeak = rms
            }
        } else {
            voicedRun = 0
        }
        // the room: the frames that are not voiced, and those of a voiced run that has not dipped for half a second (a noise
        // that switched on and that the floor has not caught up with yet)
        if (rms >= DIGITAL_SILENCE && (!voiced || voicedRun > DIP_FRAMES)) {
            roomLevel = if (roomLevel < 0f) rms else roomLevel + (rms - roomLevel) * ROOM_SMOOTHING
        }

        var target = if (speechLevel > 0f) TARGET / speechLevel else 1f
        target = minOf(target, maxGain, NOISE_CEILING / maxOf(f, roomLevel))
        if (peak > 0f) target = minOf(target, PEAK_CEILING / peak)
        // a voiced run longer than a syllable that has not dipped yet: a noise until it proves otherwise, held to the ceiling
        val held = voiced && voicedRun >= holdFrames
        if (held) target = minOf(target, NOISE_CEILING / rms)
        if (target < 1f) target = 1f

        val start = gain
        val next = if (target > start) minOf(target, start * RISE) else maxOf(target, start * FALL)
        gain = next
        gains[k] = maxOf(start, next)
        if (start == 1f && next == 1f) return // untouched, bit for bit

        val step = (next - start) / n
        for (j in 0 until n) {
            val i = base + j
            val g = start + step * (j + 1)
            val x = pcm[i]
            val y = x * g
            pcm[i] = if (abs(y) <= KNEE) y else limit(x, y)
        }
    }

    private fun limit(x: Float, y: Float): Float {
        val a = abs(y)
        val soft = KNEE + (1f - KNEE) * tanh((a - KNEE) / (1f - KNEE))
        val out = maxOf(soft, abs(x)) // never quieter than the sample was
        return if (y < 0f) -out else out
    }

    companion object {
        /** Speech level the gain aims for: about -22 dBFS, a loud close voice on a calibrated voice-recognition microphone. */
        const val TARGET = 0.08f
        /** At most +24 dB (measured against x8 to x12.6: docs/VOICE.md, "Background sound"). */
        const val MAX_GAIN = 16f
        /** A syllable counts only if it peaks this far (about 10 dB) above the background. */
        const val SYLLABLE_SNR = 3f
        /** The background is the level a fifth of the frames of the last 2 s stay under. */
        const val BACKGROUND_FRAMES = 64
        const val BACKGROUND_QUANTILE = 0.2f
        /** A voiced run this long (frames, 0.38 s) without a dip is held to the noise ceiling from this frame until it dips. */
        const val HOLD_FRAMES = 12
        /** The room is never lifted above this (-46 dBFS): half the energy detector's fixed minimum. */
        const val NOISE_CEILING = 0.005f
        /** A frame's peak is not lifted above this. */
        const val PEAK_CEILING = 0.9f
        /** Above this the soft limiter takes over. */
        const val KNEE = 0.8f
        /** A frame quieter than this (-66 dBFS) is never speech, whatever the floor. */
        const val MIN_VOICED = 0.0005f
        /** A voiced frame stands this far above the noise floor (about 10 dB). */
        const val VOICED_SNR = 3f
        /** Floor used for the ratios when the input is digital silence. */
        const val FLOOR_MIN = 0.0001f
        /** A frame quieter than this (-100 dBFS) is digital silence, not a room. */
        const val DIGITAL_SILENCE = 0.00001f
        /** The noise floor is the quietest frame of the last [BLOCKS] blocks of [BLOCK_FRAMES] frames (about 1.5 s). */
        const val BLOCKS = 8
        const val BLOCK_FRAMES = 6
        /** The room's level follows each frame that is not voiced by this much (about 10 frames, a third of a second). */
        const val ROOM_SMOOTHING = 0.1f
        /** A syllable ends with a frame at most this fraction of its peak (-6 dB)... */
        const val DIP = 0.5f
        /** ...within this many frames (0.5 s), or it was not one. */
        const val DIP_FRAMES = 16
        /** The speech level is the median of this many syllable peaks: one loud syllable does not move it. */
        const val SPEECH_PEAKS = 5
        /** The gain rises and falls by at most 6 dB per frame (4 frames, 128 ms, from 1 to [MAX_GAIN]). */
        const val RISE = 2f
        const val FALL = 0.5f
    }
}

/**
 * With "Hear quieter speech" the voice detector hears quieter sound, so a noise that switches on, other people's speech, a TV
 * or taps well under the user's voice could start an utterance or keep one open, and type what they said. This gate decides
 * which of what the gain lifted counts, for the energy detector and Silero alike, and it never takes away anything the
 * detector would have heard with the switch off. **The rule: a frame the gate does not accept counts exactly as with the
 * switch off.** A frame the gain left at 1 reaches the endpointer with the detector's probability, as without the gain. A
 * lifted frame more than 12 dB under the user's level, from [TAIL_FRAMES] (256 ms) after the last frame within it, is given
 * to the detector as the microphone delivered it ([prepare], before the detector, one detector call per frame), and its
 * verdict reaches the endpointer unchanged. The tail before that, the quieter edges of the user's words and the short gaps
 * between them, goes on lifted and is accepted as theirs: a neural detector such as Silero judges each frame in the light
 * of those before it, and words switched frame by frame between lifted and unaided were no speech to it. A lifted frame
 * the gate holds back while waiting for a syllable counts at least as much as the quieter frame before it that the detector
 * heard unaided. So the gain only ever adds speech, and the switch on never hears less than off (the session keeps the
 * chunk's frames after an end, as the accepted tail can end an utterance a little later).
 *
 * Syllables shorter than [SHORT_FRAMES] from onset to dip (taps, clicks, knocks) count for none of what follows.
 *
 * For a frame the gain lifted:
 *  - **a start needs a syllable**: while waiting for speech such a frame does not reach the endpointer by itself (beyond
 *    what the switch off would have counted, above). The gate counts the ones the detector calls speech instead, and once there are [START_FRAMES] of them and [SpeechGain] has confirmed a
 *    syllable among them (it rose, fell again by 6 dB within half a second, and stood clearly out of the background) in the
 *    last [START_WINDOW] frames (0.64 s: a neural detector such as Silero can call the next syllable speech 0.2 s late),
 *    [takeStart] says to start the utterance there. A noise that switches on never falls again, so it never starts one;
 *  - **from the phrase's first syllable**: the quiet first word of a dictation can come before the gain has risen (it is
 *    what raises it), so the detector may only hear the next one. [startBack] says how far back the phrase began: the onset
 *    of the first of the syllables, each within [CHAIN_FRAMES] (1.28 s) of the next, that led to the start (before the
 *    dictation's first utterance, the first syllable however long the pause after it), at most [MAX_BACK] frames, and the
 *    session keeps the audio from there;
 *  - **only the user's level**: the gate learns the user's level from the syllables confirmed inside their utterances, and
 *    from then on such a frame more than 12 dB ([RANGE]) under it is not lifted for the detector: background talk, a TV or
 *    taps well under the user's voice keep an utterance open or start the next one only as they would with the switch off.
 *    The limit is the way back down below: a single clear voice that carries straight on from the user's own last syllable
 *    (no pause over 1.28 s, as within a phrase) is taken for the user further away.
 *
 * The level is learned only from syllables the gain lifted: a sound loud enough on its own (a cough, a door, the phone put
 * down while the gain is still 1) is judged by the detector as without the gain and says nothing about how quiet the user
 * is, and never from one syllable alone. It is the running peak of the median of the utterance's last three such syllables
 * ([USER_PEAKS], counting those that started it; the quieter of the first two), so one loud syllable does not move it; it
 * rises at most 3 dB per syllable ([STEP]) and never falls during an utterance, so a murmur under it cannot pull the gate
 * down and let itself in. When an utterance ends the next one is judged against it, and that one's own peak replaces it once
 * it ends, so a user who moves further away between sentences (by up to 12 dB) is followed.
 *
 * **The way back down.** Sounds under the gain's target are lifted too, so a few knocks or a dog can set the level, and a
 * user who puts the phone down mid-sentence drops under it. So when three syllables under the range come within [RELEARN_FRAMES]
 * (2 s) with none in range among them, each stood out of its own background like one voice near the phone ([CLEAR], 18 dB:
 * its pauses fall to the room; the detector, which hears them without the gain, is not asked), and they follow on from the user's own last
 * syllable within range with no pause over [FOLLOW_FRAMES] (1.28 s) between any two syllables, the level drops to their
 * median, during an utterance or while waiting. The murmur of several people further away never stands that far out of its
 * own background, so it does not bring the level down; nor does someone else who starts talking after the user has paused.
 * The cost: a user who goes more than 12 dB quieter across a longer pause is not lifted, so heard exactly as with the switch
 * off, until they come back within range; one who drops to less than 18 dB over the room is not either. A few numbers of
 * state, gone with the dictation.
 */
class TalkerGate(
    /** [START_WINDOW]; other values only to measure the choice. */
    private val startWindow: Int = START_WINDOW,
) {
    /** The user's level from the utterances so far (syllable peaks, RMS before the gain), or 0 before the first ended. */
    var level = 0f
        private set

    /**
     * For a start [takeStart] reported: how many frames before the start frame the phrase that led to it began (0: at that
     * frame). The session keeps its usual preroll before that.
     */
    var startBack = 0
        private set

    // the running peak of the current utterance (0: none yet), whether the last frame was inside one and whether one has
    // ended, the frames since the last syllable within range, the speech frames held back while waiting (and how long since
    // the last one), the frames since the onset of the phrase's first syllable while waiting, and since the detector last
    // called a frame speech
    private var peak = 0f
    private var wasInSpeech = false
    private var hadUtterance = false
    private var sinceVoice = NEVER
    private var held = 0
    private var sinceHeld = NEVER
    private var start = false
    private var phrase = NEVER

    // the last USER_PEAKS lifted syllable peaks within range (a ring)
    private val userPeaks = FloatArray(USER_PEAKS)
    private var userPeakCount = 0
    private var userPeakNext = 0

    // the clear syllables under the range since the last one within it: the last three peaks, and how long ago the
    // oldest of them and the onset of the first began
    private val under = FloatArray(3)
    private val underAge = IntArray(3)
    private var underCount = 0
    // whether the syllables since the last one within the range followed on from it without a pause longer than
    // FOLLOW_FRAMES, and the frames since the last syllable of any level
    private var followed = false
    private var sinceSyllable = NEVER

    // per frame of the last chunk [prepare] saw: whether it went to the detector without the gain; and the frames since the
    // last one within the range
    private var unboosted = BooleanArray(4)
    private var sinceInRange = 0
    // the detector's verdict on the last frame it heard as with the switch off (-1: none yet), and that frame's level
    private var unaided = -1f
    private var unaidedLevel = 0f

    fun reset() {
        level = 0f
        startBack = 0
        peak = 0f
        wasInSpeech = false
        hadUtterance = false
        sinceVoice = NEVER
        held = 0
        sinceHeld = NEVER
        start = false
        phrase = NEVER
        userPeakCount = 0
        userPeakNext = 0
        underCount = 0
        followed = false
        sinceSyllable = NEVER
        unaided = -1f
        unaidedLevel = 0f
        sinceInRange = 0
    }

    /** What frames are measured against: the user's level, or the current utterance's peak while it is higher. */
    val reference: Float get() = maxOf(level, peak)

    /** True once after [filter] confirmed a syllable whose speech frames it held back: start the utterance at this frame. */
    fun takeStart(): Boolean {
        val s = start
        start = false
        return s
    }

    // adds a syllable peak and returns the median of the last USER_PEAKS (the lower middle one of two)
    private fun userPeak(p: Float): Float {
        userPeaks[userPeakNext] = p
        userPeakNext = (userPeakNext + 1) % USER_PEAKS
        if (userPeakCount < USER_PEAKS) userPeakCount++
        return when (userPeakCount) {
            1 -> userPeaks[0]
            2 -> minOf(userPeaks[0], userPeaks[1])
            else -> median3(userPeaks[0], userPeaks[1], userPeaks[2])
        }
    }

    private fun median3(a: Float, b: Float, c: Float) = maxOf(minOf(a, b), minOf(maxOf(a, b), c))

    /**
     * Before the detector: fills [out] with what the detector is to hear of the chunk [gain] just processed. A frame the gain
     * lifted that is more than 12 dB under the user's level, [TAIL_FRAMES] or more after the last frame within it, is taken
     * from [raw], the chunk as the microphone delivered it, so the detector judges it as with the switch off; every other
     * frame from [boosted] (the chunk after the gain). Within the tail the user's own speech goes on lifted, its quieter
     * edges and short gaps too (a neural detector judges a frame in the light of those before it, and hears speech chopped
     * into its loudest frames as no speech), and [filter] accepts those frames. [count] samples, frames of [frameSize].
     * [filter] passes the detector's verdict on a frame taken from [raw] on unchanged.
     */
    fun prepare(gain: SpeechGain, raw: FloatArray, boosted: FloatArray, out: FloatArray, count: Int, frameSize: Int) {
        if (unboosted.size < gain.frames) unboosted = BooleanArray(gain.frames) // only for a chunk larger than any before
        val ref = reference
        var base = 0
        for (k in 0 until gain.frames) {
            val n = minOf(frameSize, count - base)
            if (ref == 0f || gain.frameLevel(k) >= ref * RANGE) sinceInRange = 0 else if (sinceInRange < NEVER) sinceInRange++
            val under = gain.frameGain(k) > 1f && sinceInRange >= TAIL_FRAMES
            unboosted[k] = under
            System.arraycopy(if (under) raw else boosted, base, out, base, n)
            base += n
        }
    }

    /** Whether [prepare] gave frame [k] of the last chunk to the detector without the gain. */
    fun unboosted(k: Int): Boolean = unboosted[k]

    /** Frame [k] of [gain]'s last chunk, with the detector's [probability] on what [prepare] gave it: see the other [filter]. */
    fun filter(probability: Float, gain: SpeechGain, k: Int, inSpeech: Boolean): Float =
        filter(probability, gain.frameLevel(k), gain.frameGain(k), gain.frameSyllable(k), inSpeech, gain.frameSyllableOnset(k), gain.frameSyllableClarity(k), unboosted[k])

    /**
     * The probability to give the endpointer for a frame: [probability] from the detector, or 0. [frameLevel] is the frame's
     * RMS before the gain, [frameGain] the gain it got, [syllable] the peak of a syllable [SpeechGain] confirmed at it (0:
     * none), [syllableOnset] how many frames before it that syllable began and [clarity] how far its peak stood above the
     * background, [inSpeech] whether an utterance is open. [unboosted]: whether the detector heard the frame without the gain
     * ([prepare]); null: decide from [frameLevel] (the frame is then out of range when more than 12 dB under the user).
     * A frame out of range gets [probability] back unchanged: the detector judged it as with the switch off.
     */
    fun filter(
        probability: Float,
        frameLevel: Float,
        frameGain: Float,
        syllable: Float,
        inSpeech: Boolean,
        syllableOnset: Int = SHORT_FRAMES,
        clarity: Float = CLEAR,
        unboosted: Boolean? = null,
    ): Float {
        if (wasInSpeech && !inSpeech) { // the utterance ended: its peak is the user's level from now on
            if (peak > 0f) level = peak
            peak = 0f
            phrase = NEVER
            hadUtterance = true
            userPeakCount = 0 // the next utterance's median is of its own syllables (and those that started it)
            userPeakNext = 0
        }
        wasInSpeech = inSpeech
        if (inSpeech) held = 0
        if (sinceHeld < NEVER) sinceHeld++
        if (sinceHeld > HELD_FRAMES) held = 0
        if (phrase < NEVER) phrase++
        for (i in 0 until underCount) underAge[i]++
        val lifted = frameGain > 1f
        val long = syllable > 0f && syllableOnset >= SHORT_FRAMES
        var ref = reference
        var relearned = false
        if (sinceSyllable < NEVER) sinceSyllable++
        if (long) { // a pause longer than FOLLOW_FRAMES ends what follows on from the user
            followed = ref == 0f || syllable >= ref * RANGE || (followed && sinceSyllable - syllableOnset <= FOLLOW_FRAMES)
            if (!followed) underCount = 0
            sinceSyllable = 0
        }
        // the way back down: clear syllables under the range, three of them within 2 s and none in range between, following
        // on from the user's own last syllable without a longer pause (someone else who starts after one does not)
        if (long && lifted && followed && ref > 0f && syllable < ref * RANGE && clarity >= CLEAR) {
            if (underCount == 3) { under[0] = under[1]; under[1] = under[2]; underAge[0] = underAge[1]; underAge[1] = underAge[2]; underCount = 2 }
            under[underCount] = syllable
            underAge[underCount] = syllableOnset
            underCount++
            if (underCount == 3 && underAge[0] <= RELEARN_FRAMES) {
                val m = median3(under[0], under[1], under[2])
                if (level > m) level = m
                if (peak > m) peak = m
                if (!inSpeech) phrase = underAge[0] // a start now reaches back to the first of them
                underCount = 0
                userPeakCount = 0
                userPeakNext = 0
                ref = reference
                relearned = true
            }
        }
        val withinRange = if (unboosted != null) !unboosted else ref == 0f || frameLevel >= ref * RANGE
        val voice = long && (ref == 0f || syllable >= ref * RANGE)
        if (voice) {
            underCount = 0
            // a syllable more than CHAIN_FRAMES after the last one while waiting begins a new phrase, except before the
            // dictation's first utterance, where the first word may have come long before the gain could lift the next
            val firstPhrase = !hadUtterance && phrase < NEVER
            if (!inSpeech && !firstPhrase && !relearned && (phrase >= NEVER || sinceVoice > CHAIN_FRAMES)) phrase = syllableOnset
            sinceVoice = 0
        } else if (sinceVoice < NEVER) {
            sinceVoice++
        }
        if (voice && lifted) { // only what the gain lifted tells how quiet the user is
            val m = userPeak(syllable)
            if (inSpeech && userPeakCount >= 2) { // never from one sound alone: the quieter of the first two at most
                peak = if (ref == 0f) {
                    m
                } else {
                    val base = if (peak > 0f) peak else minOf(m, ref)
                    maxOf(peak, base, minOf(m, base * STEP))
                }
            }
        }
        if (!lifted || !withinRange) {
            // as without the gain (out of range, the detector heard it without the gain): exactly as with the switch off
            unaided = probability
            unaidedLevel = frameLevel
            return probability
        }
        if (inSpeech) return probability
        // waiting: the detector's speech frames are held back, and the utterance starts once there are enough of them and a
        // syllable within the user's range was confirmed among them (at its dip, or just before: a neural detector such as
        // Silero can be a few frames late)
        if (withinRange && probability >= HOLD_PROBABILITY) {
            held++
            sinceHeld = 0
        }
        if (held >= START_FRAMES && sinceVoice <= startWindow) {
            held = 0
            start = true
            startBack = if (phrase < NEVER) minOf(phrase, MAX_BACK) else 0
            phrase = NEVER
            return probability
        }
        // held back, but never below what the switch off would have counted: a louder frame than the last one the detector
        // heard unaided is speech at least as surely (a user right at the edge of the range must start as without the gain)
        return if (unaided >= 0f && frameLevel >= unaidedLevel) minOf(probability, unaided) else 0f
    }

    companion object {
        /** A frame more than 12 dB under the user's level is not theirs. */
        const val RANGE = 0.25f
        /** The running peak rises at most 3 dB per syllable. */
        const val STEP = 1.4125376f
        /** The user's level follows the median of this many lifted syllables. */
        const val USER_PEAKS = 3
        /** A syllable shorter than this from onset to dip (frames: under 0.1 s) is a tap or a knock, not a word. */
        const val SHORT_FRAMES = 3
        /** A start needs a syllable confirmed within this many frames (32 ms). */
        const val START_WINDOW = 20
        /** Held-back speech frames a syllable needs to start an utterance (the endpointer's three). */
        const val START_FRAMES = 3
        /** The held-back speech frames are forgotten after this many frames without one (a syllable falls within 16). */
        const val HELD_FRAMES = 20
        /** A held-back frame is one the detector called speech (the endpointer's start threshold). */
        const val HOLD_PROBABILITY = 0.5f
        /**
         * A lifted frame under the range goes to the detector without the gain this many frames (256 ms) after the last in it.
         * Switching frame by frame (0) chopped the user's words for Silero: on the emulator it called 68 frames of the quiet
         * recording speech at -38 dB, against 210 with all of it lifted.
         */
        const val TAIL_FRAMES = 8
        /** Syllables whose dips are at most this many frames apart (1.28 s) while waiting are one phrase. */
        const val CHAIN_FRAMES = 40
        /** [startBack] is at most this many frames (2 s); the session keeps this much more audio while waiting. */
        const val MAX_BACK = 64
        /** The way down needs three syllables under the range within this many frames (2 s)... */
        const val RELEARN_FRAMES = 64
        /** ...each standing this far (18 dB) above its own background: one voice near the phone, not a murmur further away... */
        const val CLEAR = 8f
        /**
         * ...and following on from the last syllable within the range: syllables of any level, each beginning at most this
         * many frames (1.28 s, a pause within a phrase: [CHAIN_FRAMES]) after the one before.
         */
        const val FOLLOW_FRAMES = CHAIN_FRAMES
        private const val NEVER = Int.MAX_VALUE / 2
    }
}

/**
 * Brings a finished utterance (or a partial) to a healthy level before the speech model hears it: the loudest 32 ms frame
 * is scaled to [TARGET] RMS (about the level of clear studio speech), the peak never above [PEAK_CEILING] (no clipping), at
 * most [MAX_GAIN]. Never makes anything quieter, and leaves alone a buffer that holds no speech-like level: one whose loudest
 * frame is under [MIN_SPEECH], or less than [MIN_RANGE] times its quietest frame (steady noise, no words). In place, no
 * allocation.
 */
object UtteranceLevel {
    const val TARGET = 0.25f
    const val PEAK_CEILING = 0.9f
    const val MAX_GAIN = 10f
    const val MIN_SPEECH = 0.003f
    const val MIN_RANGE = 4f

    /** Scales the first [length] samples of [pcm] in place; returns the gain applied (1 when left alone). */
    fun normalise(pcm: FloatArray, length: Int, frame: Int = 512): Float {
        if (length <= 0) return 1f
        var loudest = 0f
        var quietest = Float.MAX_VALUE
        var peak = 0f
        var base = 0
        while (base < length) {
            val n = minOf(frame, length - base)
            var sum = 0.0
            for (i in base until base + n) {
                val s = pcm[i]
                sum += s * s
                val a = abs(s)
                if (a > peak) peak = a
            }
            val rms = sqrt(sum / n).toFloat()
            if (rms > loudest) loudest = rms
            if (rms < quietest) quietest = rms
            base += n
        }
        if (loudest < MIN_SPEECH || loudest < quietest * MIN_RANGE) return 1f
        val g = minOf(TARGET / loudest, PEAK_CEILING / peak, MAX_GAIN)
        if (g <= 1f) return 1f
        for (i in 0 until length) pcm[i] *= g
        return g
    }
}
