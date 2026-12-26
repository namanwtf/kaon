package io.github.namanwtf.kaon.keyboard

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.dictation.DictationPhase
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.InputViewEvents
import io.github.namanwtf.kaon.keyboard.theme.KeyboardTheme
import io.github.namanwtf.kaon.keyboard.theme.KeyboardThemes

/**
 * What the strip shows while a dictation is going on or has failed: a line of [text] (a running transcript when
 * [transcript] is true, so the end of it matters) and, when there is something to do about a problem, a pill button.
 */
class VoiceStripStatus(
    val text: String,
    val transcript: Boolean,
    val actionLabel: String? = null,
    /**
     * A small close button (an x) after the pill, and what a screen reader says for it; null: none (as in 0.1.32). Used by the
     * words of an interrupted dictation offered for this field, and by the question asked while they are still finishing.
     */
    val closeLabel: String? = null,
)

/**
 * One button of the toolbar: an [id] its owner understands, the [label] of its pill and its [iconRes] (a vector drawable, tinted).
 * A button that has nothing to do now is not [enabled] (drawn faint, a tap does nothing); a switch has [checked] (on: drawn in
 * the accent colour), null for a plain button.
 */
class ToolbarItem(val id: Int, val label: String, val iconRes: Int, val enabled: Boolean = true, val checked: Boolean? = null) {
    internal fun sameButton(o: ToolbarItem) = id == o.id && label == o.label && iconRes == o.iconRes
    internal fun sameState(o: ToolbarItem) = enabled == o.enabled && checked == o.checked
}

/**
 * What the strip shows while the user searches emoji: the [query] typed so far and the [results] to tap (what is drawn and
 * what is inserted; [labels] are their spoken names). [hint] is shown while the query is empty, [empty] when nothing matches.
 * A sticker search has the results' [stickers] (drawn as their pictures, see [SuggestionStripView.stickerImage]).
 */
class StripSearch(
    val query: String,
    val results: List<String>,
    val labels: List<String>,
    val hint: String,
    val empty: String,
    val stickers: List<io.github.namanwtf.kaon.keyboard.stickers.Sticker>? = null,
)

/**
 * The three-slot suggestion strip above the keys. Tapping a slot reports its index to [onCandidateClick]. When there is
 * nothing to suggest and the field is incognito it shows a small incognito marker as well.
 *
 * The strip keeps its height whatever it shows. With a toolbar ([toolbarItems]) the row is never blank: without suggestions
 * the toolbar's buttons are laid out in it; with suggestions a small toggle at the left end opens them over the suggestions.
 * A short Undo chip ([showUndo]) takes the right end for a few seconds, and while the emoji search is on ([setSearch]) the row
 * is the search: the query, the results and a way back.
 *
 * With [micShown] a microphone sits at the right end of the row (the left end of a right-to-left row), outside everything
 * else: from the end, the microphone, then the Undo chip or the emoji chips, then the suggestions; it stays while a dictation
 * is shown, as the way to stop it. A chip with recently copied text ([setClip]) takes the start of the row, after the toolbar
 * toggle; the suggestions share what is left between the two ends.
 */
@SuppressLint("ViewConstructor")
class SuggestionStripView(context: Context) : View(context) {

    var onCandidateClick: ((Int) -> Unit)? = null

    /**
     * A suggestion was held. Return true when that did something (then the release does not pick the suggestion), false to
     * let the release pick it as usual.
     */
    var onCandidateLongClick: ((Int) -> Boolean)? = null

    /** The pill button of the voice status was tapped. */
    var onVoiceAction: (() -> Unit)? = null

    /** The close button of the voice status ([VoiceStripStatus.closeLabel]) was tapped. */
    var onVoiceClose: (() -> Unit)? = null

    /** A toolbar button was tapped (its [ToolbarItem.id]). */
    var onToolbarItem: ((Int) -> Unit)? = null

    /** The toolbar toggle was tapped; the owner flips [toolbarOpen] (and so keeps the state when the view is rebuilt). */
    var onToolbarToggle: (() -> Unit)? = null

    /** The Undo chip was tapped. */
    var onUndoChip: (() -> Unit)? = null

    /** An emoji suggestion was tapped (its index in the list given to [setEmojiSuggestions]). */
    var onEmojiSuggestion: ((Int) -> Unit)? = null

    /** The microphone at the end of the row was tapped. */
    var onMic: (() -> Unit)? = null

    /** The chip with the copied text was tapped (paste it). */
    var onClipChip: (() -> Unit)? = null

    /** The chip with the copied text was held (put it away without pasting). */
    var onClipDismiss: (() -> Unit)? = null

    var onSearchResult: ((Int) -> Unit)? = null

    /** A sticker's picture for the sticker search, or null while it is being decoded (the strip is redrawn then). */
    var stickerImage: ((io.github.namanwtf.kaon.keyboard.stickers.Sticker) -> android.graphics.Bitmap?)? = null
    var onSearchBack: (() -> Unit)? = null

    /** While not null the strip shows the dictation status instead of suggestions. */
    var voice: VoiceStripStatus? = null
        private set

    /**
     * The toolbar's buttons. Empty (the default) means no toolbar: the row then behaves as it always did, and is blank when
     * there is nothing to suggest.
     */
    var toolbarItems: List<ToolbarItem> = emptyList()
        set(value) {
            val old = field
            field = value
            if (value.size == old.size && value.indices.all { value[it].sameButton(old[it]) }) {
                // the same buttons: only what they show (enabled, on or off) may have changed
                if (!value.indices.all { value[it].sameState(old[it]) }) {
                    invalidate()
                    a11y.invalidateRoot()
                }
                return
            }
            toolbarIcons = value.map { ContextCompat.getDrawable(context, it.iconRes)!!.mutate().also { d -> d.setTint(theme.specialKeyText) } }
            pressedTarget = TARGET_NONE
            relayoutAll()
            a11y.invalidateRoot()
            invalidate()
        }

    /** The toolbar is opened over the suggestions (matters only while there are suggestions; without them it is always shown). */
    var toolbarOpen = false
        set(value) {
            if (field != value) {
                field = value
                pressedTarget = TARGET_NONE
                relayoutAll()
                a11y.invalidateRoot()
                invalidate()
            }
        }

    /** The microphone at the end of the row: in fields where dictation is offered and the user wants it on the strip. */
    var micShown = false
        set(value) {
            if (field != value) {
                field = value
                if (!value && pressedTarget == TARGET_MIC) pressedTarget = TARGET_NONE
                relayoutAll()
                relayoutVoice()
                a11y.invalidateRoot()
                invalidate()
            }
        }

    /** A dictation is under way: the microphone is drawn filled and a tap stops it. */
    var micActive = false
        set(value) {
            if (field != value) {
                field = value
                a11y.invalidateRoot()
                invalidate()
                startMicAnimation()
            }
        }

    /**
     * "Show a stop button while dictating" (Settings, Voice typing). On: while [micActive], the microphone becomes a stop button
     * (a rounded square on the accent fill) whose ring follows the voice level ([setMicLevel]) while it records, and a turning
     * ring while the speech is turned into text ([micPhase]), where a tap cancels. Off: the microphone is only drawn filled,
     * exactly as in 0.1.32, and [micPhase] and the level change nothing.
     */
    var stopButton = false
        set(value) {
            if (field != value) {
                field = value
                a11y.invalidateRoot()
                invalidate()
                startMicAnimation()
            }
        }

    /** Where the dictation is (the service sets it with [micActive]); only drawn with [stopButton]. */
    var micPhase: DictationPhase = DictationPhase.IDLE
        set(value) {
            if (field != value) {
                field = value
                if (value != DictationPhase.LISTENING) {
                    micLevelTarget = 0f
                    micLevelShown = 0f
                }
                lastMicFrameMs = SystemClock.uptimeMillis()
                if (stopButton) {
                    a11y.invalidateRoot()
                    invalidate()
                }
                startMicAnimation()
            }
        }

