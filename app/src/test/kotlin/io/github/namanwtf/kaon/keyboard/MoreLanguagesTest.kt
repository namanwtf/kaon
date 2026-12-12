package io.github.namanwtf.kaon.keyboard

import io.github.namanwtf.kaon.gesture.FlickCase
import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.CaseText
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.swipe.SwipeLayouts
import io.github.namanwtf.kaon.ime.swipe.SwipeResults
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.spell.SpellLanguages
import io.github.namanwtf.kaon.swipe.SwipeCandidate
import io.github.namanwtf.kaon.swipe.WordFolding
import java.io.File
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The languages added after the Indian ones: Vietnamese, Croatian, Bosnian, Serbian (Cyrillic and Latin), Azerbaijani, Uzbek,
 * Swahili, Basque, Galician, Welsh, Georgian and Armenian. The Latin and Cyrillic layouts are also in [AddedLanguageLayoutsTest];
 * here: Georgian and Armenian, the dictionary they share or not, their subtypes, and a few known words of each language.
 */
class MoreLanguagesTest {
    private val repo = SwipeTestSupport.repo
    private val dictDir = File("src/main/assets/dicts")

    /** Layout id to its dictionary language. */
    private val layouts = mapOf(
        "vi_qwerty" to "vi", "hr_qwertz" to "sh", "bs_qwertz" to "sh", "sr_latn_qwertz" to "sh", "sr_cyrillic" to "sr",
        "az_qwerty" to "az", "uz_qwerty" to "uz", "sw_qwerty" to "sw", "eu_qwerty" to "eu", "gl_qwerty" to "gl", "cy_qwerty" to "cy",
        "ka_qwerty" to "ka", "hy_phonetic" to "hy",
    )

