package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.LayerKind

/** What the enter key does in the current field. */
enum class EnterKind { NEWLINE, GO, SEARCH, SEND, NEXT, PREVIOUS, DONE, CUSTOM }

/**
 * @property actionId the IME action to perform, or [EditorInfo.IME_ACTION_NONE] to send a plain Enter key press
 * @property label text for [EnterKind.CUSTOM] (the app's own action label), null otherwise
 */
data class EnterAction(val kind: EnterKind, val actionId: Int, val label: String? = null) {
    companion object {
        val NEWLINE = EnterAction(EnterKind.NEWLINE, EditorInfo.IME_ACTION_NONE)
    }
}

/**
 * Everything the keyboard derives from an [EditorInfo]. Pure, so it can be tested without a device.
 *
 * @property layer which page to open: the language layout, the numeric pad or the phone pad
 * @property variant extra keys for email / URL fields, number row for passwords
 * @property incognito nothing typed here may be learned (password fields and apps that ask for no personalised learning);
 *   fields that ask for no suggestions are not learned from either, see [noSuggestions]
 * @property composing whether the word being typed may be shown as underlined composing text with suggestions
 * @property autoCorrect whether auto-correction may run here at all
 * @property enter what the enter key does
 */
data class InputProfile(
    val layer: LayerKind,
    val variant: FieldVariant,
    val incognito: Boolean,
    val composing: Boolean,
    val autoCorrect: Boolean,
    val enter: EnterAction,
    val inputType: Int,
    val multiLine: Boolean,
) {
    /** A password field of any kind (text or number): nothing about what is typed should be shown, such as key previews. */
    val isPassword: Boolean
        get() = isPasswordType(inputType)

    /**
     * Dictation may write here: a plain text field (not a number, phone, email or URL field) that is not a password
     * field. The microphone key is only offered, and a transcript only inserted, where this is true.
     */
    val allowsDictation: Boolean
        get() = layer == LayerKind.LETTERS && variant == FieldVariant.TEXT && !isPassword

    /**
     * The app asked for no suggestions in this text field (`TYPE_TEXT_FLAG_NO_SUGGESTIONS`, set by apps for search boxes,
     * codes, usernames and other text that is not prose). Nothing typed, swiped, flicked or dictated here is learned,
     * even though the field is not [incognito] in every other respect.
     */
    val noSuggestions: Boolean
        get() = (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0

    companion object {
        /**
         * Whether [inputType] is a password field of any kind: a text password (plain, visible or web) or a number password.
         * The one test for it, shared by [isPassword] and the autofill chips ([io.github.namanwtf.kaon.ime.autofill.ChipField]).
         */
        fun isPasswordType(inputType: Int): Boolean {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }

        /** Profile used when no field is attached. */
        val NONE = InputProfile(LayerKind.LETTERS, FieldVariant.TEXT, false, false, false, EnterAction.NEWLINE, 0, false)

        fun from(inputType: Int, imeOptions: Int, actionLabel: CharSequence?, actionId: Int): InputProfile {
            val cls = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            val flags = inputType and InputType.TYPE_MASK_FLAGS
            val multiLine = cls == InputType.TYPE_CLASS_TEXT && (flags and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
            val noLearning = (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
            val enter = enterAction(imeOptions, actionLabel, actionId, multiLine)

            return when (cls) {
                InputType.TYPE_CLASS_NUMBER -> InputProfile(
                    layer = LayerKind.NUMERIC,
                    variant = FieldVariant.TEXT,
                    incognito = noLearning || variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                    composing = false, autoCorrect = false, enter = enter, inputType = inputType, multiLine = false,
                )
                InputType.TYPE_CLASS_PHONE -> InputProfile(
                    LayerKind.PHONE, FieldVariant.TEXT, noLearning, false, false, enter, inputType, false,
                )
                InputType.TYPE_CLASS_DATETIME -> InputProfile(
                    LayerKind.NUMERIC, FieldVariant.TEXT, noLearning, false, false, enter, inputType, false,
                )
                InputType.TYPE_CLASS_TEXT -> textProfile(inputType, variation, flags, noLearning, enter, multiLine)
                else -> InputProfile(LayerKind.LETTERS, FieldVariant.TEXT, noLearning, false, false, enter, inputType, false)
            }
        }

        private fun textProfile(
            inputType: Int, variation: Int, flags: Int, noLearning: Boolean, enter: EnterAction, multiLine: Boolean,
        ): InputProfile {
            val password = isPasswordType(inputType)
            val email = variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            val uri = variation == InputType.TYPE_TEXT_VARIATION_URI
            val noSuggestions = (flags and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
            val variant = when {
                password -> FieldVariant.PASSWORD
                email -> FieldVariant.EMAIL
                uri -> FieldVariant.URL
                else -> FieldVariant.TEXT
            }
            val composing = !(password || email || uri || noSuggestions)
            val names = variation == InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            return InputProfile(
                layer = LayerKind.LETTERS,
                variant = variant,
                incognito = noLearning || password,
                composing = composing,
                autoCorrect = composing && !names,
                enter = enter,
                inputType = inputType,
                multiLine = multiLine,
            )
        }

        fun enterAction(imeOptions: Int, actionLabel: CharSequence?, actionId: Int, multiLine: Boolean): EnterAction {
            if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return EnterAction.NEWLINE
            if (!actionLabel.isNullOrEmpty() && actionId != 0) {
                return EnterAction(EnterKind.CUSTOM, actionId, actionLabel.toString())
            }
            val action = imeOptions and EditorInfo.IME_MASK_ACTION
            val kind = when (action) {
                EditorInfo.IME_ACTION_GO -> EnterKind.GO
                EditorInfo.IME_ACTION_SEARCH -> EnterKind.SEARCH
                EditorInfo.IME_ACTION_SEND -> EnterKind.SEND
                EditorInfo.IME_ACTION_NEXT -> EnterKind.NEXT
                EditorInfo.IME_ACTION_PREVIOUS -> EnterKind.PREVIOUS
                EditorInfo.IME_ACTION_DONE -> if (multiLine) EnterKind.NEWLINE else EnterKind.DONE
                else -> EnterKind.NEWLINE
            }
            return if (kind == EnterKind.NEWLINE) EnterAction.NEWLINE else EnterAction(kind, action)
        }

        /** Convenience for the service. */
        fun from(info: EditorInfo?): InputProfile =
            if (info == null) NONE else from(info.inputType, info.imeOptions, info.actionLabel, info.actionId)
    }
}
