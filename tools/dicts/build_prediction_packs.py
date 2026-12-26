#!/usr/bin/env python3
"""Build Kaon's optional "Better suggestions" downloads: one next-word model per language (docs/PREDICTION_PACKS.md).

    python build_prediction_packs.py --langs en,de,fr --cache /path/to/sources \
        --tatoeba /path/to/sentences.tar.bz2                                         # writes predpacks/<lang>.kdlm.gz

The cache folder holds (or gets) the pinned sources fetch_ngrams.py reads. How much better the packs make the suggestions is
measured in the app's own bench (PredictionPackBench, docs/PREDICTION_PACKS.md), not here.

It is NOT needed to build the app: the packs it writes (predpacks/<lang>.kdlm.gz) are committed, pinned by SHA-256 in
app/src/main/assets/predictionpacks.tsv and published as files of the release named there. Run it only to make them again.

What it counts: the same pinned, openly licensed text as fetch_ngrams.py (Mozilla Common Voice sentences, CC0 1.0; Universal
Dependencies treebanks, CC BY-SA 4.0 / CC BY 4.0, where Common Voice has little text), with the same held-out rule (buckets 0
and 1 of fetch_ngrams.bucket and every sentence of the bench's samples are never counted) and the same words (lower-cased as
the keyboard does, elision heads dropped). English, which fetch_ngrams.py leaves out (its table comes from other data), counts
Common Voice's English sentences the same way. Only words of the language's shipped dictionary are kept (at most MAX_WORDS of
them, the most frequent in the text); every other word, and every number, is an unknown word.

After prediction-packs-1 (the models of prediction-packs-2): also Tatoeba's everyday sentences (TATOEBA, CC BY 2.0 FR) for
the languages of TATOEBA_LANGS, with the names its sentences repeat (Tom, Mary: tatoeba_names) counted as unknown words;
Kaon's other held-out text (HELD_OUT_FILES) is never counted either, nor a line that holds a held-out sentence of four words
or more whole, or is held whole in one (Near).

The model: an interpolated modified Kneser-Ney trigram model (Chen and Goodman, "An Empirical Study of Smoothing Techniques
for Language Modeling", 1998), with three discounts per order estimated from the counts of counts; word pairs seen fewer
than CUT2 times and word triples seen fewer than CUT3 times are not stored, their share going to the lower order. It is
written in back-off form (as an ARPA file would be): for a stored triple its probability, for any other word the context's
back-off weight times the probability of the word after the last word alone, and so on down to the single word.

File format (little-endian; prediction/docs/kdlm-format.md):
    "KDLM", version 1, 0, language (length byte + ASCII), V (u32: words; BOS = V, UNK = V + 1), the counts nBi, nTriCtx,
    nTri, wordBytes (u32 each), the CRC-32 of the whole file but these four bytes (u32);
    wordEnd u32[V]             end of each word in the blob (words sorted by their accent-folded form, then as written)
    words   UTF-8 blob
    uni     u8[V + 2]          the single word's probability, q = round(-log10(p) * QSCALE) (255 for BOS and UNK)
    biStart u32[V + 3]         the pairs after word b are entries biStart[b] until biStart[b + 1]
    biBow   u8[V + 2]          back-off weight of b, quantised as uni
    biId    u16[nBi], biQ u8[nBi]        next word ids (ascending per b) and probabilities
    triKey  u32[nTriCtx]       (b << 16) | a of every two-word context (a b), ascending
    triStart u32[nTriCtx + 1], triBow u8[nTriCtx]
    triId   u16[nTri], triQ u8[nTri]

Written for Kaon (CC0). The models it writes are CC BY-SA 4.0: their words are Kaon's dictionaries' (adapted from wordfreq),
their probabilities come from the text above (predpacks/README.md).
"""
import argparse
import collections
import gzip
import hashlib
import io
import math
import os
import struct
import sys
import tarfile
import unicodedata
import zlib

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import fetch_ngrams as fn  # noqa: E402
import kdic  # noqa: E402

