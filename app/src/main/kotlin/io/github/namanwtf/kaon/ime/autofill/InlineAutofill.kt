package io.github.namanwtf.kaon.ime.autofill

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.BigScreenFrame
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.ThemeContrast
import java.util.Locale

/**
 * Autofill chips on the suggestion bar (Android 11 and later). When a field the user's autofill service can fill gets the
 * keyboard (a login, an address, a card, a one-time code), the system asks the keyboard how its chips should look
 * ([request]) and then hands it the service's suggestions ([onResponse]). Each suggestion is a view the autofill service draws
 * in its own process (an `InlineContentView`, a surface): Kaon places it and never sees what it shows, what it fills in or
 * what the user picks; nothing is read, kept or sent. Tapping a chip is handled between the service and the app.
 *
 * The chips sit over the suggestion slots of the strip ([SuggestionStripView.autofillShown]), in a row of their own laid over
 * the strip ([BigScreenFrame.overStrip]), created only the first time chips arrive. The copied-text chip, the Undo chip, the
 * toolbar toggle and the microphone keep their places; the suggestions, the emoji chips and the incognito marker step aside
 * while chips are shown, and come back as soon as the service has nothing to offer (it sends an empty answer, for example when
 * what is typed matches none of them) or the field is left. An open toolbar, the voice status and the emoji search cover them.
 *
 * Where they show depends on the field ([ChipField]): in a login or personal-details field (a password included) as soon as
 * the service offers them; in prose (a message, a note) and search boxes only once something is typed there and the service
 * still offers chips for it ([waitForTyping], [gate]).
 *
 * Nothing runs in between: no timer, no thread, no polling. Off ([KaonPrefs.inlineAutofill][io.github.namanwtf.kaon.settings.KaonPrefs.inlineAutofill]),
 * no request is made and the service shows its suggestions in its own drop-down under the field, as before chips (a moment
 * later than Kaon 0.1.24, which did not declare them: Android now asks the keyboard first).
 */
class InlineAutofill(private val context: Context, private val onChanged: () -> Unit) {

    /** One suggestion of an answer: whether the service pinned it (a way into the service itself), and how to make its view. */
    class Chip(val pinned: Boolean, val inflate: (done: (View?) -> Unit) -> Unit)

    /** Chips are on the bar now. */
    var shown = false
        private set

    /**
     * The bar holds something for the word being typed that the chips would hide (in a message, its auto-correction; in any
     * field, the user's shortcut): the chips step aside. In a message they stay aside until the word is done or gets shorter;
     * in a single line only while the word is the shortcut, and they come back once it no longer is (the service sends new
     * chips for what is typed, or none). Set by the keyboard
     * ([io.github.namanwtf.kaon.ime.KaonInputMethodService.onSuggestions]); in single-line fields (a login's username, an
     * address) a correction never hides them, and where nothing is suggested (a password, a name, suggestions off) they stay.
     */
    var stepAside = false
        set(value) {
            if (field == value) return
            field = value
            if (views.isNotEmpty()) refresh()
        }

    /**
     * The field is prose or a search box ([ChipField.ONCE_TYPED]) and nothing has been typed in it since it was opened, or
     * there is no text before the caret (as far as the keyboard knows): the chips wait. An answer that arrives meanwhile is
     * dropped, its views never made (it holds the chips for an empty field, all of the service's entries). Only an answer that
     * arrives once something is typed, which Android has filtered by that text, is shown. Set with [gate]. Always false in other
     * fields, where the chips show at once.
     */
    var waitForTyping = false
        private set

    /** The latest [gate] stamp: the field's text as the keyboard knows it. */
    private var textStamp = -1L

    /** [textStamp] when the answer whose chips are held arrived: the text they were filtered for. */
    private var chipsStamp = -1L

    /**
     * Sets [waitForTyping], from the keyboard ([io.github.namanwtf.kaon.ime.KaonInputMethodService]) before each answer is
     * taken and whenever the text or the caret changes. [stamp] names the field's text as the keyboard knows it (it changes with
     * every edit of the text, never with a move of the caret). Chips that were shown when the wait began are hidden but kept
     * while the text is the one they were made for: when the wait ends with it unchanged (the caret went to the start and back,
     * nothing was typed), they show again at once. Once the text has changed they are dropped, and the next answer, which
     * Android sends for every change, brings the chips.
     */
    fun gate(wait: Boolean, stamp: Long) {
        textStamp = stamp
        if (wait) {
            if (!waitForTyping) {
                waitForTyping = true
                answer++ // an answer still being made is dropped
                refresh()
            }
            if (views.isNotEmpty() && chipsStamp != stamp) put(emptyList())
            return
        }
        if (!waitForTyping) return
        waitForTyping = false
        if (views.isNotEmpty() && chipsStamp != stamp) put(emptyList()) else refresh()
    }

    /** Counts answers, so that the views of an older one, made late, are dropped. */
    private var answer = 0
    private var views: List<View> = emptyList()
    private var row: AutofillChipRow? = null
    private var frame: BigScreenFrame? = null
    private var strip: SuggestionStripView? = null
    private var room = false
    private var areaLeft = 0
    private var areaRight = 0

