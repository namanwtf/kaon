package io.github.namanwtf.kaon.directboot

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.util.WeakHashMap

/**
 * What the keyboard knows of the user's settings before the first unlock after a restart ("Work before first unlock after a
 * restart", [KaonPrefs.Keys.WORK_BEFORE_UNLOCK], on by default; docs/PRIVACY.md, "Before the first unlock").
 *
 * The settings live in credential-encrypted storage, which cannot be read until the phone is unlocked once. So that the
 * keyboard on the lock screen still has the layout and look the user chose, a copy of those settings, and only those
 * ([COPIED]: the layouts, the theme, key height and letter size, the number row, one-handed and split, vibration and key
 * sound and the long-press delay), is kept in
 * device-protected storage: the file [FILE_NAME] (`/data/user_de/0/<package>/shared_prefs/kaon_before_unlock.xml`). Nothing
 * else is ever put there: no learned word, personal detail, own word or shortcut, copied text, emoji history, typing stat,
 * no other setting, and not the photo of the photo theme (its name is not copied either: the keyboard then has its default
 * look). The copy is written whenever a setting changes and each time the settings are opened after an unlock ([follow],
 * called by [KaonPrefs.from]), only when it differs from what is there; a language the keyboard opens by itself for an app
 * ([automatic]) is not copied: the one the user chose last is ([LAYOUT_FILE]).
 *
 * With the switch off the file holds only that switch, `false` (it must be readable before the unlock to be obeyed), and no
 * setting.
 */
object BeforeUnlock {
    const val FILE_NAME = "kaon_before_unlock"

    /**
     * Which language the user chose last and which one the keyboard opened by itself, in normal (credential-encrypted)
     * storage, so that a language opened by itself for an app is not copied, also after the process has started again: two
     * layout ids ([CHOSEN_LAYOUT], [AUTOMATIC_LAYOUT]), not settings (not in the settings export), written only after an unlock.
     */
    const val LAYOUT_FILE = "kaon_layout_chosen"
    internal const val CHOSEN_LAYOUT = "chosen"
    internal const val AUTOMATIC_LAYOUT = "automatic"

    private val K = KaonPrefs.Keys

    /** The settings copied: how the keyboard looks and how its keys are laid out. Nothing of what is typed or learned. */
    val COPIED: List<String> = listOf(
        // the layouts in use and the one open
        K.ENABLED_LAYOUTS, K.CURRENT_LAYOUT,
        // the keys' arrangement and size
        K.NUMBER_ROW, K.TOP_ROW_NUMBER_HINTS, K.KEY_HEIGHT_PERCENT, K.KEY_LABEL_SIZE,
        K.ONE_HANDED, K.ONE_HANDED_SIDE, K.BIG_SCREEN_WIDTH, K.SPLIT_KEYBOARD, K.SPLIT_REPEAT_MIDDLE, K.SPLIT_GAP,
        // the theme
        K.THEME_MODE, K.DYNAMIC_COLOR, K.AMOLED_BLACK, K.KEYBOARD_THEME, K.KEY_BORDERS, K.KEY_CORNERS, K.KEY_GAP, K.KEY_PREVIEW,
        // how the keys feel and sound, and how long a key is held for its popup (nothing of what is typed)
        K.HAPTICS, K.VIBRATION_STRENGTH, K.SOUND, K.SOUND_VOLUME, K.LONG_PRESS_DELAY_MS,
    )

