// JNI glue between Kotlin (io.github.namanwtf.kaon.voice.engine.WhisperNative) and whisper.cpp.
//
// Design notes:
//  * Models are loaded either from an APK asset (streamed through an AAsset, no extra copy in memory) or from a
//    file (a model the user imported).
//  * Audio comes in as 16 kHz mono float PCM. Text goes out as UTF-8 byte arrays (never NewStringUTF: a segment
//    can end in the middle of a multi-byte character, which would abort the VM under CheckJNI). Strings coming in
//    are read as UTF-16 and converted to real UTF-8 here (GetStringUTFChars would give "modified UTF-8").
//  * Cancellation has two forms: a sticky "cancel everything" flag (set once, never reset) and a per-decode
//    ticket (aborts exactly one partial decode without touching the final that follows it).
//  * C++ exceptions never cross the JNI boundary: every entry point that calls into whisper.cpp is wrapped.
//  * Speech detection uses whisper.cpp's Silero VAD in its streaming form (LSTM state kept between calls).
//  * Nothing here talks to the network, spawns background threads of its own, or keeps state between sessions.

#include <jni.h>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>

#include <atomic>
#include <cstdint>
#include <cstring>
#include <new>
#include <string>
#include <vector>

#include "whisper.h"

#define TAG "KaonWhisper"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

struct Engine {
    whisper_context * ctx = nullptr;
    // Sticky: once set (by a cancelled or ended dictation) every decode on this engine stops. Never reset.
    std::atomic<bool> cancel_all{false};
    // Ticket of the decode currently running (0 = none) and the ticket someone asked to abort.
    std::atomic<int> current_ticket{0};
    std::atomic<int> abort_ticket{0};

    bool should_abort() const {
        if (cancel_all.load(std::memory_order_relaxed)) return true;
        int cur = current_ticket.load(std::memory_order_relaxed);
        return cur != 0 && abort_ticket.load(std::memory_order_relaxed) == cur;
    }
};

struct Vad {
    whisper_vad_context * ctx = nullptr;
};

// Only errors from whisper.cpp/ggml reach logcat; its info logging is far too chatty.
void log_cb(enum ggml_log_level level, const char * text, void *) {
    if (level >= GGML_LOG_LEVEL_ERROR) {
        __android_log_write(ANDROID_LOG_ERROR, TAG, text);
    }
}

// --- asset-backed model loader -------------------------------------------------------------------

size_t asset_read(void * ctx, void * out, size_t n) {
    int r = AAsset_read(static_cast<AAsset *>(ctx), out, n);
    return r < 0 ? 0 : static_cast<size_t>(r);
}
bool asset_eof(void * ctx) {
    return AAsset_getRemainingLength64(static_cast<AAsset *>(ctx)) <= 0;
}
// The loader's close is a no-op on purpose: whisper_init_with_params closes the loader on every path in the
// pinned whisper.cpp (v1.9.6, src/whisper.cpp ~3853/3859) but whisper_vad_init_with_params never does, so the
// asset would leak once per dictation. Relying on either behaviour is fragile; we always close the asset
// ourselves right after the init call. Re-check this when updating the submodule.
void asset_close_noop(void *) {}

AAsset * open_asset(JNIEnv * env, jobject assetManager, const std::string & path) {
    if (assetManager == nullptr || path.empty()) return nullptr;
    AAssetManager * mgr = AAssetManager_fromJava(env, assetManager);
    if (mgr == nullptr) return nullptr;
    return AAssetManager_open(mgr, path.c_str(), AASSET_MODE_STREAMING);
}

// Java strings are UTF-16; GetStringUTFChars would return "modified UTF-8" (NUL as C0 80, supplementary
// characters as surrogate pairs). Convert properly. Unpaired surrogates become U+FFFD.
bool to_utf8(JNIEnv * env, jstring s, std::string & out) {
    out.clear();
    if (s == nullptr) return false;
    const jsize n = env->GetStringLength(s);
    const jchar * u = env->GetStringChars(s, nullptr);
    if (u == nullptr) return false;
    out.reserve(static_cast<size_t>(n) * 3);
    auto put = [&out](uint32_t cp) {
        if (cp < 0x80) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    };
    for (jsize i = 0; i < n; i++) {
        uint32_t c = u[i];
        if (c >= 0xD800 && c <= 0xDBFF && i + 1 < n && u[i + 1] >= 0xDC00 && u[i + 1] <= 0xDFFF) {
            c = 0x10000 + ((c - 0xD800) << 10) + (u[i + 1] - 0xDC00);
            i++;
        } else if (c >= 0xD800 && c <= 0xDFFF) {
            c = 0xFFFD;
        }
        put(c);
    }
    env->ReleaseStringChars(s, u);
    return true;
}

