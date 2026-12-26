package io.github.namanwtf.kaon.keyboard.touch

import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.KeyboardLayout

/**
 * "Learn how you type": which key a touch-down belongs to, with the boundaries between letter keys moved a little towards where
 * this user's taps really land, and the learning of that from taps that were clearly meant.
 *
 * **Key detection** ([keyAt]). The keyboard's own answer ([KeyboardGeometry.keyAt]) is the starting point. Only the boundary
 * between two letter keys can move (never one with the space bar, shift, delete or any other key), and only by at most
 * [MAX_SHIFT] of the smaller key's width (between neighbours of a row) or height (between rows). The boundary goes to where the
 * two keys' learned tap distributions meet ([TouchModel.Profile.offset], [TouchModel.Profile.spread]); with nothing learned that is
 * exactly where it always was. So the middle of every key (its central half each way) always types that key: no key can be lost.
 * With the setting off, on pages other than the letters, and before anything was learned for this layout and keyboard width,
 * [keyAt] gives exactly the keyboard's own answer.
 *
 * **Learning.** The keyboard view reports each plain tap on a letter key ([onTap]: the touch went down and up on the same key,
 * not a slide, a swipe, a flick or a long press), each backspace ([onDelete]), and the typing logic reports how each word ended
 * ([onWordEnded]). The taps of a word are learned only when the word was finished as it was typed (not auto-corrected, not
 * replaced by a suggestion, a flick word or an emoji), it is a real word (in the dictionary or learned: a slip left in the
 * text, with auto-correction off or in a name field, would teach the keyboard to make the same slip), every letter of it came
 * from such taps on one keyboard (the same layout and width), nothing was backspaced while it was typed, and the next word
 * was begun without the text being changed in between (a backspace, an undo, the cursor moved; [onDelete]) or the field was
 * left. Where [recording] is off
 * (password, incognito and no-learning fields, the incognito switch, fields where Kaon does not learn words) taps are not even
 * kept in memory.
 *
 * Everything runs on the main thread. Nothing here allocates on a touch, apart from making a profile for a layout and width the
 * first time something is learned for it, and the save timer [onLearned] may arm (at most once per save delay).
 */
