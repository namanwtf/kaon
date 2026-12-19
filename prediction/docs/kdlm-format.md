# KDLM: the "Better suggestions" next-word model file

A `.kdlm` file is one language's next-word model (docs/PREDICTION_PACKS.md): a trigram model in back-off form, quantised,
laid out so that the keyboard can memory-map it and answer without reading it into the heap. Written by
`tools/dicts/build_prediction_packs.py`, read by `KdlmModel` (this module). Everything is little-endian.

## Header

| bytes | field |
|---|---|
| 4 | `KDLM` |
| 1 | version (1) |
| 1 | 0 (reserved) |
| 1 + n | language: length byte, then ASCII (`en`, `de`) |
| 4 | V: number of words (at most 65 533); id V is the start of a sentence (BOS), V + 1 an unknown word (UNK) |
| 4 | nBi: number of stored word pairs |
| 4 | nTriCtx: number of two-word contexts with stored triples |
| 4 | nTri: number of stored word triples |
| 4 | wordBytes: size of the word blob |
| 4 | CRC-32 of the whole file without these four bytes |

## Body

| array | type | content |
|---|---|---|
| wordEnd | u32[V] | end of each word in the blob |
| words | UTF-8, wordBytes | the words, lower case, sorted by their accent-folded form (`Folding`), then as written, both in UTF-16 order: the words a typed prefix can complete are one run of ids |
| uni | u8[V + 2] | the single word's probability (continuation counts), quantised; 255 for BOS and UNK |
| biStart | u32[V + 3] | the pairs after word b are entries biStart[b] until biStart[b + 1] (b may be BOS or UNK) |
| biBow | u8[V + 2] | back-off weight of b (1 when b has no stored pairs) |
| biId, biQ | u16[nBi], u8[nBi] | the next word of each pair (ascending within each b) and its probability |
| triKey | u32[nTriCtx] | (b << 16) \| a for each context "a b", strictly ascending |
| triStart | u32[nTriCtx + 1] | the triples of context i are entries triStart[i] until triStart[i + 1] |
| triBow | u8[nTriCtx] | back-off weight of the context |
| triId, triQ | u16[nTri], u8[nTri] | the next word of each triple (ascending within each context) and its probability |

A probability or weight p is stored as q = round(−log10(p) × 25), clipped to 0..255 (a step of about 10 %).

## Reading

P(w | a b) = triQ of the triple "a b w" when stored; otherwise triBow(a b) (1 when the context has no triples) × P(w | b),
where P(w | b) = biQ of the pair "b w" when stored, otherwise biBow(b) × uni(w). After one known word with the word before it
unknown, only P(w | b) is used.

The reader checks everything the lookups rely on when it opens a file (header, length, CRC-32, word ends ascending, every
range ascending and inside its array, ids ascending and below V, contexts ascending): a damaged or forged file is refused
with `KdlmFormatException` and can never make a lookup read out of range.
