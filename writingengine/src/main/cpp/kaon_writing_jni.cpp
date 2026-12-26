// JNI glue between Kotlin (io.github.namanwtf.kaon.writingengine.LlamaNative) and llama.cpp, for Kaon's writing help
// (docs/WRITING_HELP.md): one small instruct model, opened from a file in the app's private folder that the settings downloaded
// and verified (SHA-256 pin), and one rewrite at a time.
//
// Design notes:
//  * Text crosses as UTF-8 byte arrays both ways (never NewStringUTF / GetStringUTFChars, which use "modified UTF-8").
//  * The prompt is built on the Kotlin side (WritingPrompt), chat template included; here it is only tokenized (special tokens
//    parsed) and run. Greedy decoding: the same text gives the same suggestion, and no random state is kept.
//  * The prompt comes in two parts: a prefix that holds no text of the user (the system message, the same for every request)
//    and the rest. The prefix's state stays in the context between requests, so the next request skips it (about 110 tokens,
//    half a second or more on a phone); everything after it is removed from the context as soon as a request ends.
//  * Cancel is an atomic flag the caller sets from any thread: it stops the prompt's evaluation (llama.cpp's abort callback)
//    and the token loop at the next token. The caller clears it before each request (nativeReset), so that a cancel that comes
//    while a request is starting is never lost.
//  * C++ exceptions never cross the JNI boundary. llama.cpp's log is silenced: it would print the model's metadata to stderr,
//    and nothing here may ever print what is written (only our own short status lines, never text).
//  * The weights are memory-mapped read-only (LLAMA_LOAD_MODE_MMAP, no repacking): they are pages of the file, which the system can drop and read again,
//    not memory of the process. The thread count is the caller's (capped in Kotlin). No other threads, no network, no files
//    written.

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstring>
#include <exception>
#include <new>
#include <stdexcept>
#include <string>
#include <vector>

#include "llama.h"

// Nothing is logged here, not even why a model did not open: the caller gets a status code (docs/WRITING_HELP.md).

// Whether weights are repacked into the CPU's faster layouts at load (a copy of them in the process's memory, instead of the
// read-only pages of the file): see docs/WRITING_HELP.md, "Memory".
#ifndef KAON_REPACK
#define KAON_REPACK false
#endif

