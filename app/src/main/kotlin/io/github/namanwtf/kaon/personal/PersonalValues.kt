package io.github.namanwtf.kaon.personal

import android.text.InputType
import java.util.Locale

/** The kinds of personal details Kaon learns. [code] is how a kind is written in the store's file (never changes). */
enum class PersonalKind(val code: Char) {
    EMAIL('E'),
    PHONE('P'),
    ADDRESS('A'),
    ;

    companion object {
        fun ofCode(c: Char): PersonalKind? = entries.firstOrNull { it.code == c }
    }
}

/**
 * What a text field is for, as far as personal details go. Read from the input type only: Android gives a keyboard the
 * field's input type, and does not give it the field's autofill hints (those go to the autofill service), so a field that says
 * nothing about itself is an ordinary text field. The hint text ("Email") is not used: guessing from it, in every language,
 * would offer an address where none is wanted.
 */
enum class PersonalField {
    /** An email address field (`TYPE_TEXT_VARIATION_EMAIL_ADDRESS`, `..._WEB_EMAIL_ADDRESS`). */
    EMAIL,

    /** A phone number field (`TYPE_CLASS_PHONE`). */
    PHONE,

    /** A postal address field (`TYPE_TEXT_VARIATION_POSTAL_ADDRESS`). */
    ADDRESS,

    /** Ordinary prose (a message, a note, a web form's text box): email addresses typed in it may be learned and offered. */
    TEXT,

    /** Anything else (numbers, dates, web addresses, names, searches, passwords): nothing here. */
    NONE,
    ;

    /** The kind of detail this field holds, or null for [TEXT] and [NONE]. */
    val kind: PersonalKind?
        get() = when (this) {
            EMAIL -> PersonalKind.EMAIL
            PHONE -> PersonalKind.PHONE
            ADDRESS -> PersonalKind.ADDRESS
            else -> null
        }

    companion object {
        fun of(inputType: Int): PersonalField {
            val cls = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (cls) {
                InputType.TYPE_CLASS_PHONE -> PHONE
                InputType.TYPE_CLASS_TEXT -> when (variation) {
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> EMAIL
                    InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS -> ADDRESS
                    InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                    InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
                    InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> TEXT
                    else -> NONE
                }
                else -> NONE
            }
        }
    }
}

/**
 * Which values are worth keeping, and in what form. Pure, so the rules are tested without a device.
 *
 *  - An email address: `local@domain.tld`, at most 254 characters, letters, digits and `._%+'-` before the "@".
 *  - A phone number: 9 to 15 digits, with a "+" only at the start and spaces, dashes, dots, slashes or brackets between them;
 *    12 or more digits only with the country code ("+"). See [looksSecret] for what is refused.
 *  - A postal address: 5 to 200 characters with at least two letters, lines kept.
 *  - Never what looks like a secret ([looksSecret]): a card number, an account number, a long run of digits or a token.
 */
object PersonalValues {
    const val MAX_EMAIL = 254
    const val MAX_PHONE = 32
    const val MAX_ADDRESS = 200

    private val EMAIL = Regex("[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*\\.[A-Za-z]{2,24}")
    private val PHONE_CHARS = Regex("\\+?[0-9 ().\\-/]+")
    private val SPACES = Regex("[ \\t\\u00a0]+")

    /** The value to keep for [raw] in a field of [kind], or null when it is not one (or looks like a secret). */
    fun clean(kind: PersonalKind, raw: CharSequence): String? {
        val s = raw.toString().trim()
        if (s.isEmpty()) return null
        val v = when (kind) {
            PersonalKind.EMAIL -> s.takeIf { isEmail(it) }
            PersonalKind.PHONE -> phone(s)
            PersonalKind.ADDRESS -> address(s)
        } ?: return null
        return if (looksSecret(kind, v)) null else v
    }

    /** The key two values are the same under: case and spacing ignored, a phone number by its digits (and "+"). */
    fun key(kind: PersonalKind, value: String): String = when (kind) {
        PersonalKind.EMAIL -> value.lowercase(Locale.ROOT)
        PersonalKind.PHONE -> (if (value.startsWith("+")) "+" else "") + value.filter { it in '0'..'9' }
        PersonalKind.ADDRESS -> value.lowercase(Locale.ROOT).replace('\n', ' ').replace(SPACES, " ").trim().trimEnd(',', '.')
    }

    fun isEmail(s: String): Boolean =
        s.length <= MAX_EMAIL && EMAIL.matches(s) && !s.substringBefore('@').let { it.startsWith(".") || it.endsWith(".") || ".." in it }

