package io.github.namanwtf.kaon.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.IntSize
import io.github.namanwtf.kaon.ui.state.SettingFocus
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

/** How much of the screen around the row is brought into view with it: the row sits under the keyboard-free bottom bar otherwise. */
private val MARGIN_ABOVE = 24.dp
private val MARGIN_BELOW = 96.dp

/**
 * How long the row that was asked for stays highlighted: [holdMs] fully, then [fadeMs] fading out (about three seconds in all).
 * When the phone has animations switched off (developer option "Animator duration scale", or "Remove animations" in the
 * accessibility settings) there is no fade: the highlight stays as it is for the same time and then goes.
 */
class GlowPlan(val holdMs: Long, val fadeMs: Long) {
    val totalMs: Long get() = holdMs + fadeMs

    companion object {
        const val TOTAL_MS = 3_000L
        private const val FADE_MS = 800L
        fun of(animationsOn: Boolean) = if (animationsOn) GlowPlan(TOTAL_MS - FADE_MS, FADE_MS) else GlowPlan(TOTAL_MS, 0)
    }
}

/** False when the user has switched system animations off (the animator duration scale is 0). */
fun animationsEnabled(context: Context): Boolean =
    runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }.getOrDefault(true)

/** Set on the row (or section) that a search result asked to show, for as long as the request lasts: lets tests and services find it. */
val SettingAnchored = SemanticsPropertyKey<Boolean>("SettingAnchored")
var SemanticsPropertyReceiver.settingAnchored by SettingAnchored

/**
 * Makes the row that carries [text] findable by settings search. Nothing changes until a search result asks for exactly this
 * text; then, once the screen has settled, the row is scrolled into view with room above it and below it (so that it does not
 * end up under the navigation bar) and it glows for about three seconds (see [GlowPlan]). What TalkBack says is said once for
 * the whole app by [SettingFocusAnnouncer]. (Input focus is not requested: in touch mode a switch or a button does not take
 * it, so it would do nothing.) A row that is not asked for pays one state read, no layout and no drawing.
 *
 * Put it on the row itself, or on the [AnchoredSection] around a heading and the card that belongs to it, so that the controls
 * under a heading come into view with the heading.
 */
@Composable
fun Modifier.settingAnchor(text: String): Modifier {
    val target = LocalSettingFocus.current.target
    if (target == null || target.anchor != text) return this
    return activeAnchor(target.nonce)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.activeAnchor(nonce: Int): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val context = LocalContext.current
    val plan = remember(nonce) { GlowPlan.of(animationsEnabled(context)) }
    val glow = remember(nonce) { Animatable(1f) }
    LaunchedEffect(nonce) {
        delay(SETTLE_MS)
        val above = with(density) { MARGIN_ABOVE.toPx() }
        val below = with(density) { MARGIN_BELOW.toPx() }
        requester.bringIntoView(Rect(0f, -above, size.width.toFloat(), size.height + below))
        delay(plan.holdMs)
        if (plan.fadeMs > 0) glow.animateTo(0f, tween(plan.fadeMs.toInt())) else glow.snapTo(0f)
    }
    val colour = MaterialTheme.colorScheme.primary
    return this
        .onSizeChanged { size = it }
        .bringIntoViewRequester(requester)
        .semantics { settingAnchored = true }
        .drawBehind { drawRect(colour, alpha = 0.16f * glow.value) }
}

/** The line that tells what to do about the row that was asked for, or null: "Turn this on to see ..." for a switch that hides it. */
@Composable
fun settingHint(title: String): String? = LocalSettingFocus.current.target?.takeIf { it.anchor == title }?.hint

/**
 * A heading together with the card of settings under it, as one thing to scroll to: wrap both in it (same spacing as the
 * screen's own) and give it the heading's text, so that a search result for the section shows the controls and not only the title.
 */
@Composable
fun AnchoredSection(anchor: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().settingAnchor(anchor), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/**
 * Says what search found, for TalkBack: a polite live region that sits unseen at the top of the settings and changes its text
 * when a result asks to show a row. (The old way, `announceForAccessibility`, is deprecated and speaks without moving focus.)
 */
@Composable
fun SettingFocusAnnouncer(focus: SettingFocus) {
    val target = focus.target
    val text = if (target == null) "" else {
        val showing = stringResource(R.string.ui_search_showing, target.anchor)
        if (target.hint != null) "$showing. ${target.hint}" else showing
    }
    Box(Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = text })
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
