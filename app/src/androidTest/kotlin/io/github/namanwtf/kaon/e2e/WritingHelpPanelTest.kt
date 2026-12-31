package io.github.namanwtf.kaon.e2e

import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.WritingPanel
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.settings.ToolbarChoice
import io.github.namanwtf.kaon.writing.WritingFiles
import io.github.namanwtf.kaon.writing.WritingProtocol
import io.github.namanwtf.kaon.writing.WritingStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * Writing help's panel on a real keyboard window and a real text field (docs/WRITING_HELP.md), with a stand-in for the engine
 * (no model is downloaded in the emulator tests): the toolbar's Writing help button opens the panel, a tap on Proofread sends the
 * field's text and shows the suggestion without touching the field, Replace writes it, Undo takes it back; Cancel stops a
 * request and the field stays as it was. Found through the accessibility tree, as TalkBack finds them.
 */
@RunWith(AndroidJUnit4::class)
class WritingHelpPanelTest : KeyboardTestBase() {

    @get:Rule
    val ime = ImeRule {
        toolbarItems = ToolbarChoice.DEFAULT // Edit, Undo, Redo first, whatever the baseline holds
        writingHelpButton = true
    }

    private val device get() = UiDevice.getInstance(instrumentation)
    private val main = Handler(Looper.getMainLooper())
    private val sent: MutableList<Pair<String, WritingStyle>> = Collections.synchronizedList(ArrayList())
    @Volatile private var cancels = 0
    private val variants: MutableList<Int> = Collections.synchronizedList(ArrayList())

    /** Answers after [delayMs], as the service would: Proofread corrects, the others echo the style. */
    private var delayMs = 300L

    private inner class FakeRequests(private val onAnswer: (WritingProtocol.Answer) -> Unit) : WritingPanel.Requests {
        private var id = 0
        private var pending: Runnable? = null
        override fun rewrite(text: String, style: WritingStyle): Int = rewrite(text, style, 0)

        override fun rewrite(text: String, style: WritingStyle, variant: Int): Int {
            sent += text to style
            variants += variant
            val n = ++id
            val r = Runnable {
                val out = when {
                    style == WritingStyle.PROOFREAD -> "We have an apple."
                    style == WritingStyle.SHORTER -> if (variant == 0) "See you then." else "See you then, take $variant."
                    else -> "$text ($style)"
                }
                onAnswer(WritingProtocol.Answer(n, WritingProtocol.Kind.DONE, out, delayMs))
            }
            pending = r
            main.postDelayed(r, delayMs)
            return n
        }
        override fun cancel() {
            cancels++
            pending?.let(main::removeCallbacks)
            pending = null
        }
        override fun release() = cancel()
    }

    @Before
    fun fakeEngine() {
        WritingFiles.installedForTests = true
        WritingPanel.requestsForTests = { onAnswer -> FakeRequests(onAnswer) }
    }

    @After
    fun realEngine() {
        WritingPanel.requestsForTests = null
        WritingFiles.installedForTests = null
    }

    private fun byDesc(description: String, timeoutMs: Long = Waits.DEFAULT_TIMEOUT_MS): UiObject2 =
        device.wait(Until.findObject(By.desc(description)), timeoutMs) ?: throw AssertionError("no '$description' on screen after $timeoutMs ms")

    private fun byText(text: String, timeoutMs: Long = Waits.DEFAULT_TIMEOUT_MS): UiObject2 =
        device.wait(Until.findObject(By.text(text)), timeoutMs) ?: throw AssertionError("no '$text' on screen after $timeoutMs ms")

