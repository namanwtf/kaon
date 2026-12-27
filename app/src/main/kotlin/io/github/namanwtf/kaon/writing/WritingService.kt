package io.github.namanwtf.kaon.writing

import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import io.github.namanwtf.kaon.translation.VerifiedEngine
import io.github.namanwtf.kaon.writingengine.LlamaEngine

/**
 * Writing help's engine (docs/WRITING_HELP.md): a bound service in its own process (`:writing`, see the manifest), not exported,
 * so only Kaon's keyboard binds it, and only while its writing panel is used ([WritingClient]).
 *
 * A process of its own because the model takes some 250 MB of the phone's memory while it is open (most of it pages of the
 * model file, which Android can drop) and is native code: a crash or an out-of-memory kill ends this process only. The model is
 * opened at the first request, never before, and closed when the keyboard unbinds (a minute after the last answer, or when the
 * keyboard hides), when Android asks for memory, and when the service ends: its memory is then given back in full.
 *
 * Requests run one at a time on one thread, in order, with a newer one skipping an older that waits. Messages come in on the main
 * thread, so that a cancel reaches the running request at once (it stops within a token). Nothing is written or logged: the text
 * is rewritten, answered, then forgotten; the engine keeps nothing of it either (only the instructions' state, see LlamaEngine).
 */
class WritingService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler
    private lateinit var messenger: Messenger

    // set on the worker thread only; the main thread only cancels through it
    @Volatile private var engine: LlamaEngine? = null
    private var helper: WritingHelper? = null

    /** The newest request (set on the main thread), the one running (worker) and the one last cancelled (main). */
    @Volatile private var newest = -1
    @Volatile private var running = -1
    @Volatile private var cancelled = -1

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("kaon-writing").apply { start() }
        worker = Handler(thread.looper)
        messenger = Messenger(Handler(Looper.getMainLooper()) { msg -> receive(msg); true })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        stopRunning()
        worker.post { release() }
        return false
    }

    override fun onDestroy() {
        stopRunning()
        worker.post { release() }
        thread.quitSafely()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Android is short of memory: the model goes once the request (if any) is answered; the next tap opens it again
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) worker.post { release() }
    }

    private fun receive(msg: Message) {
        val data = msg.data ?: return
        val id = data.getInt(WritingProtocol.KEY_ID)
        when (msg.what) {
            WritingProtocol.MSG_REWRITE -> {
                newest = id
                val text = data.getString(WritingProtocol.KEY_TEXT).orEmpty()
                val style = WritingProtocol.styleOf(data)
                val variant = data.getInt(WritingProtocol.KEY_VARIANT).coerceAtLeast(0)
                val checked = !data.getBoolean(WritingProtocol.KEY_PLAIN)
                val reply = msg.replyTo
                worker.post { handle(id, text, style, variant, checked, reply) }
            }
            WritingProtocol.MSG_CANCEL -> {
                // cancelled is set before running is read; the worker sets running before it reads cancelled (both
                // volatile): whichever comes second sees the other, so a cancel is never lost
                cancelled = id
                if (running == id) engine?.cancel()
            }
        }
    }

    private fun stopRunning() {
        cancelled = running
        engine?.cancel()
    }

    private fun handle(id: Int, text: String, style: WritingStyle?, variant: Int, checked: Boolean, reply: Messenger?) {
        val answer = when {
            id != newest -> WritingProtocol.Answer(id, WritingProtocol.Kind.SKIPPED)
            style == null -> WritingProtocol.Answer(id, WritingProtocol.Kind.FAILED)
            !WritingFiles.supported(this) -> WritingProtocol.Answer(id, WritingProtocol.Kind.UNSUPPORTED)
            else -> {
                val h = helper()
                engine?.reset()
                running = id
                val result = if (cancelled == id) {
                    WritingHelper.Result.Cancelled
                } else {
                    try {
                        h.rewrite(text, style, variant, checked)
                    } catch (e: OutOfMemoryError) {
                        release()
                        WritingHelper.Result.Failed("memory")
                    } catch (e: RuntimeException) {
                        WritingHelper.Result.Failed(e.javaClass.simpleName)
                    }
                }
                running = -1
                WritingProtocol.answerOf(id, result)
            }
        }
        if (reply == null) return
        try {
            reply.send(Message.obtain(null, WritingProtocol.MSG_RESULT).apply { data = WritingProtocol.answer(answer) })
        } catch (_: RemoteException) {
            // the keyboard went meanwhile
        }
    }

    private fun helper(): WritingHelper {
        helper?.let { return it }
        val store = WritingFiles.store(this)
        // the model on the phone (the settings keep one of writing.tsv's; none: the engine answers that nothing is installed)
        val pin = store.installedModel() ?: store.catalog.model
        // the engine the settings downloaded, opened once and its SHA-256 checked in full through that open file, which is what
        // is loaded (VerifiedEngine; null: none, or not the pinned file: nothing is loaded and nothing is rewritten)
        val verified = VerifiedEngine.open(store.engine)
        val e = LlamaEngine(
            model = store.modelFile(pin),
            libraryPath = verified?.fdPath,
            threads = WritingFiles.threads(),
            fallbackPath = { verified?.samePath() },
            modelReady = { store.modelInstalled(pin) },
        )
        // the library is loaded now, while the checked file is still open (the model is opened by the first request); one that
        // did not load is not tried again with these paths: the descriptor's number may name another file once it is closed
        val loads = verified != null && e.libraryLoads()
        verified?.close()
        val engine = if (loads) e else LlamaEngine(store.modelFile(pin), libraryPath = null, threads = 1)
        this.engine = engine
        return WritingHelper(engine, template = pin.template).also { helper = it }
    }

    private fun release() {
        runCatching { engine?.close() }
        engine = null
        helper = null
    }
}
