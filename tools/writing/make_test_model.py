#!/usr/bin/env python3
"""Writes a GGUF model with random weights for the writing help engine's tests and measurements (docs/WRITING_HELP.md).

Not a model anyone downloads: its words are nonsense. It exists so that the engine (llama.cpp through Kaon's JNI library) can
be loaded, run, cancelled and timed without fetching the real model:

  --shape tiny          2 layers, 64 wide: a few MB, made in a second; the JVM test of the engine (CI's writing job)
  --shape granite-350m  the exact shapes of IBM's Granite-4.0-350M (28 layers, 1024 wide, 16 heads, 4 KV heads, a feed-forward
                        of 2048, 100,352 tokens): the same work per token as the real model, so its load time, speed and
                        memory are the real model's (written in F16; tools/writing/measure.sh quantises it to Q4_K_M as the
                        real download is)

The tokenizer is GPT-2's (the vocabulary file llama.cpp ships for its tests, third_party/llama.cpp/models/ggml-vocab-gpt-2.gguf),
padded with unused tokens to the model's size, plus the Granite chat template's special tokens at Granite's ids, so that the
prompts Kaon builds are read as they would be by the real model.

Usage: make_test_model.py --shape tiny|granite-350m --out FILE [--seed N]
Needs numpy and the gguf package of the llama.cpp submodule (found there; tools/writing/checkout_engine.sh checks it out).
"""
import argparse
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
LLAMA = os.path.join(ROOT, "third_party", "llama.cpp")
sys.path.insert(0, os.path.join(LLAMA, "gguf-py"))

import numpy as np  # noqa: E402
import gguf  # noqa: E402

SHAPES = {
    "tiny": dict(n_layer=2, n_embd=64, n_head=4, n_head_kv=2, n_ff=128, n_vocab=50304),
    "granite-350m": dict(n_layer=28, n_embd=1024, n_head=16, n_head_kv=4, n_ff=2048, n_vocab=100352),
}

# Granite 4.0's special tokens (its tokenizer_config.json): the ones Kaon's prompt uses, at their ids
SPECIAL = {100257: "<|end_of_text|>", 100264: "<|start_of_role|>", 100265: "<|end_of_role|>"}
# for the tiny shape (a smaller vocabulary) the same tokens just after GPT-2's own
SPECIAL_TINY = {50257: "<|end_of_text|>", 50258: "<|start_of_role|>", 50259: "<|end_of_role|>"}


def vocab(n_vocab):
    r = gguf.GGUFReader(os.path.join(LLAMA, "models", "ggml-vocab-gpt-2.gguf"))

    def strings(key):
        f = r.fields[key]
        return [bytes(f.parts[i]).decode("utf-8") for i in f.data]

    tokens = strings("tokenizer.ggml.tokens")
    merges = strings("tokenizer.ggml.merges")
    types = [int(r.fields["tokenizer.ggml.token_type"].parts[i][0]) for i in r.fields["tokenizer.ggml.token_type"].data]
    special = SPECIAL if n_vocab > 100265 else SPECIAL_TINY
    while len(tokens) < n_vocab:
        i = len(tokens)
        tokens.append(special.get(i, "<|unused_%d|>" % i))
        types.append(gguf.TokenType.CONTROL if i in special else gguf.TokenType.UNUSED)
    return tokens, types, merges, min(special)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--shape", choices=sorted(SHAPES), required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--seed", type=int, default=1)
    a = ap.parse_args()
    s = SHAPES[a.shape]
    rng = np.random.default_rng(a.seed)
    dtype = np.float32 if a.shape == "tiny" else np.float16
    head = s["n_embd"] // s["n_head"]
    kv = head * s["n_head_kv"]

    w = gguf.GGUFWriter(a.out, "granite")
    w.add_name("kaon-writing-test-" + a.shape)
    w.add_block_count(s["n_layer"])
    w.add_context_length(4096)
    w.add_embedding_length(s["n_embd"])
    w.add_feed_forward_length(s["n_ff"])
    w.add_head_count(s["n_head"])
    w.add_head_count_kv(s["n_head_kv"])
    w.add_rope_freq_base(10_000_000.0)
    w.add_layer_norm_rms_eps(1e-5)
    w.add_vocab_size(s["n_vocab"])
    # Granite 4.0-350M's own scales (its config.json)
    w.add_embedding_scale(12.0)
    w.add_residual_scale(0.263)
    w.add_attention_scale(0.015625)
    w.add_logit_scale(4.0)
    w.add_file_type(gguf.LlamaFileType.ALL_F32 if dtype == np.float32 else gguf.LlamaFileType.MOSTLY_F16)

    tokens, types, merges, eot = vocab(s["n_vocab"])
    w.add_tokenizer_model("gpt2")
    w.add_tokenizer_pre("gpt-2")
    w.add_token_list(tokens)
    w.add_token_types(types)
    w.add_token_merges(merges)
    w.add_bos_token_id(eot)
    w.add_eos_token_id(eot)
    w.add_add_bos_token(False)

    def t(name, *shape):
        # small weights, so that the activations stay finite through the layers
        w.add_tensor(name, (rng.standard_normal(shape, dtype=np.float32) * 0.02).astype(dtype))

    def ones(name, n):
        w.add_tensor(name, np.ones((n,), dtype=np.float32))

    t("token_embd.weight", s["n_vocab"], s["n_embd"])
    ones("output_norm.weight", s["n_embd"])
    for i in range(s["n_layer"]):
        ones("blk.%d.attn_norm.weight" % i, s["n_embd"])
        t("blk.%d.attn_q.weight" % i, s["n_embd"], s["n_embd"])
        t("blk.%d.attn_k.weight" % i, kv, s["n_embd"])
        t("blk.%d.attn_v.weight" % i, kv, s["n_embd"])
        t("blk.%d.attn_output.weight" % i, s["n_embd"], s["n_embd"])
        ones("blk.%d.ffn_norm.weight" % i, s["n_embd"])
        t("blk.%d.ffn_gate.weight" % i, s["n_ff"], s["n_embd"])
        t("blk.%d.ffn_up.weight" % i, s["n_ff"], s["n_embd"])
        t("blk.%d.ffn_down.weight" % i, s["n_embd"], s["n_ff"])

    w.write_header_to_file()
    w.write_kv_data_to_file()
    w.write_tensors_to_file()
    w.close()
    print("wrote %s (%d bytes)" % (a.out, os.path.getsize(a.out)))


if __name__ == "__main__":
    main()
