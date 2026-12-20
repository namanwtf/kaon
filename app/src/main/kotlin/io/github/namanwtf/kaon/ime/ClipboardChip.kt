package io.github.namanwtf.kaon.ime

import android.content.ClipboardManager
import android.content.Context

/** What a clip's description says, before any of its text is read: its time stamp, whether it is text, whether it is marked sensitive. */
class ClipFacts(val stamp: Long, val text: Boolean, val sensitive: Boolean)

/** What one look at the clipboard found: the clip's [facts], and its [text] when the caller asked for it (null otherwise). */
class ClipLook(val facts: ClipFacts, val text: String?)

/**
 * Text copied a moment ago, offered on the strip. [text] is pasted on a tap; [hidden]: it looks private (the app that copied
 * it marked it sensitive, or it looks like a password, a one-time code, a card or account number or a key), so the chip shows
 * no preview of it. [ageMs]: how long ago it was copied, so that the chip goes when the offer's time is up. [timestamp]: when
 * it was copied (the clip's own time stamp), which is all the keyboard remembers of a clip once it was pasted or dismissed.
 */
class ClipOffer(val text: String, val hidden: Boolean, val ageMs: Long, val timestamp: Long = 0L) {
    /** One line of the text for the chip: whitespace runs folded into one space, at most [PREVIEW_CHARS] characters. */
    val preview: String = if (hidden) "" else text.trim().replace(WHITESPACE, " ").take(PREVIEW_CHARS)

    private companion object {
        val WHITESPACE = Regex("\\s+")
        const val PREVIEW_CHARS = 80
    }
}

/**
 * The one place Kaon reads the clipboard (see "What Kaon does in the background"). Gboard and SwiftKey offer what was just
 * copied when the keyboard opens; Kaon does the same, with these limits:
 *
 *  - it is read only when the keyboard's input view starts for a field ([look], called by the keyboard on the main thread),
 *    never in the background: no clipboard listener, nothing while the keyboard is hidden. The keyboard keeps one timer while
 *    the chip shows, to take it away when its minute is over. (The clipboard history, off by default, also looks when its
 *    panel opens, and reads one time stamp, no text, as the keyboard is hidden: [stampNow].);
 *  - the clip's description is asked first: only a text clip copied within [WINDOW_MS], that the user has not pasted from the
 *    chip or dismissed and that was not already offered in this field, goes on to be read. Older text, other kinds of clip and
 *    a clip already dealt with are never read. Reading the text copies the whole clip from the system into the keyboard's memory (Android has no way to
 *    ask for its size first); text longer than [MAX_CHARS] is then dropped without being offered;
 *  - text only; the text is never stored, logged, learned or sent, and it is held in memory only while the chip shows. What
 *    the keyboard keeps afterwards, in memory, is the clip's time stamp (a number) and the fields it was offered in (kind, id
 *    and app), so that a clip pasted or dismissed is not offered again and a clip is offered at most once in each field;
 *  - the keyboard never asks in password, incognito or no-suggestion fields (the caller checks; see `KaonInputMethodService`);
 *  - text the copying app marked sensitive, and text that looks like a password, a code, a card or account number or a key,
 *    is offered as "Paste" without a preview.
 *
 * The window is a minute: long enough to copy something in one app and switch to another to paste it, short enough that
 * something copied earlier does not pop up again in every field.
 */
object ClipboardChip {
    /** How long after copying the text is offered (ms). */
    const val WINDOW_MS = 60_000L

    /** Longer text than this is not offered (a whole document is not something to paste from a chip). */
    const val MAX_CHARS = 20_000

    /**
     * `ClipDescription.EXTRA_IS_SENSITIVE`, spelled out: the constant is new in Android 13, but apps (password managers) set
     * the extra on older versions too, and it is honoured on every version.
     */
    const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    /**
     * Looks at the primary clip once and returns what to offer, or null. [now] is wall-clock time, as the clip's time stamp is.
     * [dealtWith] is asked with the clip's time stamp before its text is read: true for a clip already pasted or dismissed (or
     * already offered in this field), which is then not read at all. Any failure (the system refuses, a broken clip) is no offer.
     */
    fun read(context: Context, now: Long = System.currentTimeMillis(), dealtWith: (Long) -> Boolean = { false }): ClipOffer? {
        var wanted = false
        val look = look(context) { f -> wants(f, now, dealtWith).also { wanted = it } } ?: return null
        return if (wanted) offerFor(look, now) else null
    }

