package io.github.namanwtf.kaon.keyboard

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.swipe.SwipeLayouts
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.swipe.WordFolding
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The layouts added for the Latin, Cyrillic and Greek-less languages beyond the first ten: every one parses, can type its
 * language's whole alphabet (on a key or on a long press), has no invalid popup, has a dictionary that is packaged with it
 * and that the keyboard can type almost completely, and works with swipe typing.
 */
class AddedLanguageLayoutsTest {
    private val layoutDir = File("src/main/assets/layouts")
    private val dictDir = File("src/main/assets/dicts")
    private val repo = SwipeTestSupport.repo

    /** Layout id to the letters a speaker expects to be able to type (beyond or including the plain Latin ones). */
    private val alphabets: Map<String, String> = mapOf(
        "it_qwerty" to "abcdefghijklmnopqrstuvwxyzàèéìòù",
        "pt_qwerty" to "abcdefghijklmnopqrstuvwxyzáàâãçéêíóôõúü",
        "tr_q" to "abcçdefgğhıijklmnoöprsştuüvyzqwxâîû",
        "nl_qwerty" to "abcdefghijklmnopqrstuvwxyzéëèêïóöüáäàâ",
        "pl_qwerty" to "abcdefghijklmnopqrstuvwxyząćęłńóśźż",
        "sv_qwerty" to "abcdefghijklmnopqrstuvwxyzåäö",
        "da_qwerty" to "abcdefghijklmnopqrstuvwxyzæøå",
        "nb_qwerty" to "abcdefghijklmnopqrstuvwxyzæøå",
        "fi_qwerty" to "abcdefghijklmnopqrstuvwxyzåäöšž",
        "cs_qwertz" to "abcdefghijklmnopqrstuvwxyzáčďéěíňóřšťúůýž",
        "sk_qwertz" to "abcdefghijklmnopqrstuvwxyzáäčďéíĺľňóôŕšťúýž",
        "sl_qwertz" to "abcdefghijklmnopqrstuvwxyzčšžđć",
        "hu_qwertz" to "abcdefghijklmnopqrstuvwxyzáéíóöőúüű",
        "ro_qwerty" to "abcdefghijklmnopqrstuvwxyzăâîșț",
        "ca_qwerty" to "abcdefghijklmnopqrstuvwxyzàçèéíïòóúü",
        "id_qwerty" to "abcdefghijklmnopqrstuvwxyz",
        "ms_qwerty" to "abcdefghijklmnopqrstuvwxyz",
        "fil_qwerty" to "abcdefghijklmnopqrstuvwxyzñ",
        "lt_qwerty" to "abcdefghijklmnopqrstuvwxyząčęėįšųūž",
        "lv_qwerty" to "abcdefghijklmnopqrstuvwxyzāčēģīķļņšūž",
        "is_qwerty" to "abcdefghijklmnopqrstuvwxyzáðéíóöúýþæ",
        "uk_jcuken" to "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя",
        "bg_bds" to "абвгдежзийклмнопрстуфхцчшщъьюя",
        // after 0.1.30
        "vi_qwerty" to "abcdđefghijklmnopqrstuvwxyzàáâãèéêìíòóôõùúýăĩũơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ",
        "hr_qwertz" to "abcčćdđefghijklmnoprsštuvzžqwxy",
        "bs_qwertz" to "abcčćdđefghijklmnoprsštuvzžqwxy",
        "sr_latn_qwertz" to "abcčćdđefghijklmnoprsštuvzžqwxy",
        "sr_cyrillic" to "абвгдђежзијклљмнњопрстћуфхцчџш",
        "az_qwerty" to "abcçdeəfgğhxıijkqlmnoöprsştuüvyz",
        "uz_qwerty" to "abcdefghijklmnopqrstuvxyz",
        "sw_qwerty" to "abcdefghijklmnopqrstuvwxyz",
        "eu_qwerty" to "abcdefghijklmnñopqrstuvwxyz",
        "gl_qwerty" to "abcdefghijklmnñopqrstuvwxyzáéíóúü",
        "cy_qwerty" to "abcdefghijklmnopqrstuvwxyzâêîôûŵŷáéíóúẃýàèìòùẁỳäëïöüẅÿ",
    )

