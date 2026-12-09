package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.KeyFeedback
import io.github.namanwtf.kaon.keyboard.LightMode
import io.github.namanwtf.kaon.settings.KaonPrefs

/**
 * The service's side of the comfort settings (the lighter keyboard and the language per app), kept here so that each one is
 * a single call in [KaonInputMethodService].
 */
internal object Comfort {

    /**
     * Whether the keyboard is light now ([LightMode]). With "While Battery Saver is on" the Battery Saver state is read now
     * (the keyboard is being shown or its settings changed) and the key presses re-read it at most once a minute, reporting a
     * change to [onChange]; with the other two choices nothing is read.
     */
    fun lightNow(prefs: KaonPrefs, feedback: KeyFeedback, onChange: () -> Unit): Boolean {
        val mode = LightMode.fromId(prefs.lightMode)
        val watch = mode == LightMode.BATTERY_SAVER
        feedback.watchPowerSave = watch
        feedback.onPowerSaveChanged = onChange
        if (watch) feedback.powerSave.refresh()
        return mode.active(feedback.powerSave.powerSave)
    }

    /**
     * The layout to open a new field of [pkg] with, or null to keep the one showing: the language remembered for that app, when
     * "Remember the language for each app" is on, the field allows it ([AppLanguages.applies]) and the layout is still in use.
     * [store] and [usable] are asked for only then: with the switch off the remembered apps are not even opened.
     */
    fun appLanguage(
        prefs: KaonPrefs, store: () -> AppLanguages, pkg: String?, ownPackage: String, profile: InputProfile, current: String,
        usable: () -> Collection<String>,
    ): String? {
        if (!AppLanguages.applies(prefs.rememberAppLanguage, pkg, ownPackage, profile.incognito || prefs.incognitoForce, profile.isPassword)) return null
        return AppLanguages.pick(store().languageFor(pkg), current, usable())
    }

    /** The user switched to [layoutId] in a field of [pkg]: remembered for that app when the switch is on and the field allows it. */
    fun languageChosen(prefs: KaonPrefs, store: () -> AppLanguages, pkg: String?, ownPackage: String, profile: InputProfile, layoutId: String) {
        if (!AppLanguages.applies(prefs.rememberAppLanguage, pkg, ownPackage, profile.incognito || prefs.incognitoForce, profile.isPassword)) return
        store().remember(pkg, layoutId)
    }

    /** The title of kaomoji group [id] (see `Kaomoji.GROUPS`); an id this version has no title for is shown as it is. */
    fun kaomojiTitle(context: Context, id: String): String = KAOMOJI_TITLES[id]?.let(context::getString) ?: id

    val KAOMOJI_TITLES: Map<String, Int> = mapOf(
        "joy" to R.string.kaomoji_joy,
        "love" to R.string.kaomoji_love,
        "hello" to R.string.kaomoji_hello,
        "cheer" to R.string.kaomoji_cheer,
        "shy" to R.string.kaomoji_shy,
        "unsure" to R.string.kaomoji_unsure,
        "surprise" to R.string.kaomoji_surprise,
        "sad" to R.string.kaomoji_sad,
        "angry" to R.string.kaomoji_angry,
        "sleepy" to R.string.kaomoji_sleepy,
        "animals" to R.string.kaomoji_animals,
    )
}
