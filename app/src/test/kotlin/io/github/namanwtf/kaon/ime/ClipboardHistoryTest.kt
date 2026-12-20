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

    private fun clip(text: String, at: Long, stamp: Long, user: Int = 0, pinned: Boolean = false) = HistoryClip(text, at, stamp, user, pinned)

    // ---- the rules ----

    @Test
    fun unpinnedClipsExpireAndPinnedOnesNever() {
        val fresh = clip("fresh", now - hour + 1, 1)
        val old = clip("old", now - hour, 2)
        val pinnedOld = clip("kept", now - 400 * hour, 3, pinned = true)
        val future = clip("future", now + 2 * ClipHistoryRules.FUTURE_SLACK_MS, 4)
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
        var list = listOf(clip("pin", now, 999, pinned = true))
        for (i in 1..ClipHistoryRules.MAX_UNPINNED + 5) list = ClipHistoryRules.add(list, clip("clip $i", now, i.toLong()), now, hour)
        assertEquals(ClipHistoryRules.MAX_UNPINNED, list.count { !it.pinned })
        assertTrue(list.any { it.pinned }, "the pinned clip stays")
        assertEquals("clip ${ClipHistoryRules.MAX_UNPINNED + 5}", list.first().text, "newest first")
        assertFalse(list.any { it.text == "clip 5" }, "the oldest went")
        assertTrue(list.any { it.text == "clip 6" })
    }

    @Test
    fun theSameTextIsKeptOnceFirstAndStaysPinned() {
        val list = listOf(clip("a", now - 10, 1, pinned = true), clip("b", now - 5, 2))
        val after = ClipHistoryRules.add(list, clip("a", now, 3), now, hour)
        assertEquals(listOf("a", "b"), after.map { it.text })
        assertTrue(after.first().pinned)
        assertEquals(3, after.first().stamp)
        // the same text of another user (a work profile) is another clip
        assertEquals(3, ClipHistoryRules.add(after, clip("a", now, 4, user = 10), now, hour).size)
    }

    @Test
    fun thePanelShowsPinnedThenThisVisitThenTheRestOfOneUserOnly() {
        val kept = listOf(clip("old", now - 9, 1), clip("pin", now - 50, 2, pinned = true), clip("work", now - 1, 3, user = 10))
        val visit = listOf(clip("new", now, 4), clip("old", now - 9, 1))
        assertEquals(listOf("pin", "new", "old"), ClipHistoryRules.forPanel(kept, visit, 0).map { it.text })
        assertEquals(listOf("work"), ClipHistoryRules.forPanel(kept, visit, 10).map { it.text }, "a work profile's clips stay there")
        assertTrue(ClipHistoryRules.forPanel(kept, visit, 11).isEmpty())
    }

    @Test
    fun onlyPlainTextOfAReasonableSizeThatDoesNotLookSecretIsStorable() {
        assertTrue(ClipHistoryRules.storable("See you at five"))
        assertTrue(ClipHistoryRules.storable("https://example.com/a1B2"))
        for (s in listOf("", "   ", "482913", "Tr0ub4dor&3", "4111 1111 1111 1111", "DE89370400440532013000", "x".repeat(ClipHistoryRules.MAX_CHARS + 1))) {
            assertFalse(ClipHistoryRules.storable(s), s.take(30))
        }
    }

    @Test
    fun theHistoryRefusesWhatLooksLikeAPasswordFromAManagerThatDoesNotSaySo() {
        val refused = mapOf(
            "seed phrase" to "abandon ability able about above absent absorb abstract absurd abuse access accident",
            "24 words" to List(24) { "word" }.joinToString(" "),
            "seed phrase in capitals" to "Abandon Ability Able About Above Absent Absorb Abstract Absurd Abuse Access Accident",
            "numbered seed phrase" to (1..12).joinToString(" ") { "$it. word" },
            "numbered seed phrase on lines" to (1..18).joinToString("\n") { "$it) word" },
            "passphrase" to "unworldly-drone-crisp",
            "underscores" to "correct_horse_battery_staple",
            "dots" to "tiger.lamp.orbit",
            "digits in it" to "Unworldly-Drone3-Crisp",
            "code 3+3" to "123 456",
            "code with a dash" to "123-456",
            "code 4+4" to "1234 5678",
            "long digits" to "123456789",
            "account" to "ACC00012345678",
            "phone in one run" to "+14155550132",
            "short mixed" to "hunter22",
            "short mixed 2" to "sunshine1",
            "three kinds" to "BlueSky!Ocean",
            "an at sign is not an email" to "MyP@ssword",
            "backup codes" to "1234-5678\n2345-6789\n3456-7890",
            "backup codes, numbered" to "1. 48213 99120\n2. 10293 88412",
            "backup codes, letters" to "a1b2c-12345\nzz9yx-67890",
            "pin" to "PIN: 4821",
            "password" to "password: hunter22",
            "wifi" to "WiFi: Gr33nH0use",
            "code" to "Your code is 482913",
            "cvv" to "CVV 123",
            "passwort" to "Passwort = Sommer2024",
        )
        for ((why, s) in refused) {
            assertTrue(ClipHistoryRules.looksPrivate(s), why)
            assertFalse(ClipHistoryRules.storable(s), why)
        }
        val kept = listOf(
            "Can you send me the report by Friday?",
            "221B Baker Street, London NW1 6XE",
            "https://example.com/status/12345678901234",
            "www.example.co.uk",
            "someone123456789@example.com",
            "first.last@example.org",
            "+1 415 555 0132", // a phone number written with spaces is kept
            "0151 2345 6789",
            "report.final.pdf",
            "hello",
            "Kaon",
            "Sunshine", // one dictionary-looking word: a limit
            "Password",
            "correct horse battery staple", // words with spaces: a limit
            "I forgot my password again",
            "The wifi password is on the fridge",
            "eleven words in lower case are still only a plain sentence",
            "two lines\nof plain text",
        )
        for (s in kept) assertTrue(ClipHistoryRules.storable(s), s)
    }

    @Test
    fun harmlessShapesOverrideOnlyTheChipsRuleAndOnlyPlainOnesTheHistorysOwn() {
        // never like a password: kept, though the chip's rule hides some of them
        val kept = listOf(
            "2024-12-19", "2024-12-19T10:30:00Z", "192.168.1.1:8080", "192.168.100.200", "example.com/page2",
            "example.com/a/b?id=7", "#FF5733", "#fff", "report.final.pdf",
        )
        for (s in kept) {
            assertTrue(ClipHistoryRules.harmless(s), s)
            assertTrue(ClipHistoryRules.storable(s), s)
        }
        for (s in listOf("2024-12-19", "192.168.1.1:8080", "example.com/page2", "#FF5733")) assertTrue(ClipHistoryRules.plain(s), s)
        // harmless to the chip, but still under the history's own rules for one word: refused (passwords take these shapes)
        val refused = listOf(
            "Summer_2024", "Welcome_123", "P4ss_word9", "#Passw0rd", // identifier and hashtag shapes
            "v1.2.3", "1.10.2-beta1", "x86_64", "arm64_v8a", "Report_Final_v2.pdf", "@kaon_app99", "#Throwback2024", // limits
        )
        for (s in refused) {
            assertFalse(ClipHistoryRules.plain(s), s)
            assertTrue(ClipHistoryRules.looksPrivate(s), s)
            assertFalse(ClipHistoryRules.storable(s), s)
        }
        assertTrue(ClipHistoryRules.harmless("Summer_2024") && ClipHistoryRules.harmless("v1.2.3"), "harmless to the chip's rule only")
        // never digits alone, never a card
        for (s in listOf("48213907", "4821", "example.com/4111-1111-1111-1111", "BlueSky!Ocean", "MyP@ssword", "my_variable_name")) {
            assertFalse(ClipHistoryRules.storable(s), s)
        }
    }

    // ---- the format ----

    @Test
    fun theFormatKeepsEveryCharacterAndSkipsBrokenLines() {
        val clips = listOf(clip("two\nlines\tand a \\ tab\r", 5, 6, user = 10, pinned = true), clip("плюс 😀", 7, 0))
        val decoded = ClipHistoryFormat.decode(ClipHistoryFormat.encode(clips, listOf(42L)))
        assertEquals(clips.map { listOf(it.text, it.copiedAt, it.stamp, it.user, it.pinned) }, decoded.clips.map { listOf(it.text, it.copiedAt, it.stamp, it.user, it.pinned) })
        assertEquals(listOf(42L), decoded.gone)
        val broken = ClipHistoryFormat.HEADER + "\nC\tU\tx\t1\t0\tbad\nnonsense\nC\tU\t1\t2\tz\tbad user\nC\tU\t1\t2\t0\tgood\n"
        assertEquals(listOf("good"), ClipHistoryFormat.decode(broken.toByteArray()).clips.map { it.text })
        assertTrue(runCatching { ClipHistoryFormat.decode("hello".toByteArray()) }.isFailure)
    }

    // ---- what a look at the clipboard keeps ----

    /** One look in a field that is not private: whether the text was read (asked for), and the visit after it. */
    private fun look(c: ClipCapture, facts: ClipFacts, text: String, user: Int = 0): Boolean {
        val wanted = c.consider(facts, hour, user)
        if (wanted) c.take(if (facts.text) text else null)
        return wanted
    }

    @Test
    fun aRecentTextClipIsHeldForTheVisitWithItsOwnTimeAndReadOnce() {
        val c = ClipCapture { now }
        assertTrue(look(c, ClipFacts(now - 1_000, true, false), "hello there"))
        assertEquals(now - 1_000, c.visit.single().copiedAt)
        assertEquals("hello there", c.visit.single().text)
        assertFalse(look(c, ClipFacts(now - 1_000, true, false), "hello there"), "a clip seen once is not read again")
        assertEquals(1, c.visit.size)
    }

    @Test
    fun sensitiveOldOrNonTextClipsAreNeverReadNorKept() {
        val c = ClipCapture { now }
        assertFalse(look(c, ClipFacts(now - 1_000, true, true), "pass phrase words"))
        assertFalse(look(c, ClipFacts(now - hour, true, false), "old"))
        assertFalse(look(c, ClipFacts(now - 2_000, false, false), "picture"))
        assertTrue(look(c, ClipFacts(now - 3_000, true, false), "Tr0ub4dor&3"), "read, then found not storable")
        assertTrue(c.visit.isEmpty())
        // a sensitive clip stays refused
        assertFalse(look(c, ClipFacts(now - 1_000, true, false), "pass phrase words"))
    }

    @Test
    fun aPrivateFieldDropsTheVisitAndItsClipIsNeverKeptLater() {
        val c = ClipCapture { now }
        look(c, ClipFacts(now - 5_000, true, false), "my user name")
        val facts = ClipFacts(now - 1_000, true, false)
        look(c, facts, "my password words")
        assertEquals(2, c.visit.size)
        c.privateField(facts.stamp)
        assertTrue(c.visit.isEmpty(), "nothing of a visit in which a private field came is kept")
        assertFalse(look(c, facts, "my password words"))
        assertTrue(c.endVisit(facts.stamp).isEmpty())
    }

    @Test
    fun aVisitIsKeptWhenItEndsAndItsNewestClipAfterTheNextFieldStartsIfThatIsNotPrivate() {
        val c = ClipCapture { now }
        look(c, ClipFacts(now - 5_000, true, false), "first note")
        look(c, ClipFacts(now - 1_000, true, false), "second note")
        assertEquals(listOf("first note"), c.endVisit(now - 1_000).map { it.text }, "the one the newest replaced: now")
        assertEquals(listOf("second note"), c.visit.map { it.text }, "the newest waits in memory, offered in the panel")
        assertEquals("second note", c.openStart()?.text, "a field that is not private starts: kept now")
        assertTrue(c.visit.isEmpty())
        assertEquals(now - 1_000, c.privateStart(), "a private field next: the clip kept that way may be on the clipboard: forgotten")
        assertEquals(0L, c.privateStart())
        look(c, ClipFacts(now - 900, true, false), "third note")
        look(c, ClipFacts(now - 800, true, false), "cleared soon")
        // the clipboard was cleared (a password manager's timer): the newest is dropped; the one it replaced is kept
        assertEquals(listOf("third note"), c.endVisit(null).map { it.text })
        assertTrue(c.visit.isEmpty())
        look(c, ClipFacts(now - 700, true, false), "replaced")
        assertTrue(c.endVisit(now - 1).isEmpty(), "something else is on the clipboard now")
    }

    @Test
    fun theNewestOfAVisitIsDroppedWhenThePasswordBoxStartsWithoutTheKeyboard() {
        val c = ClipCapture { now }
        val f = ClipFacts(now - 1_000, true, false)
        look(c, f, "BlueSky Ocean seven")
        assertTrue(c.endVisit(f.stamp).isEmpty())
        assertEquals(0L, c.privateStart(), "nothing was kept: nothing to forget")
        assertTrue(c.visit.isEmpty(), "dropped")
        assertFalse(look(c, f, "BlueSky Ocean seven"), "and never taken again")
        assertEquals(null, c.openStart())
        // a newer copy seen means the kept one left the clipboard: a private start forgets nothing
        look(c, ClipFacts(now - 500, true, false), "a note")
        c.endVisit(now - 500)
        c.openStart()
        look(c, ClipFacts(now - 100, true, false), "a newer note")
        assertEquals(0L, c.privateStart())
    }

    @Test
    fun deletedOrClearedVisitClipsDoNotComeBack() {
        val c = ClipCapture { now }
        val f = ClipFacts(now - 1_000, true, false)
        look(c, f, "a note")
        c.drop(c.visit.single())
        assertTrue(c.visit.isEmpty())
        assertFalse(look(c, f, "a note"))
        look(c, ClipFacts(now - 900, true, false), "another")
        c.drop(null)
        assertTrue(c.visit.isEmpty())
        look(c, ClipFacts(now - 800, true, false), "work note", user = 10)
        assertEquals(10, c.visit.single().user, "tagged with the field's user")
    }

    // ---- the store ----

    private val direct = java.util.concurrent.Executor { it.run() }
    private var enabled = true
    private val sealer: Sealer by lazy { EnvelopeSealer(MemoryMasterKey(), File(tmp.root, "vault.key")) }
    private val file get() = File(tmp.root, "no_backup/clipboard/history.sealed")

    private fun store(s: Sealer = sealer) = ClipboardHistoryStore({ file }, { s }, { enabled }, { it.run() }, direct) { now }

    private fun ClipboardHistoryStore.add(text: String, at: Long, stamp: Long) = keep(listOf(clip(text, at, stamp)), hour)

    @Test
    fun theFileIsEncryptedAtRestAndReadBack() {
        val st = store()
        st.add("meet at the station", now - 1_000, 11)
        st.add("second note", now - 500, 12)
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
        file.writeText(ClipHistoryFormat.HEADER + "\nC\tU\t${now}\t1\t0\tplanted\n")
        val third = store()
        third.refresh(hour)
        assertTrue(third.clips.isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun expiryIsCheckedLazilyAndPinnedClipsSurviveIt() {
        val st = store()
        st.add("note", now - 1_000, 1)
        st.add("pin me", now - 900, 2)
        st.setPinned(st.clips.first { it.text == "pin me" }, true, hour)
        now += 2 * hour
        // nothing on a timer: the list changes when the panel opens or a field starts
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
    fun hidingTheKeyboardTakesExpiredClipsOutOfTheFile() {
        val st = store()
        st.add("note", now - 1_000, 1)
        assertTrue(file.exists())
        now += 2 * hour
        st.release(hour)
        assertFalse(file.exists(), "expired at the hide: the file goes (nothing else in it)")
    }

    @Test
    fun deletedClearedAndPrivateFieldClipsDoNotComeBack() {
        val st = store()
        st.add("one", now - 3, 1)
        st.add("two", now - 2, 2)
        st.add("three", now - 1, 3)
        st.setPinned(st.clips.first { it.text == "three" }, true, hour)
        st.remove(st.clips.first { it.text == "one" })
        st.add("one", now - 3, 1) // the same clip seen again (after a restart of the keyboard)
        assertFalse(st.clips.any { it.text == "one" })
        st.clearUnpinned()
        assertEquals(listOf("three"), st.clips.map { it.text }, "Clear all keeps the pinned clips")
        st.add("two", now - 2, 2)
        assertEquals(listOf("three"), st.clips.map { it.text })
        st.add("four", now, 4)
        st.forgetStamp(4)
        assertEquals(listOf("three"), st.clips.map { it.text })
        // and all of that is remembered in the file
        val again = store()
        again.add("four", now, 4)
        assertEquals(listOf("three"), again.clips.map { it.text })
    }

    @Test
    fun anOlderCopyOfAClipStillFindsIt() {
        val st = store()
        st.add("note", now - 3, 1)
        val shown = st.clips.single()
        st.setPinned(shown, true, hour) // the panel's copy is now stale
        st.remove(shown)
        assertTrue(st.clips.isEmpty(), "matched by its time stamp, text and user, not as the same object")
        // pinning a clip of the visit (not kept yet) keeps it
        st.setPinned(clip("visit clip", now, 9), true, hour)
        assertTrue(st.clips.single().pinned)
    }

    @Test
    fun atMostTenArePinned() {
        val st = store()
        for (i in 1..ClipHistoryRules.MAX_PINNED + 1) st.add("clip $i", now - i, i.toLong())
        var refused = 0
        for (c in st.clips.toList()) st.setPinned(c, true, hour) { refused++ }
        assertEquals(ClipHistoryRules.MAX_PINNED, st.clips.count { it.pinned })
        assertEquals(1, refused)
    }

    @Test
    fun switchedOffEverythingIsDeletedAndNothingIsKept() {
        val st = store()
        st.add("note", now - 1, 1)
        assertTrue(file.exists())
        enabled = false
        st.deleteAll()
        assertFalse(file.exists())
        assertFalse(file.parentFile!!.exists(), "nor its folder")
        assertTrue(st.clips.isEmpty())
        st.add("another", now, 2)
        assertFalse(file.exists(), "nothing is written while off")
        assertTrue(st.clips.isEmpty())
        // a file left from before (the switch went off while the keyboard was not running) is deleted when looked at
        enabled = true
        store().add("x note", now, 3)
        assertTrue(file.exists())
        enabled = false
        store().refresh(hour)
        assertFalse(file.exists())
    }

    @Test
    fun aFileThatCannotBeOpenedNowIsNeverWrittenOver() {
        store().add("precious", now - 1, 1)
        val before = file.readBytes()
        val failing = object : Sealer {
            override fun seal(plain: ByteArray, label: String): ByteArray = throw VaultUnavailable("no")
            override fun open(sealed: ByteArray, label: String): ByteArray = throw VaultUnavailable("no")
        }
        val st = store(failing)
        st.add("new", now, 2)
        st.release(hour)
        assertContentEquals(before, file.readBytes())
        val back = store()
        back.refresh(hour)
        assertEquals(listOf("precious"), back.clips.map { it.text })
    }

    @Test
    fun releaseForgetsTheClipsInMemory() {
        val st = store()
        st.add("note", now - 1, 1)
        assertTrue(st.ready)
        st.release(hour)
        assertTrue(st.clips.isEmpty())
        assertFalse(st.ready)
        st.refresh(hour)
        assertEquals(listOf("note"), st.clips.map { it.text })
    }
}
