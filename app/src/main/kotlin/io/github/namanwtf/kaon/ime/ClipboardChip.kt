package io.github.namanwtf.kaon.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build

/**
 * Text copied a moment ago, offered once on the strip. [text] is pasted on a tap; [hidden]: it looks private (the app that
 * copied it marked it sensitive, or it looks like a password or a one-time code), so the chip shows no preview of it.
 * [ageMs]: how long ago it was copied, so that the chip goes when the offer's time is up.
 */
class ClipOffer(val text: String, val hidden: Boolean, val ageMs: Long) {
    /** One line of the text for the chip: whitespace runs folded into one space, at most [PREVIEW_CHARS] characters. */
    val preview: String
        get() = if (hidden) "" else text.trim().replace(WHITESPACE, " ").take(PREVIEW_CHARS)

    private companion object {
        val WHITESPACE = Regex("\\s+")
        const val PREVIEW_CHARS = 80
    }
}

/**
 * The one place Kaon reads the clipboard (see "What Kaon does in the background"). Gboard and SwiftKey offer what was just
 * copied when the keyboard opens; Kaon does the same, with these limits:
 *
 *  - it is read only when the keyboard opens in a field ([read], called by the keyboard on the main thread when an input view
 *    starts for a new field), never in the background: no listener, no timer, nothing while the keyboard is hidden;
 *  - only a clip copied within [WINDOW_MS] is offered, and how old it is is asked (the clip's description) before the text
 *    itself is read, so older text is never read at all;
 *  - text only; nothing is stored, logged, learned or sent, and the text is held in memory only while the chip shows;
 *  - the keyboard never asks in password, incognito or no-suggestion fields (the caller checks; see `KaonInputMethodService`);
 *  - text the copying app marked sensitive (Android 13+), and text that looks like a password or a one-time code, is offered
 *    without a preview.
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
     * Looks at the primary clip once and returns what to offer, or null. [now] is wall-clock time, as the clip's timestamp is.
     * Any failure (the system refuses, a broken clip) is simply no offer.
     */
    fun read(context: Context, now: Long = System.currentTimeMillis()): ClipOffer? {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
        return try {
            val description = cm.primaryClipDescription ?: return null
            val age = now - description.timestamp
            if (!fresh(description.timestamp, now)) return null
            if (!description.hasMimeType("text/*")) return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount < 1) return null
            val text = clip.getItemAt(0).text ?: return null
            val sensitive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true
            offer(text, sensitive, age)
        } catch (_: SecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** A clip with [timestamp] is recent enough at [now]: copied less than [WINDOW_MS] ago (and not in the future). */
    fun fresh(timestamp: Long, now: Long): Boolean = timestamp > 0L && now - timestamp in 0L until WINDOW_MS

    /** What to offer for [text]: nothing for blank or very long text; hidden when [sensitive] or it [looksSecret]. */
    fun offer(text: CharSequence, sensitive: Boolean, ageMs: Long): ClipOffer? {
        if (text.isBlank() || text.length > MAX_CHARS) return null
        val s = text.toString()
        return ClipOffer(s, hidden = sensitive || looksSecret(s), ageMs = ageMs.coerceAtLeast(0L))
    }

    /**
     * One word that looks like a one-time code (4 to 8 digits) or a password (8 to 64 characters of at least three kinds:
     * lower case, upper case, digits, other; and not a web or email address). Ordinary words, sentences and numbers with
     * spaces are not secret.
     */
    fun looksSecret(text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return false
        if (s.length in 4..8 && s.all { it in '0'..'9' }) return true
        if (s.length < 8 || s.length > 64) return false
        if ("://" in s || s.startsWith("www.", ignoreCase = true) || (s.indexOf('@') > 0 && s.lastIndexOf('.') > s.indexOf('@'))) return false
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
        val kinds = listOf(lower, upper, digit, other).count { it }
        return kinds >= 3 && digit
    }
}
