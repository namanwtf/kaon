package io.github.namanwtf.kaon.ui.components

import android.content.ContentResolver
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.namanwtf.kaon.ui.state.GestureFrame
import io.github.namanwtf.kaon.ui.state.GestureKind
import io.github.namanwtf.kaon.ui.state.GestureMotion
import kotlin.math.roundToInt

/**
 * A tiny looping illustration of a gesture: a mini keyboard, a fingertip that does the gesture, and what it causes.
 * Drawn on a canvas from [GestureMotion] keyframes; the loop only runs while this is on screen. When the system's
 * animator duration scale is 0 (animations switched off in the developer options or by a battery saver) no loop is
 * created at all and one representative frame is shown instead.
 */
@Composable
fun GestureIllustration(kind: GestureKind, description: String, modifier: Modifier = Modifier) {
    val resolver = LocalContext.current.contentResolver
    val animate = remember(resolver) { animationsEnabled(resolver) }
    val t: State<Float> = if (animate) {
        rememberInfiniteTransition(label = "gesture").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(GestureMotion.LOOP_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "loop",
        )
    } else {
        remember { mutableFloatStateOf(GestureMotion.STILL_T) }
    }
    val measurer = rememberTextMeasurer()
    val scheme = MaterialTheme.colorScheme
    val screen = scheme.surfaceContainerLowest
    val key = scheme.surfaceContainerHighest
    val keyText = scheme.onSurfaceVariant
    val text = scheme.onSurface
    val accent = scheme.primary
    val onAccent = scheme.onPrimary
    val violet = scheme.secondary

    Canvas(
        modifier
            .fillMaxWidth()
            .height(160.dp)
            .semantics { contentDescription = description },
    ) {
        // t.value is read here, in the draw phase: the loop redraws the canvas without recomposing anything
        val f = GestureMotion.frame(kind, t.value)
        drawScene(kind, f, measurer, Palette(screen, key, keyText, text, accent, onAccent, violet))
    }
}