OUT = os.path.join(HERE, "predpacks")
VERSION = 1
MAX_WORDS = 65533   # word ids are u16, with BOS and UNK after them
CUT2 = 2
CUT3 = 3
QSCALE = 25.0
B = 20               # bits per word id in the counting keys
MASK = (1 << B) - 1

# the languages a pack is built for: Common Voice locale and treebanks as fetch_ngrams.LANGS, plus English
LANGS = dict(fn.LANGS)
LANGS["en"] = ("en", [])

# Tatoeba (https://tatoeba.org), everyday sentences written and translated by its contributors, CC BY 2.0 FR: the export of
# 21 December 2024 (sentences.tar.bz2, one "id<TAB>language<TAB>sentence" line per sentence), as mirrored on Hugging Face at
# a fixed revision, checked against its SHA-256 before it is read (--tatoeba). Counted for the languages of TATOEBA_LANGS (Kaon
# language -> Tatoeba's ISO 639-3 code) since prediction-packs-2, as everyday text, with the same held-out rule as the rest.
TATOEBA = ("https://huggingface.co/datasets/Tom9358/tatoeba_21-dec-2024/resolve/f440fffa2d00a669bf3ed9fc2c996e6802527f0e/"
           "sentences.tar.bz2", "b9702e8d50c14faa5f76736ecbc821b866dcf41e06fe8fe0d3cfff0e836b46d0")
TATOEBA_LANGS = {
    "en": "eng", "de": "deu", "fr": "fra", "es": "spa", "it": "ita", "pt": "por", "nl": "nld", "pl": "pol", "ru": "rus",
    "tr": "tur", "uk": "ukr", "hu": "hun", "cs": "ces", "fi": "fin", "he": "heb", "lt": "lit", "da": "dan", "sv": "swe",
}
# Tatoeba's sentences use a few stock names over and over ("Tom", "Mary", "Layla"; "Том", "Мэри") and its contributors'
# places: a dictionary word written with a capital in at least NAME_CAPS of its occurrences inside a sentence there and at
# least NAME_OVER (zipf) more frequent there than in the dictionary is an unknown word in Tatoeba's text (where nouns take a
# capital, German, also only if under NAME_DET of them follow an article or determiner: names rarely do), so the models do
# not offer "Tom" after "I told".
NAME_CAPS = 0.9
NAME_OVER = 1.0
NAME_DET = 0.15
NAME_MIN = 50


# ---------------------------------------------------------------------------------------------------------------------
# Accent folding, exactly as prediction/.../Folding.kt: the order of the word list puts every word that a typed prefix may
# complete (accents ignored) in one run of ids

def _base(c):
    d = unicodedata.normalize("NFD", c)
    return d[0] if len(d) > 1 and unicodedata.category(d[1]) == "Mn" else c


_FOLD = {}
for _i in range(0xC0, 0x250):
    _FOLD[chr(_i)] = _base(chr(_i))
for _i in range(0x370, 0x400):
    _FOLD[chr(_i)] = _base(chr(_i))
_FOLD["ς"] = "σ"
_FOLD.update({"ø": "o", "Ø": "O", "đ": "d", "Đ": "D", "ł": "l", "Ł": "L", "ħ": "h", "ı": "i", "ß": "ß", "æ": "æ", "œ": "œ",
              "Æ": "Æ", "Œ": "Œ", "ð": "ð", "þ": "þ", "ё": "е", "Ё": "Е"})


def fold(w):
    return "".join(_FOLD.get(c, c) for c in w)


def utf16_key(s):
    """Kotlin compares strings by UTF-16 code units."""
    return s.encode("utf-16-be")


# ---------------------------------------------------------------------------------------------------------------------
# Text

