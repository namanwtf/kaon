package io.github.namanwtf.kaon.ime

import android.content.Context
import android.content.SharedPreferences
import io.github.namanwtf.kaon.settings.KaonPrefs

/**
 * "Remember the language for each app" (off by default): the layout the user last switched to in each app, so that the
 * keyboard opens in it the next time a field of that app starts.
 *
 * What is kept: an app's package name and a layout id ("com.example.chat" and "hi_latn_qwerty"), nothing else: no text, no
 * field, no time. It is stored in the app's own private storage (a small preferences file of its own, never backed up:
 * the app sets allowBackup="false"), at most [MAX_APPS] apps, the least recently switched forgotten first. It is shown and
 * deleted from Settings, Languages, and forgotten whenever the switch goes off (by hand, by a restored settings file or by
 * resetting the settings, see [forgetIfOff]) and with "Forget everything Kaon has learned". While the switch is off the
 * keyboard does not open this file at all. Nothing is remembered or applied in incognito fields (the app's or "Never learn"), in password fields, or for
 * Kaon's own settings.
 */
class AppLanguages(private val prefs: SharedPreferences) {

    // package -> layout id, least recent first. Read from the preferences each time (a few hundred bytes, once per field), so
    // the keyboard and the settings, which hold an instance each, never disagree.
    private fun map(): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        val raw = prefs.getString(KEY, null).orEmpty()
        for (line in raw.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val pkg = line.substring(0, tab)
            val layout = line.substring(tab + 1)
            if (validPackage(pkg) && validLayout(layout)) m[pkg] = layout
        }
        return m
    }

    /** The layout last used in [pkg], or null. */
    fun languageFor(pkg: String?): String? = if (pkg == null) null else map()[pkg]

    /** [pkg] was last used with [layoutId]. */
    fun remember(pkg: String?, layoutId: String) {
        if (pkg == null || !validPackage(pkg) || !validLayout(layoutId)) return
        val m = map()
        if (m[pkg] == layoutId && m.keys.lastOrNull() == pkg) return
        m.remove(pkg)
        m[pkg] = layoutId
        while (m.size > MAX_APPS) m.remove(m.keys.first())
        save(m)
    }

    fun forget(pkg: String) {
        val m = map()
        if (m.remove(pkg) != null) save(m)
    }

    /** Forgets every app. */
    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    /** How many apps are remembered. */
    fun count(): Int = map().size

    /** Every remembered app and its layout, most recently switched first (for the settings). */
    fun all(): List<Pair<String, String>> = map().entries.reversed().map { it.key to it.value }

    private fun save(m: Map<String, String>) {
        prefs.edit().putString(KEY, m.entries.joinToString("\n") { it.key + "\t" + it.value }).apply()
    }

    companion object {
        const val FILE_NAME = "kaon_app_languages"
        private const val KEY = "apps"
        const val MAX_APPS = 200

        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*")
        private val LAYOUT = Regex("[a-z]{2,3}(_[a-z0-9]+)*")

        fun validPackage(p: String) = p.length <= 255 && PACKAGE.matches(p)
        fun validLayout(l: String) = l.length <= 40 && LAYOUT.matches(l)

        /**
         * Whether a field may use (and add to) the remembered languages: the switch is on, the app is known and not Kaon itself,
         * and the field is neither incognito (the app's flag or "Never learn") nor a password.
         */
        fun applies(enabled: Boolean, pkg: String?, ownPackage: String, incognito: Boolean, password: Boolean): Boolean =
            enabled && pkg != null && pkg != ownPackage && !incognito && !password

        /** The layout to switch to for an app: its remembered one, if that layout is still in use and is not already showing. */
        fun pick(remembered: String?, current: String, usable: Collection<String>): String? =
            remembered?.takeIf { it != current && it in usable }

        fun from(context: Context): AppLanguages =
            AppLanguages(context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

        /**
         * Forgets every app when "Remember the language for each app" is off. Called after everything that can turn it off:
         * the switch, a restored settings file and "Reset all settings", so the remembered apps never outlive the switch.
         */
        fun forgetIfOff(context: Context, prefs: KaonPrefs = KaonPrefs.from(context)) {
            if (prefs.rememberAppLanguage) return
            val stored = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            if (stored.contains(KEY)) stored.edit().remove(KEY).apply()
        }
    }
}
