# Korean, Japanese and Chinese

Status: built, all three experimental (not reviewed by native speakers): Korean (2-set Hangul), Japanese (romaji to kana,
kana to kanji) and Chinese, Simplified (Pinyin).

Each is a layout of its own in Settings, Languages, *More layouts*, off until the user adds it, and each comes with a language
pack (docs/MULTILANGUAGE.md, "Language packs") that is downloaded on that tap, never with the APK. The layouts themselves are a
few KB in the APK, so they are listed everywhere. Nothing changes for any other layout: every CJK branch in the code is behind
the layout's id (`ime/cjk/Cjk.kt`), and the other layouts' tests run unchanged.

## Korean

`ko_dubeolsik`, "한국어 (두벌식, experimental)": the standard 2-set (Dubeolsik) layout of KS X 5002, the one printed on Korean
keyboards. Consonants on the left, vowels on the right; shift types the five doubled consonants (ㅃ ㅉ ㄸ ㄲ ㅆ) and ㅒ ㅖ.

### Composition

Pure code, no data: `ime/cjk/Hangul.kt` works on the text of the word being typed and nothing else, so there is no hidden state
to lose when the cursor moves, the field restarts or a suggestion is taken. Each key is joined to the last character:

| Typed | Gives | Rule |
|---|---|---|
| ㅎ ㅏ | 하 | an initial and a vowel make a syllable |
| 하 ㄴ | 한 | a consonant after a syllable with no final becomes its final (ㄸ ㅃ ㅉ never: they start a new syllable) |
| 갑 ㅅ | 값 | a final and a consonant may make a double final (ㄳ ㄵ ㄶ ㄺ ㄻ ㄼ ㄽ ㄾ ㄿ ㅀ ㅄ) |
| 고 ㅏ | 과 | a vowel and a vowel may make a double vowel (ㅘ ㅙ ㅚ ㅝ ㅞ ㅟ ㅢ) |
| 한 ㅏ | 하나 | a vowel after a final takes it on to start the next syllable |
| 값 ㅏ | 갑사 | a double final splits: its second half moves on |
| ㄱ ㄱ | ㄱㄱ | a doubled consonant comes only from its own (shifted) key |

**Backspace** takes back one key, not one character: 값 → 갑 → 가 → ㄱ → nothing, 과 → 고 → ㄱ. Keys typed are the
syllable's own parts, so the backspace works the same on a word typed earlier, pasted, or picked from the strip. Hangul composes
in every field, also where Kaon shows no suggestions (passwords, addresses, fields that ask for none): there the word is
underlined while it is typed, as any composing word.

On the Korean layout there is no capital at a sentence start (a shifted key is another letter), no swipe typing, no flick
words and no auto-correction: a space never changes the word, the strip only offers.

### Suggestions

With the Korean pack the strip completes the word. The dictionary (`ko.kdic`, 0.16 MB to download, 0.31 MB on the phone)
holds each word as the keys it is typed with (가방 as ㄱㅏㅂㅏㅇ), and `ime/cjk/CjkSuggestionProvider.kt` turns the word being typed
into its keys before it asks, and the answers back into syllables. So a syllable half typed finds its words: 안녕ㅎ (the ㅎ not
yet joined) and 안녕하 both find 안녕하세요, 감사합 finds 감사합니다. The KDIC format keeps at most 254 symbols per file, which
the 11 172 Hangul syllables would not fit; the 33 jamo do.

Learning works as in every language, on the keys: a word typed twice is suggested from then on. Settings, Learned words shows
Korean words as syllables and forgets them from there. Only Hangul words are learned on the Korean layout (a Latin word typed
there is not).

**The words** are FrequencyWords' Korean list (Hermit Dave, counted from OpenSubtitles 2018, CC BY-SA 4.0): 50 000 eojeol
(words as written between spaces, with their particles), of which 49 000 are written in Hangul syllables only and seen at
least 3 times. Built by `tools/dicts/build_cjk.py` from a pinned commit, the source checked against its SHA-256;
`--check` rebuilds it in CI's dicts job and fails if the committed file differs. Strong profanity is flagged from a short
hand-written list (`tools/dicts/offensive/ko.extra.txt`) and never suggested unprompted. wordfreq's Korean was tried first:
it splits words into morphemes (이, 는, 하), which are not what a person types between spaces.

