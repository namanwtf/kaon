package io.github.namanwtf.kaon.ui.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** The row a search result asked to show: found on its screen by its [anchor] text. [nonce] tells one request from the next. */
data class SettingTarget(val anchor: String, val nonce: Int)

/**
 * "Show me this setting". A search result sets it and opens the screen; the row whose text equals the anchor scrolls into view
 * and glows for a moment (see `settingAnchor`); a little later the request is withdrawn, so that coming back to the screen
 * later does not scroll again. Saved with the navigation state, so a fold, unfold or rotation in between does not lose it.
 */
@Stable
class SettingFocus(initial: SettingTarget? = null) {
    var target: SettingTarget? by mutableStateOf(initial)
        private set

    private var counter = initial?.nonce ?: 0

    fun show(anchor: String) {
        target = SettingTarget(anchor, ++counter)
    }

    /** Withdraws the request [nonce], unless a newer one has replaced it. */
    fun clear(nonce: Int) {
        if (target?.nonce == nonce) target = null
    }

    companion object {
        val Saver: Saver<SettingFocus, Any> = listSaver(
            save = { f -> f.target?.let { listOf(it.anchor, it.nonce.toString()) }.orEmpty() },
            restore = { l -> SettingFocus(if (l.size == 2) SettingTarget(l[0], l[1].toInt()) else null) },
        )
    }
}

/** Without a provider (previews, tests) nothing is ever asked for. */
val LocalSettingFocus = staticCompositionLocalOf { SettingFocus() }
