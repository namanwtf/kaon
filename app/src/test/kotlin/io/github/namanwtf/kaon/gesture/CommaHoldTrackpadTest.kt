package io.github.namanwtf.kaon.gesture

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.keyboard.PopupActions
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The comma always has its long-press popup since 0.1.7 (the comma settings the owner asked for), so with the opt-in
 * "Hold a key to move the cursor" the comma opens its popup and the hold-drag trackpad works from keys without a popup. The
 * setting's text and the gesture docs say so.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommaHoldTrackpadTest {

    @Test
    fun holdingTheCommaOpensItsPopupAndAKeyWithoutOneMovesTheCaret() {
        val r = GestureRig(config = GestureRig.ALL_ON.copy(longPressTrackpad = true))
        // the page as the keyboard shows it: the comma with its settings action (or the keyboard picker with one layout)
        r.showLayout(r.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false, commaActions = listOf(PopupActions.SETTINGS)))
        val comma = r.indexOfType(KeyType.COMMA)
        assertTrue(r.layout.keys[comma].popups.isNotEmpty(), "the comma has its popup")
        r.dragFrom(comma, 1.5f, 0f, durationMs = 300, startDelayMs = 600)
        assertTrue(r.events.log.none { it.startsWith("track") }, "${r.events.log}")

        val g = r.indexOfLetter("g")
        assertTrue(r.layout.keys[g].popups.isEmpty())
        r.dragFrom(g, 1.5f, 0f, durationMs = 300, startDelayMs = 450)
        assertTrue("trackStart" in r.events.log, "${r.events.log}")
    }

    @Test
    fun theSettingDoesNotPromiseTheComma() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val summary = context.getString(R.string.ui_g_trackpad_hold_summary)
        assertTrue("no long-press menu" in summary, summary)
        assertTrue("comma, open their menu instead" in summary, summary)
    }

    @Test
    fun theGestureDocsSayTheCommaIsNoLongerAHoldToMoveKey() {
        val docs = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/GESTURES.md") }.first { it.isFile }
        val row = docs.readLines().single { it.startsWith("| Hold, then drag |") }
        assertTrue("comma always has its long-press popup" in row, row)
        assertTrue("no longer a hold-to-move key" in row, row)
        assertEquals(1, docs.readText().split("| Hold, then drag |").size - 1)
    }
}
