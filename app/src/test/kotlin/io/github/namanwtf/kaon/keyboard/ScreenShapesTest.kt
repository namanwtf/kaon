package io.github.namanwtf.kaon.keyboard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplay
import kotlin.test.assertEquals

/** Reading the screen the keyboard is on ([ScreenShapes.of]), before and after Android 11. */
@RunWith(RobolectricTestRunner::class)
class ScreenShapesTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After fun tearDown() {
        ScreenShapes.defaultDensityDpi = 0
        ScreenShapes.physicalDpi = 0f
    }

    /**
     * Before Android 11 the configuration's screen size leaves out the status and navigation bars (820 dp of a 914 dp tall
     * phone): the size is the display's real one, as the keyboard's window spans it, and the inches come from its dots per
     * inch.
     */
    @Test
    @Config(sdk = [29], qualifiers = "w411dp-h820dp-port-xxhdpi")
    fun beforeAndroid11TheRealSizeOfTheDisplayIsRead() {
        ScreenShapes.defaultDensityDpi = 480
        val display = shadowOf(ShadowDisplay.getDefaultDisplay())
        display.setRealWidth(1233)
        display.setRealHeight(2742)
        display.setXdpi(420f)
        display.setYdpi(420f)
        val s = ScreenShapes.of(context)
        assertEquals(411f, s.widthDp, 0.5f)
        assertEquals(914f, s.heightDp, 0.5f, "the real height, not the configuration's 820 dp")
        assertEquals(1f, s.sizeScale)
        assertEquals(1233f / 420f, s.shortSideInches, 0.01f)
    }

    /** From Android 11 the whole display area is read, and a display size other than the default gives its scale. */
    @Test
    @Config(sdk = [34], qualifiers = "w571dp-h656dp-port-560dpi")
    fun fromAndroid11TheWholeDisplayAreaIsRead() {
        ScreenShapes.defaultDensityDpi = 480
        ScreenShapes.physicalDpi = 388f
        val s = ScreenShapes.of(context)
        assertEquals(571f, s.widthDp, 1f)
        assertEquals(656f, s.heightDp, 1f)
        assertEquals(560f / 480f, s.sizeScale, 0.001f)
        assertEquals(571f * 3.5f / 388f, s.shortSideInches, 0.02f, "the Tecno's inner screen: about 5.2 in")
        assertEquals(SplitVerdict.SPLIT, SplitDecision.decide(SplitMode.AUTO, s))
    }

    /** Dots per inch that are not believable give no inches: the dp decide. */
    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun unbelievableDotsPerInchGiveNoInches() {
        ScreenShapes.physicalDpi = 40f
        assertEquals(0f, ScreenShapes.of(context).shortSideInches)
        ScreenShapes.physicalDpi = 0f // the display's own: 480 in Robolectric
        assertEquals(411f * 3f / 480f, ScreenShapes.of(context).shortSideInches, 0.01f)
    }
}
