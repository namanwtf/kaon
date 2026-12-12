package io.github.namanwtf.kaon.ime

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The layouts after 0.1.30 reach the keyboard only when the user switches them on; the others behave as in 0.1.30. */
class AddedLayoutsTest {
    /** The language layouts of 0.1.30. */
    private val of0130 = setOf(
        "ar_standard", "bg_bds", "ca_qwerty", "cs_qwertz", "da_qwerty", "de_qwertz", "el_greek", "en_dvorak", "en_qwerty", "es_qwerty",
        "fi_qwerty", "fil_qwerty", "fr_azerty", "he_standard", "hi_inscript", "hi_latn_qwerty", "hi_translit_qwerty", "hu_qwertz",
        "id_qwerty", "is_qwerty", "it_qwerty", "lt_qwerty", "lv_qwerty", "ms_qwerty", "nb_qwerty", "nl_qwerty", "pl_qwerty",
        "pt_qwerty", "ro_qwerty", "ru_jcuken", "sk_qwertz", "sl_qwertz", "sv_qwerty", "tr_q", "uk_jcuken",
    )

    @Test
    fun theListIsEveryShippedLayoutThat0130DidNotHave() {
        val shipped = File("src/main/assets/layouts").list()!!.map { it.removeSuffix(".layout") }
            .filter { it !in setOf("numeric", "phone", "symbols1", "symbols2") }.toSet()
        assertEquals(shipped - of0130, AddedLayouts.AFTER_0_1_30)
        assertTrue(AddedLayouts.NO_AUTO_SHIFT.all { it in AddedLayouts.AFTER_0_1_30 })
    }

    @Test
    fun aSubtypeOfANewLanguageTheUserDidNotSwitchOnIsNotFollowed() {
        val enabled = listOf("en_qwerty", "hi_inscript")
        for (id in AddedLayouts.AFTER_0_1_30) {
            assertFalse(AddedLayouts.followsSubtype(id, enabled), id)
            assertTrue(AddedLayouts.followsSubtype(id, enabled + id), id)
        }
        // the layouts of 0.1.30 are followed as before, switched on or not (Hindi and Arabic included)
        for (id in of0130) assertTrue(AddedLayouts.followsSubtype(id, listOf("en_qwerty")), id)
        // the service asks before it switches
        val service = File("src/main/kotlin/io/github/namanwtf/kaon/ime/KaonInputMethodService.kt").readText()
        val handler = service.substringAfter("override fun onCurrentInputMethodSubtypeChanged").substringBefore("override fun ")
        assertTrue("AddedLayouts.followsSubtype(id, prefs.enabledLayouts)" in handler && handler.indexOf("followsSubtype") < handler.indexOf("setLanguage("))
    }

    @Test
    fun theCaselessNewLayoutsGetNoSentenceCapitalHindiAndEveryOtherAsBefore() {
        for (id in listOf("bn_inscript", "ta_inscript", "pa_inscript", "ka_qwerty")) {
            assertEquals(AutoShift.NONE, AddedLayouts.autoShift(id, AutoShift.ONCE), id)
            assertEquals(AutoShift.NONE, AddedLayouts.autoShift(id, AutoShift.LOCK), id)
        }
        for (id in of0130 + listOf("hy_phonetic", "vi_qwerty", "sr_cyrillic", "bn_translit_qwerty", "ur_standard")) {
            for (a in AutoShift.values()) assertEquals(a, AddedLayouts.autoShift(id, a), id)
        }
    }
}
