/*
 * Derived from CleverKeys (https://github.com/tribixbite/CleverKeys), GPL-3.0-only; modified for Kaon.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import java.io.Closeable
import kotlin.math.sqrt

/**
 * Swipe-typing facade: raw touch path → featurize → emissions → beam search over a lexicon →
 * shape rescoring of the best candidates ([ShapeRescoring]; pass null to turn it off).
 *
 * Uses the neural [OnnxEmissionModel] when one is supplied and can be created; if creating or
 * running it fails (no native library, bad model), the engine switches permanently to the
 * [GeometricEmissionModel] fallback, which needs no model and works on any layout.
 *
 * The lexicon does not have to be built for the exact layout: emission columns are mapped onto
 * the lexicon's alphabet by letter, and lexicon letters missing from the layout become
 * unreachable. [decode] is synchronized, so one engine runs one decode at a time; use several
 * engines for parallel decoding.
 *
 * [classic] switches to the matching of Kaon 0.1.22 ([classicNeuralParams], [classicFallbackParams], the same shape
 * rescoring): "Sharper swipe matching" off. The decoders of either matching are built when first used.
 *
 * [shortWords] ("Better short words") rescores a short stroke with the encoder's model by [neuralShortShape] instead of
 * [neuralShape] (a lighter shape weight, [ShapeRescoring.withBetterShortWords]); off, every stroke is rescored as in Kaon
 * 0.1.26. The model-free fallback is not changed by it.
 *
 * [longWords] ("Better long words") decodes a long word with the encoder's model by [neuralLongWords] (its CTC score
 * counts more, [LongWords]); off, or with [neuralLongWords] null, every stroke is decoded as in Kaon 0.1.27. Neither the
 * model-free fallback nor the matching of 0.1.22 ([classic]) is changed by it.
 *
 * [rerank] ("Sharper word choice") orders the best words decoded with the encoder's model once more by [SwipeReranker]
 * (after the shape check and the sentence context); off, or with [neuralReranker] null, every stroke is decoded as in Kaon
 * 0.1.37. Neither the model-free fallback nor the matching of 0.1.22 ([classic]) is changed by it.
 */
