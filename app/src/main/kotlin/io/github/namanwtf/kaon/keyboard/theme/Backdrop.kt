package io.github.namanwtf.kaon.keyboard.theme

/**
 * A picture behind the whole keyboard area: the suggestion strip, the keys, the emoji panel, the margins on a big screen and
 * the gap of a split keyboard. Plain data, so a theme with a backdrop still compares with `==`; the Android side
 * ([io.github.namanwtf.kaon.keyboard.theme.BackdropDrawable]) draws it from a picture it renders once per size.
 *
 * [samples] are the colours a pixel of the backdrop can take, as far as the theme is concerned: the contrast checks put the
 * keys, the strip and their text over every one of them (see [ThemeContrast]).
 */
sealed interface Backdrop {
    val samples: IntArray

    /** A soft gradient through [colors], at [angleDegrees] (0 = left to right, 90 = top to bottom). */
    data class Gradient(val colors: List<Int>, val angleDegrees: Int) : Backdrop {
        override val samples: IntArray
            get() {
                // every colour on the way: between two stops the gradient passes through their blends
                val out = ArrayList<Int>()
                for (i in 0 until colors.size - 1) for (k in 0..8) out += KeyboardTheme.lerpColor(colors[i], colors[i + 1], k / 8f)
                if (colors.size == 1) out += colors[0]
                return out.toIntArray()
            }
    }

    /**
     * A texture drawn in code ([PatternKind]): no image files, nothing downloaded. [colors] are the base colours (a vertical
     * gradient from the first to the second) and the ink of the motif; [inkAlpha] is the most the motif covers the base.
     */
    data class Pattern(val kind: PatternKind, val colors: List<Int>, val ink: Int, val inkAlpha: Float) : Backdrop {
        override val samples: IntArray
            get() {
                val out = ArrayList<Int>()
                val bases = Gradient(colors, 90).samples
                for (b in bases) {
                    out += b
                    out += ThemeContrast.over(withAlpha(ink, inkAlpha), b)
                }
                return out.toIntArray()
            }
    }

    /**
     * The user's own photo, stored processed in the app's private files ([path]; [stamp] changes when it is replaced, so a
     * cached picture is not reused). [dimPercent] darkens it towards black, [blur] softens it further.
     */
    data class Photo(val path: String, val stamp: Long, val dimPercent: Int, val blur: PhotoBlur) : Backdrop {
        /** Whatever the photo, its pixels lie between black and white dimmed by [dimPercent]: those two are the extremes. */
        override val samples: IntArray
            get() {
                val keep = 1f - dimPercent / 100f
                val v = (255 * keep).toInt().coerceIn(0, 255)
                return intArrayOf(0xFF000000.toInt(), (0xFF shl 24) or (v shl 16) or (v shl 8) or v)
            }
    }

    companion object {
        fun withAlpha(color: Int, alpha: Float): Int = ((alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or (color and 0xFFFFFF)
    }
}

/** The textures that are drawn in code. The id is stored nowhere; only the theme id is. */
enum class PatternKind {
    /** Soft wind-drawn ridges of sand. */
    DUNES,

    /** A quiet night sky with small stars. */
    STARLIGHT,

    /** Layered waves rising from the bottom. */
    TIDE,

    /** A fine woven texture, like linen paper. */
    LINEN,
}

/** How much more the user's photo is softened beyond the light blur it gets when it is chosen. */
enum class PhotoBlur(val id: String) {
    LIGHT("light"),
    MEDIUM("medium"),
    STRONG("strong");

    companion object {
        fun fromId(id: String?): PhotoBlur = entries.firstOrNull { it.id == id } ?: LIGHT
    }
}
