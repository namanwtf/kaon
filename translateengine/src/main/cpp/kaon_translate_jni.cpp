// JNI glue between Kotlin (io.github.namanwtf.kaon.translateengine.BergamotNative) and the Bergamot translator.
//
// Design notes:
//  * A model is opened from files in the app's private folder, which the settings downloaded and verified (SHA-256 pins).
//    The configuration (paths and decoding options) is built on the Kotlin side and handed over as YAML text.
//  * Text crosses as UTF-8 byte arrays both ways (never NewStringUTF / GetStringUTFChars, which use "modified UTF-8").
//  * C++ exceptions never cross the JNI boundary, and Marian's ABORT throws instead of ending the process
//    (setThrowExceptionOnAbort): a damaged file is an error the keyboard shows, not a crash.
//  * One blocking service for all open handles (sharedService): Bergamot's service creates Marian's loggers, which are
//    process-wide by name, so a second service while one lives fails ("logger with name 'general' already exists"). The
//    service lives while a handle does and goes with the last one (its loggers dropped). The caller serialises the calls
//    (one background thread).
//  * Marian installs its own handlers for SIGSEGV and SIGFPE and its own std::terminate handler when it creates its loggers.
//    The runtime that hosts us (ART on a phone, HotSpot in the tests) relies on its own SIGSEGV handling, so every entry
//    point puts the handlers back as they were (HandlerGuard).
//  * Nothing here talks to the network, starts threads of its own or writes files.

#include <jni.h>
#include <signal.h>

#include <exception>
#include <memory>
#include <mutex>
#include <new>
#include <string>
#include <utility>
#include <vector>

#include "common/logging.h"
#include "translator/parser.h"
#include "translator/response_options.h"
#include "translator/service.h"

#ifdef KAON_HOST_JNI
#include <cstdio>
#define LOGE(...) std::fprintf(stderr, __VA_ARGS__)
#else
#include <android/log.h>
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "KaonTranslate", __VA_ARGS__)
#endif

namespace {

using marian::bergamot::BlockingService;
using marian::bergamot::ResponseOptions;
using marian::bergamot::TranslationModel;

struct Engine {
    std::shared_ptr<BlockingService> service;  // destroyed after the model (members go in reverse order)
    std::shared_ptr<TranslationModel> model;
};

std::once_flag abortFlag;

// The one service of the open handles (see the notes above): made on the first open, kept by every handle, gone with the last.
std::mutex serviceMutex;
std::weak_ptr<BlockingService> serviceOfHandles;

std::shared_ptr<BlockingService> sharedService() {
    std::lock_guard<std::mutex> lock(serviceMutex);
    if (auto s = serviceOfHandles.lock()) return s;
    BlockingService::Config serviceConfig;
    serviceConfig.cacheSize = 0;  // nothing typed is kept after its translation is returned
    serviceConfig.logger.level = "off";
    auto s = std::make_shared<BlockingService>(serviceConfig);
    serviceOfHandles = s;
    return s;
}

// Restores the process's SIGSEGV / SIGFPE handlers and std::terminate handler on scope exit.
class HandlerGuard {
 public:
    HandlerGuard() : terminate_(std::get_terminate()) {
        sigaction(SIGSEGV, nullptr, &segv_);
        sigaction(SIGFPE, nullptr, &fpe_);
    }
    ~HandlerGuard() {
        sigaction(SIGSEGV, &segv_, nullptr);
        sigaction(SIGFPE, &fpe_, nullptr);
        std::set_terminate(terminate_);
    }
    HandlerGuard(const HandlerGuard &) = delete;
    HandlerGuard &operator=(const HandlerGuard &) = delete;

 private:
    struct sigaction segv_ {};
    struct sigaction fpe_ {};
    std::terminate_handler terminate_;
};

std::string fromBytes(JNIEnv *env, jbyteArray bytes) {
    if (bytes == nullptr) return {};
    jsize n = env->GetArrayLength(bytes);
    std::string out(static_cast<size_t>(n), '\0');
    if (n > 0) env->GetByteArrayRegion(bytes, 0, n, reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

jbyteArray toBytes(JNIEnv *env, const std::string &s) {
    jbyteArray out = env->NewByteArray(static_cast<jsize>(s.size()));
    if (out == nullptr) return nullptr;  // OutOfMemoryError is pending
    if (!s.empty()) env->SetByteArrayRegion(out, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    return out;
}

Engine *engineOf(jlong handle) { return reinterpret_cast<Engine *>(static_cast<intptr_t>(handle)); }

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_io_github_namanwtf_kaon_translateengine_BergamotNative_nativeOpen(JNIEnv *env, jclass, jbyteArray configYaml) {
    HandlerGuard guard;
    std::call_once(abortFlag, [] { marian::setThrowExceptionOnAbort(true); });
    std::string config = fromBytes(env, configYaml);
    try {
        auto engine = std::make_unique<Engine>();
        engine->service = sharedService();
        auto options = marian::bergamot::parseOptionsFromString(config, /*validate=*/false);
        engine->model = std::make_shared<TranslationModel>(options, /*replicas=*/1);
        return static_cast<jlong>(reinterpret_cast<intptr_t>(engine.release()));
    } catch (const std::bad_alloc &) {
        LOGE("open: out of memory\n");
    } catch (const std::exception &e) {
        LOGE("open: %s\n", e.what());
    } catch (...) {
        LOGE("open: unknown error\n");
    }
    return 0;
}

// The longest text accepted, in UTF-8 bytes: Translator.MAX_CHARS (2000) UTF-16 units take at most 4 bytes each (a surrogate
// pair, two units, is 4 bytes; any other unit at most 3), and a little room. The Kotlin side refuses longer text first; this
// keeps the engine safe from any other caller.
static constexpr jsize kMaxTextBytes = 4 * 2000 + 8;

// Translates [text] with [first], then (when [second] is not 0) the result with [second] (a pivot through English).
// Returns the UTF-8 translation, or null on an error.
JNIEXPORT jbyteArray JNICALL
Java_io_github_namanwtf_kaon_translateengine_BergamotNative_nativeTranslate(JNIEnv *env, jclass, jlong first, jlong second,
                                                                            jbyteArray text) {
    Engine *a = engineOf(first);
    Engine *b = engineOf(second);
    if (a == nullptr || text == nullptr) return nullptr;
    if (env->GetArrayLength(text) > kMaxTextBytes) {
        LOGE("translate: text too long\n");
        return nullptr;
    }
    HandlerGuard guard;
    try {
        std::vector<std::string> sources;
        sources.emplace_back(fromBytes(env, text));
        std::vector<ResponseOptions> options(1);
        std::string out;
        if (b == nullptr) {
            auto responses = a->service->translateMultiple(a->model, std::move(sources), options);
            if (!responses.empty()) out = responses.front().target.text;
        } else {
            auto responses = a->service->pivotMultiple(a->model, b->model, std::move(sources), options);
            if (!responses.empty()) out = responses.front().target.text;
        }
        return toBytes(env, out);
    } catch (const std::bad_alloc &) {
        LOGE("translate: out of memory\n");
    } catch (const std::exception &e) {
        LOGE("translate: %s\n", e.what());
    } catch (...) {
        LOGE("translate: unknown error\n");
    }
    return nullptr;
}

JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_translateengine_BergamotNative_nativeClose(JNIEnv *, jclass, jlong handle) {
    Engine *e = engineOf(handle);
    if (e == nullptr) return;
    HandlerGuard guard;
    try {
        delete e;
    } catch (...) {
    }
}

}  // extern "C"
