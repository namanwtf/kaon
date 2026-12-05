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

    companion object {
        const val FILE_NAME = "kaon_ui_state"
        const val KEY_ONBOARDING_DONE = "onboarding_done"

        fun from(context: Context): UiPrefs =
            UiPrefs(context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))
    }
}