// Flash attention for the models loaded from now on (WhisperContext.load sets it right before a load). On by default, as
// in whisper.cpp itself: it lowers the peak memory of a dictation (docs/VOICE.md, "Memory").
std::atomic<bool> g_flash_attn{true};

whisper_context_params model_params() {
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;     // CPU only: smaller, more predictable, no vendor drivers
    cp.flash_attn = g_flash_attn.load();
    return cp;
}

bool abort_cb(void * user) {
    return static_cast<Engine *>(user)->should_abort();
}
bool encoder_begin_cb(whisper_context *, whisper_state *, void * user) {
    return !static_cast<Engine *>(user)->should_abort();
}

// Returns null with a Java exception pending (OutOfMemoryError) on failure.
jbyteArray to_bytes(JNIEnv * env, const char * s) {
    size_t n = s ? std::strlen(s) : 0;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(n));
    if (out == nullptr) return nullptr;
    if (n) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(n), reinterpret_cast<const jbyte *>(s));
        if (env->ExceptionCheck()) { env->DeleteLocalRef(out); return nullptr; }
    }
    return out;
}

jlong wrap_engine(whisper_context * ctx) {
    if (ctx == nullptr) return 0;
    auto * e = new (std::nothrow) Engine();
    if (e == nullptr) { whisper_free(ctx); return 0; }
    e->ctx = ctx;
    return reinterpret_cast<jlong>(e);
}

jlong wrap_vad(whisper_vad_context * ctx) {
    if (ctx == nullptr) return 0;
    auto * v = new (std::nothrow) Vad();
    if (v == nullptr) { whisper_vad_free(ctx); return 0; }
    // The LSTM's hidden and cell state live in a buffer from ggml_aligned_malloc that whisper_vad_init_* never clears (the
    // pinned v1.9.6: only whisper_vad_detect_speech clears it, and the streaming whisper_vad_detect_speech_no_reset used
    // here does not). A recycled heap block (the keyboard's process has run the speech model and much else) left the
    // detector starting from garbage: on the emulator it then called a clear recording silence. Start from zero.
    try {
        whisper_vad_reset_state(ctx);
    } catch (...) {
    }
    v->ctx = ctx;
    return reinterpret_cast<jlong>(v);
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *) {
    whisper_log_set(log_cb, nullptr);
    return JNI_VERSION_1_6;
}

// ---------------------------------------------------------------- speech model

JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_setFlashAttention(JNIEnv *, jclass, jboolean enabled) {
    g_flash_attn.store(enabled == JNI_TRUE);
}

JNIEXPORT jlong JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_initFromAsset(JNIEnv * env, jclass, jobject assetManager, jstring path) {
    std::string p;
    if (!to_utf8(env, path, p)) return 0;
    AAsset * asset = open_asset(env, assetManager, p);
    if (asset == nullptr) return 0;
    whisper_context * ctx = nullptr;
    try {
        whisper_model_loader loader = {asset, asset_read, asset_eof, asset_close_noop};
        ctx = whisper_init_with_params(&loader, model_params());
    } catch (...) {
        LOGE("exception while loading the speech model");
        ctx = nullptr;
    }
    AAsset_close(asset);
    return wrap_engine(ctx);
}

JNIEXPORT jlong JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_initFromFile(JNIEnv * env, jclass, jstring path) {
    std::string p;
    if (!to_utf8(env, path, p) || p.empty()) return 0;
    whisper_context * ctx = nullptr;
    try {
        ctx = whisper_init_from_file_with_params(p.c_str(), model_params());
    } catch (...) {
        LOGE("exception while loading the speech model");
    }
    return wrap_engine(ctx);
}

// The Kotlin side guarantees that free is never called while another call on the same handle is running
// (WhisperContext holds a read/write lock around every use of the handle).
JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_free(JNIEnv *, jclass, jlong handle) {
    auto * e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr) return;
    try {
        if (e->ctx) whisper_free(e->ctx);
    } catch (...) {
    }
    delete e;
}

/** Sticky: aborts the running decode and makes every later one return immediately. */
JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_setCancelled(JNIEnv *, jclass, jlong handle) {
    auto * e = reinterpret_cast<Engine *>(handle);
    if (e) e->cancel_all.store(true);
}

/** Aborts the decode that was started with this ticket (if it is the running one); later decodes are unaffected. */
JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_abortTicket(JNIEnv *, jclass, jlong handle, jint ticket) {
    auto * e = reinterpret_cast<Engine *>(handle);
    if (e && ticket != 0) e->abort_ticket.store(ticket);
}