namespace {

// what nativeGenerate reports in status[0]
constexpr jint OK = 0;
constexpr jint CANCELLED = 1;
constexpr jint TOO_LONG = 2;
constexpr jint FAILED = 3;

struct Engine {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    int nCtx = 0;
    std::vector<llama_token> prefix;  // the prefix whose state is in the context (no text of the user)
    std::atomic<bool> cancel{false};
};

void quiet(enum ggml_log_level, const char *, void *) {}

bool aborted(void *data) {
    return static_cast<Engine *>(data)->cancel.load(std::memory_order_relaxed);
}

std::string fromBytes(JNIEnv *env, jbyteArray bytes) {
    if (bytes == nullptr) return {};
    jsize n = env->GetArrayLength(bytes);
    std::string out(static_cast<size_t>(n), '\0');
    if (n > 0) env->GetByteArrayRegion(bytes, 0, n, reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

jbyteArray toBytes(JNIEnv *env, const std::string &s) {
    jbyteArray out = env->NewByteArray(static_cast<jsize>(s.size()));
    if (out != nullptr && !s.empty()) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    }
    return out;
}

bool tokenize(const llama_vocab *vocab, const std::string &text, std::vector<llama_token> &out) {
    int n = -llama_tokenize(vocab, text.data(), static_cast<int32_t>(text.size()), nullptr, 0, false, true);
    if (n <= 0) return n == 0;
    out.resize(static_cast<size_t>(n));
    return llama_tokenize(vocab, text.data(), static_cast<int32_t>(text.size()), out.data(), n, false, true) == n;
}

void setStatus(JNIEnv *env, jintArray status, jint code, jint promptTokens, jint outTokens) {
    if (status == nullptr || env->GetArrayLength(status) < 3) return;
    jint v[3] = {code, promptTokens, outTokens};
    env->SetIntArrayRegion(status, 0, 3, v);
}

// fill the batch with tokens at consecutive positions from pos0; logits only for the last one
bool fill(llama_batch_ext *batch, const llama_token *tokens, int n, llama_pos pos0) {
    llama_batch_ext_clear(batch);
    for (int i = 0; i < n; ++i) {
        int idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        if (idx < 0) return false;
        llama_pos pos = pos0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(batch, n - 1, true);
    return true;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_io_github_namanwtf_kaon_writingengine_LlamaNative_nativeOpen(
    JNIEnv *env, jclass, jbyteArray pathBytes, jint threads, jint contextTokens) {
    Engine *e = nullptr;
    try {
        llama_log_set(quiet, nullptr);
        llama_backend_init();
        std::string path = fromBytes(env, pathBytes);
        llama_model_params mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.load_mode = LLAMA_LOAD_MODE_MMAP;
        mp.use_extra_bufts = KAON_REPACK;
        llama_model *model = llama_model_load_from_file(path.c_str(), mp);
        if (model == nullptr) {
            return 0;
        }
        e = new Engine();
        e->model = model;
        e->vocab = llama_model_get_vocab(model);
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = static_cast<uint32_t>(contextTokens);
        cp.n_batch = static_cast<uint32_t>(contextTokens);
        cp.n_ubatch = 256;
        cp.n_seq_max = 1;
        cp.n_threads = threads;
        cp.n_threads_batch = threads;
        cp.no_perf = true;
        cp.abort_callback = aborted;
        cp.abort_callback_data = e;
        e->ctx = llama_init_from_model(model, cp);
        if (e->ctx == nullptr) {
            llama_model_free(model);
            delete e;
            return 0;
        }
        // the prompt goes in one batch: the room is the smaller of the context and the batch (llama.cpp may round either)
        e->nCtx = static_cast<int>(std::min(llama_n_ctx(e->ctx), llama_n_batch(e->ctx)));
        return reinterpret_cast<jlong>(e);
    } catch (const std::exception &) {
    } catch (...) {
    }
    if (e != nullptr) {
        if (e->ctx != nullptr) llama_free(e->ctx);
        if (e->model != nullptr) llama_model_free(e->model);
        delete e;
    }
    return 0;
}

JNIEXPORT jint JNICALL Java_io_github_namanwtf_kaon_writingengine_LlamaNative_nativeCountTokens(
    JNIEnv *env, jclass, jlong handle, jbyteArray textBytes) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr) return -1;
    try {
        std::vector<llama_token> tokens;
        if (!tokenize(e->vocab, fromBytes(env, textBytes), tokens)) return -1;
        return static_cast<jint>(tokens.size());
    } catch (...) {
        return -1;
    }
}

JNIEXPORT void JNICALL Java_io_github_namanwtf_kaon_writingengine_LlamaNative_nativeReset(JNIEnv *, jclass, jlong handle) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e != nullptr) e->cancel.store(false);
}

JNIEXPORT void JNICALL Java_io_github_namanwtf_kaon_writingengine_LlamaNative_nativeCancel(JNIEnv *, jclass, jlong handle) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e != nullptr) e->cancel.store(true);
}

