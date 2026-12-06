package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackspaceRepeatTest {
    @Test fun startsSlowEasesDownAndIsCapped() {
        assertEquals(BackspaceRepeat.SLOW_MS, BackspaceRepeat.delayAfter(1))
        assertEquals(BackspaceRepeat.SLOW_MS, BackspaceRepeat.delayAfter(BackspaceRepeat.HOLD_STEPS))
        var last = Long.MAX_VALUE
        for (n in 1..200) {
            val d = BackspaceRepeat.delayAfter(n)
            assertTrue(d <= last, "never slower again at $n")
            assertTrue(d >= BackspaceRepeat.FAST_MS, "never faster than the cap at $n")
            last = d
        }
        assertEquals(BackspaceRepeat.FAST_MS, BackspaceRepeat.delayAfter(BackspaceRepeat.HOLD_STEPS + BackspaceRepeat.EASE_STEPS))
        assertEquals(BackspaceRepeat.FAST_MS, BackspaceRepeat.delayAfter(10_000))
    }

    @Test fun theFirstRepeatWaitsLongerThanALongTap() {
        assertTrue(BackspaceRepeat.START_MS >= 300)
    }

    @Test fun timeToTheFastestPaceIsAboutTwoSeconds() {
        var t = BackspaceRepeat.START_MS
        for (n in 1..(BackspaceRepeat.HOLD_STEPS + BackspaceRepeat.EASE_STEPS)) t += BackspaceRepeat.delayAfter(n)
        println("BACKSPACE fastest pace reached after $t ms")
        assertTrue(t in 1500..3000, "$t")
    }
}
