package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.WritingPanelView
import io.github.namanwtf.kaon.writing.WritingClient
import io.github.namanwtf.kaon.writing.WritingDiff
import io.github.namanwtf.kaon.writing.WritingHelper
import io.github.namanwtf.kaon.writing.WritingProtocol
import io.github.namanwtf.kaon.writing.WritingProtocol.Kind
import io.github.namanwtf.kaon.writing.WritingStyle

/**
 * The keyboard's writing help panel (docs/WRITING_HELP.md): Proofread, Clearer, Friendlier, Formal and Shorter for the selection
 * or the field's text; a preview of the suggestion; Replace, which writes it as one edit that Undo takes back and that is never
 * learned ([InputLogic.replaceWithTranslation]). Nothing in the field changes unless Replace is tapped.
 *
 * It reads the field only through [InputLogic.fieldText] and sends the text to the writing service in Kaon's own `:writing`
 * process ([Requests], normally [WritingClient]), which nothing starts before the first tap on a kind of help. While a request
 * runs the panel says so calmly, with Cancel. The panel forgets the text and the suggestion when it closes or the field changes.
 */
class WritingPanel(
    private val context: Context,
    private val logic: InputLogic,
    private val host: Host,
    requests: ((WritingProtocol.Answer) -> Unit) -> Requests = { onAnswer ->
        requestsForTests?.invoke(onAnswer) ?: ClientRequests(WritingClient(context, onAnswer))
    },
) {
    interface Host {
        /** The panel opened or closed (the toolbar's button shows it). */
        fun panelChanged()

        /** A suggestion was written into the field: the strip, the capitals and the toolbar follow. */
        fun textReplaced()

        /** *Show what changed* (Settings, Writing help): the suggestion marks its changes and warns of a lost detail. */
        fun showChanges(): Boolean = false

        /** *Try again button* (Settings, Writing help): ↻ beside Replace asks for another version. */
        fun tryAgain(): Boolean = false

        /** *Check suggestions* (Settings, Writing help): false asks for the prompt and the cleaning as they first came. */
        fun checkSuggestions(): Boolean = true

        /**
         * Writing help is not on the phone yet (*Show it before the download*): what the panel says instead of the kinds of
         * help, with its size; null once it is there.
         */
        fun downloadOffer(): String? = null

        /** The offer's button: Settings, Writing help, with the download's confirmation (the download is the settings'). */
        fun openDownload() {}

        /** The kinds of help offered: those of the model on the phone (Proofread alone with the small one). */
        fun styles(): Set<WritingStyle> = WritingStyle.entries.toSet()
    }

    /** Where the text goes: the service, or a test's stand-in. */
    interface Requests {
        fun rewrite(text: String, style: WritingStyle): Int

        /** Another version ([variant] 1, 2, …) of the suggestion for [text] (Try again). */
        fun rewrite(text: String, style: WritingStyle, variant: Int): Int = rewrite(text, style)

        /** As [rewrite], with *Check suggestions* off ([WritingHelper.rewrite]'s `checked` false). */
        fun rewritePlain(text: String, style: WritingStyle, variant: Int): Int = rewrite(text, style, variant)
        fun cancel()
        fun release()
    }

    private class ClientRequests(private val client: WritingClient) : Requests {
        override fun rewrite(text: String, style: WritingStyle) = client.rewrite(text, style)
        override fun rewrite(text: String, style: WritingStyle, variant: Int) = client.rewrite(text, style, variant)
        override fun rewritePlain(text: String, style: WritingStyle, variant: Int) = client.rewrite(text, style, variant, plain = true)
        override fun cancel() = client.cancel()
        override fun release() = client.release()
    }

    private val requests: Requests by lazy { requests(::onAnswer) }
    private var requestsMade = false

    var view: WritingPanelView? = null
        private set

    var open = false
        private set

    private var style: WritingStyle? = null
    private var working = false
    private var result: String? = null
    private var message: String? = null
    private var source: InputLogic.FieldText? = null
    private var waitingFor = -1

    /** The version of the suggestion asked last for this text and kind (0: the first; Try again counts up). */
    private var variant = 0

    /** What the shown suggestion changed, and the details of the text it lost (Show what changed); found once per answer. */
    private var marks: List<IntRange> = emptyList()
    private var warning: String? = null

    /** The field's text when the last answer was "No suggestion this time": Try again may ask for another version of it. */
    private var nothingFor: String? = null

    fun attach(v: WritingPanelView) {
        view = v
        v.listener = Listener()
        render()
    }

    fun detach() {
        view?.listener = null
        view = null
    }

    /** Opens the panel, or closes it when it is open. Opening asks nothing of the service: only a tap on a kind of help does. */
    fun toggle() {
        if (open) {
            close()
            return
        }
        open = true
        message = hint()
        render()
        host.panelChanged()
    }

    /**
     * Closes the panel and forgets its text (a new field, a field where it is not allowed, the keyboard hidden). The service is
     * let go too: the model stays open only while the panel is (the next tap opens it again, in well under a second).
     */
    fun close() {
        if (working && requestsMade) requests.cancel()
        if (open && requestsMade) requests.release()
        val was = open
        open = false
        working = false
        forget()
        style = null
        message = null
        render()
        if (was) host.panelChanged()
    }

    /** The keyboard goes away or hides: the panel closes and the service is let go now (the model is closed). */
    fun release() {
        val was = open
        close()
        // (an open panel's close let it go already)
        if (requestsMade && !was) requests.release()
    }

    /**
     * The field's text or caret changed. A suggestion for text that is no longer there is dropped (Replace would refuse it);
     * a caret moved by the panel's own Replace or by a tap that leaves the text as it was keeps it.
     */
    fun fieldChanged() {
        if (!open || working) return
        val s = source ?: return
        val now = logic.fieldText(WritingHelper.MAX_CHARS) ?: return
        if (now.text != s.text) {
            forget()
            message = hint()
            style = null
            render()
        }
    }

    private fun forget() {
        result = null
        source = null
        waitingFor = -1
        marks = emptyList()
        warning = null
        nothingFor = null
    }

    private fun run(s: WritingStyle, again: Boolean = false) {
        if (working || host.downloadOffer() != null) return
        val f = logic.fieldText(WritingHelper.MAX_CHARS) ?: return
        // Try again: the next version, for the same text and kind; anything else starts at the first
        val same = s == style && ((result != null && source?.text == f.text) || (result == null && nothingFor == f.text))
        variant = if (again && same) variant + 1 else 0
        forget()
        message = null
        style = s
        when {
            f.text.isBlank() -> message = context.getString(R.string.writing_panel_empty)
            f.text.trim().length > WritingHelper.MAX_CHARS ->
                message = context.getString(
                    if (f.selection) R.string.writing_panel_too_long_selection else R.string.writing_panel_too_long,
                    WritingHelper.MAX_CHARS,
                )
            else -> {
                source = f
                working = true
                requestsMade = true
                val t = f.text.trim()
                waitingFor = when {
                    !host.checkSuggestions() -> requests.rewritePlain(t, s, variant)
                    variant > 0 -> requests.rewrite(t, s, variant)
                    else -> requests.rewrite(t, s)
                }
            }
        }
        render()
    }

    /**
     * The text held back is Hinglish or Hindi (*Check suggestions* on): the panel says why there is no suggestion, as the small
     * models know these only a little (docs/WRITING_HELP.md, "Hinglish and Hindi"), instead of only "Try another one".
     */
    private fun hindi(): Boolean {
        if (!host.checkSuggestions()) return false
        val t = source?.text ?: return false
        return io.github.namanwtf.kaon.writing.WritingScript.isHinglish(t) || io.github.namanwtf.kaon.writing.WritingScript.devanagari(t) >= 0.5
    }

    private fun cancel() {
        if (!working) return
        working = false
        forget()
        style = null
        if (requestsMade) requests.cancel()
        message = hint()
        render()
    }

    private fun onAnswer(a: WritingProtocol.Answer) {
        if (!open || !working || a.id != waitingFor) return
        working = false
        waitingFor = -1
        message = when (a.kind) {
            Kind.DONE -> if (a.text.isBlank()) context.getString(R.string.writing_panel_nothing) else null.also { result = a.text }
            Kind.NO_CHANGE -> context.getString(R.string.writing_panel_no_change)
            Kind.NOTHING -> context.getString(if (hindi()) R.string.writing_panel_nothing_hindi else R.string.writing_panel_nothing)
            Kind.EMPTY -> context.getString(R.string.writing_panel_empty)
            Kind.TOO_LONG -> context.getString(R.string.writing_panel_too_long, WritingHelper.MAX_CHARS)
            Kind.NOT_INSTALLED -> context.getString(R.string.writing_panel_missing)
            Kind.UNSUPPORTED -> context.getString(R.string.writing_panel_unsupported)
            Kind.CANCELLED -> hint()
            Kind.FAILED, Kind.SKIPPED -> context.getString(R.string.writing_panel_failed)
        }
        if (a.kind == Kind.NOTHING || (a.kind == Kind.DONE && a.text.isBlank())) nothingFor = source?.text
        if (result == null) source = null
        val from = source?.text?.trim()
        val r = result
        if (r != null && from != null && host.showChanges()) {
            marks = WritingDiff.changes(from, r)
            warning = WritingDiff.lost(from, r).takeIf { it.isNotEmpty() }?.let { context.getString(R.string.writing_panel_check, it.joinToString(", ")) }
        }
        render()
    }

    private fun tryAgain() {
        val s = style ?: return
        if (canTryAgain()) run(s, again = true)
    }

    /** ↻ is offered: a suggestion is shown, or there was none this time, for the text still in the field ([run] checks it). */
    private fun canTryAgain(): Boolean = !working && style != null && host.tryAgain() && ((result != null && source != null) || nothingFor != null)

    private fun replace() {
        val s = source ?: return
        val r = result ?: return
        // the space around the text stays as it was (the suggestion is for the trimmed text)
        val lead = s.text.takeWhile { it.isWhitespace() }
        val trail = s.text.takeLastWhile { it.isWhitespace() }.takeIf { lead.length < s.text.length }.orEmpty()
        if (logic.replaceWithTranslation(s, lead + r + trail)) {
            forget()
            style = null
            message = context.getString(R.string.writing_panel_replaced)
            host.textReplaced()
        } else {
            forget()
            message = context.getString(R.string.writing_panel_changed)
        }
        render()
    }

    /** What the panel says before a kind is picked: with the small model, also where the other kinds are. */
    private fun hint(): String =
        context.getString(if (host.styles().size == 1) R.string.writing_panel_hint_small else R.string.writing_panel_hint)

    private fun render() {
        val v = view ?: return
        v.shown = open
        if (!open) return
        // not on the phone yet: the offer alone, no kinds of help (nothing is asked of the service)
        host.downloadOffer()?.let { offer ->
            v.show(WritingPanelView.State(null, false, offer, isMessage = true, canReplace = false, styles = emptySet(), get = context.getString(R.string.ui_writing_download)))
            return
        }
        v.show(
            WritingPanelView.State(
                selected = style,
                working = working,
                text = if (working) context.getString(R.string.writing_panel_working) else result ?: message,
                isMessage = working || result == null,
                canReplace = !working && result != null && source != null,
                marks = if (working) emptyList() else marks,
                warning = warning.takeIf { !working },
                canTryAgain = canTryAgain(),
                styles = host.styles(),
            ),
        )
    }

    private inner class Listener : WritingPanelView.Listener {
        override fun onStyle(style: WritingStyle) = run(style)
        override fun onReplace() = replace()
        override fun onTryAgain() = tryAgain()
        override fun onGet() {
            close()
            host.openDownload()
        }
        override fun onCancel() = cancel()
        override fun onClose() = close()
    }

    companion object {
        /**
         * The extra of the launcher intent the panel's Download opens the settings with (true: Settings, Writing help with its
         * confirmation); here, so that the keyboard names nothing of the settings (UpdaterBoundaryTest).
         */
        const val EXTRA_DOWNLOAD = "io.github.namanwtf.kaon.extra.WRITING_HELP"

        /** The emulator test's stand-in for the service (set before the keyboard starts); null everywhere else. */
        @Volatile
        internal var requestsForTests: (((WritingProtocol.Answer) -> Unit) -> Requests)? = null

        /**
         * Whether a field with [profile] offers writing help: the *Writing help button* switch ([button]) on, after the first
         * unlock, only in a plain text field (the fields dictation writes in: not an email, web address, number or phone field),
         * never in a password field, a field for a personal detail, nor where nothing may be learned (an incognito field, Kaon's
         * incognito switch, a field that asks for no suggestions); then the phone must be able to run the engine and have the
         * download, or, with *Show it before the download* ([beforeDownload]), only be able to run it (the panel then offers the
         * download). The last ones are asked only when everything before says yes.
         */
        fun allowedIn(
            profile: InputProfile,
            incognitoForce: Boolean,
            beforeUnlock: Boolean,
            button: Boolean,
            installed: () -> Boolean,
            beforeDownload: Boolean = false,
            supported: () -> Boolean = { false },
        ): Boolean = button && !beforeUnlock && profile.allowsDictation &&
            !TranslateBar.personalDetail(profile.inputType) &&
            InputLogic.learnsIn(profile, incognitoForce) &&
            (installed() || beforeDownload && supported())
    }
}
