package io.github.namanwtf.kaon.gestures

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceholderTest {
    @Test fun kindsExist() = assertEquals(7, GestureKind.entries.size)
}