def source_lines(lang, cache):
    if lang == "en":
        return fn.counted_cv_lines("en", "en", cache)
    return fn.source_lines(lang, cache)


def tatoeba_lines(path, langs):
    """The Tatoeba sentences of each Kaon language of [langs] (TATOEBA_LANGS) from the pinned export at [path]."""
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    if h.hexdigest() != TATOEBA[1]:
        raise SystemExit("%s is not the pinned Tatoeba export (%s)" % (path, TATOEBA[0]))
    codes = {TATOEBA_LANGS[l]: l for l in langs if l in TATOEBA_LANGS}
    out = {l: [] for l in codes.values()}
    with tarfile.open(path, "r:bz2") as tar:
        member = tar.getmember("sentences.csv")
        with io.TextIOWrapper(tar.extractfile(member), encoding="utf-8") as f:
            for row in f:
                parts = row.rstrip("\n").split("\t")
                if len(parts) >= 3 and parts[1] in codes:
                    out[codes[parts[1]]].append(parts[2])
    return out


def tatoeba_names(lang, lines, freq):
    """The dictionary words that are names in Tatoeba's text (NAME_CAPS, NAME_OVER, NAME_DET)."""
    det_words = fn.DETERMINERS.get(lang)
    cnt, mid, cap, det = collections.Counter(), collections.Counter(), collections.Counter(), collections.Counter()
    n = 0
    for line in lines:
        for s in fn.tokens_of(fn.norm(line), lang):
            for i, (w, t, _) in enumerate(s):
                if not w or w not in freq:
                    continue
                n += 1
                cnt[w] += 1
                if i > 0:
                    mid[w] += 1
                    if t[:1].isupper():
                        cap[w] += 1
                    if det_words is not None and s[i - 1][0] in det_words:
                        det[w] += 1
    out = set()
    for w, c in cnt.items():
        if c < NAME_MIN or mid[w] < NAME_MIN // 2 or cap[w] < NAME_CAPS * mid[w]:
            continue
        if math.log10(c / n * 1e9) - freq[w] / 32.0 < NAME_OVER:
            continue
        if det_words is not None and det[w] >= NAME_DET * mid[w]:
            continue
        out.add(w)
    return out


# The other text Kaon is measured on (after prediction-packs-1), never counted either: Kaon's English chat and prose of the
# bench, its Hinglish messages, the flick-up words' and emoji suggestions' held-out text and the head-to-head sentences
# (fetch_ngrams.excluded_sentences has the bench's samples; none of these was in the text of prediction-packs-1, everyday text
# such as Tatoeba's can have them)
HELD_OUT_FILES = [
    "prediction/src/test/resources/replay_*.txt", "prediction/src/test/resources/hinglish_corpus.txt",
    "prediction/src/test/resources/flick_eval_*.txt", "app/src/test/resources/emoji/*.txt",
    "app/src/androidTest/assets/bench/*.txt",
]


def held_out_text():
    """fetch_ngrams.excluded_sentences and the sentences of HELD_OUT_FILES, in their loose form (each sentence of a line too;
    the emoji files' emoji after a tab and the Hinglish typo pairs after "## " left out)."""
    import glob
    out = set(fn.excluded_sentences())
    for pattern in HELD_OUT_FILES:
        for path in glob.glob(os.path.join(fn.REPO, pattern)):
            with open(path, encoding="utf-8") as f:
                for line in f:
                    if line.startswith("## "):
                        break
                    line = line.split("\t")[0].strip()
                    if not line or line.startswith("#"):
                        continue
                    n = fn.norm(line)
                    out.add(fn.loose(n))
                    out.update(fn.loose(p) for p in fn.SPLIT.split(n) if p.strip())
    out.discard("")
    return out