    /** Languages whose layouts are not reviewed by a native speaker. */
    private val experimental = setOf(
        "is_qwerty", "bg_bds", "vi_qwerty", "hr_qwertz", "bs_qwertz", "sr_latn_qwertz", "sr_cyrillic", "az_qwerty", "uz_qwerty",
        "sw_qwerty", "eu_qwerty", "gl_qwerty", "cy_qwerty",
    )

    /**
     * The dictionaries of fewer than 20 000 words: Vietnamese writes one syllable per word (wordfreq's list has 10 000), and
     * the Common Voice sentences of Swahili, Basque and Welsh give 16 000-19 000.
     */
    private val smallDictionaries = mapOf("vi_qwerty" to 10_000, "sw_qwerty" to 15_000, "eu_qwerty" to 15_000, "cy_qwerty" to 15_000)

    private val ids = alphabets.keys.toList()

    private fun reachable(id: String): Set<String> {
        val l = repo.get(id)
        val out = HashSet<String>()
        for (k in l.keys) {
            if (k.type == KeyType.LETTER) out += k.text
            for (p in k.popups) out += p
        }
        return out
    }

    private fun dictionary(id: String): KdicDictionary {
        val lang = KdicDictionaries.languageOf(id)
        return KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
    }

    @Test
    fun everyAddedLayoutIsShippedAndParses() {
        for (id in ids) {
            assertTrue(File(layoutDir, "$id.layout").isFile, id)
            val l = repo.get(id)
            assertTrue(l.isLetterPage, id)
            assertTrue(l.locale.isNotBlank() && l.script in setOf("latin", "cyrillic"), id)
            assertEquals(id.substringBefore('_'), l.locale.substringBefore('-'), "$id: locale language")
        }
    }

    @Test
    fun everyAlphabetLetterCanBeTyped() {
        for ((id, alphabet) in alphabets) {
            val have = reachable(id)
            val missing = alphabet.filter { it.toString() !in have }
            assertEquals("", missing, "$id cannot type: $missing")
        }
    }

    @Test
    fun everyPopupIsAWellFormedCharacter() {
        for (id in ids) {
            for (k in repo.get(id).keys.filter { it.type == KeyType.LETTER }) {
                for (p in k.popups) {
                    assertEquals(1, p.codePointCount(0, p.length), "$id: popup '$p' of '${k.text}' is not one character")
                    val cp = p.codePointAt(0)
                    assertTrue(Character.isLetter(cp) || cp in '0'.code..'9'.code || p == "€" || p == "·", "$id: popup '$p' of '${k.text}' is not a letter, digit, euro sign or middle dot")
                    assertTrue(Character.isDefined(cp) && !Character.isISOControl(cp) && cp != 0xFFFD, "$id: popup '$p'")
                    assertEquals(p, java.text.Normalizer.normalize(p, java.text.Normalizer.Form.NFC), "$id: popup '$p' is not in composed form")
                }
                assertEquals(k.text, java.text.Normalizer.normalize(k.text, java.text.Normalizer.Form.NFC), "$id: key '${k.text}' is not in composed form")
            }
        }
    }

    @Test
    fun accentPopupsBelongToTheirBaseLetter() {
        // an accented popup on a Latin key is a variant of that key's letter: no e under the a key and the like
        // (Vietnamese: the tones on a, ă, â, e, ê, i, o, ô, ơ, u, ư and y; Welsh: the w and y with accents)
        val more = mapOf(
            'a' to "ạảấầẩẫậắằẳẵặ", 'e' to "ẹẻẽếềểễệ", 'i' to "ĩỉị", 'o' to "ơọỏốồổỗộớờởỡợ", 'u' to "ũưụủứừửữự", 'y' to "ỳỵỷỹŷ", 'w' to "ŵẃẁẅ",
        )
        val family = mapOf(
            'a' to "áàâãäåāăąæ", 'c' to "çćčĉ", 'd' to "ďđ", 'e' to "éèêëēėęě€", 'g' to "ģğ", 'i' to "íìîïīįı", 'k' to "ķ", 'l' to "ĺľļł·",
            'n' to "ñńňņ", 'o' to "óòôõöøőœ", 'r' to "ŕř", 's' to "śšșßş", 't' to "ťț", 'u' to "úùûüūųűů", 'y' to "ýÿ", 'z' to "žźż", 'ö' to "ø", 'ä' to "æ",
        ).let { f -> (f.keys + more.keys).associateWith { (f[it] ?: "") + (more[it] ?: "") } }
        for (id in ids.filter { repo.get(it).script == "latin" }) {
            for (k in repo.get(id).keys.filter { it.type == KeyType.LETTER }) {
                val base = k.text[0]
                for (p in k.popups) {
                    if (p[0] in '0'..'9') continue
                    val allowed = family[base] ?: ""
                    assertTrue(p in allowed.map { it.toString() }, "$id: popup '$p' does not belong on '${k.text}'")
                }
            }
        }
    }

