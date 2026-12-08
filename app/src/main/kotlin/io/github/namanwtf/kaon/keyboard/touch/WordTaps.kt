package io.github.namanwtf.kaon.keyboard.touch

import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.prediction.TapPositions
import io.github.namanwtf.kaon.prediction.TouchEvidence

/**
 * Where each letter of the word being typed was tapped, for "Use where you tap to correct words" (spatial auto-correct, see
 * `docs/AUTOCORRECT.md`).
 *
 * **Keys.** [bind] describes the letter keys as they are drawn, in whatever arrangement (whole, split with or without the
 * repeated middle keys, one-handed, with the number row): each physical key by its [touchKeyId][bind] under the page's
 * [variant][bind], and what it types by its letter (the meaning, as the key's stable id has it: both copies of a repeated key
 * type the same letter). A candidate letter is judged by the nearest key that types it, so on a split keyboard a tap on the
 * right-hand G is judged against the H next to it, not against an F on the other half.
 *
 * **Taps.** The keyboard view reports each plain tap ([onTap]: the touch went down and up on the same key) just before the key
 * types its letter; the typing logic then says which letter of the word that was ([onLetter]). A tap is kept as its key's id and
 * where on that key it landed (in key widths and heights from its centre), so a relayout of the view that keeps the word (the
 * shift page, a new measure) keeps it. A fold or a switch to the split keyboard restarts the input, which ends the word. A letter that came any other way (a long press, a flick, a slide onto another key, a swipe, a paste) has no
 * tap and is judged by the letters alone, as before.
 *
 * **Learned shape.** With "Learn how you type" on and something learned for this keyboard, [TouchKeys] gives each key the offset
 * and spread its taps have ([setLearned]); otherwise every key is centred on itself.
 *
 * Privacy: the positions are kept in memory only, for the word being typed, and dropped when the word ends, is deleted or is
 * replaced in any way ([clear], and a new generation in [onLetter]); a word put back for editing has none. Nothing here is
 * ever written anywhere. Main thread only; nothing here allocates on a key press.
 */
class WordTaps {
    /** The scoring itself, in the `:prediction` module. */
    private val positions = TapPositions(MAX_KEYS, MAX_WORD)

    /** What the engine reads: [TouchEvidence] of the word being typed. */
    val evidence: TouchEvidence get() = positions

    // ---- the keys on screen ----
    private var variant = ""
    private var layoutId = ""
    private var keyCount = 0
    private var slotOfIndex = IntArray(0)
    private val idOfSlot = IntArray(MAX_KEYS)
    private val sigLetter = CharArray(MAX_KEYS)
    private val sigRect = FloatArray(MAX_KEYS * 4)
    private var sigCount = 0

    // ---- the letters of the word: key id and place on it (key units); id -1 = no tap ----
    private val letter = CharArray(MAX_WORD)
    private val keyId = IntArray(MAX_WORD)
    private val dx = FloatArray(MAX_WORD)
    private val dy = FloatArray(MAX_WORD)
    private var length = 0

    /** The typing logic's generation of the word these letters belong to ([onLetter]). */
    private var wordGeneration = 0

    // ---- the tap reported last, until the letter it typed arrives ----
    private var pendingId = -1
    private var pendingLetter = '\u0000'
    private var pendingDx = 0f
    private var pendingDy = 0f

    /** Letters of the word with a known tap; for tests. */
    val tapsInWord: Int get() = (0 until length).count { keyId[it] >= 0 }

    /** Letter keys known on the page shown; for tests. */
    val keysKnown: Int get() = sigCount

    /**
     * The view laid out [layout] into [geometry] under [variant] ([io.github.namanwtf.kaon.keyboard.KeyboardView.geometryVariant]);
     * [touchKeyId] names each key on screen ([io.github.namanwtf.kaon.keyboard.KeyboardView.touchKeyId]). Called on every
     * layout, not on a touch; the same keys in the same places change nothing.
     */
    fun bind(layout: KeyboardLayout, geometry: KeyboardGeometry, variant: String, touchKeyId: (Int) -> Int) {
        val n = minOf(layout.keys.size, geometry.keyCount)
        // the letter keys as drawn: unchanged (most layouts: a shift, a measure) means nothing to do
        var same = layout.id == layoutId && variant == this.variant
        var count = 0
        for (i in 0 until n) {
            val k = layout.keys[i]
            if (k.type != KeyType.LETTER || k.text.length != 1) continue
            if (count >= MAX_KEYS) break
            val c = k.text[0].lowercaseChar()
            if (same && (count >= sigCount || sigLetter[count] != c || sigRect[count * 4] != geometry.left[i] ||
                    sigRect[count * 4 + 1] != geometry.top[i] || sigRect[count * 4 + 2] != geometry.right[i] || sigRect[count * 4 + 3] != geometry.bottom[i])
            ) same = false
            count++
        }
        if (same && count == sigCount && slotOfIndex.size >= n) return
        layoutId = layout.id
        this.variant = variant
        if (slotOfIndex.size < layout.keys.size) slotOfIndex = IntArray(layout.keys.size)
        java.util.Arrays.fill(slotOfIndex, -1)
        positions.clearKeys()
        sigCount = 0
        keyCount = n
        for (i in 0 until n) {
            val k = layout.keys[i]
            if (k.type != KeyType.LETTER || k.text.length != 1 || sigCount >= MAX_KEYS) continue
            val slot = positions.addKey(k.text[0], geometry.centerX(i), geometry.centerY(i), geometry.keyWidth(i), geometry.keyHeight(i))
            if (slot < 0) continue
            slotOfIndex[i] = slot
            idOfSlot[slot] = touchKeyId(i)
            sigLetter[sigCount] = k.text[0].lowercaseChar()
            sigRect[sigCount * 4] = geometry.left[i]; sigRect[sigCount * 4 + 1] = geometry.top[i]
            sigRect[sigCount * 4 + 2] = geometry.right[i]; sigRect[sigCount * 4 + 3] = geometry.bottom[i]
            sigCount++
        }
        // a page with too few letters (symbols, a pad) judges nothing by position
        if (sigCount < MIN_LETTERS) {
            positions.clearKeys()
            java.util.Arrays.fill(slotOfIndex, -1)
            sigCount = 0
        }
        pendingId = -1
        replay()
    }

