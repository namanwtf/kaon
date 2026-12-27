package io.github.namanwtf.kaon.translation

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import io.github.namanwtf.kaon.ime.Transliteration
import io.github.namanwtf.kaon.prediction.translit.TranslitTable
import io.github.namanwtf.kaon.prediction.translit.Transliterator
import io.github.namanwtf.kaon.translate.EngineConfig
import io.github.namanwtf.kaon.translate.Translator
import io.github.namanwtf.kaon.translateengine.BergamotEngine

/**
 * The translation engine's home: a bound service in its own process (`:translate`, see the manifest), not exported, so only
 * Kaon's keyboard binds it, and only while its translation bar is in use ([TranslationClient]).
 *
 * Why a process of its own: the engine needs 40 to 120 MB while models are open, and it is native code with its own crash
 * handlers. Here a crash, an out-of-memory kill or a damaged model ends this process only; the keyboard sees the service go
 * and says so on its bar. When the keyboard unbinds (a minute after the last translation, or when the keyboard goes) the models
 * are closed and their memory is given back.
 *
 * Every request runs on one background thread, in order; a request with a newer one already waiting is skipped (the keyboard
 * only shows the newest). Nothing is written anywhere: the text is translated and answered, then forgotten.
 */
class TranslationService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler
    private lateinit var messenger: Messenger

    private var engine: BergamotEngine? = null
    private var translator: Translator? = null

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("kaon-translate").apply { start() }
        worker = Handler(thread.looper) { msg ->
            if (msg.what == TranslationProtocol.MSG_TRANSLATE) handle(msg)
            true
        }
        messenger = Messenger(worker)
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        worker.post { release() }
        return false
    }

    override fun onDestroy() {
        worker.post { release() }
        thread.quitSafely()
        super.onDestroy()
    }

    private fun handle(msg: Message) {
        val data = msg.data
        val id = data.getInt(TranslationProtocol.KEY_ID)
        val reply = msg.replyTo
        val answer = when {
            // the keyboard waits for the newest request only
            worker.hasMessages(TranslationProtocol.MSG_TRANSLATE) -> TranslationProtocol.Answer(id, TranslationProtocol.Kind.SKIPPED)
            !TranslationModels.supported(this) -> TranslationProtocol.Answer(id, TranslationProtocol.Kind.UNSUPPORTED)
            else -> {
                val text = data.getString(TranslationProtocol.KEY_TEXT).orEmpty()
                val from = data.getString(TranslationProtocol.KEY_FROM).orEmpty()
                val to = data.getString(TranslationProtocol.KEY_TO).orEmpty()
                val result = try {
                    translator().translate(text, from, to)
                } catch (e: OutOfMemoryError) {
                    release()
                    Translator.Result.Failed("memory")
                } catch (e: RuntimeException) {
                    Translator.Result.Failed(e.javaClass.simpleName)
                }
                if (result is Translator.Result.Failed) Log.w(TAG, "translation failed: ${result.reason}") // never the text
                TranslationProtocol.answerOf(id, result)
            }
        }
        if (reply == null) return
        try {
            reply.send(Message.obtain(null, TranslationProtocol.MSG_RESULT).apply { this.data = TranslationProtocol.answer(answer) })
        } catch (_: RemoteException) {
            // the keyboard went meanwhile
        }
    }

    private fun translator(): Translator {
        translator?.let { return it }
        val store = TranslationModels.store(this)
        // a phone short of memory: a smaller workspace for Marian (TranslationModels.lowMemory)
        val workspace = if (TranslationModels.lowMemory(this)) TranslationModels.LOW_MEMORY_WORKSPACE_MB else EngineConfig.DEFAULT_WORKSPACE_MB
        // the engine the settings downloaded, opened once and its SHA-256 checked in full through that open file, which is
        // what is loaded (VerifiedEngine; null: none, or not the pinned file: nothing is loaded and nothing translates)
        val verified = VerifiedEngine.open(TranslationModels.engine(this))
        if (verified == null) Log.w(TAG, "no verified translation engine on the phone")
        // translate-engine-1 (kept from 0.1.37) holds one model at a time. What this process loaded first stays loaded until
        // the process ends, even when the settings updated the engine meanwhile: that decides, not the file on the disk now.
        val older = loadedOlder ?: (verified != null && verified.pin != TranslationModels.engine(this).pin)
        val checked = BergamotEngine(
            store, libraryPath = verified?.fdPath, workspaceMb = workspace, fallbackPath = { verified?.samePath() }, oneModelAtATime = older,
        )
        // loaded now, while the checked file is still open, then let go of; an engine that did not load is never tried again
        // with these paths (the descriptor's number may name another file once closed): nothing translates, as without one
        var ok = false
        if (verified != null) {
            ok = checked.available()
            if (ok && loadedOlder == null) loadedOlder = older
            Log.i(TAG, if (ok) "engine loaded from ${if (checked.loadedFrom() == verified.fdPath) "the checked open file" else "its path"}" else "the engine did not load")
            verified.close()
        }
        val e = if (ok) checked else BergamotEngine(store, libraryPath = null, workspaceMb = workspace, oneModelAtATime = loadedOlder == true)
        engine = e
        return Translator(e, store, hinglish()).also { translator = it }
    }

    /** Hinglish to Devanagari with the keyboard's own table (read once, when the first Hindi text comes). */
    private fun hinglish(): (String) -> String? {
        var table: Transliterator? = null
        return { word ->
            val t = table ?: Transliterator(runCatching { assets.open(Transliteration.TABLE_ASSET).use(TranslitTable::read) }.getOrNull()).also { table = it }
            t.choices(word, 1).best
        }
    }

    private fun release() {
        runCatching { engine?.close() }
        engine = null
        translator = null
    }

    private companion object {
        const val TAG = "KaonTranslate"

        /** Whether the engine this process loaded is an older one (translate-engine-1); null until one is loaded. */
        @Volatile
        var loadedOlder: Boolean? = null
    }
}
