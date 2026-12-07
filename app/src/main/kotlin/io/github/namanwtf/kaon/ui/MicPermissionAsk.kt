package io.github.namanwtf.kaon.ui

import android.content.Context
import android.content.SharedPreferences

/**
 * Tells "Android will not ask again" (only the app's settings page can allow the microphone now) from a dialog that was just
 * dismissed, for the voice setup screen.
 *
 * Android gives no direct answer: after a "no", `shouldShowRequestPermissionRationale` is true while the dialog may still be
 * shown, and false both before the first question and once the answer is final; a dismissed dialog (back, a tap beside it)
 * returns "denied" without changing anything. So:
 *  - a denial with the rationale true afterwards: the user said no, the dialog can come again (not blocked);
 *  - a denial for which no dialog came up at all (the window kept its focus, or the answer came back faster than anyone can
 *    read a dialog): Android refused on its own, the answer is final (blocked);
 *  - a dialog that came up, and the rationale false afterwards: final if the rationale was true before (the second "no", or
 *    "don't ask again"), a dismissal if it was false before (the first question cannot be answered for good).
 *
 * The verdict "blocked" is remembered ([Store], a small preferences file), so a later visit opens on the settings-page step
 * at once instead of offering an Allow that does nothing; it is forgotten as soon as the permission is granted or Android
 * would show its dialog again (the rationale is true). That the dialog was shown is remembered too ([Store.asked]).
 */
class MicPermissionAsk(private val store: Store, private val clock: () -> Long) {

    interface Store {
        /** The system dialog was shown at least once. */
        var asked: Boolean

        /** The last answer was final: Android will not show its dialog again. */
        var blocked: Boolean
    }

    private var requesting = false
    private var rationaleBefore = false
    private var dialogSeen = false
    private var startedAt = 0L

    /** Whether the screen opens on (or goes back to) the settings-page step: read on create and on resume. */
    fun blocked(granted: Boolean, rationale: Boolean): Boolean {
        if (granted || rationale) {
            if (store.blocked) store.blocked = false
            return false
        }
        return store.blocked
    }

    /** "Allow" was tapped and the system request is about to start. */
    fun onRequest(rationale: Boolean) {
        requesting = true
        rationaleBefore = rationale
        dialogSeen = false
        startedAt = clock()
    }

    /** The screen's window lost its focus: while a request runs, that is the system dialog coming up over it. */
    fun onFocusLost() {
        if (requesting) dialogSeen = true
    }

    /** The request came back; returns whether the answer is final ("blocked"). */
    fun onResult(granted: Boolean, rationaleAfter: Boolean): Boolean {
        val shown = requesting && dialogSeen && clock() - startedAt >= MIN_ANSWER_MS
        requesting = false
        if (shown && !store.asked) store.asked = true
        val blocked = when {
            granted || rationaleAfter -> false
            !shown -> true
            else -> rationaleBefore
        }
        if (store.blocked != blocked) store.blocked = blocked
        return blocked
    }

    /** [Store] in its own small preferences file. */
    class PrefsStore(private val prefs: SharedPreferences) : Store {
        override var asked: Boolean
            get() = prefs.getBoolean(ASKED, false)
            set(value) { prefs.edit().putBoolean(ASKED, value).apply() }
        override var blocked: Boolean
            get() = prefs.getBoolean(BLOCKED, false)
            set(value) { prefs.edit().putBoolean(BLOCKED, value).apply() }

        companion object {
            fun of(context: Context) = PrefsStore((context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE))
        }
    }

    companion object {
        const val FILE = "kaon_voice_mic"
        private const val ASKED = "dialog_shown"
        private const val BLOCKED = "blocked"

        /** No one reads and dismisses a dialog faster than this: an answer that came back sooner was Android's own. */
        const val MIN_ANSWER_MS = 250L
    }
}