    /** The row of the chips (null until chips first arrived), for tests. */
    internal val chipRow: View? get() = row

    /**
     * Binds to the views of a new input view (a fold, an unfold and a rotation make new ones): chips shown on the old strip are
     * moved onto the new one.
     */
    fun attach(frame: BigScreenFrame, strip: SuggestionStripView) {
        this.frame = frame
        this.strip = strip
        room = false
        strip.onAutofillArea = { has, left, right ->
            room = has
            areaLeft = left
            areaRight = right
            place()
        }
        val old = row
        row = null
        old?.removeAllViews()
        (old?.parent as? ViewGroup)?.removeView(old)
        if (views.isNotEmpty()) put(views) else strip.autofillShown = false
    }

    /**
     * How the chips should look, for [android.inputmethodservice.InputMethodService.onCreateInlineSuggestionsRequest]; null
     * (no chips, the service's own drop-down instead) when [enabled] is off or the system's chips are of a version this does
     * not know.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun request(uiExtras: Bundle, enabled: Boolean, theme: KeyboardTheme?, locale: Locale?): InlineSuggestionsRequest? {
        if (!enabled) return null
        if (!UiVersions.getVersions(uiExtras).contains(UiVersions.INLINE_UI_VERSION_1)) return null
        val density = context.resources.displayMetrics.density
        val height = (CHIP_HEIGHT_DP * density).toInt()
        // narrow enough that a chip fits beside the paste chip and the mic on a phone, and two fit side by side
        val widest = minOf((MAX_WIDTH_DP * density).toInt(), (context.resources.displayMetrics.widthPixels * MAX_WIDTH_SHARE).toInt())
        val styles = UiVersions.newStylesBuilder().addStyle(style(theme, density)).build()
        val spec = InlinePresentationSpec.Builder(Size((MIN_WIDTH_DP * density).toInt(), height), Size(maxOf(widest, height), height))
            .setStyle(styles)
            .build()
        val builder = InlineSuggestionsRequest.Builder(List(MAX_CHIPS) { spec }).setMaxSuggestionCount(MAX_CHIPS)
        if (locale != null && locale.language.isNotEmpty()) builder.setSupportedLocales(LocaleList(locale))
        return builder.build()
    }

    /** The chips' look: the keyboard's quiet key colour as a pill, its strip text and hint colours, a little padding. */
    @RequiresApi(Build.VERSION_CODES.R)
    @SuppressLint("RestrictedApi")
    private fun style(theme: KeyboardTheme?, density: Float): InlineSuggestionUi.Style {
        val c = theme?.let { coloursOf(it) }
        val pad = (12f * density).toInt()
        val gap = (4f * density).toInt()
        val background = Icon.createWithResource(context, R.drawable.autofill_chip_bg).also { if (c != null) it.setTint(c.fill) }
        val chip = ViewStyle.Builder().setBackground(background).setPadding(pad, 0, pad, 0).build()
        val icon = ViewStyle.Builder().setBackground(background).setPadding(0, 0, 0, 0).build()
        val title = TextViewStyle.Builder().setLayoutMargin(gap, 0, gap, 0).setTextSize(14f).also { if (c != null) it.setTextColor(c.text) }.build()
        val subtitle = TextViewStyle.Builder().setLayoutMargin(0, 0, gap, 0).setTextSize(12f).also { if (c != null) it.setTextColor(c.hint) }.build()
        val image = ImageViewStyle.Builder().setLayoutMargin(0, 0, 0, 0).build()
        return InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(chip)
            .setSingleIconChipStyle(icon)
            .setTitleStyle(title)
            .setSubtitleStyle(subtitle)
            .setStartIconStyle(image)
            .setEndIconStyle(image)
            .build()
    }

    /**
     * The service's answer, from [android.inputmethodservice.InputMethodService.onInlineSuggestionsResponse]: true when it
     * holds chips. An empty answer takes the chips away (and gives the bar back to the suggestions). Chips that arrive while
     * something covers their place (an open toolbar, the voice status, the emoji search) are kept and shown once it is gone
     * ([place]). (Android does not read the answer's value: it never brings back the service's own list.)
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun onResponse(response: InlineSuggestionsResponse): Boolean {
        val chips = response.inlineSuggestions.map { s ->
            Chip(s.info.isPinned) { done ->
                // the size the spec of this very suggestion allows (the screen's density may have changed since the request);
                // a chip that cannot be made is left out, never a crash of the keyboard
                runCatching {
                    val size = Size(ViewGroup.LayoutParams.WRAP_CONTENT, s.info.inlinePresentationSpec.maxSize.height)
                    val test = inflater
                    if (test != null) test(s, size, done) else s.inflate(context, size, context.mainExecutor) { v -> done(v) }
                }.onFailure { done(null) }
            }
        }
        return show(chips)
    }

    /** Tests only: makes the view of one suggestion in place of the system, and sees the size asked for. */
    internal var inflater: ((Any, Size, (View?) -> Unit) -> Unit)? = null

