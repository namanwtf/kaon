package io.github.namanwtf.kaon.ui

import androidx.annotation.StringRes
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SearchEnv
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import io.github.namanwtf.kaon.ui.state.UiPrefs
import kotlin.reflect.KMutableProperty1

/**
 * Every stored preference and the settings control that edits it: the screen it is on and the text that control (or its
 * heading) shows. It is derived from [SettingsRegistry], the one list of settings, so there is nothing to keep in step by
 * hand: [setUp] puts the prefs in the state in which the control is visible (some rows are revealed by another switch).
 * A preference key without a registry entry fails [PrefControlCoverageTest]; an entry whose control is not on its screen
 * fails the Robolectric check in [PrefControlsRenderTest].
 *
 * For the two preferences whose control is not one row with a title (the theme is three choices under a heading, the side is
 * two choices under a label) the table keeps what it always checked: the choice itself ([CONTROL_TEXT]). Whether the
 * heading or label that search scrolls to is on the screen is checked separately, for every entry.
 */
class PrefControl(
    val key: String,
    val route: Route,
    @StringRes val label: Int,
    val setUp: KaonPrefs.() -> Unit = {},
)

/** The text of the control itself where the registry's text is a heading or label above it (as the table always had it). */
val CONTROL_TEXT: Map<String, Int> = mapOf(
    KaonPrefs.Keys.THEME_MODE to R.string.ui_theme_dark,
    KaonPrefs.Keys.ONE_HANDED_SIDE to R.string.ui_side_right,
    KaonPrefs.Keys.SPLIT_KEYBOARD to R.string.ui_split_big_screens,
)

/** Puts the switches that reveal [entry]'s row on, as the screen needs them to show it. */
fun KaonPrefs.revealFor(entry: SettingEntry) {
    val reveal = entry.revealedBy ?: return
    @Suppress("UNCHECKED_CAST")
    val prop = reveal.prop as? KMutableProperty1<KaonPrefs, Boolean>
        ?: error("${entry.id}: the switch that reveals it is read-only, so a test cannot turn it on: set it up by hand")
    prop.set(this, true)
}

/** The keys of the settings app's own state that are options the user can change (the rest is bookkeeping), found by reflection. */
fun uiPrefKeys(): Set<String> =
    UiPrefs::class.java.declaredFields
        .filter { it.name.startsWith("KEY_") && it.name != "KEY_GROUP_PREFIX" && java.lang.reflect.Modifier.isStatic(it.modifiers) }
        .map { it.isAccessible = true; it.get(null) as String }
        .toSet()

/**
 * Rows a layout reveals rather than a switch: the switches of "Hindi (Latin → देवनागरी)" are on the Languages screen only while
 * that layout is in use, so the check adds it to the layouts in use first (and likewise for Telex and the language mix).
 */
val SHOWN_WITH_LAYOUT: Map<String, KaonPrefs.() -> Unit> = listOf(KaonPrefs.Keys.TRANSLIT_SPACE, KaonPrefs.Keys.TRANSLIT_SWIPE)
    .associateWith<String, KaonPrefs.() -> Unit> { { enabledLayouts = enabledLayouts + io.github.namanwtf.kaon.ime.Transliteration.LAYOUT_ID } } +
    // the Telex switch, while the Vietnamese layout is in use
    (KaonPrefs.Keys.VIETNAMESE_TELEX to { enabledLayouts = enabledLayouts + io.github.namanwtf.kaon.ime.VietnameseTelex.LAYOUT }) +
    // the Japanese and Chinese switches, while such a layout is in use (the Chinese one only with a Chinese layout)
    (KaonPrefs.Keys.CJK_LEARN to { enabledLayouts = enabledLayouts + io.github.namanwtf.kaon.ime.cjk.Cjk.JAPANESE }) +
    (KaonPrefs.Keys.ZH_SHORTCUTS to { enabledLayouts = enabledLayouts + io.github.namanwtf.kaon.ime.cjk.Cjk.CHINESE }) +
    // "Type in several languages at once", while a second language of the same letters is in use
    (KaonPrefs.Keys.MIX_LANGUAGES to { enabledLayouts = enabledLayouts + "es_qwerty" })

val PREF_CONTROLS: List<PrefControl> = SettingsRegistry.entries.mapNotNull { e ->
    val key = e.prefKey ?: return@mapNotNull null
    PrefControl(key, e.route, CONTROL_TEXT[key] ?: e.anchorRes ?: e.title, {
        revealFor(e)
        SHOWN_WITH_LAYOUT[key]?.invoke(this)
    })
}

/**
 * Whether this build offers [e] on a phone like the tests' (Android 15, voice typing installed). An entry a build switches off
 * (the autofill chips in a build with R.bool.kaon_inline_autofill false) is neither on its screen nor found by search, so the checks
 * that every entry is both skip it; with the bool on they check it like any other.
 */
fun offeredByThisBuild(e: SettingEntry, context: android.content.Context): Boolean = e.available(SearchEnv(35, true, context))

/** [PREF_CONTROLS] without the controls of entries this build does not offer (see [offeredByThisBuild]). */
fun offeredControls(context: android.content.Context): List<PrefControl> =
    PREF_CONTROLS.filter { c -> SettingsRegistry.entries.filter { it.prefKey == c.key }.all { offeredByThisBuild(it, context) } }
