package io.github.namanwtf.kaon.settings

/**
 * The buttons the toolbar can have, by the ids stored in [KaonPrefs.Keys.TOOLBAR_ITEMS], and the user's choice of them in
 * order. An unknown id (from a newer version, or a broken value) is skipped; each button is there at most once.
 */
object ToolbarChoice {
    const val EDIT = "edit"
    const val UNDO = "undo"
    const val REDO = "redo"
    const val PASTE = "paste"
    const val ONE_HANDED = "one_handed"

    /** The floating keyboard on or off (after 0.1.25; in no default toolbar, so a toolbar only has it when the user adds it). */
    const val FLOAT = "float"
    const val INCOGNITO = "incognito"
    const val EMOJI = "emoji"
    const val SETTINGS = "settings"

    /** Every button, in the order the settings list them first. */
    val ALL = listOf(EDIT, UNDO, REDO, PASTE, ONE_HANDED, FLOAT, INCOGNITO, EMOJI, SETTINGS)

    /** A new user's toolbar: the editing keys, undo and redo, then the two buttons the toolbar always had. */
    val DEFAULT = listOf(EDIT, UNDO, REDO, EMOJI, SETTINGS)

    /** The toolbar of 0.1.13 (see [KaonPrefs.Keys.TOOLBAR_CLASSIC]). */
    val CLASSIC = listOf(EMOJI, SETTINGS)

    /** The stored value as a list. Null (never set) is [DEFAULT]; an empty value is an empty toolbar. */
    fun parse(stored: String?): List<String> {
        if (stored == null) return DEFAULT
        return stored.split(',').map { it.trim() }.filter { it in ALL }.distinct()
    }

    fun format(items: List<String>): String = items.filter { it in ALL }.distinct().joinToString(",")

    /** [items] with [id] moved [by] places (negative = earlier), within the list. */
    fun move(items: List<String>, id: String, by: Int): List<String> {
        val i = items.indexOf(id)
        if (i < 0) return items
        val to = (i + by).coerceIn(0, items.size - 1)
        if (to == i) return items
        val out = items.toMutableList()
        out.removeAt(i)
        out.add(to, id)
        return out
    }

    /** [items] with [id] shown ([on]) or not; a button switched on goes where it stands in [ALL] among those shown. */
    fun toggle(items: List<String>, id: String, on: Boolean): List<String> {
        if (id !in ALL) return items
        if (!on) return items - id
        if (id in items) return items
        val out = items.toMutableList()
        val rank = ALL.indexOf(id)
        val at = out.indexOfFirst { ALL.indexOf(it) > rank }.let { if (it < 0) out.size else it }
        out.add(at, id)
        return out
    }
}
