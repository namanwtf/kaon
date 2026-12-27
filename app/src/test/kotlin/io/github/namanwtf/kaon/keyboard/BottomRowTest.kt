package io.github.namanwtf.kaon.keyboard

import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The bottom row as other keyboards have it: the emoji key where the mic key was, the globe only when there is a language to
 * switch to (its width going to the space bar), and the comma's long-press holding the settings. And every old row is still
 * what the defaults of [LayoutRepository.resolve] give.
 */
class BottomRowTest {
    private val repo = SwipeTestSupport.repo
    private val languages = repo.languageIds

    private fun bottom(l: KeyboardLayout) = l.rows[l.bottomRowIndex()]
    private fun describe(k: KeyDef) = listOf(k.type, k.label, k.text, k.popups, k.shiftedPopups, k.weight)
    private fun KeyboardLayout.count(type: KeyType) = keys.count { it.type == type }

    @Test
    fun theDefaultsStillGiveTheOldRows() {
        val old = repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, false)
        assertEquals(1, old.count(KeyType.LANGUAGE_SWITCH))
        assertEquals(0, old.count(KeyType.EMOJI))
        assertTrue(old.keys.filter { it.type == KeyType.COMMA }.all { k -> k.popups.none { PopupActions.isAction(it) } })
    }

    @Test
    fun theEmojiKeyTakesTheMicKeysPlaceAndWidth() {
        for (id in languages) {
            val mic = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false, voiceKey = true)
            val emoji = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false, emojiKey = true)
            if (mic.count(KeyType.MIC) == 0) continue
            assertEquals(1, emoji.count(KeyType.EMOJI), id)
            assertEquals(0, emoji.count(KeyType.MIC), id)
            val m = bottom(mic).keys
            val e = bottom(emoji).keys
            assertEquals(m.indexOfFirst { it.type == KeyType.MIC }, e.indexOfFirst { it.type == KeyType.EMOJI }, "$id: same place")
            assertEquals(m.map { it.weight }, e.map { it.weight }, "$id: same widths")
        }
    }

    @Test
    fun theEmojiKeyIsOnlyOnPlainTextLettersPages() {
        for (variant in listOf(FieldVariant.EMAIL, FieldVariant.URL, FieldVariant.PASSWORD)) {
            assertEquals(0, repo.resolve("en_qwerty", LayerKind.LETTERS, variant, false, emojiKey = true).count(KeyType.EMOJI), variant.name)
        }
        for (layer in listOf(LayerKind.SYMBOLS1, LayerKind.SYMBOLS2)) {
            assertEquals(0, repo.resolve("en_qwerty", layer, FieldVariant.TEXT, false, emojiKey = true).count(KeyType.EMOJI), layer.name)
        }
        assertEquals(1, repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.TEXT, true, emojiKey = true).count(KeyType.EMOJI), "with the number row")
    }

    @Test
    fun withOneLanguageTheGlobeGoesAndTheSpaceBarTakesItsWidthOnEveryPage() {
        for (id in languages) for (layer in listOf(LayerKind.LETTERS, LayerKind.SYMBOLS1, LayerKind.SYMBOLS2)) {
            for (variant in FieldVariant.entries) for (emojiKey in listOf(false, true)) {
                val with = repo.resolve(id, layer, variant, false, emojiKey = emojiKey)
                // a flick pad's keys stay in their columns: the key after the globe takes its place (JapaneseFlickTest)
                if (with.flick) continue
                val without = repo.resolve(id, layer, variant, false, emojiKey = emojiKey, languageKey = false)
                assertEquals(0, without.count(KeyType.LANGUAGE_SWITCH), "$id $layer $variant")
                assertEquals(with.rows.size, without.rows.size)
                for (r in with.rows.indices) {
                    val a = with.rows[r]
                    val b = without.rows[r]
                    assertEquals(a.totalWeight, b.totalWeight, 0.001f, "$id $layer $variant row $r keeps its width")
                    val globe = a.keys.firstOrNull { it.type == KeyType.LANGUAGE_SWITCH } ?: continue
                    val spaceA = a.keys.firstOrNull { it.type == KeyType.SPACE } ?: continue
                    val spaceB = b.keys.first { it.type == KeyType.SPACE }
                    assertEquals(spaceA.weight + globe.weight, spaceB.weight, 0.001f, "$id $layer $variant: the space bar takes the globe's width")
                    // everything else keeps its order and size
                    assertEquals(a.keys.filter { it.type != KeyType.LANGUAGE_SWITCH && it.type != KeyType.SPACE }.map { it.type to it.weight },
                        b.keys.filter { it.type != KeyType.SPACE }.map { it.type to it.weight })
                }
            }
        }
    }

    @Test
    fun urlAndEmailRowsKeepTheirSlashDotComAndAtAroundTheSpaceBar() {
        val url = repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.URL, false, languageKey = false)
        val labels = bottom(url).keys.map { it.label }
        assertTrue("/" in labels && ".com" in labels, "$labels")
        val space = bottom(url).keys.indexOfFirst { it.type == KeyType.SPACE }
        assertEquals("/", bottom(url).keys[space - 1].label)
        assertEquals(".com", bottom(url).keys[space + 1].label)
        val email = repo.resolve("en_qwerty", LayerKind.LETTERS, FieldVariant.EMAIL, false, languageKey = false)
        assertTrue(bottom(email).keys.any { it.label == "@" })
    }

    @Test
    fun theCommaOffersItselfFirstThenItsCharactersThenTheActions() {
        val actions = listOf(PopupActions.SETTINGS)
        for (id in languages) {
            val plain = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false)
            val with = repo.resolve(id, LayerKind.LETTERS, FieldVariant.TEXT, false, commaActions = actions)
            // a flick pad's comma keeps its directions first, the actions after them (JapaneseFlickTest)
            if (plain.flick) continue
            val a = plain.keys.filter { it.type == KeyType.COMMA }
            val b = with.keys.filter { it.type == KeyType.COMMA }
            assertEquals(a.size, b.size, id)
            for (i in a.indices) {
                assertEquals(listOf(a[i].text) + a[i].popups.filter { it != a[i].text } + actions, b[i].popups, "$id: the comma, its characters, then the gear")
                assertEquals(a[i].text, b[i].popups.first(), "$id: the comma is what a plain hold types")
                assertEquals(a[i].label, b[i].label)
            }
            // nothing else changes
            assertEquals(plain.keys.filter { it.type != KeyType.COMMA }.map(::describe), with.keys.filter { it.type != KeyType.COMMA }.map(::describe), id)
        }
    }

    @Test
    fun theCommaOfTheSymbolsPagesIsLeftAlone() {
        val actions = PopupActions.ALL
        for (layer in listOf(LayerKind.SYMBOLS1, LayerKind.SYMBOLS2)) {
            val l = repo.resolve("en_qwerty", layer, FieldVariant.TEXT, false, commaActions = actions)
            assertTrue(l.keys.none { k -> k.popups.any { PopupActions.isAction(it) } }, layer.name)
        }
    }

    @Test
    fun actionsAreNeverTextALayoutWouldType() {
        for (a in PopupActions.ALL) assertTrue(PopupActions.isAction(a))
        for (id in repo.languageIds + listOf("symbols1", "symbols2", "numeric", "phone")) {
            val l = repo.getOrNull(id) ?: continue
            for (k in l.keys) {
                assertFalse(PopupActions.isAction(k.label), "$id ${k.label}")
                assertTrue(k.popups.none { PopupActions.isAction(it) }, "$id ${k.label}")
            }
        }
        assertFalse(PopupActions.isAction(","))
        assertFalse(PopupActions.isAction("\uE0A1x"))
    }

    @Test
    fun theSameRequestGivesTheSameCachedPage() {
        val a = repo.resolve("de_qwertz", LayerKind.LETTERS, FieldVariant.TEXT, false, emojiKey = true, languageKey = false, commaActions = PopupActions.ALL)
        val b = repo.resolve("de_qwertz", LayerKind.LETTERS, FieldVariant.TEXT, false, emojiKey = true, languageKey = false, commaActions = PopupActions.ALL)
        assertSame(a, b)
    }

    @Test
    fun theSessionPassesTheBottomRowSettingsToEveryPage() {
        val session = KeyboardSession(repo)
        session.setLanguage("en_qwerty")
        session.emojiKey = true
        session.languageKey = false
        session.commaActions = listOf(PopupActions.SETTINGS)
        val letters = session.current()
        assertEquals(1, letters.count(KeyType.EMOJI))
        assertEquals(0, letters.count(KeyType.LANGUAGE_SWITCH))
        assertTrue(letters.keys.first { it.type == KeyType.COMMA }.popups.contains(PopupActions.SETTINGS))
        session.switchLayer(LayerKind.SYMBOLS1)
        assertEquals(0, session.current().count(KeyType.LANGUAGE_SWITCH), "no globe on the symbols page either")
        session.languageKey = true
        assertEquals(1, session.current().count(KeyType.LANGUAGE_SWITCH))
    }
}
