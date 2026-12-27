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

    /**
     * The layout (its language id) whose page the keyboard was last given to draw: the emulator tests that open a language
     * wait for it before the first tap. Debug builds only; empty until then and in other builds.
     */
    @Volatile
    var shownLayout = ""
        private set

    fun shown(layoutId: String) {
        if (!BuildConfig.DEBUG || layoutId == shownLayout) return
        shownLayout = layoutId
        state { "layout $layoutId" }
    }

    private const val TOUCHES_KEPT = 48
    private val touches = ArrayDeque<String>()

    /**
     * A touch the keyboard's views were given and what they made of it ("keys down DELETE", "emoji up grid"): the kind of key
     * or area only, never a letter or anything typed. The debug build's tests print the last few when a check fails, to tell
     * a touch the system never delivered from one the keyboard read differently. Nothing is built or kept in other builds.
     */
    inline fun touch(what: () -> String) {
        if (!BuildConfig.DEBUG) return
        addTouch(what())
    }

    @PublishedApi
    @Synchronized
    internal fun addTouch(line: String) {
        touches.addLast("${uptimeMs()} $line")
        while (touches.size > TOUCHES_KEPT) touches.removeFirst()
    }

    @Synchronized
    fun recentTouches(): String = touches.joinToString("\n")

    private val states = ArrayDeque<String>()

    /**
     * What the keyboard did about the bar ("dictionary load queued", "bar given 3 words", "emoji panel open"): counts and
     * states only, never a word. Printed with [recentTouches]; nothing is built or kept in other builds.
     */
    inline fun state(what: () -> String) {
        if (!BuildConfig.DEBUG) return
        addState(what())
    }

    @PublishedApi
    @Synchronized
    internal fun addState(line: String) {
        states.addLast("${uptimeMs()} $line")
        while (states.size > TOUCHES_KEPT) states.removeFirst()
    }

    @Synchronized
    fun recentStates(): String = states.joinToString("\n")

    /**
     * The uptime clock (both read CLOCK_MONOTONIC on Android, so the times line up with a MotionEvent's), readable in the
     * plain JVM unit tests too, where the code that notes runs but android.os.SystemClock is only a stub that throws.
     */
    private fun uptimeMs(): Long = System.nanoTime() / 1_000_000L
}
