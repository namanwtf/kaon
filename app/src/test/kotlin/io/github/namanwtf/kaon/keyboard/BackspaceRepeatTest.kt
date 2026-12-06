package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackspaceRepeatTest {
    @Test fun theStandardPacingIsExactlyTheOldOne() {
        // origin/main: first repeat after 400 ms, then 70 ms while fewer than 12 repeats have run, then 35 ms
        assertEquals(400L, BackspaceRepeat.startMs(false))
        for (n in 1..11) assertEquals(70L, BackspaceRepeat.delayAfter(n), "repeat $n")
        for (n in 12..500) assertEquals(35L, BackspaceRepeat.delayAfter(n), "repeat $n")
    }

    @Test fun fasterStartsSlowEasesDownAndIsCapped() {
        assertEquals(350L, BackspaceRepeat.startMs(true))
        assertEquals(BackspaceRepeat.EASED_SLOW_MS, BackspaceRepeat.delayAfter(1, true))
        assertEquals(BackspaceRepeat.EASED_SLOW_MS, BackspaceRepeat.delayAfter(BackspaceRepeat.EASED_HOLD_STEPS, true))
        var last = Long.MAX_VALUE
        for (n in 1..200) {
            val d = BackspaceRepeat.delayAfter(n, true)
            assertTrue(d <= last, "never slower again at $n")
            assertTrue(d >= BackspaceRepeat.FAST_MS, "never faster than the cap at $n")
            last = d
        }
        assertEquals(BackspaceRepeat.FAST_MS, BackspaceRepeat.delayAfter(BackspaceRepeat.EASED_HOLD_STEPS + BackspaceRepeat.EASED_STEPS, true))
        assertEquals(BackspaceRepeat.FAST_MS, BackspaceRepeat.delayAfter(10_000, true))
    }

    @Test fun fasterReachesTheTopPaceInAboutTwoSeconds() {
        var t = BackspaceRepeat.startMs(true)
        for (n in 1..(BackspaceRepeat.EASED_HOLD_STEPS + BackspaceRepeat.EASED_STEPS)) t += BackspaceRepeat.delayAfter(n, true)
        var standard = BackspaceRepeat.startMs(false)
        for (n in 1..(BackspaceRepeat.EASED_HOLD_STEPS + BackspaceRepeat.EASED_STEPS)) standard += BackspaceRepeat.delayAfter(n)
        println("BACKSPACE after 26 repeats: standard $standard ms, faster $t ms")
        assertTrue(t in 1500..3000, "$t")
    }
}
