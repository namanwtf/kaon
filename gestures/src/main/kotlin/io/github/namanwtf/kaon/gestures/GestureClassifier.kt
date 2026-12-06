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
 * 4. **Flick**: the major axis displacement is `>= 0.6 H` (up/down) or `>= 1.0 H` (left/right); the minor axis is at
 *    most 0.65 x major (about 33 degrees from the axis); that distance was first reached within 250 ms of touch-down;
 *    `path <= 2.0 H`; `d/path >= 0.75` (straight). On lift it must additionally hold that the stroke lasted at most
 *    500 ms and the lift point is at least 80 % of the farthest point (not a "swipe and come back").
 *    Keys that cannot be swipe-typing starts (not a letter, or swipe typing off) commit the flick as soon as the
 *    conditions hold; letters wait for the lift because the same early motion may still turn into a swipe-typing
 *    path (e.g. `a` -> `q` is exactly one key up).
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
    private var tCrossUpLarge = -1L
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
    private var spaceSwipeMin = 1f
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
        path = 0f; anchorX = px; anchorY = py; maxDist = 0f; tCross = -1L; tCrossUp = -1L; tCrossUpLarge = -1L
        longPressChecked = false; longPressArmed = false
        accX = 0f; accY = 0f; speedEma = 0f
        keyW = max(1f, key.bounds.width)
        keyH = max(1f, key.bounds.height)
        slop = max(max(s.tapSlopKeyHeights * keyH, s.minSlopDp * s.density), s.touchSlopPx)
        pathStep = max(0.05f * keyH, 1f)
        val sens = s.sensitivity
        // thresholds never fall below 1.5 x slop, so jitter alone can never satisfy them
        // and never below the dp floors, so a small keyboard does not turn a rolling thumb into a flick
        flickMinV = max(max(s.flickMinVerticalKeyHeights * keyH / sens, slop * 1.5f), s.minFlickVerticalDp * s.density)
        flickMinH = max(max(s.flickMinHorizontalKeyHeights * keyH / sens, slop * 1.5f), s.minFlickHorizontalDp * s.density)
        flickMaxPath = max(s.flickMaxPathKeyHeights * keyH, max(flickMinV, flickMinH) * 1.2f)
        flickMinVUp = max(max(s.flickUpMinKeyHeights * keyH / sens, slop * 1.5f), s.flickUpMinDp * s.density / sens)
        // a clearly large flick may take longer: the slow rule's distance is never below the normal one, and the path cap allows it
        flickLargeVUp = max(max(s.flickUpSlowKeyHeights * keyH / sens, s.flickUpSlowMinDp * s.density / sens), flickMinVUp * 1.15f)
        flickUpMaxPath = max(s.flickUpMaxPathKeyHeights * keyH, flickLargeVUp * 1.2f)
        swipePath = max(s.swipeStartKeyWidths * keyW, flickMaxPath)
        spaceTrackpadStart = max(s.spaceTrackpadStartKeyHeights * keyH / sens, slop * 1.2f)
        longPressTrackpadStart = max(s.longPressTrackpadStartKeyHeights * keyH / sens, slop * 0.8f)
        // the caret's speed is not the user's "how firm must a gesture be": sensitivity does not scale it
        stepPx = max(1f, s.trackpadStepKeyHeights * keyH)
        spaceSwipeMin = max(s.spaceSwipeMinDp * s.density / sens, slop * 1.5f).let {
            // the swipe must reach at least as far as a trackpad drag would start, or a stroke between the two would be neither
            if (s.spaceTrackpadEnabled) max(it, spaceTrackpadStart) else it
        }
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
                val forward = spaceSwipeAtLift(timeMs)
                if (forward != null) {
                    out += GestureEvent.SpaceSwipe(k.keyId, forward)
                } else if (k.type == KeyType.SPACE && settings.spaceTrackpadEnabled && settings.spaceSwipeEnabled &&
                    hypot(fx - x0, fy - y0) >= spaceTrackpadStart
                ) {
                    // a quick stroke along the space bar that is no swipe (too slanted): it would have been a short trackpad drag
                    out += GestureEvent.TrackpadStart(k.keyId)
                    out += GestureEvent.TrackpadEnd
                } else {
                    val dir = evalFlick(timeMs, isFinal = true)
                    if (dir != null && flickAllowed(dir)) out += flickEvent(dir) else out += GestureEvent.Tap(k.keyId, fx, fy)
                }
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
        val dx = x - x0
        val dy = y - y0
        val dist = hypot(dx, dy)
        if (dist > maxDist) maxDist = dist
        if (tCross < 0 && (abs(dy) >= flickMinV || abs(dx) >= flickMinH)) tCross = t
        if (tCrossUp < 0 && -dy >= flickMinVUp) tCrossUp = t
        if (tCrossUpLarge < 0 && -dy >= flickLargeVUp) tCrossUpLarge = t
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
        if (k.type == KeyType.SPACE && s.spaceTrackpadEnabled && dist >= spaceTrackpadStart && !spaceSwipeUndecided(t) ||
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
            if (dir != null && !(dir == FlickDir.UP && k.type == KeyType.LETTER && !s.flickUpClassic) && flickAllowed(dir)) {
                out += flickEvent(dir)
                phase = Phase.RESOLVED
            }
        }
    }

    /**
     * The space bar is read twice: a quick swipe changes the language, a slower drag moves the caret. While the stroke is
     * younger than [GestureSettings.spaceSwipeDecideMillis] the trackpad waits, so the lift can still make it a swipe.
     */
    private fun spaceSwipeUndecided(t: Long): Boolean = settings.spaceSwipeEnabled && t - t0 < settings.spaceSwipeDecideMillis

    /** The direction of a space-bar swipe the stroke qualifies as at the lift (null: it is not one). */
    private fun spaceSwipeAtLift(t: Long): Boolean? {
        val s = settings
        if (!s.spaceSwipeEnabled || key!!.type != KeyType.SPACE) return null
        if (t - t0 > s.spaceSwipeMaxMillis) return null
        val dx = curX - x0
        val dy = curY - y0
        if (abs(dx) < spaceSwipeMin) return null
        if (abs(dx) < s.spaceSwipeStraightness * abs(dy)) return null
        return dx > 0
    }

    private fun shouldSwipe(k: KeyTouch, t: Long, dist: Float): Boolean {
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
        if (vertical && dy < 0 && !s.flickUpClassic) return evalFlickUp(t, isFinal)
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

    /** The stricter rules of flick up, see [GestureSettings.flickUpMinKeyHeights]. */
    private fun evalFlickUp(t: Long, isFinal: Boolean): FlickDir? {
        val s = settings
        val dx = curX - x0
        val dy = curY - y0
        val up = -dy
        if (up < flickMinVUp) return null
        if (abs(dx) > s.flickUpAxisTolerance * up) return null
        // quick: the minimum travel within flickUpMaxMillis; or slower but clearly large: flickLargeVUp within flickUpSlowMillis
        val quick = tCrossUp >= 0 && tCrossUp - t0 <= s.flickUpMaxMillis
        val slowButLarge = tCrossUpLarge >= 0 && tCrossUpLarge - t0 <= s.flickUpSlowMillis
        if (!quick && !slowButLarge) return null
        if (path > flickUpMaxPath) return null
        val dist = hypot(dx, dy)
        if (path <= 0f || dist / path < s.flickUpMinStraightness) return null
        if (isFinal) {
            if (t - t0 > s.flickUpMaxTotalMillis) return null
            if (dist < RETURN_FRACTION * maxDist) return null
        }
        return FlickDir.UP
    }

    /**
     * The flick the stroke so far would be if the finger lifted now, or null. Asked while the finger is down so that the
     * keyboard can show what a flick up would insert (and stop showing it when the finger slides back or the stroke is too
     * slow or too far). Changes nothing.
     */
    fun pendingFlick(): FlickDir? {
        if (phase != Phase.PENDING) return null
        val dir = evalFlick(lastT, isFinal = true) ?: return null
        return if (flickAllowed(dir)) dir else null
    }

    /**
     * Decides the stroke now if a flick up is pending (see [pendingFlick]): used when another finger lands, so that a flick
     * that was already clear is kept and not turned into a key press by the second finger. Nothing otherwise.
     */
    fun commitPendingFlick(): List<GestureEvent> {
        val dir = pendingFlick() ?: return emptyList()
        phase = Phase.RESOLVED
        return listOf(flickEvent(dir))
    }

    private fun flickAllowed(dir: FlickDir): Boolean {
        val k = key!!
        val s = settings
        if (k.type == KeyType.DELETE) return false
        if (!k.supports(dir)) return false
        if (k.type == KeyType.SPACE && (s.spaceTrackpadEnabled || s.spaceSwipeEnabled)) return false
        return when (dir) {
            FlickDir.UP -> s.flickUpEnabled
            FlickDir.DOWN -> s.flickDownEnabled
            FlickDir.LEFT -> s.flickLeftEnabled
            FlickDir.RIGHT -> s.flickRightEnabled
        }
    }

    private fun flickEvent(dir: FlickDir): GestureEvent {
        val id = key!!.keyId
        return when (dir) {
            FlickDir.UP -> GestureEvent.FlickUp(id)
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
    }
}
