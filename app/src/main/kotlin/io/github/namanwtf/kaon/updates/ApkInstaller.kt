package io.github.namanwtf.kaon.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.UpdateTarget
import io.github.namanwtf.kaon.updater.VerifiedApk
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

/** What Android's installer reports back for a session this app started. */
sealed interface InstallEvent {
    /** Android wants the user to confirm: [confirm] is the installer's own screen. */
    data class NeedsConfirmation(val confirm: Intent) : InstallEvent
    data object Success : InstallEvent

    /** The user said no in the installer. */
    data object Aborted : InstallEvent
    data class Failed(val message: String?) : InstallEvent
}

/** The system's installer, behind an interface so the controller can be tested without one. */
interface InstallerGateway {
    /** False until the user has allowed "Install unknown apps" for Kaon. */
    fun canInstall(): Boolean

    /** The system settings screen where that is allowed; null if there is none. */
    fun permissionScreen(): Intent?

    /**
     * Hands [apk] to the installer; later [onEvent] is called (on the main thread) with what the installer says. May throw; it
     * throws [UpdateException] (CHECKSUM_MISMATCH) if the file is not the one that was verified, and
     * [java.util.concurrent.CancellationException] if [cancelled] became true before the session was committed (it is asked
     * right after the session is created and again before the commit, so a [cancel] that came too early to see the session
     * cannot let it through). Blocks while the file is copied.
     */
    fun install(apk: VerifiedApk, cancelled: () -> Boolean, onEvent: (InstallEvent) -> Unit)

    /**
     * Abandons the open session, if there is one, and stops listening for its result. Safe to call from another thread. The
     * caller must make its [install]'s `cancelled` return true BEFORE calling this: that is what stops a session that is
     * just being created.
     */
    fun cancel()

    /** Opens the installer's confirmation screen. */
    fun openConfirmation(confirm: Intent): Boolean
}

/**
 * Copies [file] to [out] and checks, on the very bytes that went through, that their SHA-256 is [expectedSha256]. The copy is
 * how the installer step guarantees that what Android installs is what the download step verified: a file that was replaced
 * or changed on disk in between (or truncated) does not match, and [UpdateException] (CHECKSUM_MISMATCH) is thrown before
 * anything is committed. Returns the number of bytes copied.
 */
fun copyVerified(file: File, out: OutputStream, expectedSha256: String): Long {
    val digest = MessageDigest.getInstance("SHA-256")
    var total = 0L
    file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
            out.write(buf, 0, n)
            total += n
        }
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    if (!actual.equals(expectedSha256, ignoreCase = true)) {
        throw UpdateException(ErrorKind.CHECKSUM_MISMATCH, "the file changed after it was checked")
    }
    return total
}

/** The ids of the open sessions [own] (id to the package each was created for) that belong to [sessionPackage]; the rest are left alone. */
internal fun sessionsToAbandon(own: List<Pair<Int, String?>>, sessionPackage: String): List<Int> =
    own.filter { it.second == sessionPackage }.map { it.first }

/** The action the installer's result comes back on: one for the keyboard's update, one for the add-on's, so the two never hear each other's answer. */
internal fun resultAction(appPackage: String, target: UpdateTarget): String =
    appPackage + if (target.versionedByRelease) ".UPDATE_INSTALL_STATUS" else ".ADDON_INSTALL_STATUS"

/** The few PackageInstaller session calls [runInstallSession] needs, so that its ordering can be tested without a device. */
interface SessionOps {
    fun create(): Int
    fun write(id: Int, copy: (OutputStream) -> Unit)
    fun commit(id: Int)
    fun abandon(id: Int)
}

/**
 * Creates a session, copies the verified file into it and commits it, giving up (abandoning the session, throwing
 * [java.util.concurrent.CancellationException]) if [cancelled] is true right after the session exists or just before the
 * commit. [stored] is told the session id the moment it exists, which is what a concurrent cancel abandons; because the
 * caller sets its cancelled flag before it cancels, either the cancel sees the id and abandons it, or this function sees the
 * flag, whichever comes second, so a dismiss is noticed before the commit. A dismiss that lands in the instant between the
 * last check and the system's commit can still lose that race: the session is then committed but its confirmation is
 * never shown (the controller ignores it), and Android never installs without the user's confirmation. On any failure the
 * session is abandoned.
 */
