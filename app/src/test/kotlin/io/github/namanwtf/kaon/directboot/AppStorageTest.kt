package io.github.namanwtf.kaon.directboot

import android.app.Application
import android.content.Context
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.ui.repoRoot
import io.github.namanwtf.kaon.ui.withoutKotlinComments
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The one door to the app's storage ([AppStorage]): every preferences file and folder of the app goes through it, and before
 * the first unlock after a restart it opens none of the credential-encrypted ones (StrictMode-like: debug builds and tests
 * throw, release builds get something that reads nothing and keeps nothing).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppStorageTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val strictBefore = AppStorage.strict

    @Before
    fun setUp() {
        AppStorage.resetForTests()
    }

    @After
    fun tearDown() {
        locked(false)
        AppStorage.strict = strictBefore
        AppStorage.resetForTests()
    }

    private fun locked(on: Boolean) {
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(!on)
        AppStorage.resetForTests()
    }

    @Test
    fun afterTheUnlockEverythingIsTheAppsOwnStorageAsBefore() {
        assertTrue(AppStorage.isUnlocked(app))
        AppStorage.prefs(app, "kaon_test").edit().putString("a", "b").commit()
        assertEquals("b", app.getSharedPreferences("kaon_test", Context.MODE_PRIVATE).getString("a", null), "the same file as before")
        assertEquals(app.filesDir, AppStorage.filesDir(app))
        assertEquals(app.noBackupFilesDir, AppStorage.noBackupFilesDir(app))
        assertEquals(app.cacheDir, AppStorage.cacheDir(app))
        assertEquals(emptyList(), AppStorage.lockedAccesses)
    }

    @Test
    fun beforeTheUnlockADebugBuildOrATestThrowsForAnyCredentialEncryptedFileOrFolder() {
        AppStorage.strict = true
        locked(true)
        assertFalse(AppStorage.isUnlocked(app))
        assertFailsWith<LockedStorageException> { AppStorage.prefs(app, "kaon_prefs") }
        assertFailsWith<LockedStorageException> { AppStorage.filesDir(app) }
        assertFailsWith<LockedStorageException> { AppStorage.noBackupFilesDir(app) }
        assertFailsWith<LockedStorageException> { AppStorage.cacheDir(app) }
        assertEquals(4, AppStorage.lockedAccesses.size, AppStorage.lockedAccesses.toString())
        assertTrue(AppStorage.lockedAccesses[0].contains("kaon_prefs"), AppStorage.lockedAccesses[0])
        // the stores and the settings that go through the door refuse as well
        assertFailsWith<LockedStorageException> { io.github.namanwtf.kaon.settings.KaonPrefs.from(app) }
    }

    @Test
    fun beforeTheUnlockAReleaseBuildGetsSomethingThatReadsAndKeepsNothing() {
        app.getSharedPreferences("kaon_prefs", Context.MODE_PRIVATE).edit().putString("theme_mode", "dark").commit()
        AppStorage.strict = false
        locked(true)
        val p = AppStorage.prefs(app, "kaon_prefs")
        assertTrue(p is MemoryPreferences, "a file in memory")
        assertEquals(null, p.getString("theme_mode", null), "nothing of the real file is read")
        p.edit().putString("theme_mode", "light").commit()
        locked(false)
        assertEquals("dark", app.getSharedPreferences("kaon_prefs", Context.MODE_PRIVATE).getString("theme_mode", null), "nor written")
        locked(true)
        val dir = AppStorage.filesDir(app)
        assertEquals(AppStorage.UNREACHABLE, dir)
        assertFalse(File(dir, "learned").mkdirs(), "a folder that cannot be created")
        assertFalse(File(dir, "learned/x").exists())
        assertEquals(AppStorage.UNREACHABLE, AppStorage.noBackupFilesDir(app))
        assertEquals(AppStorage.UNREACHABLE, AppStorage.cacheDir(app))
        assertEquals(3, AppStorage.lockedAccesses.size, "each refusal is noted (the list starts again with locked(), as at a restart)")
    }

    @Test
    fun theDeviceProtectedFileIsReadableBeforeTheUnlock() {
        AppStorage.strict = true
        locked(true)
        AppStorage.deviceProtectedPrefs(app, BeforeUnlock.FILE_NAME).edit().putBoolean("x", true).commit()
        assertTrue(AppStorage.deviceProtectedPrefs(app, BeforeUnlock.FILE_NAME).getBoolean("x", false))
        assertEquals(emptyList(), AppStorage.lockedAccesses)
        locked(false)
        // and it is not the credential-encrypted file of the same name
        assertFalse(app.getSharedPreferences(BeforeUnlock.FILE_NAME, Context.MODE_PRIVATE).contains("x"))
    }

    @Test
    fun onceUnlockedItStaysUnlockedForTheProcess() {
        assertTrue(AppStorage.isUnlocked(app))
        // (a phone is never locked again in this sense until it restarts, which is a new process)
        shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(false)
        assertTrue(AppStorage.isUnlocked(app))
    }

    /** A context whose user manager is missing, or fails. */
    private fun noAnswer(fails: Boolean) = object : android.content.ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = when {
            name != Context.USER_SERVICE -> super.getSystemService(name)
            fails -> throw IllegalStateException("no user manager here")
            else -> null
        }
    }

    @Test
    fun noAnswerAboutTheUnlockCountsAsLockedAndIsAskedAgain() {
        AppStorage.strict = true
        locked(false)
        for (fails in listOf(false, true)) {
            assertFalse(AppStorage.isUnlocked(noAnswer(fails)), "fails=$fails: refusing the storage for a moment is safe, opening it before the unlock is not")
        }
        assertTrue(AppStorage.isUnlocked(app), "not kept: the real answer is asked for next time")
    }

    @Test
    fun aStoreMadeBeforeTheUnlockIsNeverKeptForTheProcess() {
        AppStorage.strict = false // a release build: before the unlock the stores get a file in memory or a folder that cannot exist
        val stats = { io.github.namanwtf.kaon.stats.TypingStats.get(app) }
        val touch = { io.github.namanwtf.kaon.keyboard.touch.TouchModelStore.get(app) }
        val own = { io.github.namanwtf.kaon.shortcuts.OwnWordsStore.get(app) }
        val guard = { io.github.namanwtf.kaon.ime.swipe.NeuralGuards.get(app) }
        fun forget() {
            io.github.namanwtf.kaon.stats.TypingStats.replaceForTests(null)
            io.github.namanwtf.kaon.keyboard.touch.TouchModelStore.replaceForTests(null)
            io.github.namanwtf.kaon.shortcuts.OwnWordsStore.replaceForTests(null)
            io.github.namanwtf.kaon.ime.swipe.NeuralGuards.install(null)
        }
        forget()
        try {
            locked(true)
            val before = listOf(stats(), touch(), own(), guard())
            val again = listOf(stats(), touch(), own(), guard())
            for (i in before.indices) assertTrue(before[i] !== again[i], "made again each time before the unlock: ${before[i]}")
            assertTrue(AppStorage.lockedAccesses.isNotEmpty(), "they were refused the real storage")
            // the swipe words on a learned store that is not kept (no epoch of its own): a fresh epoch, never a crash
            assertNotNull(io.github.namanwtf.kaon.ime.KaonPrediction.swipeWordSource(app))
            locked(false)
            val after = listOf(stats(), touch(), own(), guard())
            for (i in before.indices) assertTrue(after[i] !== before[i] && after[i] !== again[i], "after the unlock a store on the real storage: ${after[i]}")
            assertEquals(after.map { System.identityHashCode(it) }, listOf(stats(), touch(), own(), guard()).map { System.identityHashCode(it) }, "and that one is kept")
        } finally {
            forget()
        }
    }

    /**
     * Nothing in the app opens its storage but through the door: no preferences file, no folder of the app, no database, no
     * other way to the storage, in the main sources (Kotlin and Java, comments aside) of every module that goes into Kaon's
     * APK. So what may run before the first unlock is decided in [AppStorage] alone. The one module left out is `:voice`, the
     * older Kaon Voice add-on: a separate app with its own storage, never direct boot aware.
     */
    @Test
    fun noCodeOpensTheAppsStorageButThroughTheDoor() {
        val forbidden = listOf(
            "getSharedPreferences(", "deleteSharedPreferences(", "moveSharedPreferencesFrom(", "PreferenceManager",
            ".filesDir", "getFilesDir(", ".noBackupFilesDir", "getNoBackupFilesDir(", ".cacheDir", "getCacheDir(",
            ".codeCacheDir", ".dataDir", "getDataDir(", "getDir(", "getDatabasePath(", "openOrCreateDatabase(", "databaseList(",
            "openFileInput(", "openFileOutput(", "getFileStreamPath(", "fileList(", "deleteFile(", "getExternalFilesDir(",
            ".externalCacheDir", "getExternalCacheDir(", "createDeviceProtectedStorageContext(", "createCredentialProtectedStorageContext(",
            "/data/data/", "/data/user/",
        )
        val root = repoRoot()
        val separateApps = setOf("voice")
        val mains = root.listFiles()!!.filter { File(it, "src/main").isDirectory && it.name !in separateApps }.map { File(it, "src/main") }
        assertTrue(mains.map { it.parentFile.parentFile.name }.containsAll(listOf("app", "prediction", "swipe", "gestures", "updater", "voiceclient", "voiceengine", "voicecleanup")), "$mains")
        val door = File(root, "app/src/main/kotlin/io/github/namanwtf/kaon/directboot/AppStorage.kt")
        assertTrue(door.isFile)
        val found = ArrayList<String>()
        var scanned = 0
        mains.flatMap { it.walkTopDown().toList() }.filter { it.isFile && (it.name.endsWith(".kt") || it.name.endsWith(".java")) && it != door }.forEach { f ->
            scanned++
            withoutKotlinComments(f.readText()).lines().forEachIndexed { i, raw ->
                val line = raw.replace(Regex("AppStorage\\.\\w+"), "AppStorage") // (the door's own functions have the same names)
                for (token in forbidden) if (line.contains(token)) found += "${f.relativeTo(root)}:${i + 1}: $token"
            }
        }
        assertTrue(scanned > 250, "only $scanned sources scanned")
        assertEquals(emptyList(), found, "open the app's storage through AppStorage (directboot/AppStorage.kt) only")
    }
}
