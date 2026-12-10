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

    /**
     * Nothing in the app opens its storage but through the door: no preferences file, no folder of the app, no database, no
     * other way to the storage, anywhere in app/src/main (comments aside). So what may run before the first unlock is decided
     * in [AppStorage] alone.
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
        val root = File(repoRoot(), "app/src/main/kotlin")
        assertTrue(root.isDirectory, root.path)
        val door = File(root, "io/github/namanwtf/kaon/directboot/AppStorage.kt")
        assertTrue(door.isFile)
        val found = ArrayList<String>()
        root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && it != door }.forEach { f ->
            withoutKotlinComments(f.readText()).lines().forEachIndexed { i, raw ->
                val line = raw.replace(Regex("AppStorage\\.\\w+"), "AppStorage") // (the door's own functions have the same names)
                for (token in forbidden) if (line.contains(token)) found += "${f.relativeTo(root)}:${i + 1}: $token"
            }
        }
        assertEquals(emptyList(), found, "open the app's storage through AppStorage (directboot/AppStorage.kt) only")
    }
}
