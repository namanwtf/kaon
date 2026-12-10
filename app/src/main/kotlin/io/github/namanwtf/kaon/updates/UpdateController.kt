package io.github.namanwtf.kaon.updates

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.namanwtf.kaon.ui.state.UiPrefs
import io.github.namanwtf.kaon.ui.state.UpdatesHost
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.CheckResult
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.UpdateEngine
import io.github.namanwtf.kaon.updater.UpdateError
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.UpdateOffer
import io.github.namanwtf.kaon.updater.UpdateState
import io.github.namanwtf.kaon.updater.UpdateTarget
import io.github.namanwtf.kaon.updater.UrlConnectionClient
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The glue between the Updates screen and the `:updater` module: runs the blocking calls on one background thread, publishes
 * [state], and drives Android's installer. It exists only while the settings app uses it: it is created by the settings
 * screens (never by the keyboard service) and does nothing until [check] is called by a tap or, if the user switched that on,
 * once when the settings open. No timers, no receivers in the manifest, no services.
 *
 * Every dependency is a constructor parameter so the unit tests run it with fakes, a direct executor and no Android installer.
 */
class UpdateController(
    private val uiPrefs: UiPrefs?,
    private val engineFactory: () -> UpdateEngine?,
    private val installer: InstallerGateway,
    private val background: Executor,
    private val onMain: (() -> Unit) -> Unit,
    private val launch: (Intent) -> Boolean,
    override val canSelfUpdate: Boolean,
    /**
     * True for the Kaon Voice add-on: one tap on [download] with nothing offered yet asks GitHub, downloads, verifies and hands
     * the file to Android's installer (Android's confirmation is the user's last word), and an attempt that is cancelled,
     * dismissed or refused in the installer ends at the start rather than at an offer. The keyboard's own update keeps its
     * three separate taps.
     */
    private val chain: Boolean = false,
) : UpdatesHost {

    /** Called on the main thread when Android reports that the install succeeded (the add-on is there now). */
    var onInstalled: (() -> Unit)? = null

    override var state: UpdateState by mutableStateOf(UpdateState.Idle)
        private set

    private var checkOnOpenValue by mutableStateOf(uiPrefs?.checkForUpdatesOnOpen ?: false)
    override var checkOnOpen: Boolean
        get() = checkOnOpenValue
        set(v) {
            checkOnOpenValue = v
            uiPrefs?.checkForUpdatesOnOpen = v
        }

    private var cancel: CancelToken? = null
    private var pendingConfirmation: Intent? = null

    // The install step that is running or waiting for the user (null when none): its file, and a number that tells a late
    // callback of a dismissed attempt from the current one.
    private var installFile: File? = null
    @Volatile private var installRun = 0

    private fun set(s: UpdateState) = onMain { state = s }

    override fun check() = startCheck(thenDownload = false)

    private fun startCheck(thenDownload: Boolean) {
        if (state.busy) return
        val token = CancelToken()
        cancel = token
        state = UpdateState.Checking
        background.execute {
            val result = run(token) { engine -> engine.check(token) }
            // a Cancel that came just after the answer must not let the same tap go on: the chain then ends at the start
            val cancelledLate = thenDownload && token.isCancelled && result is Outcome.Done
            val next = when (result) {
                is Outcome.Done -> when (val r = result.value) {
                    is CheckResult.Available -> UpdateState.Available(r.offer)
                    is CheckResult.UpToDate -> UpdateState.UpToDate(r.latest.toString())
                }
                is Outcome.Error -> if (result.error.kind == ErrorKind.CANCELLED) UpdateState.Idle else UpdateState.Failed(result.error)
            }
            set(if (cancelledLate) UpdateState.Idle else next)
            // the same tap goes on to the download (posted after the state above, so it sees it)
            val done = (result as? Outcome.Done)?.value as? CheckResult.Available
            if (thenDownload && done != null && !token.isCancelled) {
                onMain { if (!token.isCancelled && (state as? UpdateState.Available)?.offer === done.offer) download() }
            }
        }
    }

    override fun download() {
        val offer = offerOf(state)
        if (state.busy) return
        if (offer == null) {
            // nothing offered yet: for the add-on that is the one tap on "Download add-on", which asks GitHub first
            if (!chain) return
            if (!canSelfUpdate) {
                state = UpdateState.Failed(UpdateError(ErrorKind.TEST_BUILD)) // before any request
                return
            }
            startCheck(thenDownload = true)
            return
        }
        if (!canSelfUpdate) {
            state = UpdateState.Failed(UpdateError(ErrorKind.TEST_BUILD), offer)
            return
        }
        val token = CancelToken()
        cancel = token
        state = UpdateState.Downloading(offer, 0, offer.apk.size)
        background.execute {
            var last = 0L
            val result = run(token) { engine ->
                engine.download(offer, token, verifying = { set(UpdateState.Verifying(offer)) }) { done, total ->
                    // the screen needs a few updates a second, not one per chunk
                    val now = System.nanoTime()
                    if (now - last > 150_000_000L) {
                        last = now
                        set(UpdateState.Downloading(offer, done, total))
                    }
                }
            }
            when (result) {
                is Outcome.Done -> {
                    set(UpdateState.Ready(offer, result.value))
                    if (chain && !token.isCancelled) onMain { if (!token.isCancelled && state is UpdateState.Ready) install() }
                }
                is Outcome.Error ->
                    set(if (result.error.kind == ErrorKind.CANCELLED) backToStart(offer) else UpdateState.Failed(result.error, offer))
            }
        }
    }

    /** Clears [onInstalled] only if it is still [owner]'s: a recreated settings screen may already have set its own. */
    fun clearInstalledHook(owner: () -> Unit) {
        if (onInstalled === owner) onInstalled = null
    }

    /** Where a cancelled, dismissed or refused attempt lands: the offer again for the keyboard, the start for the add-on. */
    private fun backToStart(offer: UpdateOffer): UpdateState = if (chain) UpdateState.Idle else UpdateState.Available(offer)

    override fun install() {
        val current = state
        val (offer, apk) = when (current) {
            is UpdateState.Ready -> current.offer to current.apk
            is UpdateState.NeedsInstallPermission -> current.offer to current.apk
            else -> return
        }
        val file = apk.file
        if (!file.isFile) {
            state = UpdateState.Failed(UpdateError(ErrorKind.STORAGE, "the download is gone"), offer)
            return
        }
        if (!installer.canInstall()) {
            state = UpdateState.NeedsInstallPermission(offer, apk)
            installer.permissionScreen()?.let { launch(it) }
            return
        }
        val run = ++installRun
        installFile = file
        state = UpdateState.Installing(offer)
        background.execute {
            try {
                installer.install(apk, { run != installRun }) { event -> onMain { onInstallEvent(run, offer, file, event) } }
                // the session is committed: from here on Android reports back, and the file is no longer needed once it has
                // finished (it was copied into the session)
            } catch (e: Throwable) {
                onMain {
                    if (run != installRun) return@onMain // dismissed meanwhile: the screen has moved on
                    file.delete()
                    installFile = null
                    state = UpdateState.Failed(
                        if (e is UpdateException) e.error else UpdateError(ErrorKind.INSTALL_FAILED, e.javaClass.simpleName), offer,
                    )
                }
            }
        }
    }

    private fun onInstallEvent(run: Int, offer: UpdateOffer, file: File, event: InstallEvent) {
        if (run != installRun) return // an attempt the user dismissed: its late answer is ignored
        when (event) {
            is InstallEvent.NeedsConfirmation -> {
                pendingConfirmation = event.confirm
                state = UpdateState.WaitingForConfirmation(offer)
                installer.openConfirmation(event.confirm)
            }
            InstallEvent.Success -> {
                file.delete(); installFile = null; pendingConfirmation = null; state = UpdateState.Idle
                onInstalled?.invoke()
            }
            InstallEvent.Aborted -> { file.delete(); installFile = null; pendingConfirmation = null; state = backToStart(offer) }
            is InstallEvent.Failed -> {
                file.delete()
                installFile = null
                pendingConfirmation = null
                state = UpdateState.Failed(UpdateError(ErrorKind.INSTALL_FAILED, event.message), offer)
            }
        }
    }

    override fun reopenConfirmation() {
        val intent = pendingConfirmation ?: return
        if (state is UpdateState.WaitingForConfirmation) installer.openConfirmation(intent)
    }

    override fun cancel() {
        cancel?.cancel()
    }

    override fun dismiss() {
        val s = state
        // Installing and waiting for the installer's confirmation have no way out of their own (Android may never answer, or
        // the user may have closed its screen for good): dismissing abandons the session, deletes the file and goes back to
        // the offer, so that it can be downloaded again. A late answer of the abandoned session is ignored.
        if (s is UpdateState.Installing || s is UpdateState.WaitingForConfirmation) {
            val offer = if (s is UpdateState.Installing) s.offer else (s as UpdateState.WaitingForConfirmation).offer
            installRun++
            installer.cancel()
            installFile?.delete()
            installFile = null
            pendingConfirmation = null
            state = backToStart(offer)
            return
        }
        if (s.busy) return
        // a verified download that the user walks away from is deleted: nothing stays in the cache
        when (s) {
            is UpdateState.Ready -> { s.file.delete() }
            is UpdateState.NeedsInstallPermission -> { s.file.delete() }
            else -> Unit
        }
        state = UpdateState.Idle
    }

    /**
     * Called when the settings start: checks once if the user switched that on AND this is a fresh start from the launcher or
     * the system's keyboard settings entry ([launchAction] is MAIN) and not a restore after a rotation or a killed process
     * ([restored]). Any other intent (another app, a deep link, a plain component start) does not trigger a check. Never
     * repeats while busy or after a result.
     */
    fun checkOnOpenIfEnabled(launchAction: String?, restored: Boolean) {
        if (!autoCheckGate(launchAction, restored)) return
        if (checkOnOpen && state == UpdateState.Idle) check()
    }

    /** Deletes whatever an earlier run left in the updater's cache folder (nothing is running). Runs on the updater thread. */
    fun cleanLeftovers() {
        if (state.busy || state is UpdateState.Ready || state is UpdateState.NeedsInstallPermission) return
        background.execute { runCatching { engineFactory()?.clean() } }
    }

    private fun offerOf(s: UpdateState): UpdateOffer? = when (s) {
        is UpdateState.Available -> s.offer
        is UpdateState.Failed -> s.offer
        else -> null
    }

    private sealed interface Outcome<out T> {
        data class Done<T>(val value: T) : Outcome<T>
        data class Error(val error: UpdateError) : Outcome<Nothing>
    }

    private fun <T> run(token: CancelToken, block: (UpdateEngine) -> T): Outcome<T> = try {
        val engine = engineFactory() ?: throw UpdateException(ErrorKind.BAD_RESPONSE, "this app's signature could not be read")
        Outcome.Done(block(engine))
    } catch (e: UpdateException) {
        Outcome.Error(e.error)
    } catch (e: Throwable) {
        Outcome.Error(UpdateError(if (token.isCancelled) ErrorKind.CANCELLED else ErrorKind.BAD_RESPONSE, e.javaClass.simpleName))
    }

    companion object {
        /** True only for a fresh MAIN start: the one case in which the opt-in check may run. */
        internal fun autoCheckGate(launchAction: String?, restored: Boolean): Boolean = !restored && launchAction == Intent.ACTION_MAIN

        @Volatile
        private var instance: UpdateController? = null

        @Volatile
        private var addonInstance: UpdateController? = null

        /** The one controller of this process, created by the first settings screen that asks (never by the keyboard service). */
        fun get(context: Context): UpdateController = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        /**
         * The one controller of this process for the Kaon Voice add-on (Settings, Voice typing), created by the first settings
         * screen that asks. Its own work folder, its own installer sessions and its own thread: nothing is shared with the
         * keyboard's update, so each cleans up only after itself.
         */
        fun addon(context: Context): UpdateController = addonInstance ?: synchronized(this) {
            addonInstance ?: createAddon(context.applicationContext).also { addonInstance = it }
        }

        private fun create(app: Context): UpdateController {
            val workDir = File(io.github.namanwtf.kaon.directboot.AppStorage.cacheDir(app), "updates")
            return UpdateController(
                uiPrefs = UiPrefs.from(app),
                engineFactory = {
                    PackageFacts.installedApp(app)?.let { UpdateEngine(Fetcher(UrlConnectionClient()), it, PackageFacts.inspector(app), workDir) }
                },
                installer = SessionInstallerGateway(app),
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-updater").apply { isDaemon = true } },
                onMain = mainThread(),
                launch = { intent -> runCatching { app.startActivity(intent) }.isSuccess },
                canSelfUpdate = app.packageName == io.github.namanwtf.kaon.updater.InstalledApp.RELEASE_PACKAGE,
            )
        }

        private fun createAddon(app: Context): UpdateController {
            val workDir = File(io.github.namanwtf.kaon.directboot.AppStorage.cacheDir(app), "updates-addon")
            return UpdateController(
                uiPrefs = null, // "check when settings open" is the keyboard's switch; the add-on has none
                engineFactory = {
                    PackageFacts.addonContext(app)?.let { UpdateEngine(Fetcher(UrlConnectionClient()), it, PackageFacts.inspector(app), workDir) }
                },
                installer = SessionInstallerGateway(app, UpdateTarget.VOICE),
                background = Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-updater-addon").apply { isDaemon = true } },
                onMain = mainThread(),
                launch = { intent -> runCatching { app.startActivity(intent) }.isSuccess },
                canSelfUpdate = app.packageName == io.github.namanwtf.kaon.updater.InstalledApp.RELEASE_PACKAGE,
                chain = true,
            )
        }

        private fun mainThread(): (() -> Unit) -> Unit {
            val main = Handler(Looper.getMainLooper())
            return { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }
        }
    }
}
