// JNI glue of the voice packs' speech engine (TinyASR, Apache-2.0, https://github.com/dkaraush/tinyasr; docs/VOICE.md, "Voice
// packs"). Linked with TinyASR's C library into libkaontinyasr.so by tools/voice/build_tinyasr.sh: a download, never part of
// the APK, loaded with System.load only after its SHA-256 matched the pin compiled into the app (TinyAsrNative).
//
// One recognition = one utterance the dictation session found (its own voice detector and endpointer, as for Whisper): the
// audio is fed to TinyASR's full-context file pass in one-second pieces, and between pieces (and before the last step) the decode
// looks at its cancel and abort flags: a cancel stops it at the next of those points, and the result is never delivered. Nothing is written anywhere and nothing goes online:
// TinyASR has no network code and no file output; it reads only the two model files given to the load.
#include <jni.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

typedef struct {
    tinyasr_models *m;
    atomic_int cancel_all;    // sticky: the session is closing
    atomic_int current;       // the ticket of the decode that runs (0: none, or not abortable)
    atomic_int aborted;       // the ticket aborted on its own
} Engine;

static int should_stop(Engine *e, int ticket) {
    return atomic_load(&e->cancel_all) || (ticket != 0 && atomic_load(&e->aborted) == ticket);
}

// Appends the "text" values of a TinyASR JSON array of words to out, separated by single spaces, except before a word marked
// "join": true (written without a space before it: Chinese characters, Korean syllables of one word, Khmer).
typedef struct { char *p; size_t n, cap; } Buf;
static int buf_put(Buf *b, const char *s, size_t n) {
    if (b->n + n + 1 > b->cap) {
        size_t cap = b->cap ? b->cap * 2 : 1024;
        while (cap < b->n + n + 1) cap *= 2;
        char *q = realloc(b->p, cap);
        if (!q) return 0;
        b->p = q; b->cap = cap;
    }
    memcpy(b->p + b->n, s, n);
    b->n += n;
    b->p[b->n] = 0;
    return 1;
}
static void put_utf8(Buf *b, uint32_t c) {
    char u[4]; size_t n;
    if (c < 0x80) { u[0] = (char) c; n = 1; }
    else if (c < 0x800) { u[0] = (char) (0xC0 | (c >> 6)); u[1] = (char) (0x80 | (c & 0x3F)); n = 2; }
    else if (c < 0x10000) { u[0] = (char) (0xE0 | (c >> 12)); u[1] = (char) (0x80 | ((c >> 6) & 0x3F)); u[2] = (char) (0x80 | (c & 0x3F)); n = 3; }
    else { u[0] = (char) (0xF0 | (c >> 18)); u[1] = (char) (0x80 | ((c >> 12) & 0x3F)); u[2] = (char) (0x80 | ((c >> 6) & 0x3F)); u[3] = (char) (0x80 | (c & 0x3F)); n = 4; }
    buf_put(b, u, n);
}
static int hex4(const char *s, uint32_t *v) {
    *v = 0;
    for (int i = 0; i < 4; i++) {
        char c = s[i]; uint32_t d;
        if (c >= '0' && c <= '9') d = c - '0'; else if (c >= 'a' && c <= 'f') d = c - 'a' + 10; else if (c >= 'A' && c <= 'F') d = c - 'A' + 10; else return 0;
        *v = *v * 16 + d;
    }
    return 1;
}
// The end of the JSON string that starts at s (just after its opening quote): its closing quote, or the end of the text.
static const char *string_end(const char *s) {
    while (*s && *s != '"') s += (*s == '\\' && s[1]) ? 2 : 1;
    return s;
}
static void collect_text(Buf *out, const char *json) {
    static const char key[] = "\"text\":\"";
    static const char join[] = "\"join\":true";
    const char *s = json;
    while (s && (s = strstr(s, key)) != NULL) {
        s += sizeof key - 1;
        // the word's own fields follow its text up to the closing brace of its object
        const char *end = string_end(s);
        const char *brace = *end ? strchr(end + 1, '}') : NULL;
        const char *flag = *end ? strstr(end + 1, join) : NULL;
        int joined = flag != NULL && (brace == NULL || flag < brace);
        if (!joined && out->n > 0 && out->p[out->n - 1] != ' ') buf_put(out, " ", 1);
        while (s < end) {
            if (*s == '\\' && s + 1 < end) {
                s++;
                switch (*s) {
                    case 'n': case 't': case 'r': buf_put(out, " ", 1); s++; break;
                    case 'u': {
                        uint32_t c;
                        if (end - s < 5 || !hex4(s + 1, &c)) { s++; break; }
                        s += 5;
                        if (c >= 0xD800 && c <= 0xDBFF && end - s >= 6 && s[0] == '\\' && s[1] == 'u') {
                            uint32_t lo;
                            if (hex4(s + 2, &lo) && lo >= 0xDC00 && lo <= 0xDFFF) { c = 0x10000 + ((c - 0xD800) << 10) + (lo - 0xDC00); s += 6; }
                        }
                        put_utf8(out, c);
                        break;
                    }
                    default: buf_put(out, s, 1); s++; break;   // \" \\ \/
                }
            } else {
                buf_put(out, s, 1);
                s++;
            }
        }
        s = end;
    }
}

JNIEXPORT jint JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeVersion(JNIEnv *env, jclass c) {
    (void) env; (void) c;
    return (jint) tinyasr_version();
}

