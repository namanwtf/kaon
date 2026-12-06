"""Devanagari -> Latin "chat" romanisation rules for the Hinglish dictionary (written for Kaon, CC0).

Hinglish has no standard spelling. The rules follow how people type Hindi on a QWERTY keyboard:

* the inherent vowel is dropped where Hindi speakers drop it (schwa deletion): kamal, karna, ladki, samajhna, but
  kampani and zindagi (a nasal before the consonant keeps it);
* a long vowel is written double in the middle of a word and single at its end: baat, kaam, aap, but kya, tha, pata,
  ki, bhi, thi;
* nasal endings are written with n: hain, mein, nahin, kahan, logon;
* the independent vowels after a vowel get a glide: liye, gaye, aaye;
* every word has a few alternative spellings with a prior probability: nahi / nahin, accha / achha / acha, kyun / kyu,
  wo / vo, zindagi / jindagi.

    variants("नहीं")  ->  [("nahi", 0.5), ("nahin", 0.45), ...]

The priors are a starting point only: build_hinglish.py mixes them with what native speakers wrote (Dakshina, see
README.md) and the most frequent words are given their chat spelling by hand (hinglish/chat_words.tsv).
"""
import itertools
import unicodedata

VIRAMA = "्"
NUKTA = "़"
ANUSVARA = "ं"
CANDRABINDU = "ँ"
VISARGA = "ः"

# consonant -> primary spelling; the spelling alternatives are in OPTIONS
CONS = {
    "क": "k", "ख": "kh", "ग": "g", "घ": "gh", "ङ": "n", "च": "ch", "छ": "chh", "ज": "j", "झ": "jh", "ञ": "n",
    "ट": "t", "ठ": "th", "ड": "d", "ढ": "dh", "ण": "n", "त": "t", "थ": "th", "द": "d", "ध": "dh", "न": "n",
    "प": "p", "फ": "ph", "ब": "b", "भ": "bh", "म": "m", "य": "y", "र": "r", "ल": "l", "व": "v", "श": "sh", "ष": "sh",
    "स": "s", "ह": "h", "ळ": "l",
}
# consonant with a nukta (the dot below)
NUKTA_CONS = {"क": "q", "ख": "kh", "ग": "g", "ज": "z", "ड": "d", "ढ": "dh", "फ": "f", "य": "y", "र": "r", "न": "n"}
# (consonant, nukta?) -> [(spelling, probability)] where the plain one-spelling table above is not enough
OPTIONS = {
    ("छ", False): [("chh", 0.55), ("ch", 0.45)],
    ("फ", False): [("ph", 0.65), ("f", 0.35)],
    ("फ", True): [("f", 0.75), ("ph", 0.25)],
    ("क", True): [("k", 0.6), ("q", 0.4)],
    ("ग", True): [("g", 0.8), ("gh", 0.2)],
    ("ज", True): [("z", 0.55), ("j", 0.45)],
    ("ड", True): [("d", 0.7), ("r", 0.3)],
    ("ढ", True): [("dh", 0.8), ("rh", 0.2)],
}
INDEP_VOWELS = {
    "अ": "a", "आ": "aa", "इ": "i", "ई": "ii", "उ": "u", "ऊ": "uu", "ऋ": "ri", "ए": "e", "ऐ": "ai", "ओ": "o", "औ": "au",
    "ऑ": "o", "ऍ": "e", "ऎ": "e", "ऒ": "o",
}
MATRAS = {
    "ा": "aa", "ि": "i", "ी": "ii", "ु": "u", "ू": "uu", "ृ": "ri", "े": "e", "ै": "ai", "ो": "o", "ौ": "au",
    "ॉ": "o", "ॅ": "e", "ॆ": "e", "ॊ": "o",
}
LABIAL = set("पफबभम")

# vowel -> [(spelling, probability)] in the middle of a word / at the end of a word
VOWEL_MID = {
    "aa": [("aa", 0.70), ("a", 0.30)],
    "ii": [("ee", 0.50), ("i", 0.50)],
    "uu": [("oo", 0.55), ("u", 0.45)],
}
VOWEL_END = {
    "aa": [("a", 0.94), ("aa", 0.06)],
    "ii": [("i", 0.92), ("ee", 0.08)],
    "uu": [("oo", 0.55), ("u", 0.45)],
}
PLAIN_VOWEL = {"a": "a", "i": "i", "u": "u", "ri": "ri", "e": "e", "ai": "ai", "o": "o", "au": "au"}
# vowel sign + nasal sign at the end of a word
VOWEL_NASAL_END = {
    "ii": [("i", 0.50), ("in", 0.44), ("ee", 0.03), ("een", 0.03)],      # नहीं nahi / nahin, कहीं kahin
    "e": [("ein", 0.40), ("e", 0.35), ("en", 0.25)],                       # में mein, तुम्हें tumhe / tumhein / tumhen
    "ai": [("ain", 0.80), ("ai", 0.20)],                                   # हैं hain, मैं main
    "o": [("on", 0.92), ("o", 0.08)],                                      # लोगों logon
    "aa": [("an", 0.62), ("aan", 0.28), ("a", 0.10)],                      # कहाँ kahan
    "uu": [("un", 0.40), ("oon", 0.30), ("u", 0.20), ("oo", 0.10)],
    "i": [("in", 1.0)], "u": [("un", 1.0)], "au": [("aun", 0.7), ("au", 0.3)], "a": [("an", 1.0)], "ri": [("rin", 1.0)],
}
# a doubled consonant: spelling options (the first letters are doubled), and the special pairs
GEMINATE_CHH = [("chh", 0.40), ("cch", 0.30), ("ch", 0.30)]   # अच्छा achha / accha / acha
GEMINATE_CCH = [("cch", 0.40), ("chch", 0.25), ("ch", 0.35)]   # बच्चा baccha / bachcha / bacha


