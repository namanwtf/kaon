package io.github.namanwtf.kaon.ime.autofill

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.ime.InputProfile

/**
 * When autofill chips may show on the bar, by what the field is for. Read from the field's input type and its action: when a
 * field opens, Android gives a keyboard those, not the field's autofill hints (those go to the autofill service; the chips of
 * an answer may carry hints the service chose, `InlineSuggestionInfo.getAutofillHints`, which Kaon does not use). So a
 * single-line field that says nothing about itself is known to be a login or address field by the autofill service answering
 * for it at all. Pure, so the rule is tested without a device.
 *
 *  - [NONE]: a field without a text editor (a spinner, a custom view): no keys, so nowhere for chips. Kaon answers Android's
 *    question with no, and the autofill service shows its own list.
 *  - [AT_ONCE]: a login or personal-details field: a password (one autofill session covers the whole login form, so its
 *    password field gets chips like its username), email, phone, postal address, person name or web address, a number field
 *    (a one-time code, a card), a date, and any other single-line text field (a username, an address line), where the service
 *    offering something is what says the field is one of its own. The chips show as soon as the service offers them.
 *  - [ONCE_TYPED]: prose (a multi-line field, or one marked as a message or a subject) and search fields (action Search, or a
 *    list filter), when not one of the kinds above. No chips when the field is opened; only once something is typed in it, and
 *    only while the service still offers chips for it (Android filters the service's answer by the field's text and sends a
 *    new one as it changes). On Android 11 such fields get no chips at all, as before (see
 *    [io.github.namanwtf.kaon.ime.KaonInputMethodService.onCreateInlineSuggestionsRequest]).
 */
enum class ChipField {
    NONE,
    AT_ONCE,
    ONCE_TYPED,
    ;

    companion object {
        fun of(inputType: Int, imeOptions: Int = 0): ChipField {
            val cls = inputType and InputType.TYPE_MASK_CLASS
            if (cls == InputType.TYPE_NULL) return NONE
            if (cls != InputType.TYPE_CLASS_TEXT) return AT_ONCE // a number, a phone number, a date or a time
            if (InputProfile.isPasswordType(inputType)) return AT_ONCE
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (variation) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS, InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
                InputType.TYPE_TEXT_VARIATION_URI -> AT_ONCE
                else -> if (isProse(inputType) || isSearch(inputType, imeOptions)) ONCE_TYPED else AT_ONCE
            }
        }

        /** A search box: its action is Search, or it filters a list (`TYPE_TEXT_VARIATION_FILTER`). */
        fun isSearch(inputType: Int, imeOptions: Int): Boolean =
            (imeOptions and EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEARCH ||
                (inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
                    inputType and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_FILTER)

        /**
         * Text written as prose: a multi-line text field, or one the app marks as a message or an email's subject. There the
         * chips also step aside for the auto-correction of the word being typed, so that it is seen (see
         * [InlineAutofill.stepAside]).
         */
        fun isProse(inputType: Int): Boolean {
            if (inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
            if (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) return true
            return when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
                InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT -> true
                else -> false
            }
        }
    }
}
