package io.github.namanwtf.kaon.shortcuts

import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.ime.ImportCount
import io.github.namanwtf.kaon.ime.KaonLearnedDataActions
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.ime.PredictionTestSupport.ManualScheduler
import io.github.namanwtf.kaon.ime.SettingsLearnedDataActions
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.ui.state.DataActionResult
import io.github.namanwtf.kaon.vault.FakeSealer
import io.github.namanwtf.kaon.vault.SealedFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The user's own words and shortcuts go into the existing export of learned words and come back with its import, at the end of
 * the backup, where Kaon 0.1.13 never looks: its backups still import, and it can still import the new ones.
 */
class OwnWordsBackupTest {
    /** The English text of a string resource, read from the source (this test runs without Android). */
    private fun string(name: String): String =
        Regex("<string name=\"$name\">(.*?)</string>").find(File("src/main/res/values/strings_shortcuts.xml").readText())!!.groupValues[1]

    private val sealer = FakeSealer()

    private inner class Phone {
        val dir: File = PredictionTestSupport.tempDir()
        val words = UserDictionaryStore(dir, ManualScheduler(), 30_000L, sealer = sealer)
        private val sealed = SealedFile(sealer, OwnWordsStore.LABEL, OwnWords.HEADER)
        val own = OwnWordsStore(dir, readBytes = sealed::read, writeBytes = sealed::write, deleted = sealed::deleted, scheduler = ManualScheduler())
        val actions = KaonLearnedDataActions(words, null, own)

        fun backup(): ByteArray = ByteArrayOutputStream().also { actions.exportTo(it) }.toByteArray()
    }

    private val omw = TextShortcut("omw", "On my way!")

    private fun Phone.learn(word: String) {
        words.dictionary("en").learnPick(word, false)
        words.changed("en")
    }

    /** Puts a file of own words a newer Kaon wrote on this phone: this version can never read it. */
    private fun Phone.newerOwnFile() {
        SealedFile(sealer, OwnWordsStore.LABEL, "KAON-OWN 2").write(File(dir, OwnWordsStore.FILE_NAME), "KAON-OWN 2\nX\tnew\n".toByteArray())
    }

    @Test
    fun anImportOntoAnUnreadableFileAddsTheLearnedWordsAndSaysWhatItLeftOut() {
        val a = Phone()
        a.learn("zorblax")
        a.own.update { it.withShortcut(omw) }
        val bytes = a.backup()
        val b = Phone()
        b.newerOwnFile()
        val before = File(b.dir, OwnWordsStore.FILE_NAME).readBytes()
        val count = b.actions.importCounted(ByteArrayInputStream(bytes))
        assertEquals(ImportCount(words = 1, ownUnreadable = true), count)
        assertEquals(listOf("zorblax"), b.words.dictionary("en").learnedWords(), "the learned words are imported")
        assertTrue(before.contentEquals(File(b.dir, OwnWordsStore.FILE_NAME).readBytes()), "the file is left as it is")
        assertEquals("1 word", SettingsLearnedDataActions.importMessage(count))
        // as the settings say it, on another phone in the same state
        val c = Phone()
        c.newerOwnFile()
        val r = SettingsLearnedDataActions(c.actions).import(ByteArrayInputStream(bytes))
        assertEquals(DataActionResult.Done("1 word", notice = R.string.ui_own_import_not_added), r)
        val notice = string("ui_own_import_not_added")
        assertTrue(notice.contains("update it first"), "someone back on an older Kaon is told to update, not to delete: $notice")
        assertFalse(notice.contains("Delete all"), notice)
    }

    @Test
    fun anExportFromAnUnreadableFileKeepsTheRestAndSaysTheyWereLeftOut() {
        val a = Phone()
        a.learn("zorblax")
        a.newerOwnFile()
        val out = ByteArrayOutputStream()
        val r = SettingsLearnedDataActions(a.actions).export(out)
        assertEquals(DataActionResult.Done(notice = R.string.ui_own_export_left_out), r)
        assertTrue(string("ui_own_export_left_out").contains("left out"))
        val bytes = out.toByteArray()
        assertFalse(String(bytes.copyOfRange(maxOf(0, bytes.size - 8), bytes.size), Charsets.US_ASCII) == "KAONOWN1")
        val b = Phone()
        assertEquals(1, b.actions.importCounted(ByteArrayInputStream(bytes)).words)
        // and a readable one says nothing more
        val c = Phone()
        c.own.update { it.withShortcut(omw) }
        assertEquals(DataActionResult.Done(), SettingsLearnedDataActions(c.actions).export(ByteArrayOutputStream()))
    }

