package io.github.namanwtf.kaon.prediction

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceholderTest {
    @Test fun interfaceIsUsable() {
        val p = object : Predictor {
            override fun suggest(prefix: String, previousWord: String?, max: Int) = listOf(prefix).take(max)
        }
        assertEquals(listOf("hi"), p.suggest("hi", null))
    }
}
