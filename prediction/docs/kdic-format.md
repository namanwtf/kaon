# KDIC: Kaon's dictionary format (version 1)

One file per language (`en.kdic`, `de.kdic`...), read with a single `read()` into one `ByteArray` and navigated in place,
so there is no per-word object, no parsing pass over the text and no second copy. The English file (60 035 words,
bigrams, case forms) is 566 KB; loading it takes about 3 ms (parse, CRC-32 over the whole file, one structural scan that
also indexes the words).

All integers are little-endian. `varint` is unsigned LEB128.

```
"KDIC"                       4 bytes magic
u8   version                 1
u8   flags                   bit0 has bigrams, bit1 has exact-case forms (informational: sections are sized below)
u8   langLen, ASCII lang     BCP-47 tag, e.g. "en", "nb"
u32  wordCount
u8   alphabetLen, u16[alphabetLen]   the distinct UTF-16 code units used, ascending
u32  trieLen, u32 bigramLen, u32 casedLen
u32  crc32                   of every byte of the file except these four (so the header is covered too)
trie bytes | bigram bytes | cased bytes
```

## Trie

Words are stored lower-cased (with the language's own rules, so Turkish `I` -> `ı`). The trie is serialised in
pre-order, children sorted by symbol; the first child follows its parent immediately, so only siblings need a pointer:

```
u8  b0      bit7 hasNextSibling | bit6 hasChild | bit5 isWord | bits4..2 word flags
u8  symbol  index into the alphabet
varint skip only if hasNextSibling AND hasChild: byte length of this node's descendants
u8  freq    only if isWord: 0..255
```

Word flags: `1` offensive, `2` proper noun (display capitalised), `4` acronym (display upper case).
The id of a word is its pre-order rank among word nodes, which is also its index in alphabetical order. The reader
builds one `IntArray` (word id -> node offset) with a linear scan; id -> string walks down from the root.

`freq` is `round(32 * zipf)` where zipf is wordfreq's log10 frequency per billion words (8 -> 255), so one step is
about 7 % in frequency and the scale is comparable between languages.

Why a trie and not a hash/sorted list: prefix completion is a subtree walk, and typo search prunes whole subtrees
(see `TrieSearch`), which is what keeps correction under a millisecond for typical words. A node costs 2 bytes plus 1
for words plus ~1.5 for the sibling skip; with shared prefixes that is about 7 bytes per word (German: 60 008 words in
435 KB without bigrams).

## Bigrams (optional)

```
varint startCount, then startCount x (varint wordId, u8 weight)      likely sentence starters
varint entryCount, then per entry (ascending first word id):
    varint firstIdDelta, varint blobLen,
    blob = varint followerCount, followerCount x (varint idDelta, u8 weight)   followers ascending by id
```

`weight = clamp(round(255 + 28 * log2 p), 1, 255)` with `p` the conditional probability of the follower; the reader
returns `p = 2^((weight - 255) / 28)`. The reader indexes the entries (first ids and blob offsets) at load time and
decodes a blob only when asked.

## Exact-case forms (optional)

`varint count`, then per entry `varint wordIdDelta, varint byteLen, UTF-8 bytes`: spellings that are not simply
capitalised or upper-cased (`iPhone`, `McDonald's`, `YouTube`).

## Validation (the reader never trusts the file)

`KdicDictionary.read` throws `KdicFormatException` (and nothing else: runtime and out-of-memory errors are mapped to it)
unless the file is complete and consistent. Beyond magic, version and the CRC it checks, with every read bounded by the
section it belongs to:

* `wordCount * 3 <= trieLen` before any array is sized from it (a word needs at least 3 bytes); lengths add up to the file size;
* trie: every record inside the section, symbols inside the alphabet, strictly ascending among siblings, a node that
  announces children is followed by them, **every sibling skip is positive and equals the true size of the node's
  descendants**, depth at most 256 (no recursion is used), the declared number of words is found exactly;
* bigrams and cased forms: every varint is at most 5 bytes and fits 31 bits, every count is bounded by the bytes that
  remain (so no array is sized from an unchecked number), word ids are below `wordCount`, entries are strictly
  ascending, blobs are consumed exactly and the section has no trailing bytes.

After a successful `read` no query can go out of range or loop. `KdicHostileInputTest` covers this.

## Stability

The version byte is checked; a reader rejects other versions. Two independent writers exist (`KdicWriter.kt` for tools
and tests, `tools/dicts/kdic.py` for the build); the build verifies every file it writes with an independent reader
(`kdic.KdicFile`), and the module tests load every shipped file with the Kotlin reader.
