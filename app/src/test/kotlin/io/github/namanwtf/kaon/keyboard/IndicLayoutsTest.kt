package io.github.namanwtf.kaon.keyboard

import io.github.namanwtf.kaon.ime.CandidateKind
import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.KdicSuggestionProvider
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.prediction.KdicDictionary
import io.github.namanwtf.kaon.spell.SpellLanguages
import java.io.File
import java.text.Normalizer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The native-script layouts of the Indian languages after Hindi (InScript; Urdu phonetic): each parses, writes only its script,
 * can type almost every word of its dictionary, has its subtypes, is packaged with its dictionary, and its words are
 * suggested; Urdu is right to left. They are new languages: none is enabled unless the user adds it.
 */
class IndicLayoutsTest {
    private val repo = SwipeTestSupport.repo
    private val dictDir = File("src/main/assets/dicts")

    /** Layout id to its dictionary language and the Unicode script of its letters. */
    private val layouts = mapOf(
        "bn_inscript" to ("bn" to Character.UnicodeScript.BENGALI),
        "mr_inscript" to ("mr" to Character.UnicodeScript.DEVANAGARI),
        "ta_inscript" to ("ta" to Character.UnicodeScript.TAMIL),
        "te_inscript" to ("te" to Character.UnicodeScript.TELUGU),
        "gu_inscript" to ("gu" to Character.UnicodeScript.GUJARATI),
        "kn_inscript" to ("kn" to Character.UnicodeScript.KANNADA),
        "ml_inscript" to ("ml" to Character.UnicodeScript.MALAYALAM),
        "pa_inscript" to ("pa" to Character.UnicodeScript.GURMUKHI),
        "ur_standard" to ("ur" to Character.UnicodeScript.ARABIC),
    )

    private val store = PredictionTestSupport.store(PredictionTestSupport.tempDir(), PredictionTestSupport.ManualScheduler())
    private val provider = KdicSuggestionProvider(KdicDictionaries(PredictionTestSupport.source), store)

    @AfterTest
    fun tearDown() = provider.release()

    private fun dictionary(lang: String) = KdicDictionary.read(File(dictDir, "$lang.kdic").readBytes())

    /** Everything a key of [id] writes: the key, its shifted form and its long-press characters. */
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

    /** True if [word] is a sequence of what the keys write (each key's text is one character and its marks, or a few). */
    private fun typeable(word: String, keys: Set<String>, longest: Int): Boolean {
        val w = Normalizer.normalize(word, Normalizer.Form.NFC)
        val ok = BooleanArray(w.length + 1)
        ok[0] = true
        for (i in 0 until w.length) {
            if (!ok[i]) continue
            for (n in 1..minOf(longest, w.length - i)) if (w.substring(i, i + n) in keys) ok[i + n] = true
        }
        return ok[w.length]
    }

    @Test
    fun everyLayoutParsesWritesItsScriptAndSaysExperimental() {
        for ((id, v) in layouts) {
            val (lang, script) = v
            val l = repo.get(id)
            assertTrue(l.isLetterPage, id)
            assertTrue("experimental" in l.name, id)
            assertEquals(lang, KdicDictionaries.languageOf(id))
            for (s in reachable(id)) {
                if (s.length == 1 && s[0] in '0'..'9') continue // the corner digit hints
                for (c in s) {
                    val sc = Character.UnicodeScript.of(c.code)
                    assertTrue(sc == script || sc == Character.UnicodeScript.INHERITED, "$id: '$s' is not ${script.name}")
                }
            }
        }
    }

    @Test
    fun theKeyboardCanTypeAlmostEveryDictionaryWord() {
        for ((id, v) in layouts) {
            val keys = reachable(id)
            val longest = keys.maxOf { it.length }
            var total = 0
            var ok = 0
            val missed = ArrayList<String>()
            dictionary(v.first).forEachEntry { word, _, _, _ ->
                total++
                if (typeable(word, keys, longest)) ok++ else if (missed.size < 12) missed += word
            }
            val ratio = ok.toDouble() / total
            assertTrue(ratio >= 0.995, "$id: only ${"%.4f".format(ratio)} of $total words can be typed, e.g. $missed")
        }
    }

    @Test
    fun theViramaGivesTheJoinersOnALongPressMarathiHasItsCandraAUrduItsHarakat() {
        val joiners = listOf(PopupLabels.ZWNJ, PopupLabels.ZWJ)
        val viramas = mapOf("bn" to "্", "mr" to "्", "gu" to "્", "ta" to "்", "te" to "్", "kn" to "್", "ml" to "്", "pa" to "੍")
        for ((lang, virama) in viramas) {
            val key = repo.get("${lang}_inscript").keys.single { it.text == virama }
            assertEquals(joiners, key.popups, lang)
            assertEquals(joiners, key.shiftedPopups, lang)
        }
        // Hindi's layout is as it was: no joiners on any key
        assertTrue(repo.get("hi_inscript").keys.none { k -> (k.popups + k.shiftedPopups).any { it in joiners } })
        assertEquals("ZWNJ", PopupLabels.shown(PopupLabels.ZWNJ))
        assertEquals("ZWJ", PopupLabels.shown(PopupLabels.ZWJ))
        assertEquals("অ", PopupLabels.shown("অ"))
        assertEquals("\u25CC\u064E", PopupLabels.shown("\u064E"))
        assertEquals("\u25CC\u0670", PopupLabels.shown("\u0670"))
        // every popup of the layouts of 0.1.30 is drawn as it was
        for (id in listOf("hi_inscript", "ar_standard", "he_standard", "en_qwerty", "ru_jcuken", "el_greek", "tr_q", "hi_translit_qwerty"))
            for (k in repo.get(id).keys) for (p in k.popups + k.shiftedPopups) assertEquals(p, PopupLabels.shown(p), "$id $p")
        // Marathi's ॲ (ॲप, ॲसिड) first on a long press of ॅ, then Hindi's ऍ
        val candra = repo.get("mr_inscript").keys.single { it.shiftedText == "ॅ" }
        assertEquals(listOf("ॲ", "ऍ"), candra.popups)
        assertTrue("ॲ" in reachable("mr_inscript"))
        // Urdu's harakat on a long press of ء, after its digit
        val hamza = repo.get("ur_standard").keys.single { it.text == "ء" }
        assertEquals(listOf("۸", "\u064E", "\u0650", "\u064F", "\u0651", "\u0652", "\u064B", "\u0670"), hamza.popups)
    }

