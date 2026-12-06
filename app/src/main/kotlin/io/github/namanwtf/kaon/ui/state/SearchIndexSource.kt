package io.github.namanwtf.kaon.ui.state

import android.content.Context
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Builds the search index the first time search is opened, off the main thread, and keeps it for the rest of the visit. Nothing
 * of it runs when the settings start. The index is made of the registry ([SettingsRegistry]) plus one item per language layout
 * (so that "french" finds the language list).
 */
class SearchIndexSource(private val build: () -> SettingsIndex) {
    @Volatile
    var ready: SettingsIndex? = null
        private set

    suspend fun load(): SettingsIndex = ready ?: withContext(Dispatchers.Default) { build() }.also { ready = it }

    companion object {
        /** The index for a phone: [sdk] decides whether Material You colours exist, [voiceAvailable] whether voice typing is offered. */
        fun forContext(context: Context, voiceAvailable: Boolean): SearchIndexSource {
            val app = context.applicationContext
            return SearchIndexSource {
                val layouts = runCatching { LayoutRepository(AssetLayoutSource(app.assets)).languages() }.getOrDefault(emptyList())
                buildIndex(SettingsRegistry.entries, { app.getString(it) }, android.os.Build.VERSION.SDK_INT, voiceAvailable, layouts)
            }
        }

        /** The same without Android types, for tests: [layouts] are (id, display name) pairs. */
        fun buildIndex(
            entries: List<SettingEntry>,
            text: (Int) -> String,
            sdk: Int,
            voiceAvailable: Boolean,
            layouts: List<Pair<String, String>>,
        ): SettingsIndex {
            val items = SettingsIndex.resolve(entries, text) { r ->
                when (r) {
                    SettingEntry.Requirement.NONE -> true
                    SettingEntry.Requirement.DYNAMIC_COLOUR -> sdk >= UiThemeSpec.DYNAMIC_MIN_SDK
                    SettingEntry.Requirement.VOICE_ADDON -> voiceAvailable
                }
            }.toMutableList()
            val layoutWords = SettingsIndex.splitKeywords(text(R.string.ui_kw_layout))
            for ((id, name) in layouts) {
                items += SearchItem(
                    id = "layout.$id",
                    route = Route.LANGUAGES,
                    title = name,
                    summary = null,
                    keywords = layoutWords,
                    anchor = name,
                    kind = SettingEntry.Kind.SETTING,
                )
            }
            return SettingsIndex(items)
        }
    }
}
