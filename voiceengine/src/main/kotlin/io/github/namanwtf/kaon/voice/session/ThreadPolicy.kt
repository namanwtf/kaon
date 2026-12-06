package io.github.namanwtf.kaon.voice.session

/** CPU thread choice for the model. */
object ThreadPolicy {
    /** Explicit request is honoured (1..8); otherwise half the cores, at least 2 and at most 4 (big.LITTLE friendly). */
    fun resolve(requested: Int, cores: Int): Int =
        if (requested > 0) requested.coerceIn(1, 8) else ((cores + 1) / 2).coerceIn(2, 4)
}
