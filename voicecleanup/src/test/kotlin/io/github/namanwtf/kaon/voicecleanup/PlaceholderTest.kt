package io.github.namanwtf.kaon.voicecleanup

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceholderTest {
    @Test fun trims() = assertEquals("hello", TranscriptCleaner.clean("  hello "))
}
