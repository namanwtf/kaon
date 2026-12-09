package io.github.namanwtf.kaon.ime

import android.os.SystemClock
import io.github.namanwtf.kaon.BuildConfig

/**
 * The last starts and ends of the keyboard's input view, newest last, each with its time (uptime ms): what the system did
 * with the field, never anything typed in it. Kept in memory only, a few dozen short lines, for the emulator tests: they
 * wait until the field has settled before they touch the keys, and print this when a check fails.
 */
internal object InputViewEvents {
    private const val KEPT = 24
    private val events = ArrayDeque<String>()

    /** When the input view last started or ended. */
    @Volatile
    var lastAtMs = 0L
        private set

    /** The input view is started (a field is being typed in). */
    @Volatile
    var started = false
        private set

    @Synchronized
    fun note(what: String, started: Boolean) {
        if (!BuildConfig.DEBUG) return // only the debug build's tests read it
        val now = SystemClock.uptimeMillis()
        events.addLast("$now $what")
        while (events.size > KEPT) events.removeFirst()
        lastAtMs = now
        this.started = started
    }

    @Synchronized
    fun recent(): String = events.joinToString("\n")
}
