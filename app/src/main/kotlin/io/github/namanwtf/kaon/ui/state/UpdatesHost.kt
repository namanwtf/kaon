package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.updater.UpdateState

/**
 * What the Updates screen needs from the updater, and the only way the settings reach it. Everything here happens on a tap
 * (or, when the user switched it on, once when the settings open); nothing runs in the keyboard service.
 */
interface UpdatesHost {
    /** What the screen shows now. Backed by Compose state: reading it in a composable observes it. */
    val state: UpdateState

    /** False for debug and QA builds, which a release APK cannot replace. */
    val canSelfUpdate: Boolean

    /** "Check when Kaon settings opens": off unless the user turned it on. */
    var checkOnOpen: Boolean

    /** Asks GitHub for the latest release (one request). */
    fun check()

    /** Downloads and verifies the offered APK. */
    fun download()

    /** Hands the verified APK to Android's installer (or opens the "Install unknown apps" screen first). */
    fun install()

    /** Stops a running check or download. */
    fun cancel()

    /**
     * Clears a result or an error; the screen goes back to its start. While Android's installer is being handed the file or is
     * waiting for the user, it also gives that up (the session is abandoned, the file deleted) and shows the offer again.
     */
    fun dismiss()

    /** Opens the installer's confirmation again if it was closed or never showed. */
    fun reopenConfirmation()
}

/** A stand-in with nothing to update, for previews and tests of screens that show the Home row. */
object NoUpdates : UpdatesHost {
    override val state: UpdateState = UpdateState.Idle
    override val canSelfUpdate: Boolean = false
    override var checkOnOpen: Boolean = false
    override fun check() {}
    override fun download() {}
    override fun install() {}
    override fun cancel() {}
    override fun dismiss() {}
    override fun reopenConfirmation() {}
}