class TouchKeys(
    private val model: TouchModel,
    /** False until the stored model was read: nothing is learned before (a late read would replace it). */
    private val ready: () -> Boolean = { true },
    /** Something was learned: the caller saves it soon (debounced). */
    private val onLearned: () -> Unit = {},
) {
    /** The "Learn how you type" setting. Off: the keyboard's own key detection and no learning. */
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) {
                dropTaps()
                wordTaps?.clearLearned()
            }
        }

    /**
     * Where the letters of the word being typed were tapped, for spatial auto-correct ([WordTaps]): told every layout and every
     * plain tap, whatever [enabled] and [recording] say, and given what was learned per key while [enabled], whenever the keys'
     * edges read the model (at a touch-down, as in 0.1.9).
     */
    var wordTaps: WordTaps? = null

    /** Taps in this field may be learned from. Off drops what was kept for the word in progress. */
    var recording: Boolean = false
        set(value) {
            field = value
            if (!value) dropTaps()
        }

    private var geometry: KeyboardGeometry? = null
    private var layout: KeyboardLayout? = null
    private var profileName: String? = null
    private var profile: TouchModel.Profile? = null
    private var seenVersion = -1L

    /** Per key index: a letter key, and its learned offset and spread in pixels (valid while [seenVersion] is current). */
    private var letter = BooleanArray(0)
    /** Per key index: the name its taps are learned under in the profile ([slotNameFor]). */
    private var slot = arrayOfNulls<String>(0)
    private var offX = FloatArray(0)
    private var offY = FloatArray(0)
    private var sprX = FloatArray(0)
    private var sprY = FloatArray(0)
    private var trained = false

    // the word being typed: the label of each tapped letter key, the name it learns under, and where the tap landed (key units)
    private val pendingLabel = arrayOfNulls<String>(MAX_WORD)
    private val pendingSlot = arrayOfNulls<String>(MAX_WORD)
    private val pendingX = FloatArray(MAX_WORD)
    private val pendingY = FloatArray(MAX_WORD)
    private var pendingCount = 0
    private var pendingSpoilt = false
    /** The profile the word's first tap was on: a fold or a language switch in the middle of a word spoils the word. */
    private var pendingProfile: String? = null
    /** [TouchModel.clears] at the word's first tap: a reset since then ("Reset how you type", clear all) drops the word. */
    private var pendingClears = 0L

    // the last finished word, learned once the next word begins without a backspace
    private val stagedSlot = arrayOfNulls<String>(MAX_WORD)
    private val stagedX = FloatArray(MAX_WORD)
    private val stagedY = FloatArray(MAX_WORD)
    private var stagedCount = 0
    private var stagedProfile: String? = null
    private var stagedClears = 0L

    /**
     * "Learn where you swipe": the swipes' offset is learned ([learnSwipe]) and handed to swipe typing ([swipeOffset]). Off:
     * nothing is learned or read for swipes (what was learned stays, and goes with "Reset" like the taps).
     */
    var swipeLearning: Boolean = false

    /** Swipes in this field may be learned from (not a password, incognito or no-learning field). Set with the field. */
    var swipeRecording: Boolean = false

    /**
     * How far this user's swipes on the keyboard in use lie from the keys, as a whole (`[key widths, row pitches]`, see
     * [TouchModel.Profile.swipeOffset]), or null when [swipeLearning] is off, the model is not read yet, this is not a letters
     * page or nothing was learned. Main thread; marks the profile used, as a touch-down does.
     */
    fun swipeOffset(): FloatArray? {
        if (!swipeLearning || !ready()) return null
        val name = profileName ?: return null
        val p = model.find(name) ?: return null
        val dx = p.swipeOffset(true)
        val dy = p.swipeOffset(false)
        return if (dx == 0f && dy == 0f) null else floatArrayOf(dx, dy)
    }

    /**
     * A swipe on the layout [layoutId] was kept as the word drawn, its stroke [dx] key widths and [dy] row pitches off that
     * word's keys: learned into the keyboard in use, if it is still that layout, [swipeLearning] is on and the field learns
     * ([swipeRecording]).
     */
    fun learnSwipe(layoutId: String, dx: Float, dy: Float) {
        if (!swipeLearning || !swipeRecording || !ready()) return
        val name = profileName ?: return
        if (!name.startsWith("$layoutId|")) return
        model.learnSwipe(model.profile(name), dx, dy)
        onLearned()
    }

    /** The name of the profile in use ("en_qwerty|full.1a2b3c4d|w416"), or null on a page that is not a letters page; for tests. */
    val currentProfile: String? get() = profileName

    /**
     * The view laid out [layout] into [geometry] (after every measure; not on a touch). [areaWidthDp] is the width of the keys'
     * area in dp: keyboards of a different width (outer and inner screen, sideways, one-handed) learn separately. [variant] names
     * the arrangement of the keys ([io.github.namanwtf.kaon.keyboard.KeyboardView.geometryVariant]: whole or split, and the key
     * set): each variant learns separately too. [keyId] gives each key on screen its own id under that variant
     * ([io.github.namanwtf.kaon.keyboard.KeyboardView.touchKeyId]); a key whose label another key on screen also shows (the
     * two copies of G of a split keyboard) learns under that id ([slotNameFor]), so each copy learns for its own thumb.
     * Nothing assumes that a row spans the whole width: keys are known by their label, taps are measured from their own key's
     * centre in key widths and heights, and a boundary only moves between two keys that touch on the same half (see [adjacent]).
     */
    fun bind(layout: KeyboardLayout, geometry: KeyboardGeometry, areaWidthDp: Float, variant: String = "", keyId: (Int) -> Int = { it }) {
        this.layout = layout
        this.geometry = geometry
        val n = layout.keys.size
        if (letter.size < n) {
            letter = BooleanArray(n); offX = FloatArray(n); offY = FloatArray(n); sprX = FloatArray(n); sprY = FloatArray(n)
            slot = arrayOfNulls(n)
        }
        var letters = 0
        for (i in 0 until n) {
            val k = layout.keys[i]
            letter[i] = k.type == KeyType.LETTER && k.text.isNotEmpty()
            if (letter[i]) letters++
        }
        for (i in n until letter.size) {
            letter[i] = false
            slot[i] = null
        }
        for (i in 0 until n) slot[i] = if (letter[i]) slotNameFor(layout, i, keyId) else null
        profileName = if (layout.isLetterPage && letters >= MIN_LETTERS && areaWidthDp > 0f) profileNameFor(layout.id, areaWidthDp, variant) else null
        profile = null
        seenVersion = -1L
        wordTaps?.let {
            it.bind(layout, geometry, variant, keyId)
            // what was learned for these keys comes with the next touch-down, when the keys' edges read the model again (as in
            // 0.1.9: a layout pass never looks the profile up, which would mark it used)
            it.clearLearned()
        }
    }

    /** The key a touch going down at ([x], [y]) presses. See the class comment. */
    fun keyAt(x: Float, y: Float): Int {
        val g = geometry ?: return -1
        val k0 = g.keyAt(x, y)
        if (!enabled || profileName == null || k0 < 0 || k0 >= g.keyCount || k0 >= letter.size || !letter[k0]) return k0
        if (seenVersion != model.version) refresh(g)
        if (!trained) return k0
        var k = k0
        // between rows: the row boundary under the finger, moved by what both keys learned
        val r = g.rowOf(k)
        if (y >= g.centerY(k)) {
            if (r < g.rowCount - 1) {
                val b = g.rowHitBottomOf(r)
                val below = g.keyAt(x, b + 0.5f)
                if (below >= 0 && below < letter.size && letter[below] && g.rowOf(below) == r + 1 && g.onRightHalf(below) == g.onRightHalf(k) &&
                    y >= moved(b, g.centerY(k), g.centerY(below), offY[k], offY[below], sprY[k], sprY[below], minOf(g.keyHeight(k), g.keyHeight(below)))
                ) k = below
            }
        } else if (r > 0) {
            val b = g.rowHitBottomOf(r - 1)
            val above = g.keyAt(x, b - 0.5f)
            if (above >= 0 && above < letter.size && letter[above] && g.rowOf(above) == r - 1 && g.onRightHalf(above) == g.onRightHalf(k) &&
                y < moved(b, g.centerY(above), g.centerY(k), offY[above], offY[k], sprY[above], sprY[k], minOf(g.keyHeight(k), g.keyHeight(above)))
            ) k = above
        }
        // between neighbours of the row
        val row = g.rowOf(k)
        if (x >= g.centerX(k)) {
            val right = k + 1
            if (right < g.rowEndExclusive(row) && letter[right] && adjacent(g, k, right) &&
                x >= moved(g.hitRightOf(k), g.centerX(k), g.centerX(right), offX[k], offX[right], sprX[k], sprX[right], minOf(g.keyWidth(k), g.keyWidth(right)))
            ) k = right
        } else {
            val left = k - 1
            if (left >= g.rowStart(row) && letter[left] && adjacent(g, left, k) &&
                x < moved(g.hitRightOf(left), g.centerX(left), g.centerX(k), offX[left], offX[k], sprX[left], sprX[k], minOf(g.keyWidth(k), g.keyWidth(left)))
            ) k = left
        }
        return k
    }

    /**
     * Keys [a] and [b] (left to right in one row) touch: they are on the same half of a split keyboard and nothing wider than
     * half a key lies between them (the gap of a split keyboard, however narrow, or a spacer keeps its boundary where it is).
     */
    private fun adjacent(g: KeyboardGeometry, a: Int, b: Int): Boolean =
        g.onRightHalf(a) == g.onRightHalf(b) && g.left[b] - g.right[a] < 0.5f * minOf(g.keyWidth(a), g.keyWidth(b))

    /**
     * The boundary [b] between a key centred at [c1] and the next one at [c2] (left to right, or top to bottom), moved to where
     * their learned distributions meet, by at most [MAX_SHIFT] x [size].
     */
    private fun moved(b: Float, c1: Float, c2: Float, o1: Float, o2: Float, s1: Float, s2: Float, size: Float): Float {
        val meet = ((c1 + o1) * s2 + (c2 + o2) * s1) / (s1 + s2)
        val cap = MAX_SHIFT * size
        return b + (meet - (c1 + c2) * 0.5f).coerceIn(-cap, cap)
    }

    private fun refresh(g: KeyboardGeometry) {
        val l = layout ?: return
        val name = profileName ?: return
        val p = model.find(name)
        seenVersion = model.version
        profile = p
        trained = p != null && p.weightOf(TouchModel.GLOBAL) > 0f
        val wt = wordTaps
        if (!trained || p == null) {
            wt?.clearLearned()
            return
        }
        val n = minOf(l.keys.size, g.keyCount)
        for (i in 0 until n) {
            if (!letter[i]) continue
            val s = p.slotOf(slot[i] ?: l.keys[i].text)
            val ox = p.offset(s, true)
            val oy = p.offset(s, false)
            val sx = p.spread(s, true)
            val sy = p.spread(s, false)
            offX[i] = ox * g.keyWidth(i)
            offY[i] = oy * g.keyHeight(i)
            sprX[i] = sx * g.keyWidth(i)
            sprY[i] = sy * g.keyHeight(i)
            wt?.setLearned(i, ox, oy, sx, sy)
        }
    }

    // ---- learning ----

    /**
     * A plain tap typed key [keyIndex]; it went down at ([x], [y]). A word whose finishing was confirmed (see the class comment)
     * is learned now that the next one begins.
     */
    fun onTap(keyIndex: Int, x: Float, y: Float) {
        val g = geometry ?: return
        val l = layout ?: return
        wordTaps?.onTap(keyIndex, x, y, g, l)
        if (!enabled || !recording || !ready()) return
        if (keyIndex < 0 || keyIndex >= g.keyCount || keyIndex >= l.keys.size || keyIndex >= letter.size || !letter[keyIndex]) return
        if (pendingCount == 0 && stagedCount > 0) learnStaged()
        if (profileName == null) {
            pendingSpoilt = true
            return
        }
        if (pendingCount == 0) {
            pendingProfile = profileName
            pendingClears = model.clears
        }
        if (pendingCount >= MAX_WORD || pendingProfile != profileName) {
            pendingSpoilt = true
            return
        }
        pendingLabel[pendingCount] = l.keys[keyIndex].text
        pendingSlot[pendingCount] = slot[keyIndex] ?: l.keys[keyIndex].text
        pendingX[pendingCount] = (x - g.centerX(keyIndex)) / g.keyWidth(keyIndex)
        pendingY[pendingCount] = (y - g.centerY(keyIndex)) / g.keyHeight(keyIndex)
        pendingCount++
    }

    /**
     * Backspace, or the text changed other than by typing (an undo, the cursor moved): neither the word being typed nor the one
     * just finished is learned.
     */
    fun onDelete() {
        stagedCount = 0
        if (pendingCount > 0) pendingSpoilt = true
    }

    /**
     * The typing logic finished the word [word]; [asTyped] is false when what went into the field is not what was typed (an
     * auto-correction, a suggestion, a flick word); [known] is true when the word is a real word (dictionary or learned). The
     * taps of the word are kept for learning if they spell it exactly. A word replaced by something else also drops the word
     * finished before (a correction picked for a word the user went back to).
     */
    fun onWordEnded(word: CharSequence, asTyped: Boolean, known: Boolean) {
        if (!asTyped) stagedCount = 0
        val ok = enabled && recording && asTyped && known && !pendingSpoilt && pendingCount > 0 && pendingProfile != null &&
            pendingProfile == profileName && spells(word)
        if (ok) {
            for (i in 0 until pendingCount) {
                stagedSlot[i] = pendingSlot[i]; stagedX[i] = pendingX[i]; stagedY[i] = pendingY[i]
            }
            stagedCount = pendingCount
            stagedProfile = pendingProfile
            stagedClears = pendingClears
        }
        pendingCount = 0
        pendingSpoilt = false
    }

    /** The field is left: the last finished word counts (nothing can backspace it any more); the word in progress does not. */
    fun onInputFinished() {
        if (enabled && recording && stagedCount > 0) learnStaged()
        dropTaps()
    }

    /**
     * Enter or the field's action (Send) ended the text: the last finished word counts now, before the app clears the field
     * (which would otherwise drop it as a change elsewhere, [onDelete]), so the last word of every message is learned too.
     */
    fun onTextEnded() {
        if (enabled && recording && stagedCount > 0) learnStaged()
    }

    /**
     * True if ([x], [y]) is within [slop] of the area where a touch going down presses key [index] ([keyAt]): with learned
     * edges the slop is measured from them, so a press on a moved edge holds while the finger trembles; otherwise, and for
     * keys whose edges never move, the keyboard's own [KeyboardGeometry.isNear]. Allocates nothing.
     */
    fun isNear(index: Int, x: Float, y: Float, slop: Float): Boolean {
        val g = geometry ?: return false
        if (!enabled || profileName == null || index < 0 || index >= g.keyCount || index >= letter.size || !letter[index]) {
            return g.isNear(index, x, y, slop)
        }
        if (seenVersion != model.version) refresh(g)
        if (!trained) return g.isNear(index, x, y, slop)
        for (dy in -1..1) for (dx in -1..1) if (keyAt(x + dx * slop, y + dy * slop) == index) return true
        return false
    }

    private fun spells(word: CharSequence): Boolean {
        var pos = 0
        for (i in 0 until pendingCount) {
            val label = pendingLabel[i] ?: return false
            while (pos < word.length && !isLetterLike(word[pos])) pos++
            if (pos + label.length > word.length) return false
            for (j in 0 until label.length) if (!word[pos + j].equals(label[j], ignoreCase = true)) return false
            pos += label.length
        }
        while (pos < word.length && !isLetterLike(word[pos])) pos++
        return pos == word.length
    }

    private fun isLetterLike(c: Char): Boolean {
        if (Character.isLetter(c)) return true
        val t = Character.getType(c)
        return t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()
    }

    private fun learnStaged() {
        val name = stagedProfile
        val n = stagedCount
        stagedCount = 0
        if (name == null || n == 0 || stagedClears != model.clears) return
        // asked of the model each time: it marks the profile used (so the one typed on most is never the one dropped)
        val p = model.profile(name)
        for (i in 0 until n) model.learn(p, stagedSlot[i]!!, stagedX[i], stagedY[i])
        onLearned()
    }

    private fun dropTaps() {
        pendingCount = 0
        pendingSpoilt = false
        stagedCount = 0
    }

    companion object {
        /** The most a boundary between two letter keys moves, as a share of the smaller key's width or height. */
        const val MAX_SHIFT = 0.25f

        /** Longer words are not learned from. */
        const val MAX_WORD = 48

        /** A page with fewer letter keys is not a letters page (a pad, a symbols page). */
        const val MIN_LETTERS = 10

        /** Keyboard widths are put in classes of this many dp, so a few dp of inset do not make a new profile. */
        const val WIDTH_CLASS_DP = 16

        /**
         * "en_qwerty|w416", or with a variant "en_qwerty|split-repeat.1a2b3c4d|w608": the keyboard's layout id, the geometry
         * variant ([io.github.namanwtf.kaon.keyboard.KeyboardView.geometryVariant]) and the width class.
         */
        fun profileNameFor(layoutId: String, areaWidthDp: Float, variant: String = ""): String {
            val w = Math.round(areaWidthDp / WIDTH_CLASS_DP) * WIDTH_CLASS_DP
            return if (variant.isEmpty()) "$layoutId|w$w" else "$layoutId|$variant|w$w"
        }

        /** The keyboard a profile is for, without its variant: "en_qwerty|w608" (what the settings count as one keyboard). */
        fun keyboardOf(profileName: String): String {
            val first = profileName.indexOf('|')
            val last = profileName.lastIndexOf('|')
            return if (first < 0 || first == last) profileName else profileName.substring(0, first) + profileName.substring(last)
        }

        /**
         * The name the taps on key [index] of [layout] are learned under: its label, unless a letter key with the same label
         * and a lower id ([keyId]) is on screen too (the right-hand copy of a key on both halves of a split keyboard), which
         * learns as "label#id". So the whole keyboard and the left copies learn by their letters, and each copy of a repeated
         * key for its own thumb.
         */
        internal fun slotNameFor(layout: KeyboardLayout, index: Int, keyId: (Int) -> Int): String {
            val text = layout.keys[index].text
            val id = keyId(index)
            for (j in layout.keys.indices) {
                if (j == index) continue
                val o = layout.keys[j]
                if (o.type == KeyType.LETTER && o.text == text && keyId(j) < id) return "$text#$id"
            }
            return text
        }
    }
}
