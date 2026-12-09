package io.github.namanwtf.kaon.ime.autofill

import android.text.InputType

/**
 * When autofill chips may show on the bar, by what the field is for. Read from the field's input type only: Android gives a
 * keyboard the input type and never the field's autofill hints (those go to the autofill service alone), so a single-line
 * field that says nothing about itself is known to be a login or address field by the autofill service answering for it at
 * all. Pure, so the rule is tested without a device.
 *
 *  - [NONE]: a password field, or a field without a text editor. Kaon answers Android's question with no, and the autofill
 *    service shows its own list under the field, as without chips.
 *  - [AT_ONCE]: a field for personal details or a login: email, phone, postal address, person name or web address, a number
 *    field (a one-time code, a card), a date, and any single-line text field (a username, an address line), where the service
 *    offering something is what says the field is one of its own. The chips show as soon as the service offers them.
 *  - [ONCE_TYPED]: prose, such as a message, a note or a subject (a multi-line field, or one marked as a message or a
 *    subject), that is not one of the personal kinds above. No chips when the field is opened; only once something is typed in
 *    it, and only while the service still offers chips for what is typed (Android filters the service's answer by the field's
 *    text and sends a new one as it changes).
 */
enum class ChipField {
    NONE,
    AT_ONCE,
    ONCE_TYPED,
    ;

    companion object {
        fun of(inputType: Int): ChipField {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_NULL -> NONE
                InputType.TYPE_CLASS_NUMBER -> if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) NONE else AT_ONCE
                InputType.TYPE_CLASS_TEXT -> when (variation) {
                    InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> NONE
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                    InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS, InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
                    InputType.TYPE_TEXT_VARIATION_URI -> AT_ONCE
                    else -> if (isProse(inputType)) ONCE_TYPED else AT_ONCE
                }
                else -> AT_ONCE // a phone number, a date or a time
            }
        }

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
