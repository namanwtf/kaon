package io.github.namanwtf.kaon.writing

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
 * The keyboard's side of [WritingService]: binds it when the first request is made (a tap in the writing panel), sends the text,
 * hands the answer back on the main thread, and unbinds [IDLE_MS] after the last answer, or at [release] (the keyboard hides),
 * which closes the model and lets the service's process go. [cancel] stops the running request in the service at once.
 *
 * Only the newest request counts. If the service's process ends (a crash, Android reclaiming memory), the client unbinds at once
 * (so Android does not start it again by itself), the waiting request is answered with [WritingProtocol.Kind.FAILED], and the
 * next one binds again.
 */
class WritingClient(
    private val context: Context,
    private val onAnswer: (WritingProtocol.Answer) -> Unit,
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

    /**
     * Asks for [style] of help with [text] ([variant]: Try again; [plain]: *Check suggestions* off); the answer comes through
     * onAnswer. Returns the request's id.
     */
    fun rewrite(text: String, style: WritingStyle, variant: Int = 0, plain: Boolean = false): Int {
        main.removeCallbacks(unbindLater)
        val id = ++nextId
        waiting = id
        val m = Message.obtain(null, WritingProtocol.MSG_REWRITE).apply {
            data = WritingProtocol.request(id, text, style, variant, plain)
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

    /** Stops the awaited request (Cancel, the panel closed, the field changed); the service stays bound until it is idle. */
    fun cancel() {
        val id = waiting
        waiting = -1
        if (pending != null) {
            pending = null
        } else if (id >= 0) {
            val m = Message.obtain(null, WritingProtocol.MSG_CANCEL).apply { data = android.os.Bundle().apply { putInt(WritingProtocol.KEY_ID, id) } }
            runCatching { service?.send(m) }
        }
        scheduleUnbind()
    }

    /** Stops and unbinds now (the keyboard is hidden or goes away): the model is closed. */
    fun release() {
        cancel()
        main.removeCallbacks(unbindLater)
        unbind()
    }

    private fun bind() {
        bound = try {
            context.bindService(Intent(context, WritingService::class.java), connection, Context.BIND_AUTO_CREATE)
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
        if (msg.what != WritingProtocol.MSG_RESULT) return
        val answer = WritingProtocol.readAnswer(msg.data) ?: return
        if (answer.kind == WritingProtocol.Kind.SKIPPED || answer.id != waiting) return
        waiting = -1
        scheduleUnbind()
        onAnswer(answer)
    }

    private fun failWaiting() {
        val id = waiting
        if (id < 0) return
        waiting = -1
        pending = null
        main.post { onAnswer(WritingProtocol.Answer(id, WritingProtocol.Kind.FAILED)) }
    }

    private fun scheduleUnbind() {
        main.removeCallbacks(unbindLater)
        if (bound) main.postDelayed(unbindLater, IDLE_MS)
    }

    companion object {
        /** The service is let go this long after the last answer: the model is closed and its memory given back. */
        const val IDLE_MS = 60_000L
    }
}
