package io.github.namanwtf.kaon.ime

import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import io.github.namanwtf.kaon.personal.PersonalField
import io.github.namanwtf.kaon.personal.PersonalKind
import io.github.namanwtf.kaon.personal.PersonalValues

/**
 * Learned email addresses, phone numbers and postal addresses on the suggestion strip, and the learning of them. [InputLogic]
 * calls it at a handful of points; everything else is here.
 *
 * Where (see [PersonalField], read from the field's input type):
 *  - an email field: empty, the best learned addresses; while typing, the learned addresses that start with what is typed;
 *  - a phone field: the same with phone numbers (matched by their digits, with or without the country code);
 *  - a postal address field: the same with addresses;
 *  - an ordinary text field: a learned email address only once an "@" is typed after at least one letter ("naman@" or
 *    "naman@g"), as the one chip on the strip. Not from the first letters of a word: names and words would bring up addresses
 *    all day long. Nothing is learned there;
 *  - nowhere else: never in a password, incognito, no-learning or no-suggestion field, never in a search field (its action is
 *    Search or Go), never while the phone is locked ([locked]), nor while [enabled] is off.
 *
 * What is learned: only in an email, phone or address field, the field's whole text when the field is left or its action
 * (Next, Send, Done) is pressed, and only when the user typed most of it on the keys during that visit (more than half of the
 * characters it holds then, spaces aside, counting only typed characters that are still there). Any text that came from
 * elsewhere during the visit ([outsideChange]: the paste menu, an autofill service or its dropdown, the app; or Kaon's own
 * clipboard chip, [pasted]) means nothing at all is learned from that visit, however much was typed before or after. Changes
 * the app makes to separators only (a phone field that formats "9876543210" as "98765 43210") do not count as text from
 * elsewhere. A learned value picked from a chip counts as a use. Each value counts at most once per visit of a field, and is
 * kept only from its second time ([io.github.namanwtf.kaon.personal.PersonalDetails]).
 *
 * Calm: the chips are the strip's usual suggestion slots (one or two, so a long address fits), no new bar. Holding a chip
 * forgets the value ([forget]), as holding a learned word does.
 */
