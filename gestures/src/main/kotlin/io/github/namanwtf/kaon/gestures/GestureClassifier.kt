package io.github.namanwtf.kaon.gestures

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Streaming classifier for ONE finger at a time (feed the primary pointer; ignore extra pointers).
 *
 * ## Usage
 * `onDown` -> any number of `onMove` -> `onUp` / `onCancel`. Each call returns the (usually empty) list of events
 * decided by that sample. While nothing has been decided the classifier is [Phase.PENDING]; the UI should show the
 * normal key-press feedback and not commit anything. Android delivers no events while the finger is still, so the
 * app must call [onTime] at [nextTimerMillis] (a posted `Handler` message is fine) for long presses to be detected.
 *
 * ## Decision table (all distances relative to the key under the finger at touch-down; H = key height, W = width)
 * Let `d` = straight-line displacement from touch-down, `path` = travelled length measured on a de-jittered
 * trajectory (it only grows in steps of at least 0.05 H, so sensor jitter and finger tremor while holding add
 * nothing), `slop = max(0.30 H, 3 dp)`.
 *
 * 1. **Trackpad** (decided as soon as the distance is reached, no waiting for lift)
 *    - touch-down on the space bar and `d >= 0.5 H` (space trackpad enabled), or
 *    - finger stayed within `slop` for `longPressMillis` (300 ms), then moved `d >= 0.35 H` (long-press trackpad
 *      enabled, key is not delete and has no long-press popup).
 *    Then [GestureEvent.TrackpadStart], [GestureEvent.TrackpadMove] per sample with whole steps, and
 *    [GestureEvent.TrackpadEnd] on lift. Steps: 0.35 H of horizontal travel per character at normal speed, with a
 *    speed gain (1x up to 3 H/s, rising linearly to `trackpadMaxGain` at 9 H/s); one line per 1.0 H vertical.
 * 2. **Long press** (no trackpad possible: key has a popup, or delete, or trackpad disabled): the finger stays within
 *    `slop` for 300 ms -> [GestureEvent.LongPress] (the app opens the popup / starts key repeat). Nothing else follows.
 * 3. **Swipe typing candidate** (touch-down on a letter, swipe typing enabled; decided early while moving):
 *    - `path >= max(2.7 W, flickMaxPath)` and `d >= flickMinVertical`; or
 *    - the finger is not flick-fast (did not reach the flick distance within 250 ms), has been moving for more than
 *      250 ms, is `>= flickMinVertical` away and has left the key rectangle (plus slop): a slow slide off the key; or
 *    - the path is curved (`d/path < 0.6`), `d >= 0.5 H` and the finger left the key.
 *    -> [GestureEvent.SwipeTypingCandidate]; every later sample belongs to the swipe engine.
 *    None of these is decided while the stroke may still be a long flick up (see 4b): it goes mainly up (within the flick-up
 *    angle), is straight (farthest distance / path up to it at least [GestureSettings.flickUpLongMinStraightness], and no point
 *    farther from the line start-finger than [GestureSettings.flickUpLongMaxBow] of its length), has not
 *    come back, started as fast as a flick up must, and is younger than [GestureSettings.flickUpLongMaxTotalMillis]. The moment
 *    one of those fails (the path bends, reverses or turns sideways, as every swiped word does) the rules above apply again;
 *    the app has kept every sample, so nothing of the stroke is lost.
 * 4. **Flick**: the major axis displacement is `>= 0.6 H` (up/down) or `>= 1.0 H` (left/right); the minor axis is at
 *    most 0.65 x major (about 33 degrees from the axis); that distance was first reached within 250 ms of touch-down;
 *    `path <= 2.0 H`; `d/path >= 0.75` (straight). On lift it must additionally hold that the stroke lasted at most
 *    500 ms and the lift point is at least 80 % of the farthest point (not a "swipe and come back").
 *    Keys that cannot be swipe-typing starts (not a letter, or swipe typing off) commit the flick as soon as the
 *    conditions hold; letters wait for the lift because the same early motion may still turn into a swipe-typing
 *    path (e.g. `a` -> `q` is exactly one key up).
 * 4b. **Long flick up** (0.1.7): a flick up that the rules above refuse because it went too far (out of the keyboard, over
 *    the suggestion bar) or took longer than 700 ms is still a flick up when, at some moment, it was at least
 *    `flickUpSlowKeyHeights` (1.3 H) up, within the flick-up angle, straight (see 3) and had started fast enough
 *    (`flickUpMaxMillis` / `flickUpSlowMillis`), and at the lift: the stroke lasted at most `flickUpLongMaxTotalMillis`
 *    (800 ms), is still straight up to its highest point (a hook of at most [LONG_TAIL_FRACTION] of the path after it is
 *    left out), ended at 80 % of its farthest point at least and drifted sideways no more than the angle allows. With swipe
 *    typing on it must also end [LONG_ABOVE_TOP_KEYS] key heights above [letterAreaTop] (in the bar or beyond) or have gone
 *    [LONG_SWIPE_MIN_UP_KEYS] key heights up, so that short straight swiped words ("no", "by") stay words. It is reported
 *    as [GestureEvent.FlickUp] with `long = true`.
 *    Space (trackpad on) and delete never flick. A flick whose direction is switched off in the settings, or that
 *    the key does not declare in [KeyTouch.supportedFlicks], is treated as a tap (the key is simply pressed).
 * 5. **Tap**: everything else on lift. Jitter, slow drift inside the dead zone (`slop` .. flick distance) and
 *    strokes whose gesture is switched off all become [GestureEvent.Tap], so a keystroke is never swallowed.
 *    [GestureEvent.Cancelled] is only produced by [onCancel].
 *
 * ## What the app must do
 *  - Feed one finger only: filter to the primary pointer before calling in (extra pointers are the app's job).
 *  - On [GestureEvent.SwipeTypingCandidate] only the start point is reported; the app must have buffered every raw
 *    sample since touch-down to replay them into the swipe engine.
 *  - Call [onTime] at [nextTimerMillis] so long presses are seen while the finger is still.
 *  - Non-finite coordinates are ignored.
 *
 * All decisions use only samples seen so far and the settings, so the classifier is deterministic: the same
 * samples always give the same events. Not thread safe; call from the UI thread.
 */
class GestureClassifier(var settings: GestureSettings = GestureSettings()) {

    enum class Phase {
        /** No touch in progress. */
        IDLE,

        /** Touch in progress and still undecided: tap, flick, long press, swipe or trackpad. */
        PENDING,

        /** A one-shot decision (flick / long press) was emitted; the rest of the stroke is ignored. */
        RESOLVED,

        /** Trackpad mode. */
        TRACKPAD,

        /** Swipe-typing mode (stroke belongs to the swipe engine). */
        SWIPE_TYPING,
    }

    var phase: Phase = Phase.IDLE
        private set

    private var key: KeyTouch? = null
    private var t0 = 0L
    private var x0 = 0f
    private var y0 = 0f
    private var curX = 0f
    private var curY = 0f
    private var lastT = 0L
    private var path = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var maxDist = 0f
    private var tCross = -1L
    private var tCrossUp = -1L
    private var upArmed = false
    /** The largest upward travel of this stroke, so that a late sideways drift is judged against what the thumb really did upwards. */
    private var maxUp = 0f
    private var tCrossUpLarge = -1L
    /** Path length when the farthest point so far was reached: the straightness of the stroke up to there ignores a recoil after it. */
    private var pathAtMax = 0f
    /** The stroke has been a long flick up at some moment (see 4b). */
    private var longArmed = false
    /** Swipe typing would have claimed the stroke but waited because it might be a long flick up: if it is none, it is swipe typing. */
    private var swipeHeld = false
    /** The highest point so far, the path length and the number of bend points kept when it was reached (see [straightForLongFlick]). */
    private var topX = 0f
    private var topY = 0f
    private var pathAtTop = 0f
    private var bendNAtTop = 0

    /**
     * Top of the letter rows in view pixels (NaN: not known). With swipe typing on, a long flick up must end clearly above it,
     * in the suggestion bar or beyond, or travel [LONG_SWIPE_MIN_UP_KEYS] key heights (see 4b): a short swiped word such as
     * "no" or "by" is a straight line inside the letters.
     */
    var letterAreaTop: Float = Float.NaN

    // a coarse copy of the stroke (one point per BEND_STEP key heights of travel), for the long flick up's bend test; allocated once
    private val bendX = FloatArray(BEND_POINTS)
    private val bendY = FloatArray(BEND_POINTS)
    private var bendN = 0
    private var bendLastX = 0f
    private var bendLastY = 0f
    private var bendStep = 1f
    private var longPressChecked = false
    private var longPressArmed = false

    // thresholds derived at touch-down (pixels)
    private var keyW = 1f
    private var keyH = 1f
    private var slop = 1f
    private var pathStep = 1f
    private var flickMinV = 1f
    private var flickMinH = 1f
    private var flickMaxPath = 1f
    private var flickMinVUp = 1f
    private var flickLargeVUp = 1f
    private var flickUpMaxPath = 1f
    private var swipePath = 1f
    private var spaceTrackpadStart = 1f
    private var longPressTrackpadStart = 1f
    private var stepPx = 1f
    private var linePx = 1f

    // trackpad state
    private var accX = 0f
    private var accY = 0f
    private var speedEma = 0f

    /** Time at which the app should call [onTime] to detect a long press, or null if no timer is needed. */
    fun nextTimerMillis(): Long? =
        if (phase == Phase.PENDING && !longPressChecked) t0 + settings.longPressMillis else null

    fun onDown(x: Float, y: Float, timeMs: Long, key: KeyTouch): List<GestureEvent> {
        val out = ArrayList<GestureEvent>(2)
        if (phase != Phase.IDLE) cancelInto(out)
        val s = settings
        // a broken first sample is replaced by the key centre so the stroke is still tracked (and still typed)
        val px = if (x.isFinite()) x else (key.bounds.left + key.bounds.right) / 2f
        val py = if (y.isFinite()) y else (key.bounds.top + key.bounds.bottom) / 2f
        this.key = key
        t0 = timeMs; lastT = timeMs
        x0 = px; y0 = py; curX = px; curY = py
        path = 0f; anchorX = px; anchorY = py; maxDist = 0f; tCross = -1L; tCrossUp = -1L; tCrossUpLarge = -1L; upArmed = false; maxUp = 0f
        pathAtMax = 0f; longArmed = false; swipeHeld = false
        topX = px; topY = py; pathAtTop = 0f; bendNAtTop = 0
        bendN = 0; bendLastX = px; bendLastY = py
        longPressChecked = false; longPressArmed = false
        accX = 0f; accY = 0f; speedEma = 0f
        keyW = max(1f, key.bounds.width)
        keyH = max(1f, key.bounds.height)
        slop = max(max(s.tapSlopKeyHeights * keyH, s.minSlopDp * s.density), s.touchSlopPx)
        pathStep = max(0.05f * keyH, 1f)
        bendStep = max(BEND_STEP * keyH, 1f)
        val sens = s.sensitivity
        // thresholds never fall below 1.5 x slop, so jitter alone can never satisfy them
        // and never below the dp floors, so a small keyboard does not turn a rolling thumb into a flick
        flickMinV = max(max(s.flickMinVerticalKeyHeights * keyH / sens, slop * 1.5f), s.minFlickVerticalDp * s.density)
        flickMinH = max(max(s.flickMinHorizontalKeyHeights * keyH / sens, slop * 1.5f), s.minFlickHorizontalDp * s.density)
        flickMaxPath = max(s.flickMaxPathKeyHeights * keyH, max(flickMinV, flickMinH) * 1.2f)
        flickMinVUp = max(max(max(s.flickUpMinKeyHeights * keyH / sens, slop * 1.5f), s.flickUpMinDp * s.density / sens), s.minFlickVerticalDp * s.density)
        // a clearly large flick may take longer: the slow rule's distance is never below the normal one, and the path cap allows it
        flickLargeVUp = max(max(s.flickUpSlowKeyHeights * keyH / sens, s.flickUpSlowMinDp * s.density / sens), flickMinVUp * 1.15f)
        flickUpMaxPath = max(s.flickUpMaxPathKeyHeights * keyH, flickLargeVUp * 1.2f)
        swipePath = max(s.swipeStartKeyWidths * keyW, flickMaxPath)
        spaceTrackpadStart = max(s.spaceTrackpadStartKeyHeights * keyH / sens, slop * 1.2f)
        longPressTrackpadStart = max(s.longPressTrackpadStartKeyHeights * keyH / sens, slop * 0.8f)
        // the caret's speed is not the user's "how firm must a gesture be": sensitivity does not scale it
        stepPx = max(1f, s.trackpadStepKeyHeights * keyH)
        linePx = max(1f, s.trackpadLineKeyHeights * keyH)
        phase = Phase.PENDING
        return out
    }

    fun onMove(x: Float, y: Float, timeMs: Long): List<GestureEvent> {
        if (phase == Phase.IDLE) return emptyList()
        if (!x.isFinite() || !y.isFinite()) return emptyList() // ignore broken samples
        scratch.clear()
        advance(x, y, timeMs, scratch)
        return drain()
    }

    private val scratch = ArrayList<GestureEvent>(2)

    private fun drain(): List<GestureEvent> =
        if (scratch.isEmpty()) emptyList() else scratch.toList().also { scratch.clear() }

    /** Advance the clock without a new position (long-press timer). */
    fun onTime(timeMs: Long): List<GestureEvent> {
        if (phase != Phase.PENDING) return emptyList()
        scratch.clear()
        checkLongPress(timeMs, scratch)
        return drain()
    }

    fun onUp(x: Float, y: Float, timeMs: Long): List<GestureEvent> {
        if (phase == Phase.IDLE) return emptyList()
        val out = ArrayList<GestureEvent>(2)
        val fx = if (x.isFinite()) x else curX
        val fy = if (y.isFinite()) y else curY
        advance(fx, fy, timeMs, out)
        val k = key!!
        when (phase) {
            Phase.PENDING -> {
                val dir = evalFlick(timeMs, isFinal = true)
                if (dir != null && flickAllowed(dir)) out += flickEvent(dir, long = dir == FlickDir.UP && finalUpKind(timeMs) == UP_LONG)
                // held back only for the long flick up, which it did not become: what the rules of 0.1.6 had decided on the way
                else if (swipeHeld && settings.swipeTypingEnabled && k.type == KeyType.LETTER) out += GestureEvent.SwipeTypingCandidate(k.keyId, x0, y0, t0)
                else out += GestureEvent.Tap(k.keyId, fx, fy)
            }
            Phase.TRACKPAD -> out += GestureEvent.TrackpadEnd
            else -> {}
        }
        reset()
        return out
    }

    fun onCancel(): List<GestureEvent> {
        if (phase == Phase.IDLE) return emptyList()
        val out = ArrayList<GestureEvent>(2)
        cancelInto(out)
        return out
    }

    /** Convenience for tests and offline analysis: run a whole recorded stroke through a fresh state. */
    fun replay(key: KeyTouch, events: List<PointerEvent>): List<GestureEvent> {
        val out = ArrayList<GestureEvent>()
        for (e in events) {
            val timer = nextTimerMillis()
            if (timer != null && e.timeMs >= timer) out += onTime(timer)
            when (e.action) {
                PointerAction.DOWN -> out += onDown(e.x, e.y, e.timeMs, key)
                PointerAction.MOVE -> out += onMove(e.x, e.y, e.timeMs)
                PointerAction.UP -> out += onUp(e.x, e.y, e.timeMs)
                PointerAction.CANCEL -> out += onCancel()
            }
        }
        return out
    }

    // ---------------------------------------------------------------------------------------------------------------

    private fun cancelInto(out: MutableList<GestureEvent>) {
        if (phase == Phase.TRACKPAD) out += GestureEvent.TrackpadEnd
        out += GestureEvent.Cancelled
        reset()
    }

    private fun reset() {
        phase = Phase.IDLE
        key = null
    }

    private fun advance(x: Float, y: Float, t: Long, out: MutableList<GestureEvent>) {
        if (phase == Phase.PENDING) checkLongPress(t, out) // judged on the movement up to the previous sample
        val prevX = curX
        val prevY = curY
        val prevT = lastT
        // path length is measured on a de-jittered trajectory: it only grows in steps of at least pathStep
        val stepLen = hypot(x - anchorX, y - anchorY)
        if (stepLen >= pathStep) {
            path += stepLen
            anchorX = x; anchorY = y
        }
        curX = x; curY = y; lastT = t
        if (hypot(x - bendLastX, y - bendLastY) >= bendStep) {
            if (bendN == BEND_POINTS) {
                // full: keep every other point and space the next ones twice as far (the whole stroke stays covered)
                for (i in 0 until BEND_POINTS / 2) { bendX[i] = bendX[2 * i + 1]; bendY[i] = bendY[2 * i + 1] }
                bendN = BEND_POINTS / 2
                bendNAtTop /= 2 // the kept points are the odd ones: as many as there were odd indices below it
                bendStep *= 2f
            }
            bendX[bendN] = x; bendY[bendN] = y; bendN++
            bendLastX = x; bendLastY = y
        }
        val dx = x - x0
        val dy = y - y0
        val dist = hypot(dx, dy)
        if (dist > maxDist) {
            maxDist = dist
            pathAtMax = path
        }
        if (-dy > maxUp) {
            maxUp = -dy
            topX = x; topY = y; pathAtTop = path; bendNAtTop = bendN
        }
        if (tCross < 0 && (abs(dy) >= flickMinV || abs(dx) >= flickMinH)) tCross = t
        if (tCrossUp < 0 && -dy >= flickMinVUp) tCrossUp = t
        if (tCrossUpLarge < 0 && -dy >= flickLargeVUp) tCrossUpLarge = t
        // flick up is armed the first time the stroke is a flick up; a lift recoil afterwards cannot undo that
        if (!upArmed && phase == Phase.PENDING && evalFlickUp(t, isFinal = false) != null) upArmed = true
        if (!longArmed && phase == Phase.PENDING && longFlickUpNow(t)) longArmed = true
        when (phase) {
            Phase.TRACKPAD -> trackpadMove(x - prevX, y - prevY, t - prevT, out)
            Phase.PENDING -> decideEarly(t, dist, out)
            else -> {}
        }
    }

    private fun trackpadEligibleForLongPress(k: KeyTouch) =
        settings.longPressTrackpadEnabled && k.type != KeyType.DELETE && !k.hasLongPressPopup

    private fun checkLongPress(t: Long, out: MutableList<GestureEvent>) {
        if (longPressChecked || t - t0 < settings.longPressMillis) return
        longPressChecked = true
        if (maxDist > slop) return // already moving: not a long press
        val k = key!!
        if (trackpadEligibleForLongPress(k)) {
            longPressArmed = true
        } else if (k.type == KeyType.DELETE || k.hasLongPressPopup) {
            // only keys with a long-press meaning (key repeat / alternates popup) report it
            out += GestureEvent.LongPress(k.keyId)
            phase = Phase.RESOLVED
        }
        // any other key: a long press means nothing, the stroke stays pending and lifting commits the key (Tap)
    }

    private fun decideEarly(t: Long, dist: Float, out: MutableList<GestureEvent>) {
        val k = key!!
        val s = settings
        if (k.type == KeyType.SPACE && s.spaceTrackpadEnabled && dist >= spaceTrackpadStart ||
            longPressArmed && dist >= longPressTrackpadStart
        ) {
            startTrackpad(k, out)
            return
        }
        val swipeEligible = s.swipeTypingEnabled && k.type == KeyType.LETTER
        if (swipeEligible) {
            if (shouldSwipe(k, t, dist)) {
                out += GestureEvent.SwipeTypingCandidate(k.keyId, x0, y0, t0)
                phase = Phase.SWIPE_TYPING
            }
        } else {
            val dir = evalFlick(t, isFinal = false)
            // flick up waits for the lift (see pendingFlick): the finger may still slide back, and a slow drift is not a flick
            if (dir != null && !(dir == FlickDir.UP && k.type == KeyType.LETTER) && flickAllowed(dir)) {
                out += flickEvent(dir)
                phase = Phase.RESOLVED
            }
        }
    }

    private fun shouldSwipe(k: KeyTouch, t: Long, dist: Float): Boolean {
        if (!swipeByShape(k, t, dist)) return false
        // a straight stroke upward may still be a long flick up toward the suggestion bar: swipe typing waits until it bends
        // (or, if it never does, until the lift)
        if (mayBeLongFlickUp(t)) {
            swipeHeld = true
            return false
        }
        return true
    }

    /** The rules of swipe typing on their own (3): long, slow off the key, or curved. */
    private fun swipeByShape(k: KeyTouch, t: Long, dist: Float): Boolean {
        if (path >= swipePath && dist >= flickMinV) return true
        val outside = k.bounds.isOutside(curX, curY, slop)
        if (!outside) return false
        val flickFast = tCross >= 0 && tCross - t0 <= settings.flickMaxMillis
        if (!flickFast && t - t0 > settings.flickMaxMillis && dist >= flickMinV) return true
        if (path > 0f && dist / path < CURVED && dist >= 0.5f * keyH) return true
        return false
    }

    private fun startTrackpad(k: KeyTouch, out: MutableList<GestureEvent>) {
        phase = Phase.TRACKPAD
        accX = 0f; accY = 0f; speedEma = 0f
        out += GestureEvent.TrackpadStart(k.keyId)
    }

    private fun trackpadMove(dxPx: Float, dyPx: Float, dtMs: Long, out: MutableList<GestureEvent>) {
        val s = settings
        val dt = max(1L, dtMs) / 1000f
        val inst = abs(dxPx) / keyH / dt
        speedEma = 0.6f * speedEma + 0.4f * inst
        val start = s.trackpadAccelStartKeyHeightsPerSecond
        val ramp = ((speedEma - start) / (2f * start)).coerceIn(0f, 1f)
        val gain = 1f + (s.trackpadMaxGain - 1f) * ramp
        accX += dxPx * gain / stepPx
        accY += dyPx / linePx
        val sx = accX.toInt()
        val sy = accY.toInt()
        accX -= sx
        accY -= sy
        if (sx != 0 || sy != 0) out += GestureEvent.TrackpadMove(sx, sy)
    }

    /** Which flick, if any, the stroke seen so far qualifies as. Pure function of the stored stroke state. */
    private fun evalFlick(t: Long, isFinal: Boolean): FlickDir? {
        val s = settings
        val dx = curX - x0
        val dy = curY - y0
        val ax = abs(dx)
        val ay = abs(dy)
        val vertical = ay >= ax
        // an armed flick up is judged on its own at the lift, wherever the finger has drifted to since
        if (isFinal && (upArmed || longArmed)) return evalFlickUpFinal(t)
        if (vertical && dy < 0) return evalFlickUp(t, isFinal)
        val major = if (vertical) ay else ax
        val minor = if (vertical) ax else ay
        if (major < (if (vertical) flickMinV else flickMinH)) return null
        if (minor > s.flickAxisTolerance * major) return null
        if (tCross < 0 || tCross - t0 > s.flickMaxMillis) return null
        if (path > flickMaxPath) return null
        val dist = hypot(dx, dy)
        if (path <= 0f || dist / path < s.flickMinStraightness) return null
        if (isFinal) {
            if (t - t0 > s.flickMaxTotalMillis) return null
            if (dist < RETURN_FRACTION * maxDist) return null
        }
        return if (vertical) (if (dy < 0) FlickDir.UP else FlickDir.DOWN) else (if (dx < 0) FlickDir.LEFT else FlickDir.RIGHT)
    }

    /**
     * Flick up. Not final: is the stroke a flick up at this very moment (it arms the flick). Final (at the lift, or for the cue):
     * it was armed, it is not too slow overall, and the finger has not slid back.
     */
    private fun evalFlickUp(t: Long, isFinal: Boolean): FlickDir? {
        if (isFinal) {
            if (!upArmed) return null
            if (t - t0 > settings.flickUpMaxTotalMillis) return null
            if (hypot(curX - x0, curY - y0) < RETURN_FRACTION * maxDist || curY >= y0) return null
            // arming looked at the stroke at one moment; the lift also looks at where it went since: a long drag (more than
            // the path limit) or a sideways drift wider than the angle allows against the largest upward travel is no flick
            if (maxDist > flickUpMaxPath) return null
            if (abs(curX - x0) > settings.flickUpAxisTolerance * maxUp) return null
            return FlickDir.UP
        }
        val s = settings
        val dx = curX - x0
        val dy = curY - y0
        val up = -dy
        if (up < flickMinVUp) return null
        if (abs(dx) > s.flickUpAxisTolerance * up) return null
        // quick: the minimum travel within flickUpMaxMillis; or slower but clearly large: flickLargeVUp within flickUpSlowMillis
        val quick = tCrossUp >= 0 && tCrossUp - t0 <= s.flickUpMaxMillis
        val slowButLarge = s.flickUpSlowMillis > 0 && tCrossUpLarge >= 0 && tCrossUpLarge - t0 <= s.flickUpSlowMillis
        if (!quick && !slowButLarge) return null
        if (path > flickUpMaxPath) return null
        val dist = hypot(dx, dy)
        if (path <= 0f || dist / path < s.flickUpMinStraightness) return null
        return FlickDir.UP
    }

    /** Flick up at the lift: by the rules of the quick flick, or else by the long one (4b). */
    private fun evalFlickUpFinal(t: Long): FlickDir? = if (finalUpKind(t) != UP_NONE) FlickDir.UP else null

    /** Which rule a lift now would be a flick up by: [UP_SHORT], [UP_LONG] or [UP_NONE]. Changes nothing. */
    private fun finalUpKind(t: Long): Int = when {
        upArmed && evalFlickUp(t, isFinal = true) != null -> UP_SHORT
        longArmed && longFlickUpFinal(t) -> UP_LONG
        else -> UP_NONE
    }

    /**
     * Straight enough for a long flick up: (1) farthest distance / path length up to there (a recoil after it does not count) at
     * least [GestureSettings.flickUpLongMinStraightness], which rules out going back and forth; and (2) no point of the stroke
     * farther from the straight line between the start and the finger than [GestureSettings.flickUpLongMaxBow] times its
     * length, which rules out a turn, an S or a corner (a thumb arc bows a few percent).
     */
    private fun straightForLongFlick(): Boolean {
        // a short tail after the highest point (a thumb hooking sideways or down as it lifts) is left out: the stroke is judged
        // up to there; a longer one is judged whole, against where the finger is now
        val tailOnly = pathAtTop > 0f && path - pathAtTop <= LONG_TAIL_FRACTION * pathAtTop
        val ex = if (tailOnly) topX else curX
        val ey = if (tailOnly) topY else curY
        val n = if (tailOnly) bendNAtTop else bendN
        val cx = ex - x0
        val cy = ey - y0
        val len = hypot(cx, cy)
        if (len <= 0f) return false
        val reach = if (tailOnly) len else maxDist
        val along = if (tailOnly) pathAtTop else pathAtMax
        if (along <= 0f || reach < settings.flickUpLongMinStraightness * along) return false
        val limit = settings.flickUpLongMaxBow * len * len // compared with |cross| = distance * len
        for (i in 0 until n) {
            if (abs(cx * (bendY[i] - y0) - cy * (bendX[i] - x0)) > limit) return false
        }
        return true
    }

    /** The upward start was as fast as a flick up must be: the minimum travel within 250 ms, or 1.3 H within 480 ms. */
    private fun upStartedFast(): Boolean {
        val s = settings
        val quick = tCrossUp >= 0 && tCrossUp - t0 <= s.flickUpMaxMillis
        val slowButLarge = s.flickUpSlowMillis > 0 && tCrossUpLarge >= 0 && tCrossUpLarge - t0 <= s.flickUpSlowMillis
        return quick || slowButLarge
    }

    /** Is the stroke a long flick up at this very moment (it arms it, see 4b)? */
    private fun longFlickUpNow(t: Long): Boolean {
        val s = settings
        if (s.flickUpLongMaxTotalMillis <= 0 || t - t0 > s.flickUpLongMaxTotalMillis) return false
        val up = y0 - curY
        if (up < flickLargeVUp) return false
        if (abs(curX - x0) > s.flickUpAxisTolerance * up) return false
        return upStartedFast() && straightForLongFlick()
    }

    /** At the lift: an armed long flick up that is still one (time, straightness, no return, no sideways drift). */
    private fun longFlickUpFinal(t: Long): Boolean {
        val s = settings
        if (t - t0 > s.flickUpLongMaxTotalMillis) return false
        if (curY >= y0) return false
        // with swipe typing on, short straight swiped words ("no", "by") stay words: the stroke must end clearly above the
        // letters (in the bar or beyond) or be long
        if (s.swipeTypingEnabled && maxUp < LONG_SWIPE_MIN_UP_KEYS * keyH && !endsAboveLetters()) return false
        if (hypot(curX - x0, curY - y0) < RETURN_FRACTION * maxDist) return false
        if (abs(curX - x0) > s.flickUpAxisTolerance * maxUp) return false
        return straightForLongFlick()
    }

    /**
     * While the stroke from a letter goes straight up (it may turn out to be a long flick up), swipe typing must not claim it.
     * False as soon as it bends, comes back, turns sideways, started too slowly or lasted too long, or flick up is off here.
     */
    private fun mayBeLongFlickUp(t: Long): Boolean {
        val s = settings
        if (s.flickUpLongMaxTotalMillis <= 0 || t - t0 > s.flickUpLongMaxTotalMillis) return false
        if (!flickAllowed(FlickDir.UP)) return false
        val dx = curX - x0
        val up = y0 - curY
        if (up <= 0f || abs(dx) > s.flickUpAxisTolerance * up) return false
        if (!straightForLongFlick()) return false
        if (hypot(dx, up) < RETURN_FRACTION * maxDist) return false
        // a slow start rules it out once the time a flick up has to reach its distance is over
        return upStartedFast() || t - t0 <= max(s.flickUpMaxMillis, s.flickUpSlowMillis)
    }

    /**
     * The flick the stroke so far would be if the finger lifted now, or null. Asked while the finger is down so that the
     * keyboard can show what a flick up would insert (and stop showing it when the finger slides back or the stroke is too
     * slow or too far). Changes nothing.
     */
    fun pendingFlick(nowMs: Long = lastT): FlickDir? {
        if (phase != Phase.PENDING) return null
        val dir = evalFlick(maxOf(nowMs, lastT), isFinal = true) ?: return null
        return if (flickAllowed(dir)) dir else null
    }

    /**
     * The time after which a lift would no longer be a flick up however the finger moves (the stroke has lasted too long),
     * or null while no stroke is down. A finger that rests still sends no samples, so the cue needs this to end on time.
     */
    fun flickUpDeadlineMs(): Long? = when {
        phase != Phase.PENDING -> null
        // the long rule's time only once the stroke has been a long flick; a quick flick keeps its own
        longArmed -> t0 + max(settings.flickUpMaxTotalMillis, settings.flickUpLongMaxTotalMillis)
        else -> t0 + settings.flickUpMaxTotalMillis
    }

    /**
     * Decides the stroke now if a flick up is pending (see [pendingFlick]): used when another finger lands, so that a flick
     * that was already clear is kept and not turned into a key press by the second finger. Nothing otherwise.
     */
    fun commitPendingFlick(): List<GestureEvent> {
        // only a flick up waits for the lift; any other stroke is aborted by the second finger, as it always was
        val dir = pendingFlick()?.takeIf { it == FlickDir.UP } ?: return emptyList()
        val long = finalUpKind(lastT) == UP_LONG
        phase = Phase.RESOLVED
        return listOf(flickEvent(dir, long = long))
    }

    private fun flickAllowed(dir: FlickDir): Boolean {
        val k = key!!
        val s = settings
        if (k.type == KeyType.DELETE) return false
        if (!k.supports(dir)) return false
        if (k.type == KeyType.SPACE && s.spaceTrackpadEnabled) return false
        return when (dir) {
            FlickDir.UP -> s.flickUpEnabled
            FlickDir.DOWN -> s.flickDownEnabled
            FlickDir.LEFT -> s.flickLeftEnabled
            FlickDir.RIGHT -> s.flickRightEnabled
        }
    }

    /** The finger is clearly above the letter rows now (in the suggestion bar or beyond), as the long flick up's rule counts it. */
    private fun endsAboveLetters(): Boolean = letterAreaTop.isFinite() && curY <= letterAreaTop - LONG_ABOVE_TOP_KEYS * keyH

    private fun flickEvent(dir: FlickDir, long: Boolean = false): GestureEvent {
        val id = key!!.keyId
        return when (dir) {
            FlickDir.UP -> GestureEvent.FlickUp(id, long, endedAboveLetters = long && endsAboveLetters())
            FlickDir.DOWN -> GestureEvent.FlickDown(id)
            FlickDir.LEFT -> GestureEvent.FlickLeft(id)
            FlickDir.RIGHT -> GestureEvent.FlickRight(id)
        }
    }

    private companion object {
        /** Below this displacement/path ratio a stroke leaving its key is considered a curved swipe-typing path. */
        const val CURVED = 0.6f

        /** A flick must end at least this fraction of its farthest excursion away from the start. */
        const val RETURN_FRACTION = 0.8f

        /**
         * A tail after the highest point of at most this share of the path up to there is left out of the long flick's bend
         * test: a thumb that hooks half a key height as it lifts after a 3 key-height flick (17 %) still flicks.
         */
        const val LONG_TAIL_FRACTION = 0.2f

        /** With swipe typing on, a long flick up that does not end above the letters must travel this many key heights up. */
        const val LONG_SWIPE_MIN_UP_KEYS = 2.5f

        /** "Clearly above the letters": this many key heights above the top of the letter rows. */
        const val LONG_ABOVE_TOP_KEYS = 0.3f

        private const val UP_NONE = 0
        private const val UP_SHORT = 1
        private const val UP_LONG = 2

        /** The bend test of the long flick up keeps one point per this many key heights of travel... */
        const val BEND_STEP = 0.1f

        /** ...and at most this many: when full, every other one is dropped and the spacing doubles. */
        const val BEND_POINTS = 100
    }
}
