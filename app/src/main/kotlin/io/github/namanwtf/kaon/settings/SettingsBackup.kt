package io.github.namanwtf.kaon.settings

import android.content.SharedPreferences
import io.github.namanwtf.kaon.gestures.GestureSensitivity
import io.github.namanwtf.kaon.keyboard.BigScreenWidth
import io.github.namanwtf.kaon.keyboard.LightMode
import io.github.namanwtf.kaon.keyboard.SplitGap
import io.github.namanwtf.kaon.keyboard.SplitMode
import io.github.namanwtf.kaon.keyboard.theme.KeyCorners
import io.github.namanwtf.kaon.keyboard.theme.KeyGap
import io.github.namanwtf.kaon.keyboard.theme.PhotoBlur
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.keyboard.theme.ThemeMode
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream

/**
 * "Save settings to a file" and "Restore settings from a file" (Settings, Privacy): the keyboard's settings, [KaonPrefs.Keys.ALL],
 * as a small JSON file the user picks with the system's file picker (no permission is needed for that).
 *
 * Only settings: what Kaon learned (words, how you type, the recent emoji, the language of each app) is not in it; learned
 * words move with their own export, and a photo used as the keyboard's background stays on the phone (a restored file
 * keeps the theme in use instead of naming a photo that is not there).
 *
 * The file is checked before anything changes: a file that is not a Kaon settings file changes nothing; a key this version
 * does not know is skipped; a value of the wrong type or an unknown choice is skipped; a number is clamped into its range;
 * languages that this version has no layout for are left out; a file nested deeper than a settings file is not read at all.
 * Restoring makes the settings what they were when the file was saved: a setting the file does not mention goes back to its
 * default, except the privacy switches ([KEEP_WHEN_MISSING]), which a file can set but never loosen by leaving them out. The
 * language the keyboard opens in is always one of the languages in use.
 *
 * Which keys are numbers and which are choices is written out below, not found by reflection (the release build shrinks the
 * classes). The keys of [NOT_SAVED] are left out on purpose. Every other key of [KaonPrefs.Keys.ALL] is a switch; SettingsBackupTest checks this against [KaonPrefs.Defaults],
 * so a new setting that is not a switch fails the test until it is added here.
 */
object SettingsBackup {

    const val FORMAT = "kaon-settings"

    /**
     * The file's version. 1: 0.1.14 to 0.1.16, whose toolbar had no choice of buttons. 2: `toolbar_items` exists (a file
     * without it means the default buttons). A version 1 file is restored as an upgrade from that version would leave it (see
     * [restore]).
     */
    const val VERSION = 2

    /** The first version of the file that knows `toolbar_items`. */
    const val TOOLBAR_ITEMS_SINCE = 2

    /** The name the file picker suggests. */
    const val FILE_NAME = "kaon-settings.json"

    /** A settings file is a few kilobytes; anything far bigger is not one. */
    const val MAX_BYTES = 256 * 1024

    private val K = KaonPrefs.Keys

    /** The settings that are whole numbers, with the range each is clamped into (the same as their properties in [KaonPrefs]). */
    val NUMBERS: Map<String, IntRange> = mapOf(
        K.VIBRATION_STRENGTH to 0..100,
        K.SOUND_VOLUME to 0..100,
        K.KEY_HEIGHT_PERCENT to KaonPrefs.MIN_KEY_HEIGHT..KaonPrefs.MAX_KEY_HEIGHT,
        K.LONG_PRESS_DELAY_MS to 150..1000,
        K.PHOTO_DIM to KaonPrefs.MIN_PHOTO_DIM..KaonPrefs.MAX_PHOTO_DIM,
        K.KEY_LABEL_SIZE to KaonPrefs.MIN_LABEL_SIZE..KaonPrefs.MAX_LABEL_SIZE,
    )