class SwipeEngine(
    neural: EmissionModel?,
    private val fallback: EmissionModel = GeometricEmissionModel(),
    neuralParams: SwipeScoringParams = SwipeScoringParams.tunedV4(),
    fallbackParams: SwipeScoringParams = SwipeScoringParams.geometricV4(),
    neuralShape: ShapeRescoring? = ShapeRescoring(),
    fallbackShape: ShapeRescoring? = ShapeRescoring(),
    private val classicNeuralParams: SwipeScoringParams = SwipeScoringParams.tunedV3(),
    private val classicFallbackParams: SwipeScoringParams = SwipeScoringParams.geometricV3(),
    neuralShortShape: ShapeRescoring? = neuralShape?.withBetterShortWords(),
    private val neuralLongWords: LongWords? = LongWords(),
    neuralReranker: DoubleArray? = SwipeReranker.WEIGHTS,
) : Closeable {

    @Volatile
    private var neural: EmissionModel? = neural
    private val neuralDecoder = SwipeBeamDecoder(neuralParams)
    private val fallbackDecoder = SwipeBeamDecoder(fallbackParams)
    private val classicNeuralDecoder by lazy { SwipeBeamDecoder(classicNeuralParams) }
    private val classicFallbackDecoder by lazy { SwipeBeamDecoder(classicFallbackParams) }
    private val neuralRescorer = neuralShape?.let { SwipeShapeRescorer(it) }
    private val neuralShortRescorer = neuralShortShape?.let { SwipeShapeRescorer(it) }
    private val fallbackRescorer = fallbackShape?.let { SwipeShapeRescorer(it) }
    private val reranker = neuralReranker?.let { SwipeReranker(it) }

    /**
     * True: decode with the matching of Kaon 0.1.22 ("Sharper swipe matching" off): every letter of a doubled letter counts
     * in the word's length. Read at the start of each [decode]; may be set from any thread.
     */
    @Volatile
    var classic: Boolean = false

    /**
     * "Better short words" (on by default): a short stroke decoded with the encoder's model is rescored by `neuralShortShape`.
     * False rescores every stroke as Kaon 0.1.26 did. Read at the start of each [decode]; may be set from any thread.
     */
    @Volatile
    var shortWords: Boolean = true

    /**
     * "Better long words" (on by default): a long word decoded with the encoder's model weighs the encoder's score by
     * `neuralLongWords`. False decodes every stroke as Kaon 0.1.27 did. Read at the start of each [decode]; may be set from
     * any thread.
     */
    @Volatile
    var longWords: Boolean = true

    /**
     * "Sharper word choice" (on by default): the best words decoded with the encoder's model are ordered once more by the
     * learned weights of [SwipeReranker]. False decodes every stroke as Kaon 0.1.37 did. Read at the start of each [decode];
     * may be set from any thread.
     */
    @Volatile
    var rerank: Boolean = true

    // scratch for normalised points, grown on demand
    private var nx = DoubleArray(256)
    private var ny = DoubleArray(256)
    private var nt = DoubleArray(256)

    // column map cache: lexicon alphabet column -> layout column
    private var mapLayout: SwipeLayout? = null
    private var mapLexicon: SwipeLexicon? = null
    private var columnMap: IntArray? = null

    /** The error that disabled the neural model, if any. */
    @Volatile
    var neuralFailure: Throwable? = null
        private set

    /** The last error swallowed by [decode] (which never throws), for diagnostics. */
    @Volatile
    var lastDecodeError: Throwable? = null
        private set

    /** True once the neural model has produced emissions for a swipe (so its native session exists and has run). */
    @Volatile
    var neuralHasRun: Boolean = false
        private set

    /** True while the neural model is in use (it may still fail on first use). */
    val usesNeuralModel: Boolean get() = neural != null

    /**
     * Decodes a swipe; [ts] are timestamps in milliseconds. Never throws: invalid input (too
     * few points, `n` larger than an array, non-finite coordinates only) or an internal error
     * yields an empty list.
     *
     * [prior], when given, adjusts the scores of the best candidates (at least [PRIOR_POOL]) after
     * the shape rescoring ([SwipePrior]: the sentence so far); null decodes exactly as without it.
     */
    @Synchronized
    fun decode(
        xs: FloatArray, ys: FloatArray, ts: LongArray, n: Int,
        layout: SwipeLayout, lexicon: SwipeLexicon, topK: Int = DEFAULT_TOP_K, prior: SwipePrior? = null,
    ): List<SwipeCandidate> = guarded {
        if (n > ts.size) return@guarded emptyList()
        decodeInternal(xs, ys, n, layout, lexicon, topK, prior) { ts[it] - ts[0] }
    }

    /** Decodes a swipe; [ts] are timestamps in milliseconds. Never throws (see the other overload). */
    @Synchronized
    fun decode(
        xs: FloatArray, ys: FloatArray, ts: IntArray, n: Int,
        layout: SwipeLayout, lexicon: SwipeLexicon, topK: Int = DEFAULT_TOP_K, prior: SwipePrior? = null,
    ): List<SwipeCandidate> = guarded {
        if (n > ts.size) return@guarded emptyList()
        decodeInternal(xs, ys, n, layout, lexicon, topK, prior) { ts[it].toLong() - ts[0].toLong() }
    }

    private inline fun guarded(block: () -> List<SwipeCandidate>): List<SwipeCandidate> =
        try {
            block()
        } catch (e: Exception) {
            lastDecodeError = e
            emptyList()
        } catch (e: LinkageError) {
            lastDecodeError = e
            emptyList()
        } catch (e: OutOfMemoryError) {
            lastDecodeError = e
            emptyList()
        }

    private inline fun decodeInternal(
        xs: FloatArray, ys: FloatArray, n: Int,
        layout: SwipeLayout, lexicon: SwipeLexicon, topK: Int, prior: SwipePrior?,
        time: (Int) -> Long,
    ): List<SwipeCandidate> {
        if (n < MIN_POINTS || n > xs.size || n > ys.size || topK <= 0) return emptyList()
        if (nx.size < n) {
            val cap = maxOf(n, nx.size * 2)
            nx = DoubleArray(cap); ny = DoubleArray(cap); nt = DoubleArray(cap)
        }
        // keep finite points only, normalised; timestamps must not go backwards
        var m = 0
        var last = 0.0
        var length = 0.0
        var px = 0f
        var py = 0f
        for (i in 0 until n) {
            val x = xs[i]
            val y = ys[i]
            if (!x.isFinite() || !y.isFinite()) continue
            if (m > 0) {
                val dx = (x - px).toDouble()
                val dy = (y - py).toDouble()
                length += sqrt(dx * dx + dy * dy)
            }
            px = x
            py = y
            nx[m] = ((x - layout.originX) / layout.width).toDouble()
            ny[m] = ((y - layout.originY) / layout.height).toDouble()
            val t = time(i).toDouble()
            last = if (t < last) last else t
            nt[m] = last
            m++
        }
        if (m < MIN_POINTS) return emptyList()
        if (length < MIN_LENGTH_KEY_WIDTHS * layout.keyWidth) return emptyList()

        val features = SwipeFeaturizer.featurize(nx, ny, nt, m)
        val padded = layout.padded

        val old = classic
        val short = shortWords
        val long = if (longWords) neuralLongWords else null
        var decodeLong: LongWords? = null
        var reorder: SwipeReranker? = null
        var emissions: Emissions? = null
        var decoder = if (old) classicFallbackDecoder else fallbackDecoder
        var rescorer = fallbackRescorer
        val model = neural
        if (model != null) {
            try {
                val out = model.emit(features, padded)
                neuralHasRun = true
                // a model that produces non-finite output is not trusted for this swipe
                if (out.isFinite()) {
                    emissions = out
                    decoder = if (old) classicNeuralDecoder else neuralDecoder
                    rescorer = if (short && neuralShortRescorer != null) neuralShortRescorer else neuralRescorer
                    if (!old) decodeLong = long
                    if (!old && rerank) reorder = reranker
                }
            } catch (e: Exception) {
                disableNeural(e)
            } catch (e: LinkageError) {
                disableNeural(e)
            }
        }
        if (emissions == null) emissions = fallback.emit(features, padded)
        val remapped = emissions.remap(columnMap(layout, lexicon))
        if (reorder != null && rescorer != null) {
            val pool = maxOf(topK, rescorer.config.pool, PRIOR_POOL)
            val decoded = decoder.decode(remapped, lexicon, pool, decodeLong)
            val shaped = rescorer.rescore(decoded, nx, ny, m, layout, lexicon, pool)
            val withContext = if (prior == null) shaped else withPrior(shaped, prior, pool)
            val stroke = reorder.stroke(nx, ny, nt, m, layout)
            return reorder.rerank(withContext, scoresOf(decoded), scoresOf(shaped), stroke, layout, lexicon, topK)
        }
        if (prior == null) {
            if (rescorer == null) return decoder.decode(remapped, lexicon, topK, decodeLong)
            val pool = maxOf(topK, rescorer.config.pool)
            return rescorer.rescore(decoder.decode(remapped, lexicon, pool, decodeLong), nx, ny, m, layout, lexicon, topK)
        }
        val pool = maxOf(topK, rescorer?.config?.pool ?: 0, PRIOR_POOL)
        var candidates = decoder.decode(remapped, lexicon, pool, decodeLong)
        if (rescorer != null) candidates = rescorer.rescore(candidates, nx, ny, m, layout, lexicon, pool)
        return withPrior(candidates, prior, topK)
    }

    private fun disableNeural(e: Throwable) {
        neuralFailure = e
        (neural as? Closeable)?.let { runCatching { it.close() } }
        neural = null
    }

    private fun columnMap(layout: SwipeLayout, lexicon: SwipeLexicon): IntArray {
        val cached = columnMap
        if (cached != null && mapLayout === layout && mapLexicon === lexicon) return cached
        val map = IntArray(lexicon.alphabet.size) { layout.indexOf(lexicon.alphabet[it]) }
        mapLayout = layout
        mapLexicon = lexicon
        columnMap = map
        return map
    }

    @Synchronized
    override fun close() {
        (neural as? Closeable)?.let { runCatching { it.close() } }
        neural = null
    }

    companion object {
        const val DEFAULT_TOP_K = 6

        /** How many of the best candidates a [SwipePrior] is applied to, at least. */
        const val PRIOR_POOL = 12

        /** [candidates] with [prior]'s bonus added, best first (stable for equal scores), at most [topK]. */
        internal fun withPrior(candidates: List<SwipeCandidate>, prior: SwipePrior, topK: Int): List<SwipeCandidate> {
            if (candidates.isEmpty()) return candidates
            val out = ArrayList<SwipeCandidate>(candidates.size)
            for (c in candidates) {
                val b = prior.bonus(c.surface, c.freq)
                out += if (b == 0.0 || !b.isFinite()) c else c.copy(score = c.score + b)
            }
            out.sortByDescending { it.score }
            return if (out.size > topK) out.subList(0, topK).toList() else out
        }

        private fun scoresOf(candidates: List<SwipeCandidate>): Map<String, Double> {
            val map = HashMap<String, Double>(candidates.size * 2)
            for (c in candidates) map[c.surface] = c.score
            return map
        }

        /** Fewer samples than this is a tap. */
        const val MIN_POINTS = 3

        /** A path shorter than this many key widths is a tap. */
        const val MIN_LENGTH_KEY_WIDTHS = 1.2

        /**
         * True when [decode] would answer nothing because the stroke is too short to be a swipe: fewer than [MIN_POINTS]
         * finite points or a path shorter than [MIN_LENGTH_KEY_WIDTHS] key widths of [layout]. Same rule as the decoder uses,
         * so a caller can hand such a touch back to plain typing instead of waiting for an empty answer.
         */
        @JvmStatic
        fun isTap(xs: FloatArray, ys: FloatArray, n: Int, layout: SwipeLayout): Boolean {
            if (n < MIN_POINTS || n > xs.size || n > ys.size) return true
            var m = 0
            var length = 0.0
            var px = 0f
            var py = 0f
            for (i in 0 until n) {
                val x = xs[i]
                val y = ys[i]
                if (!x.isFinite() || !y.isFinite()) continue
                if (m > 0) {
                    val dx = (x - px).toDouble()
                    val dy = (y - py).toDouble()
                    length += sqrt(dx * dx + dy * dy)
                }
                px = x
                py = y
                m++
            }
            return m < MIN_POINTS || length < MIN_LENGTH_KEY_WIDTHS * layout.keyWidth
        }

        /** Engine over the given encoder bytes; null means geometric only. */
        @JvmStatic
        fun withModel(modelBytes: ByteArray?): SwipeEngine {
            val model = try {
                modelBytes?.let { OnnxEmissionModel(it) }
            } catch (e: LinkageError) {
                null // ONNX Runtime is not on the classpath
            }
            return SwipeEngine(model)
        }

        /** Engine over the encoder bundled in this library ([OnnxEmissionModel.RESOURCE_PATH]). */
        @JvmStatic
        fun withBundledModel(): SwipeEngine = withModel(OnnxEmissionModel.bundledModelBytes())

        /** Engine that never loads a neural model. */
        @JvmStatic
        fun geometricOnly(): SwipeEngine = SwipeEngine(null)
    }
}
