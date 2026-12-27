#!/usr/bin/env python3
"""Tests of build_prediction_packs.py: a tiny model is written and read back, and it is a proper distribution.

    python test_build_prediction_packs.py            # the tests
    python test_build_prediction_packs.py --write    # also (re)writes the Kotlin tests' fixture (prediction/src/test/resources/kdlm/)

The fixture is what the app's reader (KdlmModelTest) reads: the file format is checked from both sides.
"""
import os
import struct
import sys
import unittest
import zlib

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import build_prediction_packs as bp  # noqa: E402

FIXTURE = os.path.join(HERE, "..", "..", "prediction", "src", "test", "resources", "kdlm", "tiny.kdlm")

WORDS = ["the", "cat", "sat", "on", "mat", "a", "dog", "ran", "été", "there", "then", "zebra", "élan"]
SENTENCES = [
    "the cat sat on the mat", "the dog sat on the mat", "a cat sat on a mat", "the cat ran", "the dog ran on the mat",
    "a dog ran", "then the cat sat", "there the dog sat", "the cat sat on the mat", "the dog sat on a mat",
    "été the cat", "the zebra ran", "a zebra sat on the mat", "the cat sat on the zebra", "élan the dog ran",
] * 3 + ["the cat sat on the mat"] * 4 + ["the dog sat"] * 2 + ["a cat ran on the mat", "the mat sat", "on the dog"]


def tokens():
    idx = {w: i for i, w in enumerate(WORDS)}
    V = len(WORDS)
    out = []
    for s in SENTENCES:
        out.append(V)  # BOS
        out.extend(idx.get(w, V + 1) for w in s.split())
    return np.array(out, dtype=np.int64)


class Reader:
    """A plain reader of the format (the documented layout, not the builder's arrays)."""

    def __init__(self, data):
        assert data[:4] == b"KDLM" and data[4] == bp.VERSION
        n = data[6]
        self.lang = data[7:7 + n].decode("ascii")
        p = 7 + n
        V, nbi, nctx, ntri, wb, crc = struct.unpack_from("<IIIIII", data, p)
        assert zlib.crc32(data[:p + 20] + data[p + 24:]) & 0xFFFFFFFF == crc
        p += 24
        arr = lambda dt, k: (np.frombuffer(data, dtype=dt, count=k, offset=p), p + np.dtype(dt).itemsize * k)  # noqa: E731
        ends, p = arr("<u4", V)
        blob = data[p:p + wb]
        p += wb
        starts = [0] + list(ends)
        self.words = [blob[starts[i]:starts[i + 1]].decode("utf-8") for i in range(V)]
        self.uni, p = arr("u1", V + 2)
        self.bi_start, p = arr("<u4", V + 3)
        self.bi_bow, p = arr("u1", V + 2)
        self.bi_id, p = arr("<u2", nbi)
        self.bi_q, p = arr("u1", nbi)
        self.tkey, p = arr("<u4", nctx)
        self.tstart, p = arr("<u4", nctx + 1)
        self.tbow, p = arr("u1", nctx)
        self.tid, p = arr("<u2", ntri)
        self.tq, p = arr("u1", ntri)
        assert p == len(data)
        self.V = V

    @staticmethod
    def deq(q):
        return 10 ** (-int(q) / bp.QSCALE)

    def pair(self, b, w):
        s, e = self.bi_start[b], self.bi_start[b + 1]
        for i in range(s, e):
            if self.bi_id[i] == w:
                return self.deq(self.bi_q[i])
        return self.deq(self.bi_bow[b]) * self.deq(self.uni[w])

    def prob(self, a, b, w):
        key = (b << 16) | a
        hit = np.nonzero(self.tkey == key)[0]
        if len(hit):
            c = hit[0]
            for i in range(self.tstart[c], self.tstart[c + 1]):
                if self.tid[i] == w:
                    return self.deq(self.tq[i])
            return self.deq(self.tbow[c]) * self.pair(b, w)
        return self.pair(b, w)


