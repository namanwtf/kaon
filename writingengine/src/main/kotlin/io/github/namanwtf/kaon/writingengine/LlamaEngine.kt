package io.github.namanwtf.kaon.writingengine

import io.github.namanwtf.kaon.writing.WritingEngine
import io.github.namanwtf.kaon.writing.WritingEngine.Generation
import io.github.namanwtf.kaon.writing.WritingHelper
import io.github.namanwtf.kaon.writing.WritingPrompt
import java.io.File

/**
 * [WritingEngine] on llama.cpp. The model is opened on first use (memory-mapped: its weights stay pages of the file, which the
 * system can drop) and stays open until [close]. One caller thread for [generate]; [cancel] from any thread.
 *
 * [libraryPath]: the library to load. On a phone the engine file the app downloaded, opened once and its SHA-256 checked
 * through that open file just before (`/proc/self/fd/N`; the app's VerifiedEngine); in the JVM tests a host build. Null: there
 * is no engine, nothing runs. [fallbackPath]: asked only when [libraryPath] does not load (the caller gives the file's own path
 * only while it is still the file that was checked). [threads]: how many threads the model runs on (the caller caps it).
 */
class LlamaEngine(
    private val model: File,
    private val libraryPath: String?,
    private val threads: Int,
    private val contextTokens: Int = WritingHelper.CONTEXT_TOKENS,
    private val fallbackPath: () -> String? = { null },
    /** Whether [model] may be opened now (its pin note and size, checked by the caller's store). */
    private val modelReady: () -> Boolean = { model.isFile },
) : WritingEngine {

    @Volatile
    private var handle = 0L

    /** A cancel came since the last [reset]: also for a model that is still being opened (see [available]). */
    @Volatile
    private var cancelAsked = false

    /** Whether the native library is there and loads (see [LlamaNative.load]). */
    fun libraryLoads(): Boolean = LlamaNative.load(libraryPath) || fallbackPath()?.let { LlamaNative.load(it) } == true

    /** Where the library was loaded from, once it is (for the log and the device test). */
    fun loadedFrom(): String? = LlamaNative.loadedFrom

    /** Whether the model is open now (for the tests and the memory report). */
    val isOpen: Boolean get() = handle != 0L

    override fun available(): Boolean {
        if (handle != 0L) return true
        if (!libraryLoads() || !modelReady()) return false
        val h = LlamaNative.nativeOpen(model.absolutePath.toByteArray(Charsets.UTF_8), threads.coerceAtLeast(1), contextTokens)
        handle = h
        // a cancel that came while the model was opening found no handle: it is passed on now (handle is set before the flag
        // is read, the other way round in cancel: one of the two sees the other)
        if (h != 0L && cancelAsked) synchronized(lock) { LlamaNative.nativeCancel(h) }
        return h != 0L
    }

    override fun countTokens(text: String): Int {
        val h = handle
        if (h == 0L) return -1
        return LlamaNative.nativeCountTokens(h, text.toByteArray(Charsets.UTF_8))
    }

    override fun generate(prompt: WritingPrompt.Prompt, maxTokens: Int): Generation {
        val h = handle
        if (h == 0L) return Generation.Failed("not open")
        val status = IntArray(3)
        val out = LlamaNative.nativeGenerate(
            h, prompt.prefix.toByteArray(Charsets.UTF_8), prompt.rest.toByteArray(Charsets.UTF_8), maxTokens.coerceAtLeast(1), status,
        )
        return when (status[0]) {
            LlamaNative.OK -> Generation.Text(String(out ?: ByteArray(0), Charsets.UTF_8), status[1], status[2])
            LlamaNative.CANCELLED -> Generation.Cancelled
            LlamaNative.TOO_LONG -> Generation.TooLong
            else -> Generation.Failed("engine")
        }
    }

    override fun reset() {
        cancelAsked = false
        val h = handle
        if (h != 0L) LlamaNative.nativeReset(h)
    }

    /** Holds [cancel] (any thread) and [close] apart: a cancel never touches a model being freed. */
    private val lock = Any()

    override fun cancel() = synchronized(lock) {
        cancelAsked = true
        val h = handle
        if (h != 0L) LlamaNative.nativeCancel(h)
    }

    /** Closes the model (its memory is given back). Not while [generate] runs: the caller's one thread calls both. */
    override fun close() = synchronized(lock) {
        val h = handle
        handle = 0L
        if (h != 0L) LlamaNative.nativeClose(h)
    }
}
