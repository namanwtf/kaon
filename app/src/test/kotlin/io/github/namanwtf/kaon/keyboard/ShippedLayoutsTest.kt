package io.github.namanwtf.kaon.keyboard

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every layout file that ships in the APK must parse and make sense. Reads the asset files straight from the source tree. */
class ShippedLayoutsTest {
    private val dir = File("src/main/assets/layouts")

    private val source = object : LayoutSource {
        override fun ids() = dir.listFiles { f -> f.name.endsWith(".layout") }!!.map { it.name.removeSuffix(".layout") }.sorted()
        override fun read(id: String): String? = File(dir, "$id.layout").takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }
    private val repo = LayoutRepository(source)

    private val languages = listOf(
        "en_qwerty", "en_dvorak", "de_qwertz", "fr_azerty", "es_qwerty", "ru_jcuken", "el_greek", "he_standard", "ar_standard", "hi_inscript",
        "it_qwerty", "pt_qwerty", "tr_q", "nl_qwerty", "pl_qwerty", "sv_qwerty", "da_qwerty", "nb_qwerty", "fi_qwerty", "cs_qwertz", "sk_qwertz",
        "sl_qwertz", "hu_qwertz", "ro_qwerty", "ca_qwerty", "id_qwerty", "ms_qwerty", "fil_qwerty", "lt_qwerty", "lv_qwerty", "is_qwerty",
        "uk_jcuken", "bg_bds", "hi_latn_qwerty", "hi_translit_qwerty",
        "bn_inscript", "mr_inscript", "ta_inscript", "te_inscript", "gu_inscript", "kn_inscript", "ml_inscript", "pa_inscript", "ur_standard",
        "bn_translit_qwerty", "mr_translit_qwerty", "ta_translit_qwerty", "te_translit_qwerty", "gu_translit_qwerty", "kn_translit_qwerty",
        "ml_translit_qwerty", "pa_translit_qwerty",
        "vi_qwerty", "hr_qwertz", "bs_qwertz", "sr_latn_qwertz", "sr_cyrillic", "az_qwerty", "uz_qwerty", "sw_qwerty", "eu_qwerty",
        "gl_qwerty", "cy_qwerty", "ka_qwerty", "hy_phonetic",
        "ko_dubeolsik", "ja_romaji", "ja_12key", "zh_pinyin", "zh_hant_pinyin",
    )

    /** The InScript layouts of the Indian scripts: no case, a second (shift) form on most keys instead. */
    private val inscript = languages.filter { it.endsWith("_inscript") }

    @Test
    fun theLayoutDirectoryIsWhereTheTestsExpectIt() {
        assertTrue(dir.isDirectory, "run from the app module: ${dir.absolutePath}")
    }

    @Test
    fun everyLayoutFileParses() {
        for (id in source.ids()) repo.get(id)
    }

    @Test
    fun allPromisedLanguagesAndPagesAreShipped() {
        assertEquals(languages.sorted(), repo.languageIds.sorted())
        for (page in listOf("symbols1", "symbols2", "numeric", "phone")) assertTrue(repo.get(page).kind.id == page)
    }

    @Test
    fun everyLanguageDeclaresLocaleScriptAndItsLetters() {
        for (id in languages) {
            val l = repo.get(id)
            assertTrue(l.locale.isNotBlank(), "$id locale")
            assertTrue(l.script.isNotBlank(), "$id script")
            // a flick layout's keys type five kana each (ja_12key): eleven keys
            assertTrue(l.letters.size >= if (l.flick) 10 else 20, "$id has ${l.letters.size} letters")
            assertEquals(l.letters.toSet().size, l.letters.size, "$id repeats a letter")
        }
    }

    @Test
    fun noPopupRepeatsAKeyOfTheSameLayoutOrAnotherPopup() {
        for (id in languages) {
            val l = repo.get(id)
            val keyTexts = l.keys.filter { it.type == KeyType.LETTER }.map { it.text }.toSet()
            val seen = HashMap<String, String>()
            for (k in l.keys.filter { it.type == KeyType.LETTER }) {
                for (p in k.popups) {
                    assertTrue(p !in keyTexts, "$id: popup '$p' of '${k.text}' is also a key of its own")
                    val other = seen.put(p, k.text)
                    assertTrue(other == null || other == k.text, "$id: popup '$p' is on both '$other' and '${k.text}'")
                }
            }
        }
    }

    @Test
    fun theLanguagePickerListsLayoutsByDisplayNameNotFileName() {
        val names = repo.languages().map { it.second }
        val collator = java.text.Collator.getInstance(java.util.Locale.ROOT).apply { strength = java.text.Collator.PRIMARY }
        assertEquals(names.sortedWith(collator), names)
        assertEquals(repo.languageIds.sorted(), repo.languages().map { it.first }.sorted(), "same layouts, only the order differs")
        val latin = names.filter { it[0] in 'A'..'Z' || it[0] in "ČÍ" }
        assertTrue(latin.indexOf("Čeština (QWERTZ)") < latin.indexOf("Dansk (QWERTY)"), "Čeština sorts with C, before Dansk: $latin")
        assertTrue(names.indexOf("Português (Brasil)") > names.indexOf("Polski (QWERTY)"))
    }

    @Test
    fun hindiIsMarkedExperimentalUntilNativeSpeakersHaveReviewedIt() {
        assertTrue("experimental" in repo.get("hi_inscript").name)
        for (id in inscript + "ur_standard") assertTrue("experimental" in repo.get(id).name, id)
    }

    @Test
    fun everyLanguageFileDeclaresItsLettersExplicitly() {
        for (id in languages) {
            val header = source.read(id)!!.lineSequence().takeWhile { it.trim() != "---" }.firstOrNull { it.startsWith("letters:") }
            assertTrue(header != null, "$id has no 'letters:' header")
        }
    }

