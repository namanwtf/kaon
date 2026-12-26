package io.github.namanwtf.kaon.ime.cjk

import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.gesture.GestureRig
import io.github.namanwtf.kaon.ime.AddedLayouts
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.ime.swipe.SwipeTestSupport
import io.github.namanwtf.kaon.keyboard.FieldVariant
import io.github.namanwtf.kaon.keyboard.KeyType
import io.github.namanwtf.kaon.keyboard.LayoutTransforms
import io.github.namanwtf.kaon.keyboard.PopupActions
import io.github.namanwtf.kaon.keyboard.LayoutParser
import io.github.namanwtf.kaon.keyboard.custom.CustomLayoutCompiler
import io.github.namanwtf.kaon.keyboard.custom.LayoutDraft
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Japanese on the 12 kana keys (docs/CJK.md, "Japanese"): a tap types the key's kana, a flick the kana on that side, the ゛
 * key changes the last kana, and the kana convert like the romaji layout's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JapaneseFlickTest {
    private val repo = SwipeTestSupport.repo
    private val layout = repo.get(Cjk.JAPANESE_12KEY)

    @Test
    fun theLayoutIsTwelveFlickKeysWithTheGojuonOnThem() {
        assertTrue(layout.flick)
        assertEquals("ja-JP", layout.locale)
        val a = layout.keys.single { it.text == "あ" }
        assertEquals(listOf("い", "う", "え", "お"), a.popups)
        assertTrue(layout.flicks(a))
        assertFalse(layout.flicks(layout.keys.single { it.type == KeyType.SPACE }))
        // every kana of the gojūon is on a key, once
        val kana = layout.keys.filter { layout.flicks(it) }.flatMap { listOf(it.text) + it.popups.take(4) }
        for (c in "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをん") assertTrue(c.toString() in kana, "$c")
        // a flick layout says so, and only it: every other layout types as before
        for (id in repo.languageIds) assertEquals(id == Cjk.JAPANESE_12KEY, repo.get(id).flick, id)
        assertTrue(AddedLayouts.isAdded(Cjk.JAPANESE_12KEY))
        assertEquals(AutoShift.NONE, AddedLayouts.autoShift(Cjk.JAPANESE_12KEY, AutoShift.ONCE))
        assertEquals("ja", Cjk.conversionLanguage(Cjk.JAPANESE_12KEY))
        assertEquals("ja", Cjk.learnedLanguage(Cjk.JAPANESE_12KEY))
        assertTrue(Cjk.isKanaKeys(Cjk.JAPANESE_12KEY) && !Cjk.isKanaKeys(Cjk.JAPANESE))
    }

    @Test
    fun aLayoutOfTheUsersOwnMadeFromItFlicksToo() {
        val text = File("src/main/assets/layouts/ja_12key.layout").readText()
        val draft = LayoutDraft.copyOf(Cjk.JAPANESE_12KEY, text, "mine")
        val mine = CustomLayoutCompiler.parse("ja_12key~1", draft, layout)
        assertTrue(mine != null && mine.flick, "$mine")
        assertFalse(LayoutParser.parse("x", "name: x\nlocale: ja\n---\na {space}").flick)
    }

    @Test
    fun theMarksKeyGoesRoundTheFormsOfAKana() {
        val v = Romaji.VOICED
        assertEquals('が', Romaji.marked('か', v))
        assertEquals('か', Romaji.marked('が', v))
        assertEquals('っ', Romaji.marked('つ', v))
        assertEquals('づ', Romaji.marked('っ', v))
        assertEquals('つ', Romaji.marked('づ', v))
        assertEquals('ば', Romaji.marked('は', v))
        assertEquals('ぱ', Romaji.marked('ば', v))
        assertEquals('は', Romaji.marked('ぱ', v))
        assertEquals('ゃ', Romaji.marked('や', v))
        assertEquals('ぱ', Romaji.marked('は', Romaji.SEMI_VOICED))
        assertEquals('ぱ', Romaji.marked('ば', Romaji.SEMI_VOICED))
        assertEquals('は', Romaji.marked('ぱ', Romaji.SEMI_VOICED))
        assertEquals('っ', Romaji.marked('つ', Romaji.SMALL))
        assertEquals('つ', Romaji.marked('っ', Romaji.SMALL))
        assertEquals('ょ', Romaji.marked('よ', Romaji.SMALL))
        assertNull(Romaji.marked('か', Romaji.SMALL))
        assertNull(Romaji.marked('か', Romaji.SEMI_VOICED))
        assertNull(Romaji.marked('ん', v))
        assertNull(Romaji.marked('a', v))
    }

    // ---- the keys ----

    @Test
    fun aTapTypesTheKeyAndAFlickTheKanaOnThatSide() {
        val rig = GestureRig(languageId = Cjk.JAPANESE_12KEY)
        val ka = rig.layout.keys.indexOfFirst { it.text == "か" }
        rig.tap(ka)
        rig.dragFrom(ka, -0.6f, 0f, 60)
        rig.dragFrom(ka, 0f, -0.6f, 60)
        rig.dragFrom(ka, 0.6f, 0f, 60)
        rig.dragFrom(ka, 0f, 0.6f, 60)
        // a movement shorter than a flick is a tap
        rig.dragFrom(ka, 0.1f, 0.05f, 60)
        assertEquals(listOf("か", "き", "く", "け", "こ", "か"), rig.events.texts)
        // no swipe-typing stroke and no gesture start on a flick key
        assertEquals(0, rig.events.strokeStarts)
        assertEquals(emptyList(), rig.events.gestures())
        // a flick to a side the key has nothing on is a tap too (わ has を ん ー, nothing down)
        val wa = rig.layout.keys.indexOfFirst { it.text == "わ" }
        rig.dragFrom(wa, 0f, 0.6f, 60)
        rig.dragFrom(wa, 0.6f, 0f, 60)
        assertEquals(listOf("わ", "ー"), rig.events.texts.takeLast(2))
    }

    @Test
    fun theKeysAddedToTheBottomRowKeepTheColumns() {
        for (row in layout.rows) assertEquals(5f, row.totalWeight, "$row")
        val emoji = LayoutTransforms.withEmojiKey(layout, FieldVariant.TEXT)
        val bottom = emoji.rows.last().keys
        assertEquals(
            listOf(KeyType.LANGUAGE_SWITCH, KeyType.TEXT, KeyType.LETTER, KeyType.EMOJI, KeyType.SPACE), bottom.map { it.type },
        )
        assertEquals(5f, emoji.rows.last().totalWeight)
        // one language: the key after the globe takes its place, わ stays under や
        val one = LayoutTransforms.withoutLanguageKey(emoji)
        assertEquals(listOf(2f, 1f, 1f, 1f), one.rows.last().keys.map { it.weight })
        // the comma's actions come after its directions, and a flick never takes one
        val actions = LayoutTransforms.withCommaActions(layout, listOf(PopupActions.SETTINGS))
        val comma = actions.keys.single { it.type == KeyType.COMMA }
        assertEquals(listOf("・", PopupActions.SETTINGS), comma.popups)
        val rig = GestureRig(languageId = Cjk.JAPANESE_12KEY)
        rig.showLayout(actions)
        val c = rig.layout.keys.indexOfFirst { it.type == KeyType.COMMA }
        rig.dragFrom(c, -0.6f, 0f, 60)
        rig.dragFrom(c, 0f, -0.6f, 60)
        assertEquals(listOf("・", "、"), rig.events.texts)
        // the other layouts as before: the emoji key right after the globe, the globe's width to the space bar
        val en = repo.get("en_qwerty")
        val enBottom = LayoutTransforms.withEmojiKey(en, FieldVariant.TEXT).rows.last().keys.map { it.type }
        assertEquals(enBottom.indexOf(KeyType.LANGUAGE_SWITCH) + 1, enBottom.indexOf(KeyType.EMOJI))
    }

    @Test
    fun theFlickKeysAreDrawnWithTheirKanaAround() {
        val rig = GestureRig(languageId = Cjk.JAPANESE_12KEY)
        val bitmap = Bitmap.createBitmap(rig.view.width, rig.view.height, Bitmap.Config.ARGB_8888)
        rig.view.draw(Canvas(bitmap))
        bitmap.recycle()
    }

    // ---- typing ----

    private class Now : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()
        override fun shutdown() {}
        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private val noWords = object : SuggestionProvider {
        override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
    }
    private val file = File("src/main/assets/dicts/ja.kconv")
    private val provider = CjkSuggestionProvider(noWords, conversions = { if (it == "ja") file else null }, executorFactory = { Now() })

    @AfterTest
    fun tearDown() = provider.release()

    private var strip: List<Candidate> = emptyList()
    private val logic = InputLogic(provider, object : InputLogic.Listener {
        override fun onSuggestions(candidates: List<Candidate>) {
            strip = candidates
        }
        override fun onAutoShift(shift: AutoShift) {}
    }) { 10_000L }
    private var ed = FakeTextEditor()

    private fun start(inputType: Int = InputType.TYPE_CLASS_TEXT) {
        ed = FakeTextEditor()
        logic.languageId = Cjk.JAPANESE_12KEY
        provider.onInputStarted(Cjk.JAPANESE_12KEY, false)
        logic.startInput(ed, InputProfile.from(inputType, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
    }

    private fun type(keys: String) {
        for (c in keys) if (c == ' ') logic.onSpace() else logic.onText(c.toString())
    }

    @Test
    fun kanaTypedOnTheKeysConvertLikeRomaji() {
        start()
        type("かんし")
        type(Romaji.VOICED)
        assertEquals("[かんじ|]", ed.dump())
        assertTrue(strip.any { it.text == "漢字" }, "$strip")
        type(" ")
        assertEquals(1, ed.dump().count { it == '|' })
        assertFalse('[' in ed.dump(), ed.dump())
        // つ, small: っ (the small tsu of きって)
        type("きつ")
        type(Romaji.SMALL)
        type("て")
        assertTrue(ed.dump().endsWith("[きって|]"), ed.dump())
        // は, a flick to ゜: ぱ
        type("は")
        type(Romaji.SEMI_VOICED)
        assertTrue(ed.dump().endsWith("[きってぱ|]"), ed.dump())
    }

    @Test
    fun theMarksKeyChangesTheKanaBeforeTheCursorWhereNothingIsConverted() {
        // a field without suggestions: the kana are typed as they are, and the marks key changes the one before the cursor
        start(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        type("か")
        type(Romaji.VOICED)
        assertEquals("が|", ed.dump())
        type("ん")
        type(Romaji.VOICED)
        assertEquals("がん|", ed.dump(), "a kana without marks stays")
        // never anything typed for the key itself
        ed = FakeTextEditor()
        logic.startInput(ed, InputProfile.from(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0))
        type(Romaji.VOICED + Romaji.SMALL)
        assertEquals("|", ed.dump())
    }
}