// Why the last nativeLoad failed (TinyASR's own reason), empty after one that worked: for nativeLoadError. Loads are rare and
// one at a time (the session's decode thread); a load racing a read of it at worst gives a reason cut short.
static char load_error[256];

static void set_load_error(const char *e) {
    size_t i = 0;
    for (; e[i] && i < sizeof load_error - 1; i++) load_error[i] = e[i];
    load_error[i] = 0;
}

JNIEXPORT jlong JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeLoad(JNIEnv *env, jclass c, jstring asr, jstring vad, jint threads) {
    (void) c;
    if (asr == NULL || vad == NULL) { set_load_error("no path"); return 0; }
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    if (a == NULL) { set_load_error("out of memory"); return 0; }
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    if (v == NULL) { (*env)->ReleaseStringUTFChars(env, asr, a); set_load_error("out of memory"); return 0; }
    char err[256] = {0};
    tinyasr_models *m = tinyasr_load_file(a, v, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, asr, a);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    if (m == NULL) { set_load_error(err[0] ? err : "the pack was not loaded"); return 0; }
    Engine *e = calloc(1, sizeof *e);
    if (e == NULL) { tinyasr_free(m); set_load_error("out of memory"); return 0; }
    load_error[0] = 0;
    e->m = m;
    tinyasr_set_threads(m, threads > 0 ? (uint32_t) threads : 1);
    return (jlong) (intptr_t) e;
}

// The reason of the last failed nativeLoad (plain ASCII from TinyASR or this file), or null after one that worked.
JNIEXPORT jstring JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeLoadError(JNIEnv *env, jclass c) {
    (void) c;
    return load_error[0] ? (*env)->NewStringUTF(env, load_error) : NULL;
}

JNIEXPORT jobjectArray JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeLanguages(JNIEnv *env, jclass c, jlong handle) {
    (void) c;
    Engine *e = (Engine *) (intptr_t) handle;
    uint32_t n = e ? tinyasr_lang_count(e->m) : 0;
    jclass str = (*env)->FindClass(env, "java/lang/String");
    if (str == NULL) return NULL;
    jobjectArray out = (*env)->NewObjectArray(env, (jsize) n, str, NULL);
    for (uint32_t i = 0; out != NULL && i < n; i++) {
        jstring s = (*env)->NewStringUTF(env, tinyasr_lang(e->m, i));
        if (s == NULL) return NULL;
        (*env)->SetObjectArrayElement(env, out, (jsize) i, s);
        (*env)->DeleteLocalRef(env, s);
    }
    return out;
}

/**
 * One utterance: 16 kHz mono float in [-1, 1], in the one language lang (a code of the model); beam 1 = greedy (the live
 * previews), 0 = TinyASR's default of 4 (the final text). Returns the words joined by spaces (UTF-8 as a Java string), "" for
 * no words, null when cancelled, aborted or failed.
 */
JNIEXPORT jstring JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeTranscribe(JNIEnv *env, jclass c, jlong handle, jfloatArray pcm,
                                                                         jint n, jstring lang, jint beam, jint ticket) {
    (void) c;
    Engine *e = (Engine *) (intptr_t) handle;
    if (e == NULL || pcm == NULL || lang == NULL || n <= 0 || n > (*env)->GetArrayLength(env, pcm)) return NULL;
    if (atomic_load(&e->cancel_all)) return NULL;
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    if (l == NULL) return NULL;
    char err[256] = {0};
    tinyasr_file *f = tinyasr_file_new(e->m, l, (uint32_t) (beam < 0 ? 0 : beam), err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (f == NULL) return NULL;
    atomic_store(&e->current, ticket);
    jfloat *s = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (s == NULL) { tinyasr_file_free(f); atomic_store(&e->current, 0); return NULL; }
    Buf out = {0};
    buf_put(&out, "", 0);
    int stopped = 0;
    const jint piece = 16000;   // one second
    for (jint i = 0; i < n && !stopped; i += piece) {
        tinyasr_file_push(f, s + i, (size_t) (n - i < piece ? n - i : piece));
        const char *j;
        while ((j = tinyasr_file_next(f)) != NULL) collect_text(&out, j);
        stopped = should_stop(e, ticket);
    }
    (*env)->ReleaseFloatArrayElements(env, pcm, s, JNI_ABORT);
    if (!stopped) {
        tinyasr_file_finish(f);
        const char *j;
        while ((j = tinyasr_file_next(f)) != NULL) collect_text(&out, j);
        stopped = should_stop(e, ticket);
    }
    tinyasr_file_free(f);
    atomic_store(&e->current, 0);
    jstring r = (stopped || out.p == NULL) ? NULL : (*env)->NewStringUTF(env, out.p);
    free(out.p);
    return r;
}

JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeAbort(JNIEnv *env, jclass c, jlong handle, jint ticket) {
    (void) env; (void) c;
    Engine *e = (Engine *) (intptr_t) handle;
    if (e != NULL && ticket != 0) atomic_store(&e->aborted, ticket);
}

JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeCancel(JNIEnv *env, jclass c, jlong handle) {
    (void) env; (void) c;
    Engine *e = (Engine *) (intptr_t) handle;
    if (e != NULL) atomic_store(&e->cancel_all, 1);
}

JNIEXPORT void JNICALL
Java_io_github_namanwtf_kaon_voice_engine_TinyAsrNative_nativeFree(JNIEnv *env, jclass c, jlong handle) {
    (void) env; (void) c;
    Engine *e = (Engine *) (intptr_t) handle;
    if (e == NULL) return;
    tinyasr_free(e->m);
    free(e);
}
