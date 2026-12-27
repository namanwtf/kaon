package io.github.namanwtf.kaon.translate

import java.io.Closeable
import java.io.File

/**
 * Something that translates text along a route of [Direction]s (one, or two through English). The real one is Bergamot
 * (:translateengine, native); the tests use a tiny fake. Calls block and run on one background thread, one at a time.
 * [close] frees the models (their memory) and may be followed by more calls, which open them again.
 */
interface TranslationEngine : Closeable {
    /**
     * [text] translated along [route]. Throws [TranslationException] when a model cannot be opened or the engine fails; the
     * text itself is never kept or written anywhere.
     */
    fun translate(text: String, route: List<Direction>): String
}

class TranslationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The decoding options of Bergamot for one direction's files, as YAML: the same choices Firefox makes for these models (greedy
 * decoding, int8 matrices with the models' own quantisation factors, the lexical shortlist), with no cache, no logging and no
 * alignment (nothing but the text comes back). [workspaceMb] is the memory Marian sets aside for one sentence's work.
 */
object EngineConfig {
    fun yaml(model: File, vocab: File, lex: File, workspaceMb: Int = DEFAULT_WORKSPACE_MB): String =
        yaml(model, vocab, vocab, lex, workspaceMb)

    /** The same for a model with a vocabulary for each side: [sourceVocab] for the text it reads, [targetVocab] for its output. */
    fun yaml(model: File, sourceVocab: File, targetVocab: File, lex: File, workspaceMb: Int = DEFAULT_WORKSPACE_MB): String = buildString {
        fun quoted(f: File) = "\"" + f.absolutePath.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        append("models:\n  - ").append(quoted(model)).append('\n')
        append("vocabs:\n  - ").append(quoted(sourceVocab)).append("\n  - ").append(quoted(targetVocab)).append('\n')
        append("shortlist:\n  - ").append(quoted(lex)).append("\n  - false\n")
        append("beam-size: 1\n")
        append("normalize: 1.0\n")
        append("word-penalty: 0\n")
        append("max-length-break: 128\n")
        append("mini-batch-words: 1024\n")
        append("workspace: ").append(workspaceMb).append('\n')
        append("max-length-factor: 2.0\n")
        append("skip-cost: true\n")
        append("cpu-threads: 0\n")
        append("quiet: true\n")
        append("quiet-translation: true\n")
        append("gemm-precision: int8shiftAlphaAll\n")
        append("ssplit-mode: paragraph\n")
    }

    const val DEFAULT_WORKSPACE_MB = 64
}
