package io.github.namanwtf.kaon.ui.state

import android.content.Context
import android.content.SharedPreferences

/**
 * State that belongs to the settings app itself rather than to the keyboard (so "reset all settings" does not run the
 * first-run setup again). Kept in its own small file, separate from [io.github.namanwtf.kaon.settings.KaonPrefs].
 */
class UiPrefs(private val prefs: SharedPreferences) {
    /** True once the user finished or skipped the first-run setup. */
    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(v) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, v).apply()

    /**
     * "Check for updates when Kaon settings opens". Off unless the user turns it on in Settings, Updates. It only ever runs
     * while the settings app is in front, never from the keyboard.
     */
    var checkForUpdatesOnOpen: Boolean
        get() = prefs.getBoolean(KEY_CHECK_UPDATES_ON_OPEN, false)
        set(v) = prefs.edit().putBoolean(KEY_CHECK_UPDATES_ON_OPEN, v).apply()

    /**
     * Whether a collapsible group of settings is open, or null when the user never touched it (the group then keeps its own
     * default, which is open for every group that holds a setting that existed before groups did). Remembered across visits and restarts.
     */
    fun groupOpen(id: String): Boolean? = if (prefs.contains(KEY_GROUP_PREFIX + id)) prefs.getBoolean(KEY_GROUP_PREFIX + id, false) else null

    fun setGroupOpen(id: String, open: Boolean) {
        prefs.edit().putBoolean(KEY_GROUP_PREFIX + id, open).apply()
    }

    companion object {
        const val FILE_NAME = "kaon_ui_state"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_CHECK_UPDATES_ON_OPEN = "check_updates_on_open"

        /** Followed by the id of a group (see `SettingGroups`): open or closed. */
        const val KEY_GROUP_PREFIX = "group_open_"

        fun from(context: Context): UiPrefs =
            UiPrefs(context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))
    }
}
