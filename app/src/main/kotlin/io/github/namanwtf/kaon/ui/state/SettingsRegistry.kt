package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.registry.aboutSettings
import io.github.namanwtf.kaon.ui.state.registry.appearanceSettings
import io.github.namanwtf.kaon.ui.state.registry.comfortSettings
import io.github.namanwtf.kaon.ui.state.registry.emojiSettings
import io.github.namanwtf.kaon.ui.state.registry.gesturesSettings
import io.github.namanwtf.kaon.ui.state.registry.languagesSettings
import io.github.namanwtf.kaon.ui.state.registry.layoutEditorSettings
import io.github.namanwtf.kaon.ui.state.registry.learnedSettings
import io.github.namanwtf.kaon.ui.state.registry.pageEntries
import io.github.namanwtf.kaon.ui.state.registry.privacySettings
import io.github.namanwtf.kaon.ui.state.registry.shortcutsSettings
import io.github.namanwtf.kaon.ui.state.registry.splitSettings
import io.github.namanwtf.kaon.ui.state.registry.statsSettings
import io.github.namanwtf.kaon.ui.state.registry.styleSettings
import io.github.namanwtf.kaon.ui.state.registry.themeSettings
import io.github.namanwtf.kaon.ui.state.registry.translationSettings
import io.github.namanwtf.kaon.ui.state.registry.stickerSettings
import io.github.namanwtf.kaon.ui.state.registry.writingSettings
import io.github.namanwtf.kaon.ui.state.registry.typingSettings
import io.github.namanwtf.kaon.ui.state.registry.updatesSettings
import io.github.namanwtf.kaon.ui.state.registry.voiceSettings

/**
 * THE list of everything the settings can do, in one place. Settings search is built from it, the "jump to the setting" feature
 * uses it, and tests check it against [KaonPrefs.Keys.ALL], against [UiPrefs] and against what the screens really show, so
 * that a setting can neither be missing from search nor be listed twice.
 *
 * ## Adding a setting (the whole recipe)
 * 1. Build the row on its screen as usual (`PrefSwitchRow`, `SliderRow`, `SwitchRow`, `ActionRow`).
 * 2. Add ONE line to the registry file of your feature, `ui/state/registry/<Feature>Entries.kt` (a new small file for a new
 *    feature; a screen's existing file for a row on an existing screen), every argument by name:
 *    `setting(id = "area.name", route = Route.APPEARANCE, title = R.string.ui_title, summary = R.string.ui_summary, keywords = R.string.ui_kw_name, key = KaonPrefs.Keys.NAME)`
 * 3. Add its synonyms to `res/values/strings_search_<feature>.xml` (`ui_kw_name`, comma separated, lower case). A new feature file
 *    is listed once in [entries] below, in the slot with its name.
 *
 * `title` must be the text the row itself shows: the jump to the setting finds the row by that text. A setting whose control is
 * only visible while another switch is on says so with `revealedBy`; one inside a collapsible group says so with `group`; one
 * that not every phone has says so with `available = { env -> ... }`. Two branches that add settings touch different files, and
 * different slots of [entries], so they merge without conflicts.
 */
object SettingsRegistry {

    /** Every entry, in the order of the screens. Built when search is first opened, never at start-up. */
    val entries: List<SettingEntry> by lazy {
        listOf(
            pageEntries,
            typingSettings,
            gesturesSettings,
            appearanceSettings,
            languagesSettings,
            voiceSettings,
            privacySettings,
            updatesSettings,
            aboutSettings,
            // One slot per feature that adds rows. Replace the comment of your slot with `yourFeatureSettings,`; the comment
            // lines between the slots are there so that two features changing their own slot never touch adjacent lines.
            splitSettings,
            //
            emojiSettings,
            //
            statsSettings,
            //
            learnedSettings,
            //
            styleSettings,
            //
            themeSettings,
            //
            comfortSettings,
            //
            shortcutsSettings,
            //
            translationSettings,
            //
            layoutEditorSettings,
            //
            writingSettings,
            //
            stickerSettings,
        ).flatten()
    }

    /** Preference keys that are state of the app, not settings: they have no row and are not searchable. */
    val notSettings: Set<String> = setOf(UiPrefs.KEY_ONBOARDING_DONE)

    fun byId(id: String): SettingEntry? = entries.firstOrNull { it.id == id }
}
