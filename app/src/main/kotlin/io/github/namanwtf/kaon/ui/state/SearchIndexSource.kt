package io.github.namanwtf.kaon.ui.state

import android.content.Context
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Builds the search index the first time search is opened, off the main thread, and keeps it for the rest of the visit. Nothing
 * of it runs when the settings start ([build] is not called before [load] is). The index is made of the registry
 * ([SettingsRegistry]) plus one item per language layout (so that "french" finds the language list).
 */
class SearchIndexSource(private val build: () -> SettingsIndex) {
    @Volatile
    var ready: SettingsIndex? = null
        private set

    suspend fun load(): SettingsIndex = ready ?: withContext(Dispatchers.Default) { build() }.also { ready = it }

    companion object {
        /** The index for a phone: [voiceAvailable] says whether voice typing is offered; the rest of the phone is read from [context]. */
        fun forContext(context: Context, voiceAvailable: Boolean): SearchIndexSource {
            val app = context.applicationContext
            // the texts of the screens (the settings' own resources: in the user's language when a translation is on the phone,
            // docs/TRANSLATIONS.md); a translation's synonyms are searched together with the English ones
            val res = context.resources
            val english = (res as? io.github.namanwtf.kaon.langpacks.UiResources)?.base
            return SearchIndexSource {
                val layouts = runCatching { io.github.namanwtf.kaon.keyboard.custom.UserLayouts.repository(app).languages() }.getOrDefault(emptyList())
                val synonyms = if (english == null) emptySet() else SettingsRegistry.entries.mapNotNull { it.keywords }.toHashSet()
                val text: (Int) -> String = { id -> if (english != null && id in synonyms) res.getString(id) + "," + english.getString(id) else res.getString(id) }
                buildIndex(SettingsRegistry.entries, text, SearchEnv(android.os.Build.VERSION.SDK_INT, voiceAvailable, app), layouts)
            }
        }

        /** The same without a [Context], for tests: [layouts] are (id, display name) pairs. */
        fun buildIndex(
            entries: List<SettingEntry>,
            text: (Int) -> String,
            sdk: Int,
            voiceAvailable: Boolean,
            layouts: List<Pair<String, String>>,
        ): SettingsIndex = buildIndex(entries, text, SearchEnv(sdk, voiceAvailable), layouts)

        fun buildIndex(
            entries: List<SettingEntry>,
            text: (Int) -> String,
            env: SearchEnv,
            layouts: List<Pair<String, String>>,
        ): SettingsIndex {
            val items = SettingsIndex.resolve(entries, text) { it.available(env) }.toMutableList()
            for ((id, name) in layouts) {
                // A layout is found by its own name and by what the language is called in English and in the phone's language
                // ("french" finds "Français"). The generic words ("language", "layout") belong to the Languages entry: a list of
                // thirty near-identical layouts must not answer them.
                items += SearchItem(
                    id = "layout.$id",
                    route = Route.LANGUAGES,
                    title = name,
                    summary = null,
                    keywords = layoutWords(id),
                    anchor = name,
                    kind = SettingEntry.Kind.SETTING,
                )
            }
            return SettingsIndex(items)
        }

        /**
         * Other names of a layout: its language in English and in the phone's own language (from the language part of the
         * layout id: `fr_azerty` is French), and the layout scheme (`azerty`, `qwertz`, `dvorak` ...).
         */
        fun layoutWords(layoutId: String, ui: Locale = Locale.getDefault()): List<String> {
            val words = LinkedHashSet<String>()
            val language = layoutId.substringBefore('_')
            val locale = Locale.forLanguageTag(language)
            if (language.length in 2..3 && locale.language.isNotEmpty()) {
                for (display in listOf(Locale.ENGLISH, ui)) {
                    val name = locale.getDisplayLanguage(display).lowercase(display)
                    if (name.isNotBlank() && name != language) words += name
                }
            }
            val scheme = layoutId.substringAfter('_', "")
            if (scheme.length >= 3) words += scheme
            return words.toList()
        }
    }
}