JNIEXPORT jboolean JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_isMultilingual(JNIEnv *, jclass, jlong handle) {
    auto * e = reinterpret_cast<Engine *>(handle);
    return e && e->ctx && whisper_is_multilingual(e->ctx) ? JNI_TRUE : JNI_FALSE;
}

/**
 * Runs the model on one utterance. Result: array of byte arrays, element 0 = detected/forced language code
 * (ASCII), the rest = segment texts (UTF-8). Returns null on failure or when cancelled.
 *  - audioCtx: 0 = full 30 s encoder window (best quality); smaller values trade accuracy for speed
 *    (used for partial results only).
 *  - fast: greedy decoding without temperature fallback.
 *  - ticket: non-zero identifies this decode for abortTicket(); 0 = cannot be aborted individually.
 */
static jobjectArray transcribe_impl(
        JNIEnv * env, jlong handle, jfloatArray pcm, jint nSamples, jstring language,
        jint threads, jint audioCtx, jboolean fast, jstring prompt, jint ticket, jint maxTokens) {
    auto * e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr || e->ctx == nullptr || pcm == nullptr || nSamples <= 0) return nullptr;
    if (nSamples > env->GetArrayLength(pcm)) return nullptr;
    if (e->cancel_all.load()) return nullptr;   // a cancel that landed before we started stays cancelled

    std::string langStr;
    if (!to_utf8(env, language, langStr) || langStr.empty()) langStr = "auto";
    std::string promptStr;
    if (prompt != nullptr && !to_utf8(env, prompt, promptStr)) promptStr.clear();

    e->current_ticket.store(ticket);
    jfloat * samples = env->GetFloatArrayElements(pcm, nullptr);
    if (samples == nullptr) { e->current_ticket.store(0); return nullptr; }

    int rc = -1;
    try {
        whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        p.n_threads = threads > 0 ? threads : 2;
        p.translate = false;
        p.language = langStr.c_str();   // "auto" = detect
        p.detect_language = false;      // (true would only detect and return)
        p.print_progress = false;
        p.print_realtime = false;
        p.print_special = false;
        p.print_timestamps = false;
        p.no_context = true;
        p.no_timestamps = true;
        p.single_segment = fast == JNI_TRUE;
        p.suppress_blank = true;
        p.suppress_nst = true;          // no [Music], (applause) ... tokens
        p.greedy.best_of = 1;
        p.temperature_inc = fast == JNI_TRUE ? 0.0f : 0.2f;
        p.audio_ctx = audioCtx;
        if (maxTokens > 0) p.max_tokens = maxTokens;   // live previews only: a short window must not run on
        p.initial_prompt = promptStr.empty() ? nullptr : promptStr.c_str();
        p.abort_callback = abort_cb;
        p.abort_callback_user_data = e;
        p.encoder_begin_callback = encoder_begin_cb;
        p.encoder_begin_callback_user_data = e;
        rc = whisper_full(e->ctx, p, samples, nSamples);
    } catch (...) {
        LOGE("exception during transcription");
        rc = -1;
    }
    env->ReleaseFloatArrayElements(pcm, samples, JNI_ABORT);
    const bool aborted = e->should_abort();
    e->current_ticket.store(0);
    if (rc != 0 || aborted) return nullptr;

    int n = whisper_full_n_segments(e->ctx);
    jclass byteArrayClass = env->FindClass("[B");
    if (byteArrayClass == nullptr) return nullptr;
    jobjectArray out = env->NewObjectArray(n + 1, byteArrayClass, nullptr);
    env->DeleteLocalRef(byteArrayClass);
    if (out == nullptr) return nullptr;
    int lid = whisper_full_lang_id(e->ctx);
    const char * code = lid >= 0 ? whisper_lang_str(lid) : "";
    jbyteArray langBytes = to_bytes(env, code);
    if (langBytes == nullptr) return nullptr;   // OutOfMemoryError pending
    env->SetObjectArrayElement(out, 0, langBytes);
    env->DeleteLocalRef(langBytes);
    for (int i = 0; i < n; i++) {
        jbyteArray b = to_bytes(env, whisper_full_get_segment_text(e->ctx, i));
        if (b == nullptr) return nullptr;       // OutOfMemoryError pending
        env->SetObjectArrayElement(out, i + 1, b);
        env->DeleteLocalRef(b);
        if (env->ExceptionCheck()) return nullptr;
    }
    return out;
}