    @Test
    fun urduIsRightToLeftWithNoShiftAndUrduDigitsAndPunctuation() {
        val ur = repo.get("ur_standard")
        assertTrue(ur.rtl)
        assertEquals("arabic", ur.script)
        assertTrue(ur.keys.none { it.type == KeyType.SHIFT })
        assertEquals("۱۲۳۴۵۶۷۸۹۰", ur.digits)
        assertEquals("،", ur.keys.first { it.type == KeyType.COMMA }.text)
        assertEquals("۔", ur.keys.first { it.type == KeyType.PERIOD }.text)
        // Urdu's own letters, not their Arabic look-alikes (which the dictionary leaves out)
        val keys = reachable("ur_standard")
        for (c in listOf("ک", "ی", "ہ", "ے", "ں", "ٹ", "ڈ", "ڑ", "ھ")) assertTrue(c in keys, c)
        for (c in listOf("ك", "ي", "ة")) assertTrue(c !in keys, c)
        // and the other layouts stay left to right
        for (id in layouts.keys - "ur_standard") assertTrue(!repo.get(id).rtl, id)
    }

    @Test
    fun everyLayoutHasItsSubtypesAndItsDictionaryIsPackaged() {
        val method = File("src/main/res/xml/method.xml").readText()
        val spell = File("src/main/res/xml/spellchecker.xml").readText()
        val strings = File("src/main/res/values/strings.xml").readText()
        for ((id, v) in layouts) {
            val lang = v.first
            assertEquals(1, Regex("KeyboardLayoutSet=$id\"").findAll(method).count(), id)
            assertTrue("<string name=\"subtype_$lang\">" in strings, id)
            assertTrue("android:label=\"@string/subtype_$lang\"" in spell, id)
            assertTrue(File(dictDir, "$lang.kdic").isFile, id)
            assertTrue(SwipeTestSupport.dictionaries.isAvailable(id), id)
            assertEquals(lang, SpellLanguages.ofLocale(repo.get(id).locale.replace('-', '_')))
        }
        // the build packages a dictionary only for a language with a layout: these have one
        val gradle = File("build.gradle.kts").readText()
        assertTrue("layoutLanguages" in gradle && "unusedDictionaries" in gradle, "the packaging rule changed: update this test")
    }

    @Test
    fun eachScriptIsItsOwnAlphabetForMixingAndSpellChecking() {
        val scripts = mapOf("bn" to "beng", "mr" to "deva", "ta" to "taml", "te" to "telu", "gu" to "gujr", "kn" to "knda", "ml" to "mlym", "pa" to "guru", "ur" to "arab")
        for ((lang, script) in scripts) assertEquals(script, KdicDictionaries.scriptOf(lang), lang)
        // so none of them is mixed with English, and Marathi only with the Devanagari languages
        assertEquals("latn", KdicDictionaries.scriptOf("en"))
        assertEquals(KdicDictionaries.scriptOf("hi"), KdicDictionaries.scriptOf("mr"))
        for ((word, script) in listOf("আমি" to "beng", "நான்" to "taml", "నేను" to "telu", "હું" to "gujr", "ನಾನು" to "knda", "ഞാൻ" to "mlym", "ਮੈਂ" to "guru", "میں" to "arab", "मी" to "deva")) {
            assertEquals(script, SpellLanguages.scriptOfWord(word), word)
        }
    }

    @Test
    fun aFewKnownWordsAreSuggestedInEachLanguage() {
        val cases = mapOf(
            "bn_inscript" to listOf("ধন্যবা" to "ধন্যবাদ", "বাংলাদে" to "বাংলাদেশ"),
            "mr_inscript" to listOf("धन्यवा" to "धन्यवाद", "महाराष्ट्" to "महाराष्ट्र"),
            "ta_inscript" to listOf("நன்ற" to "நன்றி", "தமிழ்நா" to "தமிழ்நாடு"),
            "te_inscript" to listOf("ధన్యవా" to "ధన్యవాదాలు", "తెలంగా" to "తెలంగాణ"),
            "gu_inscript" to listOf("આભા" to "આભાર", "ગુજરા" to "ગુજરાત"),
            "kn_inscript" to listOf("ಧನ್ಯವಾ" to "ಧನ್ಯವಾದ", "ಕರ್ನಾಟ" to "ಕರ್ನಾಟಕ"),
            "ml_inscript" to listOf("നന്ദ" to "നന്ദി", "കേരള" to "കേരളത്തിൽ"),
            "pa_inscript" to listOf("ਧੰਨਵਾ" to "ਧੰਨਵਾਦ", "ਪੰਜਾ" to "ਪੰਜਾਬ"),
            "ur_standard" to listOf("شکری" to "شکریہ", "پاکست" to "پاکستان"),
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
