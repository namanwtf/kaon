package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import android.content.SharedPreferences

/**
 * What the emoji panel remembers, on this phone only: the recently used emoji (newest first, at most [MAX_RECENTS]) and the
 * skin tone chosen for each emoji. Kept in its own small preferences file, apart from the settings, so "Reset all settings"
 * does not touch it; the settings have a "Clear recent emoji" row ([clear]). Nothing is added from a password field or from
 * a field that must not be learned from: the caller checks that, see `KaonInputMethodService`.
 */
class EmojiStore(private val prefs: SharedPreferences) {
    // the tones are read once and kept; another instance of the store (the settings screen) clears them through the same file
    private val watcher = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == KEY_TONES) {
            // only a change made by someone else matters: what this store wrote is what it holds
            if ((prefs.getString(KEY_TONES, "") ?: "") != toneRaw) toneCache = null
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(watcher)
    }

    fun recents(): List<String> = (prefs.getString(KEY_RECENTS, "") ?: "").split(SEP).filter { it.isNotEmpty() }

    /** Puts [text] first, once, and forgets the oldest beyond the cap. */
    fun addRecent(text: String) {
        if (text.isEmpty() || text.indexOf(SEP) >= 0) return
        val list = ArrayList<String>(MAX_RECENTS + 1)
        list += text
        for (r in recents()) if (r != text && list.size < MAX_RECENTS) list += r
        prefs.edit().putString(KEY_RECENTS, list.joinToString(SEP.toString())).apply()
    }

    fun removeRecent(text: String) {
        val list = recents()
        if (text !in list) return
        prefs.edit().putString(KEY_RECENTS, (list - text).joinToString(SEP.toString())).apply()
    }

    /** The skin tone chosen for the emoji whose base sequence is [base]: 0..4 (light to dark), or -1 for none. */
    fun tone(base: String): Int = tones()[base] ?: -1

    /** Remembers [tone] (0..4) for [base]; -1 forgets it. */
    fun setTone(base: String, tone: Int) {
        if (base.isEmpty() || base.indexOf(SEP) >= 0 || base.indexOf('\t') >= 0) return
        val m = LinkedHashMap(tones())
        if (tone in 0..4) m[base] = tone else m.remove(base)
        val raw = m.entries.joinToString(SEP.toString()) { it.key + "\t" + it.value }
        toneCache = m
        toneRaw = raw
        prefs.edit().putString(KEY_TONES, raw).apply()
    }

    /** Forgets the recent emoji and every remembered skin tone. */
    fun clear() {
        toneCache = emptyMap()
        toneRaw = ""
        prefs.edit().remove(KEY_RECENTS).remove(KEY_TONES).apply()
    }

    private var toneCache: Map<String, Int>? = null
    private var toneRaw = ""

    private fun tones(): Map<String, Int> = toneCache ?: readTones().also { toneCache = it }

    private fun readTones(): Map<String, Int> {
        val raw = prefs.getString(KEY_TONES, "") ?: ""
        toneRaw = raw
        if (raw.isEmpty()) return emptyMap()
        val m = HashMap<String, Int>()
        for (line in raw.split(SEP)) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val t = line.substring(tab + 1).toIntOrNull() ?: continue
            if (t in 0..4) m[line.substring(0, tab)] = t
        }
        return m
    }

    companion object {
        const val FILE_NAME = "kaon_emoji"
        const val MAX_RECENTS = 30
        private const val KEY_RECENTS = "recents"
        private const val KEY_TONES = "tones"
        private const val SEP = '\n'

        fun from(context: Context): EmojiStore =
            EmojiStore(context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))
    }
}
