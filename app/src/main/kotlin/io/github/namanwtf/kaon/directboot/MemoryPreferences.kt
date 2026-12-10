package io.github.namanwtf.kaon.directboot

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper

/**
 * A [SharedPreferences] that lives in memory only: nothing is read from or written to any file, and everything is gone when
 * the process ends. The keyboard's settings before the first unlock ([BeforeUnlock.settingsBeforeUnlock]) and what
 * [AppStorage] hands out in place of a file it refuses.
 *
 * Listeners are told as the platform tells them: on the main thread (at once when the change is made there, otherwise
 * posted), with a null key after [SharedPreferences.Editor.clear].
 */
class MemoryPreferences(initial: Map<String, Any> = emptyMap()) : SharedPreferences {
    private val values = HashMap<String, Any>(initial)
    private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): Map<String, *> = synchronized(values) { HashMap(values) }

    override fun getString(key: String, defValue: String?): String? = get(key) as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = (get(key) as? Set<String>)?.toSet() ?: defValues

    override fun getInt(key: String, defValue: Int): Int = get(key) as? Int ?: defValue

    override fun getLong(key: String, defValue: Long): Long = get(key) as? Long ?: defValue

    override fun getFloat(key: String, defValue: Float): Float = get(key) as? Float ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean = get(key) as? Boolean ?: defValue

    override fun contains(key: String): Boolean = synchronized(values) { key in values }

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        synchronized(listeners) { listeners += listener }
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        synchronized(listeners) { listeners -= listener }
    }

    private fun get(key: String): Any? = synchronized(values) { values[key] }

    private fun notify(keys: List<String?>) {
        if (keys.isEmpty()) return
        val run = Runnable {
            val all = synchronized(listeners) { listeners.toList() }
            for (key in keys) for (l in all) l.onSharedPreferenceChanged(this, key)
        }
        val main = Looper.getMainLooper()
        if (Looper.myLooper() == main) run.run() else Handler(main).post(run)
    }

    private inner class Editor : SharedPreferences.Editor {
        private val changes = LinkedHashMap<String, Any?>() // null: remove
        private var clear = false

        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: Set<String>?) = put(key, values?.toSet())
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = put(key, null)

        override fun clear(): SharedPreferences.Editor {
            clear = true
            return this
        }

        private fun put(key: String, value: Any?): SharedPreferences.Editor {
            synchronized(changes) { changes[key] = value }
            return this
        }

        override fun commit(): Boolean {
            val changed = ArrayList<String?>()
            synchronized(values) {
                if (clear && values.isNotEmpty()) {
                    values.clear()
                    changed += null
                }
                for ((key, value) in synchronized(changes) { changes.toMap() }) {
                    val before = values[key]
                    if (value == null) values.remove(key) else values[key] = value
                    if (before != value || (clear && value != null)) changed += key
                }
            }
            notify(changed)
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
