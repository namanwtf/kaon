package io.github.namanwtf.kaon.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LayoutTransformsTest {
    private val base = LayoutParser.parse(
        "base",
        """
        name: Base
        locale: en-US
        ---
        q[1] w[2é] e[3]
        a s d
        {shift} z {delete}
        {layer:symbols} {lang} {comma} {space} {period} {enter}
        """.trimIndent(),
    )

    @Test
    fun numberRowIsPrependedAndDigitPopupsAreDropped() {
        val l = LayoutTransforms.withNumberRow(base)
        assertEquals(5, l.rows.size)
        assertEquals("1234567890", l.rows[0].keys.joinToString("") { it.text })
        assertEquals(base.keys.size + 10, l.keys.size)
        val q = l.keys.first { it.text == "q" }
        assertTrue(q.popups.isEmpty())
        assertNull(q.hint)
        val w = l.keys.first { it.text == "w" }
        assertEquals(listOf("é"), w.popups)
        assertEquals(listOf("É"), w.shiftedPopups)
    }

    @Test
    fun numberRowIsNotAddedTwice() {
        val once = LayoutTransforms.withNumberRow(base)
        assertSame(once, LayoutTransforms.withNumberRow(once))
    }

    @Test
    fun numberRowUsesTheLayoutsOwnDigits() {
        val l = LayoutParser.parse("x", "name: X\nlocale: ar\ndigits: ١٢٣٤٥٦٧٨٩٠\n---\na b\n")
        assertEquals("١٢٣٤٥٦٧٨٩٠", LayoutTransforms.withNumberRow(l).rows[0].keys.joinToString("") { it.text })
    }

    @Test
    fun sharedPagesGetNoNumberRow() {
        val symbols = LayoutParser.parse("s", "name: S\nkind: symbols1\n---\n1 2 3\n")
        assertSame(symbols, LayoutTransforms.withNumberRow(symbols))
    }

    @Test
    fun emailFieldsGetAnAtSignNextToTheSpaceBar() {
        val l = LayoutTransforms.forVariant(base, FieldVariant.EMAIL)
        val bottom = l.rows.last().keys
        val space = bottom.indexOfFirst { it.type == KeyType.SPACE }
        assertEquals("@", bottom[space - 1].text)
        assertTrue(bottom[space].weight < 4f)
        assertEquals(base.rows.last().keys.size + 1, bottom.size)
    }

    @Test
    fun urlFieldsGetSlashAndDotCom() {
        val l = LayoutTransforms.forVariant(base, FieldVariant.URL)
        val bottom = l.rows.last().keys
        val space = bottom.indexOfFirst { it.type == KeyType.SPACE }
        assertEquals("/", bottom[space - 1].text)
        assertEquals(".com", bottom[space + 1].text)
        assertTrue(bottom[space + 1].popups.contains(".org"))
    }

    @Test
    fun passwordFieldsShowTheNumberRow() {
        val l = LayoutTransforms.forVariant(base, FieldVariant.PASSWORD)
        assertEquals(5, l.rows.size)
    }

    @Test
    fun plainTextIsUnchanged() {
        assertSame(base, LayoutTransforms.forVariant(base, FieldVariant.TEXT))
    }

    @Test
    fun spaceBarNeverShrinksBelowALowerBound() {
        val tiny = LayoutParser.parse("t", "name: T\nlocale: en\n---\na\n{layer:symbols} {space}*2 {enter}\n")
        val l = LayoutTransforms.forVariant(tiny, FieldVariant.URL)
        assertEquals(1.5f, l.rows.last().keys.first { it.type == KeyType.SPACE }.weight)
    }
}

class KeyboardSessionTest {
    private val files = mapOf(
        "en_qwerty" to "name: English\nlocale: en-US\nlettersLabel: ABC\n---\nq w e\n{layer:symbols} {space}\n",
        "de_qwertz" to "name: Deutsch\nlocale: de-DE\n---\nq w e\n{layer:symbols} {space}\n",
        "ru" to "name: Русский\nlocale: ru-RU\nlettersLabel: АБВ\n---\nй ц\n{layer:symbols} {space}\n",
        "symbols1" to "name: S1\nkind: symbols1\n---\n1 2\n{layer:letters} {space}\n",
        "symbols2" to "name: S2\nkind: symbols2\n---\n~ |\n{layer:letters} {space}\n",
        "numeric" to "name: N\nkind: numeric\n---\n1 2 3\n",
        "phone" to "name: P\nkind: phone\n---\n1 2 3\n",
    )
    private val repo = LayoutRepository(object : LayoutSource {
        override fun ids() = files.keys.toList()
        override fun read(id: String) = files[id]
    })
    private val session = KeyboardSession(repo)

