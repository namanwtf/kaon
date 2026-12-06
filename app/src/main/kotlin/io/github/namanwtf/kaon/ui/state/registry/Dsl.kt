package io.github.namanwtf.kaon.ui.state.registry

import androidx.annotation.StringRes
import io.github.namanwtf.kaon.ui.state.Available
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SearchEnv
import io.github.namanwtf.kaon.ui.state.SettingEntry

// The three ways to write a line of the registry. Pass every argument by name (`title = R.string.x, summary = ...`): the
// resources are all plain Ints, so by position two of them could be swapped without the compiler noticing. SettingsRegistryTest
// reads the registry files and fails when a line passes them by position.

/** A control that edits the stored preference [key] (a [io.github.namanwtf.kaon.settings.KaonPrefs.Keys] or `UiPrefs` key). */
internal fun setting(
    id: String,
    route: Route,
    @StringRes title: Int,
    @StringRes summary: Int?,
    @StringRes keywords: Int?,
    key: String,
    @StringRes anchor: Int? = null,
    group: String? = null,
    revealedBy: SettingEntry.Reveal? = null,
    available: (SearchEnv) -> Boolean = Available.ALWAYS,
    searchable: Boolean = true,
) = SettingEntry(id, route, title, summary, keywords, key, SettingEntry.Kind.SETTING, anchor, group, revealedBy, available, searchable)

/** A screen: a row on Home, or a link inside another screen. */
internal fun page(
    id: String,
    route: Route,
    @StringRes title: Int,
    @StringRes summary: Int?,
    @StringRes keywords: Int?,
    available: (SearchEnv) -> Boolean = Available.ALWAYS,
) = SettingEntry(id, route, title, summary, keywords, kind = SettingEntry.Kind.PAGE, available = available)

/** A button that does something (clear, reset, export) and edits no preference. */
internal fun action(
    id: String,
    route: Route,
    @StringRes title: Int,
    @StringRes summary: Int?,
    @StringRes keywords: Int?,
    group: String? = null,
    available: (SearchEnv) -> Boolean = Available.ALWAYS,
) = SettingEntry(id, route, title, summary, keywords, kind = SettingEntry.Kind.ACTION, group = group, available = available)
