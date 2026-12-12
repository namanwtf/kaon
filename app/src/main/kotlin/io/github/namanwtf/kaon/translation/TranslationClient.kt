package io.github.namanwtf.kaon.translation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException

/**
 * The keyboard's side of [TranslationService]: binds it when the first translation is asked for, sends the text, hands the
 * newest answer back on the main thread, and unbinds [IDLE_MS] after the last answer (or at [release]), which closes the
 * models and lets the service's process go.
 *
 * Only the newest request counts: an answer to an older one is dropped, and the service skips a request that a newer one
 * follows. If the service's process ends (a crash, Android reclaiming memory), the client unbinds at once (so Android does not
 * start the process again by itself), the waiting request is answered with [TranslationProtocol.Kind.FAILED] and the next one
 * binds again.
 */
class TranslationClient(
    private val context: Context,
    private val onAnswer: (TranslationProtocol.Answer) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val replies = Messenger(Handler(Looper.getMainLooper()) { msg -> receive(msg); true })
    private var service: Messenger? = null
    private var bound = false
    private var nextId = 0

    /** The id of the request whose answer is awaited, or -1. */
    private var waiting = -1
    private var pending: Message? = null

    private val unbindLater = Runnable { unbind() }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder?.let(::Messenger)
            pending?.let { m ->
                pending = null
                send(m)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // the process ended (a crash, the low-memory killer): unbind, or Android would start an empty :translate process
            // again by itself and keep it while the keyboard shows; the request it had is lost, and the next one binds anew
            main.removeCallbacks(unbindLater)
            unbind()
            failWaiting()
        }

        override fun onBindingDied(name: ComponentName?) {
            unbind()
            failWaiting()
        }

        override fun onNullBinding(name: ComponentName?) {
            unbind()
            failWaiting()
        }
    }

    /** Translates [text] from [from] to [to]; the answer comes through onAnswer. Returns the request's id. */
    fun translate(text: String, from: String, to: String): Int {
        main.removeCallbacks(unbindLater)
        val id = ++nextId
        waiting = id
        val m = Message.obtain(null, TranslationProtocol.MSG_TRANSLATE).apply {
            data = TranslationProtocol.request(id, text, from, to)
            replyTo = replies
        }
        if (service != null) {
            send(m)
        } else {
            pending = m
            if (!bound) bind()
        }
        return id
    }

    /** Forgets the awaited answer (the bar closed or the field changed); the service stays bound until it is idle. */
    fun cancel() {
        waiting = -1
        pending = null
        scheduleUnbind()
    }

    /** Unbinds now (the keyboard is hidden or goes away). */
    fun release() {
        waiting = -1
        pending = null
        main.removeCallbacks(unbindLater)
        unbind()
    }

    private fun bind() {
        bound = try {
            context.bindService(Intent(context, TranslationService::class.java), connection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            false
        }
        if (!bound) failWaiting()
    }

    private fun unbind() {
        if (bound) runCatching { context.unbindService(connection) }
        bound = false
        service = null
    }

    private fun send(m: Message) {
        try {
            service?.send(m) ?: run { pending = m }
        } catch (_: RemoteException) {
            service = null
            failWaiting()
        }
    }

    private fun receive(msg: Message) {
        if (msg.what != TranslationProtocol.MSG_RESULT) return
        val answer = TranslationProtocol.readAnswer(msg.data) ?: return
        if (answer.kind == TranslationProtocol.Kind.SKIPPED || answer.id != waiting) return
        waiting = -1
        scheduleUnbind()
        onAnswer(answer)
    }

    private fun failWaiting() {
        val id = waiting
        if (id < 0) return
        waiting = -1
        pending = null
        main.post { onAnswer(TranslationProtocol.Answer(id, TranslationProtocol.Kind.FAILED, "stopped")) }
    }

    private fun scheduleUnbind() {
        main.removeCallbacks(unbindLater)
        if (bound) main.postDelayed(unbindLater, IDLE_MS)
    }

    companion object {
        /** The service is let go this long after the last answer: its models are closed and their memory given back. */
        const val IDLE_MS = 60_000L
    }
}
