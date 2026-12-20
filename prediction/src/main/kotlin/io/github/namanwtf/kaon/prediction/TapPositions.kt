package io.github.namanwtf.kaon.prediction

/**
 * Where each letter of the word being typed was tapped, as the typo model sees it (spatial auto-correct, see
 * `docs/AUTOCORRECT.md`). The engine asks it how much less likely a tap is under another letter's key than under the key it
 * typed; a letter without a known tap (swiped, flicked, long-pressed, pasted) answers NaN and keeps the letter-only cost.
 */
interface TouchEvidence {
    /** How many letters it covers. The engine uses it only when that is exactly the length of the word it judges. */
    val length: Int

    /** The letter (lower case) that typed position [index], so the engine can check the evidence belongs to the word. */
    fun letterAt(index: Int): Char

    /**
     * How much less likely (natural log) the tap of letter [index] is under the best key that types [letter] than under the key
     * of the letter it typed: 0 for that letter, more the further away the key is, less than 0 when the tap is closer to the
     * other key's centre (a learned offset can do that). NaN when the letter has no known tap, or no key types [letter].
     */
    fun penalty(index: Int, letter: Char): Float

    /**
     * For a letter tapped on a key of the bottom letter row, how far below where the user taps that key the tap landed (its
     * centre moved by *Learn how you type*'s offset, or its centre), in key heights (more than 0 is towards the space bar); NaN for any other letter or a letter without a known tap. Read only by
     * "Catch slips when typing quickly", which takes a letter tapped low there for a space tapped high ("ofvthe").
     */
    fun lowInBottomRow(index: Int): Float = Float.NaN
}

/**
 * The keys of the letters page as drawn (each copy of a key on a split keyboard separately) and the taps of the word being
 * typed, with a 2-D Gaussian per key: centred on the key's centre plus the offset "Learn how you type" learned for it (none by
 * default), with a spread in key widths across and key heights down ([defaultSpreadX], [defaultSpreadY], or the learned one).
 *
 * Everything is in fixed arrays made once: recording a tap and answering [penalty] allocate nothing. Not thread-safe: the
 * keyboard uses it on the main thread only. Positions live here only while their word is typed; nothing is stored.
 */
class TapPositions(val maxKeys: Int = 128, val maxLetters: Int = 48) : TouchEvidence {
    // ---- the keys (pixels of the drawn keyboard) ----
    private val keyLetter = CharArray(maxKeys)
    private val keyX = FloatArray(maxKeys)
    private val keyY = FloatArray(maxKeys)
    private val keyW = FloatArray(maxKeys)
    private val keyH = FloatArray(maxKeys)
    private val learnedX = FloatArray(maxKeys)
    private val learnedY = FloatArray(maxKeys)
    private val learnedSdX = FloatArray(maxKeys)
    private val learnedSdY = FloatArray(maxKeys)
    private val learned = BooleanArray(maxKeys)

    // derived per key: the Gaussian's centre, 1 / spread (pixels) and the log of its normalisation
    private val meanX = FloatArray(maxKeys)
    private val meanY = FloatArray(maxKeys)
    private val invSx = FloatArray(maxKeys)
    private val invSy = FloatArray(maxKeys)
    private val logNorm = FloatArray(maxKeys)

    /** Letter keys known. */
    var keyCount = 0
        private set

    /** The spread used for a key without a learned one, in key widths (across) and key heights (down). */
    var defaultSpreadX = DEFAULT_SPREAD_X
        set(v) {
            field = v
            derive()
        }
    var defaultSpreadY = DEFAULT_SPREAD_Y
        set(v) {
            field = v
            derive()
        }

    /**
     * A learned spread is scaled by this before use: "Learn how you type" measures the spread of the taps themselves, while the
     * scoring needs a little more (slips have longer tails than a Gaussian), as [defaultSpreadX] is more than the typical spread.
     */
    var learnedSpreadScale = DEFAULT_SPREAD_X / LEARNED_PRIOR_SPREAD
        set(v) {
            field = v
            derive()
        }