    /**
     * The lighter keyboard ([io.github.namanwtf.kaon.ime.LightMode]): the stop button is drawn still (no ring that moves, no
     * turning ring), as the mic key is.
     */
    var lightMode = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
                startMicAnimation()
            }
        }

    /** The voice level (0..1) while recording, the same as the mic key gets; with [stopButton] the stop button's ring follows it. */
    fun setMicLevel(level: Float) {
        val l = level.coerceIn(0f, 1f)
        micLevelTarget = l
        // through silence the ring is at rest and nothing is drawn: only a level that moves it starts the frames again
        if (stopButton && micPhase == DictationPhase.LISTENING && (l > MIC_REST || micLevelShown > MIC_REST)) startMicAnimation()
    }

    /** The text of the copied-text chip while it is shown, null otherwise. */
    var clipLabel: String? = null
        private set
    private var clipDescription = ""

    /** The text of the Undo chip while it is shown, null otherwise. */
    var undoLabel: String? = null
        private set
    private var undoDescription = ""

    /** The emoji search being shown instead of the row, or null. */
    var search: StripSearch? = null
        private set

    var incognito = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private var theme: KeyboardTheme = KeyboardThemes.kaonDark()
    /** The hint colour as it reads on the strip and in the search pill (see ThemeContrast). */
    private var stripHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.stripHint(theme)
    private var fieldHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.fieldHint(theme)
    private var candidates: List<Candidate> = emptyList()
    private val shown = arrayOfNulls<String>(SLOTS)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val boldFace: Typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val fm = Paint.FontMetrics()
    private val incognitoIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_incognito)!!.mutate()
    private val incognitoLabel = context.getString(R.string.incognito_hint)
    private val toggleIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_tb_toggle)!!.mutate()
    private val closeIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_tb_close)!!.mutate()
    private val micIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_strip_mic)!!.mutate()
    private val micIconActive: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_strip_mic)!!.mutate()
    private val clipIcon: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_strip_clip)!!.mutate()
    private var toolbarIcons: List<Drawable> = emptyList()
    private var pressedSlot = -1
    private var longPressed = false

    /**
     * Whether a long press on a suggestion or on the copied-text chip asks for the long-press buzz (which the system's own
     * touch-vibration setting then allows or not, as in 0.1.13, whatever Kaon's "Vibrate on key press" is). The service turns
     * it off only while the lighter keyboard is active; on, the default, it is the strip of 0.1.13.
     */
    var longPressHaptics = true

    private val clipLongPress = Runnable {
        if (pressedTarget == TARGET_CLIP && clipShown) {
            longPressed = true
            pressedTarget = TARGET_NONE
            invalidate()
            if (longPressHaptics) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onClipDismiss?.invoke()
        }
    }
    private val longPress = Runnable {
        val slot = pressedSlot
        if (slot >= 0 && onCandidateLongClick?.invoke(slot) == true) {
            longPressed = true
            pressedSlot = -1
            invalidate()
            if (longPressHaptics) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }
    private val pill = RectF()
    private val stickerDst = RectF()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var voicePillPressed = false
    private val voiceClose = RectF()
    private var voiceClosePressed = false
    private var voiceShown: CharSequence = ""
    private val textPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, TEXT_SP, resources.displayMetrics)
    private val smallPx = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)

    // ---- layout of the row (pixels), worked out when the size or the content changes, never while drawing ----

    /** Left edge of the first suggestion slot (after the toggle) and the width of one slot. */
    private var slotsLeft = 0f
    private var slotW = 0f

    /** Slots that are drawn and can be tapped: all, or one less while the Undo chip is on top of the last. */
    private var visibleSlots = SLOTS

    /** The row shows the toolbar's buttons (no suggestions, or the toolbar is open). */
    private var buttonsInline = false
    private val toggleRect = RectF()
    private var toggleShown = false
    private var toggleIsClose = false
    private var pillRects = Array(0) { RectF() }
    private var pillTextVisible = true
    private val chipRect = RectF()
    private var chipShown = false
    private val micRect = RectF()
    private val micHit = RectF()
    private var voiceMicPressed = false
    private var micLevelTarget = 0f
    private var micLevelShown = 0f
    private var lastMicFrameMs = 0L
    private var micAnimating = false
    private val micArc = RectF()

    /** Frames the stop button's animation has drawn so far; tests check that it runs while dictating and stops after. */
    internal var micFrames = 0
        private set

    private val micFrame: Runnable = object : Runnable {
        override fun run() {
            micAnimating = false
            if (stepMic()) {
                micAnimating = true
                postOnAnimationDelayed(this, MIC_FRAME_MS) // 30 frames a second are plenty for a ring
            }
        }
    }
    private val clipRect = RectF()

    /** For cutting the chip's text to fit (relayout only). */
    private val clipTextPaint = android.text.TextPaint()
    private val clipHit = RectF()
    private var clipShown = false
    private var clipShownText = ""

    /** How many slots share the room of the suggestions: three, or two beside the copied-text chip on a narrow row. */
    private var slotCount = SLOTS

    // emoji suggestions: up to two small chips at the right end of the row (one on a narrow strip)
    private var emojiGlyphs: List<String> = emptyList()
    private var emojiLabels: List<String> = emptyList()
    private val emojiRects = Array(MAX_EMOJI) { RectF() }
    private var emojiVisible = 0
    /** Right edge of the area the suggestions and toolbar buttons may use: the left edge of the emoji chips, or the end of the row. */
    private var contentRight = 0f
    private var pressedTarget = TARGET_NONE

    // the search row
    private val searchBackRect = RectF()
    private val searchQueryRect = RectF()
    private var resultsLeft = 0f
    private var resultScroll = 0f
    private var resultDownX = 0f
    private var resultLastX = 0f
    private var resultDragging = false
    private var pressedResult = -1
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var queryShown: CharSequence = ""

    // the conversion row (Japanese, Chinese: docs/CJK.md)
    /** The conversions of the reading being typed, shown instead of the row while there are any; a tap reports its index. */
    var conversion: List<String>? = null
        private set
    private var convLeft = FloatArray(0)
    private var convWidth = FloatArray(0)
    private var convEnd = 0f
    private var convScroll = 0f
    private var pressedConv = -1

    private val a11y = SlotAccessibility()

    init {
        isClickable = true
        contentDescription = context.getString(R.string.suggestions_description)
        ViewCompat.setAccessibilityDelegate(this, a11y)
        toggleIcon.setTint(theme.specialKeyText)
        closeIcon.setTint(theme.specialKeyText)
        tintOwnIcons(theme)
    }

    private fun tintOwnIcons(t: KeyboardTheme) {
        micIcon.setTint(t.specialKeyText)
        micIconActive.setTint(t.accentKeyText)
        clipIcon.setTint(t.specialKeyText)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    /** Each suggestion, button and result is a virtual view, so TalkBack can read and activate it. */
    private inner class SlotAccessibility : ExploreByTouchHelper(this@SuggestionStripView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            if (voice != null) {
                return when {
                    micShown && micHit.contains(x, y) -> ID_MIC
                    !voiceClose.isEmpty && voiceClose.contains(x, y) -> ID_VOICE_CLOSE
                    pill.contains(x, y) -> 0
                    else -> INVALID_ID
                }
            }
            if (search != null) return searchIdAt(x, y)
            if (conversion != null) return convIndexAt(x).let { if (it >= 0) ID_CONV + it else INVALID_ID }
            return when (val t = targetAt(x, y)) {
                TARGET_NONE -> INVALID_ID
                TARGET_TOGGLE -> ID_TOGGLE
                TARGET_CHIP -> ID_CHIP
                TARGET_MIC -> ID_MIC
                TARGET_CLIP -> ID_CLIP
                in TARGET_EMOJI until TARGET_EMOJI + MAX_EMOJI -> ID_EMOJI + (t - TARGET_EMOJI)
                else -> if (t >= TARGET_PILL) ID_PILLS + (t - TARGET_PILL) else t - TARGET_SLOT
            }
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            val v = voice
            if (v != null) {
                if (v.actionLabel != null) virtualViewIds.add(0)
                if (v.closeLabel != null) virtualViewIds.add(ID_VOICE_CLOSE)
                if (micShown) virtualViewIds.add(ID_MIC)
                return
            }
            val s = search
            if (s != null) {
                virtualViewIds.add(ID_BACK)
                for (i in s.results.indices) virtualViewIds.add(ID_RESULTS + i)
                return
            }
            val cv = conversion
            if (cv != null) {
                for (i in cv.indices) virtualViewIds.add(ID_CONV + i)
                return
            }
            if (toggleShown) virtualViewIds.add(ID_TOGGLE)
            if (clipShown) virtualViewIds.add(ID_CLIP)
            if (buttonsInline) {
                for (i in toolbarItems.indices) virtualViewIds.add(ID_PILLS + i)
            } else {
                for (i in 0 until minOf(visibleSlots, candidates.size)) virtualViewIds.add(i)
            }
            if (chipShown) virtualViewIds.add(ID_CHIP)
            for (i in 0 until emojiVisible) virtualViewIds.add(ID_EMOJI + i)
            if (micShown) virtualViewIds.add(ID_MIC)
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            if (id == ID_MIC) {
                node.contentDescription = context.getString(
                    when {
                        !micActive -> R.string.strip_mic
                        stopButton && micPhase == DictationPhase.WORKING -> R.string.key_mic_cancel
                        else -> R.string.key_mic_stop
                    },
                )
                node.className = "android.widget.Button"
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                node.isClickable = true
                node.setBoundsInParent(if (micShown) Rect(micHit.left.toInt(), micHit.top.toInt(), micHit.right.toInt(), micHit.bottom.toInt()) else Rect())
                return
            }
            val v = voice
            if (v != null && id == ID_VOICE_CLOSE) {
                node.contentDescription = v.closeLabel ?: ""
                node.className = "android.widget.Button"
                node.setBoundsInParent(Rect(voiceClose.left.toInt(), voiceClose.top.toInt(), voiceClose.right.toInt(), voiceClose.bottom.toInt()))
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                node.isClickable = true
                return
            }
            if (v != null) {
                node.contentDescription = v.actionLabel ?: ""
                node.className = "android.widget.Button"
                node.setBoundsInParent(Rect(pill.left.toInt(), pill.top.toInt(), pill.right.toInt(), pill.bottom.toInt()))
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                node.isClickable = true
                return
            }
            node.className = "android.widget.Button"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            node.isClickable = true
            node.setBoundsInParent(Rect()) // a view that is not on the row (any more) has no place; the cases below give the others theirs
            val s = search
            val cv = conversion
            when {
                s == null && cv != null && id >= ID_CONV -> {
                    val i = id - ID_CONV
                    node.contentDescription = cv.getOrNull(i)?.let { context.getString(R.string.suggestion_slot, it) } ?: ""
                    if (i in cv.indices) setBounds(node, convRect(i, RectF()))
                }
                s != null && id == ID_BACK -> {
                    node.contentDescription = context.getString(R.string.emoji_search_back)
                    setBounds(node, searchBackRect)
                }
                s != null -> {
                    val i = id - ID_RESULTS
                    node.contentDescription = s.labels.getOrNull(i) ?: s.results.getOrNull(i) ?: ""
                    val left = resultsLeft + i * RESULT_DP * density - resultScroll
                    node.setBoundsInParent(Rect(left.toInt(), 0, (left + RESULT_DP * density).toInt(), height))
                }
                id == ID_TOGGLE -> {
                    node.contentDescription = context.getString(if (toggleIsClose) R.string.toolbar_close else R.string.toolbar_open)
                    setBounds(node, toggleHit)
                }
                id == ID_CHIP -> {
                    node.contentDescription = undoDescription
                    setBounds(node, chipHit)
                }
                id == ID_CLIP -> {
                    node.contentDescription = clipDescription
                    setBounds(node, clipHit)
                    if (clipShown && onClipDismiss != null) {
                        node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(ACTION_DISMISS_CLIP, context.getString(R.string.clip_chip_dismiss)))
                    }
                }
                id in ID_EMOJI until ID_EMOJI + MAX_EMOJI -> {
                    val i = id - ID_EMOJI
                    node.contentDescription = emojiLabels.getOrNull(i) ?: emojiGlyphs.getOrNull(i) ?: ""
                    setBounds(node, emojiHit[i])
                }
                id >= ID_PILLS -> {
                    val i = id - ID_PILLS
                    val item = toolbarItems.getOrNull(i)
                    node.contentDescription = item?.label ?: ""
                    pillHit.getOrNull(i)?.let { setBounds(node, it) }
                    if (item != null && !item.enabled) {
                        node.isEnabled = false
                        node.isClickable = false
                        node.removeAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
                    }
                    if (item?.checked != null) {
                        node.className = "android.widget.ToggleButton"
                        node.isCheckable = true
                        node.isChecked = item.checked
                    }
                }
                else -> {
                    val c = candidates.getOrNull(id)
                    node.contentDescription = if (c == null) "" else context.getString(R.string.suggestion_slot, c.text)
                    node.setBoundsInParent(Rect(slotTextLeft[id.coerceIn(0, SLOTS - 1)].toInt(), 0, slotTextRight[id.coerceIn(0, SLOTS - 1)].toInt(), height))
                }
            }
        }

        private fun setBounds(node: AccessibilityNodeInfoCompat, r: RectF) {
            node.setBoundsInParent(Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()))
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action == ACTION_DISMISS_CLIP && id == ID_CLIP && voice == null && search == null) {
                if (!clipShown) return false
                onClipDismiss?.invoke()
                return true
            }
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            if (id == ID_MIC) {
                if (!micShown) return false
                onMic?.invoke()
                return true
            }
            if (voice != null) {
                if (id == ID_VOICE_CLOSE) onVoiceClose?.invoke() else onVoiceAction?.invoke()
                return true
            }
            val cv = conversion
            if (search == null && cv != null) {
                if (id - ID_CONV !in cv.indices) return false
                onCandidateClick?.invoke(id - ID_CONV)
                return true
            }
            val s = search
            if (s != null) {
                if (id == ID_BACK) onSearchBack?.invoke() else if (id - ID_RESULTS in s.results.indices) onSearchResult?.invoke(id - ID_RESULTS) else return false
                return true
            }
            when {
                id == ID_TOGGLE -> onToolbarToggle?.invoke()
                id == ID_CHIP -> onUndoChip?.invoke()
                id == ID_CLIP -> if (clipShown) onClipChip?.invoke() else return false
                id in ID_EMOJI until ID_EMOJI + MAX_EMOJI -> {
                    if (id - ID_EMOJI >= emojiVisible) return false
                    onEmojiSuggestion?.invoke(id - ID_EMOJI)
                }
                id >= ID_PILLS -> toolbarItems.getOrNull(id - ID_PILLS)?.takeIf { it.enabled }?.let { onToolbarItem?.invoke(it.id) } ?: return false
                else -> {
                    if (candidates.getOrNull(id) == null) return false
                    onCandidateClick?.invoke(id)
                }
            }
            return true
        }
    }

    private fun searchIdAt(x: Float, y: Float): Int {
        val s = search ?: return ExploreByTouchHelper.INVALID_ID
        if (searchBackRect.contains(x, y)) return ID_BACK
        val i = resultIndexAt(x)
        return if (i in s.results.indices) ID_RESULTS + i else ExploreByTouchHelper.INVALID_ID
    }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        stripHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.stripHint(t)
        fieldHint = io.github.namanwtf.kaon.keyboard.theme.ThemeContrast.fieldHint(t)
        incognitoIcon.setTint(stripHint)
        toggleIcon.setTint(t.specialKeyText)
        closeIcon.setTint(t.specialKeyText)
        for (d in toolbarIcons) d.setTint(t.specialKeyText)
        tintOwnIcons(t)
        invalidate()
    }

    /** Shows (or, with null, hides) the dictation status. A change is announced to screen readers. */
    fun setVoiceStatus(status: VoiceStripStatus?) {
        val changed = status?.text != voice?.text || status?.actionLabel != voice?.actionLabel || status?.closeLabel != voice?.closeLabel
        voice = status
        voicePillPressed = false
        voiceClosePressed = false
        relayoutVoice()
        reportAutofill()
        a11y.invalidateRoot()
        invalidate()
        // the live transcript changes many times a second: only the state words are announced
        if (status != null && changed && !status.transcript) announceForAccessibility(status.text)
    }

    /** Puts the Undo chip on the right end of the row ([label] is its text, [description] what a screen reader says), or removes it with null. */
    fun showUndo(label: String?, description: String = label ?: "") {
        if (label == undoLabel && description == undoDescription) return
        undoLabel = label
        undoDescription = description
        if (label == null && pressedTarget == TARGET_CHIP) pressedTarget = TARGET_NONE
        relayoutAll()
        a11y.invalidateRoot()
        invalidate()
    }

    /**
     * Puts the chip with recently copied text at the start of the row ([label] is what it shows: a short preview, or a word
     * such as "Paste" when the text is not shown; [description] what a screen reader says), or removes it with null.
     */
    fun setClip(label: String?, description: String = label ?: "") {
        if (label == clipLabel && description == clipDescription) return
        clipLabel = label
        clipDescription = description
        if (label == null && pressedTarget == TARGET_CLIP) pressedTarget = TARGET_NONE
        relayoutAll()
        a11y.invalidateRoot()
        invalidate()
    }

    /**
     * Shows emoji suggestions ([glyphs], what is drawn and inserted; [labels], what a screen reader says) as small chips at the
     * right end of the row, or removes them with an empty list. At most one fits on a narrow strip, two on a wide one; text
     * suggestions keep their place, only a little narrower. The Undo chip and the open toolbar take the place when they need it.
     */
    fun setEmojiSuggestions(glyphs: List<String>, labels: List<String> = glyphs) {
        if (glyphs == emojiGlyphs && labels == emojiLabels) return
        emojiGlyphs = glyphs
        emojiLabels = labels
        if (pressedTarget >= TARGET_EMOJI && pressedTarget < TARGET_EMOJI + MAX_EMOJI) pressedTarget = TARGET_NONE
        relayoutAll()
        a11y.invalidateRoot()
        invalidate()
    }

    /**
     * Shows [words] (the conversions of what is being typed on the Japanese or Chinese layout, best first) as one row that
     * scrolls sideways, in place of the three slots, the toolbar and the chips; null or empty puts the row back. The first word
     * is the one a space takes, drawn in the accent colour as an auto-correction is.
     */
    fun setConversion(words: List<String>?) {
        val w = words?.takeIf { it.isNotEmpty() }
        if (w == conversion) return
        conversion = w
        convScroll = 0f
        pressedConv = -1
        relayoutConversion()
        a11y.invalidateRoot()
        invalidate()
    }

    private fun relayoutConversion() {
        val c = conversion ?: return
        paint.typeface = Typeface.DEFAULT
        paint.textSize = textPx
        val pad = CONV_PAD_DP * density
        val min = MIN_HIT_DP * density
        convLeft = FloatArray(c.size)
        convWidth = FloatArray(c.size)
        var x = 4f * density
        for (i in c.indices) {
            convLeft[i] = x
            convWidth[i] = maxOf(min, paint.measureText(c[i]) + 2 * pad)
            x += convWidth[i]
        }
        convEnd = x + 4f * density
        convScroll = convScroll.coerceIn(0f, maxConvScroll())
    }

    private fun maxConvScroll(): Float = (convEnd - width).coerceAtLeast(0f)

    /** Index of the conversion under [x] (in a right-to-left row the first one is at the right end), or -1. */
    private fun convIndexAt(x: Float): Int {
        val c = conversion ?: return -1
        val at = (if (rtl) width - x else x) + convScroll
        for (i in c.indices) if (at >= convLeft[i] && at < convLeft[i] + convWidth[i]) return i
        return -1
    }

    /** Where conversion [i] is drawn, in view coordinates. */
    private fun convRect(i: Int, out: RectF): RectF {
        val l = convLeft[i] - convScroll
        val r = l + convWidth[i]
        return if (rtl) out.apply { set(width - r, 0f, width - l, height.toFloat()) } else out.apply { set(l, 0f, r, height.toFloat()) }
    }

    private val convCell = RectF()

    private fun drawConversion(canvas: Canvas) {
        val c = conversion ?: return
        paint.textSize = textPx
        paint.getFontMetrics(fm)
        val base = height * 0.5f - (fm.ascent + fm.descent) * 0.5f
        for (i in c.indices) {
            val r = convRect(i, convCell)
            if (r.right < 0f || r.left > width) continue
            if (i == pressedConv) {
                paint.color = theme.specialKeyFill
                canvas.drawRoundRect(r.left + 2f * density, 4f * density, r.right - 2f * density, height - 4f * density, 12f * density, 12f * density, paint)
            }
            paint.typeface = if (i == 0) boldFace else Typeface.DEFAULT
            paint.color = if (i == 0) theme.stripAccentText else theme.stripText
            canvas.drawText(c[i], r.centerX(), base, paint)
            if (i > 0 && i != pressedConv && i - 1 != pressedConv) {
                paint.color = theme.stripDivider
                val x = if (rtl) r.right else r.left
                canvas.drawRect(x - 0.5f * density, height * 0.28f, x + 0.5f * density, height * 0.72f, paint)
            }
        }
    }

    /** The conversion row: a tap picks one, a slide scrolls the row. */
    private fun onConversionTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resultDownX = e.x
                resultLastX = e.x
                resultDragging = false
                pressedConv = convIndexAt(e.x)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!resultDragging && kotlin.math.abs(e.x - resultDownX) > touchSlop) {
                    resultDragging = true
                    pressedConv = -1
                }
                if (resultDragging) {
                    val dx = e.x - resultLastX
                    convScroll = (convScroll + if (rtl) dx else -dx).coerceIn(0f, maxConvScroll())
                    resultLastX = e.x
                    a11y.invalidateRoot()
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val i = pressedConv
                val hit = if (i >= 0 && !resultDragging && convIndexAt(e.x) == i) i else -1
                pressedConv = -1
                resultDragging = false
                invalidate()
                if (hit >= 0) {
                    onCandidateClick?.invoke(hit)
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedConv = -1
                resultDragging = false
                invalidate()
            }
        }
        return true
    }

    /** Turns the emoji search row on (with its query and results) or off (null). */
    fun setSearch(state: StripSearch?) {
        val wasOff = search == null
        search = state
        if (wasOff || state == null) resultScroll = 0f
        pressedResult = -1
        pressedTarget = TARGET_NONE
        relayoutAll()
        a11y.invalidateRoot()
        invalidate()
        if (state != null && wasOff) announceForAccessibility(state.hint)
    }

    /** Fits the status line and places the pill; the transcript keeps its end when it does not fit. */
    private fun relayoutVoice() {
        val v = voice ?: return
        if (width <= 0) return
        val pad = 16f * density
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx * 1.15f
        // the microphone keeps its place at the end of the row (it stops the dictation): the status uses the rest
        val micW = if (micShown) MIC_DP * density else 0f
        voiceLeft = pad + if (rtl) micW else 0f
        val end = width - if (rtl) 0f else micW
        var right = end - (if (micShown && !rtl) 4f * density else pad)
        if (v.closeLabel != null) {
            val cs = CLOSE_DP * density
            voiceClose.set(right - cs, (height - cs) / 2f, right, (height + cs) / 2f)
            right = voiceClose.left - 4f * density
        } else voiceClose.setEmpty()
        if (v.actionLabel != null) {
            val pw = paint.measureText(v.actionLabel) + 28f * density
            val ph = 30f * density
            pill.set(right - pw, (height - ph) / 2f, right, (height + ph) / 2f)
            right = pill.left - 10f * density
        } else pill.setEmpty()
        val avail = (right - voiceLeft).coerceAtLeast(0f)
        voiceShown = TextUtils.ellipsize(
            v.text, android.text.TextPaint(paint), avail, if (v.transcript) TextUtils.TruncateAt.START else TextUtils.TruncateAt.END,
        )
    }

    /** Where the status line starts (after the microphone on a right-to-left row). */
    private var voiceLeft = 0f

    fun setCandidates(list: List<Candidate>) {
        given = list
        candidates = if (autofillShown) emptyList() else list
        a11y.invalidateRoot()
        relayoutAll()
        invalidate()
    }

    /** The suggestions the keyboard gave last, kept while the autofill chips stand in their place (see [autofillShown]). */
    private var given: List<Candidate> = emptyList()

    /**
     * Autofill chips from the user's autofill service are shown over the suggestion slots (views of their own, drawn by that
     * service: see `ime/autofill`). While they are, the suggestions, the emoji chips and the incognito marker step aside; the
     * copied-text chip, the Undo chip, the toolbar toggle and the microphone stay where they are. [onAutofillArea] says where
     * the chips may go.
     */
    var autofillShown = false
        set(value) {
            if (field == value) return
            InputViewEvents.state { "bar: autofill chips ${if (value) "shown" else "gone"}" }
            field = value
            candidates = if (value) emptyList() else given
            pressedSlot = -1
            relayoutAll()
            a11y.invalidateRoot()
            invalidate()
        }

    /** Told after every layout whether the autofill chips have room now and, if so, between which x of this view. */
    var onAutofillArea: ((room: Boolean, left: Int, right: Int) -> Unit)? = null
    private var autofillReported = Triple(false, 0, 0)

    private fun reportAutofill() {
        val tell = onAutofillArea ?: return
        var l = slotsLeft
        var r = contentRight
        if (toggleShown) {
            if (rtl) r = minOf(r, toggleHit.left) else l = maxOf(l, toggleHit.right)
        }
        if (chipShown && !rtl) r = minOf(r, chipRect.left)
        val room = autofillShown && voice == null && search == null && !buttonsInline && width > 0 && r - l >= MIN_HIT_DP * density
        val now = if (room) Triple(true, l.toInt(), r.toInt()) else Triple(false, 0, 0)
        if (now == autofillReported) return
        autofillReported = now
        tell(now.first, now.second, now.third)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (HEIGHT_DP * density).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        relayoutAll()
        relayoutVoice()
    }

    private fun relayoutAll() {
        relayoutRow()
        relayoutText()
        relayoutSearch()
        relayoutConversion()
        reportAutofill()
    }

    /**
     * Works out what the row shows (suggestions, toolbar buttons, toggle, chips, microphone) and where. Everything is laid out
     * for a left-to-right row and mirrored at the end for a right-to-left one ([rtl]). The microphone ([micShown]) takes a fixed
     * place at the end and everything else is laid out in the room before it, as it always was without it. The three
     * suggestion slots keep the width they always had: the toggle sits over the near end of the first slot (the last one in a
     * right-to-left row) and only that slot's text and tap area give way to it; the copied-text chip ([setClip]) does take its
     * room from the slots. Every tap area is as tall as the row and at least [MIN_HIT_DP] wide, whatever is drawn.
     */
    private fun relayoutRow() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val hasToolbar = toolbarItems.isNotEmpty()
        val hasCandidates = candidates.isNotEmpty() || autofillShown
        buttonsInline = hasToolbar && (!hasCandidates || toolbarOpen)
        toggleShown = hasToolbar && hasCandidates
        toggleIsClose = toggleShown && toolbarOpen
        chipShown = undoLabel != null
        clipShown = clipLabel != null
        val pad = 6f * density
        val btn = 36f * density
        // the microphone, at the very end; [endX] is where the rest of the row ends
        val micW = if (micShown) MIC_DP * density else 0f
        val endX = w - micW
        if (micShown) {
            micRect.set(endX + (micW - btn) / 2f, (h - btn) / 2f, endX + (micW + btn) / 2f, (h + btn) / 2f)
            setHit(micHit, micRect, w, h)
        } else {
            micRect.setEmpty()
            micHit.setEmpty()
        }
        toggleRect.set(pad, (h - btn) / 2f, pad + btn, (h + btn) / 2f)
        setHit(toggleHit, toggleRect, endX, h)
        // the chip
        var right = endX - pad
        if (chipShown) {
            paint.typeface = boldFace
            paint.textSize = smallPx
            val cw = paint.measureText(undoLabel) + 28f * density
            val ch = 30f * density
            chipRect.set(endX - pad - cw, (h - ch) / 2f, endX - pad, (h + ch) / 2f)
            setHit(chipHit, chipRect, endX, h)
            right = chipRect.left - pad
        } else {
            chipRect.setEmpty()
            chipHit.setEmpty()
        }
        // the emoji chips: not over the Undo chip, and not while the toolbar is open over the suggestions
        val room = if (w >= WIDE_DP * density) MAX_EMOJI else 1
        emojiVisible = if (chipShown || autofillShown || (hasToolbar && hasCandidates && toolbarOpen)) 0 else minOf(emojiGlyphs.size, room)
        var areaRight = endX
        if (emojiVisible > 0) {
            val cw = 40f * density
            val chh = 32f * density
            var x = endX - pad
            for (i in emojiVisible - 1 downTo 0) {
                emojiRects[i].set(x - cw, (h - chh) / 2f, x, (h + chh) / 2f)
                setHit(emojiHit[i], emojiRects[i], endX, h)
                x -= cw + pad
            }
            areaRight = x + pad / 2f
            for (i in emojiVisible until MAX_EMOJI) {
                emojiRects[i].setEmpty()
                emojiHit[i].setEmpty()
            }
        } else for (i in 0 until MAX_EMOJI) {
            emojiRects[i].setEmpty()
            emojiHit[i].setEmpty()
        }
        if (!chipShown) right = if (emojiVisible > 0) areaRight - pad else right
        // the copied-text chip: at the start, after the toggle; at most about two fifths of the row
        val startX = if (toggleShown) toggleHit.right else 0f
        if (clipShown) {
            paint.typeface = Typeface.DEFAULT
            paint.textSize = smallPx
            val icon = 18f * density
            val ch = 32f * density
            val frame = 12f * density + icon + 6f * density + 14f * density
            val maxW = ((right - startX) * 0.42f).coerceAtLeast(MIN_HIT_DP * density)
            // beside autofill chips, only the clipboard icon (a tap still pastes), to leave them room
            clipShownText = if (autofillShown) "" else TextUtils.ellipsize(clipLabel, clipTextPaint.also { it.set(paint) }, (maxW - frame).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
            val cw = if (clipShownText.isEmpty()) 12f * density * 2f + icon else frame + paint.measureText(clipShownText)
            clipRect.set(startX + pad, (h - ch) / 2f, startX + pad + cw, (h + ch) / 2f)
            setHit(clipHit, clipRect, endX, h)
        } else {
            clipShownText = ""
            clipRect.setEmpty()
            clipHit.setEmpty()
        }
        val startReserve = if (clipShown) clipHit.right else 0f
        // the pills
        val n = toolbarItems.size
        if (pillRects.size != n) {
            pillRects = Array(n) { RectF() }
            pillHit = Array(n) { RectF() }
            pillWidths = FloatArray(n)
        }
        var pillsEnd = 0f
        if (buttonsInline) {
            var x = maxOf(if (toggleShown) toggleHit.right else pad, if (clipShown) clipRect.right + pad else 0f)
            val ph = 32f * density
            val top = (h - ph) / 2f
            paint.typeface = Typeface.DEFAULT
            paint.textSize = smallPx * 1.05f
            val icon = 18f * density
            var full = 0f
            for (i in 0 until n) {
                pillWidths[i] = 14f * density + icon + 6f * density + paint.measureText(toolbarItems[i].label) + 14f * density
                full += pillWidths[i] + pad
            }
            pillTextVisible = x + full <= right
            // icons only, as they always were; only when even those would run past the end (every button chosen, on a narrow
            // screen) do they share the row: n icons and the n - 1 gaps between them fill it
            val iconPill = ph + 8f * density
            val shared = if (n > 0) (right - x + pad) / n - pad else iconPill
            val squeezed = !pillTextVisible && shared < iconPill
            val compact = if (squeezed) shared.coerceAtLeast(ph * 0.75f) else iconPill
            for (i in 0 until n) {
                val pw = if (pillTextVisible) pillWidths[i] else compact
                pillRects[i].set(x, top, x + pw, top + ph)
                setHit(pillHit[i], pillRects[i], endX, h, pad / 2f)
                x += pw + pad
            }
            // squeezed pills are narrower than a tap area: neighbours share the gap between them at its middle
            if (squeezed) {
                for (i in 0 until n - 1) {
                    if (pillHit[i].right > pillHit[i + 1].left) {
                        val mid = (pillRects[i].right + pillRects[i + 1].left) / 2f
                        pillHit[i].right = mid
                        pillHit[i + 1].left = mid
                    }
                }
            }
            pillsEnd = x
        } else {
            for (r in pillRects) r.setEmpty()
            for (r in pillHit) r.setEmpty()
        }
        // what is reserved at the end of the row beside the slots: the emoji chips, or on a right-to-left row the Undo chip
        val side = when {
            emojiVisible > 0 -> endX - areaRight
            chipShown && rtl -> endX - chipRect.left + pad
            else -> 0f
        }
        // the free space of the row beside the pills (where the incognito marker goes)
        freeFrom = maxOf(pillsEnd, startReserve)
        freeTo = if (chipShown) chipRect.left else areaRight
        if (rtl) {
            flip(toggleRect, w); flip(toggleHit, w); flip(chipRect, w); flip(chipHit, w)
            flip(micRect, w); flip(micHit, w); flip(clipRect, w); flip(clipHit, w)
            for (i in 0 until MAX_EMOJI) { flip(emojiRects[i], w); flip(emojiHit[i], w) }
            for (i in 0 until n) { flip(pillRects[i], w); flip(pillHit[i], w) }
            val from = freeFrom
            freeFrom = w - freeTo
            freeTo = if (buttonsInline || clipShown) w - from else w
        }
        // the slots: as wide as ever; a chip beside them (emoji, or Undo on a right-to-left row) narrows them together, and so
        // do the microphone and the copied-text chip
        slotsLeft = if (rtl) (w - endX) + side else startReserve
        contentRight = if (rtl) w - startReserve else areaRight
        slotCount = if (clipShown && (contentRight - slotsLeft) / SLOTS < MIN_SLOT_DP * density) SLOTS - 1 else SLOTS
        // learned email addresses, phone numbers and addresses are long: one or two of them share the row between them
        if (hasCandidates && candidates.all { it.kind == CandidateKind.PERSONAL }) slotCount = minOf(slotCount, candidates.size)
        slotW = ((contentRight - slotsLeft) / slotCount).coerceAtLeast(0f)
        // on a left-to-right row the Undo chip takes the place of the last slot; on a right-to-left one the slots give it its room
        visibleSlots = if (chipShown && hasCandidates && !buttonsInline && !rtl) slotCount - 1 else slotCount
        toggleSlot = if (toggleShown && !buttonsInline && !clipShown) (if (rtl) slotCount - 1 else 0) else -1
        for (i in 0 until SLOTS) {
            var l = slotsLeft + i * slotW
            var r = l + slotW
            if (i == toggleSlot) {
                if (rtl) r = minOf(r, toggleHit.left) else l = maxOf(l, toggleHit.right)
            }
            slotTextLeft[i] = l
            slotTextRight[i] = maxOf(l, r)
        }
    }

    private fun setHit(hit: RectF, drawn: RectF, w: Float, h: Float, spread: Float = 0f) {
        val half = MIN_HIT_DP * density / 2f
        val cx = drawn.centerX()
        hit.set(maxOf(0f, minOf(drawn.left - spread, cx - half)), 0f, minOf(w, maxOf(drawn.right + spread, cx + half)), h)
    }

    private fun flip(r: RectF, w: Float) {
        if (r.isEmpty) return
        val l = w - r.right
        r.right = w - r.left
        r.left = l
    }

    /** The row is laid out right to left (mirrors the toggle, the pills and the chips). */
    var rtl = false
        set(value) {
            if (field != value) {
                field = value
                pressedTarget = TARGET_NONE
                relayoutAll()
                a11y.invalidateRoot()
                invalidate()
            }
        }

    private var freeFrom = 0f
    private var freeTo = 0f
    private var toggleSlot = -1
    private val slotTextLeft = FloatArray(SLOTS)
    private val slotTextRight = FloatArray(SLOTS)
    private val toggleHit = RectF()
    private val chipHit = RectF()
    private val emojiHit = Array(MAX_EMOJI) { RectF() }
    private var pillHit = Array(0) { RectF() }
    private var pillWidths = FloatArray(0)

    /** Ellipsizes each candidate to its slot once, so drawing allocates nothing. */
    private fun relayoutText() {
        paint.textSize = textPx
        for (i in 0 until SLOTS) {
            val c = candidates.getOrNull(i)
            val avail = slotTextRight[i] - slotTextLeft[i] - 16f * density
            shown[i] = if (c == null || avail <= 0f || i >= visibleSlots) null else {
                paint.typeface = if (c.autoCorrect) boldFace else Typeface.DEFAULT
                // a text shortcut's text may have line breaks: on the bar it is one line
                val text = if (c.kind == CandidateKind.SHORTCUT) c.text.replace('\n', ' ') else c.text
                TextUtils.ellipsize(text, android.text.TextPaint(paint), avail, TextUtils.TruncateAt.END).toString()
            }
        }
    }

    private fun relayoutSearch() {
        val s = search ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val pad = 6f * density
        val btn = 36f * density
        searchBackRect.set(pad, (h - btn) / 2f, pad + btn, (h + btn) / 2f)
        val queryW = (w * 0.34f).coerceIn(96f * density, 240f * density)
        searchQueryRect.set(searchBackRect.right + pad, 4f * density, searchBackRect.right + pad + queryW, h - 4f * density)
        resultsLeft = searchQueryRect.right + pad
        paint.typeface = Typeface.DEFAULT
        paint.textSize = textPx
        val text = s.query.ifEmpty { s.hint }
        queryShown = TextUtils.ellipsize(text, android.text.TextPaint(paint), searchQueryRect.width() - 20f * density, if (s.query.isEmpty()) TextUtils.TruncateAt.END else TextUtils.TruncateAt.START)
        resultScroll = resultScroll.coerceIn(0f, maxResultScroll())
    }

    private fun maxResultScroll(): Float {
        val s = search ?: return 0f
        return (s.results.size * RESULT_DP * density - (width - resultsLeft)).coerceAtLeast(0f)
    }

    private fun resultIndexAt(x: Float): Int {
        if (x < resultsLeft) return -1
        return ((x - resultsLeft + resultScroll) / (RESULT_DP * density)).toInt()
    }

    override fun onDraw(canvas: Canvas) {
        // the row's own bounds only (the column it is in does not clip its children, see the keyboard view)
        paint.color = theme.stripBackground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        if (voice != null) {
            drawVoice(canvas)
            if (micShown) drawMicButton(canvas)
            return
        }
        if (search != null) {
            drawSearch(canvas)
            return
        }
        if (conversion != null) {
            drawConversion(canvas)
            return
        }
        paint.textSize = textPx
        val any = candidates.isNotEmpty()
        if (buttonsInline) {
            drawToolbar(canvas)
        } else if (any) {
            drawCandidates(canvas)
        }
        if (toggleShown) drawToggle(canvas)
        if (!any && !buttonsInline && incognito && !autofillShown) drawIncognito(canvas, slotsLeft, contentRight, true)
        if (!any && buttonsInline && incognito) drawIncognito(canvas, freeFrom, freeTo, false)
        if (chipShown) drawChip(canvas)
        if (emojiVisible > 0) drawEmojiChips(canvas)
        if (clipShown) drawClip(canvas)
        if (micShown) drawMicButton(canvas)
    }

    /** The microphone: a plain outline at rest, filled with the accent while a dictation is under way. */
    private fun drawMicButton(canvas: Canvas) {
        val pressed = pressedTarget == TARGET_MIC || voiceMicPressed
        val r = micRect.height() / 2f
        if (micActive && stopButton) {
            drawStopButton(canvas, pressed, r)
            return
        }
        if (micActive) {
            paint.color = if (pressed) theme.accentKeyFillPressed else theme.accentKeyFill
            canvas.drawRoundRect(micRect, r, r, paint)
        } else if (pressed) {
            paint.color = theme.specialKeyFillPressed
            canvas.drawRoundRect(micRect, r, r, paint)
        }
        val d = if (micActive) micIconActive else micIcon
        val half = 11f * density
        d.setBounds((micRect.centerX() - half).toInt(), (micRect.centerY() - half).toInt(), (micRect.centerX() + half).toInt(), (micRect.centerY() + half).toInt())
        d.draw(canvas)
    }

    /** The mic key's animations may run: the system allows animations and the lighter keyboard is off. */
    private fun animationsAllowed() = !lightMode && ValueAnimator.areAnimatorsEnabled()

    /**
     * [stopButton] while a dictation runs. Starting and recording: the accent circle with a stop square, a soft disc behind the
     * square and a thin ring around the button that both grow with the voice level (drawn at rest when animations are off).
     * Turning speech into text: a turning arc (a still ring and a small microphone when animations are off), a tap cancels.
     */
    private fun drawStopButton(canvas: Canvas, pressed: Boolean, r: Float) {
        val cx = micRect.centerX()
        val cy = micRect.centerY()
        val animated = animationsAllowed()
        val level = if (animated) micLevelShown.coerceIn(0f, 1f) else 0f
        if (micPhase == DictationPhase.LISTENING && level > 0f) {
            // the ring around the button, in the room the tap area leaves (a 48 dp square at most)
            val room = minOf(micHit.width(), micHit.height()) / 2f - density
            if (room > r) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f * density
                paint.color = withAlpha(theme.accentKeyFill, 0.25f + 0.55f * level)
                canvas.drawCircle(cx, cy, r + (room - r) * (0.35f + 0.65f * level) - density, paint)
                paint.style = Paint.Style.FILL
                paint.strokeWidth = 0f
            }
        }
        paint.color = if (pressed) theme.accentKeyFillPressed else theme.accentKeyFill
        canvas.drawCircle(cx, cy, r, paint)
        val ink = theme.accentKeyText
        if (micPhase == DictationPhase.WORKING) {
            val ringR = r * 0.55f
            micArc.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = maxOf(2f * density, r * 0.12f)
            paint.color = withAlpha(ink, 0.3f)
            canvas.drawArc(micArc, 0f, 360f, false, paint)
            if (animated) {
                val start = (SystemClock.uptimeMillis() % SPIN_PERIOD_MS) * 360f / SPIN_PERIOD_MS
                paint.color = ink
                canvas.drawArc(micArc, start, 110f, false, paint)
            }
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 0f
            paint.strokeCap = Paint.Cap.BUTT
            if (!animated) {
                val half = r * 0.32f
                micIconActive.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
                micIconActive.draw(canvas)
            }
            return
        }
        val glyph = r * STOP_HALF
        if (micPhase == DictationPhase.LISTENING) {
            paint.color = withAlpha(ink, 0.22f)
            canvas.drawCircle(cx, cy, glyph * 1.45f + (r * 0.94f - glyph * 1.45f) * level, paint)
        }
        paint.color = ink
        canvas.drawRoundRect(cx - glyph, cy - glyph, cx + glyph, cy + glyph, glyph * 0.3f, glyph * 0.3f, paint)
    }

    private fun withAlpha(color: Int, a: Float): Int = ((a.coerceIn(0f, 1f) * android.graphics.Color.alpha(color)).toInt() shl 24) or (color and 0xFFFFFF)

    /** Starts the stop button's animation if it needs one and is not running yet. */
    private fun startMicAnimation() {
        if (micAnimating || !micNeedsFrames()) return
        micAnimating = true
        lastMicFrameMs = SystemClock.uptimeMillis()
        postOnAnimation(micFrame)
    }

    /** Only with [stopButton], while recording or turning speech into text, on screen, and when animations are allowed. */
    private fun micNeedsFrames(): Boolean =
        stopButton && micActive && micShown && (micPhase == DictationPhase.LISTENING || micPhase == DictationPhase.WORKING) &&
            animationsAllowed() && isAttachedToWindow && isShown && windowVisibility == VISIBLE

    /** One frame of the stop button: eases the ring towards the latest level. False once nothing needs to move. */
    private fun stepMic(): Boolean {
        if (!micNeedsFrames()) return false
        val now = SystemClock.uptimeMillis()
        if (micPhase == DictationPhase.LISTENING) {
            // the same easing as the mic key's halo: towards the latest level, which fades between the engine's reports
            val dt = (now - lastMicFrameMs).coerceIn(1L, 100L)
            micLevelShown += (micLevelTarget - micLevelShown) * (dt / 90f).coerceAtMost(1f)
            micLevelTarget *= (1f - dt / 400f).coerceAtLeast(0f)
            if (micLevelTarget < MIC_REST && micLevelShown < MIC_REST) {
                // the ring is at rest (silence): one last frame without it, then no more until the voice moves it ([setMicLevel])
                micLevelTarget = 0f
                micLevelShown = 0f
                lastMicFrameMs = now
                invalidate()
                micFrames++
                return false
            }
        }
        lastMicFrameMs = now
        invalidate()
        micFrames++
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startMicAnimation()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startMicAnimation()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startMicAnimation()
    }

    /** The copied-text chip: a quiet pill with a clipboard and the start of the text. */
    private fun drawClip(canvas: Canvas) {
        val r = clipRect
        paint.color = if (pressedTarget == TARGET_CLIP) theme.specialKeyFillPressed else theme.specialKeyFill
        canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint)
        val icon = 18f * density
        val iconLeft = r.left + 12f * density
        clipIcon.setBounds(iconLeft.toInt(), (r.centerY() - icon / 2f).toInt(), (iconLeft + icon).toInt(), (r.centerY() + icon / 2f).toInt())
        clipIcon.draw(canvas)
        if (clipShownText.isEmpty()) return
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx
        paint.color = theme.stripText
        paint.textAlign = Paint.Align.LEFT
        paint.getFontMetrics(fm)
        canvas.drawText(clipShownText, iconLeft + icon + 6f * density, r.centerY() - (fm.ascent + fm.descent) / 2f, paint)
        paint.textAlign = Paint.Align.CENTER
    }

    private fun drawCandidates(canvas: Canvas) {
        for (i in 0 until visibleSlots) {
            val text = shown[i] ?: continue
            val c = candidates[i]
            val left = slotsLeft + i * slotW
            val textLeft = slotTextLeft[i]
            val textRight = slotTextRight[i]
            if (i == pressedSlot) {
                paint.color = theme.specialKeyFill
                canvas.drawRoundRect(textLeft + 4f * density, 4f * density, textRight - 4f * density, height - 4f * density, 12f * density, 12f * density, paint)
            }
            paint.typeface = if (c.autoCorrect) boldFace else Typeface.DEFAULT
            paint.color = if (c.autoCorrect) theme.stripAccentText else theme.stripText
            paint.textSize = textPx
            paint.getFontMetrics(fm)
            canvas.drawText(text, (textLeft + textRight) * 0.5f, height * 0.5f - (fm.ascent + fm.descent) * 0.5f, paint)
            if (i > 0) {
                paint.color = theme.stripDivider
                canvas.drawRect(left - 0.5f * density, height * 0.28f, left + 0.5f * density, height * 0.72f, paint)
            }
        }
    }

    private fun drawToggle(canvas: Canvas) {
        val pressed = pressedTarget == TARGET_TOGGLE
        paint.color = if (pressed) theme.specialKeyFillPressed else if (toggleIsClose) theme.specialKeyFill else theme.stripDivider
        canvas.drawRoundRect(toggleRect, 12f * density, 12f * density, paint)
        val d = if (toggleIsClose) closeIcon else toggleIcon
        val half = 9f * density
        d.setBounds((toggleRect.centerX() - half).toInt(), (toggleRect.centerY() - half).toInt(), (toggleRect.centerX() + half).toInt(), (toggleRect.centerY() + half).toInt())
        d.draw(canvas)
    }

    private fun drawToolbar(canvas: Canvas) {
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx * 1.05f
        val icon = 18f * density
        for (i in toolbarItems.indices) {
            val r = pillRects[i]
            val item = toolbarItems[i]
            val on = item.checked == true
            val down = pressedTarget == TARGET_PILL + i && item.enabled
            paint.color = when {
                on -> if (down) theme.accentKeyFillPressed else theme.accentKeyFill
                down -> theme.specialKeyFillPressed
                else -> theme.specialKeyFill
            }
            canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint)
            val ink = if (on) theme.accentKeyText else theme.specialKeyText
            val alpha = if (item.enabled) 255 else DISABLED_ALPHA
            val d = toolbarIcons[i]
            d.setTint(ink)
            d.alpha = alpha
            val iconCx = if (pillTextVisible) r.left + 14f * density + icon / 2f else r.centerX()
            d.setBounds((iconCx - icon / 2f).toInt(), (r.centerY() - icon / 2f).toInt(), (iconCx + icon / 2f).toInt(), (r.centerY() + icon / 2f).toInt())
            d.draw(canvas)
            if (pillTextVisible) {
                paint.color = ink
                paint.alpha = alpha
                paint.textAlign = Paint.Align.LEFT
                paint.getFontMetrics(fm)
                canvas.drawText(toolbarItems[i].label, r.left + 14f * density + icon + 6f * density, r.centerY() - (fm.ascent + fm.descent) / 2f, paint)
                paint.textAlign = Paint.Align.CENTER
                paint.alpha = 255
            }
        }
    }

    private fun drawEmojiChips(canvas: Canvas) {
        emojiPaint.textSize = 20f * density
        emojiPaint.getFontMetrics(fm)
        for (i in 0 until emojiVisible) {
            val r = emojiRects[i]
            paint.color = if (pressedTarget == TARGET_EMOJI + i) theme.specialKeyFillPressed else theme.stripDivider
            canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint)
            canvas.drawText(emojiGlyphs[i], r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, emojiPaint)
        }
    }

    private fun drawChip(canvas: Canvas) {
        val label = undoLabel ?: return
        paint.color = if (pressedTarget == TARGET_CHIP) theme.accentKeyFillPressed else theme.accentKeyFill
        canvas.drawRoundRect(chipRect, chipRect.height() / 2f, chipRect.height() / 2f, paint)
        paint.typeface = boldFace
        paint.textSize = smallPx
        paint.color = theme.accentKeyText
        paint.getFontMetrics(fm)
        canvas.drawText(label, chipRect.centerX(), chipRect.centerY() - (fm.ascent + fm.descent) / 2f, paint)
    }

    private fun drawSearch(canvas: Canvas) {
        val s = search ?: return
        // the way back
        paint.color = if (pressedTarget == TARGET_SEARCH_BACK) theme.specialKeyFillPressed else theme.specialKeyFill
        canvas.drawRoundRect(searchBackRect, 12f * density, 12f * density, paint)
        val half = 9f * density
        closeIcon.setBounds((searchBackRect.centerX() - half).toInt(), (searchBackRect.centerY() - half).toInt(), (searchBackRect.centerX() + half).toInt(), (searchBackRect.centerY() + half).toInt())
        closeIcon.draw(canvas)
        // the query, in a field-like pill
        paint.color = theme.keyFill
        canvas.drawRoundRect(searchQueryRect, searchQueryRect.height() / 2f, searchQueryRect.height() / 2f, paint)
        paint.typeface = Typeface.DEFAULT
        paint.textSize = textPx
        paint.textAlign = Paint.Align.LEFT
        paint.getFontMetrics(fm)
        val base = searchQueryRect.centerY() - (fm.ascent + fm.descent) / 2f
        val left = searchQueryRect.left + 14f * density
        paint.color = if (s.query.isEmpty()) fieldHint else theme.keyText
        canvas.drawText(queryShown, 0, queryShown.length, left, base, paint)
        if (s.query.isNotEmpty()) {
            val cx = left + paint.measureText(queryShown, 0, queryShown.length) + 1f * density
            paint.color = theme.stripAccentText
            canvas.drawRect(cx, searchQueryRect.centerY() - textPx * 0.6f, cx + 1.5f * density, searchQueryRect.centerY() + textPx * 0.6f, paint)
        }
        paint.textAlign = Paint.Align.CENTER
        // the results
        val cell = RESULT_DP * density
        val save = canvas.save()
        canvas.clipRect(resultsLeft, 0f, width.toFloat(), height.toFloat())
        if (s.results.isEmpty()) {
            if (s.query.isNotEmpty()) {
                paint.color = stripHint
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText(s.empty, resultsLeft + 6f * density, base, paint)
                paint.textAlign = Paint.Align.CENTER
            }
        } else {
            emojiPaint.textSize = cell * 0.56f
            emojiPaint.getFontMetrics(fm)
            val eBase = height / 2f - (fm.ascent + fm.descent) / 2f
            val from = (resultScroll / cell).toInt().coerceAtLeast(0)
            val to = minOf(s.results.size - 1, ((resultScroll + width - resultsLeft) / cell).toInt())
            for (i in from..to) {
                val x = resultsLeft + i * cell - resultScroll
                if (i == pressedResult) {
                    paint.color = theme.specialKeyFill
                    canvas.drawRoundRect(x + 2f * density, 4f * density, x + cell - 2f * density, height - 4f * density, 10f * density, 10f * density, paint)
                }
                val sticker = s.stickers?.getOrNull(i)
                if (sticker != null) {
                    val half = cell * 0.4f
                    stickerImage?.invoke(sticker)?.let {
                        stickerDst.set(x + cell / 2f - half, height / 2f - half, x + cell / 2f + half, height / 2f + half)
                        canvas.drawBitmap(it, null, stickerDst, bitmapPaint)
                    }
                } else {
                    canvas.drawText(s.results[i], x + cell / 2f, eBase, emojiPaint)
                }
            }
        }
        canvas.restoreToCount(save)
    }

    private fun drawVoice(canvas: Canvas) {
        val v = voice ?: return
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx * 1.15f
        paint.textAlign = Paint.Align.LEFT
        paint.getFontMetrics(fm)
        val baseline = height * 0.5f - (fm.ascent + fm.descent) * 0.5f
        paint.color = if (v.transcript) theme.stripText else theme.stripAccentText
        canvas.drawText(voiceShown, 0, voiceShown.length, voiceLeft, baseline, paint)
        if (v.actionLabel != null && !pill.isEmpty) {
            paint.color = if (voicePillPressed) theme.accentKeyFillPressed else theme.accentKeyFill
            canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, paint)
            paint.color = theme.accentKeyText
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(v.actionLabel, pill.centerX(), baseline, paint)
        }
        if (v.closeLabel != null && !voiceClose.isEmpty) {
            if (voiceClosePressed) {
                paint.color = theme.specialKeyFill
                canvas.drawCircle(voiceClose.centerX(), voiceClose.centerY(), voiceClose.width() / 2f, paint)
            }
            val half = (9f * density).toInt()
            closeIcon.setBounds(voiceClose.centerX().toInt() - half, voiceClose.centerY().toInt() - half, voiceClose.centerX().toInt() + half, voiceClose.centerY().toInt() + half)
            closeIcon.draw(canvas)
        }
        paint.textAlign = Paint.Align.CENTER
    }

    /** The incognito marker in the free space between [from] and [to]: centred, or at the right end; the words are left out when they do not fit. */
    private fun drawIncognito(canvas: Canvas, from: Float, to: Float, centred: Boolean) {
        val half = (9f * density).toInt()
        val cy = height / 2
        paint.typeface = Typeface.DEFAULT
        paint.textSize = smallPx
        paint.color = stripHint
        val textW = paint.measureText(incognitoLabel)
        val withText = half * 2 + 6f * density + textW
        val free = to - from - 12f * density
        val showText = withText <= free
        val total = if (showText) withText else half * 2f
        if (free < total) return
        val left = if (centred) from + (to - from) / 2f - total / 2f else if (rtl) from + 8f * density else to - 8f * density - total
        incognitoIcon.setBounds(left.toInt(), cy - half, left.toInt() + half * 2, cy + half)
        incognitoIcon.draw(canvas)
        if (!showText) return
        paint.textAlign = Paint.Align.LEFT
        paint.getFontMetrics(fm)
        canvas.drawText(incognitoLabel, left + half * 2 + 6f * density, cy - (fm.ascent + fm.descent) * 0.5f, paint)
        paint.textAlign = Paint.Align.CENTER
    }

    // ---- touch ----

    /** What is under ([x], [y]) in the normal row: a toggle, a toolbar pill, the chip, a suggestion slot, or nothing. */
    private fun targetAt(x: Float, y: Float): Int {
        if (micShown && micHit.contains(x, y)) return TARGET_MIC
        if (chipShown && chipHit.contains(x, y)) return TARGET_CHIP
        if (clipShown && clipHit.contains(x, y)) return TARGET_CLIP
        for (i in 0 until emojiVisible) if (emojiHit[i].contains(x, y)) return TARGET_EMOJI + i
        if (toggleShown && toggleHit.contains(x, y)) return TARGET_TOGGLE
        if (buttonsInline) {
            for (i in toolbarItems.indices) if (pillHit[i].contains(x, y)) return TARGET_PILL + i
            return TARGET_NONE
        }
        if (candidates.isEmpty() || x < slotsLeft || x >= contentRight || slotW <= 0f) return TARGET_NONE
        val slot = ((x - slotsLeft) / slotW).toInt().coerceIn(0, visibleSlots - 1)
        return if (candidates.getOrNull(slot) != null) TARGET_SLOT + slot else TARGET_NONE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (voice != null) return onVoiceTouch(e)
        if (search != null) return onSearchTouch(e)
        if (conversion != null) return onConversionTouch(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longPressed = false
                pressedTarget = targetAt(e.x, e.y)
                pressedSlot = if (pressedTarget in TARGET_SLOT until TARGET_SLOT + SLOTS) pressedTarget - TARGET_SLOT else -1
                removeCallbacks(longPress)
                removeCallbacks(clipLongPress)
                if (pressedSlot >= 0 && onCandidateLongClick != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                if (pressedTarget == TARGET_CLIP && onClipDismiss != null) postDelayed(clipLongPress, ViewConfiguration.getLongPressTimeout().toLong())
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressed) return true
                val t = targetAt(e.x, e.y)
                if (t != pressedTarget) {
                    // a finger that slides from one suggestion to the next moves the press with it; a button is left, not slid onto
                    val slotToSlot = pressedSlot >= 0 && t in TARGET_SLOT until TARGET_SLOT + SLOTS
                    pressedTarget = if (slotToSlot || t == TARGET_NONE) t else TARGET_NONE
                    pressedSlot = if (slotToSlot) t - TARGET_SLOT else -1
                    removeCallbacks(longPress)
                    removeCallbacks(clipLongPress)
                    if (slotToSlot && onCandidateLongClick != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                removeCallbacks(clipLongPress)
                val hit = pressedTarget
                val slot = pressedSlot
                val wasLong = longPressed
                pressedTarget = TARGET_NONE
                pressedSlot = -1
                invalidate()
                if (!wasLong && hit != TARGET_NONE && hit == targetAt(e.x, e.y)) {
                    when {
                        hit == TARGET_TOGGLE -> onToolbarToggle?.invoke()
                        hit == TARGET_CHIP -> onUndoChip?.invoke()
                        hit == TARGET_MIC -> onMic?.invoke()
                        hit == TARGET_CLIP -> onClipChip?.invoke()
                        hit in TARGET_EMOJI until TARGET_EMOJI + MAX_EMOJI -> onEmojiSuggestion?.invoke(hit - TARGET_EMOJI)
                        hit >= TARGET_PILL -> toolbarItems.getOrNull(hit - TARGET_PILL)?.takeIf { it.enabled }?.let { onToolbarItem?.invoke(it.id) }
                        slot >= 0 -> onCandidateClick?.invoke(slot)
                    }
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                removeCallbacks(clipLongPress)
                pressedTarget = TARGET_NONE
                pressedSlot = -1
                invalidate()
            }
        }
        return true
    }

    /** In search mode: the way back, and a row of results that scrolls sideways. */
    private fun onSearchTouch(e: MotionEvent): Boolean {
        val s = search ?: return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resultDownX = e.x
                resultLastX = e.x
                resultDragging = false
                pressedResult = -1
                pressedTarget = TARGET_NONE
                if (searchBackRect.contains(e.x, e.y)) pressedTarget = TARGET_SEARCH_BACK
                else if (e.x >= resultsLeft) pressedResult = resultIndexAt(e.x).takeIf { it in s.results.indices } ?: -1
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressedTarget == TARGET_SEARCH_BACK) return true
                if (!resultDragging && kotlin.math.abs(e.x - resultDownX) > touchSlop) {
                    resultDragging = true
                    pressedResult = -1
                }
                if (resultDragging) {
                    resultScroll = (resultScroll - (e.x - resultLastX)).coerceIn(0f, maxResultScroll())
                    resultLastX = e.x
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val back = pressedTarget == TARGET_SEARCH_BACK && searchBackRect.contains(e.x, e.y)
                val r = pressedResult
                val hit = if (r >= 0 && !resultDragging && resultIndexAt(e.x) == r) r else -1
                pressedTarget = TARGET_NONE
                pressedResult = -1
                resultDragging = false
                invalidate()
                if (back) {
                    onSearchBack?.invoke()
                    performClick()
                } else if (hit >= 0) {
                    onSearchResult?.invoke(hit)
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedTarget = TARGET_NONE
                pressedResult = -1
                resultDragging = false
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        removeCallbacks(clipLongPress)
        removeCallbacks(micFrame)
        micAnimating = false
        super.onDetachedFromWindow()
    }

    /** In voice mode the touch targets are the pill and the microphone (which stops the dictation). */
    private fun onVoiceTouch(e: MotionEvent): Boolean {
        val on = voice?.actionLabel != null && pill.contains(e.x, e.y)
        val onMic = micShown && micHit.contains(e.x, e.y)
        val onClose = voice?.closeLabel != null && !voiceClose.isEmpty && voiceClose.contains(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (on != voicePillPressed || onMic != voiceMicPressed || onClose != voiceClosePressed) {
                    voicePillPressed = on
                    voiceMicPressed = onMic
                    voiceClosePressed = onClose
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val hit = voicePillPressed && on
                val micHitNow = voiceMicPressed && onMic
                val closeHit = voiceClosePressed && onClose
                voicePillPressed = false
                voiceMicPressed = false
                voiceClosePressed = false
                invalidate()
                if (hit) {
                    onVoiceAction?.invoke()
                    performClick()
                } else if (closeHit) {
                    onVoiceClose?.invoke()
                    performClick()
                } else if (micHitNow) {
                    this.onMic?.invoke()
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                voicePillPressed = false
                voiceMicPressed = false
                voiceClosePressed = false
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    companion object {
        const val SLOTS = 3
        private const val HEIGHT_DP = 44f
        private const val TEXT_SP = 17f
        private const val RESULT_DP = 44f

        /** The least width (dp) of a tap area; all of them are as tall as the row. */
        private const val MIN_HIT_DP = 48f

        private const val TARGET_NONE = -1
        private const val TARGET_SEARCH_BACK = 1
        private const val TARGET_TOGGLE = 2
        private const val TARGET_CHIP = 3
        private const val TARGET_MIC = 4
        private const val TARGET_CLIP = 5

        /** The width (dp) the microphone takes at the end of the row: a 48 dp tap area. */
        private const val MIC_DP = 48f

        /** The stop button's frames (about 30 a second, as the mic key's halo) and its turning ring's period. */
        private const val MIC_FRAME_MS = 33L
        private const val SPIN_PERIOD_MS = 900L

        /** Half the stop square's side, relative to the button's radius. */
        private const val STOP_HALF = 0.3f

        /** A voice level this close to nothing is silence: the ring is at rest and the frames stop. */
        private const val MIC_REST = 0.01f

        /** Narrower slots than this (dp) beside the copied-text chip: two slots instead of three. */
        private const val MIN_SLOT_DP = 84f
        private const val TARGET_SLOT = 10
        private const val TARGET_EMOJI = 30
        private const val MAX_EMOJI = 2
        /** A strip at least this wide (dp) has room for two emoji chips. */
        private const val WIDE_DP = 520f
        private const val TARGET_PILL = 100

        /** How faint a toolbar button with nothing to do is drawn (of 255). */
        private const val DISABLED_ALPHA = 90

        // virtual view ids: 0..2 are the suggestion slots (and 0 the voice pill), as before
        private const val ID_TOGGLE = 20
        private const val ID_CHIP = 21
        private const val ID_EMOJI = 30
        private const val ID_BACK = 22
        private const val ID_MIC = 23
        private const val ID_CLIP = 24
        private const val ID_VOICE_CLOSE = 25

        /** The close button of the voice status ([VoiceStripStatus.closeLabel]): a 40 dp square. */
        private const val CLOSE_DP = 40f

        /** Custom accessibility action of the copied-text chip: dismiss it (what holding it does). */
        const val ACTION_DISMISS_CLIP = 0x4B_0020
        private const val ID_PILLS = 100
        private const val ID_RESULTS = 1000
        private const val ID_CONV = 2000

        /** Room on either side of a conversion's text. */
        private const val CONV_PAD_DP = 14f
    }
}
