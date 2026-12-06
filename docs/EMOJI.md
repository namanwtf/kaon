# Emoji panel, toolbar, undo chip and emoji suggestions

What was added in 0.1.6, where the data comes from, and what it costs. Everything here is additive and switchable: with
"Show toolbar button" and "Suggest emoji" both off, the keyboard looks and behaves as before.

## What the user sees

* **Toolbar.** On the suggestion strip of a normal text field, a small toggle button opens a row of pills: Emoji and Settings
  (more arrive later). When the strip has no suggestions the same row is shown as the idle state, so the strip is never a
  blank gap. The strip keeps its height, so the window never jumps. Settings, Typing, "Show toolbar button" (default on in
  0.1.6; off since, as the emoji key on the bottom row, the comma's settings gear and the mic in the suggestion bar took over
  what it offered; switching it on brings it back as it was).
  Not shown in password, URL, email and number fields, or on the symbols pages (the letters page only). The three suggestion
  slots keep the width they had: the toggle sits over the near end of the first slot (the last one in a right-to-left row), so
  only that slot's text and tap area give way to it (48 dp of about 120 dp on a phone); the other two do not move. Every
  button, the toggle and the chips have a tap area as tall as the row and at least 48 dp wide, and the row is mirrored for
  right-to-left layouts. The first letter typed closes an open toolbar, so a bold autocorrection is never hidden. With "Show
  toolbar button" off the emoji panel cannot be opened from the keyboard, but emoji suggestions still work.
* **Emoji panel.** Replaces the keys at the same height (inner screen and landscape included). Nine category tabs and a
  Recents tab (30 at most, long-press to remove one, "Clear recent emoji" in Settings, Typing). Long-press an emoji that has
  skin tones to choose one; the choice is remembered for that emoji. Search by name and keyword. A back-to-letters key and a
  backspace key. Content descriptions for TalkBack, mirrored for right-to-left layouts.
* **Undo chip.** About 3 seconds after a gesture word-delete or an autocorrect, an "Undo" chip appears in the strip. It uses
  the existing undo path, is kept in memory only, and goes away when you type or move the cursor.
* **Emoji suggestions.** Settings, Typing, "Suggest emoji" (default on). While typing a word from a short, reviewed list (pizza,
  love, birthday...), one or two emoji appear in the strip; tapping one keeps the word and adds the emoji after it (with the
  space a picked suggestion gets). Rules in "Suggestion rules" below.
