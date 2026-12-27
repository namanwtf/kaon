package io.github.namanwtf.kaon.keyboard.emoji

import android.content.Context
import android.content.SharedPreferences
import io.github.namanwtf.kaon.vault.SealedText
import io.github.namanwtf.kaon.vault.Sealer
import io.github.namanwtf.kaon.vault.Vault

/**
 * What the emoji panel remembers, on this phone only: the recently used emoji (newest first, at most [MAX_RECENTS]) and the
 * skin tone chosen for each emoji. Kept in its own small preferences file, apart from the settings, so "Reset all settings"
 * does not touch it; the settings have a "Clear recent emoji" row ([clear]). Nothing is added from a password field or from
 * a field that must not be learned from: the caller checks that, see `KaonInputMethodService`.
 *
 * With a [sealer] (the keyboard's, see `Vault`) both values are stored encrypted ([SealedText]); a plain value of 0.1.8 is read
 * once and stored sealed. A sealed value that can never be opened again is forgotten; one that cannot be opened now reads as
 * empty and is left as it is (and nothing is written over it, since sealing needs the same key). Without a sealer (tests) the
 * values are plain, as in 0.1.8.
 */
class EmojiStore(
    private val prefs: SharedPreferences,
    private val sealer: Sealer? = null,
    /** Where the recents are kept: the recent emoji, or the recent stickers' ids ([stickers], docs/STICKERS.md). */
    private val recentsKey: String = KEY_RECENTS,
) {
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

    /** The stored recents and what they say, so that a sealed value is opened once, not on every look. */
    private var recentsRaw: String? = null
    private var recentsCache: List<String> = emptyList()

    /** The stored recents could not be read now (the key is not ready): nothing may be written over them. */
    private var recentsUnreadable = false

    fun recents(): List<String> {
        val raw = prefs.getString(recentsKey, "") ?: ""
        if (raw == recentsRaw) return recentsCache
        val text = open(recentsKey, raw)
        recentsUnreadable = text == null
        if (text == null) return recentsCache // what was read before, or nothing; filled in once the key is ready
        val list = text.split(SEP).filter { it.isNotEmpty() }
        recentsRaw = prefs.getString(recentsKey, "") ?: "" // the sealed copy, when the plain one was just replaced
        recentsCache = list
        return list
    }

    /** Puts [text] first, once, and forgets the oldest beyond the cap. */
    fun addRecent(text: String) {
        if (text.isEmpty() || text.indexOf(SEP) >= 0) return
        val old = recents()
        if (recentsUnreadable) return // never replace the stored list with one that lacks what could not be read
        val list = ArrayList<String>(MAX_RECENTS + 1)
        list += text
        for (r in old) if (r != text && list.size < MAX_RECENTS) list += r
        putRecents(list)
    }

    fun removeRecent(text: String) {
        val list = recents()
        if (recentsUnreadable || text !in list) return
        putRecents(list - text)
    }

    private fun putRecents(list: List<String>) {
        val stored = store(recentsKey, list.joinToString(SEP.toString())) ?: return
        recentsRaw = stored
        recentsCache = list
        prefs.edit().putString(recentsKey, stored).apply()
    }

    /** The skin tone chosen for the emoji whose base sequence is [base]: 0..4 (light to dark), or -1 for none. */
    fun tone(base: String): Int = tones()[base] ?: -1

    /** Remembers [tone] (0..4) for [base]; -1 forgets it. */
    fun setTone(base: String, tone: Int) {
        if (base.isEmpty() || base.indexOf(SEP) >= 0 || base.indexOf('\t') >= 0) return
        val current = tones()
        if (tonesUnreadable) return // never replace the stored tones with a map that lacks what could not be read
        val m = LinkedHashMap(current)
        if (tone in 0..4) m[base] = tone else m.remove(base)
        val raw = store(KEY_TONES, m.entries.joinToString(SEP.toString()) { it.key + "\t" + it.value }) ?: return
        toneCache = m
        toneRaw = raw
        prefs.edit().putString(KEY_TONES, raw).apply()
    }

    /** Forgets the recent emoji, the recent stickers and every remembered skin tone. */
    fun clear() {
        toneCache = emptyMap()
        toneRaw = ""
        recentsRaw = ""
        recentsCache = emptyList()
        recentsUnreadable = false
        tonesUnreadable = false
        prefs.edit().remove(KEY_RECENTS).remove(KEY_TONES).remove(KEY_STICKERS).apply()
    }

    /**
     * What to store for [text] under [key]: sealed with a [sealer]; null when it cannot be sealed now (nothing is written then).
     * Never waits for the Keystore: when the key is not ready yet (this runs on the main thread), it is prepared in the
     * background and nothing is written this time.
     */
    private fun store(key: String, text: String): String? {
        val s = sealer ?: return text
        if (text.isEmpty()) return ""
        if (!s.isReady) {
            s.prepare()
            return null
        }
        return try {
            SealedText.seal(s, label(key), text)
        } catch (e: io.github.namanwtf.kaon.vault.VaultUnavailable) {
            null
        }
    }

    /**
     * The text stored under [key] ([raw] as read). A plain value of 0.1.8 is stored sealed now (once); a value that can never be
     * opened is removed; null when it cannot be opened now.
     */
    private fun open(key: String, raw: String): String? {
        val s = sealer ?: return raw
        if (!SealedText.isSealed(raw)) {
            // empty, or the plain value of 0.1.8: readable without the key; stored sealed once the key is ready
            if (raw.isNotEmpty()) store(key, raw)?.let { prefs.edit().putString(key, it).apply() }
            return raw
        }
        if (!s.isReady) {
            s.prepare() // never wait for the Keystore here: the panel shows what it has, and reads again next time
            return null
        }
        return when (val o = SealedText.open(s, label(key), raw)) {
            is SealedText.Opened.Text -> {
                if (o.legacy) store(key, o.text)?.let { prefs.edit().putString(key, it).apply() }
                o.text
            }
            SealedText.Opened.Lost -> {
                prefs.edit().remove(key).apply()
                ""
            }
            SealedText.Opened.Unavailable -> null
        }
    }

    private fun label(key: String) = "emoji:$key"

    private var toneCache: Map<String, Int>? = null
    private var toneRaw = ""

    /** The stored tones could not be opened now: not cached, so the next look tries again. */
    private var tonesUnreadable = false

    private fun tones(): Map<String, Int> = toneCache ?: readTones().also { if (!tonesUnreadable) toneCache = it }

    private fun readTones(): Map<String, Int> {
        val stored = prefs.getString(KEY_TONES, "") ?: ""
        val raw = open(KEY_TONES, stored)
        tonesUnreadable = raw == null
        if (raw == null) {
            toneRaw = stored
            return emptyMap()
        }
        toneRaw = prefs.getString(KEY_TONES, "") ?: "" // the sealed copy, when the plain one was just replaced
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
        private const val KEY_STICKERS = "sticker_recents"
        private const val SEP = '\n'

        fun from(context: Context): EmojiStore =
            EmojiStore(io.github.namanwtf.kaon.directboot.AppStorage.prefs(context, FILE_NAME), Vault.sealer(context))

        /** The recent stickers (their ids), sealed like the recent emoji, in the same file; [clear] of either forgets both. */
        fun stickers(context: Context): EmojiStore =
            EmojiStore(io.github.namanwtf.kaon.directboot.AppStorage.prefs(context, FILE_NAME), Vault.sealer(context), KEY_STICKERS)
    }
}