    /** The settings that are one of a few choices, with every choice. */
    val CHOICES: Map<String, Set<String>> = mapOf(
        K.THEME_MODE to ThemeMode.entries.map { it.id }.toSet(),
        K.ONE_HANDED_SIDE to setOf("left", "right"),
        K.BIG_SCREEN_WIDTH to BigScreenWidth.entries.map { it.id }.toSet(),
        K.SPLIT_KEYBOARD to SplitMode.entries.map { it.id }.toSet(),
        K.SPLIT_GAP to SplitGap.entries.map { it.id }.toSet(),
        K.GESTURE_SENSITIVITY to GestureSensitivity.entries.map { it.id }.toSet(),
        K.KEY_CORNERS to KeyCorners.entries.map { it.id }.toSet(),
        K.KEY_GAP to KeyGap.entries.map { it.id }.toSet(),
        K.PHOTO_BLUR to PhotoBlur.entries.map { it.id }.toSet(),
        K.LIGHT_MODE to LightMode.entries.map { it.id }.toSet(),
        K.CLIPBOARD_HISTORY_KEEP to io.github.namanwtf.kaon.ime.ClipHistoryRules.KEEP_CHOICES.toSet(),
        K.VOICE_HINDI_SCRIPT to setOf(KaonPrefs.Defaults.VOICE_SCRIPT_LATIN, KaonPrefs.Defaults.VOICE_SCRIPT_DEVANAGARI),
    )

    /** The other text settings, each checked on its own: the languages, the keyboard theme and the toolbar's buttons. */
    val TEXTS: Set<String> = setOf(K.ENABLED_LAYOUTS, K.CURRENT_LAYOUT, K.KEYBOARD_THEME, K.TOOLBAR_ITEMS)

    /**
     * The privacy switches ("Never learn", what Kaon learns, the copied-text chip, working before the first unlock, the spell
     * checker's learned words): a file that does not mention one leaves it as it is, so an old or hand-made file never turns
     * learning back on.
     */
    val KEEP_WHEN_MISSING: Set<String> = setOf(
        K.INCOGNITO_FORCE, K.LEARN_TOUCH, K.LEARN_CORRECTIONS, K.LEARN_NAMES, K.LEARN_PERSONAL, K.CLIPBOARD_SUGGEST,
        K.WORK_BEFORE_UNLOCK, K.SPELL_ACCEPT_LEARNED, K.CLIPBOARD_HISTORY,
    )

    /**
     * Switches a restore never turns on: "Record my swipes to improve swipe typing" (it keeps the shape of swiped words on the
     * phone: only a tap in its own settings turns it on). A file that has it on leaves it as it is (counted as skipped); a file
     * that has it off, or does not mention it, turns it off.
     */
    val NEVER_RESTORED_ON: Set<String> = setOf(K.SWIPE_RECORD)

    /**
     * Keys of [KaonPrefs.Keys.ALL] that are never written to a file and never read from one: where the floating keyboard is
     * and how big. They are in this phone's screen's terms and mean nothing on another screen, and they are not a choice made
     * in the settings but where a finger left the panel. A restore leaves them as they are (and skips them in a file). The
     * app language too: it names a translation that is a download of this phone, and Android keeps its own copy of it.
     */
    val NOT_SAVED: Set<String> = setOf(K.FLOATING_PLACE, K.UI_LANGUAGE)

    /** A settings file is two objects deep; anything deeper is not one (and is not handed to the parser). */
    private const val MAX_DEPTH = 4

    /** What a restore did. */
    sealed class Result {
        /**
         * [applied] settings were taken from the file, [skipped] of its entries were not (unknown, wrong type or not usable
         * here). [openLanguageMoved]: the file's open language is not one of the languages in use after the restore, so the
         * keyboard opens in the first of them instead (not counted in [skipped]).
         */
        data class Restored(val applied: Int, val skipped: Int, val openLanguageMoved: Boolean = false) : Result()

        /** The file is not a Kaon settings file (or not readable as one); nothing changed. */
        data object NotSettings : Result()
    }