class PersonalChips(private val store: PersonalDetailsStore) {
    /** The user's switch "Learn email addresses, phone numbers and addresses". Off: nothing learned, nothing offered. */
    var enabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                store.dropPending()
                shown = emptyList()
            }
        }

    /**
     * True while the phone is locked (the keyguard shows): nothing is learned or offered then. Set by the service. Asked when a
     * field starts, when the bar is refreshed at most once every [LOCK_RECHECK_MS], and when a value is committed; not on every
     * key (it is a call into the system).
     */
    var locked: () -> Boolean = { false }
    private var lockedNow = false
    private var lockCheckedAt = 0L

    /** Milliseconds, for [LOCK_RECHECK_MS]; replaced in tests. */
    var clock: () -> Long = { System.nanoTime() / 1_000_000L }

    /**
     * The visit of the field that starts next (the service passes its `EditorInfo`, a new object for each new field; the same one
     * when the keyboard is hidden and shown again in the same field, or the screen folds): a value is counted once per visit.
     */
    var nextVisit: Any? = null
    private var visit: Any? = null

    /** A chip: [text] goes into the field in place of the [replace] characters before the cursor. */
    class Offer(val text: String, val replace: Int)

    private var field = PersonalField.NONE
    private var allowed = false
    private var learns: () -> Boolean = { false }
    private var editsAtStart = 0L
    private var enterIsNewline = false
    private var value: String? = null
    private var tokenHasAt = false
    private var shown: List<Offer> = emptyList()

    /**
     * In this visit: the values already counted, the characters typed on the keys (spaces aside, and never more than the field
     * holds), the chips picked, and whether text came from elsewhere.
     */
    private val counted = HashSet<String>()
    private var typedChars = 0
    private val picked = HashSet<String>()
    private var outside = false

    /** True while the strip shows chips of this class. */
    val showing: Boolean get() = shown.isNotEmpty()

    /**
     * A field starts. [learns]: whether the field may be learned from now (not incognito, forced incognito included, and not a
     * no-suggestion field), asked again at every step so that switching on "Never learn" counts at once.
     */
    fun start(profile: InputProfile, learns: () -> Boolean, edits: Long) {
        field = PersonalField.of(profile.inputType)
        val next = nextVisit
        if (next == null || next !== visit) {
            counted.clear()
            picked.clear()
            typedChars = 0
            outside = false
        }
        visit = next
        this.learns = learns
        lockedNow = locked()
        lockCheckedAt = clock()
        allowed = !profile.isPassword && field != PersonalField.NONE && !isSearch(profile)
        editsAtStart = edits
        enterIsNewline = profile.enter.kind == EnterKind.NEWLINE || profile.enter.actionId == 0
        value = null
        tokenHasAt = false
        shown = emptyList()
        if (active()) store.prepare() // read off the main thread now (or tried again), so the chips are there when typing starts
    }

    /** The field is left (or the keyboard hidden): what it holds is committed. */
    fun finish(edits: Long) {
        commitValue(edits)
        field = PersonalField.NONE
        allowed = false
        learns = { false }
        value = null
        tokenHasAt = false
        shown = emptyList()
    }

    /**
     * The field's action (Send, Go, Next, Done) or Enter is about to run: commit what the field holds now. An Enter that only
     * starts a new line (a multi-line address) commits nothing: the address is not finished, it is committed with the field.
     */
    fun beforeAction(ed: TextEditor, edits: Long) {
        if (!active() || field.kind == null || enterIsNewline) return
        readValue(ed)
        commitValue(edits)
    }

    /**
     * The field changed in a way Kaon's own edits do not explain ([InputLogic] tells its own echoes from other changes): when
     * letters or digits appeared that were not there (pasted from the menu, filled in by autofill, put in by the app), nothing
     * is learned from this visit. A cursor move, a deletion or separators the app adds are not that.
     */
    fun outsideChange(ed: TextEditor) {
        val kind = field.kind ?: return
        if (outside) return
        val now = ed.textBefore(maxLength(kind)).toString() + ed.textAfter(maxLength(kind))
        val before = value
        value = now
        if (before != null && !isSubsequence(significant(now), significant(before))) outside = true
    }

    /** Kaon's own clipboard chip pasted text into the field: not the user's typing; nothing is learned from this visit. */
    fun pasted() {
        if (field.kind != null) outside = true
    }

    /** A key typed [text]: counted as the user's typing; in a text field, notes an "@" in the word being typed. */
    fun typed(text: String) {
        if (field.kind != null) typedChars += text.count { !it.isWhitespace() }
        if (field != PersonalField.TEXT) return
        if ('@' in text) tokenHasAt = true else if (text.any { it.isWhitespace() }) tokenHasAt = false
    }

    /** A space ends the word: in an ordinary text field the "@" word is over (nothing is learned there). */
    fun tokenEnds(@Suppress("UNUSED_PARAMETER") ed: TextEditor) {
        tokenHasAt = false
    }

    /**
     * The chips for the text at the cursor, or null when there are none (the strip then shows what it would anyway). The word
     * being typed is already in the field.
     */
    fun offers(ed: TextEditor): List<Candidate>? {
        shown = emptyList()
        if (allowed) {
            val t = clock()
            if (t - lockCheckedAt >= LOCK_RECHECK_MS) {
                lockCheckedAt = t
                lockedNow = locked() // the phone may have locked while the field was open
            }
        }
        if (!active()) return null
        val kind = field.kind
        val list: List<Offer> = if (kind != null) {
            val before = ed.textBefore(maxLength(kind)).toString()
            value = before + ed.textAfter(maxLength(kind))
            clampTyped()
            val limit = if (kind == PersonalKind.ADDRESS) 1 else 2
            store.offers(kind, before, limit).map { Offer(it, before.length) }
        } else {
            if (!tokenHasAt) return null
            val token = lastToken(ed.textBefore(TOKEN_LOOKBACK))
            val at = token.indexOf('@')
            if (at < 1 || !token[0].isLetterOrDigit()) return null
            store.offers(PersonalKind.EMAIL, token, 1).map { Offer(it, token.length) }
        }
        if (list.isEmpty()) return null
        shown = list
        return list.map { Candidate(PersonalValues.oneLine(it.text), CandidateKind.PERSONAL) }
    }

    /** The chip [candidate] was tapped: what to insert, or null when it is not one of these chips. Counts as a use. */
    fun pick(candidate: Candidate): Offer? {
        val offer = find(candidate) ?: return null
        shown = emptyList()
        val kind = field.kind ?: PersonalKind.EMAIL
        PersonalValues.clean(kind, offer.text)?.let { picked += PersonalValues.key(kind, it) }
        return offer
    }

    /**
     * The chip [candidate] was held: the value is forgotten (as a held learned word is). Returns what was forgotten, for the
     * message, or null when [candidate] is not one of these chips.
     */
    fun forget(candidate: Candidate): String? {
        val offer = find(candidate) ?: return null
        val kind = field.kind ?: PersonalKind.EMAIL
        if (!store.forgetLoaded(kind, offer.text)) return null
        shown = emptyList()
        return candidate.text
    }

    private fun find(candidate: Candidate): Offer? {
        if (candidate.kind != CandidateKind.PERSONAL) return null
        return shown.firstOrNull { PersonalValues.oneLine(it.text) == candidate.text }
    }

    private fun active(): Boolean = allowed && enabled && learns() && !lockedNow

    private fun isSearch(profile: InputProfile): Boolean =
        profile.enter.kind == EnterKind.SEARCH || profile.enter.kind == EnterKind.GO ||
            profile.enter.actionId == EditorInfo.IME_ACTION_SEARCH || profile.enter.actionId == EditorInfo.IME_ACTION_GO

    private fun readValue(ed: TextEditor) {
        val kind = field.kind ?: return
        value = ed.textBefore(maxLength(kind)).toString() + ed.textAfter(maxLength(kind))
        clampTyped()
    }

    /** Typed characters that were deleted since do not count: never more than the field holds now. */
    private fun clampTyped() {
        val v = value ?: return
        typedChars = minOf(typedChars, v.count { !it.isWhitespace() })
    }

    private fun commitValue(edits: Long) {
        val kind = field.kind ?: return // only fields made for the value learn it
        val v = value ?: return
        if (!active() || outside || locked()) return // text from elsewhere in this visit: nothing is learned from it
        val clean = PersonalValues.clean(kind, v) ?: return
        val key = PersonalValues.key(kind, clean)
        if (key !in picked) {
            if (edits == editsAtStart) return // nothing done in this part of the visit: an old or autofilled value
            // typed on the keys, mostly: not pasted, autofilled or put in by the app
            if (typedChars * 2 <= clean.count { !it.isWhitespace() }) return
        }
        if (!counted.add(key)) return // this value was counted in this visit already
        store.observe(kind, clean)
    }

    /** The text after the last whitespace of [before]. */
    private fun lastToken(before: CharSequence): String {
        var i = before.length
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        return before.substring(i)
    }

    private fun maxLength(kind: PersonalKind) = when (kind) {
        PersonalKind.EMAIL -> PersonalValues.MAX_EMAIL + 1
        PersonalKind.PHONE -> PersonalValues.MAX_PHONE + 1
        PersonalKind.ADDRESS -> PersonalValues.MAX_ADDRESS + 1
    }

    /** The letters and digits of [s] (and "@", "+"): what a separator-only change by the app leaves alone. */
    private fun significant(s: String): String = s.filter { it.isLetterOrDigit() || it == '@' || it == '+' }

    /** True when [part] is [whole] with some characters removed (in order): nothing was added. */
    private fun isSubsequence(part: String, whole: String): Boolean {
        var j = 0
        for (c in part) {
            while (j < whole.length && whole[j] != c) j++
            if (j == whole.length) return false
            j++
        }
        return true
    }

    companion object {
        /** An email address is at most 254 characters; a word with an "@" is looked at this far back. */
        private const val TOKEN_LOOKBACK = 256

        /** The lock state is asked again at most this often while the bar is refreshed. */
        const val LOCK_RECHECK_MS = 1_000L
    }
}