    private fun phone(s: String): String? {
        if (s.length > MAX_PHONE || !PHONE_CHARS.matches(s) || s.lastIndexOf('+') > 0) return null
        val digits = s.count { it in '0'..'9' }
        if (digits !in 7..15) return null
        return s.replace(SPACES, " ")
    }

    private fun address(s: String): String? {
        val lines = s.lines().map { it.replace(SPACES, " ").trim() }.filter { it.isNotEmpty() }
        val v = lines.joinToString("\n")
        if (v.length !in 5..MAX_ADDRESS) return null
        if (v.count { it.isLetter() } < 2) return null
        return v
    }

    /**
     * Looks like something that must never be kept.
     *
     * In a phone field: 8 digits or fewer, whatever is between them (a one-time code: "123456", "1234 5678"); 12 digits or more
     * without a "+" at the start (an ID, account or card number: "123456789012", "50000123456789"); anything card-shaped, that is
     * groups of four digits ("4111 1111 1111 1111", "4111-1111-1111-111"), whether or not it passes the card check.
     *
     * In any other field: a card number (12 to 19 digits that pass the Luhn check, spaces or dashes between them allowed), an
     * IBAN-shaped account number, a run of 12 or more digits, or a token (20 or more letters and digits in a row that mix both,
     * such as a key or a hash).
     */
    fun looksSecret(kind: PersonalKind, value: String): Boolean {
        if (kind == PersonalKind.PHONE) {
            val digits = value.count { it in '0'..'9' }
            if (digits <= 8) return true
            if (!value.startsWith("+") && digits >= 12) return true
            return CARD_SHAPED.matches(value.trim())
        }
        if (CARD_RUN.findAll(value).any { m -> luhn(m.value.filter { it in '0'..'9' }) }) return true
        if (looksLikeIban(value)) return true
        if (LONG_DIGITS.containsMatchIn(value)) return true
        return TOKEN.findAll(value).any { m -> m.value.any { it.isDigit() } && m.value.any { it.isLetter() } }
    }

    private val CARD_SHAPED = Regex("\\+?[0-9]{4}(?:[ -][0-9]{4}){2,3}(?:[ -][0-9]{1,4})?")
    private val CARD_RUN = Regex("(?<![0-9])[0-9](?:[ -]?[0-9]){11,18}(?![ -]?[0-9])")
    private val IBAN = Regex("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}")
    private val WHITESPACE = Regex("\\s+")

    /** The whole value is an account number, written whole or in the printed groups of up to four ("DE89 3704 0044 ..."). */
    private fun looksLikeIban(value: String): Boolean {
        val groups = value.trim().split(WHITESPACE)
        if (groups.size > 1 && groups.any { it.length > 4 }) return false
        return IBAN.matches(groups.joinToString("").uppercase(Locale.ROOT))
    }
    private val LONG_DIGITS = Regex("[0-9]{12,}")
    private val TOKEN = Regex("[A-Za-z0-9]{20,}")

    /** The Luhn check digit test of card numbers. */
    fun luhn(digits: String): Boolean {
        if (digits.length < 12 || digits.any { it !in '0'..'9' }) return false
        var sum = 0
        for ((i, c) in digits.reversed().withIndex()) {
            var d = c - '0'
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return sum % 10 == 0
    }

    /**
     * [value] for the list in Settings, with most of it hidden: `n***@gmail.com`, `+91 ••••• •3210` (the country code and the
     * last four digits), and for an address the first letter of each word (`1• M••• S•••••`), one line.
     */
    fun mask(kind: PersonalKind, value: String): String = when (kind) {
        PersonalKind.EMAIL -> {
            val at = value.indexOf('@')
            if (at <= 0) "***" else value.substring(0, 1) + "***" + value.substring(at)
        }
        PersonalKind.PHONE -> {
            val totalDigits = value.count { it in '0'..'9' }
            val countryEnd = if (value.startsWith("+")) value.indexOfFirst { it == ' ' || it == '-' || it == '(' || it == '.' || it == '/' }.let { if (it < 0) 0 else it } else 0
            val sb = StringBuilder()
            var digitsSeen = 0
            for ((i, c) in value.withIndex()) {
                if (c in '0'..'9') {
                    digitsSeen++
                    sb.append(if (i < countryEnd || digitsSeen > totalDigits - 4) c else '•')
                } else sb.append(c)
            }
            sb.toString()
        }
        PersonalKind.ADDRESS -> value.replace('\n', ' ').split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w ->
            w.take(1) + w.drop(1).map { if (it.isLetterOrDigit()) '•' else it }.joinToString("")
        }
    }

    /** [value] on one line, for a chip on the strip (an address's lines joined with ", "). */
    fun oneLine(value: String): String = value.lines().joinToString(", ")
}