    @Test
    fun everyLanguageHasTheEssentialKeys() {
        for (id in languages) {
            val l = repo.get(id)
            val types = l.keys.map { it.type }.toSet()
            for (t in listOf(KeyType.DELETE, KeyType.ENTER, KeyType.SPACE, KeyType.LANGUAGE_SWITCH, KeyType.LAYER_SWITCH, KeyType.COMMA, KeyType.PERIOD)) {
                assertTrue(t in types, "$id lacks $t")
            }
            // kana have no case: the 12 kana keys have no shift key either
            assertEquals(l.script !in setOf("hebrew", "arabic", "japanese"), KeyType.SHIFT in types, "$id shift key")
        }
    }

    @Test
    fun rightToLeftScriptsAreMarked() {
        assertTrue(repo.get("he_standard").rtl)
        assertTrue(repo.get("ar_standard").rtl)
        assertTrue(repo.get("ur_standard").rtl)
        for (id in languages.filter { it != "ur_standard" && repo.get(it).script !in setOf("hebrew", "arabic") }) assertTrue(!repo.get(id).rtl, id)
        assertTrue(!repo.get("en_qwerty").rtl)
    }

    @Test
    fun theBottomRowIsOnTheLastRowOfEveryPage() {
        for (id in source.ids()) {
            val l = repo.get(id)
            if (l.kind == LayerKind.PHONE) continue
            assertEquals(l.rows.size - 1, l.bottomRowIndex(), id)
        }
    }

    @Test
    fun rowsOfALayoutAreAboutAsWideAsEachOther() {
        for (id in languages) {
            val l = repo.get(id)
            val widths = l.rows.map { it.totalWeight }
            assertTrue(widths.max() - widths.min() <= 2.5f, "$id row widths $widths")
        }
    }

    @Test
    fun everyKeyOfEveryPageHasAHitAreaAndNoOverlap() {
        for (id in source.ids()) {
            val l = repo.resolve(if (id in languages) id else "en_qwerty", if (id in languages) LayerKind.LETTERS else repo.get(id).kind, FieldVariant.TEXT, false)
            val g = KeyboardGeometry()
            g.layout(l, 1080f, 0f, 1080f, 140f, 12f, 12f, 6f, 8f)
            for (i in 0 until g.keyCount) {
                assertTrue(g.keyWidth(i) > 20f, "$id key $i too narrow: ${l.keys[i]}")
                assertEquals(i, g.keyAt(g.centerX(i), g.centerY(i)), "$id key $i")
                if (i + 1 < g.keyCount && g.top[i] == g.top[i + 1]) assertTrue(g.right[i] <= g.left[i + 1] + 0.01f, "$id keys $i/${i + 1} overlap")
            }
        }
    }

    @Test
    fun shiftedFormsExistForCasedScripts() {
        // Georgian has no case either: its shift writes seven other letters (ka_qwerty); Hangul neither: shift writes the five
        // doubled consonants and two vowels (ko_dubeolsik)
        for (id in languages.filter { it !in inscript && repo.get(it).script !in setOf("hebrew", "arabic", "georgian", "hangul", "japanese") }) {
            val l = repo.get(id)
            // (Japanese's long vowel mark ー is a kana of its own, typed as it is)
            assertTrue(l.keys.filter { it.type == KeyType.LETTER && it.text != "ß" && it.text != "ー" }.all { it.hasCase }, "$id has an uncased letter")
        }
        // Devanagari has no case, but every InScript key has an explicit second (shift) form
        assertTrue(repo.get("hi_inscript").keys.filter { it.type == KeyType.LETTER }.count { it.hasCase } >= 30)
        // the other Indian scripts: most keys (Tamil has fewer letters, so fewer second forms)
        for (id in inscript) assertTrue(repo.get(id).keys.filter { it.type == KeyType.LETTER }.count { it.hasCase } >= 15, id)
    }

    @Test
    fun topRowsOfLatinLayoutsCarryDigitHints() {
        for (id in listOf("en_qwerty", "de_qwertz", "fr_azerty")) {
            val hints = repo.get(id).rows[0].keys.mapNotNull { it.hint }
            assertEquals("1234567890", hints.joinToString(""), id)
        }
    }

    @Test
    fun resolvingAnUnknownLanguageFallsBackToEnglish() {
        val l = repo.resolve("nope", LayerKind.LETTERS, FieldVariant.TEXT, false)
        assertEquals("en_qwerty", l.id)
    }

    @Test
    fun theWayBackKeyUsesTheLanguagesOwnLabel() {
        val symbols = repo.resolve("ru_jcuken", LayerKind.SYMBOLS1, FieldVariant.TEXT, false)
        val back = symbols.keys.first { it.type == KeyType.LAYER_SWITCH && it.target == LayerKind.LETTERS }
        assertEquals("АБВ", back.label)
        val en = repo.resolve("en_qwerty", LayerKind.SYMBOLS1, FieldVariant.TEXT, false)
        assertEquals("ABC", en.keys.first { it.type == KeyType.LAYER_SWITCH && it.target == LayerKind.LETTERS }.label)
    }

    @Test
    fun numberAndPhonePadsHaveNoLetterPageKeys() {
        for (page in listOf("numeric", "phone")) {
            val l = repo.get(page)
            assertTrue(l.keys.none { it.type == KeyType.LAYER_SWITCH || it.type == KeyType.LANGUAGE_SWITCH }, page)
            assertTrue(l.keys.any { it.type == KeyType.ENTER } && l.keys.any { it.type == KeyType.DELETE }, page)
        }
    }
}
