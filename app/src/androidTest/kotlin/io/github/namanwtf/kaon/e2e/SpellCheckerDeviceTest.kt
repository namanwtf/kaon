package io.github.namanwtf.kaon.e2e

import android.content.ComponentName
import android.util.Log
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SpellCheckerSession.SpellCheckerSessionParams
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.spell.KaonSpellCheckerService
import io.github.namanwtf.kaon.spell.SpellCheckGate
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Kaon as Android's spell checker on a real system: selected in the secure settings as the Settings app does, Android binds
 * the service and an app's session gets Kaon's answers through `TextServicesManager`: a typo marked with suggestions and its
 * place in the sentence, known words and a link left alone. The first (cold) and later (warm) answers are timed and written to
 * the log (tag KaonSpellCheck, printed by the E2E job). The device's spell checker settings are put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 31) // SpellCheckerSessionParams and newSpellCheckerSession(params, ...) are Android 12+
class SpellCheckerDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private fun secure(name: String): String? =
        device.executeShellCommand("settings get secure $name").trim().takeIf { it.isNotEmpty() && it != "null" }

    private fun putSecure(name: String, value: String?) {
        if (value == null) device.executeShellCommand("settings delete secure $name") else device.executeShellCommand("settings put secure $name $value")
    }

    @Test
    fun androidAsksKaonAndGetsUnderlinesAndSuggestions() {
        val component = ComponentName(context, KaonSpellCheckerService::class.java).flattenToShortString()
        val before = listOf("selected_spell_checker", "selected_spell_checker_subtype", "spell_checker_enabled").associateWith { secure(it) }
        val prefs = KaonPrefs.from(context)
        val layoutsBefore = prefs.enabledLayouts
        val executor = Executors.newSingleThreadExecutor()
        var session: SpellCheckerSession? = null
        try {
            prefs.enabledLayouts = listOf("en_qwerty")
            SpellCheckGate.fieldStarted(false) // whatever field an earlier test left the keyboard in
            putSecure("spell_checker_enabled", "1")
            putSecure("selected_spell_checker", component)
            putSecure("selected_spell_checker_subtype", "0")
            val tsm = context.getSystemService(TextServicesManager::class.java)
            Waits.until("Android to take Kaon as the spell checker") {
                tsm.isSpellCheckerEnabled && tsm.currentSpellCheckerInfo?.component?.className == KaonSpellCheckerService::class.java.name
            }
            val answers = LinkedBlockingQueue<Array<SentenceSuggestionsInfo>>()
            val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
                override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) = Unit
                override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
                    answers.add(results.orEmpty().map { it }.toTypedArray())
                }
            }
            val params = SpellCheckerSessionParams.Builder()
                .setLocale(Locale.US)
                .setShouldReferToSpellCheckerLanguageSettings(false)
                .setSupportedAttributes(
                    SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS or
                        SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY,
                )
                .build()
            val s = checkNotNull(tsm.newSpellCheckerSession(params, executor, listener)) { "no session: Android did not offer Kaon for English" }
            session = s

            val text = "This is a smple sentence, see https://kaon.example and teh end"
            val t0 = System.nanoTime()
            s.getSentenceSuggestions(arrayOf(TextInfo(text, 0, 1)), 5)
            val first = answers.poll(30, TimeUnit.SECONDS)
            val coldMs = (System.nanoTime() - t0) / 1_000_000.0
            assertNotNull("no answer from Kaon's spell checker", first)
            val info = first!!.single()
            val words = (0 until info.suggestionsCount).associate { i ->
                text.substring(info.getOffsetAt(i), info.getOffsetAt(i) + info.getLengthAt(i)) to info.getSuggestionsInfoAt(i)
            }
            val typo = words.getValue("smple")
            assertTrue("smple is a typo", typo.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0)
            val offered = (0 until typo.suggestionsCount).map { typo.getSuggestionAt(it) }
            assertTrue("suggestions for smple: $offered", offered.any { it == "simple" || it == "sample" })
            assertEquals(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, words.getValue("sentence").suggestionsAttributes)
            assertEquals(0, words.getValue("https://kaon.example").suggestionsAttributes)
            val teh = words.getValue("teh")
            assertTrue(teh.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS != 0)
            assertEquals("the", teh.getSuggestionAt(0))

            // warm: the dictionary is in memory now
            val warm = ArrayList<Double>()
            repeat(5) { k ->
                val t = System.nanoTime()
                s.getSentenceSuggestions(arrayOf(TextInfo("Definately one of the most beautifull places I have seen $k", 0, 2 + k)), 5)
                assertNotNull(answers.poll(10, TimeUnit.SECONDS))
                warm += (System.nanoTime() - t) / 1_000_000.0
            }
            Log.i(TAG, "spell checker on the device: first answer %.1f ms (bind and dictionary read included), warm answers %s ms".format(coldMs, warm.joinToString { "%.1f".format(it) }))
        } finally {
            session?.close()
            executor.shutdown()
            prefs.enabledLayouts = layoutsBefore
            for ((k, v) in before) putSecure(k, v)
        }
    }

    private companion object {
        const val TAG = "KaonSpellCheck"
    }
}
