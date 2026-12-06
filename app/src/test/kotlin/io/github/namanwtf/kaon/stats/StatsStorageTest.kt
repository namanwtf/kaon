package io.github.namanwtf.kaon.stats

import android.content.Context
import android.text.InputType
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ime.AutoShift
import io.github.namanwtf.kaon.ime.Candidate
import io.github.namanwtf.kaon.ime.FakeTextEditor
import io.github.namanwtf.kaon.ime.InputLogic
import io.github.namanwtf.kaon.ime.InputProfile
import io.github.namanwtf.kaon.ime.SuggestionProvider
import io.github.namanwtf.kaon.ime.SuggestionRequest
import io.github.namanwtf.kaon.settings.KaonPrefs
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What is on the disk: a handful of numbers in their own private file, and nothing that could be read as text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StatsStorageTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(PrefsStatsStore.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun prefs() = context.getSharedPreferences(PrefsStatsStore.FILE_NAME, Context.MODE_PRIVATE)

    @Test
    fun theTotalsRoundTripThroughThePreferencesFile() {
        val store = PrefsStatsStore(prefs())
        val stats = TypingStats(store)
        stats.wordTapped("one", true)
        stats.wordSwiped("hello")
        stats.wordChosen("because", 2, false)
        stats.flush()
        val again = TypingStats(PrefsStatsStore(prefs()))
        assertEquals(stats.snapshot(), again.snapshot())
        assertEquals(3, again.snapshot().wordsTyped)
    }

    @Test
    fun theSwitchRoundTripsAndIsOnByDefault() {
        assertTrue(PrefsStatsStore(prefs()).readEnabled())
        TypingStats(PrefsStatsStore(prefs())).enabled = false
        assertFalse(TypingStats(PrefsStatsStore(prefs())).enabled)
    }

    @Test
    fun theFileHoldsOnlyOneNumberPerCounterAndTheSwitch() {
        val stats = TypingStats(PrefsStatsStore(prefs()))
        stats.record(Counter.EMOJI_PICKED)
        stats.wordSwiped("hello")
        stats.flush()
        val all = prefs().all
        assertEquals(Counter.entries.map { "n_" + it.key }.toSet(), all.keys - "enabled", "the switch is only written once it was changed")
        for ((k, v) in all) assertTrue(v is Long || v is Boolean, "$k is a ${v?.javaClass}")
    }

    @Test
    fun noTypedTextReachesTheFileWhateverIsTyped() {
        val secret = listOf("xylophone", "kaonsecret", "pa55w0rdish")
        val stats = TypingStats(PrefsStatsStore(prefs()))
        val logic = InputLogic(object : SuggestionProvider {
            override fun suggest(request: SuggestionRequest): List<Candidate> = emptyList()
        }, object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) {}
            override fun onAutoShift(shift: AutoShift) {}
        }).also { it.stats = stats }
        logic.startInput(FakeTextEditor(), InputProfile.from(InputType.TYPE_CLASS_TEXT, 0, null, 0))
        for (w in secret) {
            for (ch in w) logic.onText(ch.toString())
            logic.onSpace()
        }
        logic.onSwipeWords(listOf("xylophone"))
        stats.flush()
        val dump = prefs().all.entries.joinToString("\n") { "${it.key}=${it.value}" }
        for (w in secret) assertFalse(dump.contains(w), "the word $w is in the stats file")
        assertEquals(4, stats.snapshot().wordsTyped)
    }

    @Test
    fun theStatsHaveTheirOwnFileSoResettingTheSettingsLeavesThemAlone() {
        assertNotEquals(KaonPrefs.FILE_NAME, PrefsStatsStore.FILE_NAME)
        val stats = TypingStats(PrefsStatsStore(prefs()))
        stats.wordSwiped("hello")
        stats.enabled = false
        stats.flush()
        KaonPrefs.from(context).resetAll()
        val after = TypingStats(PrefsStatsStore(prefs()))
        assertEquals(1, after.snapshot().wordsTyped)
        assertFalse(after.enabled)
    }

    @Test
    fun theSettingsAndTheKeyboardShareOneInstance() {
        assertSame(TypingStats.get(context), TypingStats.get(context))
    }

    @Test
    fun thePrivacyOfTheClassItselfNothingButNumbersAreHeld() {
        val allowed = setOf(
            LongArray::class.java, Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
            StatsStore::class.java, kotlin.jvm.functions.Function0::class.java,
        )
        for (f in TypingStats::class.java.declaredFields) {
            if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
            assertTrue(f.type in allowed, "TypingStats.${f.name} is a ${f.type.simpleName}: only numbers may be held")
        }
    }

    @Test
    fun theStatsCodeHasNoBackgroundWorkNoTimersAndNoClipboard() {
        // network classes are held out of every module but the updater by the updater's own NetworkIsolationTest
        val forbidden = Regex(
            "WorkManager|JobScheduler|AlarmManager|BroadcastReceiver|Handler|Executor|Thread\\(|Timer|WakeLock|" +
                "ClipboardManager|Service\\b|ContentResolver|Intent\\b",
        )
        val root = File("src/main/kotlin/io/github/namanwtf/kaon/stats")
        val files = root.listFiles { f -> f.name.endsWith(".kt") }.orEmpty()
        assertTrue(files.size >= 4, "found ${files.size} files in $root")
        for (f in files) {
            // comments say what the code does not do: only the code is checked
            val code = f.readText().replace(Regex("(?s)/\\*.*?\\*/"), "").lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
            assertEquals(null, forbidden.find(code)?.value, "${f.name} uses something a counter must not")
        }
    }
}
