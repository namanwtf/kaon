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

    /** The colour along the bottom edge (for the navigation bar under the keyboard, below Android 15). */
    val bottomColor: Int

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

        /** Where the bottom middle of a (roughly square) area falls along the gradient, and the colour there. */
        override val bottomColor: Int
            get() {
                val rad = Math.toRadians(angleDegrees.toDouble())
                val reach = kotlin.math.abs(kotlin.math.cos(rad)) + kotlin.math.abs(kotlin.math.sin(rad))
                val at = (0.5 + 0.5 * kotlin.math.sin(rad) / reach).toFloat().coerceIn(0f, 1f)
                return colorAt(at)
            }

        /** The colour at [at] (0..1) along the stops, evenly spaced as the shader spaces them. */
        fun colorAt(at: Float): Int {
            if (colors.size == 1) return colors[0]
            val pos = at * (colors.size - 1)
            val i = pos.toInt().coerceIn(0, colors.size - 2)
            return KeyboardTheme.lerpColor(colors[i], colors[i + 1], pos - i)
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

        /** The base colour at the bottom (the base is a top-to-bottom gradient). */
        override val bottomColor: Int get() = colors.last()
    }

    /**
     * The user's own photo, stored processed in the app's private files ([path]; [stamp] changes when it is replaced, so a
     * cached picture is not reused). [dimPercent] darkens it towards black, [blur] softens it further; [average] is its
     * average colour, which the photo theme takes its colours from.
     */
    data class Photo(
        val path: String,
        val stamp: Long,
        val dimPercent: Int,
        val blur: PhotoBlur,
        val average: Int = DEFAULT_AVERAGE,
    ) : Backdrop {
        /** Whatever the photo, its pixels lie between black and white dimmed by [dimPercent]: those two are the extremes. */
        override val samples: IntArray
            get() {
                val v = (255 * keep).toInt().coerceIn(0, 255)
                return intArrayOf(0xFF000000.toInt(), (0xFF shl 24) or (v shl 16) or (v shl 8) or v)
            }

        /** How much of the photo's brightness is kept (1 - dim). */
        val keep: Float get() = 1f - dimPercent / 100f

        /** The photo's average colour as it is drawn, dimmed. */
        val dimmedAverage: Int get() = ThemeContrast.over(withAlpha(0xFF000000.toInt(), 1f - keep), average or (0xFF shl 24))

        override val bottomColor: Int get() = dimmedAverage

        companion object {
            const val DEFAULT_AVERAGE = 0xFF6E6E6E.toInt()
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
