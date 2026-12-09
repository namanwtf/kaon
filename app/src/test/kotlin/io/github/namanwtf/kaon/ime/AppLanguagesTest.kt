package io.github.namanwtf.kaon.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What "Remember the language for each app" keeps: a package name and a layout id per app, nothing else, at most 200. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLanguagesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw = context.getSharedPreferences(AppLanguages.FILE_NAME, Context.MODE_PRIVATE)
    private val store = AppLanguages(raw)

    @Before fun clean() { raw.edit().clear().commit() }

    @Test fun remembersAndForgets() {
        assertNull(store.languageFor("chat.app"))
        store.remember("chat.app", "hi_latn_qwerty")
        store.remember("mail.app", "de_qwertz")
        store.remember("chat.app", "en_qwerty")
        assertEquals("en_qwerty", store.languageFor("chat.app"))
        assertEquals(listOf("chat.app" to "en_qwerty", "mail.app" to "de_qwertz"), store.all(), "most recent first")
        // a second instance (the settings have their own) sees the same at once
        assertEquals("de_qwertz", AppLanguages.from(context).languageFor("mail.app"))
        store.forget("chat.app")
        assertEquals(1, store.count())
        store.clear()
        assertEquals(0, store.count())
        assertFalse(raw.contains("apps"), "nothing is left in the file")
    }

    @Test fun keepsOnlyThe200LastApps() {
        for (i in 0 until AppLanguages.MAX_APPS + 15) store.remember("app.n$i", "en_qwerty")
        assertEquals(AppLanguages.MAX_APPS, store.count())
        assertNull(store.languageFor("app.n0"), "the least recently switched are forgotten first")
        assertEquals("en_qwerty", store.languageFor("app.n${AppLanguages.MAX_APPS + 14}"))
    }

    @Test fun storesNothingButPackageNamesAndLayoutIds() {
        store.remember("chat.app", "not a layout\twith text")
        store.remember("hello world, my password", "en_qwerty")
        store.remember("chat.app\nother.app", "en_qwerty")
        assertEquals(0, store.count())
        // a damaged file is read without failing, its good lines kept
        raw.edit().putString("apps", "garbage\nchat.app\tde_qwertz\n\tx\nmail.app\tEN QWERTY").commit()
        assertEquals(listOf("chat.app" to "de_qwertz"), store.all())
    }

    @Test fun whereItApplies() {
        assertFalse(AppLanguages.applies(false, "chat.app", "kaon", incognito = false, password = false), "off")
        assertTrue(AppLanguages.applies(true, "chat.app", "kaon", incognito = false, password = false))
        assertFalse(AppLanguages.applies(true, null, "kaon", incognito = false, password = false), "no app")
        assertFalse(AppLanguages.applies(true, "kaon", "kaon", incognito = false, password = false), "Kaon's own settings")
        assertFalse(AppLanguages.applies(true, "chat.app", "kaon", incognito = true, password = false), "incognito")
        assertFalse(AppLanguages.applies(true, "chat.app", "kaon", incognito = false, password = true), "password")
    }

    @Test fun whatItSwitchesTo() {
        val usable = listOf("en_qwerty", "de_qwertz")
        assertEquals("de_qwertz", AppLanguages.pick("de_qwertz", "en_qwerty", usable))
        assertNull(AppLanguages.pick("de_qwertz", "de_qwertz", usable), "already showing")
        assertNull(AppLanguages.pick("fr_azerty", "en_qwerty", usable), "no longer in use")
        assertNull(AppLanguages.pick(null, "en_qwerty", usable))
    }

    @Test fun neverLeavesThePhone() {
        // left out of device-to-device transfers like the other learned data (cloud backup is off for the whole app)
        val rules = java.io.File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertEquals(2, Regex("""path="${AppLanguages.FILE_NAME}\.xml"""").findAll(rules).count())
    }
}
