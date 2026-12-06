# Emoji panel, toolbar, undo chip and emoji suggestions

What was added in 0.1.6, where the data comes from, and what it costs. Everything here is additive and switchable: with
"Show toolbar button" and "Suggest emoji" both off, the keyboard looks and behaves as before.

## What the user sees

* **Toolbar.** On the suggestion strip of a normal text field, a small toggle button opens a row of pills: Emoji and Settings
  (more arrive later). When the strip has no suggestions the same row is shown as the idle state, so the strip is never a
  blank gap. The strip keeps its height, so the window never jumps. Settings, Typing, "Show toolbar button" (default on).
  Not shown in password, URL, email and number fields, or on the symbols page.
* **Emoji panel.** Replaces the keys at the same height (inner screen and landscape included). Nine category tabs and a
  Recents tab (30 at most, long-press to remove one, "Clear recent emoji" in Settings, Typing). Long-press an emoji that has
  skin tones to choose one; the choice is remembered for that emoji. Search by name and keyword. A back-to-letters key and a
  backspace key. Content descriptions for TalkBack, mirrored for right-to-left layouts.
* **Undo chip.** About 3 seconds after a gesture word-delete or an autocorrect, an "Undo" chip appears in the strip. It uses
  the existing undo path, is kept in memory only, and goes away when you type or move the cursor.
* **Emoji suggestions.** Settings, Typing, "Suggest emoji" (default on). While typing a word that is an emoji name or keyword
  (or a prefix of 4+ letters that leads to one emoji), one or two emoji appear in the strip; tapping one replaces the word
  (or adds the emoji after a finished word). Rules in "Suggestion rules" below.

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
| `suggest_en.txt` | 27,177 B | 2,136 suggestion words (212 of them curated) with one or two emoji each |

The files are plain text assets, compressed by the APK. Formats: `emoji.txt` starts with `kaon-emoji 1`, a line `=<category>`
starts a category, a line is the emoji and optionally a tab and its five uniform skin-tone variants. `names_<lang>.txt` and
`suggest_<lang>.txt` start with `set <count> <hash>` (the count and a hash of the emoji list, so a file for a different
`emoji.txt` is refused), then `name<TAB>kw|kw` or `word<TAB>index [index]`. Comment lines start with `# ` (with the space:
the keycap `#` emoji starts with a bare `#`).

Mixed-tone variants (a handshake of a light and a dark hand) are left out; only the five uniform tones are kept.

### Adding a language

Names: add the language code to `LANGS` in the generator (the CLDR file must exist) and rebuild; the panel uses
`names_<lang>.txt` for the layout language and falls back to English. Suggestions: add `curated_suggest_<lang>.txt` (optional)
and the code to `LANGS`. Suggestions are offered only for a layout whose language has its own `suggest_<lang>.txt`, because
English words must not trigger on, say, German text. Today only English exists; Hinglish can be added the same way.

## Suggestion rules

The word being typed is folded (lower case, accents and apostrophes removed: "don't", "Don’t" and "DONT" are the same word)
and looked up in the index by binary search over a sorted word list. Matches:

* an exact word of the index, or its plural ("hearts" finds "heart");
* while typing, a prefix of 4 or more letters whose words all lead to the same first emoji ("birthd" gives the cake), but not
  in the first word of a sentence;
* after a finished word and a space, only an exact match.

Frequency: words are counted as they go by; after a suggestion the next one comes at least two words later (never two in a row),
a suggestion after a space needs one more word of distance, every suggestion that is not taken pushes the next one one word
further away (up to six), and a taken one resets that. All counters are in memory and start again with every field.

Never offered, never learned from: password, visible-password, no-suggestions (`TYPE_TEXT_FLAG_NO_SUGGESTIONS`), URL and
email fields, incognito. `InputLogic` sends no word to the emoji code unless learning is allowed in a plain text field; the
controller checks the same rule again. Glyphs the font cannot draw are filtered out of the panel and of the suggestions. The
chosen skin tone applies to a suggested emoji. Inserting a suggestion goes through the editing layer as one commit: it replaces
the composing word (typing) or follows the finished word and its space, and updates Recents.

## Cost

No permission, no network code, no service, receiver or job was added (`tools/privacy_check.py` passes).

* **Loading.** Nothing is read until the panel is first opened or a word is first typed with suggestions on. Then one worker
  thread (created on demand, gone five seconds after its last job) reads the three files and probes the glyphs. The result is
  cached per OS build in a small bit file in the app's cache directory (`Paint.hasGlyph` is only called again after an OS or
  font update). Closing the keyboard releases the data.
* **Suggestion index** (measured by `EmojiSuggestMeasureTest` on a desktop JVM, so a phone is several times slower):
  file 27,177 B; about 119 KiB of heap once loaded (2,136 words); parse about 2.5 ms; one lookup (fold the word, binary
  search, pick the emoji) about 0.2 microseconds on average over 1.96 million keystroke-sized calls; 0 bytes allocated in
  200,000 lookups (the test fails above 32 KiB). The test also fails if the file passes 64 KiB or the lookup passes 20 microseconds.
* **Drawing.** The panel and the strip allocate nothing in `onDraw` or `onTouchEvent`; text positions and the glyph grid are
  prepared when the layout changes.

## Not verified without a real phone

The real glyph probe on the phone's font (tofu boxes), TalkBack speech, haptics of the long-press popup, the feel of the
scrolling, fold and unfold on the foldable (the tests recreate the view and check that state survives), and the load time of
the first panel opening on a slow phone.
