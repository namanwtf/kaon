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

    companion object {
        const val FILE_NAME = "kaon_ui_state"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_CHECK_UPDATES_ON_OPEN = "check_updates_on_open"

        fun from(context: Context): UiPrefs =
            UiPrefs(context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))
    }
}