class Tok:
    __slots__ = ("kind", "val", "nukta", "deleted", "indep")

    def __init__(self, kind, val, nukta=False, indep=False):
        self.kind = kind      # C consonant, V vowel, A inherent a, N nasal sign, H visarga
        self.val = val
        self.nukta = nukta
        self.deleted = False
        self.indep = indep


def parse(word):
    """Devanagari word -> list of Tok, or None if it has a character the rules do not cover."""
    w = unicodedata.normalize("NFC", word)
    toks = []
    i = 0
    while i < len(w):
        ch = w[i]
        nxt = w[i + 1] if i + 1 < len(w) else ""
        if ch in CONS:
            nuk = nxt == NUKTA and ch in NUKTA_CONS
            if nxt == NUKTA:
                i += 1
            toks.append(Tok("C", ch, nuk))
            toks.append(Tok("A", "a"))
        elif ch in MATRAS:
            if not toks or toks[-1].kind != "A":
                return None
            toks[-1] = Tok("V", MATRAS[ch])
        elif ch == VIRAMA:
            if not toks or toks[-1].kind != "A":
                return None
            toks.pop()
        elif ch in INDEP_VOWELS:
            toks.append(Tok("V", INDEP_VOWELS[ch], indep=True))
        elif ch in (ANUSVARA, CANDRABINDU):
            if not toks or toks[-1].kind == "N":
                return None
            toks.append(Tok("N", ch))
        elif ch == VISARGA:
            toks.append(Tok("H", "h"))
        else:
            return None
        i += 1
    return toks


def delete_schwas(toks):
    """Mark the inherent vowels that are not spoken. Right to left. The final one goes (except in a one-syllable word and
    after a conjunct ending in y or r: satya, mitra); a middle one goes when a vowel comes directly before its consonant
    and a spoken vowel follows the next consonant, and no nasal sign follows it."""
    n = len(toks)

    def bears(i):
        return 0 <= i < n and toks[i].kind in ("V", "A") and not toks[i].deleted

    first = next((i for i, t in enumerate(toks) if t.kind in ("A", "V")), None)
    last_core = max((i for i, t in enumerate(toks) if t.kind != "H" and t.kind != "N"), default=-1)
    for i in range(n - 1, -1, -1):
        t = toks[i]
        if t.kind != "A":
            continue
        if i + 1 < n and toks[i + 1].kind == "N":
            continue  # kampani, zindagi: a nasal sign keeps the vowel
        if i == first:
            continue  # the vowel of the first syllable is always spoken
        if i == last_core:
            cons = toks[i - 1]
            before = toks[i - 2] if i >= 2 else None
            if before is not None and before.kind == "C" and cons.val in "यर":
                continue  # satya, mitra
            t.deleted = True
            continue
        c_before = toks[i - 2] if i >= 2 else None
        prev_vowel = c_before is not None and bears(i - 2)
        k = i + 1
        while k < n and toks[k].kind == "C":
            k += 1
        if prev_vowel and k < n and bears(k):
            t.deleted = True


def cons_options(t, next_tok, prev_tok, after_next):
    """[(spelling, probability)] of one consonant token."""
    key = (t.val, t.nukta)
    if key in OPTIONS:
        return OPTIONS[key]
    if t.val == "व":
        # w in the colloquial words (wo, wahan, wala, waise, jawab), v in the Sanskrit ones (vichar, vikas); ishwar, vishwas
        nxt_kind = next_tok.kind if next_tok else ""
        wv = next_tok is not None and next_tok.kind in ("A", "V") and next_tok.val in ("a", "aa", "o", "ai", "au") and not next_tok.deleted
        if prev_tok is not None and prev_tok.kind == "C" and prev_tok.val in "शद":
            wv = True
        return [("w", 0.62), ("v", 0.38)] if wv else [("v", 0.80), ("w", 0.20)]
    if t.nukta:
        return [(NUKTA_CONS[t.val], 1.0)]
    return [(CONS[t.val], 1.0)]


