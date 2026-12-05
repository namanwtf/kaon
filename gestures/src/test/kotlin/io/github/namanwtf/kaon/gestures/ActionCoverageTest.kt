package io.github.namanwtf.kaon.gestures

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fuzz over key kinds x settings x random strokes: every completed (not cancelled) stroke must produce at least one
 * action other than [KeyAction.None] when run through classifier + policy, i.e. a touch never types nothing.
 */
class ActionCoverageTest {
    private val rect = KeyRect(100f, 1000f, 200f, 1140f)
    private val wide = KeyRect(100f, 1000f, 500f, 1140f)

    private val keys = listOf(
        KeyTouch(1, rect, KeyType.LETTER),
        KeyTouch(2, rect, KeyType.LETTER, hasLongPressPopup = true),
        KeyTouch(3, rect, KeyType.DELETE),
        KeyTouch(4, rect, KeyType.OTHER),
        KeyTouch(5, rect, KeyType.OTHER, isLayerSwitch = true),
        KeyTouch(6, wide, KeyType.SPACE),
        KeyTouch(7, rect, KeyType.OTHER, flicks = setOf(FlickDir.UP, FlickDir.LEFT)),
        KeyTouch(8, rect, KeyType.LETTER, flicks = emptySet()),
        KeyTouch(9, rect, KeyType.OTHER, hasLongPressPopup = true),
    )

    private fun randomSettings(r: Random) = GestureSettings(
        flickUpEnabled = r.nextBoolean(), flickDownEnabled = r.nextBoolean(), flickLeftEnabled = r.nextBoolean(),
        flickRightEnabled = r.nextBoolean(), spaceTrackpadEnabled = r.nextBoolean(),
        longPressTrackpadEnabled = r.nextBoolean(), swipeTypingEnabled = r.nextBoolean(),
    )

    private fun randomActions(r: Random) = ActionSettings(
        flickRightAction = FlickRightAction.entries[r.nextInt(FlickRightAction.entries.size)],
        flickDownInsertsAlternate = r.nextBoolean(),
    )

    private fun randomStroke(r: Random, k: KeyTouch): List<PointerEvent> {
        val b = k.bounds
        val ev = ArrayList<PointerEvent>()
        var x = b.left + r.nextFloat() * b.width
        var y = b.top + r.nextFloat() * b.height
        var t = 1000L
        ev += PointerEvent(PointerAction.DOWN, x, y, t)
        val mode = r.nextInt(4) // 0 = still hold, 1 = jitter, 2 = straight drag, 3 = wandering
        val n = r.nextInt(0, 14)
        val dx = (r.nextFloat() - 0.5f) * 400f
        val dy = (r.nextFloat() - 0.5f) * 300f
        for (i in 0 until n) {
            t += if (mode == 0 && i == 0) r.nextLong(100, 1500) else r.nextLong(4, 120)
            when (mode) {
                0 -> {}
                1 -> { x += (r.nextFloat() - 0.5f) * 6f; y += (r.nextFloat() - 0.5f) * 6f }
                2 -> { x += dx / n; y += dy / n }
                else -> { x += (r.nextFloat() - 0.5f) * 120f; y += (r.nextFloat() - 0.5f) * 90f }
            }
            ev += PointerEvent(PointerAction.MOVE, x, y, t)
        }
        t += if (mode == 0) r.nextLong(0, 1200) else r.nextLong(0, 150)
        ev += PointerEvent(PointerAction.UP, x, y, t)
        return ev
    }

    @Test fun everyCompletedStrokeProducesSomeAction() {
        val r = Random(20261205)
        var strokes = 0
        repeat(300) {
            val gs = randomSettings(r)
            val ac = randomActions(r)
            val policy = ActionPolicy(gs, ac)
            for (k in keys) repeat(40) {
                val ev = randomStroke(r, k)
                val events = GestureClassifier(gs).replay(k, ev)
                val actions = events.map { policy.actionFor(it, k) }
                assertTrue(
                    actions.any { it != KeyAction.None },
                    "no action for key ${k.keyId} ($k) with $gs $ac\n stroke $ev\n events $events",
                )
                strokes++
            }
        }
        assertTrue(strokes >= 100_000)
    }

    @Test fun longPressOnAKeyWithoutPopupOrRepeatTypesTheKey() {
        // the case found in review: hold, no movement, lift; trackpad unavailable
        val plain = KeyTouch(1, rect, KeyType.LETTER)
        val off = GestureSettings(longPressTrackpadEnabled = false)
        val ev = listOf(
            PointerEvent(PointerAction.DOWN, 150f, 1070f, 0),
            PointerEvent(PointerAction.MOVE, 150f, 1071f, 100),
            PointerEvent(PointerAction.UP, 150f, 1071f, 700),
        )
        val events = GestureClassifier(off).replay(plain, ev)
        assertEquals(listOf<GestureEvent>(GestureEvent.Tap(1, 150f, 1071f)), events)
        for (k in listOf(KeyTouch(4, rect, KeyType.OTHER), KeyTouch(6, wide, KeyType.SPACE))) {
            val e = GestureClassifier(off.copy(spaceTrackpadEnabled = false)).replay(k, ev)
            assertTrue(e.single() is GestureEvent.Tap, e.toString())
        }
        // keys that do have a long-press meaning still report it
        val popup = KeyTouch(2, rect, KeyType.LETTER, hasLongPressPopup = true)
        assertEquals(GestureEvent.LongPress(2), GestureClassifier(off).replay(popup, ev).first())
        val del = KeyTouch(3, rect, KeyType.DELETE)
        assertEquals(GestureEvent.LongPress(3), GestureClassifier().replay(del, ev).first())
    }

    @Test fun nonFiniteTouchDownIsTrackedFromTheKeyCentre() {
        val k = KeyTouch(1, rect, KeyType.LETTER)
        val c = GestureClassifier()
        c.onDown(Float.NaN, Float.NaN, 0, k)
        val out = c.onUp(Float.NaN, Float.NaN, 50)
        val tap = out.single() as GestureEvent.Tap
        assertEquals(150f, tap.x)
        assertEquals(1070f, tap.y)
    }
}
