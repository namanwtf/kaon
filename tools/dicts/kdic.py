"""KDIC v1 writer and an independent reader (used to verify what was written).

The format is documented in prediction/docs/kdic-format.md. All integers are little-endian,
"varint" is unsigned LEB128.

    "KDIC" u8 version(1) u8 flags u8 langLen lang[langLen]
    u32 wordCount u8 alphabetLen u16[alphabetLen] (sorted UTF-16 code units)
    u32 trieLen u32 bigramLen u32 casedLen u32 crc32(every byte of the file except these four)
    trie bigram cased

Trie: the children of the root, then recursively, in pre-order. A node is
    u8 b0   bit7 hasNextSibling, bit6 hasChild, bit5 isWord, bits4..2 word flags (OFFENSIVE=1, PROPER=2, ACRONYM=4)
    u8 symbol (index into the alphabet)
    varint skip   only if hasNextSibling and hasChild: byte length of this node's descendants
    u8 freq       only if isWord
followed by its descendants (first child immediately after the node). Word ids are the pre-order
rank of word nodes, which equals the index in the sorted word list.
"""
import struct
import zlib

FLAG_OFFENSIVE = 1
FLAG_PROPER = 2
FLAG_ACRONYM = 4

FILE_HAS_BIGRAMS = 1
FILE_HAS_CASED = 2


def varint(n):
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def read_varint(buf, pos):
    shift = 0
    val = 0
    while True:
        b = buf[pos]
        pos += 1
        val |= (b & 0x7F) << shift
        if not b & 0x80:
            return val, pos
        shift += 7


def _build_trie(words):
    """words: sorted list of (word, freq, flags). Returns nested dict trie."""
    root = {}
    for w, f, fl in words:
        node = root
        for ch in w:
            node = node.setdefault(ch, {})
        node[None] = (f, fl)
    return root


def _serialize(children, sym):
    """Serialize the children (dict char->node) of one node. Returns bytes."""
    keys = sorted(k for k in children if k is not None)
    out = bytearray()
    for i, ch in enumerate(keys):
        node = children[ch]
        sub = _serialize(node, sym)
        has_sib = i < len(keys) - 1
        is_word = None in node
        b0 = (0x80 if has_sib else 0) | (0x40 if sub else 0) | (0x20 if is_word else 0)
        if is_word:
            b0 |= (node[None][1] & 7) << 2
        out.append(b0)
        out.append(sym[ch])
        if has_sib and sub:
            out += varint(len(sub))
        if is_word:
            out.append(node[None][0])
        out += sub
    return bytes(out)


def write_kdic(lang, words, bigrams=None, starts=None, cased=None):
    """words: iterable of (word, freq 0..255, flags). Words must be lowercase, unique, BMP only.
    bigrams: dict first_word -> list of (next_word, weight 1..255), both in words.
    starts: list of (word, weight) for the start of a sentence.
    cased: dict word -> exact-case form (when not just capitalised / upper-cased).
    Returns bytes."""
    words = sorted(words, key=lambda t: t[0])
    for i in range(1, len(words)):
        if words[i][0] == words[i - 1][0]:
            raise ValueError("duplicate word " + words[i][0])
    alphabet = sorted({ch for w, _, _ in words for ch in w})
    if len(alphabet) > 254:
        raise ValueError("alphabet too large: %d" % len(alphabet))
    for ch in alphabet:
        if ord(ch) > 0xFFFF:
            raise ValueError("non-BMP char " + repr(ch))
    sym = {ch: i for i, ch in enumerate(alphabet)}
    for w, f, fl in words:
        if not 0 <= f <= 255:
            raise ValueError("freq out of range for " + w)
    trie = _serialize(_build_trie(words), sym)
    ids = {w: i for i, (w, _, _) in enumerate(words)}

    flags = 0
    bigram_bytes = b""
    if bigrams or starts:
        flags |= FILE_HAS_BIGRAMS
        bigram_bytes = bigram_section(ids, bigrams, starts)

    cased_bytes = b""
    if cased:
        flags |= FILE_HAS_CASED
        items = sorted((ids[w], form) for w, form in cased.items() if w in ids)
        out = bytearray(varint(len(items)))
        prev = 0
        for wid, form in items:
            enc = form.encode("utf-8")
            out += varint(wid - prev) + varint(len(enc)) + enc
            prev = wid
        cased_bytes = bytes(out)

    body = trie + bigram_bytes + cased_bytes
    head = bytearray(b"KDIC")
    head += bytes([1, flags])
    lang_b = lang.encode("ascii")
    head += bytes([len(lang_b)]) + lang_b
    head += struct.pack("<I", len(words))
    head += bytes([len(alphabet)])
    for ch in alphabet:
        head += struct.pack("<H", ord(ch))
    head += struct.pack("<III", len(trie), len(bigram_bytes), len(cased_bytes))
    crc = zlib.crc32(body, zlib.crc32(bytes(head))) & 0xFFFFFFFF
    return bytes(head) + struct.pack("<I", crc) + body


def bigram_section(ids, bigrams, starts):
    """The bigram section of a KDIC file: [ids] maps each word to its id (its rank in sorted order), [bigrams] and [starts]
    as in write_kdic. Pairs whose words have no id are left out."""
    out = bytearray()
    starts = [(ids[w], wt) for w, wt in (starts or []) if w in ids]
    out += varint(len(starts))
    for wid, wt in starts:
        out += varint(wid) + bytes([wt])
    entries = []
    for first, fols in (bigrams or {}).items():
        if first not in ids:
            continue
        fols = [(ids[n], wt) for n, wt in fols if n in ids]
        if fols:
            entries.append((ids[first], sorted(fols)))
    entries.sort()
    out += varint(len(entries))
    prev = 0
    for fid, fols in entries:
        blob = bytearray()
        blob += varint(len(fols))
        pn = 0
        for nid, wt in fols:
            blob += varint(nid - pn) + bytes([wt])
            pn = nid
        out += varint(fid - prev) + varint(len(blob)) + blob
        prev = fid
    return bytes(out)