    /**
     * Shows [chips] (pinned ones first, at most [MAX_CHIPS]) once all their views are made; none takes the chips away, and so
     * does an answer that arrives while the chips [waitForTyping] (its views are not made). True when the answer holds chips.
     */
    fun show(chips: List<Chip>): Boolean {
        val id = ++answer
        if (chips.isEmpty() || waitForTyping) {
            put(emptyList())
            return chips.isNotEmpty()
        }
        val forText = textStamp // the text this answer was filtered for
        val ordered = chips.filter { it.pinned } + chips.filter { !it.pinned }
        val take = ordered.take(MAX_CHIPS)
        val made = arrayOfNulls<View>(take.size)
        var waiting = take.size
        for ((i, c) in take.withIndex()) {
            c.inflate { v ->
                if (id == answer) {
                    made[i] = v
                    waiting--
                    if (waiting == 0) {
                        chipsStamp = forText
                        put(made.filterNotNull())
                    }
                }
            }
        }
        return true
    }

    /** Takes the chips away (the field was left, or the setting turned off); an answer still being made is dropped. */
    fun clear() {
        answer++
        if (views.isNotEmpty() || shown) put(emptyList())
    }

    private fun put(list: List<View>) {
        views = list
        var r = row
        if (r == null && list.isNotEmpty()) {
            val f = frame
            if (f != null) {
                r = AutofillChipRow(context)
                row = r
                f.overStrip = r
            }
        }
        r?.setChips(list)
        refresh()
    }

    /** Shows the chips held, or steps them aside while a word is typed. */
    private fun refresh() {
        shown = views.isNotEmpty() && !stepAside && !waitForTyping
        strip?.autofillShown = shown
        place()
        onChanged()
    }

    /** Puts the row where the strip has room for it, or hides it. */
    private fun place() {
        val r = row ?: return
        val s = strip
        val visible = shown && room && s != null
        if (visible) {
            r.rtl = s!!.rtl
            val inset = (EDGE_DP * context.resources.displayMetrics.density).toInt() // clear of the paste chip and the bar's edge
            r.setPadding(areaLeft + inset, 0, (s.width - areaRight).coerceAtLeast(0) + inset, 0)
        }
        val v = if (visible) View.VISIBLE else View.GONE
        if (r.visibility != v) r.visibility = v
    }

    data class Colours(val fill: Int, val text: Int, val hint: Int)

    companion object {
        /**
         * Whether this build tells Android it can show chips (R.bool.kaon_inline_autofill, the value method.xml declares) and
         * Android can ask for them (11 and later). When false, Android never asks, and the setting is not shown.
         */
        fun declared(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && context.resources.getBoolean(R.bool.kaon_inline_autofill)

        const val CHIP_HEIGHT_DP = 32f
        const val MIN_WIDTH_DP = 48f
        const val MAX_WIDTH_DP = 200f

        /** The most of the screen's width one chip may take. */
        const val MAX_WIDTH_SHARE = 0.4f

        /** Space between the chips and what is beside them. */
        const val EDGE_DP = 6f

        /** At most this many chips: more would not fit beside the other things on the bar. */
        const val MAX_CHIPS = 6

        /** The chips' colours in [t]: the fill of the quiet keys, the strip's text, and its hint colour for a second line. */
        fun coloursOf(t: KeyboardTheme): Colours = Colours(t.specialKeyFill, t.stripText, ThemeContrast.stripHint(t))
    }
}

/**
 * The chips in a row over the strip's suggestion slots, centred in its height, from the start (the right end in a right-to-left
 * language), as many as fit inside its padding: a chip that does not fit whole is not shown at all, so nothing is ever cut.
 * Taps outside the chips go through to the strip under it.
 */
class AutofillChipRow(context: Context) : ViewGroup(context) {
    var rtl = false
    private val gap = (6f * context.resources.displayMetrics.density).toInt()
    private var fits = 0

    /** How many chips fit (for tests). */
    val fitting: Int get() = fits

    fun setChips(list: List<View>) {
        removeAllViews()
        for (v in list) {
            (v.parent as? ViewGroup)?.removeView(v)
            addView(v, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val room = (w - paddingLeft - paddingRight).coerceAtLeast(0)
        var used = 0
        fits = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
            val need = c.measuredWidth + if (fits > 0) gap else 0
            if (fits == i && used + need <= room) {
                used += need
                fits++
            }
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val h = b - t
        var x = if (rtl) (r - l) - paddingRight else paddingLeft
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (i >= fits) {
                c.layout(0, 0, 0, 0)
                continue
            }
            val cw = c.measuredWidth
            val top = (h - c.measuredHeight) / 2
            if (rtl) {
                c.layout(x - cw, top, x, top + c.measuredHeight)
                x -= cw + gap
            } else {
                c.layout(x, top, x + cw, top + c.measuredHeight)
                x += cw + gap
            }
        }
    }
}