    /** "Learn how you type" learned for key [index] of the page: offset and spread, in key units ([TouchModel.Profile]). */
    fun setLearned(index: Int, offsetX: Float, offsetY: Float, spreadX: Float, spreadY: Float) {
        val slot = slotOfIndex.getOrElse(index) { -1 }
        if (slot >= 0) positions.setLearned(slot, offsetX, offsetY, spreadX, spreadY)
    }

    /** Nothing learned is used (the setting is off, or nothing was learned for this keyboard). */
    fun clearLearned() = positions.clearLearned()

    /** The spread of a key nothing was learned for, in key widths and heights (the bench's tuning tries others). */
    fun setDefaultSpread(across: Float, down: Float) {
        positions.defaultSpreadX = across
        positions.defaultSpreadY = down
    }

    /** Whether a learned offset is in use; for tests. */
    val usesLearned: Boolean get() = positions.usesLearned

    /**
     * A plain tap on key [index] went down at ([x], [y]) (view pixels); the letter it types comes next ([onLetter]). A tap on
     * any other key forgets the one before.
     */
    fun onTap(index: Int, x: Float, y: Float, geometry: KeyboardGeometry, layout: KeyboardLayout) {
        pendingId = -1
        val slot = slotOfIndex.getOrElse(index) { -1 }
        if (slot < 0 || index >= geometry.keyCount) return
        val w = geometry.keyWidth(index)
        val h = geometry.keyHeight(index)
        if (!(w > 0f) || !(h > 0f)) return
        pendingId = idOfSlot[slot]
        pendingLetter = layout.keys[index].text[0].lowercaseChar()
        pendingDx = (x - geometry.centerX(index)) / w
        pendingDy = (y - geometry.centerY(index)) / h
    }

    /**
     * The typing logic adds [text] to the word, which was [word] before it. [generation] is the word's generation in the typing
     * logic, which changes whenever the word is replaced or emptied: taps of another generation belong to another word and are
     * dropped, and letters this record has not seen (a word put back, a swiped word) have no tap. One letter that the last
     * tap's key types takes that tap; anything else has none.
     */
    fun onLetter(generation: Int, word: CharSequence, text: CharSequence) {
        val tapped = pendingId >= 0 && text.length == 1 && text[0].lowercaseChar() == pendingLetter
        val id = pendingId
        pendingId = -1
        if (generation != wordGeneration) {
            wordGeneration = generation
            length = 0
            positions.clearTaps()
        }
        val at = word.length
        if (at >= MAX_WORD) return
        if (at < length) truncate(at)
        for (i in length until at) {
            letter[i] = word[i].lowercaseChar()
            keyId[i] = -1
            positions.putNoTap(i, letter[i])
        }
        length = at
        for (j in 0 until text.length) {
            val i = at + j
            if (i >= MAX_WORD) break
            letter[i] = text[j].lowercaseChar()
            if (tapped) {
                keyId[i] = id
                dx[i] = pendingDx
                dy[i] = pendingDy
                val slot = slotOfId(id)
                if (slot >= 0) positions.putTap(i, letter[i], slot, dx[i], dy[i]) else positions.putNoTap(i, letter[i])
            } else {
                keyId[i] = -1
                positions.putNoTap(i, letter[i])
            }
            length = i + 1
        }
    }

    /** The word is now its first [n] letters (backspace). */
    fun truncate(n: Int) {
        val m = n.coerceIn(0, MAX_WORD)
        if (m >= length) return
        length = m
        positions.setLength(m)
    }

    /** Something other than a letter of the word was typed: the last tap types no letter of it. */
    fun dropPending() {
        pendingId = -1
    }

    /** The word ended, was deleted or replaced, or the field changed: its taps are forgotten. */
    fun clear() {
        length = 0
        pendingId = -1
        positions.clearTaps()
    }

    private fun slotOfId(id: Int): Int {
        for (s in 0 until sigCount) if (idOfSlot[s] == id) return s
        return -1
    }

    /** The keys changed under the word: its taps are placed on the new keys (the same key id; or, under another variant, the same letter). */
    private fun replay() {
        positions.clearTaps()
        for (i in 0 until length) {
            var slot = if (keyId[i] >= 0) slotOfId(keyId[i]) else -1
            if (keyId[i] >= 0 && slot >= 0 && positionsLetter(slot) != letter[i]) slot = -1
            if (slot < 0 && keyId[i] >= 0) slot = firstSlotOf(letter[i])
            if (slot >= 0) positions.putTap(i, letter[i], slot, dx[i], dy[i]) else positions.putNoTap(i, letter[i])
        }
    }

    private fun positionsLetter(slot: Int): Char = sigLetter[slot]

    private fun firstSlotOf(c: Char): Int {
        for (s in 0 until sigCount) if (sigLetter[s] == c) return s
        return -1
    }

    companion object {
        /** Letter keys of one page; a split keyboard with its repeated keys has about 30. */
        const val MAX_KEYS = 128

        /** Longer words keep the taps of their first letters only. */
        const val MAX_WORD = 48

        /** A page with fewer letter keys is not a letters page. */
        const val MIN_LETTERS = 10
    }
}
