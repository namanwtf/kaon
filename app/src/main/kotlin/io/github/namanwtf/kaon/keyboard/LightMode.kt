package io.github.namanwtf.kaon.keyboard

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock

/**
 * "Lighter keyboard": no key sound, no vibration, no key previews and no animations (the keys and the hints change at
 * once, the swipe trail and the microphone's halo are not drawn). When it applies is the user's choice: never (exactly
 * 0.1.13), while Android's Battery Saver is on (the default), or always.
 */
enum class LightMode(val id: String) {
    OFF("off"),
    BATTERY_SAVER("battery_saver"),
    ALWAYS("always");

    /** Whether the keyboard is light now, with Battery Saver on or off as [powerSave] says. */
    fun active(powerSave: Boolean): Boolean = when (this) {
        OFF -> false
        BATTERY_SAVER -> powerSave
        ALWAYS -> true
    }

    companion object {
        val DEFAULT = BATTERY_SAVER
        fun fromId(id: String?): LightMode = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * Whether Android's Battery Saver is on, as the keyboard view sees it. Nothing listens in the background: no broadcast
 * receiver is registered, ever. The state is read from [PowerManager.isPowerSaveMode] when the keyboard is shown (a field
 * starts, the view becomes visible, the settings change) and, while it stays on screen, at most once every
 * [RECHECK_MS] on a key press, after the key's own feedback, so a key press never waits for it. A hidden keyboard reads
 * nothing at all.
 */
class PowerSaveState(private val read: () -> Boolean, private val clock: () -> Long = SystemClock::uptimeMillis) {
    var powerSave: Boolean = false
        private set
    private var readAt = Long.MIN_VALUE / 2

    /** Reads the state now; true when it changed. */
    fun refresh(): Boolean {
        readAt = clock()
        val now = try { read() } catch (_: RuntimeException) { false }
        if (now == powerSave) return false
        powerSave = now
        return true
    }

    /** Reads the state again only when the last read is older than [RECHECK_MS]; true when it changed. */
    fun refreshIfStale(): Boolean = if (clock() - readAt >= RECHECK_MS) refresh() else false

    companion object {
        /** A key press reads the state again only this long after the last read (about one binder call a minute while typing). */
        const val RECHECK_MS = 60_000L

        fun of(context: Context): PowerSaveState {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            return PowerSaveState({ pm?.isPowerSaveMode == true })
        }
    }
}
