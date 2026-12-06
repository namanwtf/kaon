package io.github.namanwtf.kaon.stats

import android.content.SharedPreferences

/** Where the totals are kept between runs. Reads and writes are tiny (a handful of numbers); [TypingStats] decides when. */
interface StatsStore {
    /** The stored totals, one per [Counter] (missing ones are zero). */
    fun read(): LongArray

    /** Replaces the stored totals with [values] (one per [Counter]). Must not block the caller on the disk. */
    fun write(values: LongArray)

    /** Whether counting is on. On unless the user switched it off. */
    fun readEnabled(): Boolean

    fun writeEnabled(enabled: Boolean)
}

/**
 * The totals in the app's own private preferences file ([FILE_NAME]), separate from the settings so that "Reset all settings"
 * does not wipe them and clearing them does not touch the settings. A write is one `apply()` (the disk work happens on
 * Android's own thread).
 */
class PrefsStatsStore(private val prefs: SharedPreferences) : StatsStore {
    override fun read(): LongArray {
        val all = Counter.entries
        return LongArray(all.size) { prefs.getLong(PREFIX + all[it].key, 0L).coerceAtLeast(0L) }
    }

    override fun write(values: LongArray) {
        val editor = prefs.edit()
        for (c in Counter.entries) editor.putLong(PREFIX + c.key, values[c.ordinal])
        editor.apply()
    }

    override fun readEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, DEFAULT_ENABLED)

    override fun writeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    companion object {
        const val FILE_NAME = "kaon_stats"
        const val KEY_ENABLED = "enabled"

        /** Whether counting is on until the user says otherwise. Deliberately on: see docs/DECISIONS.md, "Typing stats". The one line to flip. */
        const val DEFAULT_ENABLED = true
        const val PREFIX = "n_"
    }
}

/** Totals kept only while the process lives: for previews, tests and builds without storage. */
class MemoryStatsStore(private var enabled: Boolean = PrefsStatsStore.DEFAULT_ENABLED) : StatsStore {
    private var values = LongArray(Counter.entries.size)

    /** How many times [write] was called (tests count disk writes with it). */
    var writes = 0
        private set

    override fun read(): LongArray = values.copyOf()

    override fun write(values: LongArray) {
        writes++
        this.values = values.copyOf()
    }

    override fun readEnabled(): Boolean = enabled

    override fun writeEnabled(enabled: Boolean) {
        this.enabled = enabled
    }
}
