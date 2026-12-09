package io.github.namanwtf.kaon.voice.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import io.github.namanwtf.kaon.voice.model.ModelStore
import io.github.namanwtf.kaon.voice.session.DictationSession
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionFactory
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import io.github.namanwtf.kaon.voiceclient.VoiceProtocol as P
import java.util.concurrent.atomic.AtomicReference

/**
 * The dictation service the keyboard binds to (see [P] for the protocol).
 *
 * Trust: the service is exported, but a message is served only if its sender is the keyboard: the sending uid
 * must own the keyboard package (`getPackagesForUid`, see [KEYBOARD_PACKAGES]) AND be signed with the same
 * certificate as this add-on (`checkSignatures(sendingUid, myUid) == SIGNATURE_MATCH`). Another app signed with
 * the same key is not served. A debug keyboard and a release add-on (or the other way round) do not match.
 * The verdict for a uid is computed once and kept until the last client unbinds, so a flood of messages from a
 * stranger costs one map lookup each, not a Binder call (the message data is not even read).
 * Untrusted callers get no reply at all: nothing they send can influence the active session, and a caller that
 * sends and then dies cannot disturb anyone else.
 *
 * Lifetime: nothing runs while no dictation is active. The model is loaded when a dictation starts and
 * freed when it ends; the service holds no wake lock, is not a foreground service, and does no polling.
 * The microphone is opened only by the active session. Background microphone access relies on the client
 * binding with BIND_INCLUDE_CAPABILITIES from a visible process (see docs/VOICE.md).
 *
 * A running dictation is cancelled when its client unbinds (and no other client is bound), when the client
 * sends MSG_CANCEL (the client library does so before it unbinds, which also covers other clients keeping the
 * service bound), and when the client's process dies (death recipient on its reply binder).
 */
