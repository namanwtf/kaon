package io.github.namanwtf.kaon.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.TranslateBarView
import io.github.namanwtf.kaon.translate.LanguagePairs
import io.github.namanwtf.kaon.translate.Translator
import io.github.namanwtf.kaon.translation.TranslationClient
import io.github.namanwtf.kaon.translation.TranslationProtocol
import io.github.namanwtf.kaon.translation.TranslationProtocol.Kind
import java.util.Locale

/**
 * The keyboard's translation bar (docs/TRANSLATE.md): what it shows and what its buttons do. It reads the field only through
 * [InputLogic.fieldText] (the field's own connection), sends the text to the translation service in Kaon's own `:translate`
 * process ([Requests], normally [TranslationClient]), and writes a translation only on Replace, through
 * [InputLogic.replaceWithTranslation]: one edit, never learned.
 *
 * Opened from the toolbar's Translate button, which the service shows only where translation is allowed (a language on the
 * phone, not a password, incognito or no-suggestions field, after the first unlock); a field where it is not allowed closes it
 * ([close]). "As I type" translates the field again [PAUSE_MS] after the last change. Nothing is kept: the bar forgets the
 * text and the translation when it closes or the field changes.
 */
class TranslateBar(
    private val context: Context,
    private val logic: InputLogic,
    private val host: Host,
    requests: ((TranslationProtocol.Answer) -> Unit) -> Requests = { onAnswer -> ClientRequests(TranslationClient(context, onAnswer)) },
) {
    interface Host {
        /** The language code the keyboard types now ("hi" for Hindi and Hinglish), for the pair the bar starts with. */
        fun keyboardLanguage(): String?

        /** The bar opened or closed (the toolbar's button shows it). */
        fun barChanged()

        /** A translation was written into the field: the strip, the capitals and the toolbar follow. */
        fun textReplaced()

        /** The phone is short of memory: no "As I type" (see TranslationModels.lowMemory). */
        fun lowMemory(): Boolean = false
    }

    /** Where the text goes: the service, or a test's stand-in. */
    interface Requests {
        fun translate(text: String, from: String, to: String): Int
        fun cancel()
        fun release()
    }

    private class ClientRequests(private val client: TranslationClient) : Requests {
        override fun translate(text: String, from: String, to: String) = client.translate(text, from, to)
        override fun cancel() = client.cancel()
        override fun release() = client.release()
    }

    private val requests: Requests by lazy { requests(::onAnswer) }
    private var requestsMade = false
    private val main = Handler(Looper.getMainLooper())
    private val pause = Runnable { if (open && live) translateNow(onlyIfChanged = true) }

    var view: TranslateBarView? = null
        private set

    var open = false
        private set

    private var pairs = LanguagePairs(emptyList())
    private var pair: Pair<String, String>? = null
    private var live = false
    private var working = false
    private var result: String? = null
    private var message: String? = null
    private var source: InputLogic.FieldText? = null
    private var sourcePair: Pair<String, String>? = null
    private var waitingFor = -1

    /** The bar's view of a new input view (a rotation, a fold): it shows the same state. */
    fun attach(v: TranslateBarView) {
        view = v
        v.listener = Listener()
        render()
    }

    /** The input view that held the bar's view is gone; a new one gets a view when the bar opens there ([attach]). */
    fun detach() {
        view?.listener = null
        view = null
    }

    /** Opens the bar with the languages on the phone ([installed]), or closes it when it is open. */
    fun toggle(installed: List<String>) {
        if (open) {
            close()
            return
        }
        pairs = LanguagePairs(installed)
        pair = pairs.keep(pair, host.keyboardLanguage()) ?: return
        open = true
        message = context.getString(R.string.translate_bar_hint)
        render()
        host.barChanged()
    }

    /** Closes the bar and forgets its text (a new field, a field where translation is not allowed, the keyboard hidden). */
    fun close() {
        main.removeCallbacks(pause)
        if (requestsMade) requests.cancel()
        val was = open
        open = false
        live = false
        working = false
        forget()
        message = null
        render()
        if (was) host.barChanged()
    }

    /** The keyboard goes away: the bar closes and the service is let go now. */
    fun release() {
        close()
        if (requestsMade) requests.release()
    }

    /** The field's text or caret changed: "As I type" translates again once the typing pauses. */
    fun fieldChanged() {
        if (!open || !live) return
        main.removeCallbacks(pause)
        main.postDelayed(pause, PAUSE_MS)
    }

    private fun forget() {
        result = null
        source = null
        sourcePair = null
        waitingFor = -1
    }

    private fun translateNow(onlyIfChanged: Boolean = false) {
        val p = pair ?: return
        // a Japanese or Chinese reading still being typed: "As I type" waits until it is text, a tap writes it first
        if (onlyIfChanged && logic.readingPending) return
        if (!onlyIfChanged) logic.commitReadingForTranslation()
        val f = logic.fieldText(Translator.MAX_CHARS) ?: return
        if (onlyIfChanged && f.text == source?.text && p == sourcePair && (working || result != null)) return
        forget()
        message = null
        when {
            f.text.isBlank() -> message = context.getString(R.string.translate_bar_empty)
            f.text.trim().length > Translator.MAX_CHARS -> message = context.getString(R.string.translate_bar_too_long, Translator.MAX_CHARS)
            else -> {
                source = f
                sourcePair = p
                working = true
                requestsMade = true
                waitingFor = requests.translate(f.text, p.first, p.second)
            }
        }
        render()
    }

    private fun onAnswer(a: TranslationProtocol.Answer) {
        if (!open || a.id != waitingFor) return
        working = false
        waitingFor = -1
        when (a.kind) {
            Kind.DONE -> if (a.text.isBlank()) message = context.getString(R.string.translate_bar_empty) else result = a.text
            Kind.EMPTY -> message = context.getString(R.string.translate_bar_empty)
            Kind.TOO_LONG -> message = context.getString(R.string.translate_bar_too_long, Translator.MAX_CHARS)
            Kind.NOT_INSTALLED -> message = context.getString(R.string.translate_bar_missing)
            Kind.UNSUPPORTED -> message = context.getString(R.string.translate_bar_unsupported)
            Kind.FAILED, Kind.SKIPPED -> message = context.getString(R.string.translate_bar_failed)
        }
        if (result == null) source = null
        render()
    }

    private fun replace() {
        val s = source ?: return
        val r = result ?: return
        if (logic.replaceWithTranslation(s, r)) {
            // the field now holds the translation: "As I type" would translate it back, so it stops
            live = false
            forget()
            message = null
            host.textReplaced()
        } else {
            forget()
            message = context.getString(R.string.translate_bar_changed)
        }
        render()
    }

    private fun render() {
        val v = view ?: return
        v.shown = open
        val p = pair ?: return
        v.show(
            TranslateBarView.State(
                fromName = nameOf(p.first),
                toName = nameOf(p.second),
                live = live,
                working = working,
                result = if (working) context.getString(R.string.translate_bar_working) else result ?: message,
                isMessage = working || result == null,
                canReplace = !working && result != null && source != null,
                liveOffered = !host.lowMemory(),
            ),
        )
    }

    private fun changePair(next: Pair<String, String>) {
        pair = next
        forget()
        working = false
        message = null
        if (live) translateNow() else render()
    }

    private inner class Listener : TranslateBarView.Listener {
        override fun onFromTap() {
            val p = pair ?: return
            changePair(pairs.next(p.first, p.second) to p.second)
        }

        override fun onToTap() {
            val p = pair ?: return
            changePair(p.first to pairs.next(p.second, p.first))
        }

        override fun onSwap() {
            val p = pair ?: return
            changePair(p.second to p.first)
        }

        override fun onTranslate() = translateNow()

        override fun onLiveToggle() {
            if (!live && host.lowMemory()) return
            live = !live
            main.removeCallbacks(pause)
            if (live) translateNow() else render()
        }

        override fun onReplace() = replace()

        override fun onClose() = close()
    }

    companion object {
        /**
         * Whether a field with [profile] offers translation: the *Translate button* switch ([button]) on, after the first unlock,
         * only in a plain text field (the letters, not an email, web address, number or phone field: the fields dictation
         * writes in), never in a password field or a field for a personal detail ([personalDetail]: a postal address or a name,
         * whose value could be learned from a translation), nor where nothing may be learned (an incognito field, Kaon's incognito switch, a field that
         * asks for no suggestions); then the phone must be able to run the engine and have a language. The last two are asked
         * only when everything before says yes (so with the switch off, or in those fields, nothing is read from the disk).
         */
        fun allowedIn(
            profile: InputProfile,
            incognitoForce: Boolean,
            beforeUnlock: Boolean,
            button: Boolean,
            supported: () -> Boolean,
            installed: () -> List<String>,
        ): Boolean = button && !beforeUnlock && profile.allowsDictation &&
            !personalDetail(profile.inputType) &&
            InputLogic.learnsIn(profile, incognitoForce) &&
            supported() && installed().isNotEmpty()

        /** A field for a personal detail: a postal address, email or phone (`PersonalField` has a kind), or a person's name. */
        internal fun personalDetail(inputType: Int): Boolean =
            io.github.namanwtf.kaon.personal.PersonalField.of(inputType).kind != null ||
                (inputType and android.text.InputType.TYPE_MASK_CLASS) == android.text.InputType.TYPE_CLASS_TEXT &&
                (inputType and android.text.InputType.TYPE_MASK_VARIATION) == android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME

        /** "As I type" waits this long after the last change. */
        const val PAUSE_MS = 600L

        /**
         * The language's name in the phone's language ("Hindi", "Spanish"), capitalised. Chinese says which characters it is
         * written in ("Chinese (Simplified)", and "Chinese (Traditional)" for the models' "zh_hant"); the models' "tl" is
         * Filipino, as the keyboard calls it.
         */
        fun nameOf(code: String): String {
            val shown = Locale.getDefault()
            val name = when (code) {
                "zh" -> Locale.forLanguageTag("zh-Hans").getDisplayName(shown)
                "zh_hant" -> Locale.forLanguageTag("zh-Hant").getDisplayName(shown)
                "tl" -> Locale("fil").getDisplayLanguage(shown)
                else -> Locale(code).getDisplayLanguage(shown)
            }.ifEmpty { code }
            return name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(shown) else it.toString() }
        }
    }
}
