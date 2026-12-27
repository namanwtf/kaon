package io.github.namanwtf.kaon.keyboard

/** What kind of text field the keyboard is typing into; changes the bottom row and the number row. */
enum class FieldVariant { TEXT, EMAIL, URL, PASSWORD }

/** Pure functions that derive a layout from another one. */
object LayoutTransforms {
    private val URL_SUFFIXES = listOf(".net", ".org", ".edu", ".gov", ".io", ".co")

    /** Prepends a row with the layout's digits and drops digit popups from the keys below (they are redundant now). */
    fun withNumberRow(layout: KeyboardLayout): KeyboardLayout {
        if (!layout.isLetterPage) return layout
        if (layout.rows.firstOrNull()?.let { row -> row.keys.all { it.type == KeyType.TEXT && it.text in digitSet(layout) } } == true) return layout
        val digits = layout.digits.codePoints().toArray().map { String(Character.toChars(it)) }
        val numberRow = RowDef(digits.map { KeyDef.text(KeyType.TEXT, it) })
        val stripped = layout.rows.map { row ->
            RowDef(row.keys.map { k ->
                if (k.hint == null && k.popups.none { it in digits }) k
                else k.copy(
                    popups = k.popups.filter { it !in digits },
                    shiftedPopups = k.shiftedPopups.filter { it !in digits },
                    hint = null,
                )
            })
        }
        return layout.withRows(listOf(numberRow) + stripped)
    }

    private fun digitSet(layout: KeyboardLayout): Set<String> =
        layout.digits.codePoints().toArray().map { String(Character.toChars(it)) }.toSet()

    /** Adds the extra keys an email or URL field wants around the space bar. */
    fun forVariant(layout: KeyboardLayout, variant: FieldVariant): KeyboardLayout {
        if (!layout.isLetterPage) return layout
        return when (variant) {
            FieldVariant.TEXT -> layout
            FieldVariant.PASSWORD -> withNumberRow(layout)
            FieldVariant.EMAIL -> editBottomRow(layout) { keys, spaceAt ->
                val at = KeyDef.text(KeyType.TEXT, "@", 1f, listOf("_", "-", "+"))
                keys.also { it.add(spaceAt, at) }.shrinkSpace(1f)
            }
            FieldVariant.URL -> editBottomRow(layout) { keys, spaceAt ->
                val slash = KeyDef.text(KeyType.TEXT, "/", 1f, listOf("\\", "|", "?", "#"))
                keys.add(spaceAt, slash)
                val dotCom = KeyDef.text(KeyType.TEXT, ".com", 1.5f, URL_SUFFIXES)
                // after the space bar (which moved one to the right)
                keys.add(spaceAt + 2, dotCom)
                keys.shrinkSpace(2.5f)
            }
        }
    }

    /**
     * Puts the microphone key into the bottom row of a plain text letters page, right after the language key (or before
     * the space bar when there is none). It takes its width from the space bar, so the other keys keep their size. Email,
     * URL and password pages are left alone: dictation is not offered there.
     */
    fun withVoiceKey(layout: KeyboardLayout, variant: FieldVariant): KeyboardLayout {
        if (!layout.isLetterPage || variant != FieldVariant.TEXT) return layout
        if (layout.keys.any { it.type == KeyType.MIC }) return layout
        val b = layout.bottomRowIndex()
        if (b < 0) return layout
        val keys = layout.rows[b].keys.toMutableList()
        val at = addedKeyAt(layout, keys)
        if (at < 0) return layout
        keys.add(at, KeyDef.special(KeyType.MIC, MIC_WEIGHT))
        keys.shrinkSpace(MIC_WEIGHT, layout.flick)
        val rows = layout.rows.toMutableList()
        rows[b] = RowDef(keys)
        return layout.withRows(rows)
    }

    const val MIC_WEIGHT = 1f

    /**
     * Puts the emoji key where [withVoiceKey] puts the microphone key (right after the language key, or before the space bar),
     * taking its width from the space bar. Plain text letters pages only, like the microphone key.
     */
    fun withEmojiKey(layout: KeyboardLayout, variant: FieldVariant): KeyboardLayout {
        if (!layout.isLetterPage || variant != FieldVariant.TEXT) return layout
        if (layout.keys.any { it.type == KeyType.EMOJI }) return layout
        val b = layout.bottomRowIndex()
        if (b < 0) return layout
        val keys = layout.rows[b].keys.toMutableList()
        val at = addedKeyAt(layout, keys)
        if (at < 0) return layout
        keys.add(at, KeyDef.special(KeyType.EMOJI, MIC_WEIGHT))
        keys.shrinkSpace(MIC_WEIGHT, layout.flick)
        val rows = layout.rows.toMutableList()
        rows[b] = RowDef(keys)
        return layout.withRows(rows)
    }

