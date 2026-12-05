/*
 * Derived from CleverKeys (https://github.com/tribixbite/CleverKeys), GPL-3.0-only; modified for Kaon.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.namanwtf.kaon.swipe

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.FloatBuffer

/**
 * [EmissionModel] backed by the bundled swipe encoder ([RESOURCE_PATH]) through ONNX Runtime.
 *
 * ONNX Runtime is a compile-only dependency of this library: on Android the app provides
 * `com.microsoft.onnxruntime:onnxruntime-android`, on the desktop JVM
 * `com.microsoft.onnxruntime:onnxruntime` (same `ai.onnxruntime` API).
 *
 * Graph contract (static shapes):
 *  - `features`      `[1, 2, 64]`  float32: [SwipeFeaturizer.featurize] output.
 *  - `layout_keys`   `[1, 64, 2]`  float32: [SwipeFeaturizer.PaddedLayout.keys].
 *  - `layout_mask`   `[1, 64]`     bool:    [SwipeFeaturizer.PaddedLayout.mask].
 *  - `log_emissions` `[1, 32, 65]` float32: blank at column 64, sliced to K letters + blank.
 *
 * The session is created lazily on the first [emit] (with a single intra-op thread: the model is
 * tiny and one thread keeps the battery cost down) and released by [close]. Creating it may throw
 * (missing native library, corrupt model); [SwipeEngine] catches that and falls back to
 * [GeometricEmissionModel].
 */
class OnnxEmissionModel private constructor(
    private var bytes: ByteArray?,
    private val file: File?,
) : EmissionModel, Closeable {

    constructor(modelBytes: ByteArray) : this(modelBytes, null)
    constructor(modelFile: File) : this(null, modelFile)

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var closed = false
    private val maskBytes = ByteArray(SwipeFeaturizer.MAX_KEYS)
    private val featShape = longArrayOf(1, 2, SwipeFeaturizer.RESAMPLE_LENGTH.toLong())
    private val keysShape = longArrayOf(1, SwipeFeaturizer.MAX_KEYS.toLong(), 2)
    private val maskShape = longArrayOf(1, SwipeFeaturizer.MAX_KEYS.toLong())
    private val outputs = setOf(OUTPUT_LOG_EMISSIONS)

    /** Creates the native session now instead of on the first [emit]; throws on failure. */
    @Synchronized
    fun ensureLoaded() {
        check(!closed) { "model is closed" }
        if (session != null) return
        val e = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions()
        try {
            opts.setIntraOpNumThreads(1)
            opts.setInterOpNumThreads(1)
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            val b = bytes
            session = if (b != null) e.createSession(b, opts) else e.createSession(file!!.path, opts)
            env = e
            bytes = null // the session holds its own copy
        } finally {
            opts.close()
        }
    }

    @Synchronized
    override fun emit(features: FloatArray, paddedLayout: SwipeFeaturizer.PaddedLayout): Emissions {
        require(features.size == 2 * SwipeFeaturizer.RESAMPLE_LENGTH) { "features length ${features.size}" }
        ensureLoaded()
        val env = env!!
        val session = session!!
        for (i in maskBytes.indices) maskBytes[i] = if (paddedLayout.mask[i]) 1 else 0
        OnnxTensor.createTensor(env, FloatBuffer.wrap(features), featShape).use { featTensor ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(paddedLayout.keys), keysShape).use { keysTensor ->
                OnnxTensor.createTensor(env, ByteBuffer.wrap(maskBytes), maskShape, OnnxJavaType.BOOL).use { maskTensor ->
                    val inputs = mapOf(
                        INPUT_FEATURES to featTensor,
                        INPUT_LAYOUT_KEYS to keysTensor,
                        INPUT_LAYOUT_MASK to maskTensor,
                    )
                    session.run(inputs, outputs).use { result ->
                        val out = result.get(0) as OnnxTensor
                        val shape = out.info.shape
                        val frames = shape[1].toInt()
                        val headWidth = shape[2].toInt()
                        check(headWidth == HEAD_WIDTH) { "unexpected head width $headWidth" }
                        val full = FloatArray(frames * headWidth)
                        out.floatBuffer.get(full)
                        return Emissions.sliceFromHead(full, frames, SwipeFeaturizer.MAX_KEYS, paddedLayout.numLetters)
                    }
                }
            }
        }
    }

    @Synchronized
    override fun close() {
        try {
            session?.close()
        } catch (_: Exception) {
            // nothing useful to do at teardown
        }
        session = null
        closed = true
        bytes = null
    }

    companion object {
        /** Classpath resource of the bundled encoder (in this library's jar). */
        const val RESOURCE_PATH = "swipe/kaon_swipe_encoder.onnx"

        /** SHA-256 of the bundled encoder. */
        const val MODEL_SHA256 = "84718e6ebc8020176f27b9668e50922a765c96838307b640a8db9ab0549e88e5"

        /** Bytes of the bundled encoder, or null if the resource is missing. */
        @JvmStatic
        fun bundledModelBytes(): ByteArray? =
            OnnxEmissionModel::class.java.classLoader?.getResourceAsStream(RESOURCE_PATH)?.use { it.readBytes() }

        const val INPUT_FEATURES = "features"
        const val INPUT_LAYOUT_KEYS = "layout_keys"
        const val INPUT_LAYOUT_MASK = "layout_mask"
        const val OUTPUT_LOG_EMISSIONS = "log_emissions"
        const val HEAD_WIDTH = SwipeFeaturizer.MAX_KEYS + 1
    }
}