class Near:
    """Lines too close to a sentence of the bench's samples to be counted (after prediction-packs-1): a line that holds one of
    them whole ("did you remember to lock the door" in "Did you remember to lock the door this time?"), or that one of them
    holds whole, of at least NEAR_WORDS words each (loose forms, whole words). Everyday text such as Tatoeba's says the same
    short things as the bench's chat; its phrases still count, a sentence of the bench does not."""

    def __init__(self, skip):
        self.whole = {k for k in skip if len(k.split()) >= NEAR_WORDS}
        self.lengths = sorted({len(k.split()) for k in self.whole})
        self.inside = set()
        for k in skip:
            w = k.split()
            for i in range(len(w)):
                for j in range(i + NEAR_WORDS, len(w) + 1):
                    self.inside.add(" ".join(w[i:j]))

    def near(self, key):
        if key in self.inside:
            return True
        w = key.split()
        for n in self.lengths:
            if n >= len(w):
                break
            for i in range(len(w) - n + 1):
                if " ".join(w[i:i + n]) in self.whole:
                    return True
        return False


NEAR_WORDS = 4


def tokens(lang, cache, tatoeba=None):
    """(dictionary words in id order, token array): every counted sentence as BOS (UNK for a line that may not start a
    sentence) and its words' dictionary ids, UNK for any other word. [tatoeba]: the language's Tatoeba sentences, counted
    after the other text, with its names (tatoeba_names) as unknown words."""
    with open(os.path.join(fn.REPO, "app", "src", "main", "assets", "dicts", lang + ".kdic"), "rb") as f:
        kf = kdic.KdicFile(f.read())
    words = [w for w, _, _ in kf.words]
    idx = {w: i for i, w in enumerate(words)}
    V = len(words)
    BOS, UNK = V, V + 1
    skip = held_out_text()
    near = Near(skip)
    seen = set()
    out = []
    sources = [(source_lines(lang, cache), None)]
    if tatoeba:
        names = tatoeba_names(lang, tatoeba, {w: f for w, f, _ in kf.words})
        sources.append(([(l, False) for l in tatoeba], {idx[w] for w in names}))
    for lines, names in sources:
        for line, _formal in lines:
            n = fn.norm(line)
            key = fn.loose(n)
            if key in seen or key in skip or any(fn.loose(p) in skip for p in fn.SPLIT.split(n)):
                continue
            seen.add(key)
            if lang != "hi-latn" and fn.held_out_anywhere(n):
                continue
            if near.near(key):
                continue
            may_start = not fn.headline_question(line, lang)
            for s in fn.tokens_of(n, lang):
                if not s:
                    continue
                out.append(BOS if may_start else UNK)
                ids = (idx.get(w, UNK) if w else UNK for w, _, _ in s)
                out.extend(ids if names is None else (UNK if i in names else i for i in ids))
    return words, np.array(out, dtype=np.int64)


# ---------------------------------------------------------------------------------------------------------------------
# The model

def discounts(c):
    n = [int(np.sum(c == i)) for i in range(1, 5)]
    if min(n[:3]) == 0:  # too little text to estimate them (only the tests' tiny corpus)
        return [0.5, 1.0, 1.5]
    y = n[0] / (n[0] + 2 * n[1])
    return [max(0.05, 1 - 2 * y * n[1] / n[0]), max(0.05, 2 - 3 * y * n[2] / n[1]), max(0.05, 3 - 4 * y * n[3] / n[2])]


def level(keys, counts, cut):
    """Per context of n-grams `keys` (context << B | word): the kept entries, their discounted share of the context's count,
    and the context's interpolation weight (the discounts of the kept entries and every count of the cut ones)."""
    ds = discounts(counts)
    d = np.where(counts >= 3, ds[2], np.where(counts == 2, ds[1], ds[0]))
    ctx = keys >> B
    uctx, inv = np.unique(ctx, return_inverse=True)
    tot = np.bincount(inv, weights=counts)
    keep = counts >= cut
    share = np.where(keep, np.maximum(counts - d, 0), 0) / tot[inv]
    lost = np.where(keep, np.minimum(d, counts), counts)
    gamma = np.bincount(inv, weights=lost) / tot
    return uctx, gamma, keep, share, inv, ds


