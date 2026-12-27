package io.github.namanwtf.kaon.langpacks

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.text.TextUtils
import android.util.SparseArray
import android.view.View
import io.github.namanwtf.kaon.Edition
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import java.util.Locale

/**
 * "Kaon in <language>" (docs/TRANSLATIONS.md): the texts of Kaon's own screens and keyboard in the user's language. They are
 * never in the APK (Android stores string resources uncompressed: every language there would cost every phone 150 to 500 KB);
 * each language is a download of its own, on a tap (Settings, Languages, or the offer on Home), into `no_backup/uipacks/`,
 * pinned by `assets/uipacks.tsv` and its own release (`ui-translations-N`), downloaded by the settings
 * (`updates/LanguagePacksController.ui`). Nothing here goes online.
 *
 * The texts reach the screens through [resources]: the settings, the voice setup and the keyboard hand Android's resources
 * to it, and while a translation of the language in use is on the phone they get [UiResources], which answers every text
 * the table has and leaves everything else (every text it lacks, every picture, colour and size) to Android's own. With no
 * translation on the phone, English in use, or before the first unlock, they get Android's resources themselves: Kaon is
 * exactly as before. Which language: Android's (the phone's, or on Android 13 and later Kaon's own per-app language), unless
 * an older Android was told otherwise in Settings, Languages, App language ([KaonPrefs.uiLanguage]).
 */
object UiPacks {
    const val FOLDER = "uipacks"

    fun folder(context: Context): File = File(AppStorage.noBackupFilesDir(context), FOLDER)

    @Volatile
    private var catalogRead: LanguagePackCatalog? = null

    /** The catalog in the APK (read once, a few kilobytes). */
    fun catalog(context: Context): LanguagePackCatalog = catalogRead ?: synchronized(this) {
        catalogRead ?: (context.applicationContext ?: context).assets.open(PackFlavor.UI.asset)
            .use { LanguagePackCatalog.parse(it, PackFlavor.UI) }
            .also { catalogRead = it }
    }

    fun store(context: Context): LanguagePackStore = LanguagePackStore(folder(context), catalog(context))

    /** Counts the downloads, deletions and choices of this process: the keyboard builds its views again when it changed. */
    @Volatile
    var version = 0
        private set

    /** Told of every change (the settings on screen, which then show it): on whatever thread made the change. */
    @Volatile
    var onChange: (() -> Unit)? = null

    /** A translation came or went (its download, its deletion), or the app language was chosen. */
    fun changed() {
        chosenRead = null
        picked = null
        version++
        onChange?.invoke()
    }

    // ---- which language ----

    private val TRADITIONAL = setOf("TW", "HK", "MO")

    /** The translation of [locale]'s language in [catalog], or null: English, a language without one, Traditional Chinese. */
    fun packOf(locale: Locale, catalog: LanguagePackCatalog): String? {
        val lang = languageOf(locale)
        if (lang == "en" || lang.isEmpty()) return null
        if (lang == "zh" && (locale.script == "Hant" || (locale.script.isEmpty() && locale.country in TRADITIONAL))) return null
        return catalog.pack(lang)?.id
    }

    /** The language of [locale] as a translation names it: `he`, `id`, `yi` (Java's old codes `iw`, `in`, `ji` too). */
    fun languageOf(locale: Locale): String = locale.toLanguageTag().substringBefore('-').lowercase(Locale.ROOT).let { if (it == "und") "" else it }

