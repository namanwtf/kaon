package io.github.namanwtf.kaon.translation

import android.os.Bundle
import io.github.namanwtf.kaon.translate.Translator

/**
 * The messages between the keyboard ([TranslationClient]) and [TranslationService], over a Messenger inside the app (the
 * service is not exported: no other app can bind it). A request carries the text and the two languages; the answer carries
 * what came of it. Nothing is kept on either side once it is answered.
 */
object TranslationProtocol {
    const val MSG_TRANSLATE = 1
    const val MSG_RESULT = 2

    const val KEY_ID = "id"
    const val KEY_TEXT = "text"
    const val KEY_FROM = "from"
    const val KEY_TO = "to"
    const val KEY_KIND = "kind"
    const val KEY_MILLIS = "millis"

    /** How a request ended: [Translator.Result] and two of the service's own. */
    enum class Kind { DONE, EMPTY, TOO_LONG, NOT_INSTALLED, FAILED, SKIPPED, UNSUPPORTED }

    /** What the keyboard is told. */
    data class Answer(val id: Int, val kind: Kind, val text: String = "", val millis: Long = 0)

    fun request(id: Int, text: String, from: String, to: String): Bundle = Bundle().apply {
        putInt(KEY_ID, id)
        putString(KEY_TEXT, text)
        putString(KEY_FROM, from)
        putString(KEY_TO, to)
    }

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

    fun answerOf(id: Int, r: Translator.Result): Answer = when (r) {
        is Translator.Result.Done -> Answer(id, Kind.DONE, r.text, r.millis)
        Translator.Result.Empty -> Answer(id, Kind.EMPTY)
        Translator.Result.TooLong -> Answer(id, Kind.TOO_LONG)
        Translator.Result.NotInstalled -> Answer(id, Kind.NOT_INSTALLED)
        is Translator.Result.Failed -> Answer(id, Kind.FAILED, r.reason)
    }
}