    private val store = PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
    private val provider = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), store)

    @AfterTest
    fun tearDown() = provider.release()

    private fun reachable(id: String): Set<String> {
        val out = HashSet<String>()
        for (k in repo.get(id).keys.filter { it.type == KeyType.LETTER }) {
            out += k.text
            out += k.shiftedText
            out += k.popups
            out += k.shiftedPopups
        }
        return out
    }

    @Test
    fun everyLayoutParsesSaysExperimentalAndHasItsDictionary() {
        for ((id, lang) in layouts) {
            val l = repo.get(id)
            assertTrue(l.isLetterPage, id)
            assertTrue("experimental" in l.name, id)
            assertTrue(!l.rtl, id)
            assertEquals(lang, KdicDictionaries.languageOf(id), id)
            val d = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())
            assertEquals(lang, d.language, id)
            assertTrue(SwipeTestSupport.dictionaries.isAvailable(id), id)
        }
    }

    @Test
    fun georgianAndArmenianWriteOnlyTheirScriptAndCanTypeTheirDictionary() {
        val scripts = mapOf(
            "ka_qwerty" to Character.UnicodeScript.GEORGIAN,
            "hy_phonetic" to Character.UnicodeScript.ARMENIAN,
        )
        for ((id, script) in scripts) {
            val keys = reachable(id)
            for (s in keys) {
                if (s.length == 1 && s[0] in '0'..'9') continue
                for (c in s) assertEquals(script, Character.UnicodeScript.of(c.code), "$id: '$s'")
            }
            val have = keys.flatMap { it.toList() }.toSet()
            var total = 0
            var ok = 0
            val missed = ArrayList<String>()
            KdicDictionary.read(File(dictDir, "${layouts.getValue(id)}.kdic").readBytes()).forEachEntry { word, _, _, _ ->
                total++
                if (word.all { it in have }) ok++ else if (missed.size < 12) missed += word
            }
            assertTrue(ok.toDouble() / total >= 0.995, "$id: only $ok of $total words can be typed, e.g. $missed")
        }
        // Georgian has no case: shift writes the seven letters of the shifted keys, never the capitals (Mtavruli) of Unicode 11
        val ka = repo.get("ka_qwerty")
        for (k in ka.keys.filter { it.type == KeyType.LETTER }) {
            assertTrue(k.shiftedText.all { it.code in 0x10D0..0x10FF }, "ka: '${k.text}' shifts to '${k.shiftedText}'")
        }
        assertEquals("ჭღთშჟძჩ", ka.keys.filter { it.type == KeyType.LETTER && it.hasCase }.joinToString("") { it.shiftedText })
        // Armenian has case, and its own full stop
        val hy = repo.get("hy_phonetic")
        assertTrue(hy.keys.filter { it.type == KeyType.LETTER && it.text != "և" }.all { it.hasCase })
        assertEquals("։", hy.keys.first { it.type == KeyType.PERIOD }.text)
    }

    @Test
    fun swipeTypingFindsTheGeorgianAndArmenianWordsOfTheLetterKeys() {
        // A swipe passes the letter keys only: the letters on shift (Georgian) or on a long press (Armenian) are not on its
        // path, so a word with one of them is typed by tapping (docs/MULTILANGUAGE.md, "More languages"). Every other word
        // has a swipe path.
        for (id in listOf("ka_qwerty", "hy_phonetic")) {
            val (geo, _) = SwipeTestSupport.geometry(id)
            val layout = assertNotNull(SwipeLayouts.fromGeometry(geo), "$id: no swipe layout")
            val columns = layout.letters.withIndex().associate { it.value to it.index }
            var onKeys = 0
            var ok = 0
            KdicDictionary.read(File(dictDir, "${layouts.getValue(id)}.kdic").readBytes()).forEachEntry { word, _, _, _ ->
                if (word.all { it in columns }) {
                    onKeys++
                    if (WordFolding.fold(word) { columns[it] ?: -1 } != null) ok++
                }
            }
            assertTrue(onKeys > 10_000 && ok.toDouble() / onKeys >= 0.995, "$id: only $ok of $onKeys words have a swipe path")
        }
    }

    @Test
    fun croatianBosnianAndLatinSerbianShareOneDictionaryCyrillicSerbianHasItsOwn() {
        for (id in listOf("hr_qwertz", "bs_qwertz", "sr_latn_qwertz")) assertEquals("sh", KdicDictionaries.languageOf(id), id)
        assertEquals("sr", KdicDictionaries.languageOf("sr_cyrillic"))
        assertEquals("latn", KdicDictionaries.scriptOf("sh"))
        assertEquals("cyrl", KdicDictionaries.scriptOf("sr"))
        // the Cyrillic list is the Latin one letter for letter (lj nj dž are one letter each)
        val sh = KdicDictionary.read(File(dictDir, "sh.kdic").readBytes())
        val sr = KdicDictionary.read(File(dictDir, "sr.kdic").readBytes())
        for ((latin, cyrillic) in listOf("hvala" to "хвала", "ljubav" to "љубав", "njegov" to "његов", "beograd" to "београд")) {
            assertTrue(sh.contains(latin), latin)
            assertTrue(sr.contains(cyrillic), cyrillic)
        }
        // a prefix before j writes н and ј, not њ (konj alone stays коњ)
        assertTrue(sr.contains("инјекција"))
        assertTrue(!sr.contains("ињекција"))
        assertTrue(sr.contains("коњ"))
        // everyday Croatian words Serbian does not use are left out of the Cyrillic list (the Latin one keeps them)
        for ((latin, cyrillic) in listOf("tko" to "тко", "kruh" to "крух", "tjedan" to "тједан")) {
            assertTrue(sh.contains(latin), latin)
            assertTrue(!sr.contains(cyrillic), cyrillic)
        }
        for (w in listOf("ко", "хлеб", "недеља")) assertTrue(sr.contains(w), w)
        // the spell checker: the locales of the subtypes and those Android may hand it
        for ((locale, lang) in mapOf("hr" to "sh", "hr_HR" to "sh", "bs" to "sh", "sr_ZZ" to "sh", "sr_Latn_RS" to "sh", "sr-Latn" to "sh", "sr" to "sr", "sr_RS" to "sr"))
            assertEquals(lang, SpellLanguages.ofLocale(locale), locale)
        // Hinglish is unchanged
        assertEquals("hi-latn", SpellLanguages.ofLocale("hi_ZZ"))
        assertEquals("hi", SpellLanguages.ofLocale("hi_IN"))
    }

    @Test
    fun georgianAndArmenianAreTheirOwnAlphabets() {
        assertEquals("geor", KdicDictionaries.scriptOf("ka"))
        assertEquals("armn", KdicDictionaries.scriptOf("hy"))
        assertEquals("geor", SpellLanguages.scriptOfWord("გამარჯობა"))
        assertEquals("armn", SpellLanguages.scriptOfWord("բարև"))
        for (lang in listOf("vi", "az", "uz", "sw", "eu", "gl", "cy")) assertEquals("latn", KdicDictionaries.scriptOf(lang), lang)
    }

    @Test
    fun georgianHasNoCapitalsAtTheStartOfASentenceArmenianDoes() {
        val ka = CaseText.localeOf("ka_qwerty")
        // Mkhedruli has no capitals: shift and a sentence start leave it as it is (Mtavruli is for all-caps text only)
        assertEquals("გამარჯობა", CaseText.capitalizeFirst("გამარჯობა", ka))
        assertEquals("ჿ", CaseText.capitalizeFirst("ჿ", ka))
        assertEquals("გამარჯობა", FlickCase.apply("გამარჯობა", ShiftState.ONCE, ka))
        assertEquals(listOf("გამარჯობა"), SwipeResults.format(listOf(SwipeCandidate("გამარჯობა", 0.0, 1)), shifted = true, locale = ka))
        // caps lock still writes Mtavruli, as before
        assertEquals("გამარჯობა".uppercase(ka), FlickCase.apply("გამარჯობა", ShiftState.LOCKED, ka))
        // every other script capitalises exactly as before
        assertEquals("Բարև", CaseText.capitalizeFirst("բարև", CaseText.localeOf("hy_phonetic")))
        assertEquals("Привет", CaseText.capitalizeFirst("привет", Locale.ROOT))
        assertEquals("Ǆep", CaseText.capitalizeFirst("ǆep", Locale.ROOT))
        assertEquals("Hello", CaseText.capitalizeFirst("hello", Locale.ROOT))
        assertEquals("İyi", CaseText.capitalizeFirst("iyi", CaseText.localeOf("tr_q")))
        assertEquals("Ẽ", CaseText.capitalizeFirst("ẽ", Locale.ROOT))
        assertEquals("Ωμέγα", CaseText.capitalizeFirst("ωμέγα", Locale.ROOT))
        for (cp in 0x10A0..0x10FF) {
            val c = String(Character.toChars(cp))
            if (CaseText.isMkhedruli(cp)) assertEquals(c, CaseText.capitalizeFirst(c, ka))
        }
    }

    @Test
    fun everyLayoutHasItsSubtypes() {
        val method = File("src/main/res/xml/method.xml").readText()
        val spell = File("src/main/res/xml/spellchecker.xml").readText()
        val strings = File("src/main/res/values/strings.xml").readText()
        for (id in layouts.keys) {
            val label = "subtype_" + id.substringBeforeLast('_')
            assertEquals(1, Regex("KeyboardLayoutSet=$id\"").findAll(method).count(), id)
            assertTrue("<string name=\"$label\">" in strings, id)
            assertTrue("android:label=\"@string/$label\"" in spell, id)
        }
    }

    @Test
    fun aFewKnownWordsAreSuggestedInEachLanguage() {
        val cases = mapOf(
            "vi_qwerty" to listOf("ngườ" to "người", "khôn" to "không"),
            "hr_qwertz" to listOf("hval" to "hvala", "hrvatsk" to "hrvatska"),
            "bs_qwertz" to listOf("hval" to "hvala"),
            "sr_latn_qwertz" to listOf("beogr" to "beograd", "srbij" to "srbiji"),
            "sr_cyrillic" to listOf("хвал" to "хвала", "србиј" to "србији"),
            "az_qwerty" to listOf("azərbayc" to "azərbaycan", "sala" to "salam"),
            "uz_qwerty" to listOf("rahma" to "rahmat", "o'zbek" to "o'zbekiston"),
            "sw_qwerty" to listOf("asant" to "asante", "tanzan" to "tanzania"),
            "eu_qwerty" to listOf("eskerr" to "eskerrak", "euska" to "euskara"),
            "gl_qwerty" to listOf("graz" to "grazas", "galic" to "galicia"),
            "cy_qwerty" to listOf("diol" to "diolch", "cymr" to "cymru"),
            "ka_qwerty" to listOf("გამარჯობ" to "გამარჯობა", "საქართვ" to "საქართველოს"),
            "hy_phonetic" to listOf("շնորհակալ" to "շնորհակալություն", "հայաստ" to "հայաստանի"),
        )
        for ((id, pairs) in cases) {
            val locale = repo.get(id).locale
            provider.onInputStarted(id, incognito = false)
            for ((typed, word) in pairs) {
                val r = provider.suggest(SuggestionRequest(typed, emptyList(), id, locale, 3, false, true))
                assertTrue(r.any { it.text == word && it.kind != CandidateKind.TYPED }, "$id: $typed -> $r")
            }
            assertTrue(provider.knowsWord(pairs[0].second, id), id)
        }
    }
}
