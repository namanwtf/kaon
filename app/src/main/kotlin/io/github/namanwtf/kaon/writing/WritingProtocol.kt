package io.github.namanwtf.kaon.writing

import android.os.Bundle

/**
 * The messages between the keyboard ([WritingClient]) and [WritingService], over a Messenger inside the app (the service is not
 * exported: no other app can bind it). A request carries the text and the kind of help; a cancel carries the request's id; the
 * answer carries what came of it. Nothing is kept on either side once it is answered.
 */
object WritingProtocol {
    const val MSG_REWRITE = 1
    const val MSG_RESULT = 2
    const val MSG_CANCEL = 3

    const val KEY_ID = "id"
    const val KEY_TEXT = "text"
    const val KEY_STYLE = "style"
    const val KEY_VARIANT = "variant"

    /** True: *Check suggestions* is off (the prompt and the cleaning as Writing help first came); absent: checked. */
    const val KEY_PLAIN = "plain"
    const val KEY_KIND = "kind"
    const val KEY_MILLIS = "millis"

    /** How a request ended: [WritingHelper.Result] and two of the service's own. */
    enum class Kind { DONE, NO_CHANGE, EMPTY, TOO_LONG, NOT_INSTALLED, CANCELLED, NOTHING, FAILED, SKIPPED, UNSUPPORTED }

    /** What the keyboard is told. */
    data class Answer(val id: Int, val kind: Kind, val text: String = "", val millis: Long = 0)

    /** [variant]: 0 for the likeliest suggestion, more for another version (Try again); [plain]: *Check suggestions* off. */
    fun request(id: Int, text: String, style: WritingStyle, variant: Int = 0, plain: Boolean = false): Bundle = Bundle().apply {
        putInt(KEY_ID, id)
        putString(KEY_TEXT, text)
        putString(KEY_STYLE, style.id)
        if (variant > 0) putInt(KEY_VARIANT, variant)
        if (plain) putBoolean(KEY_PLAIN, true)
    }

    fun styleOf(b: Bundle): WritingStyle? = b.getString(KEY_STYLE)?.let { id -> WritingStyle.entries.firstOrNull { it.id == id } }

    fun answer(a: Answer): Bundle = Bundle().apply {
        putInt(KEY_ID, a.id)
        putString(KEY_KIND, a.kind.name)
        putString(KEY_TEXT, a.text)
        putLong(KEY_MILLIS, a.millis)
    }

    fun readAnswer(b: Bundle?): Answer? {
        b ?: return null
        val kind = runCatching { Kind.valueOf(b.getString(KEY_KIND) ?: return null) }.getOrNull() ?: return null
        return Answer(b.getInt(KEY_ID), kind, b.getString(KEY_TEXT).orEmpty(), b.getLong(KEY_MILLIS))
    }

    fun answerOf(id: Int, r: WritingHelper.Result): Answer = when (r) {
        is WritingHelper.Result.Done -> Answer(id, Kind.DONE, r.text, r.millis)
        WritingHelper.Result.NoChange -> Answer(id, Kind.NO_CHANGE)
        WritingHelper.Result.Empty -> Answer(id, Kind.EMPTY)
        WritingHelper.Result.TooLong -> Answer(id, Kind.TOO_LONG)
        WritingHelper.Result.NotInstalled -> Answer(id, Kind.NOT_INSTALLED)
        WritingHelper.Result.Cancelled -> Answer(id, Kind.CANCELLED)
        WritingHelper.Result.Nothing -> Answer(id, Kind.NOTHING)
        is WritingHelper.Result.Failed -> Answer(id, Kind.FAILED)
    }
}