    /** The phone's own language (Android's, whatever Kaon's language is). */
    fun phoneLocale(context: Context): Locale {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { context.getSystemService(LocaleManager::class.java)?.systemLocales?.get(0) }.getOrNull()?.let { return it }
        }
        return Resources.getSystem().configuration.locales.get(0) ?: Locale.getDefault()
    }

    /**
     * The app language: "" the phone's, "en" English, or a language (a translation's id, or one Android was set to that has
     * none). On Android 13 and later Android's per-app language (Settings, Apps, Kaon, Language) is the answer.
     */
    fun choice(context: Context): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val list = runCatching { context.getSystemService(LocaleManager::class.java)?.applicationLocales }.getOrNull()
            return if (list == null || list.isEmpty) "" else languageOf(list.get(0))
        }
        return KaonPrefs.from(context).uiLanguage
    }

    /** Sets the app language ([choice]): on Android 13 and later Android's per-app language too (which restarts the screens). */
    fun choose(context: Context, id: String) {
        KaonPrefs.from(context).uiLanguage = id
        if (Build.VERSION.SDK_INT >= 33) {
            val tag = if (id.isEmpty()) null else catalog(context).pack(id)?.layouts?.firstOrNull() ?: id
            runCatching {
                context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                    if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            }
            // Android restarts the screens and the keyboard with the new language itself
            return
        }
        changed()
    }

    /**
     * The translation Home offers, or null: the language Kaon's texts follow (the phone's, or one chosen in Android's settings
     * for Kaon) when Kaon has a translation of it that is not on the phone. Nothing is read for English (one comparison).
     */
    fun offerFor(context: Context): String? {
        val c = choice(context)
        if (c == "en") return null
        val locale = if (c.isEmpty()) phoneLocale(context) else Locale.forLanguageTag(c)
        if (languageOf(locale) == "en" || !AppStorage.isUnlocked(context)) return null
        return runCatching { packOf(locale, catalog(context))?.takeIf { !store(context).installed(it) } }.getOrNull()
    }

    /** The language's own name ("Español", "Deutsch", "中文 (简体)"): what Kaon calls a translation everywhere. */
    fun nameOf(tag: String): String {
        val l = Locale.forLanguageTag(tag)
        val name = l.getDisplayName(l)
        return if (name.isBlank() || name == tag) tag else name.replaceFirstChar { it.titlecase(l) }
    }

    // ---- the texts ----

    /** The app language of an Android before 13, read once (null before the first unlock, and then not kept). */
    @Volatile
    private var chosenRead: String? = null

    private fun chosen(context: Context): String? {
        if (Build.VERSION.SDK_INT >= 33) return ""
        chosenRead?.let { return it }
        if (!AppStorage.isUnlocked(context)) return null
        return (AppStorage.prefs(context, KaonPrefs.FILE_NAME).getString(KaonPrefs.Keys.UI_LANGUAGE, "") ?: "").also { chosenRead = it }
    }

    /** What [table] last answered: for which language, choice and [version]. */
    private class Pick(val locale: Locale, val chosen: String, val version: Int, val table: UiTable?)

    @Volatile
    private var picked: Pick? = null

    /**
     * The resources Kaon's screens and keyboard use: [base] itself, or [held] when it still fits, or a new [UiResources] over
     * [base] when a translation of the language in use is on the phone. Called by the getResources() of the settings, the voice
     * setup and the keyboard, so it is quick: one comparison for English, a few for anyone else. Never fails: anything wrong
     * with a translation is English.
     */
    fun resources(context: Context, base: Resources, held: Resources?): Resources {
        val table = try {
            table(context, base.configuration)
        } catch (_: Exception) {
            null
        } ?: return base
        if (held is UiResources && held.table === table && held.base === base && held.config == base.configuration) return held
        return UiResources(base, table)
    }

    private fun table(context: Context, config: Configuration): UiTable? {
        val chosen = chosen(context) ?: return null
        if (chosen == "en") return null
        val locale = if (chosen.isEmpty()) config.locales.get(0) ?: return null else Locale.forLanguageTag(chosen)
        val p = picked
        if (p != null && p.version == version && p.chosen == chosen && p.locale == locale) return p.table
        if (languageOf(locale) == "en") {
            picked = Pick(locale, chosen, version, null)
            return null
        }
        synchronized(this) {
            val v = version
            // nothing of the storage before the first unlock (the keyboard is built again after it)
            if (!AppStorage.isUnlocked(context)) return null
            val catalog = catalog(context)
            val id = if (chosen.isEmpty()) packOf(locale, catalog) else catalog.pack(chosen)?.id
            val table = id?.let { read(context, catalog, it) }
            picked = Pick(locale, chosen, v, table)
            return table
        }
    }

    /** The translation [id] when it is on the phone, verified against its pin; read whole (a few milliseconds, once). */
    private fun read(context: Context, catalog: LanguagePackCatalog, id: String): UiTable? {
        val store = LanguagePackStore(folder(context), catalog)
        val file = catalog.pack(id)?.files?.firstOrNull()?.takeIf(store::inPlace) ?: return null
        val tag = catalog.pack(id)?.layouts?.firstOrNull() ?: id
        return runCatching { UiTable.read(File(store.root, file.localName).readText(), id, tag) }.getOrNull()
    }
}

