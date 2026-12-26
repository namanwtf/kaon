package io.github.namanwtf.kaon.ime

import android.content.Context
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.EditingPanelView
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.LayerKind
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

        /** The Translate button was tapped: the translation bar opens or closes (docs/TRANSLATE.md). */
        fun toggleTranslate() {}

        /** The Clipboard button was tapped: the clipboard history's panel opens or closes. */
        fun toggleClipboard() {}

        /** The Writing help button was tapped: the writing panel opens or closes (docs/WRITING_HELP.md). */
        fun toggleWriting() {}
    }

    /**
     * The Translate button is on the toolbar, at its end: set by the service where translation is allowed (a language on the
     * phone, the *Translate button* switch on, not a password, incognito or no-suggestions field, after the first unlock).
     * False (everyone without a downloaded language): the toolbar is exactly that of 0.1.30.
     */
    var translateOffered = false

    /** The translation bar is open (the Translate button shows it checked). */
    var translateOpen = false

    /**
     * The Clipboard button is on the toolbar, before Translate: set by the service where the clipboard history may be shown
     * ("Keep a clipboard history" on, after the first unlock, not a password, incognito or no-suggestions field). False (the
     * setting's default): the toolbar is exactly that of 0.1.33.
     */
    var clipboardOffered = false

    /** The clipboard history's panel is open (the Clipboard button shows it checked). */
    var clipboardOpen = false

    /**
     * The Writing help button is on the toolbar, at its very end: set by the service where writing help is allowed (downloaded,
     * the *Writing help button* switch on, not a password, incognito or no-suggestions field, after the first unlock). False
     * (everyone who did not download it): the toolbar is exactly that of 0.1.36.
     */
    var writingOffered = false

    /** The writing panel is open (the Writing help button shows it checked). */
    var writingOpen = false

    /**
     * *First when text is selected*: while text is selected the Writing help button comes first on the toolbar instead of last.
     * False: always at the end, as in 0.1.37.
     */
    var writingFirst = false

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
     * The editor for a field that starts: wrapped in its undo history where the keyboard keeps one ([historyWanted]).
     * [sameField]: the same field goes on (the editing keys stay open). [keepHistory]: and its history too, which is only
     * when the window was rebuilt (a fold, a rotation) or the language switched; an app that restarts its input may be a new
     * field behind the same id (a web page's fields share one view). [samePosition]: over the same connection as well (a
     * language switch), where the caret is still where it was followed.
     */
    fun wrap(
        editor: TextEditor?,
        profile: InputProfile,
        sameField: Boolean,
        samePosition: Boolean = false,
        keepHistory: Boolean = sameField,
    ): TextEditor? {
        this.profile = profile
        if (!sameField) {
            panelOpen = false
            selectMode = false
            hasSelection = false
        }
        if (editor == null || !historyWanted(profile)) {
            history = null
            return editor
        }
        val kept = history?.takeIf { sameField && keepHistory }
        if (kept != null) {
            kept.reattach(editor, samePosition)
            kept.recording = true
            return kept
        }
        return EditHistory(editor).also { h ->
            h.onChange = { host.toolbarChanged() }
            history = h
        }
    }

    /**
     * Whether the toolbar is shown in a field with [profile] (on the letters): the toolbar switch, a plain text field, not a
     * password. The service shows it by the same rule.
     */
    fun toolbarShownFor(profile: InputProfile): Boolean =
        prefs.toolbarButton && profile.layer == LayerKind.LETTERS && profile.variant == FieldVariant.TEXT && !profile.isPassword

    /** Whether Undo or Redo can be reached in a field with [profile]: on the toolbar, or through its editing keys. */
    private fun undoReachable(profile: InputProfile): Boolean {
        if (!toolbarShownFor(profile) || prefs.toolbarClassic) return false
        val items = prefs.toolbarItems
        return ToolbarChoice.EDIT in items || ToolbarChoice.UNDO in items || ToolbarChoice.REDO in items
    }

    /**
     * Whether a field with [profile] gets an undo history: only where the keyboard may learn from what is typed (not in an
     * incognito field, with the incognito switch on, in a field that asks for no suggestions or in a password field) and only
     * while Undo or Redo can be reached. Otherwise nothing typed is held at all.
     */
    fun historyWanted(profile: InputProfile): Boolean =
        !profile.isPassword && InputLogic.learnsIn(profile, prefs.incognitoForce) && undoReachable(profile)

    /** A setting changed (the incognito switch, the toolbar): the history stops, and forgets everything, where it is no longer wanted. */
    fun settingsChanged() {
        history?.recording = historyWanted(profile)
        // the incognito switch on: the spell checker stops answering at once (the service opens it again when it goes off)
        if (prefs.incognitoForce) io.github.namanwtf.kaon.spell.SpellCheckGate.fieldStarted(true)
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
    fun toolbarIsLive(): Boolean = translateOffered || clipboardOffered || writingOffered ||
        !prefs.toolbarClassic && prefs.toolbarItems.any { it != ToolbarChoice.EMOJI && it != ToolbarChoice.SETTINGS && it != ToolbarChoice.PASTE }

    private var shownItems: List<ToolbarItem> = emptyList()
    private var shownChoice: List<String>? = null
    private var shownFlags = -1

    /**
     * The toolbar's buttons as they are now: the 0.1.13 pair with [KaonPrefs.toolbarClassic], else the user's choice. The
     * same list is handed out again while nothing it shows has changed (this is asked after every key, so it compares a few
     * values and builds nothing).
     */
    fun toolbarItems(): List<ToolbarItem> {
        val choice = prefs.toolbarItems // the same list while the setting is unchanged (see KaonPrefs)
        var flags = 0
        if (prefs.toolbarClassic) flags = flags or 1
        if (panelOpen) flags = flags or 2
        if (logic.canUndo()) flags = flags or 4
        if (logic.canRedo()) flags = flags or 8
        if (prefs.oneHanded) flags = flags or 16
        if (prefs.incognitoForce) flags = flags or 32
        if (prefs.floatingKeyboard) flags = flags or 64
        if (translateOffered) flags = flags or 128
        if (translateOpen) flags = flags or 256
        if (clipboardOffered) flags = flags or 512
        if (clipboardOpen) flags = flags or 1024
        if (writingOffered) flags = flags or 2048
        if (writingOpen) flags = flags or 4096
        if (writingFirst && hasSelection) flags = flags or 8192
        if (choice !== shownChoice || flags != shownFlags) {
            shownChoice = choice
            shownFlags = flags
            shownItems = buildItems()
        }
        return shownItems
    }

    private fun buildItems(): List<ToolbarItem> {
        val items = if (prefs.toolbarClassic) {
            listOf(
                ToolbarItem(idOf(ToolbarChoice.EMOJI), context.getString(R.string.toolbar_emoji), R.drawable.ic_tb_emoji),
                ToolbarItem(idOf(ToolbarChoice.SETTINGS), context.getString(R.string.toolbar_settings), R.drawable.ic_tb_settings),
            )
        } else {
            prefs.toolbarItems.map { item(it) }
        }
        val withClipboard = if (clipboardOffered) {
            items + ToolbarItem(CLIPBOARD_ID, context.getString(R.string.toolbar_clipboard), R.drawable.ic_tb_clipboard, checked = clipboardOpen)
        } else {
            items
        }
        val withTranslate = if (translateOffered) {
            withClipboard + ToolbarItem(TRANSLATE_ID, context.getString(R.string.toolbar_translate), R.drawable.ic_tb_translate, checked = translateOpen)
        } else {
            withClipboard
        }
        if (!writingOffered) return withTranslate
        val writing = ToolbarItem(WRITING_ID, context.getString(R.string.toolbar_writing), R.drawable.ic_tb_writing, checked = writingOpen)
        // text selected: writing help is likely what it is selected for, so its button is the first one
        return if (writingFirst && hasSelection) listOf(writing) + withTranslate else withTranslate + writing
    }

    private fun item(choice: String): ToolbarItem {
        val id = idOf(choice)
        return when (choice) {
            ToolbarChoice.EDIT -> ToolbarItem(id, context.getString(R.string.toolbar_edit), R.drawable.ic_tb_edit, checked = panelOpen)
            ToolbarChoice.UNDO -> ToolbarItem(id, context.getString(R.string.toolbar_undo), R.drawable.ic_tb_undo, enabled = logic.canUndo())
            ToolbarChoice.REDO -> ToolbarItem(id, context.getString(R.string.toolbar_redo), R.drawable.ic_tb_redo, enabled = logic.canRedo())
            ToolbarChoice.PASTE -> ToolbarItem(id, context.getString(R.string.toolbar_paste), R.drawable.ic_tb_paste)
            // floating, one-handed mode does not apply (it comes back when docked): the button is dimmed and does nothing
            ToolbarChoice.ONE_HANDED -> ToolbarItem(id, context.getString(R.string.toolbar_one_handed), R.drawable.ic_tb_one_handed, enabled = !prefs.floatingKeyboard, checked = prefs.oneHanded)
            ToolbarChoice.FLOAT -> ToolbarItem(id, context.getString(R.string.toolbar_float), R.drawable.ic_tb_float, checked = prefs.floatingKeyboard)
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
        if (id == TRANSLATE_ID) {
            if (translateOffered) host.toggleTranslate()
            return false
        }
        if (id == WRITING_ID) {
            if (writingOffered) host.toggleWriting()
            return false
        }
        if (id == CLIPBOARD_ID) {
            if (clipboardOffered) {
                closePanel()
                host.toggleClipboard()
            }
            return false
        }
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
                if (prefs.floatingKeyboard) return true
                prefs.oneHanded = !prefs.oneHanded
                host.toolbarChanged()
                return true
            }
            ToolbarChoice.FLOAT -> {
                // the keyboard floats or docks once the setting is read back (KaonInputMethodService.applyFloating)
                prefs.floatingKeyboard = !prefs.floatingKeyboard
                host.toolbarChanged()
                return true
            }
            ToolbarChoice.INCOGNITO -> {
                prefs.incognitoForce = !prefs.incognitoForce
                // from now on nothing typed is held: what the history holds goes at once
                settingsChanged()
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

    /** Whether the text runs right to left where the arrow held now was pressed (asked once a press, not on every repeat). */
    private var heldRtl = false

    fun onEditKey(key: Int, repeat: Int) {
        // the arrows point at the screen's left and right: in text that runs right to left there, left is forwards in the text
        val rtl = if (key in ARROWS) {
            if (repeat == 0) heldRtl = logic.rtlAtCaret()
            heldRtl
        } else {
            false
        }
        when (key) {
            EditingPanelView.KEY_LEFT -> move(-1, 0, rtl)
            EditingPanelView.KEY_RIGHT -> move(1, 0, rtl)
            EditingPanelView.KEY_UP -> move(0, -1, rtl)
            EditingPanelView.KEY_DOWN -> move(0, 1, rtl)
            EditingPanelView.KEY_HOME, EditingPanelView.KEY_END -> {
                val end = key == EditingPanelView.KEY_END
                if (selectMode) logic.edit(text = false) { selection.toLineEdge(it, end) } else logic.edit(text = false) { it.moveToLineEdge(end) }
            }
            EditingPanelView.KEY_SELECT -> {
                selectMode = !selectMode
                selection.reset()
                host.editingChanged()
            }
            EditingPanelView.KEY_SELECT_WORD -> {
                selection.reset()
                if (logic.edit(text = false) { TextSelection.selectWord(it) }) selectMode = true
                host.editingChanged()
            }
            EditingPanelView.KEY_SELECT_ALL -> {
                selection.reset()
                logic.edit(text = false) { it.selectionAction(TextEditor.ACTION_SELECT_ALL) }
                selectMode = true
                host.editingChanged()
            }
            EditingPanelView.KEY_COPY -> logic.edit(text = false) { copy(it) }
            EditingPanelView.KEY_CUT -> {
                logic.edit { ed -> ed.hasSelection() && ed.selectionAction(TextEditor.ACTION_CUT) }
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
        if (selectMode) logic.edit(text = false) { selection.move(it, columns, r, rtl) } else logic.moveCursor(columns, r, rtl)
    }

    /**
     * Copies the selection with the field's own copy, so the app's rules apply (a password field copies nothing). The keyboard
     * itself never reads or changes the clipboard (see docs/PRIVACY.md): cut and paste are the field's own too (a field that
     * refuses to copy does not cut), and the undo history picks up what they did from where the field's caret lands.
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
        if (columns != 0 || r != 0) logic.edit(text = false) { selection.move(it, columns, r, logic.rtl) }
        return true
    }

    fun trackpadEnd() {
        trackpadSelecting = false
    }

    companion object {
        private val ARROWS = intArrayOf(EditingPanelView.KEY_LEFT, EditingPanelView.KEY_RIGHT)

        /** The toolbar button id (see [ToolbarItem.id]) of a [ToolbarChoice] id. */
        fun idOf(choice: String): Int = ToolbarChoice.ALL.indexOf(choice) + 1

        /** The Translate button's id: not a [ToolbarChoice] (it is not one of the buttons the user arranges; see [translateOffered]). */
        const val TRANSLATE_ID = 1000

        /** The Clipboard button's id: not a [ToolbarChoice] either (see [clipboardOffered]). */
        const val CLIPBOARD_ID = 1001

        /** The Writing help button's id: not a [ToolbarChoice] either (see [writingOffered]). */
        const val WRITING_ID = 1002
    }
}
