# Emoji panel, toolbar, undo chip and emoji suggestions

What was added in 0.1.6, where the data comes from, and what it costs. Everything here is additive and switchable: with
"Show toolbar button" and "Suggest emoji" both off, the keyboard looks and behaves as before.

## What the user sees

* **Toolbar.** On the suggestion strip of a normal text field, a small toggle button opens a row of pills: Emoji and Settings
  (more arrive later; since 0.1.17 the row is chosen and ordered in Settings, Typing, "Toolbar buttons": by default Edit, Undo,
  Redo, Emoji and Settings, with Paste, One-handed and Incognito to add; "Classic toolbar" brings back exactly the pair of
  0.1.13). Edit opens the editing keys in place of the letters: arrows, Home and End, Select, Select word, Select all, Copy,
  Cut, Paste, Undo, Redo, a backspace and a key back to the letters; they follow the split halves and one-handed mode. Undo
  and Redo take back one word, one run of backspaces, one correction, pick or paste at a time (only where the keyboard
  learns and Undo can be reached, see PRIVACY.md). A user who had the toolbar on before 0.1.17 keeps Emoji and Settings. When the strip has no suggestions the same row is shown as the idle state, so the strip is never a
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
  backspace key. Content descriptions for TalkBack, mirrored for right-to-left layouts (told again when a scroll comes to
  rest, so what TalkBack finds is what is shown). The emoji grow and shrink with
  *Letter size* (Appearance), up to 80 % of their cell.
* **Names in the keyboard's language.** Settings, Typing, "Emoji names in your language" (default on): the names and search
  keywords of the layout's language, from CLDR, for every layout language (Hindi in Devanagari for the InScript layout,
  Hinglish for the Hinglish layout; English on the Latin-letters layouts of the other Indian languages, such as Bengali
  (Latin → বাংলা), which CLDR has no Latin names for); the English name and keywords stay as second keywords, so "pizza" and "पिज़्ज़ा" both find
  🍕, and words of the language rank first. An emoji the language has no name for keeps its English name (Hinglish names about a
  third of them; most languages all). Off: English only, exactly as in 0.1.13.
  How the two languages are searched (`EmojiSearch`): the keyboard's own language first. In order: a whole word of the name, the
  start of a word of the name, a whole word of the English name, a whole keyword, the start of a keyword, then the rest of
  English in the order of 0.1.13. So on a German keyboard "rot" finds "rotes Herz" and the other red things first, "Boot" and
  "Gift" are a boat and poison before English boots and gifts, "see" is the seal (Seehund), and "dog" still finds the dog by
  its English name before the hot dog. A query that is an emoji's whole name ranks it first, and equal scores go to the
  shorter name, then to the emoji whose own keywords are most nearly the query ("दिल" puts the red heart first, "चेहरा" the
  faces with the shortest names). Accents are folded only on Latin, Greek and Cyrillic letters; Devanagari vowel signs, viramas and other marks stay in
  their words ("दिल" is not "द" + "ल"), and only optional marks are folded: the nukta ("पिज्जा" finds "पिज़्ज़ा"),
  candrabindu as anusvara ("चांद" is "चाँद"), Arabic short vowels and tanwin, Hebrew points. On an English layout, or with the
  setting off, the scores and the order are exactly those of 0.1.13 (`EmojiSearchScriptsTest` compares with a copy of the
  0.1.13 search over thousands of queries).
* **Kaomoji tab.** Settings, Typing, "Kaomoji tab" (default on): a last tab, `^‿^`, with 152 kaomoji in eleven groups by feeling
  (happy, love, hello and goodbye, cheering, shy, unsure, surprised, sad, angry, sleepy, animals), drawn on key-coloured pills,
  three emoji columns wide. Tapping one types it. Kaomoji are not added to the recent emoji, are not searched, and a kaomoji with a
  character the phone's fonts lack is left out (each character, combining accents included, is checked once, on the loading
  thread; the tab shows `^_^` where the fonts lack `‿`). TalkBack reads each as "Kaomoji, Joy, 3 of 14" rather than its
  punctuation, and the group titles are headings. Off: the panel of 0.1.13.