* **Forgetting.** "Clear recent emoji" (Settings, Typing) asks first. Privacy, "Clear learned words" ("Forget everything Kaon has
  learned") also forgets the recent emoji and the chosen skin tones, and says so. "Reset all settings" leaves the emoji memory
  alone, and its confirmation says so.

## Data: sources and licences

| Source | Used for | Licence |
|---|---|---|
| Unicode emoji data, `emoji-test.txt` (emoji 18.0) | the emoji, their order, groups, English names, skin-tone variants | Unicode License v3 (Unicode-3.0) |
| Unicode CLDR 49 annotations, `annotations/en.xml` and `annotationsDerived/en.xml` | search keywords | Unicode License v3 (Unicode-3.0) |
| `tools/emoji/curated_suggest_en.txt` | hand-written emoji suggestion words | written for Kaon, CC0 |

Both Unicode files are fetched from the `unicode-org/cldr` repository at the tag `release-49` and pinned by SHA-256 in the
generator. The licence text is in `app/src/main/assets/emoji/NOTICE.txt` and in the credits screen. No keyword table,
emoji list or icon of any other keyboard was used.

## Generator

`python3 tools/emoji/build_emoji.py [--cache DIR] [--check]` (Python standard library only, deterministic). The generated
files are committed, so building the app needs neither Python nor network access. `--check` fails if the committed files
differ from a fresh build.

| File | Size | Content |
|---|---|---|
| `emoji.txt` | 38,160 B | 1,923 emoji by category; skin-tone variants after a tab |
| `names_en.txt` | 98,361 B | per emoji (same order): name and keywords |
| `suggest_en.txt` | 7,463 B | 523 suggestion words (199 curated) with one or two emoji each, and the shortest allowed prefix of some |

The files are plain text assets, compressed by the APK. Formats: `emoji.txt` starts with `kaon-emoji 1`, a line `=<category>`
starts a category, a line is the emoji and optionally a tab and its five uniform skin-tone variants. `names_<lang>.txt` and
`suggest_<lang>.txt` start with `set <count> <hash>` (the count and a hash of the emoji list, so a file for a different
`emoji.txt` is refused), then `name<TAB>kw|kw` or `word<TAB>index [index] [p<letters>]`. Comment lines start with `# ` (with the space:
the keycap `#` emoji starts with a bare `#`).

Mixed-tone variants (a handshake of a light and a dark hand) are left out; only the five uniform tones are kept.

### Adding a language

Names: add the language code to `LANGS` in the generator (the CLDR file must exist) and rebuild; the panel uses
`names_<lang>.txt` for the layout language and falls back to English. Suggestions: add `curated_suggest_<lang>.txt` and `deny_suggest_<lang>.txt` (and, for the most frequent words of the language, a
frequency list like the English one in the generator)
and the code to `LANGS`. Suggestions are offered only for a layout whose language has its own `suggest_<lang>.txt`, because
English words must not trigger on, say, German text. Today only English exists; Hinglish can be added the same way.

## Suggestion rules

What may suggest an emoji (`suggest_en.txt`, 523 words): the 199 words of the hand-written list `curated_suggest_en.txt`, and the
324 words that are the whole name of an emoji (pizza, taco, banana, rocket...) and are not among the 2,000 most frequent English
words, not people, symbols or flags. Nothing is derived from keywords or from parts of names, so "family", "order", "class",
"check" and the like never suggest anything. The deny list `deny_suggest_en.txt` (religion, sexual orientation, health, death
and violence, drugs and drink, countries and flags, insults, and everyday words with another meaning: 409 words) removes a word
even when it is an exact emoji name or a curated line, and the generator stops if the curated list names one; flags, religious
symbols and so on stay in the panel and in the search, they are only never offered while typing. The OK hand is not used (it is rude
in some places): "ok" suggests the thumbs up. Tests: `EmojiSuggestionQualityTest` (no derived word for any of the top 2,000
words, the deny list is listed and honoured, a list of traps) and `tools/test_build_emoji.py`.

The word being typed is folded (lower case, accents and apostrophes removed: "don't", "Don’t" and "DONT" are the same word) and
looked up in the index by binary search over a sorted word list. Matches:

* an exact word of the index, or its plural ("hearts" finds "heart");
* while typing, a prefix that the data allows: at least 5 letters, and no word of the 50,000 most frequent English words begins
  like it except the word itself with an ending ("birthd" suggests the cake; "compa" never suggests the compass, "ever" nothing),
  and never in the first word of a sentence. The generator writes the shortest allowed prefix of a word as `p<n>` in the file;
* after a finished word and a space, only an exact match.

Frequency: words are counted as they go by; after a suggestion the next one comes at least two words later (never two in a row),
a suggestion after a space needs one more word of distance, every suggestion that is not taken pushes the next one one word
further away (up to six), and a taken one resets that. All counters are in memory and start again with every field.

Never offered, never learned from: password, visible-password, no-suggestions (`TYPE_TEXT_FLAG_NO_SUGGESTIONS`), URL and
email fields, incognito. `InputLogic` sends no word to the emoji code unless learning is allowed in a plain text field; the
controller checks the same rule again. Glyphs the font cannot draw are filtered out of the panel and of the suggestions. The
chosen skin tone applies to a suggested emoji. Inserting a suggestion goes through the editing layer as one commit: the typed
word stays and is finished exactly as if you had pressed space (learned the same way, never corrected), then the emoji follows with
the spacing a picked suggestion gets, and Recents is updated. The emoji itself is never learned as a word.

## Cost

No permission, no network code, no service, receiver or job was added (`tools/privacy_check.py` passes).

* **Loading.** Nothing is read until the panel is first opened, the toolbar is opened or a word is first typed with suggestions on.
  Then one worker thread (created on demand, gone five seconds after its last job) reads the three files and probes the glyphs; the
  search index is built on the same thread when the search is opened. The glyph answer is cached per OS build in a small bit file in
  the app's cache directory (`Paint.hasGlyph` is only called again after an OS or font update). A read that fails is not repeated in
  a loop: the panel says "Emoji could not be loaded", and a new field, another language or opening the panel again tries once more.
  After a language switch the data of the other language is never used. The data is freed 45 seconds after the keyboard hides (one
  timer, no polling; showing the keyboard again in that time keeps it) and when the system asks for memory; an open panel reads it
  again when the keyboard comes back.
* **Memory** (measured on a desktop JVM, so only the order of magnitude counts): the word index is about 31 KiB of heap; the whole
  `EmojiData` (1,923 emoji with names and keywords, the search index and the word index) is about 2.0 MiB, of which about 1.0 MiB is
  the list with names alone. It exists only while the keyboard is shown (and for the grace period).
* **Suggestion index** (measured by `EmojiSuggestMeasureTest`, so a phone is several times slower): file 7,463 B (523 words, down
  from 27,177 B and 2,136 words); parse about 1 ms; one lookup (fold the word, binary search, pick the emoji) about 0.12-0.25
  microseconds on average over 1.96 million keystroke-sized calls; 0 bytes allocated in 200,000 lookups (the test fails above 32 KiB).
  The test also fails if the file passes 64 KiB or the lookup passes 20 microseconds.
* **Reach of the suggestions** (`EmojiSuggestionQualityTest`): 137 of the 2,000 most frequent English words and 299 of the 6,000 (5.0%)
  can show an emoji, all of them hand-picked; before the review it was 365 and 953 (15.9%). No typing state of any other word of the
  top 6,000 shows an emoji (before, 995 of them did at some prefix).
* **Drawing.** The panel and the strip allocate nothing in `onDraw` or `onTouchEvent`, and no icon is tinted while drawing; text
  positions, tap areas and the glyph grid are prepared when the layout changes.

## Not verified without a real phone

The real glyph probe on the phone's font (tofu boxes), TalkBack speech, haptics of the long-press popup, the feel of the
scrolling, fold and unfold on the foldable (the tests recreate the view and check that state survives), and the load time of
the first panel opening on a slow phone.