    /** The settings stored in [prefs] (settings left at their default are not stored, and not written) as the file's text. */
    fun save(prefs: SharedPreferences): String {
        val stored = prefs.all
        val settings = JSONObject()
        for (key in KaonPrefs.Keys.ALL.sorted()) {
            val value = stored[key] ?: continue
            // only what a restore would accept, so a file always restores as it was saved. The photo theme is named (a restore
            // then keeps the theme in use) though the photo is not in the file
            if (key == K.KEYBOARD_THEME && value == ThemeGallery.PHOTO) settings.put(key, value)
            else check(key, value, layouts = null)?.let { settings.put(key, it) }
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("settings", settings)
            .toString(2) + "\n"
    }

    fun save(prefs: SharedPreferences, out: OutputStream): Int {
        val text = save(prefs)
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
        return JSONObject(text).getJSONObject("settings").length()
    }

    /**
     * Restores the settings from a file's [text] into [prefs], in one edit. [layouts] are the language layouts this version
     * has; a language of the file that is not among them is left out.
     *
     * A file from before `toolbar_items` (its "version" below [TOOLBAR_ITEMS_SINCE]) that has the toolbar switch, on or off,
     * gets the two buttons of that toolbar (Emoji, then Settings), as [KaonPrefs.migrate] gives a user upgrading from it. The
     * settings restored are this version's, so [KaonPrefs.PREFS_VERSION] is set: nothing in them is upgraded again.
     */
    fun restore(text: String, prefs: SharedPreferences, layouts: Set<String>): Result {
        if (tooDeep(text)) return Result.NotSettings
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return Result.NotSettings
        if (root.optString("format") != FORMAT) return Result.NotSettings
        val settings = root.optJSONObject("settings") ?: return Result.NotSettings

        val accepted = LinkedHashMap<String, Any>()
        var skipped = 0
        val names = settings.keys()
        while (names.hasNext()) {
            val key = names.next()
            val value = if (key in KaonPrefs.Keys.ALL) check(key, settings.opt(key), layouts) else null
            if (value == null) skipped++ else accepted[key] = value
        }
        // a switch only its own settings turn on stays as it is when the file has it on
        val leftAsIs = NEVER_RESTORED_ON.filter { accepted[it] == true }.toSet()
        for (key in leftAsIs) accepted.remove(key)
        skipped += leftAsIs.size
        // the language the keyboard opens in must be one of the languages in use once restored (the file's, or the default)
        val enabled = ((accepted[K.ENABLED_LAYOUTS] as? String) ?: KaonPrefs.Defaults.ENABLED_LAYOUTS).split(',')
        val current = accepted[K.CURRENT_LAYOUT] as? String
        val moved = current != null && current !in enabled
        if (moved) accepted.remove(K.CURRENT_LAYOUT)
        val applied = accepted.size
        if (((accepted[K.CURRENT_LAYOUT] as? String) ?: KaonPrefs.Defaults.CURRENT_LAYOUT) !in enabled) accepted[K.CURRENT_LAYOUT] = enabled.first()
        // a file from a toolbar without a choice of buttons keeps that toolbar's two
        if (root.optInt("version", 1) < TOOLBAR_ITEMS_SINCE && K.TOOLBAR_BUTTON in accepted && !settings.has(K.TOOLBAR_ITEMS)) {
            accepted[K.TOOLBAR_ITEMS] = ToolbarChoice.format(ToolbarChoice.CLASSIC)
        }

        val editor = prefs.edit()
        for (key in KaonPrefs.Keys.ALL) {
            when (val v = accepted[key]) {
                is Boolean -> editor.putBoolean(key, v)
                is Int -> editor.putInt(key, v)
                is String -> editor.putString(key, v)
                // not in the file: back to the default, so the settings are as they were saved. The exceptions: a privacy
                // switch stays as it is, and so does a theme photo (the file never names one, so the theme in use stays)
                // where the floating keyboard is stays where it is (NOT_SAVED)
                null -> if (key !in KEEP_WHEN_MISSING && key !in NOT_SAVED && key !in leftAsIs && !(key == K.KEYBOARD_THEME && skippedPhoto(settings))) editor.remove(key)
            }
        }
        editor.putInt(KaonPrefs.PREFS_VERSION, KaonPrefs.CURRENT_PREFS_VERSION)
        editor.apply()
        return Result.Restored(applied, skipped, moved)
    }

    /**
     * Whether [text] nests arrays or objects deeper than [MAX_DEPTH], as no settings file does. Brackets inside strings do not
     * count; a string is quoted with " or with ' (the parser takes both), ends only at its own quote, and \ escapes the next
     * character in either.
     */
    internal fun tooDeep(text: String): Boolean {
        var depth = 0
        var quote = '\u0000' // the quote of the string we are in, or 0 outside strings
        var escaped = false
        for (c in text) {
            when {
                escaped -> escaped = false
                quote != '\u0000' -> if (c == '\\') escaped = true else if (c == quote) quote = '\u0000'
                c == '"' || c == '\'' -> quote = c
                c == '{' || c == '[' -> if (++depth > MAX_DEPTH) return true
                c == '}' || c == ']' -> depth--
            }
        }
        return false
    }

    fun restore(input: InputStream, prefs: SharedPreferences, layouts: Set<String>): Result {
        val text = read(input) ?: return Result.NotSettings
        return restore(text, prefs, layouts)
    }

    /** A file's text, or null when it is far bigger than a settings file. */
    fun read(input: InputStream): String? {
        val bytes = input.readNBytesCompat(MAX_BYTES + 1)
        if (bytes.size > MAX_BYTES) return null
        return String(bytes, Charsets.UTF_8)
    }

    /** Whether [text] is a Kaon settings file (checked before asking whether to restore it; nothing changes). */
    fun isSettings(text: String): Boolean {
        if (tooDeep(text)) return false
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return false
        return root.optString("format") == FORMAT && root.optJSONObject("settings") != null
    }

    private fun skippedPhoto(settings: JSONObject) = settings.optString(K.KEYBOARD_THEME) == ThemeGallery.PHOTO

    /**
     * [value] as it is stored for [key], or null when it is not a usable value: a switch must be true or false, a number a
     * whole number (clamped into its range), a choice one of its choices. [layouts] null accepts every layout (saving).
     */
    internal fun check(key: String, value: Any?, layouts: Set<String>?): Any? = when (key) {
        in NOT_SAVED -> null // never in a file, either way
        in NUMBERS -> (value as? Number)?.takeIf { it.toDouble().let { d -> !d.isNaN() && d == Math.floor(d) } }
            ?.toDouble()?.coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble())?.toInt()
            ?.coerceIn(NUMBERS.getValue(key))
        in CHOICES -> (value as? String)?.takeIf { it in CHOICES.getValue(key) }
        K.ENABLED_LAYOUTS -> (value as? String)?.split(',')?.map { it.trim() }
            ?.filter { it.isNotEmpty() && (layouts == null || it in layouts) }?.distinct()
            ?.takeIf { it.isNotEmpty() }?.joinToString(",")
        K.CURRENT_LAYOUT -> (value as? String)?.takeIf { it.isNotEmpty() && (layouts == null || it in layouts) }
        // "" is the default look; the photo theme is never saved or restored (the photo is not in the file)
        K.KEYBOARD_THEME -> (value as? String)?.takeIf { it.isEmpty() || (it != ThemeGallery.PHOTO && ThemeGallery.byId(it) != null) }
        // the buttons this version has, in the file's order ("" or "," is an empty toolbar); a button it does not have is left
        // out, and a file naming only such buttons (a newer version's) is skipped: the default buttons, not an empty toolbar
        K.TOOLBAR_ITEMS -> (value as? String)?.let { v ->
            val items = ToolbarChoice.parse(v)
            if (items.isEmpty() && v.any { it != ',' && !it.isWhitespace() }) null else ToolbarChoice.format(items)
        }
        // "Keep a clipboard history" is only ever turned on by the user's own tap: a file may turn it off, never on (nor is it
        // written on)
        K.CLIPBOARD_HISTORY -> (value as? Boolean)?.takeIf { !it }
        else -> value as? Boolean
    }

    private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
