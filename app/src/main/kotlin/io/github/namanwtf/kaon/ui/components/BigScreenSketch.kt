package io.github.namanwtf.kaon.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.BigScreen
import io.github.namanwtf.kaon.keyboard.BigScreenWidth

/**
 * A small live sketch of a wide screen with the keyboard at the bottom: where the keys go for the chosen width. It moves as
 * the choice changes, so the setting can be understood (and tried) on a phone, which never shows it. Proportions follow
 * [BigScreen] for an 840 dp wide window.
 */
@Composable
fun BigScreenSketch(width: BigScreenWidth, modifier: Modifier = Modifier) {
    val windowDp = 840f
    val share = when (width) {
        BigScreenWidth.FULL -> 1f
        BigScreenWidth.COMFORTABLE -> BigScreen.COMFORTABLE_MAX_DP / windowDp
        BigScreenWidth.LEFT, BigScreenWidth.RIGHT -> BigScreen.SIDE_MAX_DP / windowDp
    }
    val start = when (width) {
        BigScreenWidth.FULL, BigScreenWidth.LEFT -> 0f
        BigScreenWidth.RIGHT -> 1f - share
        BigScreenWidth.COMFORTABLE -> (1f - share) / 2f
    }
    val shownShare by animateFloatAsState(share, label = "sketchShare")
    val shownStart by animateFloatAsState(start, label = "sketchStart")
    val where = stringResource(
        when (width) {
            BigScreenWidth.FULL -> R.string.ui_bs_sketch_full
            BigScreenWidth.COMFORTABLE -> R.string.ui_bs_sketch_comfortable
            BigScreenWidth.LEFT -> R.string.ui_bs_sketch_left
            BigScreenWidth.RIGHT -> R.string.ui_bs_sketch_right
        },
    )
    val description = stringResource(R.string.ui_bs_sketch, where)
    val screen = MaterialTheme.colorScheme.surfaceContainerHighest
    val keys = MaterialTheme.colorScheme.primary
    val key = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(112.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { contentDescription = description },
    ) {
        drawRoundRect(screen, size = size, cornerRadius = CornerRadius(12.dp.toPx()))
        val pad = 6.dp.toPx()
        val usableW = size.width - 2 * pad
        val boardH = size.height * 0.46f
        val left = pad + usableW * shownStart
        val w = usableW * shownShare
        val top = size.height - pad - boardH
        drawRoundRect(keys, Offset(left, top), Size(w, boardH), CornerRadius(6.dp.toPx()))
        // four rows of keys; the number of keys per row grows with the width, as the real keys keep their size
        val rows = 4
        val gap = 2.dp.toPx()
        val rowH = (boardH - gap * (rows + 1)) / rows
        val columns = (10 * shownShare / (BigScreen.COMFORTABLE_MAX_DP / windowDp)).coerceIn(6f, 14f).toInt()
        val keyW = (w - gap * (columns + 1)) / columns
        for (r in 0 until rows) for (c in 0 until columns) {
            drawRoundRect(
                key,
                Offset(left + gap + c * (keyW + gap), top + gap + r * (rowH + gap)),
                Size(keyW, rowH),
                CornerRadius(2.dp.toPx()),
            )
        }
    }
}