def build_model(t, V, cut2=CUT2, cut3=CUT3):
    BOS, UNK = V, V + 1
    p1prev = np.concatenate([[BOS], t[:-1]])
    p2prev = np.concatenate([[BOS, BOS], t[:-2]])
    p2prev = np.where(p1prev == BOS, BOS, p2prev)
    ok = (t != BOS) & (t != UNK)
    k3, c3 = np.unique((p2prev[ok] << (2 * B)) | (p1prev[ok] << B) | t[ok], return_counts=True)
    k2, c2 = np.unique((p1prev[ok] << B) | t[ok], return_counts=True)
    # single words: continuation counts (how many different words come before)
    cont = np.bincount(k2 & MASK, minlength=V + 2).astype(np.float64)
    cont[BOS] = cont[UNK] = 0
    p1 = (cont + 0.01) / (cont.sum() + 0.01 * V)
    p1[BOS] = p1[UNK] = 0
    # pairs: continuation counts of the triples (how many different words come before the pair), but raw counts after BOS
    kb, cb = np.unique(k3 & ((1 << (2 * B)) - 1), return_counts=True)
    nb = (kb >> B) != BOS
    sb = (k2 >> B) == BOS
    kb = np.concatenate([kb[nb], k2[sb]])
    cb = np.concatenate([cb[nb], c2[sb]])
    o = np.argsort(kb, kind="stable")
    kb, cb = kb[o], cb[o]
    uctx2, gam2, keep2, sh2, inv2, ds2 = level(kb, cb.astype(np.float64), cut2)
    bctx, bw = (kb >> B)[keep2], (kb & MASK)[keep2]
    bp = sh2[keep2] + gam2[inv2][keep2] * p1[bw]
    bigam = np.ones(V + 2)
    bigam[uctx2] = gam2
    # triples: raw counts
    uctx3, gam3, keep3, sh3, inv3, ds3 = level(k3, c3.astype(np.float64), cut3)
    tctx, tw = (k3 >> B)[keep3], (k3 & MASK)[keep3]
    # the pair probability of each kept triple's last two words (stored pair, else back-off)
    pair_keys = ((tctx & MASK) << B) | tw
    bkeys = (bctx << B) | bw
    pos = np.searchsorted(bkeys, pair_keys)
    pos_c = np.minimum(pos, len(bkeys) - 1)
    found = bkeys[pos_c] == pair_keys
    p2_of = np.where(found, bp[pos_c], bigam[tctx & MASK] * p1[tw])
    tp = sh3[keep3] + gam3[inv3][keep3] * p2_of
    # contexts whose every triple was cut keep their weight (it is not 1: their mass went to the pairs) only if they have
    # stored triples; others are 1 (the pair model alone), which is what the reader assumes for an unknown context
    has_tri = np.zeros(len(uctx3), dtype=bool)
    has_tri[np.unique(inv3[keep3])] = True
    return {
        "p1": p1, "bigam": bigam, "bctx": bctx, "bw": bw, "bp": bp,
        "tctx_keys": uctx3[has_tri], "tgam": gam3[has_tri], "tctx": tctx, "tw": tw, "tp": tp,
        "discounts": (ds2, ds3),
    }


# ---------------------------------------------------------------------------------------------------------------------
# Writing

def q(p):
    with np.errstate(divide="ignore"):
        v = np.round(-np.log10(np.maximum(p, 1e-300)) * QSCALE)
    return np.clip(v, 0, 255).astype(np.uint8)


