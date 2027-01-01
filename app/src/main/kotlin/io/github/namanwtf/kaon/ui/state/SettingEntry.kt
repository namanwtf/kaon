package io.github.namanwtf.kaon.ui.state

import android.content.Context
import androidx.annotation.StringRes
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlin.reflect.KProperty1

/**
 * What a row can ask about the phone it is on, to decide whether search should offer it (see [SettingEntry.available]).
 * [context] is null in tests that run without Android; a predicate that needs it treats null as "not available".
 */
class SearchEnv(val sdk: Int, val voiceAvailable: Boolean, val context: Context? = null)

/** Ready-made answers for [SettingEntry.available]. A feature with its own condition passes its own lambda. */
object Available {
    val ALWAYS: (SearchEnv) -> Boolean = { true }
    val DYNAMIC_COLOUR: (SearchEnv) -> Boolean = { it.sdk >= UiThemeSpec.DYNAMIC_MIN_SDK }
    val VOICE_ADDON: (SearchEnv) -> Boolean = { it.voiceAvailable }
}

/**
 * One thing the settings can do: what search finds and where the jump goes. The list of them is [SettingsRegistry]; the lines
 * live in `ui/state/registry/<feature>.kt`, built with `setting(...)`, `page(...)` and `action(...)` there.
 */
class SettingEntry(
    /** Stable name, `screen.thing` (lower case, digits and underscores). Never shown. */
    val id: String,
    val route: Route,
    /** What the row says (and what a search result says). */
    @StringRes val title: Int,
    /** The one-line explanation under the row, searched too. */
    @StringRes val summary: Int? = null,
    /** A string resource with synonyms, comma separated (`vibrate, buzz, haptic`). */
    @StringRes val keywords: Int? = null,
    /** The stored preference this row edits (a [KaonPrefs.Keys] or [UiPrefs] key), or null for pages and buttons. */
    val prefKey: String? = null,
    val kind: Kind = Kind.SETTING,
    /** Text of the row to scroll to when it is not [title] (a section heading, for a control without a title of its own). */
    @StringRes val anchor: Int? = null,
    /** Id of the collapsible group the row sits in, so that a search result can open it. */
    val group: String? = null,
    /** Set when the row only exists while another switch is on. */
    val revealedBy: Reveal? = null,
    /** Whether this phone (or build) has the row at all; a row that is not there is left out of search. */
    val available: (SearchEnv) -> Boolean = Available.ALWAYS,
    /** False for a preference that has no control of its own worth finding (it is still covered by the tests). */
    val searchable: Boolean = true,
) {
    enum class Kind {
        /** A control that edits a stored preference. */
        SETTING,

        /** A screen (a row on Home, or a link inside a screen). */
        PAGE,

        /** A button that does something (clear, reset, export). */
        ACTION,
    }

    /** The row [parentId] has to be switched on ([prop] true) before this one is shown. Any boolean preference property will do. */
    class Reveal(val parentId: String, val prop: KProperty1<KaonPrefs, Boolean>)

    /** The text to scroll to: none for a page. */
    @get:StringRes
    val anchorRes: Int? get() = if (kind == Kind.PAGE) null else anchor ?: title
}

/**
 * Ids of the collapsible groups (see `DisclosureGroup`). The id is also what is remembered, so it never changes. A group that
 * holds a setting which existed before groups did must start open (`defaultOpen = true`): nothing is hidden by default.
 */
object SettingGroups {
    const val TYPING_FINE_TUNING = "typing_fine_tuning"
    const val GESTURES_ADVANCED = "gestures_advanced"

    /** The photo theme's options (0.1.9): new settings only, so it starts closed. */
    const val APPEARANCE_PHOTO = "appearance_photo"

    /**
     * Settings, Voice typing, "More voice options" (after 0.1.39): the speech model, the voice packs, the more accurate voice and
     * "Use voice packs", each added after groups were, under the one card of the user's languages; so it starts closed.
     */
    const val VOICE_MORE = "voice_more"
}