    @Test
    fun topRowsCarryTheDigitsAsLongPresses() {
        for (id in ids) {
            val l = repo.get(id)
            val hints = l.rows[0].keys.mapNotNull { it.hint }
            assertEquals("1234567890", hints.joinToString(""), id)
        }
    }

    @Test
    fun shiftedFormsExistForEveryLetter() {
        for (id in ids) {
            assertTrue(repo.get(id).keys.filter { it.type == KeyType.LETTER }.all { it.hasCase }, "$id has an uncased letter")
        }
    }

    @Test
    fun rowsAreAboutAsWideAsEachOther() {
        for (id in ids) {
            val w = repo.get(id).rows.map { it.totalWeight }
            assertTrue(w.max() - w.min() <= 1.5f, "$id row widths $w")
        }
    }

    @Test
    fun everyLayoutHasItsDictionaryAndItIsPackaged() {
        // the build rule (app/build.gradle.kts): a dictionary ships with the app when a layout of its language exists
        val layoutLanguages = layoutDir.listFiles().orEmpty().map { KdicDictionaries.languageOf(it.name.removeSuffix(".layout")) }.toSet()
        for (id in ids) {
            val lang = KdicDictionaries.languageOf(id)
            assertTrue(lang in layoutLanguages, id)
            val file = File(dictDir, "$lang.kdic")
            assertTrue(file.isFile, "no dictionary for $id")
            val d = KdicDictionary.read(file.readBytes())
            assertEquals(lang, d.language, id)
            assertTrue(d.wordCount >= (smallDictionaries[id] ?: 20_000), "$id: ${d.wordCount} words")
            assertTrue(SwipeTestSupport.dictionaries.isAvailable(id), id)
        }
        val gradle = File("build.gradle.kts").readText()
        assertTrue("layoutLanguages" in gradle && "unusedDictionaries" in gradle, "the packaging rule changed: update this test")
    }

    @Test
    fun theKeyboardCanTypeAlmostEveryDictionaryWord() {
        for (id in ids) {
            val have = reachable(id).map { it.lowercase()[0] }.toSet()
            val d = dictionary(id)
            var total = 0
            var typeable = 0
            val misses = HashMap<Char, Int>()
            d.forEachEntry { word, _, _, _ ->
                total++
                val bad = word.firstOrNull { it.isLetter() && it !in have }
                if (bad == null) typeable++ else misses.merge(bad, 1, Int::plus)
            }
            val ratio = typeable.toDouble() / total
            assertTrue(ratio >= 0.995, "$id: only ${"%.4f".format(ratio)} of $total words can be typed; missing letters $misses")
        }
    }

    @Test
    fun swipeTypingFoldsAlmostEveryDictionaryWordOntoTheKeys() {
        for (id in ids) {
            val (geo, _) = SwipeTestSupport.geometry(id)
            val layout = assertNotNull(SwipeLayouts.fromGeometry(geo), "$id: no swipe layout")
            val columns = layout.letters.withIndex().associate { it.value to it.index }
            val d = dictionary(id)
            var total = 0
            var ok = 0
            d.forEachEntry { word, _, _, _ ->
                total++
                if (WordFolding.fold(word) { columns[it] ?: -1 } != null) ok++
            }
            assertTrue(ok.toDouble() / total >= 0.995, "$id: only $ok of $total words have a swipe path")
            // the letters of the swipe layout are the lower-case letter keys, in one-to-one correspondence
            assertEquals(repo.get(id).letters.map { it[0].lowercaseChar() }.toSet(), layout.letters.toSet(), id)
        }
    }

