package io.github.namanwtf.kaon.keyboard

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.emoji.EmojiCategory
import io.github.namanwtf.kaon.keyboard.emoji.EmojiItem
import io.github.namanwtf.kaon.keyboard.emoji.EmojiPanelView
import io.github.namanwtf.kaon.keyboard.emoji.EmojiSection
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport
import io.github.namanwtf.kaon.keyboard.theme.Backdrop
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.PhotoBlur
import io.github.namanwtf.kaon.keyboard.theme.PhotoLimits
import io.github.namanwtf.kaon.keyboard.theme.ThemeContrast
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.keyboard.theme.ThemeSources
import io.github.namanwtf.kaon.keyboard.theme.TonalPalettes
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The colours the views really paint their quiet words in, on every theme with a backdrop: the space bar's language name
 * and layout, the suggestion bar's incognito words, its emoji search placeholder and "no results", and the emoji panel's
 * section titles on their band. Each must be the colour worked out to read over the backdrop (see ThemeContrast), not the
 * theme's plain hint colour.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ThemeTextWiringTest {
    private val sources = ThemeSources(TonalPalettes.palette(250.0), Backdrop.Photo("/p", 1L, PhotoLimits.MIN_DIM, PhotoBlur.LIGHT, 0xFFF0F0F0.toInt()))

    /** Every gallery theme that shows a picture or a gradient behind the keys, light and dark. */
    private val backdropThemes: List<Pair<String, KeyboardTheme>> = ThemeGallery.all.flatMap { g ->
        listOf(false, true).map { d -> "${g.id} dark=$d" to g.build(d, false, sources) }
    }.filter { it.second.backdrop != null }

    private class Text(val text: String, val color: Int, val x: Float, val y: Float)
    private class Box(val top: Float, val bottom: Float, val color: Int)

    /** A canvas that notes every word and every rectangle drawn on it, with the paint's colour at that moment. */
    private class Recorder(bmp: Bitmap) : Canvas(bmp) {
        val texts = ArrayList<Text>()
        val boxes = ArrayList<Box>()
        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            texts += Text(text, paint.color, x, y); super.drawText(text, x, y, paint)
        }
        override fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
            texts += Text(text.substring(start, end), paint.color, x, y); super.drawText(text, start, end, x, y, paint)
        }
        override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) {
            texts += Text(text.subSequence(start, end).toString(), paint.color, x, y); super.drawText(text, start, end, x, y, paint)
        }
        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            boxes += Box(top, bottom, paint.color); super.drawRect(left, top, right, bottom, paint)
        }
    }

    private fun draw(v: View): Recorder {
        val c = Recorder(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888))
        v.draw(c)
        return c
    }

    private fun Recorder.colourOf(text: String, what: String): Int {
        val found = texts.filter { it.text == text }
        assertTrue(found.isNotEmpty(), "$what: '$text' is drawn (drawn: ${texts.map { it.text }.distinct().take(12)})")
        return found.first().color
    }

    private fun hex(c: Int) = "#%08X".format(c)

    @Test
    fun theSpaceBarPaintsItsNameAndLayoutInTheColoursThatReadOverTheBackdrop() {
        val layout = SwipeTestSupport.repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
        assertTrue(backdropThemes.size >= 10, "the gallery has its backdrop themes")
        for ((name, t) in backdropThemes) {
            val view = KeyboardView(ApplicationProvider.getApplicationContext())
            view.setLayout(layout)
            view.setTheme(t, false)
            view.setSpaceBar("English", "Dvorak", "English, Dvorak")
            view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val drawn = draw(view)
            assertEquals(hex(ThemeContrast.spaceBarName(t)), hex(drawn.colourOf("English", name)), "$name: the language name")
            assertEquals(hex(ThemeContrast.spaceBarVariant(t)), hex(drawn.colourOf("Dvorak", name)), "$name: the layout")
        }
    }

    private fun strip(t: KeyboardTheme, set: (SuggestionStripView) -> Unit): Recorder {
        val s = SuggestionStripView(ApplicationProvider.getApplicationContext())
        s.setTheme(t)
        set(s)
        s.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        s.layout(0, 0, s.measuredWidth, s.measuredHeight)
        return draw(s)
    }

    @Test
    fun theSuggestionBarPaintsItsQuietWordsInTheColoursThatRead() {
        val incognito = ApplicationProvider.getApplicationContext<android.content.Context>().getString(R.string.incognito_hint)
        for ((name, t) in backdropThemes) {
            val inc = strip(t) { it.incognito = true; it.setCandidates(emptyList()) }
            assertEquals(hex(ThemeContrast.stripHint(t)), hex(inc.colourOf(incognito, name)), "$name: incognito words")

            val placeholder = strip(t) { it.setSearch(StripSearch("", emptyList(), emptyList(), "Search emoji", "No emoji")) }
            assertEquals(hex(ThemeContrast.fieldHint(t)), hex(placeholder.colourOf("Search emoji", name)), "$name: search placeholder")

            val none = strip(t) { it.setSearch(StripSearch("zzqx", emptyList(), emptyList(), "Search emoji", "No emoji")) }
            assertEquals(hex(ThemeContrast.stripHint(t)), hex(none.colourOf("No emoji", name)), "$name: no results")
        }
    }

    @Test
    fun theEmojiPanelPaintsItsTitlesInTheReadableColourOnABandOfTheStripsColour() {
        val list = EmojiTestSupport.realList()
        val sections = EmojiCategory.entries.map { c -> EmojiSection(c.ordinal, "Title ${c.id}", c.tabGlyph, list.inCategory(c).take(16).map { EmojiItem(it.text, it) }) }
        val first = sections.first().title
        for ((name, t) in backdropThemes) {
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            val panel = EmojiPanelView(activity)
            panel.sizeSource = object : View(activity) {
                override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), 600)
            }
            panel.setTheme(t)
            panel.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            panel.layout(0, 0, 1080, panel.measuredHeight)
            panel.setSections(sections)
            val drawn = draw(panel)
            val title = drawn.texts.first { it.text == first }
            assertEquals(hex(ThemeContrast.panelHint(t)), hex(title.color), "$name: section title")
            assertTrue(drawn.boxes.any { it.color == t.stripBackground && title.y > it.top && title.y < it.bottom }, "$name: the title sits on a band of the strip's colour")
        }
    }
}
