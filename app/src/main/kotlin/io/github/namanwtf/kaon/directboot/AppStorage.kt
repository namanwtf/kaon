package io.github.namanwtf.kaon.directboot

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import android.util.Log
import io.github.namanwtf.kaon.BuildConfig
import java.io.File

/**
 * The one door to the app's own storage. Every preferences file and folder of Kaon is opened through here, and nowhere else
 * (`AppStorageGateTest` fails the build when code in `app/src/main` opens one another way), so what the keyboard may touch
 * before the first unlock after a restart is decided in one place.
 *
 * Android keeps two kinds of app storage:
 *  - **credential-encrypted** storage (the normal `shared_prefs`, `files`, `no_backup` and `cache` folders): its key is
 *    derived from the user's PIN, pattern or password, so nothing in it can be read or written after a restart until the
 *    user unlocks the phone once. Everything Kaon keeps is there: the settings, the learned words (sealed again with a
 *    Keystore key, see docs/PRIVACY.md), personal details, own words and shortcuts, how you type, recent emoji, typing stats,
 *    the photo of the photo theme, voice typing's speech model.
 *  - **device-protected** storage, readable as soon as the phone has started. Kaon keeps one small file there,
 *    [BeforeUnlock.FILE_NAME]: a copy of the keyboard's look and layout settings, nothing else ([BeforeUnlock]).
 *
 * The keyboard service is the only part of Kaon that runs before the first unlock (it is `directBootAware`; the settings,
 * onboarding and voice setup screens are not). Before the unlock it opens nothing here but [deviceProtectedPrefs]; see
 * `KaonInputMethodService` and docs/PRIVACY.md, "Before the first unlock".
 *
 * Asking for credential-encrypted storage before the unlock is a bug. Android itself throws for a preferences file then; the
 * folders would only fail later and quietly, and a store opened then would keep an empty copy in memory that it might write
 * over the real file after the unlock. So the door refuses:
 *  - in debug builds and in the unit tests ([strict]): with [LockedStorageException], so that the mistake shows at once;
 *  - in release builds: with something harmless, so that the keyboard keeps working on the lock screen (a crash there could
 *    leave a phone with a password lock that nobody can type into): a preferences file that lives in memory only and starts
 *    empty, and a folder that can be neither read nor created ([UNREACHABLE]). Nothing is read and nothing is ever written,
 *    and a store that got them stays empty until the process ends instead of writing over the real data later.
 * Each refusal is noted in [lockedAccesses] and in the log either way.
 */
object AppStorage {
    /** Throw when credential-encrypted storage is asked for before the first unlock (debug builds and tests; see the class). */
    @Volatile
    var strict: Boolean = BuildConfig.DEBUG

    /** A folder no app can read or create (a path under a file): what a release build gets for a folder before the unlock. */
    val UNREACHABLE: File = File("/dev/null/kaon-before-first-unlock")

    /** True once the user was seen unlocked: it stays so for the life of the process (a restart is a new process). */
    @Volatile
    private var unlockedSeen = false

    private val refused = ArrayList<String>()

    /** What asked for credential-encrypted storage before the first unlock in this process (what, and which file or folder). */
    val lockedAccesses: List<String> get() = synchronized(refused) { refused.toList() }

    /**
     * Whether the user has unlocked the phone since it started (Android's `UserManager.isUserUnlocked`): the credential-encrypted
     * storage can be used. A phone without a lock is unlocked as soon as it has started.
     */
    fun isUnlocked(context: Context): Boolean {
        if (unlockedSeen) return true
        // no answer (no user manager, or it fails) counts as locked, and is asked again next time: refusing the storage for a
        // moment is safe, opening it before the unlock is not
        val unlocked = try {
            (context.applicationContext ?: context).getSystemService(UserManager::class.java)?.isUserUnlocked ?: false
        } catch (_: RuntimeException) {
            false
        }
        if (unlocked) unlockedSeen = true
        return unlocked
    }

    /** A preferences file in credential-encrypted storage (every preferences file of Kaon but [BeforeUnlock]'s). */
    fun prefs(context: Context, name: String): SharedPreferences {
        val app = context.applicationContext ?: context
        if (!isUnlocked(app)) {
            refuse("preferences $name")
            return MemoryPreferences()
        }
        return app.getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    /** The app's private files folder (credential-encrypted): the learned data lives in `learned/` under it. */
    fun filesDir(context: Context): File = folder(context, "files") { it.filesDir }

    /** The app's no-backup folder (credential-encrypted): the photo theme's picture and voice typing's speech model. */
    fun noBackupFilesDir(context: Context): File = folder(context, "no_backup") { it.noBackupFilesDir }

    /** The app's cache folder (credential-encrypted): downloaded updates, and which emoji the phone can draw. */
    fun cacheDir(context: Context): File = folder(context, "cache") { it.cacheDir }

    /**
     * A preferences file in device-protected storage, readable before the first unlock. Only [BeforeUnlock] keeps one, and
     * only what it lists; nothing else may be put here.
     */
    internal fun deviceProtectedPrefs(context: Context, name: String): SharedPreferences {
        val app = context.applicationContext ?: context
        return app.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    private inline fun folder(context: Context, what: String, dir: (Context) -> File): File {
        val app = context.applicationContext ?: context
        if (!isUnlocked(app)) {
            refuse("folder $what")
            return UNREACHABLE
        }
        return dir(app)
    }

    private fun refuse(what: String) {
        val where = Throwable().stackTrace.firstOrNull { it.className != AppStorage::class.java.name }
        val note = "$what asked for before the first unlock" + (where?.let { " by ${it.className}.${it.methodName}" } ?: "")
        synchronized(refused) { refused += note }
        runCatching { Log.e(TAG, note) }
        if (strict) throw LockedStorageException(note)
    }

    /** Tests: forget that the user was seen unlocked, and what was refused (the next [isUnlocked] asks Android again). */
    internal fun resetForTests() {
        unlockedSeen = false
        synchronized(refused) { refused.clear() }
    }

    private const val TAG = "KaonStorage"
}

/** Credential-encrypted storage was asked for before the first unlock after a restart (see [AppStorage]). */
class LockedStorageException(message: String) : IllegalStateException(message)