    @Test
    fun anAccentedWordWithNoKeyOfItsOwnFoldsToItsBaseLetters() {
        val polish = SwipeTestSupport.geometry("pl_qwerty").first.let { SwipeLayouts.fromGeometry(it)!! }
        val cols = polish.letters.withIndex().associate { it.value to it.index }
        assertEquals("zolc", WordFolding.fold("żółć") { cols[it] ?: -1 })
        val czech = SwipeTestSupport.geometry("cs_qwertz").first.let { SwipeLayouts.fromGeometry(it)!! }
        val c = czech.letters.withIndex().associate { it.value to it.index }
        assertEquals("prestoze", WordFolding.fold("přestože") { c[it] ?: -1 })
        val ro = SwipeTestSupport.geometry("ro_qwerty").first.let { SwipeLayouts.fromGeometry(it)!! }
        val r = ro.letters.withIndex().associate { it.value to it.index }
        assertEquals("tara", WordFolding.fold("țară") { r[it] ?: -1 })
        // a letter that has its own key stays on that key
        val tr = SwipeTestSupport.geometry("tr_q").first.let { SwipeLayouts.fromGeometry(it)!! }
        val t = tr.letters.withIndex().associate { it.value to it.index }
        assertEquals("kız", WordFolding.fold("kız") { t[it] ?: -1 })
        assertEquals("çağ", WordFolding.fold("çağ") { t[it] ?: -1 })
        assertTrue(WordFolding.fold("ışık") { t[it] ?: -1 } == "ışık")
    }

    @Test
    fun turkishShiftKeepsTheDottedAndDotlessIApart() {
        val tr = repo.get("tr_q")
        val i = tr.keys.first { it.text == "i" }
        val dotless = tr.keys.first { it.text == "ı" }
        assertEquals("İ", i.shiftedText)
        assertEquals("I", dotless.shiftedText)
        assertEquals("Î", i.shiftedPopups.first())
    }

    @Test
    fun theLettersRowsAreTheNationalLayouts() {
        fun row(id: String, r: Int) = repo.get(id).rows[r].keys.filter { it.type == KeyType.LETTER }.joinToString("") { it.text }
        assertEquals("qwertyuıopğü", row("tr_q", 0))
        assertEquals("asdfghjklşi", row("tr_q", 1))
        assertEquals("zxcvbnmöç", row("tr_q", 2))
        assertEquals("qwertyuiopå", row("sv_qwerty", 0))
        assertEquals("asdfghjklöä", row("sv_qwerty", 1))
        assertEquals("asdfghjklæø", row("da_qwerty", 1))
        assertEquals("asdfghjkløæ", row("nb_qwerty", 1))
        assertEquals("qwertzuiop", row("cs_qwertz", 0))
        assertEquals("yxcvbnm", row("cs_qwertz", 2))
        assertEquals("asdfghjklç", row("pt_qwerty", 1))
        assertEquals("йцукенгшщзхї", row("uk_jcuken", 0))
        assertEquals("фівапролджє", row("uk_jcuken", 1))
        assertEquals("qwertyuiop", row("it_qwerty", 0))
    }

    @Test
    fun languagesWithElisionAndUkrainianHaveAnApostropheKey() {
        for (id in listOf("it_qwerty", "ca_qwerty", "uk_jcuken")) {
            assertTrue(repo.get(id).keys.any { it.type == KeyType.TEXT && it.text == "'" }, id)
        }
    }

    @Test
    fun layoutsNotReviewedByNativeSpeakersSayExperimental() {
        for (id in ids) {
            assertEquals(id in experimental, "experimental" in repo.get(id).name, id)
        }
    }

    @Test
    fun everySubtypeAndLabelIsDeclared() {
        val method = File("src/main/res/xml/method.xml").readText()
        val strings = File("src/main/res/values/strings.xml").readText()
        for (id in repo.languageIds) {
            assertTrue("KeyboardLayoutSet=$id\"" in method, "$id has no subtype in method.xml")
        }
        val labels = Regex("@string/(subtype_\\w+)").findAll(method).map { it.groupValues[1] }.toList()
        assertEquals(labels.size, labels.toSet().size, "a subtype label is used twice")
        for (label in labels) assertTrue("name=\"$label\"" in strings, "$label missing in strings.xml")
        // a subtype and its layout agree on the language
        val pairs = Regex("imeSubtypeLocale=\"([^\"]+)\"[^>]*?KeyboardLayoutSet=(\\w+)", RegexOption.DOT_MATCHES_ALL).findAll(method)
        for (m in pairs) {
            val locale = m.groupValues[1]
            val layout = m.groupValues[2]
            val lang = locale.substringBefore('_').let { if (it == "iw") "he" else it }
            assertEquals(layout.substringBefore('_'), lang, "subtype $locale uses layout $layout")
        }
    }
}