/** False when the user has switched system animations off (animator duration scale 0). */
private fun animationsEnabled(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

private class Palette(
    val screen: Color,
    val key: Color,
    val keyText: Color,
    val text: Color,
    val accent: Color,
    val onAccent: Color,
    val violet: Color,
)

private val TOP_ROW = "qwertyuiop"
private val DIGIT_ROW = "1234567890"
private val MID_ROW = "asdfghjkl"
private val LOW_ROW = "zxcvbnm"

private fun DrawScope.drawScene(kind: GestureKind, f: GestureFrame, m: TextMeasurer, c: Palette) {
    val w = size.width
    val h = size.height
    val corner = 22.dp.toPx()
    drawRoundRect(c.screen, Offset.Zero, size, CornerRadius(corner))

    val textStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.text)
    val labelStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = c.keyText)

    // text field strip
    val textX = 16.dp.toPx()
    val textY = 0.07f * h

    // keyboard
    val rowsY = floatArrayOf(GestureMotion.ROW1_Y, GestureMotion.ROW2_Y, GestureMotion.ROW3_Y, GestureMotion.SPACE_Y)
    val keyH = 0.125f * h
    val gap = 4.dp.toPx()
    val dim = if (kind == GestureKind.TRACKPAD) 1f - 0.65f * f.touch else 1f
    val symbols = if (kind == GestureKind.SWIPE_DOWN_SYMBOLS) f.effect else 0f

    fun keyAt(cx: Float, cy: Float, kw: Float, fill: Color, alpha: Float = 1f) {
        drawRoundRect(
            fill.copy(alpha = fill.alpha * alpha),
            Offset(cx - kw / 2f, cy - keyH / 2f),
            Size(kw, keyH),
            CornerRadius(6.dp.toPx()),
        )
    }

    fun label(s: String, cx: Float, cy: Float, color: Color) {
        val r = m.measure(s, labelStyle.copy(color = color))
        drawText(r, topLeft = Offset(cx - r.size.width / 2f, cy - r.size.height / 2f))
    }

    // row 1: letters (or digits after a swipe down)
    val kw1 = w / 10f
    for (i in TOP_ROW.indices) {
        val cx = (i + 0.5f) * kw1
        val cy = rowsY[0] * h
        keyAt(cx, cy, kw1 - gap, c.key, dim)
        label(TOP_ROW[i].toString(), cx, cy, c.keyText.copy(alpha = (1f - symbols) * dim))
        if (symbols > 0f) label(DIGIT_ROW[i].toString(), cx, cy, c.accent.copy(alpha = symbols))
    }
    // row 2
    for (i in MID_ROW.indices) {
        val cx = 0.05f * w + (i + 0.5f) * kw1
        val cy = rowsY[1] * h
        keyAt(cx, cy, kw1 - gap, c.key, dim)
        val s = "@#\$_&-+()"[i].toString()
        label(MID_ROW[i].toString(), cx, cy, c.keyText.copy(alpha = (1f - symbols) * dim))
        if (symbols > 0f) label(s, cx, cy, c.accent.copy(alpha = symbols))
    }
    // row 3: shift, letters, delete
    for (i in LOW_ROW.indices) {
        val cx = 0.15f * w + (i + 0.5f) * kw1
        val cy = rowsY[2] * h
        keyAt(cx, cy, kw1 - gap, c.key, dim)
        label(LOW_ROW[i].toString(), cx, cy, c.keyText.copy(alpha = dim))
    }
    keyAt(0.075f * w, rowsY[2] * h, 1.4f * kw1 - gap, c.key, 0.6f * dim)
    val deleteHot = kind == GestureKind.SWIPE_LEFT_DELETE
    keyAt(0.925f * w, rowsY[2] * h, 1.4f * kw1 - gap, if (deleteHot) c.accent else c.key, (if (deleteHot) 0.35f + 0.4f * f.touch else 0.6f))
    // delete glyph: an arrow pointing left
    run {
        val cx = 0.925f * w
        val cy = rowsY[2] * h
        val a = 5.dp.toPx()
        val p = Path().apply {
            moveTo(cx + a, cy)
            lineTo(cx - a, cy)
            moveTo(cx - a + 3.dp.toPx(), cy - 3.dp.toPx())
            lineTo(cx - a, cy)
            lineTo(cx - a + 3.dp.toPx(), cy + 3.dp.toPx())
        }
        drawPath(p, c.keyText, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    // row 4: space bar
    val spaceCy = rowsY[3] * h
    val spaceHot = kind == GestureKind.TRACKPAD
    keyAt(0.5f * w, spaceCy, 0.56f * w, if (spaceHot) c.accent else c.key, if (spaceHot) 0.25f + 0.5f * f.touch else 1f)
    keyAt(0.12f * w, spaceCy, 0.2f * w - gap, c.key, 0.6f * dim)
    keyAt(0.88f * w, spaceCy, 0.2f * w - gap, c.key, 0.6f * dim)

    // what the gesture does, in the text strip
    when (kind) {
        GestureKind.FLICK_UP -> {
            val inserted = f.effect > 0.85f
            val s = if (inserted) "Hello world" else "Hello "
            val r = m.measure(s, textStyle)
            drawText(r, topLeft = Offset(textX, textY))
            // the predicted word rises from the key under the finger
            if (f.effect > 0f && !inserted) {
                val chip = m.measure("world", textStyle.copy(color = c.onAccent))
                val cw = chip.size.width + 20.dp.toPx()
                val ch = chip.size.height + 8.dp.toPx()
                val cx = (f.fingerX * w).coerceIn(cw / 2f + 6.dp.toPx(), w - cw / 2f - 6.dp.toPx())
                val cy = f.fingerY * h - 34.dp.toPx() * f.effect
                drawRoundRect(c.accent.copy(alpha = f.effect), Offset(cx - cw / 2f, cy - ch / 2f), Size(cw, ch), CornerRadius(ch / 2f))
                drawText(chip, topLeft = Offset(cx - chip.size.width / 2f, cy - chip.size.height / 2f), alpha = f.effect)
            }
        }
        GestureKind.SWIPE_LEFT_DELETE -> {
            val word = "world"
            val keep = word.length - (f.effect * word.length).roundToInt()
            val s = "Hello " + word.take(keep)
            drawText(m.measure(s, textStyle), topLeft = Offset(textX, textY))
        }
        GestureKind.SWIPE_DOWN_SYMBOLS -> {
            drawText(m.measure("Total: 12", textStyle), topLeft = Offset(textX, textY))
        }
        GestureKind.TRACKPAD -> {
            val s = "Hello world"
            val r = m.measure(s, textStyle)
            drawText(r, topLeft = Offset(textX, textY))
            val cx = textX + r.size.width * f.effect
            drawLine(
                c.accent,
                Offset(cx, textY - 2.dp.toPx()),
                Offset(cx, textY + r.size.height + 2.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        GestureKind.SWIPE_TYPING -> {
            val done = f.effect >= 1f
            drawText(m.measure(if (done) "hello" else "", textStyle), topLeft = Offset(textX, textY))
            // the trail behind the finger
            val upTo = GestureMotion.ease(f.effect)
            val trail = Path()
            val pts = GestureMotion.SWIPE_PATH
            val steps = 28
            for (i in 0..steps) {
                val (x, y) = GestureMotion.along(pts, upTo * i / steps)
                if (i == 0) trail.moveTo(x * w, y * h) else trail.lineTo(x * w, y * h)
            }
            if (f.touch > 0f && upTo > 0f) {
                drawPath(
                    trail,
                    c.violet.copy(alpha = 0.85f),
                    style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }

    // the fingertip
    if (f.touch > 0.01f) {
        val cx = f.fingerX * w
        val cy = f.fingerY * h
        val r = 13.dp.toPx() * (0.8f + 0.2f * f.touch)
        drawCircle(c.accent.copy(alpha = 0.22f * f.touch), r * 1.9f, Offset(cx, cy))
        drawCircle(c.accent.copy(alpha = 0.95f * f.touch), r, Offset(cx, cy))
        drawCircle(c.onAccent.copy(alpha = 0.9f * f.touch), r, Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
    }
}
