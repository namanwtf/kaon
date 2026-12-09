package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.os.PowerManager
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.Comfort
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Lighter keyboard": when it applies, how Battery Saver is read (never in the background), and what it turns off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LightModeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = KaonPrefs.from(context).also { it.resetAll() }
    private val power = shadowOf(context.getSystemService(PowerManager::class.java))

    @Test fun theChoicesAndTheDefault() {
        assertEquals(LightMode.BATTERY_SAVER, LightMode.fromId(KaonPrefs.Defaults.LIGHT_MODE))
        assertEquals(LightMode.BATTERY_SAVER, LightMode.fromId("nonsense"))
        assertFalse(LightMode.OFF.active(true))
        assertFalse(LightMode.BATTERY_SAVER.active(false))
        assertTrue(LightMode.BATTERY_SAVER.active(true))
        assertTrue(LightMode.ALWAYS.active(false))
    }

    @Test fun batterySaverIsReadAtMostOnceAMinuteOnKeyPresses() {
        var now = 1_000_000L
        var saver = false
        var reads = 0
        val state = PowerSaveState({ reads++; saver }, { now })
        assertFalse(state.refresh())
        assertEquals(1, reads)
        saver = true
        now += 30_000
        assertFalse(state.refreshIfStale(), "too soon: not read")
        assertEquals(1, reads)
        now += 30_000
        assertTrue(state.refreshIfStale(), "a minute later the change is seen")
        assertTrue(state.powerSave)
        assertEquals(2, reads)
        // a failing read counts as "not saving"
        assertTrue(PowerSaveState({ throw SecurityException() }, { now }).also { it.refresh() }.powerSave.not())
    }

    @Test fun offIgnoresBatterySaverAndReadsNothing() {
        power.setIsPowerSaveMode(true)
        prefs.lightMode = LightMode.OFF.id
        val feedback = KeyFeedback(context)
        assertFalse(Comfort.lightNow(prefs, feedback) {})
        assertFalse(feedback.watchPowerSave)
        assertFalse(feedback.powerSave.powerSave, "not even read")
    }

    @Test fun theDefaultFollowsBatterySaver() {
        val feedback = KeyFeedback(context)
        power.setIsPowerSaveMode(false)
        assertFalse(Comfort.lightNow(prefs, feedback) {})
        power.setIsPowerSaveMode(true)
        assertTrue(Comfort.lightNow(prefs, feedback) {})
        prefs.lightMode = LightMode.ALWAYS.id
        power.setIsPowerSaveMode(false)
        assertTrue(Comfort.lightNow(prefs, feedback) {})
    }

    @Test fun aKeyPressNoticesBatterySaverAfterTheFeedback() {
        val feedback = KeyFeedback(context)
        var changed = 0
        power.setIsPowerSaveMode(false)
        Comfort.lightNow(prefs, feedback) { changed++ }
        power.setIsPowerSaveMode(true)
        // within the minute nothing is read again
        feedback.keyDown(View(context), KeyType.LETTER)
        assertEquals(0, changed)
        // a long time later (the clock of the test moves on): read again, and the change is reported once
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(PowerSaveState.RECHECK_MS + 1))
        feedback.keyDown(View(context), KeyType.LETTER)
        assertEquals(1, changed)
        feedback.keyDown(View(context), KeyType.LETTER)
        assertEquals(1, changed)
    }

    @Test fun nothingListensInTheBackground() {
        // the state is read where the keyboard is shown: no receiver, no callback registered with the system
        for (f in listOf("keyboard/LightMode.kt", "keyboard/KeyFeedback.kt", "ime/Comfort.kt")) {
            val text = File("src/main/kotlin/io/github/namanwtf/kaon/$f").readText()
            assertFalse("registerReceiver" in text || "BroadcastReceiver" in text || "ACTION_POWER_SAVE_MODE_CHANGED" in text, f)
        }
    }

    @Test fun aKeyPressCostsNoMoreWithTheWatch() {
        // the watch adds a clock read and a comparison to a key press: measure the press with and without it
        fun p95(watch: Boolean): Long {
            val feedback = KeyFeedback(context).also { it.haptics = false; it.sound = false; it.watchPowerSave = watch }
            feedback.powerSave.refresh()
            val view = View(context)
            val times = LongArray(20_000)
            repeat(2_000) { feedback.keyDown(view, KeyType.LETTER) }
            for (i in times.indices) {
                val t = System.nanoTime()
                feedback.keyDown(view, KeyType.LETTER)
                times[i] = System.nanoTime() - t
            }
            times.sort()
            return times[times.size * 95 / 100]
        }
        val off = p95(false)
        val on = p95(true)
        println("LIGHTMODE keyDown p95: ${off} ns without the watch, ${on} ns with it")
        assertTrue(on - off < 20_000, "the watch costs ${on - off} ns at p95")
    }
}
