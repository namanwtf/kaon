package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * The real typing logic and prediction with exact taps, for the typing-habit tests: [field] opens a new field, [type] types
 * a script ("<" backspace, "^" the delete-word gesture, "{n}" taps slot n of the bar, "{Ln}" holds it, "|" Enter).
 */
class HabitsKeyboard(
    val store: UserDictionaryStore = PredictionTestSupport.store(),
    shorthand: Boolean = true,
    corrections: Boolean = true,
    careful: Boolean = false,
    autoCorrect: Boolean = true,
    language: String = "en_qwerty",
    /** Also report each letter as a tap in the middle of its key, as the keyboard view does (none by default). */
    taps: Boolean = false,
) {
    val provider = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), store)
    var bar: List<Candidate> = emptyList()
        private set
    private var clock = 1_000_000L
    private val listener = object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) { bar = candidates }
        override fun onAutoShift(shift: AutoShift) {}
    }
    val logic = InputLogic(provider, listener) { clock }
    private val board = if (taps) io.github.namanwtf.kaon.bench.TouchModel.Board(language) else null
    private val wordTaps = board?.let { b -> io.github.namanwtf.kaon.keyboard.touch.WordTaps().also { it.bind(b.layout, b.g, "full", { i -> i }) } }
    var editor = FakeTextEditor()
        private set

    init {
        logic.languageId = language
        logic.enabledLanguages = listOf(language)
        logic.config.chatShorthand = shorthand
        logic.config.learnCorrections = corrections
        logic.config.carefulCorrection = careful
        logic.config.autoCorrect = autoCorrect
        provider.onLetterKeys(PredictionTestSupport.keys(language))
        wordTaps?.let { logic.wordTaps = it }
    }

    /** A new field of [inputType] (plain text with sentence capitals by default), holding [initial] with the cursor at its end. */
    fun field(
        inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        imeOptions: Int = EditorInfo.IME_ACTION_SEND,
        initial: String = "",
    ): HabitsKeyboard {
        logic.finishInput()
        editor = FakeTextEditor(initial)
        logic.startInput(editor, InputProfile.from(inputType, imeOptions, null, 0))
        return this
    }

    fun type(script: String): HabitsKeyboard {
        var i = 0
        while (i < script.length) {
            val c = script[i]
            clock += 400
            when {
                c == '{' -> {
                    val end = script.indexOf('}', i)
                    val token = script.substring(i + 1, end)
                    if (token.startsWith("L")) logic.onCandidateLongPress(token.substring(1).toInt()) else logic.onCandidate(token.toInt())
                    i = end
                }
                c == '<' -> logic.onDelete(0)
                c == '^' -> logic.deleteWord()
                c == '|' -> logic.onEnter()
                c == ' ' -> logic.onSpace()
                else -> {
                    val b = board
                    val k = if (b != null && c.isLetter()) b.keyOf(c.lowercaseChar().toString()) else -1
                    if (b != null && k >= 0) wordTaps!!.onTap(k, b.g.centerX(k), b.g.centerY(k), b.g, b.layout)
                    logic.onText(c.toString())
                }
            }
            i++
        }
        return this
    }

    /** Taps the bar's slot that shows [word]; fails if it is not there. */
    fun pick(word: String): HabitsKeyboard {
        val i = bar.indexOfFirst { it.text == word }
        check(i >= 0) { "$word is not on the bar: ${bar.map { it.text }}" }
        clock += 400
        logic.onCandidate(i)
        return this
    }

    val text: String get() = editor.text.toString()

    /** The user's own corrections kept for [language] ("en"), as typed to meant. */
    fun pairs(language: String = "en"): List<Pair<String, String>> = store.dictionaryNow(language).correctionPairs()
}
