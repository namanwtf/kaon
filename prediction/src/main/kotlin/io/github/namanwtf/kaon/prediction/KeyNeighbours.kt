package io.github.namanwtf.kaon.prediction

/** The centre of a letter key in any consistent unit (pixels, dp, key widths). */
data class KeyCentre(val x: Float, val y: Float)

/**
 * Which letter keys sit next to each other on a layout. Used by the typo model: pressing a neighbouring key instead
 * of the intended one is a much more likely mistake than any other substitution, so it costs less.
 *
 * Build one with [neighbours] from a layout's letter positions.
 */
class KeyNeighbours internal constructor(private val map: Map<Char, Set<Char>>) {
    /** True if the keys of [a] and [b] are neighbours (accents are ignored: "é" counts as "e"). */
    fun areNeighbours(a: Char, b: Char): Boolean {
        if (map.isEmpty()) return false
        val set = map[Folding.fold(a)] ?: return false
        return Folding.fold(b) in set
    }

    /** The neighbours of [letter], empty if the letter has no key. */
    fun of(letter: Char): Set<Char> = map[Folding.fold(letter)] ?: emptySet()

    /** Letters that have a key on the layout. */
    val letters: Set<Char> get() = map.keys

    companion object {
        /** No neighbour information: every substitution costs the same. */
        val NONE = KeyNeighbours(emptyMap())
    }
}

/**
 * Computes key neighbours from letter positions. `letters[i]` has its key centred at `centres[i]`. Two letters are
 * neighbours when their centres are at most [radiusFactor] key pitches apart, where the pitch is the median distance
 * from each key to its nearest other key. The default (1.35) makes the 8 surrounding keys of a staggered QWERTY
 * layout neighbours (diagonals included) but not keys two positions away.
 *
 * Pure function: no state, safe to call from anywhere. Letters are matched case-insensitively (stored lower-case).
 */
fun neighbours(letters: List<Char>, centres: List<KeyCentre>, radiusFactor: Float = 1.35f): KeyNeighbours {
    require(letters.size == centres.size) { "letters and centres must have the same length" }
    val n = letters.size
    if (n < 2) return KeyNeighbours.NONE
    val nearest = FloatArray(n) { i ->
        var best = Float.MAX_VALUE
        for (j in 0 until n) if (j != i) best = minOf(best, dist(centres[i], centres[j]))
        best
    }
    val pitch = nearest.sorted()[n / 2]
    val limit = pitch * radiusFactor
    val out = HashMap<Char, MutableSet<Char>>()
    for (i in 0 until n) {
        val a = letters[i].lowercaseChar()
        val set = out.getOrPut(a) { HashSet() }
        for (j in 0 until n) {
            if (i == j) continue
            val b = letters[j].lowercaseChar()
            if (a != b && dist(centres[i], centres[j]) <= limit) set.add(b)
        }
    }
    return KeyNeighbours(out)
}

/**
 * Convenience for layouts given as rows of letters with a horizontal offset per row (in key widths), e.g.
 * `neighboursFromRows(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), listOf(0f, 0.25f, 0.75f))`.
 */
fun neighboursFromRows(rows: List<String>, rowOffsets: List<Float> = rows.map { 0f }, radiusFactor: Float = 1.35f): KeyNeighbours {
    require(rows.size == rowOffsets.size) { "one offset per row" }
    val letters = ArrayList<Char>()
    val centres = ArrayList<KeyCentre>()
    for ((r, row) in rows.withIndex()) {
        for ((i, c) in row.withIndex()) {
            letters.add(c)
            centres.add(KeyCentre(rowOffsets[r] + i, r.toFloat()))
        }
    }
    return neighbours(letters, centres, radiusFactor)
}

private fun dist(a: KeyCentre, b: KeyCentre): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
}
