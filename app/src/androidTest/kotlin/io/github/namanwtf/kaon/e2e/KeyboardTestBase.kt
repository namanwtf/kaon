package io.github.namanwtf.kaon.e2e

import android.content.Intent
import android.text.InputType
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.namanwtf.kaon.ime.InputViewEvents
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.testing.EditorTestActivity
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runners.model.Statement

/**
 * Base of the keyboard tests. A subclass declares its own `@get:Rule val ime = ImeRule { ... }` with the settings it
 * needs, then calls [openEditor] to get a text field with the keyboard up and a [KeyboardRobot] to drive it.
 */
abstract class KeyboardTestBase {
    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val context get() = instrumentation.targetContext
    protected val prefs get() = KaonPrefs.from(context)

    /**
     * The editors opened by [openEditor] are closed after the test, outside [deviceContext] (a lower order) and inside the
     * subclass's [ImeRule] (the default order, -1), so that a failure is described with the editor and its keyboard still up.
     */
    @get:Rule(order = 500)
    val editors = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } finally {
                    closeEditors()
                }
            }
        }
    }

    /** A failure carries what the device was doing (windows, input and ANR log lines): see [DeviceContextOnFailure]. */
    @get:Rule(order = 1000)
    val deviceContext = DeviceContextOnFailure()

    private val scenarios = ArrayList<ActivityScenario<EditorTestActivity>>()

    /**
     * Opens the test activity with a focused field of [inputType] and waits until the keyboard is showing.
     * The default is plain text with no automatic capitalisation.
     */
    protected fun openEditor(
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        language: String = LayoutRepository.DEFAULT_LANGUAGE,
        /** The pictures the field takes (rich content); null: none, a plain field. */
        contentTypes: Array<String>? = null,
    ): KeyboardRobot {
        val intent = Intent(ApplicationProvider.getApplicationContext(), EditorTestActivity::class.java)
            .putExtra(EditorTestActivity.EXTRA_INPUT_TYPE, inputType)
        if (contentTypes != null) intent.putExtra(EditorTestActivity.EXTRA_CONTENT_TYPES, contentTypes)
        val scenario = ActivityScenario.launch<EditorTestActivity>(intent)
        scenarios += scenario
        val robot = KeyboardRobot(instrumentation, scenario, language)
        try {
            robot.awaitKeyboard()
        } catch (e: AssertionError) {
            throw AssertionError(e.message + "\n--- dumpsys input_method ---\n" + dumpImeState(), e)
        }
        if (language != LayoutRepository.DEFAULT_LANGUAGE) awaitLayout(robot, language)
        return robot
    }

    /**
     * Waits until the keyboard draws [language]'s page ([InputViewEvents.shownLayout]) before anything is touched: the robot
     * computes the keys from that layout, and a tap on another page types the keys at the same places (Latin letters for
     * Korean, Japanese or Chinese). As Kaon is selected again for a test, the system may hand it the subtype an earlier test
     * left behind, and the keyboard follows that language; when the page is not shown within a moment, the layout is chosen
     * in the settings again, as a user would, noted in the robot's report, and the keyboard's place is measured again.
     */
    private fun awaitLayout(robot: KeyboardRobot, language: String) {
        val shown = try {
            Waits.poll("the keyboard to draw $language", LAYOUT_SETTLE_MS) { InputViewEvents.shownLayout.takeIf { it == language } }
        } catch (e: AssertionError) {
            null
        }
        if (shown == null) {
            val other = InputViewEvents.shownLayout
            TouchInjector.note("robot: the keyboard drew $other, not $language; choosing $language in the settings again")
            RobotReport.layoutChosenAgain(language, other)
            prefs.currentLayout = language
            try {
                Waits.poll("the keyboard to draw $language", Waits.SLOW_TIMEOUT_MS) { InputViewEvents.shownLayout.takeIf { it == language } }
            } catch (e: AssertionError) {
                throw AssertionError(e.message + " (it draws ${InputViewEvents.shownLayout})\n" + Waits.inputViewHistory(), e)
            }
        }
        // the page is drawn, and where its keys are is measured on it
        robot.awaitKeyboard()
    }

    /** What the system says about input methods; attached to failures so a CI log shows why no keyboard appeared. */
    protected fun dumpImeState(): String = try {
        androidx.test.uiautomator.UiDevice.getInstance(instrumentation).executeShellCommand("dumpsys input_method").take(6000)
    } catch (e: Exception) {
        "(dumpsys failed: $e)"
    }

    private companion object {
        /** How long a field's keyboard may take to draw the layout the test chose before it is chosen again. */
        const val LAYOUT_SETTLE_MS = 3_000L
    }

    fun closeEditors() {
        val open = scenarios.toList()
        scenarios.clear()
        open.forEach { it.close() }
    }
}
