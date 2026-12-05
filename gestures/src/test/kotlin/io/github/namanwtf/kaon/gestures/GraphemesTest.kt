package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals

class GraphemesTest {
    @Test fun asciiAndEmpty() {
        assertEquals(1, Graphemes.nextBoundary("abc", 0))
        assertEquals(3, Graphemes.nextBoundary("abc", 3))
        assertEquals(0, Graphemes.prevBoundary("abc", 0))
        assertEquals(2, Graphemes.prevBoundary("abc", 3))
        assertEquals(0, Graphemes.count(""))
    }

    @Test fun surrogatePair() {
        val s = "a😀b"
        assertEquals(3, Graphemes.nextBoundary(s, 1))
        assertEquals(1, Graphemes.prevBoundary(s, 3))
        assertEquals(3, Graphemes.count(s))
    }

    @Test fun combiningAccentAndDevanagariSigns() {
        assertEquals(2, Graphemes.nextBoundary("éx", 0))
        assertEquals(0, Graphemes.prevBoundary("é", 2))
        // "ki": KA + vowel sign I
        assertEquals(2, Graphemes.nextBoundary("किन", 0))
    }

    @Test fun zwjSequenceSkinToneFlagKeycap() {
        val family = "👨‍👩‍👧"
        assertEquals(family.length, Graphemes.nextBoundary(family, 0))
        assertEquals(0, Graphemes.prevBoundary(family, family.length))
        val thumbs = "👍🏽"
        assertEquals(thumbs.length, Graphemes.nextBoundary(thumbs, 0))
        val flags = "🇮🇳🇺🇸"
        assertEquals(4, Graphemes.nextBoundary(flags, 0))
        assertEquals(4, Graphemes.prevBoundary(flags, 8))
        val keycap = "1️⃣"
        assertEquals(3, Graphemes.nextBoundary(keycap, 0))
        assertEquals(1, Graphemes.count("❤️"))
    }

    @Test fun crlfIsOneCluster() {
        assertEquals(2, Graphemes.nextBoundary("\r\nx", 0))
        assertEquals(0, Graphemes.prevBoundary("\r\n", 2))
        assertEquals(2, Graphemes.count("\r\nx"))
    }

    @Test fun prevBoundaryWorksFromTheMiddleOfAPair() {
        val s = "a😀"
        assertEquals(1, Graphemes.prevBoundary(s, 2)) // between the surrogates: cluster containing char 1
    }

    @Test fun longZwjRunsStillSegmentForwardAndBackward() {
        val one = "👨‍👩"
        val s = "x" + one + one
        // two separate clusters (no ZWJ between them)
        assertEquals(1 + one.length, Graphemes.nextBoundary(s, 1))
        assertEquals(1 + one.length, Graphemes.prevBoundary(s, s.length))
    }
}
