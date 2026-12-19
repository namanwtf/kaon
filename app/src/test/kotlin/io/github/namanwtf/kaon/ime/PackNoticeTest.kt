package io.github.namanwtf.kaon.ime

import android.app.Application
import android.content.Context
import android.os.UserManager
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.BuildConfig
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.directboot.BeforeUnlock
import io.github.namanwtf.kaon.keyboard.KeyboardView
import io.github.namanwtf.kaon.keyboard.SuggestionStripView
import io.github.namanwtf.kaon.langpacks.LanguagePacks
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.SettingsActivity
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The keyboard's notice for a language whose pack is not on the phone (P1 of the slim APK: someone who typed Bengali in Latin
 * letters with 0.1.31 updates, and the layout writes plain Latin until the pack is downloaded). It says what is missing and
 * how big it is, offers Download (Settings, Languages, the pack's confirmation), shows once per layout per app version and
 * again only after [PackNotice.AGAIN_MS], says "not available yet" calmly while the release is not published, and never
 * shows for a layout of 0.1.30, in a password field, or before the first unlock.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PackNoticeTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var service: KaonInputMethodService
    private lateinit var root: ViewGroup
    private lateinit var strip: SuggestionStripView

    /** A [PackNotice.Store] in memory. */
    private class Memory : PackNotice.Store {
        val shown = HashMap<String, Pair<Int, Long>>()
        var notPublished: String? = null
        override fun shown(layout: String) = shown[layout]
        override fun setShown(layout: String, version: Int, at: Long) { shown[layout] = version to at }
        override fun unpublished() = notPublished
        override fun setUnpublished(release: String?) { notPublished = release }
    }

    @Before
    fun setUp() {
        app.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        AppStorage.prefs(app, PackNotice.FILE).edit().clear().commit()
        LanguagePacks.changed()
        SuggestionProviders.factory = { StubSuggestionProvider() }
        val p = KaonPrefs.from(app)
        p.enabledLayouts = listOf("en_qwerty", "bn_translit_qwerty")
        p.currentLayout = "bn_translit_qwerty"
    }

    @After
    fun tearDown() {
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(true)
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        SuggestionProviders.factory = { KaonPrediction.suggestionProvider(it) }
    }

    @Test
    fun dueOncePerLayoutAndVersionThenAgainOnlyMuchLater() {
        val m = Memory()
        val n = PackNotice(m, version = 40)
        assertTrue(n.due("bn_translit_qwerty", 1_000))
        n.shown("bn_translit_qwerty", 1_000)
        assertFalse(n.due("bn_translit_qwerty", 2_000), "not twice")
        assertFalse(n.due("bn_translit_qwerty", 1_000 + PackNotice.AGAIN_MS - 1))
        assertTrue(n.due("bn_translit_qwerty", 1_000 + PackNotice.AGAIN_MS), "the layout still used without its pack, a month on")
        assertTrue(n.due("hi_translit_qwerty", 2_000), "per layout")
        assertTrue(PackNotice(m, version = 41).due("bn_translit_qwerty", 2_000), "once more after an update of the app")
        assertTrue(n.due("bn_translit_qwerty", 500), "a clock set back does not silence it for good")
    }

    @Test
    fun onlyTheLayoutsAddedAfter0130CanNeedAPack() {
        assertTrue(PackNotice.mayNeedPack("bn_translit_qwerty"))
        assertFalse(PackNotice.mayNeedPack("en_qwerty"))
        assertFalse(PackNotice.mayNeedPack("hi_translit_qwerty"), "Hindi's data is in the APK")
    }

    @Test
    fun theWordsSayWhatIsMissingHowBigOrThatItIsNotAvailableYet() {
        val m = Memory()
        val n = PackNotice(m, 1)
        val catalog = LanguagePacks.catalog(app)
        val bn = catalog.packOf("bn_translit_qwerty")!!
        val text = n.text(app, "bn_translit_qwerty", bn, catalog.release)
        val name = io.github.namanwtf.kaon.ui.screens.packName("bn")
        assertEquals("$name needs a ${io.github.namanwtf.kaon.ui.screens.mbText(bn.downloadBytes)} download to write in its script", text)
        assertTrue(n.text(app, "bn_inscript", bn, catalog.release).endsWith(" download for its suggestions"))
        // a pack partly on the phone (downloaded from an older release): the size of what is missing only
        val missing = bn.files.filter { it.kind == io.github.namanwtf.kaon.langpacks.PackFileKind.NEXT_WORDS }.sumOf { it.bytes }
        assertEquals(
            "$name needs a ${io.github.namanwtf.kaon.ui.screens.mbText(missing)} download to write in its script",
            n.text(app, "bn_translit_qwerty", bn, catalog.release, missingBytes = missing),
        )
        n.markUnpublished(catalog.release, now = 1_000)
        assertEquals("$name's download is not available yet: it types without it for now", n.text(app, "bn_translit_qwerty", bn, catalog.release, now = 2_000))
        assertFalse(n.unpublished("language-packs-99", now = 2_000), "a newer release is asked again")
        n.markUnpublished(null)
        assertFalse(n.unpublished(catalog.release, now = 2_000))
    }

    @Test
    fun notAvailableYetGoesStaleAfterAWeekOrAnUpdateOfTheApp() {
        val m = Memory()
        val n = PackNotice(m, version = 40)
        n.markUnpublished("language-packs-1", now = 1_000)
        assertTrue(n.unpublished("language-packs-1", now = 1_000))
        assertTrue(n.unpublished("language-packs-1", now = 1_000 + PackNotice.UNPUBLISHED_MS - 1))
        assertFalse(n.unpublished("language-packs-1", now = 1_000 + PackNotice.UNPUBLISHED_MS), "a week on, Download is offered again")
        assertFalse(n.unpublished("language-packs-1", now = 500), "a clock set back does not keep it for good")
        assertFalse(PackNotice(m, version = 41).unpublished("language-packs-1", now = 2_000), "an update of the app offers Download again")
        // what an older version stored (the release alone) is not trusted either
        m.notPublished = "language-packs-1"
        assertFalse(n.unpublished("language-packs-1", now = 2_000))
        m.notPublished = "language-packs-1:40:junk"
        assertFalse(n.unpublished("language-packs-1", now = 2_000))
    }

    @Test
    fun aStaleNotAvailableYetOffersDownloadAgain() {
        PackNotice.from(app, BuildConfig.VERSION_CODE).markUnpublished(LanguagePacks.catalog(app).release, now = System.currentTimeMillis() - PackNotice.UNPUBLISHED_MS - 1)
        startService()
        field()
        val v = assertNotNull(strip.voice)
        assertEquals("Download", v.actionLabel, v.text)
    }

    @Test
    fun theStripSaysItOnceWithDownloadWhichOpensTheLanguagesConfirmation() {
        startService()
        field()
        val v = assertNotNull(strip.voice, "shown at the field's start")
        assertTrue(v.text.endsWith(" MB download to write in its script"), v.text)
        assertEquals("Download", v.actionLabel)
        strip.onVoiceAction!!.invoke()
        assertNull(strip.voice, "the tap takes it away")
        val started = assertNotNull(shadowOf(app).nextStartedActivity)
        assertEquals("bn_translit_qwerty", started.getStringExtra(SettingsActivity.EXTRA_PACK_FOR_LAYOUT))
        // the next field, and a new keyboard: not again
        field(fieldId = 2)
        assertNull(strip.voice)
        startService()
        field(fieldId = 3)
        assertNull(strip.voice)
        // after an update of the app it comes once more
        AppStorage.prefs(app, PackNotice.FILE).edit().putString("shown.bn_translit_qwerty", "${BuildConfig.VERSION_CODE - 1}:1").commit()
        field(fieldId = 4)
        assertNotNull(strip.voice)
    }

    @Test
    fun beforeTheReleaseIsPublishedItSaysSoCalmlyWithoutAButton() {
        PackNotice.from(app, BuildConfig.VERSION_CODE).markUnpublished(LanguagePacks.catalog(app).release)
        startService()
        field()
        val v = assertNotNull(strip.voice)
        assertTrue(v.text.contains("not available yet"), v.text)
        assertNull(v.actionLabel, "no Download that could not work")
    }

    @Test
    fun neverForALayoutOf0130NorInAPasswordField() {
        startService()
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertNull(strip.voice, "not in a password field")
        assertTrue(AppStorage.prefs(app, PackNotice.FILE).all.isEmpty(), "and not counted as shown")
        service.onFinishInputView(true)
        KaonPrefs.from(app).currentLayout = "en_qwerty"
        startService()
        field()
        assertNull(strip.voice)
        assertTrue(AppStorage.prefs(app, PackNotice.FILE).all.isEmpty())
    }

    @Test
    fun aRestartIntoAPasswordFieldTakesTheNoticeAway() {
        startService()
        field()
        assertNotNull(strip.voice)
        // the same box turned into a password box (a password manager's fill), restarted in place
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, restarting = true)
        assertNull(strip.voice, "never over a password field")
    }

    @Test
    fun aRestartOfAnotherFieldTakesTheNoticeAwayAndOneOfTheSameFieldKeepsIt() {
        startService()
        field()
        assertNotNull(strip.voice)
        field(restarting = true)
        assertNotNull(strip.voice, "the same field restarted (its text set by the app): the notice stays")
        field(fieldId = 2, restarting = true)
        assertNull(strip.voice, "where it could not have come")
    }

    @Test
    fun aRestartIntoANumberFieldTakesTheNoticeAway() {
        startService()
        field()
        assertNotNull(strip.voice)
        field(InputType.TYPE_CLASS_NUMBER, restarting = true)
        assertNull(strip.voice)
    }

    @Test
    fun neverBeforeTheFirstUnlock() {
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(false)
        AppStorage.resetForTests()
        BeforeUnlock.resetForTests()
        startService()
        field()
        assertTrue(service.beforeUnlock)
        assertEquals("bn_translit_qwerty", findView(root, KeyboardView::class.java).currentLayout!!.id, "the layout that would need its pack")
        assertNull(strip.voice, "nothing to download from before the unlock")
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(true)
        AppStorage.resetForTests()
        assertTrue(AppStorage.prefs(app, PackNotice.FILE).all.isEmpty(), "and not counted as shown")
    }

    private fun startService() {
        service = Robolectric.buildService(KaonInputMethodService::class.java).create().get()
        root = service.onCreateInputView() as ViewGroup
        strip = findView(root, SuggestionStripView::class.java)
    }

    private fun field(inputType: Int = InputType.TYPE_CLASS_TEXT, fieldId: Int = 1, restarting: Boolean = false) {
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.fieldId = fieldId
        }
        val ic = BaseInputConnection(root, false)
        var c: Class<*>? = service.javaClass
        set@ while (c != null) {
            for (f in c.declaredFields) {
                if (f.name == "mInputConnection" && InputConnection::class.java.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    f.set(service, ic)
                    break@set
                }
            }
            c = c.superclass
        }
        service.onStartInput(info, restarting)
        service.onStartInputView(info, restarting)
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun <T : View> findView(group: ViewGroup, type: Class<T>): T {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (type.isInstance(c)) return type.cast(c)!!
        }
        error("no ${type.simpleName}")
    }
}
