package io.github.namanwtf.kaon.voiceclient

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException

/**
 * Keyboard-side access to the Kaon Voice add-on. One dictation at a time; all [Callback] methods are
 * called on the main thread.
 *
 * Typical use from the input method service:
 * ```
 * val voice = VoiceClient(this)
 * if (!voice.isAvailable()) { startActivity(VoiceClient.installIntent()); return }
 * voice.start(DictationOptions(language = "auto"), object : VoiceClient.Callback {
 *     override fun onPartial(text: String) { ic.setComposingText(text, 1) }
 *     override fun onFinal(text: String, language: String?, utterance: Int) { ic.commitText(text, 1) }
 * })
 * ```
 * The service is bound only for the duration of a dictation and unbound as soon as it ends.
 */
@Suppress("DEPRECATION") // the int-flag PackageManager overloads are the ones that exist below API 33
class VoiceClient(context: Context) {

    interface Callback {
        /** The microphone is recording. */
        fun onReady() {}
        fun onSpeechStarted() {}
        /** Running transcript of the current utterance; each call replaces the previous one. */
        fun onPartial(text: String) {}
        /** The cleaned transcript of one utterance. [language] is the detected or requested language code. */
        fun onFinal(text: String, language: String?, utterance: Int) {}
        /** Input level 0..1, a few times per second, for a mic animation. */
        fun onLevel(level: Float) {}
        fun onError(error: VoiceError, message: String?) {}
        /** Always the last callback of a dictation. */
        fun onEnded(reason: EndReason) {}
    }

    enum class Availability { AVAILABLE, NOT_INSTALLED, SIGNATURE_MISMATCH }

    private val appContext: Context = context.applicationContext ?: context
    private val pm: PackageManager = appContext.packageManager
    private val main = Handler(Looper.getMainLooper())

    private var connection: ServiceConnection? = null
    private var service: Messenger? = null
    private var callback: Callback? = null
    private var options: DictationOptions = DictationOptions()
    private var addonUid = -1
    private var pendingStop = false
    private var statusCallback: ((AddonStatus?) -> Unit)? = null
    private var active = false

    private val reply = Messenger(Handler(Looper.getMainLooper()) { msg -> handleEvent(msg); true })

    /** Which installed add-on build (release or debug) this keyboard may talk to, or null. */
    fun resolvePackage(): String? = (candidates().firstOrNull { it.second == Availability.AVAILABLE })?.first

    fun availability(): Availability {
        val c = candidates()
        return c.firstOrNull { it.second == Availability.AVAILABLE }?.second
            ?: c.firstOrNull { it.second == Availability.SIGNATURE_MISMATCH }?.second
            ?: Availability.NOT_INSTALLED
    }

    /** True when an add-on signed with the same certificate as this keyboard is installed. */
    fun isAvailable(): Boolean = availability() == Availability.AVAILABLE