Without the pack the layout types Hangul exactly the same, without suggestions.

### Tests

`KoreanTest` (every composition and backspace rule, the dictionary round trip, the layout, typing through `InputLogic` in
plain and no-suggestion fields, the suggestions, learning and the Learned words screen, other layouts untouched) and, on the
emulator, `KoreanTypingTest` (a Korean word typed on the real keyboard, backspace inside a syllable, shift for a doubled
consonant).

### Limits

* No next-word suggestions: the pack has no next-word table yet.
* Emoji search uses the English names (the pack carries no emoji names). With "Emoji in your languages" for Korean (Settings,
  Typing; a separate 42 KB download, [EMOJI.md](EMOJI.md)) it uses CLDR's Korean names, the search composes the jamo typed into
  syllables as the field does, and emoji suggestions come for Korean words and phrases.
* Words are eojeol: a word with another particle than the ones in the list completes only up to the stem.
* No Hanja conversion, no 3-set (Sebeolsik) or 10-key (Cheonjiin) layouts.
* The spell checker and swipe typing do not cover Korean.

## Japanese

`ja_romaji`, "日本語 (ローマ字, experimental)": QWERTY, typed in romaji. The comma and full stop keys write 、 and 。 (more marks
on a long press: ・ ？ ！ … 「」『』（）), and a ー key writes the long vowel mark.

### Romaji to kana

`ime/cjk/Romaji.kt`, pure code: the letters become hiragana as they are typed, Hepburn and the "wapuro" spellings both (shi
and si, chi and ti, tsu and tu, fu and hu, ja and zya), kya → きゃ, a doubled consonant → っ (kka → っか), n before a
consonant → ん (and nn, or n' before a vowel: kan'i → かんい; konnnichiha → こんにちは, as on Japanese keyboards), x or l
before a small kana (xa → ぁ, xtsu → っ). A letter still waiting for its syllable stays a letter (かk). Shift makes no capital.

### Kana to kanji

The kana being typed are underlined in the field, and the strip shows their conversions as one row that scrolls sideways
(`SuggestionStripView.setConversion`), in the strip's own font and colours; the first, drawn in the accent colour, is what
**space** takes. Then come the other words of exactly that reading, the hiragana and katakana as typed, longer words that start
with it (ありが → ありがとう), and the words of its beginnings: tapping one of those (東京 for とうきょうにいきます) commits it
and leaves the rest of the kana to convert on. **Enter** commits the kana as typed (a trailing n as ん), without a new line;
backspace takes one kana (or letter) back; a mark, digit or emoji commits the kana as typed, then itself. With nothing typed,
space and enter are as on any layout. The conversions show whatever "Suggestions" says, as they are how kanji are chosen.

`ime/cjk/Converter.kt` finds the best conversion of the whole reading as the cheapest path through the lattice of every word
whose reading is a piece of it (Viterbi), each word's cost plus the cost of its part of speech following the one before:
Mozc's own model, so わたしはがくせいです is 私は学生です and でんしゃがおくれています 電車が遅れています
(`JapaneseTest`). A piece no word covers stays kana.

**The dictionary** is Mozc's open dictionary (`src/data/dictionary_oss`, IPAdic's vocabulary with the Okinawa dictionary and
words Google added; BSD-3 for Mozc, the NAIST/ICOT notice for IPAdic, public domain for the Okinawa dictionary: permissive
licences, compatible with GPL-3.0, whose notices are carried in `assets/dicts/NOTICE.txt`, source 15). `tools/dicts/build_cjk.py`
keeps the readings in hiragana and the cheaper entries (190 000 readings), with Mozc's connection costs rounded to steps of 64,
in a file of its own format, KCNV (described in build_cjk.py): `ja.kconv`, 4.6 MB to download, 14.7 MB on the phone.

## Chinese

`zh_pinyin`, "中文 (拼音, experimental)": QWERTY, typed in Pinyin without tones (zhongguo; ü as v: lv 绿, nv 女). The comma and
full stop keys write ， and 。 (、；：？！…“”‘’（）《》 on a long press).