    // ---- the word being typed ----
    private val tapLetter = CharArray(maxLetters)
    private val tapX = FloatArray(maxLetters)
    private val tapY = FloatArray(maxLetters)
    private val hasTap = BooleanArray(maxLetters)
    private val typedLog = FloatArray(maxLetters)
    private var count = 0

    override val length: Int get() = count

    override fun letterAt(index: Int): Char = if (index in 0 until count) tapLetter[index] else '\u0000'

    /** Forgets the keys (a new page or layout is being described); the taps of the word in progress are forgotten too. */
    fun clearKeys() {
        keyCount = 0
        clearTaps()
    }

    /**
     * A letter key as drawn: [letter] (any case, stored lower case), its centre and its size in pixels. Returns its slot, or -1
     * when the table is full or the key has no size.
     */
    fun addKey(letter: Char, centreX: Float, centreY: Float, width: Float, height: Float): Int {
        if (keyCount >= maxKeys || !(width > 0f) || !(height > 0f)) return -1
        val k = keyCount++
        keyLetter[k] = letter.lowercaseChar()
        keyX[k] = centreX
        keyY[k] = centreY
        keyW[k] = width
        keyH[k] = height
        learned[k] = false
        derive(k)
        return k
    }

    /**
     * What "Learn how you type" learned for key [slot]: the offset of its taps from its centre in key widths and heights, and
     * their spread (standard deviation, key units). Taps already recorded are judged again with it.
     */
    fun setLearned(slot: Int, offsetX: Float, offsetY: Float, spreadX: Float, spreadY: Float) {
        if (slot !in 0 until keyCount) return
        if (!offsetX.isFinite() || !offsetY.isFinite() || !(spreadX > 0f) || !(spreadY > 0f)) return
        learnedX[slot] = offsetX
        learnedY[slot] = offsetY
        learnedSdX[slot] = spreadX
        learnedSdY[slot] = spreadY
        learned[slot] = true
        derive(slot)
        rejudge()
    }

    /** No learned offsets or spreads: every key is centred on itself with the default spread. */
    fun clearLearned() {
        var any = false
        for (k in 0 until keyCount) if (learned[k]) {
            learned[k] = false
            derive(k)
            any = true
        }
        if (any) rejudge()
    }

    /** Whether a learned offset is in use for any key (for tests and the settings). */
    val usesLearned: Boolean get() = (0 until keyCount).any { learned[it] }

    /** Forgets the taps of the word. */
    fun clearTaps() {
        count = 0
    }

    /** Keeps the first [n] letters of the word (backspace); more than there are adds letters without a tap. */
    fun setLength(n: Int) {
        val m = n.coerceIn(0, maxLetters)
        for (i in count until m) {
            hasTap[i] = false
            tapLetter[i] = '\u0000'
        }
        count = m
    }

    /**
     * Letter [index] of the word was typed by a tap on key [slot] at ([dx], [dy]) from that key's centre, in key widths and
     * heights. Letters between the last one recorded and [index] have no tap. Ignored past [maxLetters].
     */
    fun putTap(index: Int, letter: Char, slot: Int, dx: Float, dy: Float) {
        if (index !in 0 until maxLetters) return
        setLength(index)
        val i = count++
        tapLetter[i] = letter.lowercaseChar()
        if (slot !in 0 until keyCount || !dx.isFinite() || !dy.isFinite()) {
            hasTap[i] = false
            return
        }
        tapX[i] = keyX[slot] + dx * keyW[slot]
        tapY[i] = keyY[slot] + dy * keyH[slot]
        hasTap[i] = true
        judge(i)
    }

    /** Letter [index] of the word was typed without a tap whose position is known (a popup, a flick, a pasted letter). */
    fun putNoTap(index: Int, letter: Char) {
        if (index !in 0 until maxLetters) return
        setLength(index)
        val i = count++
        tapLetter[i] = letter.lowercaseChar()
        hasTap[i] = false
    }

    /** Whether letter [index] has a known tap. */
    fun hasTap(index: Int): Boolean = index in 0 until count && hasTap[index]

