package io.github.namanwtf.kaon.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ui.state.LocalDisclosure
import io.github.namanwtf.kaon.ui.state.LocalSettingFocus
import kotlinx.coroutines.delay

/** How long the screen gets to finish sliding in before the row is scrolled to. */
private const val SETTLE_MS = 180L

/**
 * Makes the row that carries [text] findable by settings search. Nothing changes until a search result asks for exactly this
 * text; then the row scrolls into view, glows for about two seconds and TalkBack says what was found. A row that is not asked
 * for pays one state read, no layout and no drawing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.settingAnchor(text: String): Modifier {
    val target = LocalSettingFocus.current.target
    if (target == null || target.anchor != text) return this
    val requester = remember { BringIntoViewRequester() }
    val glow = remember(target.nonce) { Animatable(0f) }
    val view = LocalView.current
    val announcement = stringResource(R.string.ui_search_showing, text)
    LaunchedEffect(target.nonce) {
        delay(SETTLE_MS)
        requester.bringIntoView()
        @Suppress("DEPRECATION")
        view.announceForAccessibility(announcement)
        glow.snapTo(1f)
        delay(900)
        glow.animateTo(0f, tween(900))
    }
    val colour = MaterialTheme.colorScheme.primary
    return this
        .bringIntoViewRequester(requester)
        .drawBehind { drawRect(colour, alpha = 0.16f * glow.value) }
}

/**
 * A group of settings that can be folded away: a card with a title, a short summary (what is on inside, say) and an arrow.
 * It starts open when [defaultOpen] (all groups of settings that existed before the groups did), closed otherwise, and what the user chose is remembered (see `DisclosureState`). [id] is a `SettingGroups` constant.
 * Search opens the group that holds a result before it scrolls there.
 */
@Composable
fun DisclosureGroup(
    id: String,
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    defaultOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = LocalDisclosure.current
    val open = state.isOpen(id, defaultOpen)
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "disclosureArrow")
    val source = remember { MutableInteractionSource() }
    val expanded = stringResource(R.string.ui_group_expanded)
    val collapsed = stringResource(R.string.ui_group_collapsed)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .pressScale(source)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(
                    interactionSource = source,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClickLabel = stringResource(if (open) R.string.ui_group_close else R.string.ui_group_open),
                    onClick = { state.toggle(id, defaultOpen) },
                )
                .semantics { stateDescription = if (open) expanded else collapsed }
                .heightIn(min = 64.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (summary != null) {
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.rotate(turn),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}
