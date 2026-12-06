package io.github.namanwtf.kaon.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.Route
import io.github.namanwtf.kaon.ui.state.SettingEntry
import io.github.namanwtf.kaon.ui.state.SettingGroups
import io.github.namanwtf.kaon.ui.state.SettingsRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The registry is the one list behind settings search: it has to be complete, consistent and readable. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsRegistryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val entries = SettingsRegistry.entries

    @Test
    fun idsAreUniqueAndLookLikeScreenDotName() {
        val ids = entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "duplicate ids: ${ids.groupBy { it }.filterValues { it.size > 1 }.keys}")
        for (id in ids) assertTrue(Regex("[a-z]+\\.[a-z_]+").matches(id), "id '$id' is not screen.name")
    }

    @Test
    fun everyPreferenceKeyHasExactlyOneEntryAndEveryEntryKeyExists() {
        val keys = entries.mapNotNull { it.prefKey }
        assertEquals(keys.size, keys.toSet().size, "a preference key is on two entries")
        for (key in KaonPrefs.Keys.ALL) assertTrue(key in keys, "KaonPrefs key '$key' has no entry in SettingsRegistry (add one line, see its KDoc)")
        val known = KaonPrefs.Keys.ALL.toSet() + io.github.namanwtf.kaon.ui.state.UiPrefs.KEY_CHECK_UPDATES_ON_OPEN
        for (key in keys) assertTrue(key in known, "the registry names the key '$key', which no preference class defines")
    }

    @Test
    fun everyTextTheRegistryNamesExistsAndSaysSomething() {
        for (e in entries) {
            val res = listOfNotNull(e.title, e.summary, e.keywords, e.anchor)
            for (r in res) assertTrue(context.getString(r).isNotBlank(), "${e.id}: empty text ${context.resources.getResourceEntryName(r)}")
        }
    }

    @Test
    fun synonymListsAreCleanLowerCaseAndNotRepeatedWithinAnEntry() {
        for (e in entries) {
            val raw = e.keywords?.let { context.getString(it) } ?: continue
            val words = raw.split(',').map { it.trim() }
            for (w in words) {
                assertTrue(w.isNotEmpty(), "${e.id}: empty synonym in '$raw'")
                assertEquals(w.lowercase(), w, "${e.id}: synonym '$w' is not lower case")
            }
            assertEquals(words.size, words.toSet().size, "${e.id}: a synonym is repeated: $raw")
        }
    }

    @Test
    fun everyScreenHasAPageEntryAndNoPageOpensTwice() {
        val pages = entries.filter { it.kind == SettingEntry.Kind.PAGE }
        val routes = pages.map { it.route }
        assertEquals(routes.size, routes.toSet().size, "two page entries for one screen")
        for (r in Route.entries) {
            if (r == Route.HOME || r == Route.ONBOARDING || r == Route.SEARCH) continue
            assertTrue(r in routes, "screen $r has no page entry, so search cannot open it")
        }
    }

    @Test
    fun theTextToScrollToIsUniqueOnEachScreen() {
        // the jump finds the row by its text, so two rows of one screen with the same text would both be taken
        val seen = HashMap<String, String>()
        for (e in entries) {
            val res = e.anchorRes ?: continue
            val key = "${e.route}|${context.getString(res)}"
            val other = seen.put(key, e.id)
            assertTrue(other == null || other == e.id, "${e.id} and $other both scroll to '${context.getString(res)}' on ${e.route}")
        }
    }

    @Test
    fun revealedByRefersToASwitchOnTheSameScreen() {
        for (e in entries) {
            val r = e.revealedBy ?: continue
            val parent = assertNotNull(SettingsRegistry.byId(r.parentId), "${e.id}: unknown parent ${r.parentId}")
            assertEquals(e.route, parent.route, "${e.id}: the switch that reveals it is on another screen")
            assertEquals(parent.group, e.group, "${e.id}: it and its switch are in different groups")
        }
    }

    @Test
    fun groupsNamedByEntriesExist() {
        val declared = SettingGroups::class.java.declaredFields.filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(null) as String }.toSet()
        for (e in entries) e.group?.let { assertTrue(it in declared, "${e.id}: unknown group '$it'") }
    }

    @Test
    fun everyGestureSwitchSaysInPlainWordsWhatItDoes() {
        val gestures = entries.filter { it.route == Route.GESTURES && it.kind == SettingEntry.Kind.SETTING }
        assertTrue(gestures.size >= 8)
        for (e in gestures) {
            val summary = e.summary?.let { context.getString(it) }
            assertTrue(summary != null && summary.length >= 30 && summary.trim().endsWith("."), "${e.id}: the description under the gesture is missing or is not a sentence")
        }
    }

    @Test
    fun searchIsNotBuiltUntilItIsAskedFor() {
        // the registry is a lazy value: touching KaonPrefs or the keyboard classes never builds it. This pins that it is lazy.
        val field = SettingsRegistry::class.java.getDeclaredField("entries\$delegate")
        assertEquals(kotlin.Lazy::class.java, field.type)
    }
}
