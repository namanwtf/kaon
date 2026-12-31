package io.github.namanwtf.kaon.e2e

import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.ime.InputViewEvents
import io.github.namanwtf.kaon.ime.KaonInputMethodService
import io.github.namanwtf.kaon.ime.cjk.Cjk
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The language the user chose in Kaon (its globe key, its settings) and the subtype Android keeps for the keyboard
 * (docs/MULTILANGUAGE.md, "Kaon's language and Android's"). Android hands a keyboard that is selected again a subtype of its
 * own choosing; Kaon's choice must survive that, and a language picked in Android's own keyboard picker must still be taken.
 * Each step notes what the keyboard drew, what it stored and what the system said in the robot's report (the job log).
 */
@RunWith(AndroidJUnit4::class)
class SubtypeFollowTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule {
        enabledLayouts = listOf(EN, JA)
        currentLayout = EN
    }

    private val device get() = UiDevice.getInstance(instrumentation)
    private val kaon get() = ImeRule.imeId(context)

    private fun shell(command: String): String = device.executeShellCommand(command).trim()

    /** Another keyboard of the device to switch to and back from, or null when there is none. */
    private fun otherKeyboard(): String? = shell("ime list -s").lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && it != kaon }

    private fun select(id: String) = Waits.until("$id to be the selected keyboard") {
        if (ImeRule.defaultIme(context) != id) shell("ime set $id")
        ImeRule.defaultIme(context) == id
    }

    private fun systemSubtype(): String = runCatching {
        context.getSystemService(InputMethodManager::class.java).currentInputMethodSubtype?.getExtraValueOf(KaonInputMethodService.SUBTYPE_LAYOUT_KEY) ?: "none"
    }.getOrElse { "? ($it)" }

    private fun state(step: String): String =
        "$step: drawn ${InputViewEvents.shownLayout}, stored ${prefs.currentLayout}, system subtype ${systemSubtype()}; " +
            InputViewEvents.recentStates().lines().takeLast(12).joinToString(" | ")

    private fun note(step: String) = RobotReport.note(state(step))

    private fun awaitDrawn(layout: String, step: String) {
        try {
            Waits.poll("the keyboard to draw $layout ($step)", Waits.DEFAULT_TIMEOUT_MS) { InputViewEvents.shownLayout.takeIf { it == layout } }
        } catch (e: AssertionError) {
            note("$step, not $layout")
            throw AssertionError(state("$step: expected $layout") + "\n" + Waits.inputViewHistory(), e)
        }
    }

    /**
     * The keyboard draws [layout] and still does [HOLD_MS] later: longer than the keyboard's window for answers to its own
     * announcements, so that a late subtype from the system would have switched it by then.
     */
    private fun keepsDrawing(layout: String, step: String) {
        awaitDrawn(layout, step)
        val until = SystemClock.uptimeMillis() + HOLD_MS
        val changed = Waits.poll("$HOLD_MS ms with $layout drawn ($step)", HOLD_MS + Waits.DEFAULT_TIMEOUT_MS) {
            when {
                InputViewEvents.shownLayout != layout -> true
                SystemClock.uptimeMillis() >= until -> false
                else -> null
            }
        }
        note(step)
        if (changed) throw AssertionError(state("$step: switched away from $layout") + "\n" + Waits.inputViewHistory())
        assertEquals(state(step), layout, prefs.currentLayout)
    }

    /** Android's subtype for the keyboard comes to be the one of [layout] (Kaon told it, or it told Kaon). */
    private fun awaitSystem(layout: String, step: String) {
        try {
            Waits.until("Android's subtype to be $layout ($step)") { systemSubtype() == layout }
        } catch (e: AssertionError) {
            note("$step: Android's subtype is not $layout")
            throw AssertionError(state("$step: Android's subtype is not $layout") + "\n" + Waits.inputViewHistory(), e)
        }
    }

    /** Picks the subtype of [layout] in Android's own keyboard picker, opened over the field; false if the picker lists none. */
    private fun pickInAndroidsPicker(keyboard: KeyboardRobot, layout: String): Boolean {
        val info = context.getSystemService(InputMethodManager::class.java).inputMethodList.first { it.id == kaon }
        val subtype = (0 until info.subtypeCount).map { info.getSubtypeAt(it) }
            .first { it.getExtraValueOf(KaonInputMethodService.SUBTYPE_LAYOUT_KEY) == layout }
        val name = subtype.getDisplayName(context, info.packageName, info.serviceInfo.applicationInfo).toString()
        val label = info.loadLabel(context.packageManager).toString()
        keyboard.showInputMethodPicker()
        device.wait(Until.hasObject(By.textContains(name)), Waits.DEFAULT_TIMEOUT_MS)
        // the picker's rows are a subtype's name over its keyboard's name: another keyboard may have a subtype of that name too
        // (English (US)), so the row taken is the one that also names this keyboard
        val item = device.findObjects(By.text(name)).firstOrNull { row -> row.parent?.findObject(By.text(label)) != null }
        if (item == null) {
            note("Android's picker lists no '$name' of $label: ${device.findObjects(By.textContains("")).mapNotNull { it.text }.take(30)}")
            device.pressBack()
            return false
        }
        item.click()
        return true
    }

    /** Leaves Kaon for [other] and comes back, as the user does from another keyboard; a new field is opened on Kaon. */
    private fun throughAnotherKeyboard(other: String, meanwhile: () -> Unit = {}): KeyboardRobot {
        closeEditors()
        select(other)
        meanwhile()
        select(kaon)
        return openEditor()
    }

    @Test
    fun theGlobesChoiceIsKeptThroughAnotherKeyboard() {
        val other = otherKeyboard()
        assumeTrue("no other keyboard on this device", other != null)
        val keyboard = openEditor()
        awaitDrawn(EN, "opened")
        keyboard.tapIndex(keyboard.indexOfType(KeyType.LANGUAGE_SWITCH))
        keepsDrawing(JA, "after the globe")
        throughAnotherKeyboard(other!!)
        keepsDrawing(JA, "back from $other")
        // and Android is told: its keyboard picker and its switching order know the language on the keyboard
        awaitSystem(JA, "back from $other")
    }

    @Test
    fun aLanguageChosenInTheSettingsWhileAnotherKeyboardIsUsedIsKept() {
        val other = otherKeyboard()
        assumeTrue("no other keyboard on this device", other != null)
        openEditor()
        keepsDrawing(EN, "opened")
        throughAnotherKeyboard(other!!) { prefs.currentLayout = JA }
        keepsDrawing(JA, "back from $other, $JA chosen in the settings meanwhile")
        awaitSystem(JA, "back from $other, $JA chosen in the settings meanwhile")
    }

    @Test
    fun aLanguageStoredJustAsTheKeyboardIsMadeAnewIsDrawn() {
        // Android makes Kaon's keyboard anew when it is selected again; a language stored while it is being made (before it
        // listens to the settings) was missed, and the keyboard drew the old one (E2E on main and on this fix's first head).
        // The choice is stored at a few moments around the selection, to land in that window as often as possible.
        val other = otherKeyboard()
        assumeTrue("no other keyboard on this device", other != null)
        openEditor()
        awaitDrawn(EN, "opened")
        for ((i, delayMs) in listOf(0L, 40L, 120L, 300L).withIndex()) {
            val (from, to) = if (i % 2 == 0) EN to JA else JA to EN
            closeEditors()
            select(other!!)
            shell("ime set $kaon")
            if (delayMs > 0) SystemClock.sleep(delayMs)
            prefs.currentLayout = to
            select(kaon)
            openEditor()
            keepsDrawing(to, "stored $to (from $from) ${delayMs} ms after Kaon was selected again")
            awaitSystem(to, "stored $to (from $from) ${delayMs} ms after Kaon was selected again")
        }
    }

    @Test
    fun aLanguagePickedInAndroidsOwnPickerIsTaken() {
        val other = otherKeyboard()
        // the user switched both languages on in Android's settings (Languages, On-screen keyboard, Kaon), so the picker lists them
        val info = context.getSystemService(InputMethodManager::class.java).inputMethodList.first { it.id == kaon }
        val hashes = (0 until info.subtypeCount).map { info.getSubtypeAt(it) }
            .filter { it.getExtraValueOf(KaonInputMethodService.SUBTYPE_LAYOUT_KEY) in setOf(EN, JA) }.map { it.hashCode() }
        assertEquals(2, hashes.size)
        val before = ImeRule.enabledList()
        val with = before.split(':').joinToString(":") { if (it.substringBefore(';') == kaon) "$kaon;" + hashes.joinToString(";") else it }
        shell("settings put secure enabled_input_methods $with")
        try {
            val keyboard = openEditor()
            keepsDrawing(EN, "opened with both subtypes on in Android")
            assumeTrue("Android's picker did not list the 12 keys", pickInAndroidsPicker(keyboard, JA))
            keepsDrawing(JA, "picked in Android's picker")
            if (other != null) {
                val back = throughAnotherKeyboard(other)
                keepsDrawing(JA, "back from $other after the picker")
                // English picked in the picker now is a change of language like any other, and is taken
                assertEquals(true, pickInAndroidsPicker(back, EN))
                keepsDrawing(EN, "English picked in Android's picker after coming back")
            }
        } finally {
            shell("settings put secure enabled_input_methods $before")
        }
    }

    private companion object {
        val EN = LayoutRepository.DEFAULT_LANGUAGE
        val JA = Cjk.JAPANESE_12KEY
        const val HOLD_MS = 2_500L
    }
}
