package io.github.namanwtf.kaon.shortcuts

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
