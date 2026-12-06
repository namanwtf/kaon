package io.github.namanwtf.kaon.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Small line icons drawn with canvas primitives on a 24 x 24 grid (no icon library needed). Decorative. */
enum class Glyph { KEYBOARD, GESTURE, PALETTE, GLOBE, MIC, SHIELD, INFO, CHECK, LAYERS, UPDATE, STATS, BOOK, SPARK, UNDO, SMILE, STRIP, FLICK }

@Composable
fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Canvas(modifier.size(size)) { drawGlyph(glyph, tint) }
}

private fun DrawScope.drawGlyph(glyph: Glyph, tint: Color) {
    val u = this.size.minDimension / 24f
    val stroke = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun dot(x: Float, y: Float, r: Float = 1.1f) = drawCircle(tint, r * u, p(x, y))
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = 1.9f * u, cap = StrokeCap.Round)

    when (glyph) {
        Glyph.KEYBOARD -> {
            drawRoundRect(tint, p(2.5f, 5f), Size(19f * u, 14f * u), CornerRadius(3.5f * u), stroke)
            for (x in listOf(6.5f, 10.2f, 13.8f, 17.5f)) dot(x, 9.3f)
            for (x in listOf(8.3f, 12f, 15.7f)) dot(x, 12.7f)
            line(8f, 16f, 16f, 16f)
        }
        Glyph.GESTURE -> {
            val path = Path().apply {
                moveTo(5f * u, 19f * u)
                cubicTo(5f * u, 11f * u, 11f * u, 16f * u, 18f * u, 7f * u)
            }
            drawPath(path, tint, style = stroke)
            line(18f, 7f, 13.6f, 7.6f)
            line(18f, 7f, 17.4f, 11.4f)
            drawCircle(tint, 2.2f * u, p(5f, 19f))
        }
        Glyph.PALETTE -> {
            drawCircle(tint, 9f * u, p(12f, 12f), style = stroke)
            dot(8.3f, 10f, 1.4f)
            dot(12f, 7.6f, 1.4f)
            dot(15.7f, 10f, 1.4f)
            dot(15f, 14.6f, 1.4f)
        }
        Glyph.GLOBE -> {
            drawCircle(tint, 9f * u, p(12f, 12f), style = stroke)
            drawOval(tint, p(8f, 3f), Size(8f * u, 18f * u), style = stroke)
            line(3f, 12f, 21f, 12f)
        }
        Glyph.MIC -> {
            drawRoundRect(tint, p(9f, 3f), Size(6f * u, 11f * u), CornerRadius(3f * u), stroke)
            val arc = Path().apply {
                moveTo(5.5f * u, 11f * u)
                cubicTo(5.5f * u, 20f * u, 18.5f * u, 20f * u, 18.5f * u, 11f * u)
            }
            drawPath(arc, tint, style = stroke)
            line(12f, 17f, 12f, 21f)
        }
        Glyph.SHIELD -> {
            val shield = Path().apply {
                moveTo(12f * u, 3f * u)
                lineTo(19.5f * u, 6f * u)
                lineTo(19.5f * u, 11.5f * u)
                cubicTo(19.5f * u, 16f * u, 16f * u, 19.5f * u, 12f * u, 21f * u)
                cubicTo(8f * u, 19.5f * u, 4.5f * u, 16f * u, 4.5f * u, 11.5f * u)
                lineTo(4.5f * u, 6f * u)
                close()
            }
            drawPath(shield, tint, style = stroke)
            line(8.7f, 12f, 11f, 14.3f)
            line(11f, 14.3f, 15.5f, 9.6f)
        }
        Glyph.INFO -> {
            drawCircle(tint, 9f * u, p(12f, 12f), style = stroke)
            dot(12f, 7.8f, 1.2f)
            line(12f, 11f, 12f, 16.6f)
        }
        Glyph.CHECK -> {
            line(5f, 12.5f, 9.8f, 17.2f)
            line(9.8f, 17.2f, 19f, 7.2f)
        }
        Glyph.UPDATE -> {
            // an arrow down into a tray
            line(12f, 4f, 12f, 14.5f)
            line(12f, 14.5f, 7.8f, 10.3f)
            line(12f, 14.5f, 16.2f, 10.3f)
            val tray = Path().apply {
                moveTo(4.5f * u, 15f * u)
                lineTo(4.5f * u, 19.5f * u)
                lineTo(19.5f * u, 19.5f * u)
                lineTo(19.5f * u, 15f * u)
            }
            drawPath(tray, tint, style = stroke)
        }
        Glyph.STATS -> {
            // three bars of different height on a baseline
            line(6.5f, 19f, 6.5f, 13f)
            line(12f, 19f, 12f, 5.5f)
            line(17.5f, 19f, 17.5f, 10f)
        }
        Glyph.BOOK -> {
            drawRoundRect(tint, p(4.5f, 4f), Size(15f * u, 16f * u), CornerRadius(2.5f * u), stroke)
            line(9f, 4.5f, 9f, 19.5f)
            line(12.5f, 9f, 16f, 9f)
            line(12.5f, 12.5f, 16f, 12.5f)
        }
        Glyph.SPARK -> {
            val bolt = Path().apply {
                moveTo(13.5f * u, 3f * u)
                lineTo(6f * u, 13.5f * u)
                lineTo(12f * u, 13.5f * u)
                lineTo(10.5f * u, 21f * u)
                lineTo(18f * u, 10.5f * u)
                lineTo(12f * u, 10.5f * u)
                close()
            }
            drawPath(bolt, tint, style = stroke)
        }
        Glyph.UNDO -> {
            line(9f, 5f, 5f, 9f)
            line(5f, 9f, 9f, 13f)
            val back = Path().apply {
                moveTo(5f * u, 9f * u)
                lineTo(14f * u, 9f * u)
                cubicTo(17.5f * u, 9f * u, 19.5f * u, 11.5f * u, 19.5f * u, 14f * u)
                cubicTo(19.5f * u, 16.8f * u, 17.5f * u, 19f * u, 14f * u, 19f * u)
                lineTo(9f * u, 19f * u)
            }
            drawPath(back, tint, style = stroke)
        }
        Glyph.SMILE -> {
            drawCircle(tint, 9f * u, p(12f, 12f), style = stroke)
            dot(9f, 10f, 1.1f)
            dot(15f, 10f, 1.1f)
            val smile = Path().apply {
                moveTo(8.3f * u, 14.2f * u)
                cubicTo(9.5f * u, 17f * u, 14.5f * u, 17f * u, 15.7f * u, 14.2f * u)
            }
            drawPath(smile, tint, style = stroke)
        }
        Glyph.STRIP -> {
            // the suggestion strip: three slots, the middle one picked
            drawRoundRect(tint, p(2.5f, 7.5f), Size(19f * u, 9f * u), CornerRadius(3f * u), stroke)
            line(9f, 9.5f, 9f, 14.5f)
            line(15f, 9.5f, 15f, 14.5f)
        }
        Glyph.FLICK -> {
            // an arrow up out of a key
            drawRoundRect(tint, p(5f, 13f), Size(14f * u, 7f * u), CornerRadius(2.5f * u), stroke)
            line(12f, 10f, 12f, 3.8f)
            line(12f, 3.8f, 8.8f, 7f)
            line(12f, 3.8f, 15.2f, 7f)
        }
        Glyph.LAYERS -> {
            val top = Path().apply {
                moveTo(12f * u, 4f * u)
                lineTo(21f * u, 9f * u)
                lineTo(12f * u, 14f * u)
                lineTo(3f * u, 9f * u)
                close()
            }
            drawPath(top, tint, style = stroke)
            line(3f, 13.2f, 12f, 18.2f)
            line(12f, 18.2f, 21f, 13.2f)
        }
    }
}