    /**
     * The add-on that [start] would use reads [DictationOptions.textLanguage]: its service declares
     * [VoiceProtocol.META_TEXT_LANGUAGE]. False for an add-on of 0.1.13 or older, when there is none, and when the package
     * manager will not say.
     */
    fun readsTextLanguage(): Boolean {
        val pkg = resolvePackage() ?: return false
        return try {
            val info = pm.getServiceInfo(ComponentName(pkg, VoiceProtocol.SERVICE_CLASS), PackageManager.GET_META_DATA)
            info.metaData?.getBoolean(VoiceProtocol.META_TEXT_LANGUAGE, false) == true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    val isActive: Boolean get() = active

    /**
     * Starts a dictation. Returns false if one is already running or the add-on cannot be used (in which
     * case [Callback.onError] and [Callback.onEnded] are also delivered, asynchronously).
     */
    fun start(options: DictationOptions, callback: Callback): Boolean {
        if (active) return false
        active = true
        this.callback = callback
        this.options = options
        pendingStop = false
        val pkg = resolvePackage()
        if (pkg == null) {
            val error = if (availability() == Availability.SIGNATURE_MISMATCH) VoiceError.ADDON_UNTRUSTED else VoiceError.ADDON_MISSING
            fail(error, null)
            return false
        }
        addonUid = try {
            pm.getPackageUid(pkg, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            fail(VoiceError.ADDON_MISSING, null)
            return false
        }
        if (!bind(pkg)) {
            fail(VoiceError.BIND_FAILED, null)
            return false
        }
        return true
    }

    /** Asks for a final transcript of what has been said so far, then ends the dictation. */
    fun stop() {
        if (!active) return
        val s = service
        if (s == null) pendingStop = true else send(s, VoiceProtocol.MSG_STOP, null)
    }

    /** Throws the dictation away; [Callback.onEnded] follows with [EndReason.CANCELLED]. */
    fun cancel() {
        if (!active) return
        val s = service
        if (s == null) {
            // Not connected yet: nothing has been recorded, just unbind.
            finish(EndReason.CANCELLED)
        } else {
            send(s, VoiceProtocol.MSG_CANCEL, null)
        }
    }

    /** Releases the binding; call from onDestroy. Cancels a running dictation silently. */
    fun release() {
        statusCallback = null
        if (active) {
            callback = null
            finish(EndReason.CANCELLED) // also tells the add-on to cancel (see finish)
        }
    }

    /** Asks the add-on whether its model is installed and its microphone permission granted. */
    fun queryStatus(onResult: (AddonStatus?) -> Unit) {
        val pkg = resolvePackage()
        if (active || pkg == null) { onResult(null); return }
        active = true
        statusCallback = onResult
        callback = null
        addonUid = try {
            pm.getPackageUid(pkg, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            active = false; statusCallback = null; onResult(null); return
        }
        if (!bind(pkg)) { active = false; statusCallback = null; onResult(null) }
    }

    // --- internals ---------------------------------------------------------------------------------

    private fun candidates(): List<Pair<String, Availability>> =
        listOf(VoiceProtocol.ADDON_PACKAGE, VoiceProtocol.ADDON_DEBUG_PACKAGE).mapNotNull { pkg ->
            try {
                pm.getPackageInfo(pkg, 0)
                val same = pm.checkSignatures(appContext.packageName, pkg) == PackageManager.SIGNATURE_MATCH
                pkg to if (same) Availability.AVAILABLE else Availability.SIGNATURE_MISMATCH
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }

    private fun bind(pkg: String): Boolean {
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (connection !== this) return
                val s = Messenger(binder)
                service = s
                if (statusCallback != null) {
                    send(s, VoiceProtocol.MSG_QUERY_STATUS, null)
                } else {
                    send(s, VoiceProtocol.MSG_START, options.toBundle())
                    if (pendingStop) send(s, VoiceProtocol.MSG_STOP, null)
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (connection !== this) return
                // The add-on process died or was killed while we were bound.
                if (active) {
                    callback?.onError(VoiceError.SERVICE_DIED, null)
                    finish(EndReason.ERROR)
                }
            }

            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)

            override fun onNullBinding(name: ComponentName) {
                if (connection !== this) return
                fail(VoiceError.BIND_FAILED, "no binder")
            }
        }
        connection = conn
        val intent = Intent().setComponent(ComponentName(pkg, VoiceProtocol.SERVICE_CLASS))
        // BIND_INCLUDE_CAPABILITIES: lets the add-on service use the microphone while the keyboard (which is
        // visible to the user) is the client. Without it Android silences background microphone capture.
        // The flag exists from API 29; the background-microphone restriction it works around starts with Android 11.
        val flags = Context.BIND_AUTO_CREATE or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Context.BIND_INCLUDE_CAPABILITIES else 0)
        val ok = try {
            appContext.bindService(intent, conn, flags)
        } catch (e: SecurityException) {
            false
        }
        if (!ok) {
            connection = null
            try { appContext.unbindService(conn) } catch (_: IllegalArgumentException) {}
        }
        return ok
    }

    private fun send(target: Messenger, what: Int, data: Bundle?) {
        val m = Message.obtain(null, what)
        m.replyTo = reply
        if (data != null) m.data = data
        try {
            target.send(m)
        } catch (e: RemoteException) {
            callback?.onError(VoiceError.SERVICE_DIED, null)
            finish(EndReason.ERROR)
        }
    }

    private fun handleEvent(msg: Message) {
        if (!active) return
        // Only believe the add-on we bound to.
        if (addonUid >= 0 && msg.sendingUid != addonUid) return
        val b = msg.data
        val cb = callback
        when (msg.what) {
            VoiceProtocol.EVT_READY -> cb?.onReady()
            VoiceProtocol.EVT_SPEECH_START -> cb?.onSpeechStarted()
            VoiceProtocol.EVT_PARTIAL -> cb?.onPartial(b.getString(VoiceProtocol.KEY_TEXT).orEmpty())
            VoiceProtocol.EVT_FINAL -> cb?.onFinal(
                b.getString(VoiceProtocol.KEY_TEXT).orEmpty(),
                b.getString(VoiceProtocol.KEY_DETECTED_LANGUAGE),
                b.getInt(VoiceProtocol.KEY_UTTERANCE, 0),
            )
            VoiceProtocol.EVT_LEVEL -> cb?.onLevel(b.getFloat(VoiceProtocol.KEY_LEVEL, 0f))
            VoiceProtocol.EVT_ERROR -> cb?.onError(
                VoiceError.fromCode(b.getInt(VoiceProtocol.KEY_ERROR, VoiceError.INTERNAL.code)),
                b.getString(VoiceProtocol.KEY_MESSAGE),
            )
            VoiceProtocol.EVT_ENDED -> finish(EndReason.fromCode(b.getInt(VoiceProtocol.KEY_REASON, EndReason.ERROR.code)), sessionAlreadyEnded = true)
            VoiceProtocol.EVT_STATUS -> {
                val status = AddonStatus(
                    modelReady = b.getBoolean(VoiceProtocol.KEY_MODEL_READY),
                    modelName = b.getString(VoiceProtocol.KEY_MODEL_NAME),
                    micGranted = b.getBoolean(VoiceProtocol.KEY_MIC_GRANTED),
                )
                val sc = statusCallback
                statusCallback = null
                unbind()
                active = false
                sc?.invoke(status)
            }
        }
    }

    private fun fail(error: VoiceError, message: String?) {
        val cb = callback
        main.post {
            cb?.onError(error, message)
        }
        finish(EndReason.ERROR)
    }

    private fun finish(reason: EndReason, sessionAlreadyEnded: Boolean = false) {
        val cb = callback
        callback = null
        // Another client may keep the add-on bound after we leave, so unbinding alone would not stop our
        // dictation: say so explicitly (the add-on only honours this from the client that started it).
        if (!sessionAlreadyEnded) service?.let { cancelQuietly(it) }
        unbind()
        active = false
        pendingStop = false
        if (cb != null) main.post { cb.onEnded(reason) }
    }

    private fun cancelQuietly(target: Messenger) {
        val m = Message.obtain(null, VoiceProtocol.MSG_CANCEL)
        m.replyTo = reply
        try { target.send(m) } catch (_: RemoteException) {}
    }

    private fun unbind() {
        val conn = connection
        connection = null
        service = null
        if (conn != null) {
            try { appContext.unbindService(conn) } catch (_: IllegalArgumentException) {}
        }
    }

    companion object {
        /** Where signed add-on APKs are published. */
        const val ADDON_RELEASES_URL = "https://github.com/namanwtf/kaon/releases/latest"

        /** Opens the releases page so the user can install the add-on (use when [isAvailable] is false). */
        fun installIntent(): Intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(ADDON_RELEASES_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens the add-on's own screen (microphone permission, model status/import). */
        fun onboardingIntent(addonPackage: String = VoiceProtocol.ADDON_PACKAGE): Intent =
            Intent().setComponent(ComponentName(addonPackage, VoiceProtocol.ONBOARDING_CLASS))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