    @Test
    fun theExportHoldsThemAndTheImportBringsThemBack() {
        val a = Phone()
        a.learn("zorblax")
        a.own.update { it.withShortcut(omw).withShortcut(TextShortcut("mfg", "Mit freundlichen Grüßen", "de")).withWord(OwnWord("Kaonish")) }
        val bytes = a.backup()
        assertTrue(String(bytes.copyOfRange(bytes.size - 8, bytes.size), Charsets.US_ASCII) == "KAONOWN1")
        val b = Phone()
        val count = b.actions.importCounted(ByteArrayInputStream(bytes))
        assertEquals(ImportCount(words = 1, ownWords = 1, shortcuts = 2), count)
        assertEquals(a.own.read(), b.own.read())
        assertEquals(listOf("zorblax"), b.words.dictionary("en").learnedWords())
        // importing it again adds nothing new
        assertEquals(ImportCount(0, 0, 0), b.actions.importCounted(ByteArrayInputStream(bytes)))
    }

    @Test
    fun withoutOwnWordsTheBackupIsExactlyAsBefore() {
        val a = Phone()
        a.learn("zorblax")
        val withActions = a.backup()
        val plain = ByteArrayOutputStream().also { a.words.exportTo(it) }.toByteArray()
        assertTrue(plain.contentEquals(withActions))
    }

    @Test
    fun theLearnedWordsOfANewBackupStillImportWhereOnlyTheLearnedWordsAreRead() {
        // what Kaon 0.1.13 does with a backup: the learned-words store alone reads it
        val a = Phone()
        a.learn("zorblax")
        a.own.update { it.withShortcut(omw) }
        val old = UserDictionaryStore(PredictionTestSupport.tempDir(), ManualScheduler(), 30_000L)
        assertEquals(1, old.importFrom(ByteArrayInputStream(a.backup())))
        assertEquals(listOf("zorblax"), old.dictionary("en").learnedWords())
    }

    @Test
    fun anOldBackupBringsNoOwnWordsAndChangesNoneOfThem() {
        val a = Phone()
        a.learn("zorblax")
        val old = ByteArrayOutputStream().also { a.words.exportTo(it) }.toByteArray()
        val b = Phone()
        b.own.update { it.withWord(OwnWord("Kaonish")) }
        assertEquals(ImportCount(words = 1), b.actions.importCounted(ByteArrayInputStream(old)))
        assertEquals(listOf(OwnWord("Kaonish")), b.own.read().words)
    }

    @Test
    fun aDamagedEndChangesNothing() {
        val a = Phone()
        a.learn("zorblax")
        a.own.update { it.withShortcut(omw) }
        val bytes = a.backup()
        // the length claims more than the backup holds
        val broken = bytes.copyOf()
        java.nio.ByteBuffer.wrap(broken, broken.size - 12, 4).putInt(bytes.size * 2)
        val b = Phone()
        assertFailsWith<IllegalArgumentException> { b.actions.importCounted(ByteArrayInputStream(broken)) }
        assertEquals(OwnWords.EMPTY, b.own.read())
        assertEquals(emptyList(), b.words.dictionary("en").learnedWords())
        // own words that are not this format at all
        val foreign = bytes.copyOf()
        val start = bytes.size - 12 - a.own.read().serialize().size
        foreign[start] = 'X'.code.toByte()
        assertFailsWith<IllegalArgumentException> { b.actions.importCounted(ByteArrayInputStream(foreign)) }
        assertEquals(emptyList(), b.words.dictionary("en").learnedWords())
    }

    @Test
    fun deletingTheLearnedWordsLeavesTheUsersOwn() {
        val a = Phone()
        a.learn("zorblax")
        a.own.update { it.withShortcut(omw) }
        a.actions.clearAll()
        assertEquals(listOf(omw), a.own.read().shortcuts)
        a.actions.clearOwnWords()
        assertEquals(OwnWords.EMPTY, a.own.read())
        assertFalse(File(a.dir, OwnWordsStore.FILE_NAME).exists())
    }

    @Test
    fun theSettingsSayWhatAnImportBrought() {
        assertEquals("12 words", SettingsLearnedDataActions.importMessage(ImportCount(12)))
        assertEquals("0 words", SettingsLearnedDataActions.importMessage(ImportCount(0)))
        assertEquals("1 word", SettingsLearnedDataActions.importMessage(ImportCount(1)))
        assertEquals("5 words, 1 shortcut", SettingsLearnedDataActions.importMessage(ImportCount(3, ownWords = 2, shortcuts = 1)))
        assertEquals("3 shortcuts", SettingsLearnedDataActions.importMessage(ImportCount(0, shortcuts = 3)))
        val a = Phone()
        val settings = SettingsLearnedDataActions(a.actions)
        assertEquals(DataActionResult.Done(), settings.changeOwnWords { it.withShortcut(omw) })
        assertEquals(listOf(omw), settings.ownWords()?.shortcuts)
        assertEquals(DataActionResult.Done(), settings.clearOwnWords())
        assertEquals(OwnWords.EMPTY, settings.ownWords())
    }
}