* **Undo chip.** About 3 seconds after a gesture word-delete or an autocorrect, an "Undo" chip appears in the strip. It uses
  the existing undo path, is kept in memory only, and goes away when you type or move the cursor.
* **Emoji suggestions.** Settings, Typing, "Suggest emoji" (default on). While typing a word from a short, reviewed list (pizza,
  love, birthday...), a chat word (lol, omw, hbd) or a short phrase (happy birthday, good night, going to sleep, thank you so
  much), one or two emoji appear in the strip, between the words and the mic; tapping one keeps the word and adds the emoji
  after it (with the space a picked suggestion gets). An emoji offered for the beginning of a word ("happy birt") finishes the
  word when it is tapped ("happy birthday 🎂"). Rules in "Suggestion rules" below. "Fewer emoji suggestions" (default off)
  brings back the rarer rules of 0.1.6 exactly.
* **Emoji in your languages.** Settings, Typing, "Emoji in your languages" (under the emoji settings): the same emoji
  suggestions, phrases and topics in Spanish, French, German, Italian, Portuguese, Dutch, Hindi (the InScript and the
  Latin-to-Devanagari layouts), Hinglish, Russian, Turkish, Polish, Indonesian and Korean, as a small download per language
  (2.3 to 5.2 KB; Korean's 42 KB, as it also brings the Korean emoji names for the search). The section lists only the languages
  of the layouts that are switched on; a tap asks first, then downloads, and the row offers Delete once it is on the phone. Nothing
  else changes: the strip, the chips, the rules and "Suggest emoji" and "Fewer emoji suggestions" are those of English, and a
  language's emoji come only on its own layouts, never in password, no-suggestion, URL or email fields or in incognito. Without
  a download, a language has no emoji suggestions and Korean searches the English names: exactly Kaon 0.1.37. More in
  "Emoji in your languages" below.
* **Stickers.** Once there are stickers on the phone (the optional sticker pack, or your own pictures, Settings, Typing,
  Stickers), a Stickers tab ends the panel, with its own search; never in password or incognito fields. Without stickers, or
  with "Stickers tab" off, the panel is that of 0.1.37. See [STICKERS.md](STICKERS.md).
* **Forgetting.** "Clear recent emoji" (Settings, Typing) asks first, and forgets the recent stickers too. Privacy, "Clear learned words" ("Forget everything Kaon has
  learned") also forgets the recent emoji and the chosen skin tones, and says so. "Reset all settings" leaves the emoji memory
  alone, and its confirmation says so.

## Data: sources and licences

| Source | Used for | Licence |
|---|---|---|
| Unicode emoji data, `emoji-test.txt` (emoji 18.0) | the emoji, their order, groups, English names, skin-tone variants | Unicode License v3 (Unicode-3.0) |
| Unicode CLDR 49 annotations, `annotations/en.xml` and `annotationsDerived/en.xml` | search keywords | Unicode License v3 (Unicode-3.0) |
| Unicode CLDR 49 annotations of 54 more locales (`annotations/<locale>.xml`, `annotationsDerived/<locale>.xml`) | names and keywords in the layout languages | Unicode License v3 (Unicode-3.0) |
| `app/src/main/assets/emoji/kaomoji.txt` | the kaomoji tab | written for Kaon, CC0 |
| `tools/emoji/curated_suggest_en.txt` | hand-written emoji suggestion words | written for Kaon, CC0 |
| `tools/emoji/curated_chat_en.txt` | hand-written chat words, phrases and topics (190 entries) | written for Kaon, CC0 |
| `tools/emoji/curated_suggest_<lang>.txt`, `curated_chat_<lang>.txt`, `deny_suggest_<lang>.txt` (13 languages) | the downloaded lists of "Emoji in your languages" | written for Kaon, CC0 |
| Unicode CLDR 49 annotations, `annotations/ko.xml` and `annotationsDerived/ko.xml` | Korean names (in Korean's download) and the derived words of every language | Unicode License v3 (Unicode-3.0) |
| Kaon's dictionaries (`assets/dicts/<lang>.kdic`, from wordfreq data) | which letters offer a word (`p`, `w`) and which common words may not trigger; no word list is shipped | CC BY-SA 4.0 (see the dictionaries' NOTICE.txt) |

The Unicode files are fetched from the `unicode-org/cldr` repository at the tag `release-49` and pinned by SHA-256 in the
generator. The Unicode License v3 is a permissive licence (OSI approved, listed by the FSF as GPL-compatible), so the data may
ship in a GPL-3.0 app with its notice. The licence text is in `app/src/main/assets/emoji/NOTICE.txt` and in the credits screen. No keyword table,
emoji list or icon of any other keyboard was used.

## Generator

`python3 tools/emoji/build_emoji.py [--cache DIR] [--check]` (Python standard library only, deterministic). The generated
files are committed, so building the app needs neither Python nor network access. `--check` fails if the committed files
differ from a fresh build.

| File | Size | Content |
|---|---|---|
| `emoji.txt` | 38,160 B | 1,923 emoji by category; skin-tone variants after a tab |
| `names_en.txt` | 98,361 B | per emoji (same order): name and keywords |
| `names_<lang>.txt`, 54 files | 29,371 B (Hinglish) to 352,893 B (Telugu); 7,119,535 B together, about 1.9 MB in the APK | per emoji: name and keywords in that language, an empty line where it has none |
| `kaomoji.txt` (hand-written, not generated) | about 3 KB | `kaon-kaomoji 1`, then `=<group>` lines and one kaomoji per line |
| `suggest_en.txt` | 7,881 B | 523 suggestion words (199 curated) with one or two emoji each, the shortest allowed prefix of some, and which wait for their space |
| `chat_en.txt` | 4,078 B | 190 chat words and phrases (125 phrases, 34 topics, 1 that offers nothing) with one or two emoji each |

The files are plain text assets, compressed by the APK. Formats: `emoji.txt` starts with `kaon-emoji 1`, a line `=<category>`
starts a category, a line is the emoji and optionally a tab and its five uniform skin-tone variants. `names_<lang>.txt` and
`suggest_<lang>.txt` start with `set <count> <hash>` (the count and a hash of the emoji list, so a file for a different
`emoji.txt` is refused), then `name<TAB>kw|kw` or `word<TAB>index [index] [p<letters>] [w]` (`chat_<lang>.txt`: `words<TAB>index [index] [p<letters>] [t] [w]`, the words folded and joined by one
space, `t` for a topic, `p` the letters of a phrase's last word from which it is offered; or `words<TAB>x`, a phrase that offers
nothing). The `p` and `w` marks are worked out against the 50,000 most frequent English words of the test lexicon
(`swipe/src/test/resources/swipe/en_wordfreq_50k.tsv`, derived from wordfreq data, CC BY-SA 4.0, via the CleverKeys lexicon);
both files say so in their header, and no word list is shipped. Comment lines start with `# ` (with the space:
the keycap `#` emoji starts with a bare `#`).

Mixed-tone variants (a handshake of a light and a dark hand) are left out; only the five uniform tones are kept.

In a `names_<lang>.txt` other than English an empty line means "no name in this language" (the English one is used), and a
keyword that is the name or one of its words is left out (the name is searched anyway); both keep the files small. The
generator keeps a language only if CLDR names at least 60 % of the emoji, except Hinglish (`hi_Latn`), which CLDR defines as
inheriting English. `nb` (Norwegian Bokmål) is read from CLDR's `no`.

### Adding a language

Names: add the language to `NAME_LANGS` in the generator (the CLDR locale and the SHA-256 of its two files) and rebuild; the
panel uses `names_<lang>.txt` for the layout language (`hi_latn` for a layout id `hi_latn_...`) and falls back to English. Suggestions: add `curated_suggest_<lang>.txt` and `deny_suggest_<lang>.txt` (and, for the most frequent words of the language, a
frequency list like the English one in the generator)
and the code to `LANGS`. Suggestions are offered only for a layout whose language has its own `suggest_<lang>.txt`, because
English words must not trigger on, say, German text. The lists of the other languages are not in the APK: add the language
to `SUGGEST_LANGS` in the generator (its names locale, its dictionary and its plural endings), write its three lists, add it to
`PACKS` in `tools/emoji/emoji_packs.py`, and write a quality set (below); then publish a new `emoji-packs-N`.

## Suggestion rules

What may suggest an emoji:

* `suggest_en.txt`, 523 words: the 199 words of the hand-written list `curated_suggest_en.txt`, and the 324 words that are the
  whole name of an emoji (pizza, taco, banana, rocket...) and are not among the 2,000 most frequent English words, not people,
  symbols or flags. Nothing is derived from keywords or from parts of names, so "family", "order", "class", "check" and the like
  never suggest anything.
* `chat_en.txt`, 190 entries of `curated_chat_en.txt`: chat words the emoji names do not cover (hbd, omw, gn, ty, xoxo), short
  phrases of up to four words (happy birthday, good night, going to sleep, thank you so much, i love you, on my way, get well
  soon, merry christmas, good luck...) and topics, words or phrases whose emoji stays for the rest of the sentence (tired, nap,
  to bed, raining, coffee, gym, workout, hungry). A phrase with `-` instead of emoji offers nothing and keeps a topic word in
  it from counting: "rain check" is not about rain.

The deny list `deny_suggest_en.txt` (religion, sexual orientation, health, death and violence, drugs and drink, countries and
flags, insults, and everyday words with another meaning: 409 words) removes a word even when it is an exact emoji name or a
curated line, and the generator stops if the curated list names one; flags, religious symbols and so on stay in the panel and in
the search, they are only never offered while typing. A chat entry may hold a word of the deny list only when its line starts
with `!`, which says the whole entry was looked at: there are three, "cheers" (a thank-you as often as a toast), "merry
christmas" and "oh my god" (an exclamation, offered the surprised face). The OK hand is not used (it is rude in some places):
"ok" suggests the thumbs up. Tests: `EmojiSuggestionQualityTest` (no derived word for any of the top 2,000 words, the deny list
is listed and honoured, a list of traps) and `tools/test_build_emoji.py`.

The word being typed is folded (lower case, accents and apostrophes removed: "don't", "Don’t" and "DONT" are the same word) and
looked up by binary search over a sorted list; so are the few words before it in its sentence (the keyboard reads them once per
word, not per letter). By default, best first:

* a phrase that ends with the word: the words before it exactly, the last one exactly or, while it is typed, from the letter
  the data allows for it (`p<n>`, worked out as for single words below: never where a common word, the typed letters
  themselves included, begins like it) when every phrase that starts like it leads to the same emoji ("happy birthd"; "have a
  good week" stays a week, and "merry christ" offers nothing until "merry christm"). A phrase beats the emoji of its words:
  "happy birthday" offers the cake, not the smile of "happy". Nothing is offered for the word being typed when a letter or
  digit follows the cursor right behind it ("happy birt|day" is a piece of a longer word), and nothing is ever finished there;
* a chat word, exactly or as a plural;
* a word of `suggest_en.txt`, exactly or as a plural ("hearts" finds "heart"), or, while it is typed, a beginning that the data
  allows: at least 4 letters, and no word of the 50,000 most frequent English words begins like it except the word itself with an
  ending ("birthd" suggests the cake, "sush" the sushi; "compa" never suggests the compass). The generator writes the shortest
  allowed beginning as `p<n>`. The first word of a sentence counts too;
* a word that begins another common word about as frequent as itself ("late": later, "hi": him, "cat": catch, "read": ready;
  55 words, `w` in the file; 6 chat words) waits for its space, so typing "later" never flashes a clock;
* a topic of the sentence: an entry marked as one keeps its emoji offered while it is among the last five words before the
  cursor, and never past the end of its sentence ("so tired after work" still offers the sleepy face at "work"; five words
  later it is gone); a plain word with an emoji of its own gets it second, beside the topic's (the briefcase at "work"), and
  only that chip finishes a word typed in part ("so tired after the birthd": the cake makes it "birthday", the sleepy face
  leaves it as typed), while a chat word or phrase replaces the topic; when the topic's offer was passed by earlier in the
  sentence, the word's own emoji is offered alone;
* nothing right after a negation ("not tired", "don't love it", "not so funny"), and nothing in a phrase that offers nothing
  ("rain check", also while its last word is typed).

Frequency (by default): each word gets at most one offer (it stays while the word is typed and just after its space, also when
the space auto-corrected it: "birthdy" becomes "birthday" and keeps the cake, and when the keyboard view is rebuilt by a fold,
an unfold or a rotation, or a slide from delete is cancelled: the same word in the same sentence keeps its offer, recognised by
a fingerprint of the words, not the words themselves), and an offer the user passed by is not made
again in the same sentence for the same word with the same emoji; the next sentence or message may have it again. A word an
emoji was taken for is not offered again.

Measured by `EmojiReplayTest`: chat messages written for Kaon, replayed letter by letter through the real `InputLogic`, each in
a field of its own, the user tapping nothing (so every offer is counted once). Two sets: 457 messages the rules and the data
were tuned on, and 184 held-out messages written afterwards and never used for tuning (129 that call for an emoji, 55 that
call for none). The held-out numbers are the honest ones:

| | held-out, 0.1.6 | held-out, new | tuned-on, 0.1.6 | tuned-on, new |
|---|---|---|---|---|
| messages that call for an emoji and got a fitting one | 61% | 78% | 64% | 75% |
| offers that fit the message | 65% | 79% | 78% | 90% |
| offers that do not fit, per 100 words | 6.3 | 4.6 | 4.1 | 2.4 |
| offers in everyday messages that call for none | 6.0 per 100 words, one per 3.1 messages | 4.6, one per 3.9 | 6.0, one per 4.0 | 4.5, one per 5.4 |

On the held-out set the new rules are not better for every kind of message: missing someone (5 messages), sad (8) and funny (6)
got a fitting emoji less often than with 0.1.6 (60, 62 and 66% against 80, 75 and 83%); they were left as measured, not tuned
on.

With "Fewer emoji suggestions" the rules are those of 0.1.6, exactly: single words of `suggest_en.txt` only (no chat words,
phrases or topics); a beginning needs at least 5 letters and is never used in the first word of a sentence; after a finished
word and a space only an exact match; after a suggestion the next one comes at least two words later (never two in a row), a
suggestion after a space needs one more word of distance, every suggestion that is not taken pushes the next one one word
further away (up to six), and a taken one resets that. All counters are in memory and start again with every field.

Never offered, never learned from: password, visible-password, no-suggestions (`TYPE_TEXT_FLAG_NO_SUGGESTIONS`), URL and
email fields, incognito. `InputLogic` sends no word to the emoji code unless learning is allowed in a plain text field; the
controller checks the same rule again. Glyphs the font cannot draw are filtered out of the panel and of the suggestions. The
chosen skin tone applies to a suggested emoji. Inserting a suggestion goes through the editing layer as one commit: the typed
word stays and is finished exactly as if you had pressed space (learned the same way, never corrected), then the emoji follows with
the spacing a picked suggestion gets, and Recents is updated; an emoji offered for the beginning of a word first finishes it as
that word, in the case it was typed in ("Birthd" becomes "Birthday"), and counted in the typing stats as a picked suggestion,
not as an auto-correction. The emoji itself is never learned as a word. The sentence words read for phrases are kept in memory
only while there is a word at the cursor: they are wiped when there is none, when the field ends and when a new one starts.

## Emoji in your languages

The suggestion lists of English are in the APK; those of 13 more languages are a download each, from the release
`emoji-packs-1` (catalog `app/src/main/assets/emojipacks.tsv`, written by `tools/emoji/emoji_packs.py`, which CI checks;
published with `tools/emoji/publish_emoji_packs.sh` through the Publish downloads workflow, "emoji"). The files stay in
`app/src/main/assets/emoji/`, where the generator writes them, and `app/build.gradle.kts` leaves every file the catalog names
out of the APK. The offline edition imports them from picked files, as it does the other downloads.

| Pack | Layouts | Words (curated) | Chat words and phrases (phrases, topics) | Download | On the phone |
|---|---|---|---|---|---|
| es | es_qwerty | 395 (124) | 149 (101, 31) | 4,584 B | 9,116 B |
| fr | fr_azerty | 361 (110) | 140 (87, 27) | 4,352 B | 8,404 B |
| de | de_qwertz | 395 (99) | 154 (91, 28) | 4,912 B | 9,443 B |
| it | it_qwerty | 391 (107) | 148 (88, 26) | 4,542 B | 8,898 B |
| pt | pt_qwerty | 363 (102) | 149 (82, 28) | 4,320 B | 8,416 B |
| nl | nl_qwerty | 393 (90) | 140 (75, 27) | 4,682 B | 8,850 B |
| hi | hi_inscript, hi_translit_qwerty | 312 (70) | 118 (89, 23) | 4,834 B | 12,622 B |
| hi-latn (Hinglish) | hi_latn_qwerty | 85 (78) | 149 (103, 27) | 2,315 B | 4,834 B |
| ru | ru_jcuken | 370 (94) | 135 (72, 28) | 5,237 B | 11,688 B |
| tr | tr_q | 334 (82) | 127 (67, 23) | 4,109 B | 7,613 B |
| pl | pl_qwerty | 375 (98) | 137 (70, 30) | 4,444 B | 8,326 B |
| id | id_qwerty | 300 (77) | 146 (74, 21) | 3,870 B | 7,499 B |
| ko | ko_dubeolsik | 214 (62) | 162 (60, 27) | 41,939 B (with `names_ko.txt`) | 119,012 B |

All 13 together are 94,140 B to download (224,721 B on the phone). The words of a language are its hand-written list and, as for English, the one-word
CLDR names in that language of the emoji English derives a word for, less the 2,000 most frequent words of the language's own
dictionary and its deny list (each about as long as English's: religion, health, death, drugs, insults, words with another
meaning such as German "Taube" or Portuguese "cobra"; and a word whose letters without accents are another common word:
"schon" is not "schön", Spanish and Portuguese "bebe" (drinks) not "bebé", Turkish "su" not "şu"). Which beginnings offer a word (`p`) and which words wait for their space
(`w`) are worked out against that language's dictionary, with its own plural endings. Japanese and Chinese have none: their
readings are typed in Latin letters and committed as kanji or hanzi, so neither the names nor a word list can be matched while
typing; their emoji search stays English.

How the keyboard reads them. A downloaded `suggest_<lang>.txt` starts with lines a 0.1.37 parser skips as malformed:
`@fold wide` (fold words the way the generator did for every script: lower case; accents removed on Latin letters only, ß as
ss, dotless and dotted i as i, ł as l, ё as е, candrabindu as anusvara, the nukta, ZWJ, ZWNJ and apostrophes dropped; other
scripts' vowel signs kept: `TextFold.foldWide`, the same as `fold_wide` in the generator, which both tests check), `@not` (the
language's negations, up to 16: Spanish "no nunca jamás sin ni tampoco", Hindi "नहीं ना न मत बिना") and `@plural` (its
endings, up to 4 letters: German "s", Dutch "s en", French "s x"). Without them the English rules apply; English's file has
none, so English is unchanged. The lists of a language are used only on its layouts (`EmojiRepository.suggestLanguageOf`: the
Hinglish layout reads `hi_latn`, Hindi's Latin-to-Devanagari layout Hindi's lists, as its words are Devanagari once typed), so
a German word never brings up an emoji on a Spanish keyboard. Korean's download also brings `names_ko.txt`; with it (and
"Emoji names in your language" on) the emoji search on the Korean layout composes the jamo typed into syllables, as the field
does, and backspace takes back one jamo. Everything else is the English path: the same strip and chips, the same rules,
"Suggest emoji" off turns it all off, "Fewer emoji suggestions" applies the rules of 0.1.6, and nothing is offered or learned in
password, no-suggestion, URL or email fields or in incognito.

Without the download nothing is read and nothing changes: the language has no emoji suggestions and Korean searches in English,
exactly Kaon 0.1.37 (`EmojiLanguagesTest`, "without the download"). Downloading or deleting one takes effect at the next field
(the keyboard compares the packs' version when a field starts and drops its emoji data once).

Quality (`EmojiLanguagesTest`, the sets in `app/src/test/resources/emoji/quality_<lang>.txt`, written for Kaon: everyday phrases
that call for an emoji, typed letter by letter, the emoji expected after the last word's space; and everyday sentences,
look-alikes, homonyms and negations that must offer nothing at any keystroke):

| | es | fr | de | it | pt | nl | hi | Hinglish | ru | tr | pl | id | ko | all |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| phrases that offer their emoji | 14/14 | 13/13 | 13/13 | 13/13 | 12/12 | 12/12 | 11/11 | 12/12 | 12/12 | 12/12 | 13/13 | 13/13 | 11/11 | 161/161 |
| sentences that must offer nothing, and offered something | 0/12 | 0/10 | 0/11 | 0/8 | 0/9 | 0/7 | 0/6 | 0/7 | 0/8 | 0/8 | 0/7 | 0/6 | 0/6 | 0/105 |

The sets are small and were written by the same hand as the lists, after them; on the first run 155 of 158 phrases hit and 5 of
100 sentences offered something (German "schon" read as "schön", Indonesian "makan", and three goodbyes, "ci vediamo", "do
zobaczenia" and "sampai jumpa", which do call for 👋 and moved to the phrases). The words behind the first two were taken out,
and every word of the lists whose letters without accents are also another word of its dictionary was reviewed by hand (which
took out "bebe", Turkish "su" and "is" too); the numbers above are after that, so they are tuned-on numbers, not held-out ones.

Within the 2,000 most frequent words of each language's dictionary, only hand-picked ones can offer an emoji
(`tools/test_build_emoji.py`): German 55, Spanish 55, French 61, Italian 53, Portuguese 56, Dutch 61, Hindi 44, Hinglish 38, Russian 30, Turkish 54, Polish
32, Indonesian 59, Korean 0 (English: 137).

Cost (desktop JVM, as above; a phone is several times slower): one keystroke (fold the word and the words before it, the lookups, the topic) takes 0.2 to 0.5
microseconds in every language, measured over their quality sets with the test's own bookkeeping (English, by
`EmojiSuggestMeasureTest`, 0.6 in the same run); the wide fold and the lookups allocate nothing (a few KB in 400,000 lookups of
words in five scripts, the test's own noise; it fails above 32 KiB): an accented Latin letter is mapped through a table built
once on first use. The two lists of a language take 14 to 33 KiB of heap (Korean's names, like any language's, about 1.2 to 1.6
MiB more while the keyboard is shown, as above), read on the same worker thread as English's and freed with it. Nothing runs in
the background: a list is read only when a field on that language's layout starts, and the keyboard looks for a new or deleted
download only when a field starts.

Limits:

* A negation is seen only before the word: Hindi "नहीं" after the word, Turkish "değil" after it and its negative suffixes
  ("sevmiyorum"), and Korean "않아" after the verb come too late, so "थका नहीं हूं" still offers the sleepy face at "थका".
* Hindi's Latin-to-Devanagari layout offers a word's emoji once it is converted (after its space), not while it is typed in
  Latin letters.
* The lists were written for Kaon from everyday chat and not reviewed by native speakers of every region (Brazil and Portugal,
  Spain and Latin America share one list each); regional words may be missing.
* Japanese, Chinese and Kaon's other languages have no lists yet; their emoji search is unchanged.

## Cost

No permission, no network code, no service, receiver or job was added (`tools/privacy_check.py` passes).

* **Loading.** Nothing is read until the panel is first opened, the toolbar is opened or a word is first typed with suggestions on.
  Then one worker thread (created on demand, gone five seconds after its last job) reads the four files and probes the glyphs; the
  search index is built on the same thread when the search is opened. The glyph answer is cached per OS build in a small bit file in
  the app's cache directory (`Paint.hasGlyph` is only called again after an OS or font update). A read that fails is not repeated in
  a loop: the panel says "Emoji could not be loaded", and a new field, another language or opening the panel again tries once more.
  After a language switch the data of the other language is never used. The data is freed 45 seconds after the keyboard hides (one
  timer, no polling; showing the keyboard again in that time keeps it) and when the system asks for memory; an open panel reads it
  again when the keyboard comes back.
* **Memory** (measured on a desktop JVM, so only the order of magnitude counts): the word index is about 30 KiB of heap and the chat index about 11 KiB; the whole
  `EmojiData` (1,923 emoji with names and keywords, the search index and the word index) is about 2.0 MiB, of which about 1.0 MiB is
  the list with names alone. It exists only while the keyboard is shown (and for the grace period). With names in another
  language, the English names and keywords are kept beside them for the search. Measured (heap after loading the data and
  building the search, desktop JVM under Robolectric): English 2.1 MiB; German with the setting off 1.9 MiB, on 3.1 MiB;
  Hinglish 2.3 MiB (it names about a third of the emoji); Hindi 3.4 MiB; Russian 3.4 MiB; Arabic 3.5 MiB. So about 1.2 to 1.6 MiB
  more while the keyboard is shown; with "Emoji names in your language" off, or on an English layout, nothing changes. The
  kaomoji file is 2.6 KB.
* **Suggestion index** (measured by `EmojiSuggestMeasureTest` on a desktop JVM, so a phone is several times slower): the word
  file `suggest_en.txt` is 7,881 B (523 words; 7,463 B in 0.1.6, down from 27,177 B and 2,136 words), parsed in about 1 ms into
  about 30 KiB of heap; the chat file `chat_en.txt` is 4,078 B (190 words and phrases), parsed in about 0.3 ms into about 11 KiB.
  One keystroke with the default rules (fold the word and the words before it in its sentence, binary search in both indexes
  for phrases, chat words, words and beginnings, the topic, pick the emoji) takes about 0.85 microseconds on average over 1.74
  million keystroke-sized calls; 0 bytes allocated in 200,000 lookups (the test fails above 32 KiB). The test fails if the word
  file passes 64 KiB, the chat file 16 KiB, or a keystroke 20 microseconds.
* **Reach of the suggestions** (`EmojiSuggestionQualityTest`): 137 of the 2,000 most frequent English words and 299 of the 6,000 (5.0%)
  can show an emoji, all of them hand-picked; before the review it was 365 and 953 (15.9%). No typing state of any other word of the
  top 6,000 shows an emoji (before, 995 of them did at some prefix).
* **Drawing.** The panel and the strip allocate nothing in `onDraw` or `onTouchEvent`, and no icon is tinted while drawing; text
  positions, tap areas and the glyph grid are prepared when the layout changes.

## Not verified without a real phone

The real glyph probe on the phone's font (tofu boxes, also for the kaomoji's characters), how the names of each language read
to a native speaker, TalkBack speech, haptics of the long-press popup, the feel of the
scrolling, fold and unfold on the foldable (the tests recreate the view and check that state survives), and the load time of
the first panel opening on a slow phone.
