package io.github.namanwtf.kaon.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.settings.KaonPrefs

/**
 * Makes [KaonPrefs] observable from Compose: every change to any preference (made here or by the keyboard, for example
 * leaving one-handed mode) bumps [tick]; screens read through [read] so they recompose when something changed.
 * Plain state holder, no Android types besides what [KaonPrefs] wraps, so it is unit tested on the JVM.
 */
@Stable
class PrefsModel(val prefs: KaonPrefs) {
    var tick by mutableIntStateOf(0)
        private set

    /** Registered with [KaonPrefs.addListener] while the model is on screen. */
    val listener = KaonPrefs.Listener { tick++ }

    /** Reads a value and subscribes the caller to changes. */
    inline fun <T> read(block: KaonPrefs.() -> T): T {
        check(tick >= 0) // reading the state is what subscribes the caller
        return prefs.block()
    }
}

@Composable
fun rememberPrefsModel(prefs: KaonPrefs): PrefsModel {
    val model = remember(prefs) { PrefsModel(prefs) }
    DisposableEffect(model) {
        prefs.addListener(model.listener)
        onDispose { prefs.removeListener(model.listener) }
    }
    return model
}