def double(s):
    if s in ("chh", "ch"):
        return s
    return s[0] + s if len(s) > 1 else s + s


def slots(toks):
    """The word as a list of slots; each slot is a list of (text, probability) alternatives."""
    out = []
    n = len(toks)
    core_end = max((i for i, t in enumerate(toks) if t.kind not in ("H",)), default=-1)
    i = 0
    while i < n:
        t = toks[i]
        prev = toks[i - 1] if i else None
        nxt = toks[i + 1] if i + 1 < n else None
        if t.kind == "C":
            # conjunct specials
            if nxt is not None and nxt.kind == "C" and not t.nukta and not nxt.nukta:
                if t.val == "क" and nxt.val == "ष":
                    out.append([("ksh", 1.0)])
                    i += 2
                    continue
                if t.val == "ज" and nxt.val == "ञ":
                    out.append([("gy", 1.0)])
                    i += 2
                    continue
                if t.val == "च" and nxt.val in "छच":
                    out.append(GEMINATE_CHH if nxt.val == "छ" else GEMINATE_CCH)
                    i += 2
                    continue
                if t.val == nxt.val:
                    one = CONS[t.val]
                    out.append([(double(one), 0.80), (one, 0.20)])
                    i += 2
                    continue
            after = toks[i + 2] if i + 2 < n else None
            nxt_for_w = toks[i + 1] if i + 1 < n else None
            out.append(cons_options(t, nxt_for_w, prev if prev and prev.kind == "C" else (toks[i - 2] if False else None), after))
        elif t.kind == "A":
            if not t.deleted:
                # an a before an h that closes the syllable is often spoken (and written) e: pehle, kehna, rehna
                after_h = toks[i + 1] if i + 1 < n else None
                h_a = toks[i + 2] if i + 2 < n else None
                if (after_h is not None and after_h.kind == "C" and after_h.val == "ह" and h_a is not None
                        and h_a.kind == "A" and h_a.deleted):
                    out.append([("a", 0.65), ("e", 0.35)])
                else:
                    out.append([("a", 1.0)])
        elif t.kind == "V":
            has_nasal_end = nxt is not None and nxt.kind == "N" and all(x.kind == "H" for x in toks[i + 2:]) and i + 2 >= n - 0 or (
                nxt is not None and nxt.kind == "N" and i + 2 == n)
            final = i == core_end or has_nasal_end
            glide = []
            if t.indep and prev is not None and (prev.kind == "V" or (prev.kind == "A" and not prev.deleted)):
                pv = prev.val if prev.kind == "V" else "a"
                if t.val in ("e", "ai", "i", "ii") and pv in ("i", "ii", "a", "aa", "e", "ai"):
                    glide = [("y", 0.85), ("", 0.15)]
                elif t.val in ("e", "ai") and pv in ("u", "uu", "o"):
                    glide = [("y", 0.45), ("", 0.55)]
            if glide:
                out.append(glide)
            if nxt is not None and nxt.kind == "N" and i + 2 == n:
                out.append(VOWEL_NASAL_END[t.val])
                i += 2
                continue
            if t.val == "aa" and nxt is not None and nxt.kind == "V" and nxt.indep:
                out.append([("a", 0.6), ("aa", 0.4)])  # जाऊँगा jaunga, गाओ gao
            elif t.val == "uu" and t.indep and prev is not None and (prev.kind == "V" or (prev.kind == "A" and not prev.deleted)):
                out.append([("u", 0.6), ("oo", 0.4)])  # आऊँगा aaunga
            elif t.val in VOWEL_MID:
                out.append((VOWEL_END if final else VOWEL_MID)[t.val])
            else:
                out.append([(PLAIN_VOWEL[t.val], 1.0)])
        elif t.kind == "N":
            nxt_c = nxt if nxt is not None and nxt.kind == "C" else None
            out.append([("m", 1.0)] if nxt_c is not None and nxt_c.val in LABIAL else [("n", 1.0)])
        elif t.kind == "H":
            out.append([("h", 1.0)])
        i += 1
    return out


def variants(word, max_variants=6, min_prob=0.01):
    """[(romanisation, prior probability)], best first. Empty if the word has characters the rules do not cover."""
    toks = parse(word)
    if not toks:
        return []
    delete_schwas(toks)
    sl = slots(toks)
    # beam over the product of the slots: keep the most probable prefixes
    beam = [("", 1.0)]
    for opts in sl:
        nxt = {}
        for text, p in beam:
            for o, q in opts:
                s = text + o
                nxt[s] = nxt.get(s, 0.0) + p * q
        beam = sorted(nxt.items(), key=lambda kv: (-kv[1], kv[0]))[:24]
    ranked = [(s, p) for s, p in beam if s and p >= min_prob][:max_variants]
    return ranked


if __name__ == "__main__":
    import sys
    for w in sys.argv[1:]:
        print(w, [(s, round(p, 3)) for s, p in variants(w)])
