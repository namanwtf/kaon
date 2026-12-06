package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.updater.UpdateTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which open install sessions an install may abandon before it starts its own: only those of its own package. */
class SessionFilterTest {
    private val keyboard = UpdateTarget.KEYBOARD.packageName
    private val addon = UpdateTarget.VOICE.packageName
    private val sessions = listOf(1 to keyboard, 2 to addon, 3 to keyboard, 4 to null, 5 to "someone.else")

    @Test
    fun theKeyboardsInstallLeavesTheAddonsPendingSessionAlone() {
        assertEquals(listOf(1, 3), sessionsToAbandon(sessions, keyboard))
    }

    @Test
    fun theAddonsInstallLeavesTheKeyboardsPendingSessionAlone() {
        assertEquals(listOf(2), sessionsToAbandon(sessions, addon))
    }

    @Test
    fun aSessionWithoutAPackageOrOfAnotherPackageIsNeverTouched() {
        assertTrue(sessionsToAbandon(listOf(4 to null, 5 to "someone.else"), keyboard).isEmpty())
    }

    @Test
    fun theTwoInstallsAnswerOnDifferentActions() {
        val a = resultAction("io.github.namanwtf.kaon", UpdateTarget.KEYBOARD)
        val b = resultAction("io.github.namanwtf.kaon", UpdateTarget.VOICE)
        assertEquals("io.github.namanwtf.kaon.UPDATE_INSTALL_STATUS", a, "unchanged for the keyboard")
        assertTrue(a != b)
    }
}