JNIEXPORT jobjectArray JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_transcribe(
        JNIEnv * env, jclass, jlong handle, jfloatArray pcm, jint nSamples, jstring language,
        jint threads, jint audioCtx, jboolean fast, jstring prompt, jint ticket) {
    return transcribe_impl(env, handle, pcm, nSamples, language, threads, audioCtx, fast, prompt, ticket, 0);
}

/**
 * A live preview ("Show words as I speak"): the fast mode of transcribe() with the encoder window audioCtx and at most
 * maxTokens text tokens, so that a short window that sets the decoder repeating itself stops early.
 */
JNIEXPORT jobjectArray JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_transcribePreview(
        JNIEnv * env, jclass, jlong handle, jfloatArray pcm, jint nSamples, jstring language,
        jint threads, jint audioCtx, jstring prompt, jint ticket, jint maxTokens) {
    return transcribe_impl(env, handle, pcm, nSamples, language, threads, audioCtx, JNI_TRUE, prompt, ticket, maxTokens);
}

// ---------------------------------------------------------------- Silero VAD (streaming)

JNIEXPORT jlong JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_vadInitFromAsset(JNIEnv * env, jclass, jobject assetManager, jstring path) {
    std::string p;
    if (!to_utf8(env, path, p)) return 0;
    AAsset * asset = open_asset(env, assetManager, p);
    if (asset == nullptr) return 0;
    whisper_vad_context * ctx = nullptr;
    try {
        whisper_model_loader loader = {asset, asset_read, asset_eof, asset_close_noop};
        whisper_vad_context_params vp = whisper_vad_default_context_params();
        vp.n_threads = 1;
        vp.use_gpu = false;
        ctx = whisper_vad_init_with_params(&loader, vp);
    } catch (...) {
        LOGE("exception while loading the VAD model");
        ctx = nullptr;
    }
    AAsset_close(asset);   // whisper_vad_init_with_params never closes the loader (v1.9.6), see asset_close_noop
    return wrap_vad(ctx);
}

JNIEXPORT jlong JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_vadInitFromFile(JNIEnv * env, jclass, jstring path) {
    std::string p;
    if (!to_utf8(env, path, p) || p.empty()) return 0;
    whisper_vad_context * ctx = nullptr;
    try {
        whisper_vad_context_params vp = whisper_vad_default_context_params();
        vp.n_threads = 1;
        vp.use_gpu = false;
        ctx = whisper_vad_init_from_file_with_params(p.c_str(), vp);
    } catch (...) {
        LOGE("exception while loading the VAD model");
    }
    return wrap_vad(ctx);
}

JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_vadFree(JNIEnv *, jclass, jlong handle) {
    auto * v = reinterpret_cast<Vad *>(handle);
    if (v == nullptr) return;
    try {
        if (v->ctx) whisper_vad_free(v->ctx);
    } catch (...) {
    }
    delete v;
}

JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_vadReset(JNIEnv *, jclass, jlong handle) {
    auto * v = reinterpret_cast<Vad *>(handle);
    if (v == nullptr || v->ctx == nullptr) return;
    try {
        whisper_vad_reset_state(v->ctx);
    } catch (...) {
    }
}

/**
 * Feeds nSamples (a multiple of the 512-sample frame) to the streaming VAD and writes one speech probability
 * per frame into out. Returns the number of probabilities written, or -1 on failure.
 */
JNIEXPORT jint JNICALL
Java_io_github_namanwtf_kaon_voice_engine_WhisperNative_vadProcess(
        JNIEnv * env, jclass, jlong handle, jfloatArray pcm, jint nSamples, jfloatArray out) {
    auto * v = reinterpret_cast<Vad *>(handle);
    if (v == nullptr || v->ctx == nullptr || pcm == nullptr || out == nullptr || nSamples <= 0) return -1;
    if (nSamples > env->GetArrayLength(pcm)) return -1;
    jfloat * samples = env->GetFloatArrayElements(pcm, nullptr);
    if (samples == nullptr) return -1;
    bool ok = false;
    try {
        ok = whisper_vad_detect_speech_no_reset(v->ctx, samples, nSamples);
    } catch (...) {
        LOGE("exception during voice-activity detection");
    }
    env->ReleaseFloatArrayElements(pcm, samples, JNI_ABORT);
    if (!ok) return -1;
    int n = whisper_vad_n_probs(v->ctx);
    int cap = env->GetArrayLength(out);
    if (n > cap) n = cap;
    if (n < 0) return -1;
    env->SetFloatArrayRegion(out, 0, n, whisper_vad_probs(v->ctx));
    return n;
}

}  // extern "C"
