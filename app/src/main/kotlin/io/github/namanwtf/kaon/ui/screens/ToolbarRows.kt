package io.github.namanwtf.kaon.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.settings.ToolbarChoice
import io.github.namanwtf.kaon.ui.components.ActionRow
import io.github.namanwtf.kaon.ui.components.PrefSwitchRow
import io.github.namanwtf.kaon.ui.components.PrefsModel
import io.github.namanwtf.kaon.ui.components.RowDivider

/**
 * The toolbar's own rows under "Show toolbar button": the 0.1.13 toolbar exactly ([KaonPrefs.toolbarClassic]), and the
 * buttons and their order ([KaonPrefs.toolbarItems]), chosen in a dialog with a box per button and buttons to move it.
 */
@Composable
internal fun ToolbarChoiceRows(model: PrefsModel) {
    val shown = model.read { toolbarButton }
    val classic = model.read { toolbarClassic }
    RowDivider()
    PrefSwitchRow(model, R.string.ui_toolbar_classic, KaonPrefs::toolbarClassic, summary = R.string.ui_toolbar_classic_summary, enabled = shown)
    RowDivider()
    val items = model.read { toolbarItems }
    var open by rememberSaveable { mutableStateOf(false) }
    val names = items.map { stringResource(shortName(it)) }
    ActionRow(
        title = stringResource(R.string.ui_toolbar_items),
        summary = if (names.isEmpty()) stringResource(R.string.ui_toolbar_items_none) else names.joinToString(", "),
        onClick = { open = true },
        enabled = shown && !classic,
    )
    if (open) ToolbarItemsDialog(model, onDone = { open = false })
}

@Composable
private fun ToolbarItemsDialog(model: PrefsModel, onDone: () -> Unit) {
    val items = model.read { toolbarItems }
    // the buttons shown first, in their order; then the others, in their usual order
    val order = items + ToolbarChoice.ALL.filter { it !in items }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.ui_toolbar_items)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.ui_toolbar_items_dialog), style = MaterialTheme.typography.bodyMedium)
                for (id in order) {
                    val on = id in items
                    val name = stringResource(longName(id))
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = on,
                            onCheckedChange = { model.prefs.toolbarItems = ToolbarChoice.toggle(model.prefs.toolbarItems, id, it) },
                            modifier = Modifier.semantics { contentDescription = name },
                        )
                        Text(name, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodyLarge)
                        val i = items.indexOf(id)
                        val up = stringResource(R.string.ui_toolbar_items_up, name)
                        val down = stringResource(R.string.ui_toolbar_items_down, name)
                        IconButton(
                            onClick = { model.prefs.toolbarItems = ToolbarChoice.move(model.prefs.toolbarItems, id, -1) },
                            enabled = on && i > 0,
                        ) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = up) }
                        IconButton(
                            onClick = { model.prefs.toolbarItems = ToolbarChoice.move(model.prefs.toolbarItems, id, 1) },
                            enabled = on && i in 0 until items.size - 1,
                        ) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = down) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.ui_toolbar_items_done)) } },
        dismissButton = {
            TextButton(onClick = { model.prefs.toolbarItems = ToolbarChoice.DEFAULT }) { Text(stringResource(R.string.ui_toolbar_items_reset)) }
        },
    )
}

private fun shortName(id: String): Int = when (id) {
    ToolbarChoice.EDIT -> R.string.toolbar_edit
    ToolbarChoice.UNDO -> R.string.toolbar_undo
    ToolbarChoice.REDO -> R.string.toolbar_redo
    ToolbarChoice.PASTE -> R.string.toolbar_paste
    ToolbarChoice.ONE_HANDED -> R.string.toolbar_one_handed
    ToolbarChoice.FLOAT -> R.string.toolbar_float
    ToolbarChoice.INCOGNITO -> R.string.toolbar_incognito
    ToolbarChoice.EMOJI -> R.string.toolbar_emoji
    else -> R.string.toolbar_settings
}

private fun longName(id: String): Int = when (id) {
    ToolbarChoice.EDIT -> R.string.ui_toolbar_item_edit
    ToolbarChoice.UNDO -> R.string.ui_toolbar_item_undo
    ToolbarChoice.REDO -> R.string.ui_toolbar_item_redo
    ToolbarChoice.PASTE -> R.string.ui_toolbar_item_paste
    ToolbarChoice.ONE_HANDED -> R.string.ui_toolbar_item_one_handed
    ToolbarChoice.FLOAT -> R.string.ui_toolbar_item_float
    ToolbarChoice.INCOGNITO -> R.string.ui_toolbar_item_incognito
    ToolbarChoice.EMOJI -> R.string.ui_toolbar_item_emoji
    else -> R.string.ui_toolbar_item_settings
}