    /**
     * What the keyboard uses before the unlock whatever the settings say: everything typed is incognito (nothing is learned),
     * nothing learned or personal is offered (it could not be read anyway), no copied text, no voice typing (its speech
     * model is in credential-encrypted storage), no autofill chips, no settings or toolbar (the settings cannot open before the
     * unlock), no remembered language per app, and no swipe typing (the guard that switches its native model off after a crash
     * keeps its record in credential-encrypted storage, and a crash loop on the lock screen could leave the phone without a
     * keyboard). These are never stored: they only shape the settings in memory.
     */
    val FORCED: Map<String, Any> = linkedMapOf(
        K.INCOGNITO_FORCE to true,
        K.LEARN_TOUCH to false,
        K.LEARN_NAMES to false,
        K.LEARN_CORRECTIONS to false,
        K.LEARN_PERSONAL to false,
        K.TEXT_SHORTCUTS to false,
        K.CLIPBOARD_SUGGEST to false,
        K.INLINE_AUTOFILL to false,
        K.REMEMBER_APP_LANGUAGE to false,
        K.VOICE_KEY to false,
        K.SWIPE_TYPING to false,
        K.SWIPE_CONTEXT to false,
        K.COMMA_SETTINGS to false,
        K.TOOLBAR_BUTTON to false,
    )

    /** What [FILE_NAME] should hold for the settings [all]: the copy, or only the switch, off. */
    fun copyOf(all: Map<String, *>): Map<String, Any> {
        val on = all[K.WORK_BEFORE_UNLOCK] as? Boolean ?: KaonPrefs.Defaults.WORK_BEFORE_UNLOCK
        if (!on) return mapOf(K.WORK_BEFORE_UNLOCK to false)
        val copy = LinkedHashMap<String, Any>()
        for (key in COPIED) {
            val value = all[key] ?: continue
            if (value !is Boolean && value !is Int && value !is String) continue
            // the photo theme: the photo stays in credential-encrypted storage, and its use is not noted either
            if (key == K.KEYBOARD_THEME && value == ThemeGallery.PHOTO) continue
            copy[key] = value
        }
        copy[K.WORK_BEFORE_UNLOCK] = true
        return copy
    }

    /** True while the keyboard changes the open language by itself ([automatic]); main thread. */
    private var changingAutomatically = false

    /**
     * Notes in [LAYOUT_FILE] a change of the open language in [settings]: the user's own choice, or one the keyboard made by
     * itself ([automatic]; the language chosen before it is kept: from the copy when nothing was noted yet). [key] null: the
     * settings were cleared, and so is the note. Only after an unlock.
     */
    private fun noteLayout(context: Context, settings: SharedPreferences, key: String?) {
        if (!AppStorage.isUnlocked(context)) return
        try {
            val note = AppStorage.prefs(context, LAYOUT_FILE)
            val open = settings.getString(K.CURRENT_LAYOUT, null)
            val e = note.edit()
            when {
                key == null -> e.clear()
                changingAutomatically && open != null -> {
                    e.putString(AUTOMATIC_LAYOUT, open)
                    if (!note.contains(CHOSEN_LAYOUT)) {
                        val copied = AppStorage.deviceProtectedPrefs(context, FILE_NAME).getString(K.CURRENT_LAYOUT, null)
                        if (copied != null) e.putString(CHOSEN_LAYOUT, copied)
                    }
                }
                else -> {
                    e.remove(AUTOMATIC_LAYOUT)
                    if (open != null) e.putString(CHOSEN_LAYOUT, open) else e.remove(CHOSEN_LAYOUT)
                }
            }
            e.apply()
        } catch (e: RuntimeException) {
            runCatching { Log.w(TAG, "the language chosen last could not be noted", e) }
        }
    }

    /**
     * Runs [change], a change of the open language the keyboard makes by itself ("Remember the language for each app"): it does
     * not become the language of the keyboard before the next unlock. Main thread (the settings tell their listeners at once there).
     */
    fun automatic(change: () -> Unit) {
        val was = changingAutomatically
        changingAutomatically = true
        try {
            change()
        } finally {
            changingAutomatically = was
        }
    }