The letters being typed are underlined in the field, and the strip's row offers the best conversion of all of them (nihao →
你好, woshixuesheng → 我是学生, jintiantianqihenhao → 今天天气很好), the words of exactly those letters, the words that start with
them (zhongg → 中国), and the characters and words of their beginnings: tapping one (我 for woaini) commits it and leaves the
rest of the letters to go on with. Space takes the first, enter commits the letters as typed, backspace takes one letter back,
as for Japanese. Pinyin needs no syllable rules here: the converter segments the letters straight into the dictionary's words
(the cheapest path, each word costing its frequency and a fixed cost per word, so fewer, longer words win); letters no word
covers end the conversion there, and stay to be typed on.

**The dictionary** is rime-ice's (by Dvel and its contributors, GPL-3.0, the licence of Kaon itself): its base word list (the
240 000 words of weight 1000 or more, of 540 000) and the Table of General Standard Chinese Characters (8105 characters),
`zh.kconv`, 3.0 MB to download, 7.2 MB on the phone. rime-ice says it put its words together from the Thunisoft system word
list, Tsinghua's open word lists (THUOCL, MIT), a list of common modern Chinese words and two-character words of Tencent AI
Lab's word embeddings, checked against the standard dictionaries; this is recorded in `assets/dicts/NOTICE.txt`, source 16.
CC-CEDICT with wordfreq's Chinese frequencies was the other candidate (both CC BY-SA 4.0); its host could not be reached from
the build machine, and its readings would have needed a frequency for each reading of a character.

## Packs, memory and speed

| Pack | File | To download | On the phone |
|---|---|---|---|
| ko | `ko.kdic` | 0.16 MB | 0.31 MB |
| ja | `ja.kconv` | 4.6 MB | 14.7 MB |
| zh | `zh.kconv` | 3.0 MB | 7.2 MB |

They are in the release `language-packs-3` (docs/MULTILANGUAGE.md, "Language packs"), downloaded only when the user adds the
language, and "not available yet" until the owner publishes it. Adding the language waits for its pack, as for every language of
after 0.1.30. The APK grows only by the code and the three layouts. The offline edition imports them like every pack
(docs/UPDATES.md, "The offline edition"): the confirmation names the file of `language-packs-3` (`ko.kdic.gz`, `ja.kconv.gz`,
`zh.kconv.gz`) and Import files picks it.

A conversion dictionary is **memory-mapped** (`ConversionDictionary.open`): nothing of it is copied onto the heap, and only the
pages a lookup touches are read from flash, so the 14.7 MB of Japanese cost no heap and little memory. It is mapped on a
background thread when a field starts on the layout (`CjkSuggestionProvider`), and let go when the keyboard is hidden or another
layout is used. A conversion runs only while typing, for the key just typed: 0.25 ms for 29 kana and 0.32 ms for 51 Pinyin
letters on the build machine's JVM (`JapaneseTest`, `ChineseTest` measure it), well under a frame on a phone, so it runs where
the key is handled. Nothing runs in the background otherwise, and nothing typed leaves the phone.

**Fonts**: the strip and the field draw with the system font, which has CJK glyphs on every Android Kaon supports (8 and later:
Noto Sans CJK); no font is shipped.

## Tests

`KoreanTest`, `JapaneseTest`, `ChineseTest` (composition, conversion, typing through `InputLogic`, the packs' files),
`ConversionRowTest` (the strip's row: a tap, a slide that scrolls, the row put back), and `KoreanTypingTest` on the emulator.
The layouts are also in `ShippedLayoutsTest`, and the packs in `LanguagePackCatalogTest`.

## Limits

* Experimental: none of the three has been reviewed by a native speaker.
* Japanese: no 12-key flick (kana) layout yet; no learning of the words picked (the same conversion comes first next time);
  no conversion of a phrase split by hand (a candidate of the beginning is the way to convert in parts); no full-width
  space; in a password or other no-suggestion field the layout types Latin letters.
* Chinese: Simplified only; no initials-only abbreviations (zg for 中国), no apostrophe to split syllables (xi'an), no learning;
  in a no-suggestion field the layout types Latin letters.
* None of the three has next-word suggestions, the spell checker or swipe typing. Japanese and Chinese have no emoji names
  of their own (emoji search uses English: their readings typed in Latin letters cannot search names written in kanji or
  hanzi) and no emoji suggestions; Korean has both with its "Emoji in your languages" download.
