package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.EditingPanelView
import io.github.namanwtf.kaon.keyboard.ToolbarItem
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.settings.ToolbarChoice

/**
 * The editing tools of the keyboard: the field's undo history ([EditHistory]), the toolbar's buttons and what they do, the
 * editing keys ([EditingPanelView]) and selecting with the trackpad. The service owns one and tells it what happens; all the
 * work on the text goes through [InputLogic], so the word being typed, the strip and the capitals stay right.
 *
 * Nothing here runs on its own: no timer and no background work.
 */
class EditingTools(
    private val context: Context,
    private val logic: InputLogic,
    private val prefs: KaonPrefs,
    private val host: Host,
) {
    interface Host {
        /** Opens the emoji panel, or closes it when it is open. */
        fun toggleEmoji()
        fun openSettings()

        /** The editing keys were opened or closed, or what they show changed: show the panel or the keys. */
        fun editingChanged()

        /** What the toolbar's buttons show may have changed (undo possible, a switch flipped). */
        fun toolbarChanged()
    }

    /** The editing keys are shown in place of the letters. */
    var panelOpen = false
        private set

    /** The editing keys' Select is on: their arrows, Home and End move one end of a selection. */
    var selectMode = false
        private set

    /** Text is selected in the field (as it last said). */
    var hasSelection = false
        private set

    private var history: EditHistory? = null
    private val selection = TextSelection()
    private var trackpadSelecting = false
    private var profile: InputProfile = InputProfile.NONE

    // ---- the field ----

    /**
     * The editor for a field that starts: wrapped in its undo history, except in a password field. [sameField]: the same
     * field goes on (the window was rebuilt, the app restarted its input), so its history does too.
     */
    fun wrap(editor: TextEditor?, profile: InputProfile, sameField: Boolean): TextEditor? {
        this.profile = profile
        if (!sameField) {
            panelOpen = false
            selectMode = false
            hasSelection = false
        }
        if (editor == null || profile.isPassword) {
            history = null
            return editor
        }
        val kept = history?.takeIf { sameField }
        if (kept != null) {
            kept.reattach(editor)
            return kept
        }
        return EditHistory(editor).also { h ->
            h.onChange = { host.toolbarChanged() }
            history = h
        }
    }

    /** The keyboard is hidden: the history goes (it is kept only while the field is being edited). */
    fun hidden() {
        history = null
        if (panelOpen) {
            panelOpen = false
            selectMode = false
            host.editingChanged()
        }
    }

    /** The field said where its selection is now. */
    fun onSelection(start: Int, end: Int) {
        val has = start != end && start >= 0 && end >= 0
        if (has == hasSelection) return
        hasSelection = has
        if (panelOpen) host.editingChanged()
    }

    fun closePanel() {
        if (!panelOpen) return
        panelOpen = false
        selectMode = false
        host.editingChanged()
    }

    // ---- the toolbar ----

    /** Whether the toolbar's buttons depend on [panelOpen], undo and redo, or a switch (so they are refreshed as those change). */
    fun toolbarIsLive(): Boolean = !prefs.toolbarClassic && prefs.toolbarItems.any { it != ToolbarChoice.EMOJI && it != ToolbarChoice.SETTINGS && it != ToolbarChoice.PASTE }

    private var shownItems: List<ToolbarItem> = emptyList()
    private var shownKey = ""

    /**
     * The toolbar's buttons as they are now: the 0.1.13 pair with [KaonPrefs.toolbarClassic], else the user's choice. The
     * same list is handed out again while nothing it shows has changed (this is asked after every key).
     */
    fun toolbarItems(): List<ToolbarItem> {
        val key = buildString {
            append(prefs.toolbarClassic).append(prefs.toolbarItems.joinToString(",")).append(panelOpen).append(logic.canUndo())
            append(logic.canRedo()).append(prefs.oneHanded).append(prefs.incognitoForce)
        }
        if (key != shownKey) {
            shownKey = key
            shownItems = buildItems()
        }
        return shownItems
    }

    private fun buildItems(): List<ToolbarItem> {
        if (prefs.toolbarClassic) {
            return listOf(
                ToolbarItem(idOf(ToolbarChoice.EMOJI), context.getString(R.string.toolbar_emoji), R.drawable.ic_tb_emoji),
                ToolbarItem(idOf(ToolbarChoice.SETTINGS), context.getString(R.string.toolbar_settings), R.drawable.ic_tb_settings),
            )
        }
        return prefs.toolbarItems.map { item(it) }
    }

    private fun item(choice: String): ToolbarItem {
        val id = idOf(choice)
        return when (choice) {
            ToolbarChoice.EDIT -> ToolbarItem(id, context.getString(R.string.toolbar_edit), R.drawable.ic_tb_edit, checked = panelOpen)
            ToolbarChoice.UNDO -> ToolbarItem(id, context.getString(R.string.toolbar_undo), R.drawable.ic_tb_undo, enabled = logic.canUndo())
            ToolbarChoice.REDO -> ToolbarItem(id, context.getString(R.string.toolbar_redo), R.drawable.ic_tb_redo, enabled = logic.canRedo())
            ToolbarChoice.PASTE -> ToolbarItem(id, context.getString(R.string.toolbar_paste), R.drawable.ic_tb_paste)
            ToolbarChoice.ONE_HANDED -> ToolbarItem(id, context.getString(R.string.toolbar_one_handed), R.drawable.ic_tb_one_handed, checked = prefs.oneHanded)
            ToolbarChoice.INCOGNITO -> ToolbarItem(id, context.getString(R.string.toolbar_incognito), R.drawable.ic_tb_incognito, checked = prefs.incognitoForce)
            ToolbarChoice.EMOJI -> ToolbarItem(id, context.getString(R.string.toolbar_emoji), R.drawable.ic_tb_emoji)
            else -> ToolbarItem(id, context.getString(R.string.toolbar_settings), R.drawable.ic_tb_settings)
        }
    }

    /**
     * A toolbar button was tapped. Returns true when the toolbar should stay open over the suggestions afterwards (undo and
     * redo, which are often tapped more than once, and the switches, whose new state is seen on them).
     */
    fun onToolbarItem(id: Int): Boolean {
        when (ToolbarChoice.ALL.getOrNull(id - 1)) {
            ToolbarChoice.EDIT -> {
                panelOpen = !panelOpen
                selectMode = false
                host.editingChanged()
                host.toolbarChanged()
            }
            ToolbarChoice.UNDO -> {
                logic.undo()
                host.toolbarChanged()
                return true
            }
            ToolbarChoice.REDO -> {
                logic.redo()
                host.toolbarChanged()
                return true
            }
            ToolbarChoice.PASTE -> paste()
            ToolbarChoice.ONE_HANDED -> {
                prefs.oneHanded = !prefs.oneHanded
                host.toolbarChanged()
                return true
            }
            ToolbarChoice.INCOGNITO -> {
                prefs.incognitoForce = !prefs.incognitoForce
                host.toolbarChanged()
                return true
            }
            ToolbarChoice.EMOJI -> {
                closePanel()
                host.toggleEmoji()
            }
            ToolbarChoice.SETTINGS -> host.openSettings()
        }
        return false
    }

    // ---- the editing keys ----

    fun onEditKey(key: Int, repeat: Int) {
        val rtl = logic.rtl
        when (key) {
            EditingPanelView.KEY_LEFT -> move(-1, 0, rtl)
            EditingPanelView.KEY_RIGHT -> move(1, 0, rtl)
            EditingPanelView.KEY_UP -> move(0, -1, rtl)
            EditingPanelView.KEY_DOWN -> move(0, 1, rtl)
            EditingPanelView.KEY_HOME, EditingPanelView.KEY_END -> {
                val end = key == EditingPanelView.KEY_END
                if (selectMode) logic.edit { selection.toLineEdge(it, end) } else logic.edit { it.moveToLineEdge(end) }
            }
            EditingPanelView.KEY_SELECT -> {
                selectMode = !selectMode
                selection.reset()
                host.editingChanged()
            }
            EditingPanelView.KEY_SELECT_WORD -> {
                selection.reset()
                if (logic.edit { TextSelection.selectWord(it) }) selectMode = true
                host.editingChanged()
            }
            EditingPanelView.KEY_SELECT_ALL -> {
                selection.reset()
                logic.edit { it.selectionAction(TextEditor.ACTION_SELECT_ALL) }
                selectMode = true
                host.editingChanged()
            }
            EditingPanelView.KEY_COPY -> logic.edit { copy(it) }
            EditingPanelView.KEY_CUT -> {
                logic.edit { ed ->
                    if (profile.isPassword) ed.selectionAction(TextEditor.ACTION_CUT)
                    else if (ed.hasSelection() && copy(ed)) {
                        ed.commitText("")
                        true
                    } else false
                }
                endSelecting()
            }
            EditingPanelView.KEY_PASTE -> {
                paste()
                endSelecting()
            }
            EditingPanelView.KEY_UNDO -> logic.undo()
            EditingPanelView.KEY_REDO -> logic.redo()
            EditingPanelView.KEY_DELETE -> {
                logic.onDelete(repeat)
                endSelecting()
            }
            EditingPanelView.KEY_ABC -> closePanel()
        }
        host.toolbarChanged()
    }

    private fun endSelecting() {
        if (!selectMode) return
        selectMode = false
        host.editingChanged()
    }

    private fun move(columns: Int, rows: Int, rtl: Boolean) {
        val r = if (rows != 0 && !profile.multiLine) 0 else rows
        if (columns == 0 && r == 0) return
        if (selectMode) logic.edit { selection.move(it, columns, r, rtl) } else logic.moveCursor(columns, r)
    }

    /**
     * Copies the selection with the field's own copy, so the app's rules apply (a password field copies nothing). The keyboard
     * itself never reads or changes the clipboard (see docs/PRIVACY.md): cut is the field's copy and then Kaon's own deletion
     * (which can be undone), paste is the field's own paste (which the undo history picks up from where the caret lands).
     */
    private fun copy(ed: TextEditor): Boolean = ed.hasSelection() && ed.selectionAction(TextEditor.ACTION_COPY)

    private fun paste() {
        logic.edit { it.selectionAction(TextEditor.ACTION_PASTE) }
    }

    // ---- the trackpad ----

    fun trackpadStart() {
        trackpadSelecting = false
        selection.reset()
    }

    /** From now on the drag selects (a second finger, or shift held). */
    fun trackpadSelect() {
        trackpadSelecting = true
        selection.reset()
    }

    /** A step of the drag. False when it is a plain caret move (not selecting), which the caller does. */
    fun trackpadMove(columns: Int, rows: Int): Boolean {
        if (!trackpadSelecting) return false
        val r = if (profile.multiLine) rows else 0
        if (columns != 0 || r != 0) logic.edit { selection.move(it, columns, r, logic.rtl) }
        return true
    }

    fun trackpadEnd() {
        trackpadSelecting = false
    }

    companion object {
        /** The toolbar button id (see [ToolbarItem.id]) of a [ToolbarChoice] id. */
        fun idOf(choice: String): Int = ToolbarChoice.ALL.indexOf(choice) + 1
    }
}