    /** Brings [FILE_NAME] in line with [settings] (the settings file, credential-encrypted); writes only when it differs. */
    fun sync(context: Context, settings: SharedPreferences) {
        // only the real settings, after an unlock, are copied (before it there are none to copy: never write defaults over the copy)
        if (!AppStorage.isUnlocked(context)) return
        try {
            val file = AppStorage.deviceProtectedPrefs(context, FILE_NAME)
            val wanted = copyOf(settings.all).toMutableMap()
            val note = AppStorage.prefs(context, LAYOUT_FILE)
            val automatic = note.getString(AUTOMATIC_LAYOUT, null)
            if (wanted.size > 1 && automatic != null && wanted[K.CURRENT_LAYOUT] == automatic) {
                // the language the keyboard opened by itself is not copied: the one the user chose last is (or the copied one)
                when (val kept = note.getString(CHOSEN_LAYOUT, null) ?: file.all[K.CURRENT_LAYOUT]) {
                    is String -> wanted[K.CURRENT_LAYOUT] = kept
                    else -> wanted.remove(K.CURRENT_LAYOUT)
                }
            }
            if (file.all == wanted) return
            val e = file.edit().clear()
            for ((key, value) in wanted) {
                when (value) {
                    is Boolean -> e.putBoolean(key, value)
                    is Int -> e.putInt(key, value)
                    is String -> e.putString(key, value)
                }
            }
            e.apply()
        } catch (e: RuntimeException) {
            // the copy is a convenience for the lock screen: the settings themselves must never fail because of it
            runCatching { Log.w(TAG, "the copy for before the first unlock could not be written", e) }
        }
    }

    private val followed = WeakHashMap<SharedPreferences, SharedPreferences.OnSharedPreferenceChangeListener>()

    /**
     * Keeps [FILE_NAME] in line with [settings] from now on (once per settings file of the process: the keyboard and the settings
     * screens share it), and brings it in line now: the first time the settings are opened after an unlock.
     */
    fun follow(context: Context, settings: SharedPreferences) {
        val app = context.applicationContext ?: context
        if (!AppStorage.isUnlocked(app)) return
        synchronized(followed) {
            if (followed.containsKey(settings)) return
            // (the listener must not hold the file, or the weak map would never let it go)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, key ->
                // (null: everything was removed)
                if (key == K.CURRENT_LAYOUT || key == null) noteLayout(app, changed, key)
                sync(app, changed)
            }
            followed[settings] = listener
            settings.registerOnSharedPreferenceChangeListener(listener)
        }
        sync(app, settings)
    }

    /** Whether the keyboard may work before the first unlock: the switch as the copy has it (on when there is no copy yet). */
    fun allowed(context: Context): Boolean = try {
        AppStorage.deviceProtectedPrefs(context, FILE_NAME).getBoolean(K.WORK_BEFORE_UNLOCK, KaonPrefs.Defaults.WORK_BEFORE_UNLOCK)
    } catch (_: RuntimeException) {
        KaonPrefs.Defaults.WORK_BEFORE_UNLOCK
    }

    /**
     * The keyboard's settings before the first unlock, in memory only: the copy's look and layout (when [withCopy]; otherwise
     * every default), then [FORCED]. What the keyboard changes in them meanwhile (the open language) is never written.
     */
    fun settingsBeforeUnlock(context: Context, withCopy: Boolean): SharedPreferences {
        val values = LinkedHashMap<String, Any>()
        if (withCopy) {
            val copy = try {
                AppStorage.deviceProtectedPrefs(context, FILE_NAME).all
            } catch (_: RuntimeException) {
                emptyMap<String, Any?>()
            }
            for (key in COPIED) {
                val value = copy[key] ?: continue
                if (value is Boolean || value is Int || value is String) values[key] = value
            }
        }
        values.putAll(FORCED)
        return MemoryPreferences(values)
    }

    /** Tests: let [follow] start again on a settings file (each test has its own). */
    internal fun resetForTests() {
        changingAutomatically = false
        synchronized(followed) {
            for ((prefs, listener) in followed) prefs.unregisterOnSharedPreferenceChangeListener(listener)
            followed.clear()
        }
    }

    private const val TAG = "KaonBeforeUnlock"
}
