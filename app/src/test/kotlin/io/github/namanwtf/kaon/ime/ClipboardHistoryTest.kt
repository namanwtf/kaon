package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.vault.EnvelopeSealer
import io.github.namanwtf.kaon.vault.MemoryMasterKey
import io.github.namanwtf.kaon.vault.SealedFormat
import io.github.namanwtf.kaon.vault.Sealer
import io.github.namanwtf.kaon.vault.VaultUnavailable
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The clipboard history's rules, file format, store and what a look at the clipboard keeps (see ClipboardHistory.kt). */
class ClipboardHistoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val hour = 3_600_000L
    private var now = 1_800_000_000_000L

    // ---- the rules ----

    @Test
    fun unpinnedClipsExpireAndPinnedOnesNever() {
        val fresh = HistoryClip("fresh", now - hour + 1, 1)
        val old = HistoryClip("old", now - hour, 2)
        val pinnedOld = HistoryClip("kept", now - 400 * hour, 3, pinned = true)
        val future = HistoryClip("future", now + 2 * ClipHistoryRules.FUTURE_SLACK_MS, 4)
        assertEquals(listOf(fresh, pinnedOld), ClipHistoryRules.prune(listOf(fresh, old, pinnedOld, future), now, hour))
        assertFalse(ClipHistoryRules.expired(pinnedOld, now, ClipHistoryRules.keepMs(ClipHistoryRules.KEEP_15M)))
        assertTrue(ClipHistoryRules.expired(future, now, hour), "dated in the future (the clock was set back): gone")
    }

    @Test
    fun theChoicesOfHowLongAreFifteenMinutesAnHourAndADay() {
        assertEquals(15 * 60_000L, ClipHistoryRules.keepMs("15m"))
        assertEquals(hour, ClipHistoryRules.keepMs("1h"))
        assertEquals(24 * hour, ClipHistoryRules.keepMs("1d"))
        assertEquals(hour, ClipHistoryRules.keepMs("broken"), "an unknown value is the default")
        assertEquals(listOf("15m", "1h", "1d"), ClipHistoryRules.KEEP_CHOICES)
    }

    @Test
    fun theCountIsCappedTheOldestUnpinnedGoingFirst() {
        var list = listOf(HistoryClip("pin", now, 999, pinned = true))
        for (i in 1..ClipHistoryRules.MAX_UNPINNED + 5) list = ClipHistoryRules.add(list, HistoryClip("clip $i", now, i.toLong()), now, hour)
        assertEquals(ClipHistoryRules.MAX_UNPINNED, list.count { !it.pinned })
        assertTrue(list.any { it.pinned }, "the pinned clip stays")
        assertEquals("clip ${ClipHistoryRules.MAX_UNPINNED + 5}", list.first().text, "newest first")
        assertFalse(list.any { it.text == "clip 5" }, "the oldest went")
        assertTrue(list.any { it.text == "clip 6" })
    }

    @Test
    fun theSameTextIsKeptOnceFirstAndStaysPinned() {
        val list = listOf(HistoryClip("a", now - 10, 1, pinned = true), HistoryClip("b", now - 5, 2))
        val after = ClipHistoryRules.add(list, HistoryClip("a", now, 3), now, hour)
        assertEquals(listOf("a", "b"), after.map { it.text })
        assertTrue(after.first().pinned)
        assertEquals(3, after.first().stamp)
        assertEquals(listOf("a", "c"), ClipHistoryRules.ordered(listOf(HistoryClip("c", now, 4), HistoryClip("a", now, 5, pinned = true))).map { it.text })
    }

    @Test
    fun onlyPlainTextOfAReasonableSizeThatDoesNotLookSecretIsStorable() {
        assertTrue(ClipHistoryRules.storable("See you at five"))
        assertTrue(ClipHistoryRules.storable("https://example.com/a1B2"))
        for (s in listOf("", "   ", "482913", "Tr0ub4dor&3", "4111 1111 1111 1111", "DE89370400440532013000", "x".repeat(ClipHistoryRules.MAX_CHARS + 1))) {
            assertFalse(ClipHistoryRules.storable(s), s.take(30))
        }
    }

    // ---- the format ----

    @Test
    fun theFormatKeepsEveryCharacterAndSkipsBrokenLines() {
        val clips = listOf(HistoryClip("two\nlines\tand a \\ tab\r", 5, 6, pinned = true), HistoryClip("плюс 😀", 7, 0))
        val decoded = ClipHistoryFormat.decode(ClipHistoryFormat.encode(clips, listOf(42L)))
        assertEquals(clips, decoded.clips)
        assertEquals(listOf(42L), decoded.gone)
        val broken = ClipHistoryFormat.HEADER + "\nC\tU\tx\t1\tbad\nnonsense\nC\tU\t1\t2\tgood\n"
        assertEquals(listOf("good"), ClipHistoryFormat.decode(broken.toByteArray()).clips.map { it.text })
        assertTrue(runCatching { ClipHistoryFormat.decode("hello".toByteArray()) }.isFailure)
    }

    // ---- what a look at the clipboard keeps ----

    private class Kept(val text: String, val at: Long, val stamp: Long)

    private fun look(
        capture: ClipCapture,
        facts: ClipFacts,
        text: String,
        fieldAllowed: Boolean = true,
        kept: MutableList<Kept> = ArrayList(),
        forgot: MutableList<Long> = ArrayList(),
        textRead: BooleanArray = BooleanArray(1),
    ): ClipCapture.Outcome = capture.look(
        read = { wanted -> if (wanted(facts) && facts.text && !facts.sensitive) text.also { textRead[0] = true } else null },
        fieldAllowed = fieldAllowed,
        keepMs = hour,
        keep = { t, at, s -> kept += Kept(t, at, s) },
        forget = { forgot += it },
    )

    @Test
    fun aRecentTextClipIsKeptWithItsOwnTimeAndReadOnce() {
        val c = ClipCapture { now }
        val kept = ArrayList<Kept>()
        val read = BooleanArray(1)
        assertEquals(ClipCapture.Outcome.KEPT, look(c, ClipFacts(now - 1_000, true, false), "hello there", kept = kept, textRead = read))
        assertEquals(now - 1_000, kept.single().at)
        assertEquals("hello there", kept.single().text)
        read[0] = false
        assertEquals(ClipCapture.Outcome.SEEN, look(c, ClipFacts(now - 1_000, true, false), "hello there", kept = kept, textRead = read))
        assertFalse(read[0], "a clip seen once is not read again")
        assertEquals(1, kept.size)
    }

    @Test
    fun sensitiveOldOrNonTextClipsAreNeverReadNorKept() {
        val c = ClipCapture { now }
        val kept = ArrayList<Kept>()
        val read = BooleanArray(1)
        assertEquals(ClipCapture.Outcome.SENSITIVE, look(c, ClipFacts(now - 1_000, true, true), "pass phrase words", kept = kept, textRead = read))
        assertEquals(ClipCapture.Outcome.TOO_OLD, look(c, ClipFacts(now - hour, true, false), "old", kept = kept, textRead = read))
        assertEquals(ClipCapture.Outcome.NOT_TEXT, look(c, ClipFacts(now - 2_000, false, false), "picture", kept = kept, textRead = read))
        assertFalse(read[0], "the text of none of them was read")
        assertEquals(ClipCapture.Outcome.NOT_STORABLE, look(c, ClipFacts(now - 3_000, true, false), "Tr0ub4dor&3", kept = kept))
        assertTrue(kept.isEmpty())
        // a sensitive clip stays refused, also in a field where it could be read
        assertEquals(ClipCapture.Outcome.REFUSED, look(c, ClipFacts(now - 1_000, true, false), "pass phrase words", kept = kept))
    }

    @Test
    fun inAPrivateFieldNothingIsReadAndTheClipIsNeverKeptLater() {
        val c = ClipCapture { now }
        val kept = ArrayList<Kept>()
        val forgot = ArrayList<Long>()
        val read = BooleanArray(1)
        val facts = ClipFacts(now - 1_000, true, false)
        assertEquals(ClipCapture.Outcome.PRIVATE_FIELD, look(c, facts, "my password words", fieldAllowed = false, kept = kept, forgot = forgot, textRead = read))
        assertFalse(read[0])
        assertEquals(listOf(now - 1_000), forgot, "taken out of the history if it was there")
        assertEquals(ClipCapture.Outcome.REFUSED, look(c, facts, "my password words", fieldAllowed = true, kept = kept))
        assertTrue(kept.isEmpty())
    }

    // ---- the store ----

    private val direct = java.util.concurrent.Executor { it.run() }
    private var enabled = true
    private val sealer: Sealer by lazy { EnvelopeSealer(MemoryMasterKey(), File(tmp.root, "vault.key")) }
    private val file get() = File(tmp.root, "no_backup/clipboard/history.sealed")

    private fun store(s: Sealer = sealer) = ClipboardHistoryStore({ file }, { s }, { enabled }, { it.run() }, direct) { now }

    @Test
    fun theFileIsEncryptedAtRestAndReadBack() {
        val st = store()
        st.add("meet at the station", now - 1_000, 11, hour)
        st.add("second note", now - 500, 12, hour)
        assertEquals(listOf("second note", "meet at the station"), st.clips.map { it.text })
        val bytes = file.readBytes()
        assertTrue(SealedFormat.isSealed(bytes), "sealed")
        val text = String(bytes, Charsets.ISO_8859_1)
        assertFalse("station" in text || "second" in text || ClipHistoryFormat.HEADER in text, "no plain text on the disk")
        assertTrue(file.path.contains("no_backup"))
        // a new store (the keyboard shown again) reads it back
        val again = store()
        again.refresh(hour)
        assertEquals(listOf("second note", "meet at the station"), again.clips.map { it.text })
        // a plain file put in its place is not taken for the history: it is deleted
        file.writeText(ClipHistoryFormat.HEADER + "\nC\tU\t${now}\t1\tplanted\n")
        val third = store()
        third.refresh(hour)
        assertTrue(third.clips.isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun expiryIsCheckedWhenThePanelOpensAndPinnedClipsSurviveIt() {
        val st = store()
        st.add("note", now - 1_000, 1, hour)
        st.add("pin me", now - 900, 2, hour)
        st.setPinned(st.clips.first { it.text == "pin me" }, true, hour)
        now += 2 * hour
        // nothing on a timer: the list changes when the panel opens
        assertEquals(2, st.clips.size)
        st.refresh(hour)
        assertEquals(listOf("pin me"), st.clips.map { it.text })
        assertTrue(st.clips.single().pinned)
        // unpinned, its time starts again from now
        st.setPinned(st.clips.single(), false, hour)
        assertEquals(now, st.clips.single().copiedAt)
        st.refresh(hour)
        assertEquals(1, st.clips.size)
    }

    @Test
    fun deletedClearedAndPrivateFieldClipsDoNotComeBack() {
        val st = store()
        st.add("one", now - 3, 1, hour)
        st.add("two", now - 2, 2, hour)
        st.add("three", now - 1, 3, hour)
        st.setPinned(st.clips.first { it.text == "three" }, true, hour)
        st.remove(st.clips.first { it.text == "one" })
        st.add("one", now - 3, 1, hour) // the same clip seen again (after a restart of the keyboard)
        assertFalse(st.clips.any { it.text == "one" })
        st.clearUnpinned()
        assertEquals(listOf("three"), st.clips.map { it.text }, "Clear all keeps the pinned clips")
        st.add("two", now - 2, 2, hour)
        assertEquals(listOf("three"), st.clips.map { it.text })
        st.add("four", now, 4, hour)
        st.forgetStamp(4)
        assertEquals(listOf("three"), st.clips.map { it.text })
        // and all of that is remembered in the file
        val again = store()
        again.add("four", now, 4, hour)
        assertEquals(listOf("three"), again.clips.map { it.text })
    }

    @Test
    fun atMostTenArePinned() {
        val st = store()
        for (i in 1..ClipHistoryRules.MAX_PINNED + 1) st.add("clip $i", now - i, i.toLong(), hour)
        var refused = 0
        for (c in st.clips.toList()) st.setPinned(st.clips.first { it.text == c.text }, true, hour) { refused++ }
        assertEquals(ClipHistoryRules.MAX_PINNED, st.clips.count { it.pinned })
        assertEquals(1, refused)
    }

    @Test
    fun switchedOffEverythingIsDeletedAndNothingIsKept() {
        val st = store()
        st.add("note", now - 1, 1, hour)
        assertTrue(file.exists())
        enabled = false
        st.deleteAll()
        assertFalse(file.exists())
        assertTrue(st.clips.isEmpty())
        st.add("another", now, 2, hour)
        assertFalse(file.exists(), "nothing is written while off")
        assertTrue(st.clips.isEmpty())
        // a file left from before (the switch went off while the keyboard was not running) is deleted when looked at
        enabled = true
        store().add("x note", now, 3, hour)
        assertTrue(file.exists())
        enabled = false
        store().refresh(hour)
        assertFalse(file.exists())
    }

    @Test
    fun aFileThatCannotBeOpenedNowIsNeverWrittenOver() {
        store().add("precious", now - 1, 1, hour)
        val before = file.readBytes()
        val failing = object : Sealer {
            override fun seal(plain: ByteArray, label: String): ByteArray = throw VaultUnavailable("no")
            override fun open(sealed: ByteArray, label: String): ByteArray = throw VaultUnavailable("no")
        }
        val st = store(failing)
        st.add("new", now, 2, hour)
        assertContentEquals(before, file.readBytes())
        val back = store()
        back.refresh(hour)
        assertEquals(listOf("precious"), back.clips.map { it.text })
    }

    @Test
    fun releaseForgetsTheClipsInMemory() {
        val st = store()
        st.add("note", now - 1, 1, hour)
        assertTrue(st.ready)
        st.release()
        assertTrue(st.clips.isEmpty())
        assertFalse(st.ready)
        st.refresh(hour)
        assertEquals(listOf("note"), st.clips.map { it.text })
    }
}
