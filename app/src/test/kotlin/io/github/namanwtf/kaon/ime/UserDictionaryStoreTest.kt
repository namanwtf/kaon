package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserDictionaryStoreTest {
    private val dir = PredictionTestSupport.tempDir()
    private val scheduler = ManualScheduler()
    private val store = UserDictionaryStore(dir, scheduler, 30_000L)

    private fun learn(s: UserDictionaryStore, lang: String, vararg words: String) {
        val d = s.dictionary(lang)
        for (w in words) d.learnPick(w, false)
        s.changed(lang)
    }

    @Test
    fun savesOnceAfterTheDelayNotOnEveryChange() {
        repeat(20) { learn(store, "en", "word" + "abcdefghijklmnopqrst"[it]) }
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(30_000L, scheduler.scheduled[0].first)
        assertFalse(File(dir, "userdict_en.txt").exists(), "nothing written before the delay")
        scheduler.runAll()
        assertTrue(File(dir, "userdict_en.txt").isFile)
        assertEquals(emptyList(), dir.listFiles()!!.filter { it.name.endsWith(".tmp") }, "no temporary file is left")
        learn(store, "en", "another")
        assertEquals(1, scheduler.scheduled.size, "a new change schedules a new save")
    }

    @Test
    fun whatWasSavedComesBackInANewStore() {
        learn(store, "en", "zorblax", "quibble")
        learn(store, "de", "flurbel")
        store.saveNow()
        val again = UserDictionaryStore(dir, ManualScheduler())
        assertEquals(listOf("quibble", "zorblax"), again.dictionary("en").learnedWords())
        assertEquals(listOf("flurbel"), again.dictionary("de").learnedWords())
        assertEquals(listOf("de", "en"), again.languages())
        assertEquals(3, again.learnedWordCount())
    }

    @Test
    fun learningCanBeSwitchedOffForEveryDictionary() {
        val en = store.dictionary("en")
        store.learningEnabled = false
        en.learnPick("zorblax", false)
        store.dictionary("de").learnPick("flurbel", false)
        assertEquals(0, store.learnedWordCount())
        store.learningEnabled = true
        en.learnPick("zorblax", false)
        assertEquals(1, store.learnedWordCount())
    }

    @Test
    fun clearAllForgetsEverythingInMemoryAndOnDisk() {
        learn(store, "en", "zorblax")
        learn(store, "fr", "flurbel")
        store.saveNow()
        val live = store.dictionary("en") // an engine holds this object: it must be emptied, not replaced
        store.clearAll()
        assertEquals(0, live.wordCount)
        assertEquals(0, store.learnedWordCount())
        assertEquals(emptyList(), dir.listFiles()!!.toList())
        assertTrue(scheduler.scheduled.isEmpty(), "a pending save is cancelled")
        scheduler.runAll()
        assertEquals(emptyList(), dir.listFiles()!!.toList())
    }

    @Test
    fun exportAndImportRoundTripAcrossStoresAndLanguages() {
        learn(store, "en", "zorblax", "quibble")
        learn(store, "es", "chulada")
        repeat(2) { store.dictionary("en").learnBigram("hello", "zorblax", previousKnown = true) }
        val out = ByteArrayOutputStream()
        store.exportTo(out)

        val otherScheduler = ManualScheduler()
        val other = UserDictionaryStore(PredictionTestSupport.tempDir(), otherScheduler)
        val added = other.importFrom(ByteArrayInputStream(out.toByteArray()))
        assertEquals(3, added)
        assertEquals(listOf("quibble", "zorblax"), other.dictionary("en").learnedWords())
        assertEquals(listOf("chulada"), other.dictionary("es").learnedWords())
        assertEquals(listOf("zorblax"), other.dictionary("en").followersOf("hello").map { it.first })
        assertEquals(1, otherScheduler.scheduled.size, "the import is saved later, once")
    }

    @Test
    fun importingMergesAndDoesNotTouchWhatIsThere() {
        learn(store, "en", "mine")
        val plain = "alpha\nbeta\nnot a word!\n12345\n"
        assertEquals(2, store.importFrom(ByteArrayInputStream(plain.toByteArray())))
        assertEquals(listOf("alpha", "beta", "mine"), store.dictionary("en").learnedWords())
    }

    @Test
    fun aPlainWordListGoesIntoTheActiveLanguage() {
        store.activeLanguage = "fr"
        store.importFrom(ByteArrayInputStream("bonjourno\n".toByteArray()))
        assertEquals(listOf("bonjourno"), store.dictionary("fr").learnedWords())
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
    }

    @Test
    fun aSingleSerializedDictionaryCanBeImported() {
        val d = io.github.namanwtf.kaon.prediction.UserDictionary()
        d.learnPick("zorblax", false)
        assertEquals(1, store.importFrom(ByteArrayInputStream(d.serialize())))
        assertEquals(listOf("zorblax"), store.dictionary("en").learnedWords())
    }

    @Test
    fun damagedBackupsAreRejectedAndChangeNothing() {
        learn(store, "en", "mine")
        val out = ByteArrayOutputStream()
        store.exportTo(out)
        val good = out.toByteArray()
        val truncated = good.copyOf(good.size - 5)
        assertFailsWith<IllegalArgumentException> { store.importFrom(ByteArrayInputStream(truncated)) }
        val badName = good.copyOf()
        // the language code starts after the 8 byte magic, the count and the name length: make it "../"
        badName[8 + 4 + 4] = '.'.code.toByte()
        badName[8 + 4 + 5] = '.'.code.toByte()
        assertFailsWith<IllegalArgumentException> { store.importFrom(ByteArrayInputStream(badName)) }
        assertEquals(listOf("mine"), store.dictionary("en").learnedWords())
        assertEquals(1, store.learnedWordCount())
    }

    private fun container(vararg parts: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        val head = java.nio.ByteBuffer.allocate(12).put("KAONLRN1".toByteArray(Charsets.US_ASCII)).putInt(parts.size).array()
        out.write(head)
        for ((lang, bytes) in parts) {
            val name = lang.toByteArray(Charsets.US_ASCII)
            // name length, name, data length, data
            out.write(java.nio.ByteBuffer.allocate(4 + name.size + 4).putInt(name.size).put(name).putInt(bytes.size).array())
            out.write(bytes)
        }
        return out.toByteArray()
    }

    @Test
    fun aBackupWithOneDamagedPartImportsNothingOfTheOthers() {
        val good = io.github.namanwtf.kaon.prediction.UserDictionary().also { it.learnPick("zorblax", false) }.serialize()
        val damaged = "this is not a dictionary".toByteArray()
        assertFailsWith<IllegalArgumentException> { store.importFrom(ByteArrayInputStream(container("en" to good, "de" to damaged))) }
        assertEquals(0, store.learnedWordCount(), "the good first part was not merged")
        assertEquals(emptyList(), store.dictionary("en").learnedWords())
        assertEquals(0, scheduler.scheduled.size, "nothing was marked for saving")
        // the same backup without the damaged part goes in
        assertEquals(1, store.importFrom(ByteArrayInputStream(container("en" to good))))
    }

    @Test
    fun theImportLimitIsTheEnginesFileLimit() {
        assertEquals(io.github.namanwtf.kaon.prediction.UserDictionary.MAX_FILE_BYTES, UserDictionaryStore.MAX_IMPORT_BYTES)
        val justOver = ByteArray(UserDictionaryStore.MAX_IMPORT_BYTES + 1) { 'a'.code.toByte() }
        assertFailsWith<IllegalArgumentException> { store.importFrom(ByteArrayInputStream(justOver)) }
    }

    @Test
    fun hugeInputsAreRefused() {
        val big = object : java.io.InputStream() {
            var n = 0L
            override fun read(): Int = if (n++ < Long.MAX_VALUE) 'a'.code else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { n += len }
        }
        assertFailsWith<IllegalArgumentException> { store.importFrom(big) }
    }

    @Test
    fun languageCodesCannotEscapeTheFolder() {
        assertFailsWith<IllegalArgumentException> { store.dictionary("../x") }
        assertFailsWith<IllegalArgumentException> { store.changed("EN") }
        assertFailsWith<IllegalArgumentException> { store.dictionary("") }
    }

    @Test
    fun aCorruptFileStartsEmptyInsteadOfCrashing() {
        File(dir, "userdict_en.txt").writeText("garbage that is not a dictionary")
        assertEquals(0, store.dictionary("en").wordCount)
        learn(store, "en", "zorblax")
        store.saveNow()
        assertEquals(listOf("zorblax"), UserDictionaryStore(dir, ManualScheduler()).dictionary("en").learnedWords())
    }

    @Test
    fun releaseSavesThenFreesMemoryUnlessTheKeyboardCameBack() {
        learn(store, "en", "zorblax")
        val first = store.dictionary("en")
        store.release()
        scheduler.runAll()
        assertTrue(File(dir, "userdict_en.txt").isFile)
        assertTrue(store.dictionary("en") !== first, "freed, so it is read again from the file")
        assertEquals(listOf("zorblax"), store.dictionary("en").learnedWords())

        // the keyboard came back before the background task ran: the object stays
        val held = store.dictionary("en")
        store.release()
        store.dictionary("en")
        scheduler.runAll()
        assertTrue(store.dictionary("en") === held)
    }

    @Test
    fun theRealSchedulerSavesInTheBackground() {
        val realDir = PredictionTestSupport.tempDir()
        val real = UserDictionaryStore(realDir, ThreadSaveScheduler(), 50L)
        real.dictionary("en").learnPick("zorblax", false)
        real.changed("en")
        val f = File(realDir, "userdict_en.txt")
        val deadline = System.currentTimeMillis() + 5000
        while (!f.isFile && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertTrue(f.isFile)
    }

    @Test
    fun aFileBeingReadDoesNotBlockTheTypingThreadsCalls() {
        learn(store, "en", "zorblax")
        store.saveNow()
        val reading = java.util.concurrent.CountDownLatch(1)
        val letGo = java.util.concurrent.CountDownLatch(1)
        val slow = UserDictionaryStore(dir, ManualScheduler(), 30_000L) { f ->
            reading.countDown()
            letGo.await(10, java.util.concurrent.TimeUnit.SECONDS)
            f.readBytes()
        }
        var got: io.github.namanwtf.kaon.prediction.UserDictionary? = null
        val loader = kotlin.concurrent.thread { got = slow.dictionary("en") }
        assertTrue(reading.await(10, java.util.concurrent.TimeUnit.SECONDS))
        val started = System.nanoTime()
        slow.learningEnabled = false // what the typing thread does at the start of every field
        slow.changed("de")
        assertTrue(System.nanoTime() - started < java.util.concurrent.TimeUnit.SECONDS.toNanos(2), "no wait for the file")
        letGo.countDown()
        loader.join(10_000)
        assertEquals(listOf("zorblax"), got!!.learnedWords())
        assertFalse(got!!.learningEnabled, "the setting made meanwhile applies to what was read")
        assertTrue(got === slow.dictionary("en"), "and it is the one instance from then on")
    }

    @Test
    fun aReadThatOverlappedClearAllDoesNotBringTheWordsBack() {
        learn(store, "en", "zorblax")
        store.saveNow()
        val reading = java.util.concurrent.CountDownLatch(1)
        val letGo = java.util.concurrent.CountDownLatch(1)
        var first = true
        val slow = UserDictionaryStore(dir, ManualScheduler(), 30_000L) { f ->
            val bytes = f.readBytes() // the old content
            if (first) {
                first = false
                reading.countDown()
                letGo.await(10, java.util.concurrent.TimeUnit.SECONDS)
            }
            bytes
        }
        var got: io.github.namanwtf.kaon.prediction.UserDictionary? = null
        val loader = kotlin.concurrent.thread { got = slow.dictionary("en") }
        assertTrue(reading.await(10, java.util.concurrent.TimeUnit.SECONDS))
        slow.clearAll()
        letGo.countDown()
        loader.join(10_000)
        assertEquals(emptyList(), got!!.learnedWords())
    }
}