class VoiceService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg -> handle(msg); true })

    /** The one running dictation. Main thread only. */
    private class Active(val session: DictationSession, val uid: Int, val replyTo: Messenger)

    private var active: Active? = null

    /** Is this uid signed like the add-on? Replaceable for tests. */
    internal var trust: (Int) -> Boolean = { uid ->
        packageManager.checkSignatures(uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH
    }

    /** The packages that run under this uid (null when unknown). Replaceable for tests. */
    internal var packagesOf: (Int) -> Array<String>? = { uid -> packageManager.getPackagesForUid(uid) }

    /** uid -> may it talk to this service? Main thread only; cleared when the last client unbinds. */
    private val verdicts = HashMap<Int, Boolean>()

    internal val cachedVerdicts: Int get() = verdicts.size

    /** Calls to [trust] and [packagesOf] made so far, for the tests. */
    internal var checks = 0
        private set

    private fun mayTalk(uid: Int): Boolean {
        verdicts[uid]?.let { return it }
        checks++
        val verdict = isKeyboard(uid) && trust(uid)
        if (verdicts.size >= MAX_VERDICTS) verdicts.clear() // a flood of distinct uids cannot grow this without bound
        verdicts[uid] = verdict
        return verdict
    }

    private fun isKeyboard(uid: Int): Boolean {
        val packages = packagesOf(uid) ?: return false
        return packages.any { it in KEYBOARD_PACKAGES }
    }

    /** Builds the session (null = no speech model). Replaceable for tests. */
    internal var sessionFactory: (Context, SessionConfig, SessionListener) -> DictationSession? =
        { context, config, listener -> SessionFactory.create(context, config, listener) }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    /** The last client unbound: whatever it was dictating is no longer wanted. */
    override fun onUnbind(intent: Intent): Boolean {
        cancelActive()
        verdicts.clear()
        return false
    }

    override fun onDestroy() {
        cancelActive()
        super.onDestroy()
    }

    private fun cancelActive() {
        active?.session?.cancel()
    }

    internal fun handle(msg: Message) {
        // Untrusted callers are ignored without a reply, before any of their data is touched.
        if (!mayTalk(msg.sendingUid)) return
        val replyTo = msg.replyTo
        when (msg.what) {
            P.MSG_START -> if (replyTo != null) start(msg, replyTo)
            P.MSG_STOP -> ownSession(msg)?.stop()
            P.MSG_CANCEL -> ownSession(msg)?.cancel()
            P.MSG_QUERY_STATUS -> if (replyTo != null) replyStatus(replyTo)
        }
    }

    /** The active session, if this message comes from the client that started it. */
    private fun ownSession(msg: Message): DictationSession? {
        val a = active ?: return null
        return if (msg.sendingUid == a.uid && msg.replyTo == a.replyTo) a.session else null
    }

    private fun start(msg: Message, replyTo: Messenger) {
        val data = msg.data
        val version = data.getInt(P.KEY_VERSION, 0)
        if (version < 1 || version > P.VERSION) return reject(replyTo, VoiceError.VERSION_MISMATCH, "protocol $version")
        if (active != null) return reject(replyTo, VoiceError.BUSY, "a dictation is already running")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return reject(replyTo, VoiceError.MIC_PERMISSION, "open Kaon Voice once to allow the microphone")
        }
        val opts = sanitize(DictationOptions.fromBundle(data))

        // If the client dies, so does its dictation: the microphone must not keep running for nobody.
        val sessionRef = AtomicReference<DictationSession?>(null)
        val death = IBinder.DeathRecipient { sessionRef.get()?.cancel() }
        try {
            replyTo.binder.linkToDeath(death, 0)
        } catch (e: RemoteException) {
            return // already dead, nobody to answer
        }
        fun unlink() {
            try { replyTo.binder.unlinkToDeath(death, 0) } catch (_: NoSuchElementException) {}
        }

        val listener = object : SessionListener {
            // A reply that cannot be delivered means this session's own client is gone: cancel this session
            // (never anyone else's; only this session's own reply target is used here).
            private fun emit(what: Int, data: Bundle? = null) {
                if (!send(replyTo, what, data)) sessionRef.get()?.cancel()
            }

            override fun onReady() = emit(P.EVT_READY)
            override fun onSpeechStarted() = emit(P.EVT_SPEECH_START)
            override fun onPartial(text: String) = emit(P.EVT_PARTIAL, Bundle().apply { putString(P.KEY_TEXT, text) })
            override fun onFinal(text: String, language: String?, utterance: Int) = emit(
                P.EVT_FINAL,
                Bundle().apply {
                    putString(P.KEY_TEXT, text)
                    putString(P.KEY_DETECTED_LANGUAGE, language)
                    putInt(P.KEY_UTTERANCE, utterance)
                },
            )
            override fun onLevel(level: Float) = emit(P.EVT_LEVEL, Bundle().apply { putFloat(P.KEY_LEVEL, level) })
            override fun onError(error: VoiceError, message: String?) { sendError(replyTo, error, message) }
            override fun onEnded(reason: EndReason) {
                // Free the slot before telling the client, so an immediate restart is never refused as busy.
                val s = sessionRef.get()
                main.post {
                    if (active?.session === s) active = null
                    unlink()
                }
                send(replyTo, P.EVT_ENDED, Bundle().apply { putInt(P.KEY_REASON, reason.code) })
            }
        }
        val s = try {
            sessionFactory(
                applicationContext,
                SessionConfig(
                    language = opts.language, partials = opts.partials, continuous = opts.continuous,
                    maxSeconds = opts.maxSeconds, threads = opts.threads, prompt = opts.prompt,
                    quietSpeech = opts.quietSpeech, textLanguage = opts.textLanguage,
                ),
                listener,
            )
        } catch (e: Exception) { // e.g. a native library or model that cannot be opened
            unlink()
            return reject(replyTo, VoiceError.INTERNAL, "could not start the dictation")
        }
        if (s == null) {
            unlink()
            return reject(replyTo, VoiceError.NO_MODEL, "no speech model installed")
        }
        sessionRef.set(s)
        active = Active(s, msg.sendingUid, replyTo)
        s.start()
    }

    private fun sanitize(o: DictationOptions): DictationOptions = o.copy(
        language = if (LANGUAGE.matches(o.language)) o.language else P.LANGUAGE_AUTO,
        maxSeconds = o.maxSeconds.coerceIn(5, 300),
        threads = o.threads.coerceIn(0, 8),
        prompt = o.prompt?.take(200)?.takeIf { it.isNotBlank() },
        textLanguage = o.textLanguage?.takeIf { TEXT_LANGUAGE.matches(it) },
    )

    private fun replyStatus(to: Messenger) {
        val st = ModelStore(applicationContext).status()
        val b = Bundle().apply {
            putBoolean(P.KEY_MODEL_READY, st.kind != ModelStore.Kind.MISSING)
            putString(P.KEY_MODEL_NAME, st.name)
            putBoolean(P.KEY_MIC_GRANTED, checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        }
        send(to, P.EVT_STATUS, b)
    }

    private fun reject(to: Messenger, error: VoiceError, message: String) {
        sendError(to, error, message)
        send(to, P.EVT_ENDED, Bundle().apply { putInt(P.KEY_REASON, EndReason.ERROR.code) })
    }

    private fun sendError(to: Messenger, error: VoiceError, message: String?) {
        send(to, P.EVT_ERROR, Bundle().apply {
            putInt(P.KEY_ERROR, error.code)
            if (message != null) putString(P.KEY_MESSAGE, message)
        })
    }

    /** Delivers one message; false if the target is gone. Never touches any session. */
    private fun send(to: Messenger, what: Int, data: Bundle? = null): Boolean {
        val m = Message.obtain(null, what)
        if (data != null) m.data = data
        return try {
            to.send(m)
            true
        } catch (e: RemoteException) { // includes DeadObjectException
            false
        }
    }

    private companion object {
        /** The keyboard's release and debug package names: the only apps that may use the add-on. */
        val KEYBOARD_PACKAGES = setOf(P.KEYBOARD_PACKAGE, P.KEYBOARD_DEBUG_PACKAGE)
        const val MAX_VERDICTS = 64
        val LANGUAGE = Regex("^(auto|[a-z]{2,3})$")
        /** What the clean-up accepts as a language: a code ("hi") or a short tag ("hinglish", "en-in"). */
        val TEXT_LANGUAGE = Regex("^[a-z]{2,8}(-[a-z]{2,4})?$")
    }
}
