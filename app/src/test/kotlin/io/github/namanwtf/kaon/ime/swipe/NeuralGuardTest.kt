package io.github.namanwtf.kaon.ime.swipe

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NeuralGuardTest {

    private class MemoryState(
        override var stamp: String? = "1|fp",
        override var attempting: Boolean = false,
        override var disabled: Boolean = false,
        override var proven: Boolean = false,
    ) : GuardState

    private fun guard(state: GuardState, sme: Boolean = false, stamp: String = "1|fp") =
        PersistentNeuralGuard(state, cpuHasSme = { sme }, stamp = stamp)

    @Test
    fun aFreshDeviceMayUseTheModelButIsNotProven() {
        val g = guard(MemoryState())
        assertTrue(g.mayUseNeural())
        assertFalse(g.proven)
    }

    @Test
    fun theFirstSuccessfulRunProvesTheModel() {
        val s = MemoryState()
        val g = guard(s)
        g.beginFirstUse()
        assertTrue(s.attempting, "the sentinel is written before the model is created")
        g.endFirstUse(ran = true)
        assertFalse(s.attempting)
        assertTrue(g.proven)
        // once proven, nothing is written any more
        g.beginFirstUse()
        assertFalse(s.attempting)
    }

    @Test
    fun aFirstUseThatProducedNothingIsNotProven() {
        val s = MemoryState()
        val g = guard(s)
        g.beginFirstUse()
        g.endFirstUse(ran = false)
        assertFalse(s.attempting)
        assertFalse(g.proven)
        assertTrue(g.mayUseNeural())
    }

    @Test
    fun aProcessThatDiedInsideTheFirstUseSwitchesTheModelOffForGood() {
        val s = MemoryState()
        guard(s).beginFirstUse() // ... and the process dies here: the sentinel stays
        assertTrue(s.attempting)

        val next = guard(s) // the next process
        assertFalse(next.mayUseNeural())
        assertFalse(next.proven)
        assertTrue(s.disabled)
        assertFalse(s.attempting)

        // and it stays off at every later start
        assertFalse(guard(s).mayUseNeural())
    }

    @Test
    fun aCpuWithTheMatrixExtensionNeverUsesTheModel() {
        assertFalse(guard(MemoryState(), sme = true).mayUseNeural())
    }

    @Test
    fun aDisabledModelIsNeverProven() {
        assertFalse(guard(MemoryState(disabled = true, proven = true)).proven)
    }

    @Test
    fun statusSaysWhyTheModelIsOff() {
        assertEquals(NeuralStatus.AVAILABLE, guard(MemoryState()).status())
        assertEquals(NeuralStatus.CPU_UNSUPPORTED, guard(MemoryState(), sme = true).status())
        assertEquals(NeuralStatus.DISABLED_AFTER_CRASH, guard(MemoryState(disabled = true)).status())
    }

    @Test
    fun aNewReleaseOrASystemUpdateGivesTheModelOneNewTry() {
        val died = MemoryState(attempting = false, disabled = true, proven = false)
        // the same build keeps its verdict
        assertFalse(guard(died).mayUseNeural())
        // a new app version
        assertTrue(guard(died, stamp = "2|fp").mayUseNeural())
        assertFalse(died.disabled)
        assertEquals("2|fp", died.stamp)

        // a new system build, and a crash sentinel left by the older build does not count against the new one
        val interrupted = MemoryState(attempting = true, proven = true)
        val g = guard(interrupted, stamp = "1|fp2")
        assertTrue(g.mayUseNeural())
        assertFalse(g.proven)
        assertFalse(interrupted.attempting)

        // and a state that never had a stamp (an older install) is treated as a new build too
        assertTrue(guard(MemoryState(stamp = null, disabled = true)).mayUseNeural())
    }

    /** Remembers every edit and how it was written: only `commit()` is on disk when the process is killed right after. */
    private class RecordingPrefs : SharedPreferences {
        val disk = HashMap<String, Any?>()
        var commits = 0
        var applies = 0

        override fun getAll(): MutableMap<String, *> = HashMap(disk)
        override fun getString(key: String, defValue: String?) = disk[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int) = disk[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long) = disk[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float) = disk[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = disk[key] as? Boolean ?: defValue
        override fun contains(key: String) = disk.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}

        // an apply() is only in memory: in this model it never reaches `disk`, as a kill right after it would lose it
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            override fun putString(key: String, value: String?) = also { pending[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = also { pending[key] = values }
            override fun putInt(key: String, value: Int) = also { pending[key] = value }
            override fun putLong(key: String, value: Long) = also { pending[key] = value }
            override fun putFloat(key: String, value: Float) = also { pending[key] = value }
            override fun putBoolean(key: String, value: Boolean) = also { pending[key] = value }
            override fun remove(key: String) = also { pending[key] = null }
            override fun clear() = also { pending.clear() }
            override fun commit(): Boolean { commits++; disk.putAll(pending); return true }
            override fun apply() { applies++ }
        }
    }

    @Test
    fun theSentinelIsWrittenSynchronouslySoItSurvivesAKill() {
        val raw = RecordingPrefs()
        val g = PersistentNeuralGuard(PrefsGuardState(raw), cpuHasSme = { false }, stamp = "1|fp")
        g.beginFirstUse()
        assertEquals(0, raw.applies, "an asynchronous apply() could be lost when the process dies right after")
        assertEquals(true, raw.disk["attempting"], "the sentinel is on disk when beginFirstUse returns")

        // the kill: nothing runs any more. The next process reads only what is on disk.
        val next = PersistentNeuralGuard(PrefsGuardState(raw), cpuHasSme = { false }, stamp = "1|fp")
        assertEquals(NeuralStatus.DISABLED_AFTER_CRASH, next.status())
        assertEquals(0, raw.applies)
        assertEquals(true, raw.disk["disabled"])
    }

    @Test
    fun theKeyboardServiceGetsThePersistentGuard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertIs<PersistentNeuralGuard>(NeuralGuards.get(context))
        assertTrue(NeuralGuards.stampOf(context).contains("|"))
    }

    @Test
    fun smeInTheFeaturesLine() {
        val sme = """
            processor	: 0
            BogoMIPS	: 38.40
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp sve sve2 sme sme2 i8mm bf16
            CPU implementer	: 0x41
        """.trimIndent()
        assertTrue(CpuFeatures.hasSme(sme))
        assertTrue(CpuFeatures.hasSme("Features : fp asimd smei16i32"))
        assertTrue(CpuFeatures.hasSme("features\t: fp SME2"))
    }

    @Test
    fun noSmeWhenTheFeatureIsNotListed() {
        assertFalse(CpuFeatures.hasSme("Features : fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics sve sve2 i8mm bf16"))
        assertFalse(CpuFeatures.hasSme(""))
        assertFalse(CpuFeatures.hasSme("model name : sme-looking name\nFeatures : fp asimd"))
        // words that merely contain or end in "sm" or "sme" are not the extension
        assertFalse(CpuFeatures.hasSme("Features : fp asimd asmedia usmeter wasm sm4 sm3 ssbs"))
        assertFalse(CpuFeatures.hasSme("Features : fp asimd sm3 sm4 sha512"))
        assertFalse(CpuFeatures.hasSme("flags : sse sse2"))
    }

    @Test
    fun anUnreadableCpuinfoCountsAsNoSme() {
        assertEquals(false, CpuFeatures.deviceHasSme(java.io.File("/nonexistent/cpuinfo")))
    }
}