// Evaluates tokens[0, n) at positions from pos0 (logits for the last one). Returns llama_process's code (2: cancelled).
static int run(Engine *e, llama_batch_ext *batch, const llama_token *tokens, int n, llama_pos pos0) {
    for (int done = 0; done < n;) {
        int k = std::min(n - done, e->nCtx);
        if (!fill(batch, tokens + done, k, pos0 + done)) return -1;
        int r = llama_process(e->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (r != 0) return r;
        done += k;
    }
    return 0;
}

// Runs [prefixBytes] + [restBytes] and returns what the model writes after them, at most [maxTokens] tokens, until its
// end-of-text token; status = {code, prompt tokens, written tokens}. Null when nothing came (cancelled, too long, failed).
JNIEXPORT jbyteArray JNICALL Java_io_github_namanwtf_kaon_writingengine_LlamaNative_nativeGenerate(
    JNIEnv *env, jclass, jlong handle, jbyteArray prefixBytes, jbyteArray restBytes, jint maxTokens, jintArray status) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr) {
        setStatus(env, status, FAILED, 0, 0);
        return nullptr;
    }
    llama_batch_ext *batch = nullptr;
    llama_sampler *sampler = nullptr;
    llama_memory_t mem = llama_get_memory(e->ctx);
    jint code = FAILED;
    int nPrompt = 0;
    int nOut = 0;
    std::string out;
    try {
        std::vector<llama_token> prefix, rest;
        if (!tokenize(e->vocab, fromBytes(env, prefixBytes), prefix) || !tokenize(e->vocab, fromBytes(env, restBytes), rest) ||
            rest.empty()) {
            throw std::runtime_error("tokens");
        }
        int nPrefix = static_cast<int>(prefix.size());
        int nRest = static_cast<int>(rest.size());
        nPrompt = nPrefix + nRest;
        if (nPrompt + 1 > e->nCtx) {
            setStatus(env, status, TOO_LONG, nPrompt, 0);
            return nullptr;
        }
        int budget = maxTokens;
        if (nPrompt + budget > e->nCtx) budget = e->nCtx - nPrompt;
        batch = llama_batch_ext_init(e->ctx);
        sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
        if (batch == nullptr || sampler == nullptr) throw std::runtime_error("alloc");
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
        code = OK;
        // the prefix's state when it is the one kept; else a fresh start with it (nothing else is ever kept)
        bool kept = nPrefix > 0 && e->prefix == prefix && llama_memory_seq_rm(mem, 0, nPrefix, -1);
        if (!kept) {
            llama_memory_clear(mem, true);
            e->prefix.clear();
            if (nPrefix > 0) {
                int r = run(e, batch, prefix.data(), nPrefix, 0);
                if (r != 0) code = (r == 2 || e->cancel.load()) ? CANCELLED : FAILED;
                else e->prefix = prefix;
            }
        }
        int pos = nPrefix;
        if (code == OK) {
            int r = e->cancel.load() ? 2 : run(e, batch, rest.data(), nRest, pos);
            if (r != 0) code = (r == 2 || e->cancel.load()) ? CANCELLED : FAILED;
            pos += nRest;
        }
        while (code == OK && nOut < budget) {
            if (e->cancel.load()) {
                code = CANCELLED;
                break;
            }
            llama_token next = llama_sampler_sample(sampler, e->ctx, -1);
            if (llama_vocab_is_eog(e->vocab, next)) break;
            char piece[256];
            int len = llama_token_to_piece(e->vocab, next, piece, sizeof(piece), 0, false);
            if (len < 0) {
                code = FAILED;
                break;
            }
            out.append(piece, static_cast<size_t>(len));
            ++nOut;
            if (nOut >= budget) break;
            int r = run(e, batch, &next, 1, pos);
            if (r != 0) {
                code = (r == 2 || e->cancel.load()) ? CANCELLED : FAILED;
                break;
            }
            pos += 1;
        }
    } catch (const std::bad_alloc &) {
        code = FAILED;
    } catch (const std::exception &) {
        code = FAILED;
    } catch (...) {
        code = FAILED;
    }
    if (batch != nullptr) llama_batch_ext_free(batch);
    if (sampler != nullptr) llama_sampler_free(sampler);
    // nothing of this request stays in memory once it is answered: only the prefix (no text of the user) is kept
    if (e->prefix.empty() || !llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(e->prefix.size()), -1)) {
        llama_memory_clear(mem, true);
        e->prefix.clear();
    }
    setStatus(env, status, code, nPrompt, nOut);
    if (code != OK) return nullptr;
    return toBytes(env, out);
}

JNIEXPORT void JNICALL Java_io_github_namanwtf_kaon_writingengine_LlamaNative_nativeClose(JNIEnv *, jclass, jlong handle) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e == nullptr) return;
    if (e->ctx != nullptr) llama_free(e->ctx);
    if (e->model != nullptr) llama_model_free(e->model);
    delete e;
}

}  // extern "C"