    /** The key slot whose letter is [letter] and whose Gaussian gives the tap at (x, y) the highest log-likelihood; -1 if none. */
    fun bestKey(letter: Char, x: Float, y: Float): Int {
        val l = letter.lowercaseChar()
        var best = -1
        var bestLog = Float.NEGATIVE_INFINITY
        for (k in 0 until keyCount) {
            if (keyLetter[k] != l) continue
            val v = logAt(k, x, y)
            if (v > bestLog) {
                bestLog = v
                best = k
            }
        }
        return best
    }

    /** Log-likelihood of the point (x, y) under the best key of [letter] (any copy); NaN when no key types it. */
    fun logLikelihood(letter: Char, x: Float, y: Float): Float {
        val k = bestKey(letter, x, y)
        return if (k < 0) Float.NaN else logAt(k, x, y)
    }

    override fun penalty(index: Int, letter: Char): Float {
        if (index !in 0 until count || !hasTap[index]) return Float.NaN
        val t = typedLog[index]
        if (t.isNaN()) return Float.NaN
        val l = logLikelihood(letter, tapX[index], tapY[index])
        if (l.isNaN()) return Float.NaN
        return t - l
    }

    override fun lowInBottomRow(index: Int): Float {
        if (index !in 0 until count || !hasTap[index]) return Float.NaN
        val k = bestKey(tapLetter[index], tapX[index], tapY[index])
        if (k < 0) return Float.NaN
        var bottom = Float.NEGATIVE_INFINITY
        for (q in 0 until keyCount) if (keyY[q] > bottom) bottom = keyY[q]
        if (keyY[k] < bottom - 0.25f * keyH[k]) return Float.NaN
        // from where this user taps the key (its learned centre), so a habit of tapping low is no space
        return (tapY[index] - meanY[k]) / keyH[k]
    }

    private fun logAt(k: Int, x: Float, y: Float): Float {
        val zx = (x - meanX[k]) * invSx[k]
        val zy = (y - meanY[k]) * invSy[k]
        return logNorm[k] - 0.5f * (zx * zx + zy * zy)
    }

    private fun judge(i: Int) {
        typedLog[i] = logLikelihood(tapLetter[i], tapX[i], tapY[i])
    }

    private fun rejudge() {
        for (i in 0 until count) if (hasTap[i]) judge(i)
    }

    private fun derive() {
        for (k in 0 until keyCount) derive(k)
        rejudge()
    }

    private fun derive(k: Int) {
        val w = keyW[k]
        val h = keyH[k]
        val sx: Float
        val sy: Float
        if (learned[k]) {
            meanX[k] = keyX[k] + learnedX[k] * w
            meanY[k] = keyY[k] + learnedY[k] * h
            sx = (learnedSdX[k] * learnedSpreadScale).coerceIn(MIN_SPREAD, MAX_SPREAD) * w
            sy = (learnedSdY[k] * learnedSpreadScale).coerceIn(MIN_SPREAD, MAX_SPREAD) * h
        } else {
            meanX[k] = keyX[k]
            meanY[k] = keyY[k]
            sx = defaultSpreadX * w
            sy = defaultSpreadY * h
        }
        invSx[k] = 1f / sx
        invSy[k] = 1f / sy
        logNorm[k] = -Math.log((sx * sy).toDouble()).toFloat()
    }

    companion object {
        /**
         * The spread of the scoring Gaussian when nothing was learned, in key widths across and key heights down. Chosen on the
         * tuning split of the bench (see `docs/AUTOCORRECT.md`), never on its held-out text.
         */
        const val DEFAULT_SPREAD_X = 0.4f
        const val DEFAULT_SPREAD_Y = 0.4f

        /** The spread "Learn how you type" assumes before it has taps (`TouchModel.DEFAULT_SPREAD` in the app). */
        const val LEARNED_PRIOR_SPREAD = 0.22f

        /** Bounds of a learned spread once scaled (key units). */
        const val MIN_SPREAD = 0.15f
        const val MAX_SPREAD = 0.8f
    }
}