    @Test
    fun proofreadShowsTheSuggestionFirstReplaceWritesItAndUndoTakesItBack() {
        val robot = openEditor()
        robot.type("we has a apple")
        robot.assertText("we has a apple")
        byDesc(context.getString(R.string.toolbar_writing)).click()
        byText(context.getString(R.string.writing_style_proofread)).click()
        // the suggestion is shown; the field is untouched until Replace
        byText("We have an apple.")
        assertEquals(listOf("we has a apple" to WritingStyle.PROOFREAD), sent.toList())
        robot.assertText("we has a apple")
        byText(context.getString(R.string.writing_panel_replace)).click()
        robot.assertText("We have an apple.")
        byText(context.getString(R.string.writing_panel_replaced))
        byDesc(context.getString(R.string.toolbar_undo)).click()
        robot.assertText("we has a apple")
        // closing the panel brings the keyboard back as it was
        byDesc(context.getString(R.string.writing_panel_close)).click()
        device.wait(Until.gone(By.text(context.getString(R.string.writing_style_proofread))), Waits.DEFAULT_TIMEOUT_MS)
        assertNull(device.findObject(By.text(context.getString(R.string.writing_style_proofread))))
    }

    @Test
    fun cancelStopsTheRequestAndTheFieldStaysAsItWas() {
        delayMs = 60_000L
        val robot = openEditor()
        robot.type("see you soon")
        byDesc(context.getString(R.string.toolbar_writing)).click()
        byText(context.getString(R.string.writing_style_formal)).click()
        byText(context.getString(R.string.writing_panel_working))
        byText(context.getString(R.string.writing_panel_cancel)).click()
        byText(context.getString(R.string.writing_panel_hint))
        assertTrue("the request was cancelled", cancels >= 1)
        robot.assertText("see you soon")
        assertEquals(listOf("see you soon" to WritingStyle.FORMAL), sent.toList())
    }

    /** Show what changed and Try again (on by default): a lost number is named, ↻ asks for the next version. */
    @Test
    fun aLostNumberIsNamedAndTryAgainAsksForAnotherVersion() {
        val robot = openEditor()
        robot.type("see you at ")
        // the digit is on the symbols page
        robot.switchLayer(LayerKind.SYMBOLS1)
        robot.tapText("8")
        robot.switchLayer(LayerKind.LETTERS)
        byDesc(context.getString(R.string.toolbar_writing)).click()
        byText(context.getString(R.string.writing_style_shorter)).click()
        byText("See you then.")
        byText(context.getString(R.string.writing_panel_check, "8"))
        byDesc(context.getString(R.string.writing_panel_try_again)).click()
        byText("See you then, take 1.")
        assertEquals(listOf(0, 1), variants.toList())
        robot.assertText("see you at 8")
    }

    /**
     * *Show it before the download* (on by default): without the download the toolbar's button is there all the same, and its
     * panel offers the download with its size, asks nothing of the engine, and Download opens Settings, Writing help with its
     * confirmation (nothing is downloaded until that is confirmed).
     */
    @Test
    fun beforeTheDownloadTheButtonOffersItWithItsSize() {
        org.junit.Assume.assumeTrue("the phone can run writing help", WritingFiles.supported(context))
        WritingFiles.installedForTests = false
        KaonPrefs.from(context).writingButtonBeforeDownload = true
        // the first-run setup is done (it would come first otherwise)
        val ui = context.getSharedPreferences("kaon_ui_state", android.content.Context.MODE_PRIVATE)
        ui.edit().putBoolean("onboarding_done", true).commit()
        val robot = openEditor()
        robot.type("we has a apple")
        byDesc(context.getString(R.string.toolbar_writing)).click()
        val get = byText(context.getString(R.string.ui_writing_download))
        val offer = device.findObject(By.textContains(" MB"))
        assertTrue("the offer names the size", offer != null && offer.text.contains(" MB"))
        assertNull("no kind of help before the download", device.findObject(By.text(context.getString(R.string.writing_style_proofread))))
        get.click()
        // Settings, Writing help, with the download's confirmation
        byText(context.getString(R.string.ui_writing_confirm_title), timeoutMs = 20_000)
        assertTrue("nothing was sent", sent.isEmpty())
        device.pressBack()
        device.pressBack()
        ui.edit().clear().commit()
    }
}