class TestBuild(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data, cls.info = bp.pack("xx", WORDS, tokens())
        cls.r = Reader(cls.data)

    def test_words_are_in_folded_order(self):
        keys = [(bp.utf16_key(bp.fold(w)), bp.utf16_key(w)) for w in self.r.words]
        self.assertEqual(keys, sorted(keys))
        self.assertEqual(set(self.r.words), set(WORDS))
        # "été" and "élan" sort among the e words, not after z
        self.assertLess(self.r.words.index("été"), self.r.words.index("then"))

    def test_fold_matches_the_keyboard(self):
        self.assertEqual(bp.fold("éàüñçø"), "eaunco")
        self.assertEqual(bp.fold("straße"), "straße")

    def test_every_context_is_a_distribution(self):
        V = self.r.V
        bos = V
        ids = {w: i for i, w in enumerate(self.r.words)}
        for a, b in [(bos, bos), (bos, ids["the"]), (ids["the"], ids["cat"]), (ids["on"], ids["the"]), (ids["zebra"], ids["sat"])]:
            total = sum(self.r.prob(a, b, w) for w in range(V))
            self.assertAlmostEqual(total, 1.0, delta=0.12, msg="context %d %d" % (a, b))

    def test_seen_triples_are_likely(self):
        ids = {w: i for i, w in enumerate(self.r.words)}
        p_sat = self.r.prob(ids["the"], ids["cat"], ids["sat"])
        p_on = self.r.prob(ids["the"], ids["cat"], ids["on"])
        self.assertGreater(p_sat, 0.4)
        self.assertGreater(p_sat, 5 * p_on)


class TestOlderLines(unittest.TestCase):
    """The catalog writers' `older` lines (prediction_packs.py, language_packs.py): with a new release tag a file whose pin
    changed keeps a line for the version it replaces; the lines stay with the same tag and go once the file is that version."""

    def test_a_new_tag_keeps_the_replaced_version(self):
        import prediction_packs as pp
        a, b, c = "a" * 64, "b" * 64, "c" * 64
        old = ("release\tprediction-packs-1\n"
               "en\ten\tprediction\ten.kdlm.gz\t%s\t10\t%s\t20\ttools/dicts/predpacks/en.kdlm.gz\n"
               "es\tes\tprediction\tes.kdlm.gz\t%s\t11\t%s\t21\ttools/dicts/predpacks/es.kdlm.gz\n") % (a, a, c, c)
        lines = pp.older_lines("prediction-packs-2", [("en.kdlm.gz", b), ("es.kdlm.gz", c)], text=old)
        self.assertEqual(["older\tprediction-packs-1\ten.kdlm.gz\t%s\t10\t20" % a], lines[1:])
        self.assertTrue(lines[0].startswith("#"))
        # the same tag: the lines on disk stay as they are
        now = old.replace("prediction-packs-1", "prediction-packs-2", 1) + "\n".join(lines) + "\n"
        self.assertEqual(lines, pp.older_lines("prediction-packs-2", [("en.kdlm.gz", b), ("es.kdlm.gz", c)], text=now))
        # the file back at that version: no older line for it
        self.assertEqual([], pp.older_lines("prediction-packs-2", [("en.kdlm.gz", a), ("es.kdlm.gz", c)], text=now))

    def test_the_language_packs_writer_does_the_same(self):
        sys.path.insert(0, HERE)
        import language_packs as lp
        a, b = "a" * 64, "b" * 64
        old = ("release\tlanguage-packs-3\n"
               "zh\tzh_pinyin\tdictionary\tzh.kconv.gz\t%s\t10\t%s\t20\tapp/src/main/assets/dicts/zh.kconv\n") % (a, a)
        self.assertEqual(["older\tlanguage-packs-3\tzh.kconv.gz\t%s\t10\t20" % a],
                         lp.older_lines("language-packs-4", [("zh.kconv.gz", b)], text=old)[1:])


class TestTatoebaNames(unittest.TestCase):
    """Tatoeba's stock names are unknown words in its text (tatoeba_names); everyday words, also capitalised ones, are not."""

    def test_stock_names_only(self):
        lines = ["I told Tom that the cat sat.", "Then Mary saw the dog.", "I think I saw Tom with Mary."] * 40
        lines += ["the Dog ran there"] * 3 + ["the dog ran there"] * 60
        # dictionary frequencies (zipf * 32): the names are rare in the dictionary, the everyday words frequent
        freq = {"i": 9 * 32, "told": 5 * 32, "tom": 3 * 32, "that": 7 * 32, "the": 7 * 32, "cat": 5 * 32, "sat": 5 * 32,
                "then": 6 * 32, "mary": 3 * 32, "saw": 5 * 32, "dog": 5 * 32, "think": 6 * 32, "with": 7 * 32,
                "ran": 5 * 32, "there": 6 * 32}
        self.assertEqual(bp.tatoeba_names("en", lines, freq), {"tom", "mary"})

    def test_german_nouns_after_an_article_are_no_names(self):
        lines = ["Ich gab Tom den Regenschirm.", "Wo ist der Regenschirm von Tom?"] * 40
        freq = {"ich": 7 * 32, "gab": 5 * 32, "tom": 3 * 32, "den": 7 * 32, "regenschirm": 3 * 32, "wo": 6 * 32,
                "ist": 7 * 32, "der": 7 * 32, "von": 7 * 32}
        self.assertEqual(bp.tatoeba_names("de", lines, freq), {"tom"})


if __name__ == "__main__":
    if "--write" in sys.argv:
        sys.argv.remove("--write")
        data, _ = bp.pack("xx", WORDS, tokens())
        os.makedirs(os.path.dirname(FIXTURE), exist_ok=True)
        with open(FIXTURE, "wb") as f:
            f.write(data)
        print("wrote", os.path.normpath(FIXTURE), len(data), "bytes")
        # the same model as English's, for the engine's tests (PredictionEngineModelTest)
        data, _ = bp.pack("en", WORDS, tokens())
        with open(FIXTURE.replace("tiny.kdlm", "tiny-en.kdlm"), "wb") as f:
            f.write(data)
    unittest.main()