    /**
     * Leaves out the globe key (only one language is in use: there is nothing to switch to). Its width goes to the space bar of
     * its row, so the other keys keep their size; a row without a space bar gives it to the key that took its place.
     */
    fun withoutLanguageKey(layout: KeyboardLayout): KeyboardLayout {
        if (layout.keys.none { it.type == KeyType.LANGUAGE_SWITCH }) return layout
        val rows = layout.rows.map { row ->
            val lang = row.keys.indexOfFirst { it.type == KeyType.LANGUAGE_SWITCH }
            if (lang < 0) return@map row
            val weight = row.keys[lang].weight
            val keys = row.keys.toMutableList()
            keys.removeAt(lang)
            val space = keys.indexOfFirst { it.type == KeyType.SPACE }
            // a flick layout's keys stay in their columns: the key after the globe takes its place
            val heir = if (space >= 0 && !layout.flick) space else lang.coerceAtMost(keys.size - 1)
            if (heir >= 0) keys[heir] = keys[heir].copy(weight = keys[heir].weight + weight)
            RowDef(keys)
        }
        return layout.withRows(rows)
    }

    /**
     * Adds [actions] (see [PopupActions]) to the long-press popup of the comma key of a letters page. The popup starts with
     * the comma itself, the entry under the finger when the popup opens (holding the key and letting go types a comma), then
     * the characters the key already offers, then the actions: an action needs the finger to slide onto it. Other pages and
     * keys are left as they are.
     */
    fun withCommaActions(layout: KeyboardLayout, actions: List<String>): KeyboardLayout {
        if (!layout.isLetterPage) return layout
        return commaWithActions(layout, actions)
    }

    /**
     * The globe of a page that is not a letters page ([withoutLanguageKey], one layout in use) was its way to other keyboards:
     * its comma's long press offers the system's keyboard picker instead, as the letters page's comma does. A page without a
     * globe (the number and phone pads) is left as it is.
     */
    fun withoutLanguageKeyKeepingPicker(layout: KeyboardLayout): KeyboardLayout {
        if (layout.keys.none { it.type == KeyType.LANGUAGE_SWITCH }) return layout
        val without = withoutLanguageKey(layout)
        return if (layout.isLetterPage) without else commaWithActions(without, listOf(PopupActions.KEYBOARDS))
    }

    private fun commaWithActions(layout: KeyboardLayout, actions: List<String>): KeyboardLayout {
        if (actions.isEmpty() || layout.keys.none { it.type == KeyType.COMMA }) return layout
        val rows = layout.rows.map { row ->
            if (row.keys.none { it.type == KeyType.COMMA }) row
            else RowDef(row.keys.map { k ->
                if (k.type != KeyType.COMMA) k
                // a flick layout's comma keeps its directions first (KeyboardLayout.flick): the actions come after them
                else if (layout.flick) k.copy(
                    popups = k.popups.filter { !PopupActions.isAction(it) } + actions,
                    shiftedPopups = k.shiftedPopups.filter { !PopupActions.isAction(it) } + actions,
                )
                else k.copy(
                    popups = commaFirst(k.text, k.popups) + actions,
                    shiftedPopups = commaFirst(k.shiftedText, k.shiftedPopups) + actions,
                )
            })
        }
        return layout.withRows(rows)
    }

    private fun commaFirst(comma: String, popups: List<String>): List<String> =
        listOf(comma) + popups.filter { it != comma && !PopupActions.isAction(it) }

    /**
     * Where the microphone or emoji key goes in the bottom row [keys]: right after the language key, or before the space bar;
     * on a flick layout always before the space bar, so the keys above and beside it stay in their columns.
     */
    private fun addedKeyAt(layout: KeyboardLayout, keys: List<KeyDef>): Int {
        val lang = keys.indexOfFirst { it.type == KeyType.LANGUAGE_SWITCH }
        return if (lang >= 0 && !layout.flick) lang + 1 else keys.indexOfFirst { it.type == KeyType.SPACE }
    }

    /** Takes [by] from the space bar's width, down to 1.5 (1 on a flick layout, whose keys are all 1 wide). */
    private fun MutableList<KeyDef>.shrinkSpace(by: Float, flick: Boolean = false): MutableList<KeyDef> {
        val i = indexOfFirst { it.type == KeyType.SPACE }
        if (i >= 0) this[i] = this[i].copy(weight = (this[i].weight - by).coerceAtLeast(if (flick) 1f else 1.5f))
        return this
    }

    private inline fun editBottomRow(
        layout: KeyboardLayout,
        edit: (MutableList<KeyDef>, Int) -> MutableList<KeyDef>,
    ): KeyboardLayout {
        val b = layout.bottomRowIndex()
        if (b < 0) return layout
        val keys = layout.rows[b].keys.toMutableList()
        val spaceAt = keys.indexOfFirst { it.type == KeyType.SPACE }
        val newRows = layout.rows.toMutableList()
        newRows[b] = RowDef(edit(keys, spaceAt))
        return layout.withRows(newRows)
    }
}