    /**
     * The one look at the primary clip, made by the keyboard when an input view starts for a field (for this chip and, where it
     * is on, the clipboard history: see [ClipCapture]) or when the user opens the history's panel, never in the background. Its
     * description is read first and handed to [wantText] (time stamp, text or not, marked sensitive); only when [wantText] says
     * yes is the text of a text clip read. Null when there is no clip or on any failure.
     */
    fun look(context: Context, wantText: (ClipFacts) -> Boolean): ClipLook? {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
        return try {
            val description = cm.primaryClipDescription ?: return null
            val facts = ClipFacts(
                stamp = description.timestamp,
                text = description.hasMimeType("text/*"),
                sensitive = description.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true,
            )
            if (!wantText(facts) || !facts.text) return ClipLook(facts, null)
            val clip = cm.primaryClip ?: return ClipLook(facts, null)
            val text = if (clip.itemCount < 1) null else clip.getItemAt(0).text
            ClipLook(facts, text?.takeIf { it.length <= MAX_CHARS }?.toString())
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /**
     * The time stamp of the clip on the clipboard now, from its description only (no text): for the clipboard history when the
     * keyboard is hidden, to know whether the visit's newest clip is still there. Null when there is none or on any failure.
     */
    fun stampNow(context: Context): Long? = try {
        context.getSystemService(ClipboardManager::class.java)?.primaryClipDescription?.timestamp
    } catch (_: RuntimeException) {
        null
    }

    /** The chip wants the text of [f]: a text clip, [fresh], not [dealtWith]. */
    fun wants(f: ClipFacts, now: Long, dealtWith: (Long) -> Boolean): Boolean = f.text && fresh(f.stamp, now) && !dealtWith(f.stamp)

    /** The offer for what [look] read, or null. */
    fun offerFor(look: ClipLook, now: Long): ClipOffer? =
        look.text?.let { offer(it, look.facts.sensitive, now - look.facts.stamp, look.facts.stamp) }

    /** A clip with [timestamp] is recent enough at [now]: copied less than [WINDOW_MS] ago (and not in the future). */
    fun fresh(timestamp: Long, now: Long): Boolean = timestamp > 0L && now - timestamp in 0L until WINDOW_MS

    /** What to offer for [text]: nothing for blank or very long text; hidden when [sensitive] or it [looksSecret]. */
    fun offer(text: CharSequence, sensitive: Boolean, ageMs: Long, timestamp: Long = 0L): ClipOffer? {
        if (text.isBlank() || text.length > MAX_CHARS) return null
        val s = text.toString()
        return ClipOffer(s, hidden = sensitive || looksSecret(s), ageMs = ageMs.coerceAtLeast(0L), timestamp = timestamp)
    }

    /**
     * Text that should not be shown on the chip:
     *  - a card number: a run of 12 to 19 digits (spaces and dashes between them allowed) that passes the Luhn check, anywhere;
     *  - an account number shaped like an IBAN (two letters, two digits, 11 to 30 letters or digits), written whole or in
     *    groups of up to four;
     *  - one word (no spaces) that is not a web or email address and is a one-time code (4 to 8 digits), longer than 64
     *    characters (tokens, API keys), at least 10 characters of at least two kinds including a digit, or at least 8
     *    characters of three kinds including a digit (kinds: lower case, upper case, digits, other).
     * Ordinary words, sentences, addresses and web or email addresses are shown.
     */
    fun looksSecret(text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty()) return false
        if (hasCardNumber(s)) return true
        if (looksLikeIban(s)) return true
        if (s.any { it.isWhitespace() }) return false
        if (s.length in 4..8 && s.all { it in '0'..'9' }) return true
        if ("://" in s || s.startsWith("www.", ignoreCase = true) || (s.indexOf('@') > 0 && s.lastIndexOf('.') > s.indexOf('@'))) return false
        if (s.length > 64) return true
        var lower = false
        var upper = false
        var digit = false
        var other = false
        for (c in s) when {
            c.isLowerCase() -> lower = true
            c.isUpperCase() -> upper = true
            c.isDigit() -> digit = true
            else -> other = true
        }
        if (!digit) return false
        val kinds = listOf(lower, upper, digit, other).count { it }
        return (s.length >= 10 && kinds >= 2) || (s.length >= 8 && kinds >= 3)
    }

    private val CARD_RUN = Regex("(?<![0-9])[0-9](?:[ -]?[0-9]){11,18}(?![ -]?[0-9])")
    private val IBAN = Regex("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}")
    private val WHITESPACE_RUN = Regex("\\s+")

    private fun hasCardNumber(s: String): Boolean = CARD_RUN.findAll(s).any { m -> luhn(m.value.filter { it in '0'..'9' }) }

    /** Written whole or in the printed groups of up to four ("DE89 3704 0044 ..."), so that a sentence is never taken for one. */
    private fun looksLikeIban(s: String): Boolean {
        val groups = s.split(WHITESPACE_RUN)
        if (groups.size > 1 && groups.any { it.length > 4 }) return false
        return IBAN.matches(groups.joinToString("").uppercase())
    }

    /** The Luhn check digit test of card numbers. */
    fun luhn(digits: String): Boolean {
        if (digits.length < 12 || digits.any { it !in '0'..'9' }) return false
        var sum = 0
        for ((i, c) in digits.reversed().withIndex()) {
            var d = c - '0'
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return sum % 10 == 0
    }
}
