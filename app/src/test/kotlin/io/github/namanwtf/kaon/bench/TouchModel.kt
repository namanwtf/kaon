package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.KeyboardGeometry
import io.github.namanwtf.kaon.keyboard.KeyboardLayout
import io.github.namanwtf.kaon.keyboard.LayerKind
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import java.util.Random
import kotlin.math.sqrt

/**
 * Simulated taps: a 2D Gaussian around the centre of the intended key, after the dual Gaussian distribution model of finger
 * touch (Bi and Zhai, "Predicting Finger-Touch Accuracy Based on the Dual Gaussian Distribution Model", UIST 2016; the model
 * of Bi, Li and Zhai, "FFitts law", CHI 2013): the spread in each direction is
 *
 *     sigma^2 = alpha * W^2 + sigma_a^2      (W = the key's size in that direction, in mm)
 *
 * with the paper's generic finger parameters alpha_x = 0.0075, sigma_a,x^2 = 1.296 mm^2, alpha_y = 0.0108,
 * sigma_a,y^2 = 1.153 mm^2 (read as variances; see docs/BENCHMARK.md for how sure that reading is). The keyboard is the
 * shipped layout laid out 1080 px wide ([SwipeTestSupport.geometry]: rows of 150 px, gaps of 10 px), and 1080 px is taken as
 * 68 mm, the width of a 6.5 inch phone, so a QWERTY letter key is about 6.2 x 8.8 mm.
 *
 * The touch goes to the key the keyboard's own hit test gives ([KeyboardGeometry.keyAt]). A touch that lands on a key that is
 * not a letter (shift, delete, the space bar) is drawn again: the bench measures letter slips, not stray presses.
 */
class TouchModel(val id: String, val title: String, val spreadScale: Double, val offsetDownMm: Double) {
    companion object {
        const val MM_PER_PX = 68.0 / 1080.0
        const val ALPHA_X = 0.0075
        const val SIGMA_A_X2 = 1.296
        const val ALPHA_Y = 0.0108
        const val SIGMA_A_Y2 = 1.153

        /**
         * Mean offset of a thumb's touches from the key centre, 1.86 mm, attributed to Lehmann and Kipp ("How to Hold Your Phone
         * When Tapping", MobileHCI 2018) for one-thumb tapping. The figure and its direction (down here) could not be checked
         * against the paper's full text: docs/BENCHMARK.md treats n3 as a modelling choice, not a measured constant.
         */
        const val THUMB_OFFSET_MM = 1.86

        val LEVELS = listOf(
            TouchModel("n1", "dual Gaussian, generic finger", 1.0, 0.0),
            TouchModel("n2", "1.5x the spread (hurried typing)", 1.5, 0.0),
            TouchModel("n3", "dual Gaussian + thumb offset 1.86 mm down", 1.0, THUMB_OFFSET_MM),
        )
    }

    /** One layout laid out as the bench types on it. */
    class Board(layoutId: String) {
        val layout: KeyboardLayout = SwipeTestSupport.repo.resolve(layoutId, LayerKind.LETTERS, FieldVariant.TEXT, false)
        val g = KeyboardGeometry().also { it.layout(layout, 1080f, 0f, 1080f, 150f, 10f, 10f, 6f, 8f) }

        /** Where the last tap of [tap] went down (pixels). */
        var lastX = 0f
        var lastY = 0f

        /** Index of the letter key that types [lower], or -1. */
        fun keyOf(lower: String): Int = layout.keys.indices.firstOrNull { layout.keys[it].type == KeyType.LETTER && layout.keys[it].text == lower } ?: -1
    }

    /** The key a tap meant for key [k] lands on (always a letter key). */
    fun tap(board: Board, k: Int, rnd: Random): Int {
        val g = board.g
        val wMm = g.keyWidth(k) * MM_PER_PX
        val hMm = g.keyHeight(k) * MM_PER_PX
        val sx = sqrt(ALPHA_X * wMm * wMm + SIGMA_A_X2) * spreadScale / MM_PER_PX
        val sy = sqrt(ALPHA_Y * hMm * hMm + SIGMA_A_Y2) * spreadScale / MM_PER_PX
        val dy = offsetDownMm / MM_PER_PX
        repeat(50) {
            val x = g.centerX(k) + rnd.nextGaussian() * sx
            val y = g.centerY(k) + dy + rnd.nextGaussian() * sy
            val hit = g.keyAt(x.toFloat(), y.toFloat())
            if (hit >= 0 && board.layout.keys[hit].type == KeyType.LETTER) {
                board.lastX = x.toFloat()
                board.lastY = y.toFloat()
                return hit
            }
        }
        board.lastX = g.centerX(k)
        board.lastY = g.centerY(k)
        return k
    }

    /** Spread in key widths and key heights, for the report. */
    fun spreadInKeys(board: Board): Pair<Double, Double> {
        val k = board.keyOf("g").takeIf { it >= 0 } ?: board.keyOf("a")
        val g = board.g
        val wMm = g.keyWidth(k) * MM_PER_PX
        val hMm = g.keyHeight(k) * MM_PER_PX
        val sx = sqrt(ALPHA_X * wMm * wMm + SIGMA_A_X2) * spreadScale
        val sy = sqrt(ALPHA_Y * hMm * hMm + SIGMA_A_Y2) * spreadScale
        return sx / ((g.keyWidth(k) + 10f) * MM_PER_PX) to sy / (150.0 * MM_PER_PX)
    }
}