fun runInstallSession(ops: SessionOps, apk: VerifiedApk, cancelled: () -> Boolean, stored: (Int) -> Unit) {
    val id = ops.create()
    stored(id)
    try {
        if (cancelled()) throw java.util.concurrent.CancellationException("the install was dismissed")
        ops.write(id) { out -> copyVerified(apk.file, out, apk.sha256) }
        if (cancelled()) throw java.util.concurrent.CancellationException("the install was dismissed")
        ops.commit(id)
    } catch (e: Throwable) {
        runCatching { ops.abandon(id) }
        throw e
    }
}

/**
 * Installs through PackageInstaller's session API: the APK is copied into a session and committed, and Android shows its
 * own confirmation. The result arrives on a receiver that is registered only while a session is open (nothing in the
 * manifest, nothing at boot), so no component of this app is exposed for it. No FileProvider is needed either: the file never
 * leaves the app, it is streamed into the session.
 */
class SessionInstallerGateway(private val context: Context, private val target: UpdateTarget = UpdateTarget.KEYBOARD) : InstallerGateway {
    private val app = context.applicationContext
    @Volatile private var receiver: BroadcastReceiver? = null
    @Volatile private var openSession = -1

    /** The package the session installs: the keyboard replaces itself (whatever its application id), the add-on is the add-on's. */
    private val sessionPackage: String get() = if (target.versionedByRelease) app.packageName else target.packageName

    override fun canInstall(): Boolean = app.packageManager.canRequestPackageInstalls()

    override fun permissionScreen(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun install(apk: VerifiedApk, cancelled: () -> Boolean, onEvent: (InstallEvent) -> Unit) {
        val file = apk.file
        val installer = app.packageManager.packageInstaller
        // sessions an earlier process left behind (killed while waiting) would only pile up; only those of this target's own package
        // are abandoned, so that neither install ever abandons the other's pending confirmation (every session the keyboard's
        // update created has the keyboard's package, so its behaviour is unchanged)
        sessionsToAbandon(installer.mySessions.map { it.sessionId to it.appPackageName }, sessionPackage)
            .forEach { id -> runCatching { installer.abandonSession(id) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            // also Android's own check that the file is the package this session is for
            setAppPackageName(sessionPackage)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val action = resultAction(app.packageName, target)
        unregister()
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.take(160)
                when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                        if (confirm != null) onEvent(InstallEvent.NeedsConfirmation(confirm)) else finish(openSession, onEvent, InstallEvent.Failed(message))
                    }
                    PackageInstaller.STATUS_SUCCESS -> finish(openSession, onEvent, InstallEvent.Success)
                    PackageInstaller.STATUS_FAILURE_ABORTED -> finish(openSession, onEvent, InstallEvent.Aborted)
                    else -> finish(openSession, onEvent, InstallEvent.Failed(message))
                }
            }
        }
        receiver = r
        ContextCompat.registerReceiver(app, r, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val ops = object : SessionOps {
            override fun create(): Int = installer.createSession(params)
            override fun write(id: Int, copy: (OutputStream) -> Unit) {
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, file.length()).use { out ->
                        copy(out)
                        session.fsync(out)
                    }
                }
            }
            override fun commit(id: Int) {
                installer.openSession(id).use { session ->
                    // the system fills in the status extras, so the PendingIntent has to be mutable; it is explicit (our package)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    val pending = PendingIntent.getBroadcast(app, id, Intent(action).setPackage(app.packageName), flags)
                    session.commit(pending.intentSender)
                }
            }
            override fun abandon(id: Int) = installer.abandonSession(id)
        }
        try {
            runInstallSession(ops, apk, cancelled) { openSession = it }
        } catch (e: Throwable) {
            openSession = -1
            unregister()
            throw e
        }
    }

    override fun cancel() {
        val id = openSession
        openSession = -1
        if (id >= 0) runCatching { app.packageManager.packageInstaller.abandonSession(id) }
        unregister()
    }

    private fun finish(id: Int, onEvent: (InstallEvent) -> Unit, event: InstallEvent) {
        runCatching { app.packageManager.packageInstaller.abandonSession(id) }
        openSession = -1
        unregister()
        onEvent(event)
    }

    @Synchronized
    private fun unregister() {
        receiver?.let { runCatching { app.unregisterReceiver(it) } }
        receiver = null
    }

    override fun openConfirmation(confirm: Intent): Boolean = try {
        app.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        false
    }
}
