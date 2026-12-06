package io.github.namanwtf.kaon.stats

import java.text.NumberFormat
import java.util.Locale

/** How the totals are written on the screen. Pure (java.text only), so it is unit tested on the JVM. */
object StatsFormat {
    /** A whole number with the locale's digit grouping: `5,003` in English, `5.003` in German, `5 003` in French. */
    fun number(value: Long, locale: Locale): String = NumberFormat.getIntegerInstance(locale).format(value.coerceAtLeast(0L))

    /** From here a card shows a short form (`1.2M`) so that it fits at any font size; TalkBack still reads [number]. */
    const val COMPACT_FROM = 1_000_000L

    /** What a card shows: [number] below [compactFrom] (a million, or a hundred thousand in narrow cards), the locale's short form above (`1.2M`, `1,2 Mio.`). */
    fun display(value: Long, locale: Locale, compactFrom: Long = COMPACT_FROM): String {
        if (value < compactFrom) return number(value, locale)
        return try {
            android.icu.text.CompactDecimalFormat.getInstance(locale, android.icu.text.CompactDecimalFormat.CompactStyle.SHORT).format(value)
        } catch (_: Exception) {
            number(value, locale)
        } catch (_: LinkageError) {
            number(value, locale) // not on the JVM unit tests' class path
        }
    }

    /**
     * [share] (0.0 to 1.0) as a whole percent in the locale's style (`37%`, `37 %`). A share above zero that rounds to nothing
     * is not shown as 0 and a share below one that rounds to 100 is not shown as 100: the bar and the words agree with the
     * facts.
     */
    fun percent(share: Double, locale: Locale): String =
        NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 0 }.format(percentValue(share) / 100.0)

    /** The whole percent behind [percent]: 0 only for a share of exactly 0, 100 only for exactly 1. */
    fun percentValue(share: Double): Int {
        val s = share.coerceIn(0.0, 1.0)
        val p = Math.round(s * 100.0).toInt()
        return when {
            s > 0.0 && p == 0 -> 1
            s < 1.0 && p == 100 -> 99
            else -> p
        }
    }
}
