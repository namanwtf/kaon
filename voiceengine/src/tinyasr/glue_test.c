// Host test of the JNI glue's text handling (tools/voice/test_tinyasr_glue.sh; CI, "Voice pack engine rebuilds to its pins"):
// the glue is compiled into this file with TinyASR replaced by stubs, so only Kaon's own code is tested.
#include "kaon_tinyasr_jni.c"

#include <stdio.h>

struct tinyasr_models { int unused; };
struct tinyasr_file { int unused; };
uint32_t tinyasr_version(void) { return 10; }
tinyasr_models *tinyasr_load_file(const char *a, const char *v, char *err, size_t n) { (void) a; (void) v; (void) err; (void) n; return NULL; }
void tinyasr_free(tinyasr_models *m) { (void) m; }
uint32_t tinyasr_lang_count(const tinyasr_models *m) { (void) m; return 0; }
const char *tinyasr_lang(const tinyasr_models *m, uint32_t i) { (void) m; (void) i; return NULL; }
void tinyasr_set_threads(tinyasr_models *m, uint32_t t) { (void) m; (void) t; }
tinyasr_file *tinyasr_file_new(const tinyasr_models *m, const char *l, uint32_t b, char *err, size_t n) { (void) m; (void) l; (void) b; (void) err; (void) n; return NULL; }
void tinyasr_file_push(tinyasr_file *f, const float *p, size_t n) { (void) f; (void) p; (void) n; }
void tinyasr_file_finish(tinyasr_file *f) { (void) f; }
const char *tinyasr_file_next(tinyasr_file *f) { (void) f; return NULL; }
void tinyasr_file_free(tinyasr_file *f) { (void) f; }

static int failed = 0;
static void expect(const char *what, const char *const *pieces, const char *want) {
    Buf b = {0};
    for (; *pieces; pieces++) collect_text(&b, *pieces);
    const char *got = b.p ? b.p : "";
    if (strcmp(got, want) != 0) { printf("FAIL %s: got [%s], want [%s]\n", what, got, want); failed = 1; }
    else printf("ok   %s\n", what);
    free(b.p);
}

int main(void) {
    expect("words are joined by spaces, across pieces", (const char *[]) {
        "[{\"text\":\"It\",\"start\":0.10,\"end\":0.20},{\"text\":\"is\",\"start\":0.20,\"end\":0.30}]",
        "[{\"text\":\"enough.\",\"start\":0.40,\"end\":0.90}]", NULL }, "It is enough.");
    expect("a word marked join has no space before it (Korean)", (const char *[]) {
        "[{\"text\":\"한\",\"start\":1.36,\"end\":1.40},{\"text\":\"목\",\"start\":1.68,\"end\":1.72},"
        "{\"text\":\"격\",\"start\":2.00,\"end\":2.16,\"join\":true},{\"text\":\"자\",\"start\":2.16,\"end\":2.20,\"join\":true}]", NULL },
        "한 목격자");
    expect("join at the start of a later piece (Chinese)", (const char *[]) {
        "[{\"text\":\"我\",\"start\":0.10,\"end\":0.20}]", "[{\"text\":\"们\",\"start\":0.20,\"end\":0.30,\"join\":true}]", NULL }, "我们");
    expect("a brace or quote inside a text does not move the join flag", (const char *[]) {
        "[{\"text\":\"a}\\\"\",\"start\":0,\"end\":1},{\"text\":\"b\",\"start\":1,\"end\":2,\"join\":true},{\"text\":\"c\",\"start\":2,\"end\":3}]", NULL },
        "a}\"b c");
    expect("escapes: \\u with a surrogate pair, backslash, slash, line break as a space", (const char *[]) {
        "[{\"text\":\"\\u00e9t\\u00e9 \\ud83d\\ude00\",\"start\":0,\"end\":1},{\"text\":\"x\\\\y\\/z\\nw\",\"start\":1,\"end\":2}]", NULL },
        "\xc3\xa9t\xc3\xa9 \xf0\x9f\x98\x80 x\\y/z w");
    expect("an empty array adds nothing", (const char *[]) { "[]", NULL }, "");
    expect("a cut-off string ends the text", (const char *[]) { "[{\"text\":\"abc", NULL }, "abc");
    return failed;
}
