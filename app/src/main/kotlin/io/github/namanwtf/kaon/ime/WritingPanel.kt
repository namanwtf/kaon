package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.WritingPanelView
import io.github.namanwtf.kaon.writing.WritingClient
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
    }

    /** Where the text goes: the service, or a test's stand-in. */
    interface Requests {
        fun rewrite(text: String, style: WritingStyle): Int
        fun cancel()
        fun release()
    }

    private class ClientRequests(private val client: WritingClient) : Requests {
        override fun rewrite(text: String, style: WritingStyle) = client.rewrite(text, style)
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
        message = context.getString(R.string.writing_panel_hint)
        render()
        host.panelChanged()
    }

    /** Closes the panel and forgets its text (a new field, a field where it is not allowed, the keyboard hidden). */
    fun close() {
        if (working && requestsMade) requests.cancel()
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
        close()
        if (requestsMade) requests.release()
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
            message = context.getString(R.string.writing_panel_hint)
            style = null
            render()
        }
    }

    private fun forget() {
        result = null
        source = null
        waitingFor = -1
    }

    private fun run(s: WritingStyle) {
        if (working) return
        val f = logic.fieldText(WritingHelper.MAX_CHARS) ?: return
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
                waitingFor = requests.rewrite(f.text.trim(), s)
            }
        }
        render()
    }

    private fun cancel() {
        if (!working) return
        working = false
        forget()
        style = null
        if (requestsMade) requests.cancel()
        message = context.getString(R.string.writing_panel_hint)
        render()
    }

    private fun onAnswer(a: WritingProtocol.Answer) {
        if (!open || !working || a.id != waitingFor) return
        working = false
        waitingFor = -1
        message = when (a.kind) {
            Kind.DONE -> if (a.text.isBlank()) context.getString(R.string.writing_panel_nothing) else null.also { result = a.text }
            Kind.NO_CHANGE -> context.getString(R.string.writing_panel_no_change)
            Kind.NOTHING -> context.getString(R.string.writing_panel_nothing)
            Kind.EMPTY -> context.getString(R.string.writing_panel_empty)
            Kind.TOO_LONG -> context.getString(R.string.writing_panel_too_long, WritingHelper.MAX_CHARS)
            Kind.NOT_INSTALLED -> context.getString(R.string.writing_panel_missing)
            Kind.UNSUPPORTED -> context.getString(R.string.writing_panel_unsupported)
            Kind.CANCELLED -> context.getString(R.string.writing_panel_hint)
            Kind.FAILED, Kind.SKIPPED -> context.getString(R.string.writing_panel_failed)
        }
        if (result == null) source = null
        render()
    }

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

    private fun render() {
        val v = view ?: return
        v.shown = open
        if (!open) return
        v.show(
            WritingPanelView.State(
                selected = style,
                working = working,
                text = if (working) context.getString(R.string.writing_panel_working) else result ?: message,
                isMessage = working || result == null,
                canReplace = !working && result != null && source != null,
            ),
        )
    }

    private inner class Listener : WritingPanelView.Listener {
        override fun onStyle(style: WritingStyle) = run(style)
        override fun onReplace() = replace()
        override fun onCancel() = cancel()
        override fun onClose() = close()
    }

    companion object {
        /** The emulator test's stand-in for the service (set before the keyboard starts); null everywhere else. */
        @Volatile
        internal var requestsForTests: (((WritingProtocol.Answer) -> Unit) -> Requests)? = null

        /**
         * Whether a field with [profile] offers writing help: the *Writing help button* switch ([button]) on, after the first
         * unlock, only in a plain text field (the fields dictation writes in: not an email, web address, number or phone field),
         * never in a password field, a field for a personal detail, nor where nothing may be learned (an incognito field, Kaon's
         * incognito switch, a field that asks for no suggestions); then the phone must be able to run the engine and have the
         * download. The last two are asked only when everything before says yes.
         */
        fun allowedIn(
            profile: InputProfile,
            incognitoForce: Boolean,
            beforeUnlock: Boolean,
            button: Boolean,
            installed: () -> Boolean,
        ): Boolean = button && !beforeUnlock && profile.allowsDictation &&
            !TranslateBar.personalDetail(profile.inputType) &&
            InputLogic.learnsIn(profile, incognitoForce) &&
            installed()
    }
}
