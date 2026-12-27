// Evaluation driver mirroring kaon_writing_jni.cpp: same context params, same prefix-keeping, greedy (or low temperature).
// Input: records separated by \x1e, fields by \x1f: id, prefix, rest, maxTokens. Output: one record per line, fields tab-sep:
// id \t promptTokens \t outTokens \t millis \t escaped output
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>
#include <vector>
#include <algorithm>
#include "llama.h"

static void quiet(enum ggml_log_level, const char *, void *) {}
static bool tokenize(const llama_vocab *v, const std::string &t, std::vector<llama_token> &out) {
    int n = -llama_tokenize(v, t.data(), (int)t.size(), nullptr, 0, false, true);
    if (n <= 0) { out.clear(); return n == 0; }
    out.resize(n);
    return llama_tokenize(v, t.data(), (int)t.size(), out.data(), n, false, true) == n;
}
static bool fill(llama_batch_ext *b, const llama_token *tk, int n, llama_pos p0) {
    llama_batch_ext_clear(b);
    for (int i = 0; i < n; ++i) {
        int idx = llama_batch_ext_add_token(b, 0, tk[i]);
        if (idx < 0) return false;
        llama_pos p = p0 + i;
        llama_batch_ext_set_pos(b, idx, &p);
    }
    llama_batch_ext_set_output_logits(b, n - 1, true);
    return true;
}
static int run(llama_context *ctx, int nCtx, llama_batch_ext *b, const llama_token *tk, int n, llama_pos p0) {
    for (int d = 0; d < n;) {
        int k = std::min(n - d, nCtx);
        if (!fill(b, tk + d, k, p0 + d)) return -1;
        int r = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, b);
        if (r) return r;
        d += k;
    }
    return 0;
}
static double now() { return std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
static std::string esc(const std::string &s) {
    std::string o;
    for (char c : s) {
        if (c == '\\') o += "\\\\"; else if (c == '\n') o += "\\n"; else if (c == '\t') o += "\\t"; else if (c == '\r') o += "\\r"; else o += c;
    }
    return o;
}
int main(int argc, char **argv) {
    if (argc < 4) { fprintf(stderr, "driver MODEL JOBS THREADS [TEMP] [SEED] [CTX]\n"); return 2; }
    const char *path = argv[1];
    int threads = atoi(argv[3]);
    float temp = argc > 4 ? atof(argv[4]) : 0.f;
    int seed = argc > 5 ? atoi(argv[5]) : 1;
    int ctxTokens = argc > 6 ? atoi(argv[6]) : 1024;
    llama_log_set(quiet, nullptr);
    llama_backend_init();
    double t0 = now();
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    mp.load_mode = LLAMA_LOAD_MODE_MMAP;
    mp.use_extra_bufts = false;
    llama_model *model = llama_model_load_from_file(path, mp);
    if (!model) { fprintf(stderr, "no model\n"); return 1; }
    const llama_vocab *vocab = llama_model_get_vocab(model);
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = ctxTokens; cp.n_batch = ctxTokens; cp.n_ubatch = 256; cp.n_seq_max = 1;
    cp.n_threads = threads; cp.n_threads_batch = threads; cp.no_perf = true;
    llama_context *ctx = llama_init_from_model(model, cp);
    int nCtx = std::min(llama_n_ctx(ctx), llama_n_batch(ctx));
    fprintf(stderr, "load_ms %.1f\n", now() - t0);
    std::ifstream in(argv[2], std::ios::binary);
    std::stringstream ss; ss << in.rdbuf();
    std::string all = ss.str();
    llama_memory_t mem = llama_get_memory(ctx);
    std::vector<llama_token> kept;
    size_t pos0 = 0;
    while (pos0 < all.size()) {
        size_t e = all.find('\x1e', pos0);
        if (e == std::string::npos) e = all.size();
        std::string rec = all.substr(pos0, e - pos0);
        pos0 = e + 1;
        if (rec.empty() || rec == "\n") continue;
        std::vector<std::string> f;
        size_t a = 0;
        while (true) { size_t b = rec.find('\x1f', a); if (b == std::string::npos) { f.push_back(rec.substr(a)); break; } f.push_back(rec.substr(a, b - a)); a = b + 1; }
        if (f.size() < 4) continue;
        double ts = now();
        std::vector<llama_token> prefix, rest;
        tokenize(vocab, f[1], prefix); tokenize(vocab, f[2], rest);
        int nP = prefix.size(), nR = rest.size(), maxT = atoi(f[3].c_str());
        if (f.size() >= 5) {  // f[3] = style letter, f[4] = the text: the app's maxNewTokens
            std::vector<llama_token> tt; tokenize(vocab, f[4], tt); int t = std::max<int>(1, tt.size());
            char c = f[3].empty() ? 'x' : f[3][0];
            maxT = c == 's' ? t + 16 : c == 'p' ? t + t / 4 + 24 : t + t / 2 + 32;
            if (maxT > 512) maxT = 512;
        }
        int nPrompt = nP + nR;
        std::string out; int nOut = 0; int code = 0;
        if (nPrompt + 1 > nCtx) { code = 2; }
        else {
            int budget = maxT; if (nPrompt + budget > nCtx) budget = nCtx - nPrompt;
            llama_batch_ext *batch = llama_batch_ext_init(ctx);
            llama_sampler *s = llama_sampler_chain_init(llama_sampler_chain_default_params());
            if (temp <= 0) llama_sampler_chain_add(s, llama_sampler_init_greedy());
            else { llama_sampler_chain_add(s, llama_sampler_init_top_k(40)); llama_sampler_chain_add(s, llama_sampler_init_top_p(0.9f, 1)); llama_sampler_chain_add(s, llama_sampler_init_temp(temp)); llama_sampler_chain_add(s, llama_sampler_init_dist(seed)); }
            bool k = nP > 0 && kept == prefix && llama_memory_seq_rm(mem, 0, nP, -1);
            if (!k) { llama_memory_clear(mem, true); kept.clear(); if (nP > 0) { if (run(ctx, nCtx, batch, prefix.data(), nP, 0)) code = 3; else kept = prefix; } }
            int pos = nP;
            if (!code && run(ctx, nCtx, batch, rest.data(), nR, pos)) code = 3;
            pos += nR;
            while (!code && nOut < budget) {
                if (getenv("DBG") && nOut == 0) {
                    const float *lg = llama_get_logits_ith(ctx, -1);
                    int nv = llama_vocab_n_tokens(vocab);
                    std::vector<std::pair<float,int>> v; for (int q = 0; q < nv; ++q) v.push_back({lg[q], q});
                    std::partial_sort(v.begin(), v.begin() + 5, v.end(), [](auto &x, auto &y){ return x.first > y.first; });
                    for (int q = 0; q < 5; ++q) { char pc[64]; int l = llama_token_to_piece(vocab, v[q].second, pc, 63, 0, true); pc[l > 0 ? l : 0] = 0; fprintf(stderr, "top %d %.2f [%s] eog=%d\n", v[q].second, v[q].first, pc, llama_vocab_is_eog(vocab, v[q].second)); }
                }
                llama_token nx = llama_sampler_sample(s, ctx, -1);
                if (llama_vocab_is_eog(vocab, nx)) break;
                char piece[256]; int len = llama_token_to_piece(vocab, nx, piece, sizeof(piece), 0, false);
                if (len < 0) { code = 3; break; }
                out.append(piece, len); ++nOut;
                if (nOut >= budget) break;
                if (run(ctx, nCtx, batch, &nx, 1, pos)) { code = 3; break; }
                pos++;
            }
            llama_batch_ext_free(batch); llama_sampler_free(s);
            if (kept.empty() || !llama_memory_seq_rm(mem, 0, kept.size(), -1)) { llama_memory_clear(mem, true); kept.clear(); }
        }
        printf("%s\t%d\t%d\t%.0f\t%d\t%s\n", f[0].c_str(), nPrompt, nOut, now() - ts, code, esc(out).c_str());
        fflush(stdout);
    }
    llama_free(ctx); llama_model_free(model);
    return 0;
}
