package io.github.namanwtf.kaon.keyboard.theme

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Material You palettes for tests, made the way the system makes them: each `system_<palette>_<N>` colour has the tone (CIE L*)
 * 100 - N/10 at the palette's hue and chroma (chroma lowered until the colour fits in sRGB). A theme that is readable with
 * these is readable with any wallpaper, because readability depends on the tones, which every wallpaper shares.
 */
object TonalPalettes {
    private fun labToArgb(l: Double, a: Double, b: Double): Int? {
        val fy = (l + 16) / 116
        val fx = fy + a / 500
        val fz = fy - b / 200
        fun inv(t: Double) = if (t.pow(3) > 0.008856) t.pow(3) else (116 * t - 16) / 903.3
        val x = 0.95047 * inv(fx)
        val y = if (l > 8) fy.pow(3) else l / 903.3
        val z = 1.08883 * inv(fz)
        val rl = 3.2406 * x - 1.5372 * y - 0.4986 * z
        val gl = -0.9689 * x + 1.8758 * y + 0.0415 * z
        val bl = 0.0557 * x - 0.2040 * y + 1.0570 * z
        fun gamma(v: Double) = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
        val r = gamma(rl); val g = gamma(gl); val bb = gamma(bl)
        if (r < -0.001 || r > 1.001 || g < -0.001 || g > 1.001 || bb < -0.001 || bb > 1.001) return null
        fun ch(v: Double) = (v.coerceIn(0.0, 1.0) * 255 + 0.5).toInt()
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(bb)
    }

    /** The colour of tone [tone] at [hueDeg] with at most [chroma]. */
    fun tone(tone: Double, hueDeg: Double, chroma: Double): Int {
        var c = chroma
        val h = Math.toRadians(hueDeg)
        while (true) {
            labToArgb(tone, c * cos(h), c * sin(h))?.let { return it }
            c -= 0.5
            if (c <= 0) return labToArgb(tone, 0.0, 0.0)!!
        }
    }

    private fun n(index: Int) = 100.0 - index / 10.0

    /** A palette for wallpaper hue [hue]; [vivid] gives the strong chroma of a colourful wallpaper. */
    fun palette(hue: Double, vivid: Boolean = true): DynamicPalette {
        val a1 = if (vivid) 48.0 else 16.0
        fun n1(i: Int) = tone(n(i), hue, 4.0)
        fun n2(i: Int) = tone(n(i), hue, 8.0)
        fun p1(i: Int) = tone(n(i), hue, a1)
        fun p2(i: Int) = tone(n(i), hue, a1 / 3)
        fun p3(i: Int) = tone(n(i), hue + 60, a1 / 2)
        return DynamicPalette(
            neutral1_0 = n1(0), neutral1_10 = n1(10), neutral1_50 = n1(50), neutral1_100 = n1(100), neutral1_200 = n1(200),
            neutral1_300 = n1(300), neutral1_700 = n1(700), neutral1_800 = n1(800), neutral1_900 = n1(900),
            neutral2_100 = n2(100), neutral2_200 = n2(200), neutral2_700 = n2(700), neutral2_800 = n2(800),
            accent1_100 = p1(100), accent1_200 = p1(200), accent1_600 = p1(600), accent1_700 = p1(700), accent1_800 = p1(800),
            neutral1_400 = n1(400), neutral2_50 = n2(50), neutral2_600 = n2(600), neutral2_900 = n2(900),
            accent1_50 = p1(50), accent1_300 = p1(300), accent1_900 = p1(900),
            accent2_50 = p2(50), accent2_100 = p2(100), accent2_200 = p2(200), accent2_600 = p2(600), accent2_700 = p2(700),
            accent2_800 = p2(800), accent2_900 = p2(900),
            accent3_100 = p3(100), accent3_200 = p3(200), accent3_600 = p3(600), accent3_800 = p3(800),
        )
    }

    /** Wallpapers all round the colour wheel, colourful and quiet. */
    val samples: Map<String, DynamicPalette> = buildMap {
        for (hue in listOf(0.0, 30.0, 60.0, 100.0, 140.0, 180.0, 220.0, 260.0, 300.0, 330.0)) {
            put("hue ${hue.toInt()}", palette(hue, vivid = true))
            put("hue ${hue.toInt()} quiet", palette(hue, vivid = false))
        }
    }
}