def pack(lang, words, t):
    V0 = len(words)
    BOS0, UNK0 = V0, V0 + 1
    # the words kept: dictionary words seen in the text, at most MAX_WORDS (the most frequent), in folded order
    seen = np.bincount(t, minlength=V0 + 2)[:V0]
    order = np.argsort(-seen, kind="stable")
    kept = [int(i) for i in order[:MAX_WORDS] if seen[i] > 0]
    kept.sort(key=lambda i: (utf16_key(fold(words[i])), utf16_key(words[i])))
    V = len(kept)
    remap = np.full(V0 + 2, V + 1, dtype=np.int64)
    remap[np.array(kept, dtype=np.int64)] = np.arange(V)
    remap[BOS0] = V
    remap[UNK0] = V + 1
    m = build_model(remap[t], V)
    wbytes = [words[i].encode("utf-8") for i in kept]
    blob = b"".join(wbytes)
    ends = np.cumsum([len(b) for b in wbytes]).astype("<u4")
    uni = q(m["p1"])
    uni[V] = uni[V + 1] = 255
    bi_start = np.searchsorted(m["bctx"], np.arange(V + 3)).astype("<u4")
    bi_bow = q(m["bigam"])
    bi_id = m["bw"].astype("<u2")
    bi_q = q(m["bp"])
    tkeys = ((m["tctx_keys"] & MASK) << 16) | (m["tctx_keys"] >> B)
    o = np.argsort(tkeys, kind="stable")
    tkeys = tkeys[o]
    tgam = m["tgam"][o]
    # entries grouped by context in the order of tkeys, ids ascending within each
    ekey = ((m["tctx"] & MASK) << 16) | (m["tctx"] >> B)
    eo = np.lexsort((m["tw"], ekey))
    ekey, tw, tp = ekey[eo], m["tw"][eo], m["tp"][eo]
    tri_start = np.searchsorted(ekey, np.concatenate([tkeys, [1 << 40]])).astype("<u4")
    assert tri_start[-1] == len(ekey)
    body = b"".join([
        ends.tobytes(), blob, uni.tobytes(), bi_start.tobytes(), bi_bow.tobytes(), bi_id.tobytes(), bi_q.tobytes(),
        tkeys.astype("<u4").tobytes(), tri_start.tobytes(), q(tgam).tobytes(), tw.astype("<u2").tobytes(), q(tp).tobytes(),
    ])
    lb = lang.encode("ascii")
    head = b"KDLM" + bytes([VERSION, 0, len(lb)]) + lb + struct.pack("<IIIII", V, len(bi_id), len(tkeys), len(tw), len(blob))
    crc = zlib.crc32(body, zlib.crc32(head)) & 0xFFFFFFFF
    data = head + struct.pack("<I", crc) + body
    return data, {"words": V, "pairs": len(bi_id), "contexts": len(tkeys), "triples": len(tw), "discounts": m["discounts"]}


def write_gz(path, data):
    raw = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0, compresslevel=9) as g:
        g.write(data)
    with open(path, "wb") as f:
        f.write(raw.getvalue())


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--langs", default="en,de,fr")
    ap.add_argument("--cache", default=os.path.join(HERE, ".ngram-sources"), help="where the pinned sources are checked out")
    ap.add_argument("--out", default=OUT)
    ap.add_argument("--tatoeba", help="the pinned Tatoeba export (sentences.tar.bz2, TATOEBA): also count its sentences")
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)
    langs = args.langs.split(",")
    tato = tatoeba_lines(args.tatoeba, langs) if args.tatoeba else {}
    for lang in langs:
        words, t = tokens(lang, args.cache, tato.get(lang))
        data, info = pack(lang, words, t)
        path = os.path.join(args.out, lang + ".kdlm.gz")
        write_gz(path, data)
        print("%-7s tokens %9d  words %6d  pairs %8d  contexts %8d  triples %8d  %9d bytes, %9d gzip" % (
            lang, len(t), info["words"], info["pairs"], info["contexts"], info["triples"], len(data), os.path.getsize(path)))
        sys.stdout.flush()
    return 0


if __name__ == "__main__":
    sys.exit(main())
