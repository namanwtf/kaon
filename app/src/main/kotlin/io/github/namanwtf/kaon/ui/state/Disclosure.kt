package io.github.namanwtf.kaon.ui.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Which collapsible groups of settings are open. A group starts the way its own `defaultOpen` says (open for everything that
 * existed before groups did); what the user opens or closes is remembered in the settings app's own preferences ([UiPrefs]) so
 * that it is the same next time, after a rotation, and after a fold or unfold.
 * Without a [Store] (previews, tests) the state lives only as long as this object.
 */
@Stable
class DisclosureState(private val store: Store? = null) {
    /** Where the state is kept between visits. */
    interface Store {
        fun read(id: String): Boolean?
        fun write(id: String, open: Boolean)
    }

    private val changed = mutableStateMapOf<String, Boolean>()

    /** True when the group is open. Reading it from a composable makes the composable follow changes. */
    fun isOpen(id: String, default: Boolean = false): Boolean = changed[id] ?: store?.read(id) ?: default

    fun setOpen(id: String, open: Boolean) {
        changed[id] = open
        store?.write(id, open)
    }

    fun toggle(id: String, default: Boolean = false) = setOpen(id, !isOpen(id, default))

    companion object {
        /** A state in which every group is open, for tests that look at every row. */
        fun allOpen(): DisclosureState = DisclosureState(object : Store {
            override fun read(id: String) = true
            override fun write(id: String, open: Boolean) {}
        })

        fun of(prefs: UiPrefs) = DisclosureState(object : Store {
            override fun read(id: String) = prefs.groupOpen(id)
            override fun write(id: String, open: Boolean) = prefs.setGroupOpen(id, open)
        })
    }
}

val LocalDisclosure = staticCompositionLocalOf { DisclosureState() }