/**
 * One translation: Kaon's texts by resource name, as the pack holds them (docs/TRANSLATIONS.md, tools/i18n/translations.py):
 * a first line `kaon-ui<TAB>1<TAB><id>`, then `name<TAB>text` lines, a plural's forms as `name#one` ..., the offline edition's
 * words as `offline:name` (empty: not translated, English).
 */
class UiTable(val id: String, tag: String, private val texts: Map<String, String>) {
    val locale: Locale = Locale.forLanguageTag(tag)

    /** Arabic, Persian, Urdu, Hebrew: the screens are mirrored. */
    val rtl: Boolean = TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL

    val size: Int get() = texts.size

    private val rules by lazy { android.icu.text.PluralRules.forLocale(locale) }

    /** The text [name] in this language, or null (English: not translated). The offline edition's own words come first. */
    fun text(name: String): String? {
        if (Edition.OFFLINE) texts["offline:$name"]?.let { return it.ifEmpty { null } }
        return texts[name]
    }

    /** The form of the plural [name] for [quantity] in this language (its `other` if it lacks that form), or null. */
    fun plural(name: String, quantity: Int): String? {
        val form = runCatching { rules.select(quantity.toDouble()) }.getOrDefault("other")
        if (Edition.OFFLINE && texts.containsKey("offline:$name#other")) {
            return (texts["offline:$name#$form"] ?: texts["offline:$name#other"])?.ifEmpty { null }
        }
        return texts["$name#$form"] ?: texts["$name#other"]
    }

    companion object {
        const val FORMAT = "kaon-ui\t1\t"

        /** Reads a pack's text; anything that is not a table of the translation [id] fails. */
        fun read(text: String, id: String, tag: String = id): UiTable {
            val lines = text.split('\n')
            require(lines.first() == FORMAT + id) { "not the table of $id" }
            val map = HashMap<String, String>(lines.size * 4 / 3 + 1)
            for (i in 1 until lines.size) {
                val line = lines[i]
                if (line.isEmpty()) continue
                val tab = line.indexOf('\t')
                require(tab > 0) { "line ${i + 1} has no text" }
                map[line.substring(0, tab)] = unescape(line, tab + 1)
            }
            return UiTable(id, tag, map)
        }

        private fun unescape(line: String, from: Int): String {
            if (line.indexOf('\\', from) < 0) return line.substring(from)
            val sb = StringBuilder(line.length - from)
            var i = from
            while (i < line.length) {
                val c = line[i]
                if (c == '\\' && i + 1 < line.length) {
                    sb.append(when (val n = line[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> n })
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
    }
}

/**
 * Android's resources with Kaon's texts in [table]'s language: a text the table has comes from it, everything else from the
 * resources themselves (English for a text not translated yet). Only Kaon's own texts (never Android's or a library's).
 */
@Suppress("DEPRECATION")
class UiResources(val base: Resources, val table: UiTable) : Resources(base.assets, base.displayMetrics, base.configuration) {
    /** The configuration this was made for: a different one (a rotation, a fold, another language) makes a new one. */
    val config = Configuration(base.configuration)

    /** The screens' direction: [table]'s, whatever Android's language is. */
    val rtl: Boolean get() = table.rtl

    private val found = SparseArray<String>()

    private fun lookup(id: Int): String? {
        // Kaon's own resources only (package 0x7f)
        if (id ushr 24 != 0x7f) return null
        synchronized(found) { found.get(id) }?.let { return it.ifEmpty { null } }
        val text = try {
            table.text(base.getResourceEntryName(id))
        } catch (_: Exception) {
            null
        }
        synchronized(found) { found.put(id, text.orEmpty()) }
        return text
    }

    override fun getText(id: Int): CharSequence = lookup(id) ?: super.getText(id)

    override fun getText(id: Int, def: CharSequence?): CharSequence? = lookup(id) ?: super.getText(id, def)

    override fun getQuantityText(id: Int, quantity: Int): CharSequence {
        if (id ushr 24 == 0x7f) {
            try {
                table.plural(base.getResourceEntryName(id), quantity)?.let { return it }
            } catch (_: Exception) {
            }
        }
        return super.getQuantityText(id, quantity)
    }
}
