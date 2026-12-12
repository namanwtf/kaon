package io.github.namanwtf.kaon.prediction

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** A name the dictionary flags as proper, written with its first letter in capitals; Georgian has none. */
class CapitaliseTest {
    @Test
    fun georgianStaysAsItIsEveryOtherScriptIsCapitalisedAsBefore() {
        assertEquals("თბილისი", KdicDictionary.capitalise("თბილისი", Locale.forLanguageTag("ka")))
        assertEquals("ჿ", KdicDictionary.capitalise("ჿ", Locale.ROOT))
        assertEquals("Երևան", KdicDictionary.capitalise("երևան", Locale.forLanguageTag("hy")))
        assertEquals("Москва", KdicDictionary.capitalise("москва", Locale.ROOT))
        assertEquals("London", KdicDictionary.capitalise("london", Locale.ROOT))
        assertEquals("İstanbul", KdicDictionary.capitalise("istanbul", Locale.forLanguageTag("tr")))
        assertEquals("", KdicDictionary.capitalise("", Locale.ROOT))
        assertEquals("दिल्ली", KdicDictionary.capitalise("दिल्ली", Locale.ROOT))
    }
}
