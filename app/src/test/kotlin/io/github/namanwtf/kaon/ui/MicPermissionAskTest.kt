package io.github.namanwtf.kaon.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Android will not ask again" versus a dismissed dialog, for the voice setup screen's microphone step. */
class MicPermissionAskTest {

    private class Memory : MicPermissionAsk.Store {
        override var asked = false
        override var blocked = false
    }

    private var now = 1_000L
    private val store = Memory()
    private val ask = MicPermissionAsk(store) { now }

    /** "Allow" tapped; [dialog]: the system dialog came up (the screen lost focus); [afterMs]: when the answer came back. */
    private fun request(rationaleBefore: Boolean, dialog: Boolean, afterMs: Long, granted: Boolean, rationaleAfter: Boolean): Boolean {
        ask.onRequest(rationaleBefore)
        if (dialog) ask.onFocusLost()
        now += afterMs
        return ask.onResult(granted, rationaleAfter)
    }

    @Test
    fun aDialogDismissedTheFirstTimeIsNotBlocked() {
        // back or a tap beside the dialog: "denied", and the rationale is still false (nothing was decided)
        assertFalse(request(rationaleBefore = false, dialog = true, afterMs = 1500, granted = false, rationaleAfter = false))
        assertTrue(store.asked, "that the dialog was shown is remembered")
        assertFalse(store.blocked)
        assertFalse(ask.blocked(granted = false, rationale = false), "the next visit offers Allow again")
    }

    @Test
    fun aFirstNoCanBeAskedAgain() {
        assertFalse(request(rationaleBefore = false, dialog = true, afterMs = 1500, granted = false, rationaleAfter = true))
        assertFalse(ask.blocked(granted = false, rationale = true))
    }

    @Test
    fun aSecondNoIsFinal() {
        assertTrue(request(rationaleBefore = true, dialog = true, afterMs = 1500, granted = false, rationaleAfter = false))
        assertTrue(store.blocked)
    }

    @Test
    fun aSecondDismissalIsNotFinal() {
        assertFalse(request(rationaleBefore = true, dialog = true, afterMs = 1500, granted = false, rationaleAfter = true))
    }

    @Test
    fun aDenialWithoutAnyDialogIsAndroidRefusingForGood() {
        // permanently denied earlier: the request comes straight back, the window never lost its focus
        assertTrue(request(rationaleBefore = false, dialog = false, afterMs = 40, granted = false, rationaleAfter = false))
        // or a focus flicker, but faster than anyone answers a dialog
        assertTrue(request(rationaleBefore = false, dialog = true, afterMs = 60, granted = false, rationaleAfter = false))
        assertTrue(store.blocked)
    }

    @Test
    fun aRememberedFinalNoOpensOnTheSettingsStepNextTime() {
        request(rationaleBefore = false, dialog = false, afterMs = 40, granted = false, rationaleAfter = false)
        val later = MicPermissionAsk(store) { now }
        assertTrue(later.blocked(granted = false, rationale = false), "Allow would do nothing: the settings page is offered at once")
    }

    @Test
    fun theVerdictIsForgottenOnceGrantedOrAskableAgain() {
        store.blocked = true
        assertFalse(ask.blocked(granted = true, rationale = false))
        assertFalse(store.blocked)
        store.blocked = true
        assertFalse(ask.blocked(granted = false, rationale = true), "Android would show its dialog again")
        assertFalse(store.blocked)
    }

    @Test
    fun grantingIsNeverBlocked() {
        store.blocked = true
        assertFalse(request(rationaleBefore = false, dialog = true, afterMs = 900, granted = true, rationaleAfter = false))
        assertEquals(false, store.blocked)
    }
}