    @Test
    fun aRestartingFieldKeepsThePageTheUserWasOn() {
        session.startField(LayerKind.LETTERS, FieldVariant.TEXT)
        session.switchLayer(LayerKind.SYMBOLS1)
        session.startField(LayerKind.LETTERS, FieldVariant.TEXT, keepPage = true)
        assertEquals(LayerKind.SYMBOLS1, session.layer)
        session.startField(LayerKind.LETTERS, FieldVariant.TEXT) // a new field goes home
        assertEquals(LayerKind.LETTERS, session.layer)
    }

    @Test
    fun aRestartThatChangesTheKindOfFieldGoesHome() {
        session.startField(LayerKind.LETTERS, FieldVariant.TEXT)
        session.switchLayer(LayerKind.SYMBOLS1)
        session.startField(LayerKind.LETTERS, FieldVariant.EMAIL, keepPage = true)
        assertEquals(LayerKind.LETTERS, session.layer)
    }

    @Test
    fun startsOnEnglishLetters() {
        assertEquals("en_qwerty", session.current().id)
    }

    @Test
    fun switchingLayersShowsTheSharedPagesAndBack() {
        session.switchLayer(LayerKind.SYMBOLS1)
        assertEquals(LayerKind.SYMBOLS1, session.current().kind)
        session.switchLayer(LayerKind.SYMBOLS2)
        assertEquals(LayerKind.SYMBOLS2, session.current().kind)
        session.switchLayer(LayerKind.LETTERS)
        assertEquals("en_qwerty", session.current().id)
    }

    @Test
    fun aNewFieldReturnsToTheLettersPage() {
        session.switchLayer(LayerKind.SYMBOLS1)
        session.startField(LayerKind.LETTERS, FieldVariant.TEXT)
        assertEquals(LayerKind.LETTERS, session.current().kind)
    }

    @Test
    fun numberAndPhoneFieldsShowTheirPadAndIgnoreLayerSwitches() {
        session.startField(LayerKind.NUMERIC, FieldVariant.TEXT)
        assertEquals(LayerKind.NUMERIC, session.current().kind)
        session.switchLayer(LayerKind.SYMBOLS1)
        assertEquals(LayerKind.NUMERIC, session.current().kind)
        session.startField(LayerKind.PHONE, FieldVariant.TEXT)
        assertEquals(LayerKind.PHONE, session.current().kind)
    }

    @Test
    fun numberRowAndVariantApplyToTheLettersPage() {
        session.numberRow = true
        assertEquals(3, session.current().rows.size)
        session.startField(LayerKind.LETTERS, FieldVariant.EMAIL)
        assertTrue(session.current().keys.any { it.text == "@" })
    }

    @Test
    fun unknownLanguagesFallBackToEnglish() {
        session.setLanguage("klingon")
        assertEquals("en_qwerty", session.languageId)
        session.setLanguage("ru")
        assertEquals("ru", session.current().id)
        assertEquals("Русский", session.language().name)
    }

    @Test
    fun theGlobeCyclesThroughTheEnabledLanguagesAndWraps() {
        val enabled = listOf("en_qwerty", "de_qwertz", "ru")
        assertEquals("de_qwertz", session.nextLanguage(enabled))
        session.setLanguage("de_qwertz")
        assertEquals("ru", session.nextLanguage(enabled))
        session.setLanguage("ru")
        assertEquals("en_qwerty", session.nextLanguage(enabled))
    }

    @Test
    fun withOnlyOneLanguageTheGlobeHasNowhereToGo() {
        assertNull(session.nextLanguage(listOf("en_qwerty")))
        assertNull(session.nextLanguage(emptyList()))
        assertNull(session.nextLanguage(listOf("en_qwerty", "missing")))
    }

    @Test
    fun unknownEnabledLanguagesAreSkipped() {
        assertEquals("ru", session.nextLanguage(listOf("en_qwerty", "missing", "ru")))
    }

    @Test
    fun resolvedPagesAreCached() {
        assertSame(session.current(), session.current())
    }
}