KDP_MAGIC = b"KDPS"
KDP_VERSION = 1


def write_kdp(lang, kdic_bytes, bigrams=None, starts=None):
    """A .kdp file: the word pairs and sentence starters of [lang] for the dictionary [kdic_bytes] (which has none of its own),
    read by the keyboard with KdicDictionary.withPairsFrom. Little-endian: "KDPS", version 1, the language (length byte +
    ASCII), the CRC-32 of the dictionary's trie section (uint32), the length of the bigram section (uint32), the section (as
    in a KDIC file), then the CRC-32 of every byte before it (uint32)."""
    d = KdicFile(kdic_bytes)
    assert d.lang == lang
    ids = {w: i for i, (w, _, _) in enumerate(d.words)}
    section = bigram_section(ids, bigrams, starts)
    lang_b = lang.encode("ascii")
    out = bytearray(KDP_MAGIC) + bytes([KDP_VERSION, len(lang_b)]) + lang_b
    out += struct.pack("<II", zlib.crc32(d.trie) & 0xFFFFFFFF, len(section)) + section
    out += struct.pack("<I", zlib.crc32(bytes(out)) & 0xFFFFFFFF)
    return bytes(out)


def read_kdp(data, kdic_bytes):
    """The bigram section of a .kdp file, checked as the keyboard checks it against the dictionary [kdic_bytes]."""
    assert data[:4] == KDP_MAGIC and data[4] == KDP_VERSION, "not a KDPS file"
    n = data[5]
    lang = data[6:6 + n].decode("ascii")
    pos = 6 + n
    trie_crc, length = struct.unpack_from("<II", data, pos)
    pos += 8
    assert pos + length + 4 == len(data), "length mismatch"
    assert struct.unpack_from("<I", data, len(data) - 4)[0] == zlib.crc32(data[:-4]) & 0xFFFFFFFF, "crc mismatch"
    d = KdicFile(kdic_bytes)
    assert d.lang == lang, "pairs of another language"
    assert zlib.crc32(d.trie) & 0xFFFFFFFF == trie_crc, "pairs of another word list"
    return data[pos:pos + length]


class KdicFile:
    """Independent reader: decodes a whole file into python structures."""

    def __init__(self, data):
        assert data[:4] == b"KDIC", "bad magic"
        assert data[4] == 1, "bad version"
        self.flags = data[5]
        n = data[6]
        self.lang = data[7:7 + n].decode("ascii")
        pos = 7 + n
        (self.word_count,) = struct.unpack_from("<I", data, pos)
        pos += 4
        alen = data[pos]
        pos += 1
        self.alphabet = [chr(struct.unpack_from("<H", data, pos + 2 * i)[0]) for i in range(alen)]
        pos += 2 * alen
        trie_len, big_len, cased_len, crc = struct.unpack_from("<IIII", data, pos)
        crc_pos = pos + 12
        pos += 16
        body = data[pos:]
        assert len(body) == trie_len + big_len + cased_len, "length mismatch"
        assert zlib.crc32(data[crc_pos + 4:], zlib.crc32(data[:crc_pos])) & 0xFFFFFFFF == crc, "crc mismatch"
        self.trie = body[:trie_len]
        self.bigram = body[trie_len:trie_len + big_len]
        self.cased = body[trie_len + big_len:]
        self.words = []  # (word, freq, flags) in id order
        self._walk(0, trie_len, "")
        assert len(self.words) == self.word_count, "word count mismatch %d != %d" % (len(self.words), self.word_count)

    def _walk(self, pos, end, prefix):
        t = self.trie
        while pos < end:
            b0 = t[pos]
            ch = self.alphabet[t[pos + 1]]
            pos += 2
            skip = 0
            if b0 & 0x80 and b0 & 0x40:
                skip, pos = read_varint(t, pos)
            word = prefix + ch
            if b0 & 0x20:
                self.words.append((word, t[pos], (b0 >> 2) & 7))
                pos += 1
            if b0 & 0x40:
                if b0 & 0x80:
                    self._walk(pos, pos + skip, word)
                    pos += skip
                else:
                    # last sibling: descendants run to the end of the parent's block
                    self._walk(pos, end, word)
                    pos = end
            if not b0 & 0x80:
                return

    def bigram_table(self):
        b = self.bigram
        if not b:
            return [], {}
        pos = 0
        n, pos = read_varint(b, pos)
        starts = []
        for _ in range(n):
            wid, pos = read_varint(b, pos)
            starts.append((self.words[wid][0], b[pos]))
            pos += 1
        n, pos = read_varint(b, pos)
        table = {}
        fid = 0
        for _ in range(n):
            d, pos = read_varint(b, pos)
            fid += d
            blen, pos = read_varint(b, pos)
            end = pos + blen
            cnt, pos = read_varint(b, pos)
            nid = 0
            fols = []
            for _ in range(cnt):
                d, pos = read_varint(b, pos)
                nid += d
                fols.append((self.words[nid][0], b[pos]))
                pos += 1
            assert pos == end
            table[self.words[fid][0]] = fols
        return starts, table

    def cased_forms(self):
        b = self.cased
        if not b:
            return {}
        pos = 0
        n, pos = read_varint(b, pos)
        out = {}
        wid = 0
        for _ in range(n):
            d, pos = read_varint(b, pos)
            wid += d
            ln, pos = read_varint(b, pos)
            out[self.words[wid][0]] = b[pos:pos + ln].decode("utf-8")
            pos += ln
        return out
