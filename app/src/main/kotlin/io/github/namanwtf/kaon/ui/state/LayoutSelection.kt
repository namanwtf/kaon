package io.github.namanwtf.kaon.ui.state

/**
 * Which language layouts are switched on and in what order the globe key visits them. Pure logic for the
 * "Languages & layouts" screen; the screen stores [enabled] in `KaonPrefs.enabledLayouts`.
 *
 * Invariants: [enabled] is never empty, has no duplicates and only contains ids from [known].
 */
class LayoutSelection private constructor(val known: List<String>, val enabled: List<String>) {

    /** Known layouts that are switched off, in the order of [known]. */
    val disabled: List<String> get() = known.filter { it !in enabled }

    fun isEnabled(id: String): Boolean = id in enabled

    /** The last enabled layout cannot be switched off. */
    fun canDisable(id: String): Boolean = id in enabled && enabled.size > 1

    fun canMoveUp(id: String): Boolean = enabled.indexOf(id) > 0
    fun canMoveDown(id: String): Boolean = enabled.indexOf(id).let { it >= 0 && it < enabled.lastIndex }

    /** Switches [id] on (appended at the end) or off (refused for the last one). */
    fun toggle(id: String): LayoutSelection = when {
        id !in known -> this
        id in enabled -> if (canDisable(id)) LayoutSelection(known, enabled - id) else this
        else -> LayoutSelection(known, enabled + id)
    }

    fun moveUp(id: String): LayoutSelection = move(id, -1)
    fun moveDown(id: String): LayoutSelection = move(id, +1)

    private fun move(id: String, delta: Int): LayoutSelection {
        val i = enabled.indexOf(id)
        val j = i + delta
        if (i < 0 || j < 0 || j > enabled.lastIndex) return this
        val list = enabled.toMutableList()
        list[i] = list[j].also { list[j] = list[i] }
        return LayoutSelection(known, list)
    }

    /** The layout the keyboard should start with: [current] when it is still enabled, else the first enabled one. */
    fun startLayout(current: String): String = if (current in enabled) current else enabled.first()

    companion object {
        /**
         * @param known ids of the shipped language layouts
         * @param enabled the stored list (may contain stale ids)
         * @param fallback used when nothing valid is stored
         */
        fun of(known: List<String>, enabled: List<String>, fallback: String = "en_qwerty"): LayoutSelection {
            val valid = enabled.filter { it in known }.distinct()
            val list = valid.ifEmpty { listOf(if (fallback in known) fallback else known.firstOrNull() ?: fallback) }
            return LayoutSelection(known, list)
        }
    }
}
