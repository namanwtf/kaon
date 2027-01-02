# Changelog

## 0.1.40

Better swipe on the Indian-script keyboards and for French, Italian and Catalan, more slips caught when typing in a hurry,
and simpler download screens for voice typing and languages. The app grows by about 35 KB and no new download is needed.
Nothing has been taken out: every new behaviour that is on by default has a switch that brings back 0.1.39 exactly, and
files you already downloaded keep working. As before, nothing here has been tried on a real phone yet; it is checked by
unit tests and by the emulators in CI.

### Added

- **Swipe through every key on the Indian-script keyboards.** Settings › Gestures › "Swipe through every key (Indian
  scripts)", on. On the InScript keyboards every word is drawn through the keys it is typed with, vowel signs and
  shifted letters included. First-choice accuracy on held-out text, 0.1.39 → now: Hindi 24 → 83 %, Bengali 22 → 79 %,
  Marathi 19 → 75 %, Gujarati 17 → 73 %, Punjabi 20 → 84 %, Telugu 25 → 69 %, Kannada 22 → 67 %, Malayalam 9 → 57 %,
  Tamil 7 → 51 %. The keyboards in Latin letters are measured for the first time (Hindi 89 %, Malayalam 50 %). It uses
  1 to 5 MB of memory while an InScript keyboard is in use (0.3 to 1.3 MB before), with no extra time per swipe. Tamil and
  Malayalam stay the weakest; all strokes are simulated. Off: the InScript swipe of 0.1.39.
- **Elided words in one swipe** for French, Italian and Catalan. Settings › Gestures › "Elided words in one swipe", on:
  *l'homme*, *c'est*, *qu'il*, *dell'arte* or *l'any* in one stroke. First-choice accuracy on held-out sentences: French
  79.2 → 84.8 %, Italian 84.9 → 86.1 %, Catalan 81.7 → 84.6 %; other languages are unchanged. A few words are now read as
  an elided pair (French "quelle" as "qu'elle", 4 of the held-out French words and 2 Catalan ones), and frequent words
  swiped on their own are slightly lower (French 88.6 → 87.9 %, Italian 91.6 → 91.4 %). Off: swipe as in 0.1.39.
- **More slips caught when typing in a hurry.** Settings › Typing › Catch slips › "More slips caught when typing in a
  hurry", on. It corrects only a word that is no word in any of your languages and that you did not teach Kaon, when the
  taps lean clearly towards the right keys, and capitalised German nouns inside a sentence. Words left wrong when typing
  fast, 0.1.39 → now: English 6.9 → 6.0 %, German 20.3 → 15.6 %, French 11.9 → 10.7 %, Hinglish 10.5 → 9.6 %; on the
  emulator 11.6 → 10.7 % (HeliBoard 5.8 %). Careful typing is unchanged, and so are the words it keeps as typed. Rarely,
  a word of a language you type without its dictionary turned on is changed (Hinglish "hain" to "gain"). Off:
  auto-correct as in 0.1.39. See `docs/AUTOCORRECT.md`, "Hurried typing".

### Changed

- **Voice typing has one download.** Settings › Voice typing starts with one card, *Voice typing for your languages*: what
  is on the phone and one recommended download with its size (the voice pack where your language has one, the speech
  model for the others, shared files counted once). The speech model, each voice pack, the more accurate voice and "Use
  voice packs" are under *More voice options*. The mic's setup screen offers the same single download. *Detect the
  language* works as in 0.1.39. No setting changed. See `docs/VOICE.md`.
- **Languages has one line per language.** Settings › Languages shows each language in use with one action for
  everything it can download (its language pack, its next-word model and its emoji), "Get everything for Hindi, 3.2 MB",
  and **Choose** for each part with its size, Download or Delete. Nothing is downloaded before you tap. See
  `docs/MULTILANGUAGE.md`, "Downloads per language".

### Fixed

- **The keyboard's language and Android's stay in step after a quick switch to another keyboard and back.** Android could
  reset its subtype for Kaon without hiding Kaon's window, so the keyboard picker showed the wrong language until the next
  time the keyboard was hidden. Kaon now also looks once when an app's editor binds to it again.

## 0.1.39

A lighter app and better voice typing. The keyboard is about 9.7 MB smaller than 0.1.38 on most phones, with the same
swipe results. Voice typing can now use a voice pack per language (31–39 MB download), more accurate than the speech model
for every language Kaon measured and much lighter on the battery. Kaon's own screens come in 9 more languages, and Writing
help is easier to find. Nothing has been taken out: every new behaviour that is on by default has a switch that brings back
0.1.38 exactly, and files you already downloaded keep working. As before, nothing here has been tried on a real phone yet;
it is checked by unit tests and by the emulators in CI.

### Added

- **Voice packs.** Settings › Voice typing › Voice packs: a pack for your language (TinyASR, Apache-2.0), in the new
  `speech-packs-1` release. A pack works on its own, so a Hindi user downloads one pack and not the 57 MB speech model
  as well. Measured word errors, English 7.9 % (speech model 13.7 %), Hindi 11.9 % (speech model over 100 %), Hinglish in
  Latin letters 3.9 % (46 % before), with about a tenth of the processor time. Languages without a pack (Catalan, Welsh,
  Basque, Filipino, Galician, Swahili) and *Detect the language* keep using the speech model. Setup offers the pack with
  its size, or the pack and the speech model side by side when only some of your languages have one. Turn off "Use voice
  packs" for 0.1.38's voice typing. See `docs/VOICE.md`.
- **Kaon in 9 more languages** (24 in all): Urdu, Polish, Dutch, Persian, Ukrainian, Thai, Malay, Hebrew and Swedish, in
  the new `ui-translations-2` release. Urdu, Persian and Hebrew read right to left. Machine-drafted, awaiting
  native-speaker review.
- **Writing help button before the download.** The Writing help button is on the toolbar from the start; before the
  download it opens a short panel that explains Writing help and offers the 105.6 MB download. Turn off "Show it before the
  download" (Settings › Writing help) for 0.1.38's toolbar.

### Changed

- **The app is about 9.7 MB smaller** (7.6 to 11.3 MB per kind of phone): it carries its own build of ONNX Runtime with only
  what the swipe model needs, published as `onnxruntime-1` and pinned by its checksum. Swipe gives exactly the same
  results as before, checked against 19 reference outputs on the computer and on the emulators.
- **Writing help with Hinglish and Hindi.** A suggestion that gives your text back unchanged no longer counts, and when
  the model cannot help with Hinglish it says so plainly instead of "No suggestion this time". A Formal or Friendlier
  suggestion that keeps an insult is held back.

### Fixed

- **The keyboard's language and Android's stay in step.** A language picked in Android's own keyboard picker is always
  taken, and the keyboard no longer comes up in the previous language after a quick switch.

## 0.1.38

A smaller app with more in it. The keyboard is about 4.7 MB smaller than 0.1.37 on every phone, and it adds stickers,
Kaon's own screens in 15 languages, translation for 48 languages, better next words for 20 languages, emoji in your
language, a lighter Writing help, sharper swipe and more for Chinese and Japanese. Everything new that needs data is a
download you tap for. Nothing has been taken out: every new behaviour that is on by default has a switch that brings back
0.1.37 exactly, and files you already downloaded keep working after the update (a newer version is offered, never fetched
on its own). As before, nothing here has been tried on a real phone yet; it is checked by unit tests and by the emulators
in CI.

### Added

- **Stickers.** A Stickers tab at the end of the emoji panel: 596 Fluent Emoji 3D stickers (MIT) as a 3 MB download in
  the new `stickers-1` release, and your own pictures added through the system photo picker (no permission; copied
  without their photo details, at most 512 px). Sent only to apps that accept them; elsewhere a note offers Share. Never
  in password or incognito fields. Turn off "Stickers tab" (Settings › Typing) for 0.1.37's panel. See `docs/STICKERS.md`.
- **Kaon in your language.** Kaon's own settings and menus in Hindi, Bengali, Spanish, Brazilian Portuguese, French,
  German, Italian, Russian, Turkish, Indonesian, Vietnamese, Korean, Simplified Chinese, Japanese and Arabic, each a
  41–55 KB download in the new `ui-translations-1` release. Choose under Settings › Languages › App language; Home offers
  your phone's language once, with Not now. Machine-drafted, awaiting native-speaker review. See `docs/TRANSLATIONS.md`.
- **Translation for 37 more languages**, 48 in all, among them Japanese, Korean, Chinese (Simplified and Traditional),
  Turkish, Dutch, Polish, Indonesian, Vietnamese, Ukrainian, Thai, Urdu, Marathi, Gujarati and Filipino, in the new
  `translate-models-2` release.
- **Emoji in your language.** Phrase and topic emoji for Spanish, French, German, Italian, Portuguese, Dutch, Hindi,
  Hinglish, Russian, Turkish, Polish, Indonesian and Korean (2–42 KB each, in the new `emoji-packs-1` release), and emoji
  search in Korean.
- **Better next words for 14 more languages** (20 in all): Dutch, Polish, Russian, Turkish, Ukrainian, Czech, Hungarian,
  Catalan, Danish, Swedish, Finnish, Lithuanian, Hebrew and Hinglish, and new English, German, French and Portuguese
  models, in the new `prediction-packs-2` release.
- **Japanese 12 keys** (flick input), **Traditional Chinese** in pinyin, **pinyin initials** (zg → 中国) and syllable
  breaks (xi'an → 西安), and Japanese and Chinese **learn the conversions you pick**, in the new `language-packs-4` release.
  Switches under Settings › Languages › Japanese and Chinese.
- **Swipe: "Sharper word choice"** re-checks the top words against the shape of your stroke (no download), and **"Learn
  where you swipe"** corrects for swiping a little off the keys (kept encrypted on the phone). Both are in Gestures and
  swipe; off is 0.1.37's swipe.
- **Writing help: Try again, Show what changed, and the button first when text is selected**, each with its own switch.

### Changed

- **The app is about 4.7 MB smaller:** the built-in word lists are stored compressed (read once in the background as
  before) and the voice engine is packed tighter. Every translation of the app's texts is kept.
- **Writing help is a 111 MB download instead of 242 MB.** New downloads get a smaller model (SmolLM2 135M, Apache-2.0)
  for Proofread; the larger model with all five kinds stays available as "Larger model", and a phone that has it keeps
  it. Suggestions that drop a detail, translate your text or talk like an assistant are no longer shown; turn off "Check
  suggestions before showing them" for 0.1.37's Writing help.
- **Translation through English and switching direction are fast:** a new engine (`translate-engine-2`, about 8 MB) keeps
  both models open, so switching back takes milliseconds. A phone with 0.1.37's engine keeps translating with it and is
  offered the update in Settings › Translation.
- **Setting texts no longer name versions:** "Off, as before."

### Fixed

- **Translating between two languages other than English, or switching direction, no longer fails.**
- Japanese and Chinese sentences no longer run together in translations, and a reading still being typed is converted
  before it is translated.
- Filipino now matches its translation model.
- A tab tap in the emoji panel no longer does nothing on rare occasions.

## 0.1.37

Korean, Japanese and Chinese; writing help that works without the internet; words in the field while you speak; swipe
that reads the sentence; and a second edition of Kaon with no internet permission at all. Everything new that needs data
is a download you tap for, so the app itself grows by under 0.1 MB. Nothing has been taken out: every new behaviour that
is on by default has a switch that brings back 0.1.36 exactly. As before, nothing here has been tried on a real phone yet;
it is checked by unit tests and by the emulators in CI.

### Added

- **Korean, Japanese and Chinese (experimental).** Korean on the standard 2-set layout, with syllables built as you type
  and backspace taking back one key. Japanese in romaji, turned into kana as you type, with kanji choices on a row that
  scrolls (私は学生です). Chinese (Simplified) in pinyin, with characters and words on the same row (nihao → 你好). Each is
  off until you add it in Settings › Languages; their dictionaries are downloads (Korean 0.16 MB, Japanese 4.6 MB, Chinese
  3 MB) in the new `language-packs-3` release. Not yet reviewed by native speakers. See `docs/CJK.md`.
- **Writing help, on the phone.** Once downloaded, a Writing help button at the end of the toolbar offers Proofread,
  Clearer, Friendlier, Formal and Shorter. You always see the suggestion first; only Replace changes your text, and Undo
  takes it back. It uses a small open model (IBM Granite 4.0 350M, Apache-2.0) that runs in its own process, loads only
  when you tap, stops when you cancel and is unloaded a minute after use. Nothing is sent anywhere. It is refused in
  password, email, address and incognito fields. A 242 MB download in the new `writing-help-1` release. See
  `docs/WRITING_HELP.md`.
- **More accurate voice.** An optional, larger speech model (Whisper small, 181 MB, in the new `voice-models-2` release),
  used only when the phone has the memory free at that moment; otherwise the current model is used. The current model
  stays the default.
- **Kaon Offline.** Each release now also has `kaon-offline-<version>-<abi>.apk`: the same keyboard without the internet
  permission. It never checks for updates or downloads anything; instead you pick the files yourself (it names each
  file and the release it is in) and each one is checked against the same SHA-256 fingerprints. Same package and signing
  key, so either edition installs over the other and keeps your settings and learned words.

### Changed

- **Words appear in the field while you speak**, underlined, and the tidied text replaces them when you stop. Previews run
  only while you speak, never in silence, and cost 2–4 % more work than 0.1.36's previews on the bar; the final text is
  the same. Turn off "Show words as I speak" (Settings › Voice typing) to have them on the bar as in 0.1.36.
- **Swipe reads the two words before.** With the Better suggestions download, swipe picks the word that fits the
  sentence: 1 to 3 points more first-choice hits in English, German, French, Spanish, Italian and Portuguese, the most on
  4–7 letter words and doubled letters. Turn off "Read the words before with Better suggestions" (Gestures and swipe) for
  0.1.36's swipe. Without the download nothing changes.
- **Typing in several languages at once keeps your accents.** With three languages on (say English, Spanish and French),
  a typed "qué", "sí" or "tú" is no longer corrected to the French "que", "si", "tu"; the plain spelling is still on the
  bar. The setting now shows only when two languages of the same alphabet are on.
- **The build is reproducible:** CI builds the app twice from clean and checks the files are identical, and the store
  texts, screenshots and per-version notes for F-Droid are in `fastlane/`.

### Fixed

- The comparison page (`docs/COMPARISON.md`) had leftover merge marks and still said Kaon had no layout editor and no
  clipboard history.

## 0.1.36

A new app icon, the Kaon mark from the README: a white key on a dark disc. Nothing else changes, and everything that
worked in 0.1.35 still works the same way.

### Changed

- **New icons for Kaon and Kaon Voice.** Kaon's key carries the K, Kaon Voice's a microphone, so the two apps look like a
  pair. Both fit every launcher shape (circle, squircle, rounded square, teardrop), and on Android 13 and later they come
  in one colour when you turn on themed icons. The store icon and the README's logo match. An emulator test draws the
  installed icon and checks its dark disc, its key, its K and its themed version. The icons are built by
  `tools/icon/make_icon.py`.

## 0.1.35

Two fixes to how the keyboard looks, and a new README. Nothing about typing changes, and nothing has been taken out:
everything that worked in 0.1.34 still works the same way. As before, nothing here has been tried on a real phone yet;
it is checked by unit tests and by the emulators in CI.

### Fixed

- **The keyboard stays clear of the navigation bar after dark mode changes.** With the keyboard open, switching dark mode
  on or off (or the phone doing it at sunset) made the system build the keyboard again, and on Android 15 and later the
  new keyboard lost its space above the navigation bar: the bottom row sat under the bar's buttons. The keyboard now asks
  for that space every time it is put on screen, docked or floating. An emulator test on Android 16 switches dark mode
  with the keyboard open and checks it stays where it was and keeps typing.
- **The small number in a key's corner stays inside the key.** With "Show numbers on the top row" on and a word on the
  key, the number moved up to make room for the word and could poke out of the rounded corner, most of all while the
  key was pressed. It now moves in just enough to stay inside, for every corner style and key size. Keys that already
  fitted look exactly as in 0.1.34.

### Changed

- **A new README**, with a new mark and fresh pictures of the real keyboard (cropped emulator screenshots). Every
  detailed section of the old one is still there, folded. The pictures are built by `tools/readme/make.sh`.

## 0.1.34

Your own keyboard layouts, a private clipboard history, better corrections for German and French, smarter swipe pairs,
more next-word suggestions, Telex for Vietnamese and fewer slips fixed wrongly when you type fast. Everything that worked
in 0.1.33 still works. Each new behaviour has a switch, and turning it off brings back 0.1.33 exactly. The two new
features that keep something on the phone (the clipboard history and the swipe recorder) are off until you turn them on.
As before, nothing here has been tried on a real phone yet; it is checked by unit tests, by the emulators in CI, and by
typing tests on a computer.

### New

- **Your own layouts** (Settings › Languages and layouts › Your own layouts). Copy any language layout and change its
  keys: what a key types, with shift and on a long press, its width and place, extra keys and gaps, a number row, and
  the layout's name. A live preview shows the real keyboard as you edit. Suggestions, swipe and the spell checker work
  on your layout as on the one you copied. Share a layout as text or save it to a file, and import one you are given.
  An imported file is checked strictly and never runs anything. With no layout of your own, the keyboard is exactly
  that of 0.1.33.
- **Clipboard history** (Settings › Privacy › Keep a clipboard history, off by default). When it is on, text you copy is
  kept, encrypted on the phone, and a Clipboard button on the toolbar lets you paste it again or pin it. Unpinned clips
  are forgotten after an hour (or the time you pick). Nothing is kept from password fields, incognito fields, apps that
  mark a copy as private, or text that looks like a password, a code or a card number. It is never shown over the lock
  screen, never learned from and never put in a settings file. Turning it off deletes the history.
- **Record my swipes** (Settings › Gestures, off by default). Keeps the swipes you make, on the phone only, so you can
  share them to help improve swipe typing. Never in password or incognito fields. Share and Delete are under the switch.
- **Better suggestions** (Settings › Typing, optional download for each language). A next-word model (0.4 to 4.4 MB) for English, German,
  French, Spanish, Italian or Portuguese that suggests the next word from the two words before it. Nothing changes until you download one.
- **Telex typing for Vietnamese** (Settings › Languages, off by default). Type "aa" for â, "dd" for đ, and s, f, r, x, j
  for the tones, as Telex keyboards do. Kaon puts the letters back if what you typed was an English word.
- **Latin-letter layouts for Malayalam and Punjabi**: type in Latin letters and get Malayalam or Gurmukhi script.

### Changed

- **German and French pairs by the sentence** (Settings › Typing, on). Kaon now picks das or dass, den or denn, a or à,
  et or est, la or là and similar pairs by the words around them, as it already did for English its and it's. The spell
  checker does the same for German and French text. Off: German and French typing is exactly that of 0.1.33.
- **The next word can fix a swiped pair** (Settings › Typing, on). If Kaon changed a swiped word to a contraction and the
  word you swipe next rules it out ("think I'll of me"), it changes it back ("think ill of me"). One backspace puts the
  contraction back.
- **Next-word suggestions in downloaded languages** (Settings › Typing, on). The language packs now include next-word
  tables, so the languages added after 0.1.30 suggest the next word too. A pack you already have offers the new table
  in Settings › Languages.
- **Catch slips when typing quickly** (Settings › Typing, on; works with "Use where you tap"). When you type fast and
  hit a key next to the one you meant, Kaon corrects a few more slips. In English, French, Spanish, Italian and
  Portuguese it also splits two words joined by a missed space. Two-letter words are never touched by it, so Hinglish
  "ke" stays "ke". In our typing tests, in more than 30 languages and language mixes including Hinglish, it never changed a
  correctly typed word more often than with the switch off. Off: correction is exactly that of 0.1.33.

### Fixed

- A dictionary that was still loading could replace the one in use after a quick switch between layouts.
- Several rarely failing tests in CI are steadier, and failures now leave a clear record.

### Downloads

- The language packs move to a new release, `language-packs-2`, which adds the next-word tables. Until it is published,
  packs still download from `language-packs-1`; only the new tables say they are not available yet.
- The "Better suggestions" models come from a new release, `prediction-packs-1`. Until it is published, Settings says
  they are not available yet.

## 0.1.33

A stop button while you dictate, the screen kept on while you speak, and a smaller app: the app is back to the size of
0.1.30. Everything that worked in 0.1.32 still works. Each new behaviour has a switch that brings back 0.1.32 exactly. As
before, nothing here has been tried on a real phone yet; it is checked by unit tests, by the emulators in CI, and by
typing tests on a computer.

### New

- **While dictating** (Settings › Voice typing, each on by default, each with a switch):
  - **A stop button.** The mic on the bar and the mic key turn into a stop button while Kaon listens, with a ring that
    moves with your voice. Tap it to stop.
  - **The screen stays on** while you speak, for at most 3 minutes per dictation. It uses a window setting, never a wake
    lock, and ends as soon as you stop or the keyboard closes.
  - **Keep what I said if dictation is interrupted.** If the screen goes off, the keyboard hides or the app changes the
    field, what was heard is kept for 5 minutes. It is written in by itself only into the very same field, untouched.
    Otherwise the bar offers "Insert what you said" in the same app. Never in password, incognito or no-suggestions
    fields, and never over the lock screen. Words heard in such a private field are never offered again.
- **What's downloaded** (Settings › Updates): every file Kaon has downloaded, its size and what it is for, with a Delete
  button. Before anything downloads, Kaon says exactly what it will fetch and how big it is. Nothing downloads without a
  tap.

### Changed

- **The app is smaller again**, about the size of 0.1.30 (41.3 MB for most phones instead of 57.8 MB). Two things moved
  out of the app into downloads you choose in Settings:
  - **The word lists of the 21 languages added in 0.1.32**, from 0.1 to 0.7 MB each. A language you added in 0.1.31 or
    0.1.32 stays on. Until its download is on the phone, it types without suggestions or its script, and the bar says so
    once, with a Download button. The languages of 0.1.30 are still inside the app and work exactly as before.
  - **The translation engine** (7.6 MB), fetched together with your first translation language. Every download is
    checked against a fingerprint built into the app before it is used, and the engine is checked again every time it
    loads.
- These downloads come from Kaon's own GitHub releases. Until they are published, Settings says "not available yet" and
  the keyboard works without them.

## 0.1.32

Twenty-one more languages. Everything that worked in 0.1.31 still works: every language you already use behaves exactly as
before, and the new ones stay off until you add them in Settings › Languages. None of the new layouts has been checked
by a native speaker yet, so each is marked experimental. As before, nothing here has been tried on a real phone yet; it
is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### New

- **Indian languages.**
  - Bengali, Marathi, Tamil, Telugu, Gujarati, Kannada, Malayalam and Punjabi, each in its own script on an InScript
    layout like Hindi's. A long press of the virama gives the joiners (ZWNJ, ZWJ) some words need.
  - Urdu, on a right-to-left phonetic layout with Urdu digits and punctuation. The vowel marks are on a long press of ء.
- **Type in Latin letters, write the script** for Bengali, Marathi, Tamil, Telugu, Gujarati and Kannada, as with Hindi.
  On held-out sentences, space writes the right word 62 to 75 % of the time, depending on the language. This is newer
  and less polished than Hindi.
- **More languages:** Vietnamese, Croatian, Bosnian, Serbian (Latin and Cyrillic), Azerbaijani, Uzbek, Swahili, Basque,
  Galician, Welsh, Georgian and Armenian.
  - Swiping finds the right word first 89 to 96 % of the time in most of them.
  - Vietnamese tones can't be told apart by a swipe (about 36 %). Accented letters are on long press.
  - In Georgian and Armenian, words with a letter that is only on shift or long press have to be tapped.
- **The spell checker** knows the new languages once you add them. For a language you haven't added it answers exactly
  as in 0.1.31.
- None of the new languages has next-word suggestions yet.
- The app is about 10 MB bigger: word lists and the tables for Latin letters. A table is loaded only while its layout is
  in use.

### Changed

- Settings › Languages: the group *Hindi (Latin → देवनागरी)* is now *Latin letters → Indian scripts*. Its two switches
  ("Space writes the word in the script", "Swipes write the script") work for every such layout, as before for Hindi.

## 0.1.31

Kaon now picks between words like "were" and "we're" by the sentence, fixes a few common grammar slips, and can translate
offline. Everything that worked in 0.1.30 still works, and nothing you type is sent anywhere. As before, nothing here has
been tried on a real phone yet; it is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### New

- **Pairs by the sentence (English).** The word before picks between were/we're, well/we'll, ill/I'll, hell/he'll,
  shell/she'll, id/I'd, lose/loose, then/than and affect/effect.
  - A swipe goes in as the word the sentence asks for, with the other word next on the bar. A word with an apostrophe
    is never turned into the plain word. If you swap it back on the bar, Kaon doesn't do it again.
  - A typed word is never replaced: the word the sentence asks for is offered in the middle of the bar.
  - It never acts across a comma, at the start of a sentence, or in a sentence that looks Hinglish.
  - In tests, swipes of these words come out right first 71 % of the time (0.1.30: 58 %), with no correct sentence
    changed.
- **Light grammar fixes (English).** "alot" becomes "a lot" on space (backspace takes it back), and "have" is offered
  after "should/could/would of".
- **The spell checker marks grammar** on Android 12 and later: "a apple", a small word typed twice, a small "i",
  "should of", and mixed-up your/you're, their/there/they're and the pairs above. It uses only the dictionaries inside
  the app, never what Kaon learned from you.
- **Offline translation.** A Translate button on the toolbar translates the text you wrote, or a selection, on the
  phone. Nothing is sent anywhere.
  - Pick two languages on the bar. Tap Translate, or turn on "As I type". Replace puts the translation in, and Undo
    takes it back. Nothing translated is learned.
  - Each language is a download you choose in Settings › Translation: Hindi is 29 MB (42 MB on the phone), the others
    are about 47 to 50 MB. Downloads are checked against fingerprints built into the app before they are used.
  - Language downloads are not available yet. Settings › Translation says so, and Kaon doesn't try again by itself.
    The Translate button appears only once a language is downloaded.
  - It is never offered in password, email, web address, phone, address or name fields, in incognito, or before the
    first unlock. It runs in its own process, only while you use it.
  - It needs Android 9 or later and a 64-bit phone. On phones with less than 3 GB of memory "As I type" is not offered.
  - The engine is Mozilla's translation engine (MPL-2.0). Its notices are in Settings › About › Open-source licences.
  - The app is about 8 MB bigger on 64-bit phones because of the engine.

### New settings

- Typing › "Fix it's/its-like pairs by the sentence" (on). Off: typed and swiped words, the bar and the spell checker
  work as in 0.1.30.
- Typing › "Light grammar fixes" (on). Off: "alot" stays, no "have" is offered, and the spell checker marks no grammar,
  as in 0.1.30.
- Translation › "Translate button" (on). It shows nothing until a language is downloaded. Off: the toolbar of 0.1.30.

## 0.1.30

Kaon can now be Android's spell checker. Everything that worked in 0.1.29 still works, the keyboard itself is unchanged,
and nothing is sent anywhere. As before, nothing here has been tried on a real phone yet; it is checked by unit tests, by
the emulators in CI, and by typing tests on a computer.

### New

- **Kaon as the phone's spell checker.** Apps that underline misspelt words (messages, mail, notes and others) can use
  Kaon's dictionaries and typo model. Choose it in Android's settings: System › Languages & input › Spell checker (the
  exact place differs between phones). Nothing changes until you do.
  - It knows the languages you switched on in Kaon, 33 in all, Hinglish included. It skips links, email addresses,
    numbers, @names, #tags, words in capitals and mixed case like "iPhone".
  - Suggestions come only from the dictionaries inside the app. Words Kaon learned from you, your own words and your
    corrections are never shown to other apps.
  - What apps send it to check is never learned, stored or logged. In password fields and with incognito on it answers
    nothing, as long as Kaon is your keyboard.
  - It loads its dictionaries only when first asked, shares the keyboard's where it can, and lets them go after a minute
    without use. On the emulator: about 20 ms for the first answer, 5 to 8 ms after that.

### New settings

- Privacy › "Spell checker: accept my learned words" (off). Off: words you taught Kaon are underlined in other apps like
  any unknown word, and the spell checker doesn't look at them. On: they are not underlined, but are still never
  suggested; apps using the spell checker could then tell whether a word is one you taught Kaon.

### Fixed

- Two of the automatic checks could fail by chance on a slow test machine (a swipe test, and the emulator's lock screen
  sometimes showing no keyboard until its password box is tapped). The keyboard itself is unchanged.

## 0.1.29

"its" and "it's" are picked by the sentence. Everything that worked in 0.1.28 still works, the change has a switch, and
nothing is sent anywhere. As before, nothing here has been tried on a real phone yet; it is checked by unit tests, by the
emulators in CI, and by typing tests on a computer.

### Changed

- **"its" or "it's" by the sentence (English).** Up to 0.1.28 a swiped "its" almost always went in as "it's", also in
  "for its" or "with its". Now, right after a word that is followed by a noun (such as "of", "for", "with", "from", or a
  verb like "has", "reached" or "opened"), a swiped "its" stays "its", with "it's" next on the bar.
  - A typed "its" is no longer pushed aside by "it's" on the bar there, and a typing slip there becomes "its" rather
    than "it's". What the space bar puts in is unchanged, and a typed apostrophe is always kept.
  - It does nothing at the start of a sentence, after a comma or other mark, after chat words ("no", "ok", "yeah",
    "lol"...), after words like "and", "but", "when", "what", or after words that often end a phrase in chat ("on",
    "in", "up", "over"...): "come on it's fine" and "No it's not" stay as they are. Where you yourself clearly write
    "it's" after a word, it is left to you. Text you already typed is never changed.
  - On people's real swipes (an English test set of 16 719): 18 swipes fixed, none broken; three-letter words 94.8 to
    95.3 % right. The typing tests are unchanged. Not slower.
- The swipe tests now compare against recorded results of 0.1.27 and 0.1.28, so that a later change can't quietly alter
  swiping with its switch off.

### New settings

- Typing › "Pick its or it's by the sentence" (on). Off: exactly as in 0.1.28.

## 0.1.28

Long swiped words are read right a little more often. Everything that worked in 0.1.27 still works, the change has a
switch, and nothing is sent anywhere. As before, nothing here has been tried on a real phone yet; it is checked by unit
tests, by the emulators in CI, and by typing tests on a computer.

### Changed

- **Long swipes.** When the best match for a swipe has seven or more keys, the shape of your stroke now counts more
  against how common each word is, so a long word you drew is less often swapped for a more common one. On people's real
  swipes (an English test set of 16 719): words of 8 or more letters 86.4 to 87.2 % right, 5 to 7 letters 85.9 to
  86.2 %, all words 89.4 to 89.6 %; words of 1 to 4 letters unchanged. Not slower.
  - Hinglish is unchanged on the typing tests, also when weighted by how often each word is used. Those tests use
    drawn-by-computer strokes; there is no set of real Hinglish swipes to check against.
  - A few other layouts lose up to 0.4 point on common words in the same computer-drawn tests (Finnish, Italian,
    Portuguese) and gain on sentences; such tests understate this kind of change.

### New settings

- Gestures and swipe › "Better long words" (on), under "Better short words". Off: swipes are matched exactly as in
  0.1.27.

## 0.1.27

Kaon now works on the lock screen right after a restart, and short swiped words are read right a little more often.
Everything that worked in 0.1.26 still works, each change has a switch, and nothing is sent anywhere. As before, nothing
here has been tried on a real phone yet; it is checked by unit tests, by the emulators in CI, and by typing tests on a
computer.

### New

- **Kaon on the lock screen before the first unlock after a restart.** Up to 0.1.26 Android put another keyboard there,
  because everything Kaon reads is locked until you unlock once. Now Kaon types your password there with your own
  layouts, theme, key height, letter size, number row, one-handed and split settings, vibration, key sound and long-press
  delay.
  - Only those look-and-feel settings are kept in a small file the phone can read before the unlock. Learned words,
    personal details, own words and shortcuts, copied text, recent emoji and stats never go there. The file is left out of
    backups and phone-to-phone transfers.
  - Before the unlock nothing you type is learned or counted, suggestions come only from the dictionaries inside the app,
    and swipe, voice, the toolbar, settings, clipboard and autofill chips are off. Nothing is written anywhere.
  - After the unlock the keyboard becomes the full Kaon in place, without a restart, and the field you are in carries on.
  - Checked on an emulator with a password and a restart: Kaon is on the lock screen, the typed password unlocks the
    phone, nothing crashes, and nothing locked is touched.

### Changed

- **Short swipes** ("is", "us", "on", "of") are matched more loosely by their shape, as fingers overshoot short words. On
  people's real swipes (an English test set of 16 719): two-letter words 88.9 to 89.3 % right, all words 89.3 to 89.4 %;
  3-letter and longer words unchanged. Not slower.

### New settings

- Privacy › "Work before first unlock after a restart" (on). Off: nothing but this switch is kept in the readable file.
  Before the first unlock Kaon still starts, reads only the switch and hands over to another keyboard you have turned on
  (its own plain keyboard may show for a moment first), and it is your keyboard again after the unlock, as before.
  One difference from 0.1.26 can't be avoided: if Kaon is your only keyboard, it stays on the lock screen with plain
  defaults so you can still unlock, where 0.1.26 had Android bring its own keyboard.
- Gestures and swipe › "Better short words" (on), under "Sharper swipe matching". Off: swipes are matched exactly as in
  0.1.26.

### Known limits

- Lock screens of other phone makers (Samsung, newer Pixels), a voice or handwriting keyboard as the other keyboard, and
  whether vibration and key sound apply on the lock screen still need a real phone.
- With the switch off, the hand-over happens once per run of Kaon: if Android ends Kaon before the unlock and you pick it
  again, it hands over once more.
- Only English has real swipes to measure with; other languages' short words were checked on computer-drawn swipes, where
  they are within half a point.

## 0.1.26

Swiped words get their apostrophes back, and the keyboard can float over the app. Everything that worked in 0.1.25 still
works, each change has a switch, and nothing is sent anywhere. As before, nothing here has been tried on a real phone yet;
it is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### Fixed

- **A swiped "im", "dont" or "thats" goes in as "I'm", "don't" or "that's"**, the same words that are fixed when typed in
  0.1.25. The word as you swiped it is next on the bar, so one tap keeps it.
  - A swiped "its", "were" or "well" stays as swiped, with "it's", "we're" or "we'll" next on the bar.
  - Where a typed word is not fixed, a swiped one is not either: glued to the text before it ("x/im"), after code-like text
    with Careful on, or continuing a word.
  - If you pick the plain word on the bar and keep it, it is not changed that way again; picking it and then swapping back
    or deleting it remembers nothing.
  - Your own corrections and chat shorthand still apply to a fixed word as they do when typing; every other swiped word comes
    back exactly as before.
  - The first swipe while a dictionary is still loading is not fixed.

### New

- **Floating keyboard** (off): the keyboard leaves the bottom edge and becomes a smaller panel over the app, which keeps the
  whole screen; a tap beside the panel reaches the app.
  - Drag the bar on top to move it; drag its corner to change the width and the key height. It never goes under the status
    bar, the navigation bar or a camera cutout.
  - Position and size are kept for portrait and landscape separately, and survive a rotation, a fold or a smaller window.
  - The dock button, the toolbar's Float button (add it under "Toolbar buttons"; it is not added for you) or the switch puts
    the docked keyboard back exactly as it was.
  - While floating, split, one-handed and the big-screen widths are set aside, untouched, and come back when docked. The
    toolbar's One-handed button is dimmed then.
  - Typing, swipe, gestures, the suggestion bar, emoji, clipboard, editing and voice work as docked. TalkBack describes the
    dock button, the grip and the corner, and says where the keyboard moved.
- **Suggestion bar buttons** that used to run off the screen on a narrow keyboard now shrink to fit; rows that fit look as
  before.

### New settings

- Typing › "Also for swiped words" (on), under "Fix missing apostrophes". Off: swiped words as in 0.1.25.
- Appearance › Size › "Floating keyboard" (off). Off: the docked keyboard of 0.1.25. While on, "Reset position and size"
  forgets where you left it. Not in the settings file (it belongs to a screen).

### Known limits

- How the floating keyboard feels and where it is best placed still needs a real phone, as does the feel of the swipe fixes.

## 0.1.25

Missing apostrophes are put back, autofill suggestions come to the bar, and the small digits on the top row are gone.
Everything that worked in 0.1.24 still works, each change has a switch, and nothing is sent anywhere. As before, nothing here
has been tried on a real phone yet; it is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### Fixed

- **"dont", "cant", "im" become "don't", "can't", "I'm" on space**, also on the Hinglish layout and in an English and Hinglish
  mix. The Hinglish word list comes from chat text, where these are written without the apostrophe, so they used to stay.
  - Always: dont, cant, wont, didnt, doesnt, isnt, arent, wasnt, werent, havent, hasnt, hadnt, couldnt, wouldnt, shouldnt,
    im, ive, youre, youve, youll, theyre, theyve, thats, whats, wouldve, shouldve, couldve. "the wont" stays.
  - "lets" becomes "let's" at the start of a sentence or after words like ok, so, come on, hey or chalo; "it lets you" stays.
  - its, were, well, ill, id, hell, shell and wed are real words too: the apostrophe form is offered first on the bar, never
    put in by itself.
  - Hinglish words (kya, hai, nahi, u, pls) and other languages (French "dont", German "im") are left as before.
  - Backspace right after brings your word back, and it is not changed that way again. Swiped words are not changed.
  - In a test of typing that leaves out most apostrophes, the share put back on the Hinglish layout went from 17 % to 53 %.

### Changed

- **The small digits in the corners of the top row (1 to 0) are no longer drawn.** A swipe down on the key or a long press
  still types them; the number row and the number pages are unchanged.
- **Autofill suggestions from your autofill service (saved names, emails, addresses, logins) can show on the suggestion
  bar** (Android 11 and later):
  - at once in login and personal-details fields: username, password, email, phone, name, address, codes;
  - in messages and search boxes only once you start typing, and only while what you typed matches; never over a word being
    corrected. On Android 11 these keep the service's own list under the field;
  - Kaon only places them: the service draws them and fills the field; Kaon never sees or keeps what they show.
- **Swipe down** is explained on the Gestures page: flick down quickly, about two thirds of a key; a slow slide types the
  letter.

### New settings

- Typing › "Fix missing apostrophes (dont → don't)" (on). Off: corrections as in 0.1.24.
- Typing › "Show numbers on the top row" (off). On: the digits are drawn as in 0.1.24.
- Typing › "Autofill on the bar" (on). Off: the service shows its own list under the field, as before, a moment later
  (Android now asks the keyboard first; while the keyboard is busy, that list waits for its answer).

### Known limits

- In a message, Android matches saved entries against the whole text, so autofill suggestions show mainly while typing at
  the very start.
- Whether your autofill service offers suggestions in message fields, and how they look, still needs a real phone.
- How it feels on your phone still needs your phone.

## 0.1.24

A new layout to type Hindi in Latin letters and get Devanagari. Everything that worked in 0.1.23 still works, nothing
changes unless you add the new layout, and nothing is sent anywhere. As before, nothing here has been tried on a real phone
yet; it is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### Added

- **Hindi (Latin → देवनागरी).** Add it under Languages like any other layout. You type on the usual QWERTY keys, and a
  space writes the Hindi word in Devanagari: "kya haal hai" becomes क्या हाल है, "namaste" becomes नमस्ते.
  - The word as you typed it is always first on the suggestion bar, so English words and names stay easy to type.
  - Backspace right after the space brings your Latin word back, and a space then keeps it. Tapping the Latin word keeps it
    too, and Kaon remembers that choice for next time.
  - Next-word suggestions, swipe typing and voice typing on this layout write Devanagari. The danda (।) is first on the
    full-stop long press.
  - It works offline from a table of about 46 000 Latin spellings built from openly licensed data (credited in Settings ›
    Credits). Offensive words are left out of the table and never offered; one typed out in full is still written.
  - It learns the Hindi words you use with the usual rules: nothing from password, private or incognito fields, a word you
    take back is not learned, and removed words stay removed. A Latin word is never learned into Hindi.
  - It makes the app about 0.5 MB larger and uses about 1 MB of memory only while the layout is in use.
- **Two settings** under Languages, shown once the layout is added: "Space writes the Devanagari word" and "Swipes write
  Devanagari" (both on). Off, a space or a swipe keeps the Latin word.

### Measured

- On everyday chat sentences it had not seen, the right Devanagari word comes first 96 % of the time.

### Known limits

- Rare words, names and English loanwords come from spelling rules and can be misspelt ("kaon" gives कओन); tap or backspace
  to keep the Latin word.
- Typos in the Latin spelling are not corrected, and this layout suggests Hindi only, not English.
- The shortest words (है, में) keep their usual order even if you often pick another spelling.
- No native speaker has checked the table yet.
- How it feels on your phone still needs your phone.

## 0.1.23

Swipe typing matches a little more sharply, most of all in Hinglish, Finnish, Arabic and Hebrew. Everything that worked in
0.1.22 still works, and one new setting, on by default, brings back 0.1.22's swipe matching exactly. Nothing is sent
anywhere. As before, nothing here has been tried on a real phone yet; it is checked by unit tests, by the emulators in CI,
and by typing tests on a computer.

### Changed

- **A doubled letter no longer wins a swipe on length alone.** A swipe draws "son" and "soon" the same way, but the longer
  spelling used to score higher for the letter the finger never draws. Now a doubled letter counts once, so the more common
  word wins: "kam" and "kuch" in Hinglish, "son" in English.
- **The sentence so far can settle a close call between two swiped words** a little more often.
- **New setting:** Settings › Gestures and swipe, "Sharper swipe matching" (on). Turn it off to get 0.1.22's swipe matching
  exactly. It is dimmed while swipe typing is off.

### Measured (docs/BENCHMARK.md)

- Real swipes by people (FUTO test split, English, 16 719 swipes): right first 89.1 % → 89.3 % with the sentence, 88.8 % →
  88.9 % without; under 3 ms per swipe, as before.
- Made-up swipes, 10 000 words: Hinglish 72.6 % → 74.6 %, English 89.1 % → 89.4 %. Words the tuning never saw: Hinglish
  86.1 % → 89.8 %.
- 2 000 most common words per language: Finnish 82.1 % → 86.1 %, Arabic 66.7 % → 69.1 %, Hebrew 81.4 % → 83.1 %; every
  other language up or within 0.1.

### Known limits

- English is about even. Words weighted by how often they are used come out 0.2 points lower (96.1 % → 95.9 %), and on
  people's real swipes, words with a doubled letter are right first 81.8 % of the time against 83.1 % before.
- A word you have typed yourself, such as "wk", can now beat "week" more easily on the same swipe.
- The two parts share the one setting; they cannot be turned off separately.
- How it feels on your phone still needs your phone.

## 0.1.22

Words you type right after the keyboard opens or after switching layout are now learned. Everything that worked in 0.1.21
still works, no setting changed its default, and nothing is sent anywhere. As before, nothing here has been tried on a real
phone yet; it is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### Fixed

- **The first words after the keyboard opens, or after you switch layout, are learned.** For a moment after that, the
  layout's dictionary is still loading, and the words typed in that moment were dropped without being learned. Now they wait,
  in memory only, until the dictionary is ready, and are then learned in the order you typed them, with the same rules as
  any other word:
  - nothing is kept from a password, private or incognito field, or with learning off;
  - a typo you fix by hand while it waits is never learned;
  - a word you remove while it waits is not learned, and neither is a word pair starting from it;
  - with several languages typed at once, each word goes to the language it belongs to;
  - at most 64 words wait; they are dropped when the keyboard hides (after learning what can be), when you clear what Kaon
    has learned, and when Android frees memory.
  - A swiped word never waits: one swiped in that moment is not learned, as before.

### Known limits

- If you clear everything Kaon has learned in Settings at the very moment a waiting word is being learned, that one word can
  stay, as a word typed at that moment always could.
- How it feels on your phone still needs your phone.

## 0.1.21

Next-word suggestions for every language, not just English and Hinglish. Everything that worked in 0.1.20 still works, and
the new default has a setting that brings back the 0.1.20 suggestions. Nothing is sent anywhere: the word pairs ship inside
the app. As before, nothing here has been tried on a real phone yet; it is checked by unit tests, by the emulators in CI,
and by typing tests on a computer.

### Changed (new default)

- **Every language now suggests the next word.** Until now only English and Hinglish knew which words tend to follow which;
  the other 29 languages (German, French, Spanish, Italian, Portuguese, Dutch, Swedish, Danish, Norwegian, Finnish, Polish,
  Czech, Russian, Ukrainian, Greek, Turkish, Hebrew, Arabic, Hindi, Catalan, Bulgarian, Hungarian, Romanian, Indonesian,
  Slovak, Slovenian, Lithuanian, Latvian, Icelandic) guessed the next word only from how common a word is. Now each has its
  own table of word pairs, used for the bar between words, for ranking what you are typing, and for the flick-up words.
  Hinglish's table is rebuilt too.
  - How often the next word is among the 3 on the bar, measured on held-out sentences: German 5 % to 14 %, French 7 % to 15 %,
    Spanish 13 % to 25 %, Italian 7 % to 19 %, Hindi 8 % to 22 %, Romanian 7 % to 26 %, Hinglish 17 % to 23 %; every
    language gains (Hebrew least, 5 % to 8 %). Keystrokes saved go up by 1 to 7 points. Auto-correct is unchanged.
  - The tables are filtered so the bar never suggests a slur, a sexual word, or a harm word after an ordinary word, and no
    word about religion, ethnicity or nationality is put forward on its own; every pair a person could see was reviewed.
    English filler words ("the", "of") no longer turn up after words of other languages.
  - With several languages typed at once, each language of the mix uses its own table.
  - The app is about 2.7 MB larger.
  - Setting: Settings, Typing, **Next-word suggestions from the new language data**. Off gives the 0.1.20 suggestions; for
    Hinglish it gives the older table, minus 7 pairs that were removed for being offensive.

Details: [docs/BENCHMARK.md](docs/BENCHMARK.md) ("Next-word data per language").

### Known limits

- The tables are built from formal written text, so they know chat phrases less well than
  English's; your own typing still teaches Kaon your phrases on the device.
- How it feels on your phone still needs your phone.

## 0.1.20

Fixes only: a held key that typed nothing, and words you removed that could come back. Everything that worked in 0.1.19 still
works, no setting changed its default, and nothing new is learned or sent anywhere. As before, nothing here has been tried
on a real phone yet; it is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### Fixed

- **A held key now types when you let go, even if the app refreshes the field under your finger.** Some apps hand their text
  field a new connection while it stays on screen; a key held across that moment (a long hold on the comma, for example)
  typed nothing. Now a plain key, its long-press popup, or a held backspace carries on, but only if it is the same field
  with the same text and cursor; if another field takes over, or the keyboard closes, the press is dropped as before. A
  backspace slide or a swipe under way at that moment is ended safely instead (the slide puts your text back; the swipe
  types nothing), and Shift and Caps Lock reset as usual unless a key is really held down.
- **A word you remove stays removed in every language of the mix**, including a language whose learned words had not been
  read yet (for example before the phone's first unlock). The removal is kept until that language's file can be opened, and
  then the word is dropped from it; your other words and corrections in that language stay.
- **A word, correction or slip you remove is no longer brought back when Android frees memory**, if its language's file
  could not be opened at that moment. This also holds with "Type in several languages at once" switched off.
- With autofill suggestions switched on (they are still off in this build), the saved entries no longer pop back up in the
  middle of a word in a message.

### Known limits

- In an app with two empty fields that look exactly the same (same kind, same hint, same options), a key held while the app
  itself moves the focus from one to the other can land in the second one. It stays within the same app and the same kind
  of field, never a password field.
- How it feels on your phone still needs your phone.

## 0.1.19

Type in several languages at once without switching the keyboard, and two more Undo safety checks. Everything that worked in
0.1.18 still works, and the new default has a setting that brings back the 0.1.18 behaviour. As before, nothing here has been
tried on a real phone yet; it is checked by unit tests, by the emulators in CI, and by typing tests on a computer.

### Changed (new default)

- **Type in several languages at once.** If you have two or more languages of the same alphabet switched on (for example
  English and Hinglish, or English and Spanish), Kaon now suggests and corrects the words of all of them, whichever layout is
  on screen: "kal meeting hai at 5" on the English layout no longer turns "hai" into "hi". Up to three languages; the space
  bar shows which ones are mixed ("English · Hinglish").
  - When two languages offer words that are close, both go on the bar and neither is applied for you.
  - Your own shorthand stays: "toh" and "theek" are not corrected into English, and "mjhe" is only expanded when you pick it.
  - **German joins only once you type it**: about ten German words typed on the German layout. Until then English typing is
    exactly as before, because many German words are one key away from English ones ("habe" for "have").
  - Measured on English typos one key from a word of the other language: with Hinglish, Spanish, French or Italian also on,
    1.0 to 1.6 % of English fixes are left as typed (they are real words of the other language). With one language switched
    on nothing changes.
  - Suggestions take about 0.6 ms per key instead of 0.3 ms with two languages mixed. No extra background work, no network.
  - Forget removes a word from every language of the mix it was learned into; nothing is learned in incognito or password
    fields.
  - Setting: Settings, Languages and layouts, **Type in several languages at once**. Off is exactly 0.1.18.

### Fixed

- Undo is now stricter when an undo of several steps cannot be finished: what it already put back is taken away only if it
  is exactly as Undo left it and the text after it is unchanged, so no character of yours is lost and nothing is put in
  twice, even in fields with a length limit or that refuse a deletion. If it stops halfway, nothing stays selected.

Details: [docs/MULTILANGUAGE.md](docs/MULTILANGUAGE.md), [docs/BENCHMARK.md](docs/BENCHMARK.md).

### Known limits

- With several languages mixed, a typo that is also a real word of another language of the mix stays as you typed it; the
  bar offers the fix.
- How it feels on your phone still needs your phone.

## 0.1.18

Text shortcuts and your own words, and a fix for Undo. Everything that worked in 0.1.17 still works, and each new feature
has a setting that brings back the 0.1.17 behaviour. As before, nothing here has been tried on a real phone yet; it is checked
by unit tests and by the emulators in CI.

### Fixed

- **Undo never replaces the wrong text.** In 0.1.17, in an app that marks part of its own text as being typed, Undo could
  replace that marked text instead of what it was undoing. Undo now ends that marking first. It also never leaves an undo
  half done: if a later step cannot be checked, the steps already taken are put back, and they are put back only if they are
  exactly as Undo left them, so a field that shortens or reformats text never loses your own characters.
- Undo no longer goes grey after you select a word right where you stopped typing.

### New

- **Your words and shortcuts** (Settings, Typing). Add words of your own, which are never corrected away, and text shortcuts
  such as "omw" for "On my way!", for one language or for all of them.
  - Typing a shortcut offers its text in the middle of the bar. **Offer your shortcuts** is on; off, no shortcut is offered.
  - **Expand shortcuts with space** (off by default): space puts the text in, and backspace straight after brings the
    shortcut back. Never in password, email or web address fields.
  - Kept encrypted on the phone, included in **Export learned words**, never used in password fields, and they work in
    incognito fields without anything being learned.
  - Turkish and Azeri shortcuts follow their own capital letters (I and ı, İ and i).
- **Autofill chips on the bar** are built but switched off in this version: Android's own autofill list under a field works
  exactly as before. They may come in a later version.

Details: [docs/AUTOCORRECT.md](docs/AUTOCORRECT.md), [docs/PRIVACY.md](docs/PRIVACY.md), [docs/SETTINGS.md](docs/SETTINGS.md).

### Known limits

- How it feels on your phone still needs your phone.

## 0.1.17

Editing tools: undo and redo, keys for moving the cursor and selecting text, selecting with the space-bar trackpad, and a
toolbar whose buttons you choose. Everything that worked in 0.1.16 still works: the toolbar stays off by default, a toolbar you
already had keeps its two buttons, and each new default has a setting that brings back the 0.1.16 behaviour. As before, nothing
here has been tried on a real phone yet; it is checked by unit tests and by the emulators in CI.

### New

- **Undo and redo** on the toolbar: a word, a run of backspaces, a correction, a suggestion you picked or a paste at a time.
  - Kept in memory only for the field you are typing in, and dropped when you leave it. Never kept in password fields, in
    incognito, or in fields that ask for no suggestions; there Undo and Redo stay greyed out.
  - Before undoing or redoing, Kaon checks that the text around it is still what it was, so it never takes back the wrong text.
    Where it cannot be sure (an app that completes your word as you type, text the app changed meanwhile) it does nothing.
- **Editing keys**: the toolbar's Edit button shows arrows, Home and End, select, select word, select all, and the app's own
  copy, cut and paste in place of the letters. Kaon still never reads or changes the clipboard itself.
- **Choose the toolbar's buttons**: Settings, Typing, **Toolbar buttons**. Pick and order Edit, Undo, Redo, Paste, one-handed
  mode, incognito, Emoji and Settings. A new toolbar gets Edit, Undo, Redo, Emoji and Settings.
  - If you had the toolbar on (or ever switched it on), you keep Emoji and Settings, exactly as before.
  - **Classic toolbar** shows exactly the toolbar of 0.1.16, whatever is chosen.
- **Select text with the trackpad**: while dragging the space bar, put a second finger down (or hold shift as you start the
  drag) and the drag selects instead of moving the cursor.
  - Setting: Settings, Gestures, trackpad card, **Select text with the trackpad** (on). Off: a second finger types its key,
    as in 0.1.16.

### Settings file

- The settings file now saves the toolbar's buttons (file version 2). A file saved by 0.1.14 to 0.1.16 restores as before,
  with the toolbar you had. An older Kaon reading a new file restores everything it knows and says what it skipped.

Details: [docs/SETTINGS.md](docs/SETTINGS.md), [docs/GESTURES.md](docs/GESTURES.md), [docs/PRIVACY.md](docs/PRIVACY.md).

### Known limits

- Typing over a selection the app made (a word the app selected, a browser's address completion) cannot be undone back to
  the selected text, because Kaon never read it; one Undo removes the new word.
- How it feels on your phone still needs your phone.

## 0.1.16

Swipe typing picks the right word more often when a swipe could be either of two words, shows the word as you draw it, and
types in capitals with caps lock on. Everything that worked in 0.1.15 still works, and each new default has a setting that
brings back the 0.1.15 behaviour. As before, nothing here has been tried on a real phone yet; it is checked by unit tests, by
the emulators in CI, and by swipes generated on a computer.

### Changed (new defaults)

- **Swipe picks words by the sentence.** When a swipe fits two words about as well ("were" / "we're", "its" / "it's",
  "to" / "too"), the word before it decides, using the same word pairs the suggestion bar uses, your own included. The bonus
  is small and capped, so it only settles near-ties and never turns your own habits around.
  - Measured on synthetic swipes of held-out sentences: English 93.1 to 93.2 % right first time (91.2 to 91.4 % for sloppy
    swipes); Hinglish 86.6 to 87.8 % (82.9 to 85.3 % sloppy). It costs about 0.05 ms per swipe.
  - Not used in incognito, in fields that ask for no learning, or in fields without suggestions.
  - Setting: Settings, Gestures, swipe typing, **Pick swiped words by the sentence**. Off is exactly 0.1.15.
- **The word floats above your finger while you swipe.** It uses the colours of the key previews. The swipe so far is
  checked at most every 90 ms and nothing runs between swipes; at the lift it delays the word on 2 to 3 % of swipes, by
  about 2 ms at most.
  - The lighter keyboard (Battery Saver) does not show it.
  - Setting: Settings, Gestures, swipe typing, **Show the word as you swipe**. Off is exactly 0.1.15.

### Fixed

- With caps lock on, a swiped word is typed in capitals ("HELLO"); before, only its first letter was.
- Replacing a swiped word from the suggestion bar now takes back exactly what that swipe taught Kaon, so a wrong swipe is
  not learned.

Details: [docs/GESTURES.md](docs/GESTURES.md) and [docs/BENCHMARK.md](docs/BENCHMARK.md).

### Known limits

- The numbers above come from swipes generated on a computer. A bench for swipes drawn by people is in the repository, but
  its data could not be downloaded on the build machine, so how much this helps on real swipes is not measured yet.
- How it feels on your phone still needs your phone.

## 0.1.15

Voice typing on the Hinglish keyboard writes Hindi in Latin letters, the way Hinglish is typed in chat, and keeps English
words in English. Everything that worked in 0.1.14 still works, and the new default has a setting that brings back the 0.1.14
behaviour. As before, nothing here has been tried on a real phone yet; it is checked by unit tests, by the emulators in CI,
and by recordings run through the speech model on a computer.

### Changed (new default)

- **Hinglish voice typing in Latin letters.** On the Hinglish keyboard, saying "shaam ko hum sab milkar..." now types
  "Sham ko ham sab milkar..." instead of Urdu or Devanagari letters. English words you say stay in English. Any Devanagari
  left is spelled the way Kaon's Hinglish dictionary spells it.
  - Measured on 11 real Hindi recordings: 10 came out in Latin letters as Hinglish; one was turned into an English
    translation. With 0.1.14's request, 9 of the 11 came out in Urdu letters.
  - If the speech model only repeats back its own instructions (it can do this on noise), Kaon types nothing and says it did
    not hear anything.
  - Setting: Settings, Voice typing, **Write Hindi voice typing in**: Latin letters (the new default) or Devanagari, which
    is exactly 0.1.14. Only the Hinglish keyboard is affected; every other keyboard and the Hindi (Devanagari) keyboard are
    unchanged.

Details: [docs/VOICE.md](docs/VOICE.md), "Hinglish in Latin letters".

### The Kaon Voice add-on

- The add-on now tells the keyboard that it understands the new request. If you keep an older add-on, the keyboard asks it
  exactly what 0.1.14 asked, and any Devanagari in what it writes is spelled in Latin letters; Urdu letters stay as they
  are. Choosing Devanagari in the setting above gives the old output back. Update the add-on to 0.1.15 for the full change.

### Known limits

- The speech model recognises Hindi only moderately well, and its own spelling of Hindi words is kept as it writes them.
- Now and then a Hindi sentence comes out as an English translation (1 of the 11 recordings).
- How it sounds and feels on your phone, and how long it takes there, still needs your phone.

## 0.1.14

Kaon is more comfortable to use: bigger letters if you want them, a lighter keyboard for Battery Saver, emoji search in your
own language, kaomoji, a settings file, and an optional language per app. Everything that worked in 0.1.13 still works. Each
new default has a setting that brings back the 0.1.13 behaviour, and a setting you chose yourself is kept. As before, nothing
here has been tried on a real phone yet; it is checked by unit tests and by the emulators in CI.

### Added

- **Letter size.** Settings, Appearance, Size, **Letter size**: 80 % to 140 %. The keys keep their size; the letters, the
  digit hints, the flick words and the key bubbles grow with it, and a letter never spills out of its key. 100 % (the
  default) is exactly the letters of 0.1.13.
- **Emoji search in your language.** The emoji search knows the emoji's names in each keyboard language (from the Unicode
  CLDR), as well as in English: "Herz" on the German keyboard and "दिल" on the Hindi one find the heart. Your keyboard's own
  language ranks first. Setting: Typing, Emoji, **Emoji names in your language** (on). Off: English names only, as in
  0.1.13. On an English keyboard the search is exactly as before.
- **Kaomoji.** A kaomoji tab in the emoji panel, ( ^‿^ ) and friends, in groups. Setting: Typing, Emoji, **Kaomoji tab**
  (on). Off: no tab, as in 0.1.13. TalkBack reads each one as "Kaomoji" with its group.
- **A settings file.** Settings, Privacy, **Save settings to a file** and **Restore settings from a file**, through the
  system's file picker, so Kaon needs no storage permission. The file holds only the settings you changed; never anything
  Kaon learned, your recent emoji, your typing totals or a background photo. A restore asks first, checks everything it
  reads, and never loosens a privacy switch (Never learn, the Learn switches, Show recently copied text) that the file
  leaves out.
- **Remember the language for each app** (off). When on, Kaon opens in the language you last used in each app. It keeps
  only app names and languages, on the phone, never in password or no-learning fields; turning it off forgets them.

### Changed (new default)

- **A lighter keyboard while Battery Saver is on.** No key sound, no vibration, no key bubbles, no animations, while the
  phone's Battery Saver is on. Your own sound, vibration and bubble settings are not changed. Setting: Appearance, Feedback,
  **Lighter keyboard**: Off (exactly 0.1.13), While Battery Saver is on (the new default), or Always.

Details: [docs/SETTINGS.md](docs/SETTINGS.md), [docs/EMOJI.md](docs/EMOJI.md), [docs/PRIVACY.md](docs/PRIVACY.md).

### The Kaon Voice add-on

- Nothing changed in the add-on. It is released again as 0.1.14 so that its version matches the keyboard's.

### Known limits

- The emoji names in other languages add about 1 MB to the app, and about 1.2 to 1.6 MB of memory while the emoji panel is
  open on a keyboard that is not English.
- How the bigger letters and the lighter keyboard feel still needs your phone.

## 0.1.13

The split keyboard's empty middle is narrower, and you can choose how wide it is. Everything that worked in 0.1.12 still
works, and the new default has a setting that brings back the 0.1.12 look. As before, nothing here has been tried on a
real phone yet; it is checked by unit tests and by the emulators in CI.

### Changed (new default)

- **A narrower gap in the split keyboard, with bigger keys.** Each half is now about 41 % of the width, as on Gboard, so
  the empty middle takes about a sixth of an unfolded inner screen instead of nearly a third.

  Setting: Settings, Appearance, Split keyboard, **Space between the halves**: Narrow, Medium (the new default) or Wide.
  - Medium: each half about 41 % of the width, at most 300 dp.
  - Narrow: each half about 44 %, at most 340 dp, so the gap is about an eighth of an unfolded inner screen.
  - Wide: exactly the split keyboard of 0.1.11 and 0.1.12.

  On every size a tap just past a half's last key still types that key, the middle of the gap stays empty, swipe typing
  works across the gap, and what Kaon has learned about your taps carries over between the sizes. A whole keyboard, a
  phone and the cover screen are not affected.

Details: [docs/BIG_SCREENS.md](docs/BIG_SCREENS.md).

### The Kaon Voice add-on

- Nothing changed in the add-on. It is released again as 0.1.13 so that its version matches the keyboard's.

### Known limits

- How each size feels under your thumbs still needs your phone.

## 0.1.12

Kaon learns your typing habits: it leaves your chat shorthand alone, and it learns the typos you fix yourself. Everything
that worked in 0.1.11 still works. Each new default has a setting that brings back the 0.1.11 behaviour, and a setting you
chose yourself is kept. As before, nothing here has been tried on a real phone yet; it is checked by unit tests and by the
emulators in CI.

### Added (new defaults)

- **Chat shorthand stays as you type it.** "gng", "idk", "rn", "nite", "u", Hinglish "krna" or "mjhe", French "cest" and
  many more are no longer auto-corrected into another word ("hbu" used to become "hub", "nite" became "note"). The full
  form ("going", "I don't know") is offered on the bar for you to tap. The list is curated, in
  `app/src/main/assets/shorthand/shorthand.txt`, and covers English, Hinglish, French and Italian. Hinglish short forms
  that 0.1.11 expanded by itself ("krna" to "karna") now wait for your tap.

  Setting: Settings, Typing, **Leave chat shorthand as you type it** (on). Off is exactly 0.1.11.

- **Kaon learns from your corrections.** When you fix the same typo by hand twice (backspace and retype, delete the word and
  type another, or tap another word on the bar), Kaon corrects it for you from then on. Undo that correction twice and it
  forgets it. A typo spelled like a real word in the language you are typing is only offered first on the bar, never
  changed by itself. A short form you fix by hand ("abt" to "about") is learned the same way. A mistyped word you keep
  fixing is forgotten from your learned words, but a word you type on purpose, and any name, never is.

  Your corrections are listed in Settings, Privacy, **See what Kaon has learned**, under *Your corrections*, where you can
  remove one or all of them. They are stored encrypted on the phone with your other learned words, follow *Never learn*
  and incognito, and are cleared by *Clear learned words*. An export you ask for holds them in plain text, as it says.

  Setting: Settings, Typing, **Learn from your corrections** (on). Off is exactly 0.1.11.

### Privacy: names, emails, phone numbers and addresses

- No correction is ever learned where either side is a name, an email address, a phone number, a web address, a number or a
  postal address, nor from email, phone, address, name or password fields, incognito fields, or while *Never learn* is on.
  The word you meant must be a word of one of your enabled languages, so a name typed in lower case is never learned
  either.
- A learned correction never changes a word in a personal-detail field, and never changes a name you have taught Kaon.
- Switching between two similar names (Aman and Naman, Arun and Arjun) never makes Kaon forget either.
- A personal detail that looks like a typo of one already learned (naman@gmial.com next to naman@gmail.com) now needs
  three uses instead of two, and is always offered below the one you use more. This protection is on whatever the two new
  settings are: it is the one deliberate difference from 0.1.11 with both switched off.

### Fixed

- "my wont" or "the wont" is no longer changed into "won't"; "I wont" still is.

### Numbers

On Kaon's benchmark, with a simulated person's own shorthand and typos and text never used for tuning (details in
[docs/BENCHMARK.md](docs/BENCHMARK.md), "Typing habits"):

- words left wrong: 7.4 % to 5.2 %;
- shorthand wrongly changed: 12.1 % to 0 %;
- a personal typo fixed by hand twice, right the next time: 0 % to 100 %;
- right words wrongly changed: 1.92 % to 0.82 %.

The main benchmark is unchanged except English auto-correct with heavy simulated slips, which loses a little (Kaon text
7.29 % to 7.33 %, Common Voice 9.64 % to 9.70 %): a slip that happens to spell shorthand ("ur" for "it") is now left as
typed.

### The Kaon Voice add-on

- Nothing changed in the add-on. It is released again as 0.1.12 so that its version matches the keyboard's.

### Known limits

- A slip that spells a shorthand word exactly is left as typed.
- One-letter shorthand (u, r) shows its full form only in the last place on the bar.
- Corrections into a word of another enabled language are learned only for languages with the same alphabet, while
  *Careful auto-correct* or *Use where you tap to correct words* is on (the latter is on by default).
- Russian dictionary words cannot be the typed side of a correction.
- An older version of Kaon that rewrites your learned words drops the corrections.

Details: [docs/LEARNING_STYLE.md](docs/LEARNING_STYLE.md) and [docs/PRIVACY.md](docs/PRIVACY.md).

## 0.1.11

The split keyboard now really splits on the unfolded screen of a foldable. Everything that worked in 0.1.10 still works,
and *Split keyboard: Off* still gives exactly the whole keyboard of 0.1.8. As before, nothing here has been tried on a
real phone yet; it is checked by unit tests and by the emulators in CI, including one set to an unfolded foldable's size.

### Fixed

- **The split keyboard did not appear on many unfolded foldables.** Three things kept it whole or made it look whole:
  - With *Automatic*, turning on one-handed mode or choosing a Left, Right or Full width kept the keyboard whole on every
    big screen. One-handed mode is one switch for both screens, so using it on the cover screen also stopped the split
    on the inner screen.
  - A screen only counted as big if its shorter side was at least 600 dp. With a larger *Display size*, an unfolded
    inner screen can drop under that and was taken for a phone.
  - Where it did split, each half took almost the whole width, so the middle gap could be as narrow as a finger and the
    keyboard looked whole.

  Now *Automatic* splits every unfolded inner screen and a big screen held sideways, at any display size, whatever
  one-handed mode and the width are. Kaon decides from the screen's shape at the default display size and, where the
  phone reports it believably, its physical size: a screen narrower than about 3.3 inches, such as a phone or a cover
  screen, never splits. Each half is now about a third of the width (200 to 300 dp), with a clearly empty middle, like
  Gboard's.

### Changed

- One-handed mode and its side still work wherever the keyboard is whole, such as the cover screen, and can still be
  changed in Settings on the inner screen. *Keyboard width on big screens* now applies only where a big screen shows the
  whole keyboard (a tablet held upright with *Automatic*, every big screen with *Off*), and is dimmed with its reason
  where the keyboard splits.
- Under **Settings, Appearance, Split keyboard** a new line says what the keyboard last decided, for which screen size,
  and why ("whole, because this is a phone-sized screen, such as the cover screen"). If the split still does not appear
  on your phone, that line tells us why.
- A number pad on a screen that splits stays whole and centred, now at every display size.
- The keyboard preview in Settings shows the split where the keyboard splits.
- Small 16:10 tablets (7 to 8 inches) now split when held sideways.
- The README no longer has the comparison table; the sources stay in docs/COMPARISON.md.

Details: [docs/BIG_SCREENS.md](docs/BIG_SCREENS.md).

### The Kaon Voice add-on

- Nothing changed in the add-on. It is released again as 0.1.11 so that its version matches the keyboard's.

### Known limits

- The screen sizes of some foldables (OnePlus, Honor, vivo, Tecno) are estimates from published resolutions. How the
  split looks and feels under your thumbs, at your display size, still needs your phone.
- If a phone reports wrong dots per inch and a default density far off its inner screen's own, Kaon may misjudge the
  screen; the line in Settings will say so.
- Half-open (tabletop) postures are not used yet.

## 0.1.10

Auto-correct now uses where your finger lands, and two small spacing bugs are fixed. Everything that worked in 0.1.9 still
works. The new default has a setting that brings back the 0.1.9 behaviour, and a setting you chose yourself is kept. As
before, nothing here has been tried on a real phone yet; it is checked by unit tests and by the emulators in CI.

### Changed (new default)

- **Auto-correct reads where you tapped, not only which letter you got.** A tap near the edge of `d`, towards `f`, makes
  `f` likely; a tap in the middle of `d` makes it unlikely. That is weighed against how common each word is and how well it
  follows the previous word, as before. With *Learn how you type* on, it uses where your own taps land on each key. It works
  on every layout Kaon draws, including the split keyboard and one-handed mode. Swiped, flicked or long-pressed letters
  are judged by their letters alone, as before. Tap positions are used in memory for the word you are typing only and are
  never stored.
  - On Kaon's benchmark, with text never used for tuning, words left wrong after sloppy typing fall by a fifth to two
    thirds. With the heaviest simulated slips in English, from 12.6 % to 7.3 %, and from 26.3 % to 20.9 % in German.
    The share of mistyped words fixed rises from 30-66 % to 50-82 %.
  - Right words wrongly changed stay about the same overall (1.32 % to 1.28 % summed over all tests). They rise slightly
    in three of twenty tests (German and French, by at most 0.11 points) and fall in six.
  - A two-letter word is now corrected when the tap was clearly on the edge of the next key ("od" to "of"). A word that
    is a word in any language you have switched on is never changed this way. To check that, Kaon keeps the dictionaries
    of your other enabled languages in memory while this setting is on (at most three, about 1 MB each), as *Careful
    auto-correct* already did.
  - It costs a little more time per key: in the emulator, the slowest 5 % of key presses take about 1.9 ms instead of
    1.4 ms.

  Setting: Settings, Typing, **Use where you tap to correct words** (on). Off is exactly 0.1.9. Details:
  [docs/AUTOCORRECT.md](docs/AUTOCORRECT.md).

### Fixed

- **French: the space before ! ? ; : went missing after you tapped a suggestion.** French puts a space there ("Bonjour !").
  Kaon now keeps it, as it already did when you typed the space yourself. Commas and full stops still join the word, and
  other languages are unchanged.
- **A hyphen after a tapped suggestion had a space before it** ("well -"). It now joins the word ("well-"). A space you
  typed yourself before a dash is kept, as before.

Both follow the existing **Smart punctuation** setting: off, nothing changes.

### The Kaon Voice add-on

- Nothing changed in the add-on. It is released again as 0.1.10 so that its version matches the keyboard's.

### Known limits

- The positions were tuned on a simulated finger. How it feels with your own thumbs, one hand and two, on the cover
  screen, the inner screen and the split keyboard, still needs your phone.
- Only a letter typed as another one is judged by its tap. A missed or extra letter, or two letters swapped, is judged by
  letters alone.
- A slip that spells another real word usually stays, as before.
- The side-by-side test against other keyboards in docs/BENCHMARK.md was measured before this change and has not been run
  again.

## 0.1.9

Kaon learns how you type, privately, splits in two on your unfolded phone, and gets a theme gallery. Everything that worked
in 0.1.8 still works. Every new default has a setting that brings back the 0.1.8 behaviour, and a setting you chose yourself
is kept. As before, nothing here has been tried on a real phone yet; it is checked by unit tests and by the emulators in CI.

### Added

- **A split keyboard for foldables and tablets.** On the unfolded inner screen of a book-style foldable, upright or sideways,
  the letters split into two halves, one under each thumb, with a calm empty middle. The cover screen, phones (also held
  sideways) and a tablet held upright stay whole. Each half keeps its place on the whole keyboard, so the rows keep their
  stagger, and each half is at most 300 dp wide. The keys the middle cuts through (G and V on QWERTY) are on both halves,
  and each half has its own space key. Swipe typing works within a half and across the gap. So do flick-up words, swipe
  down for symbols, the backspace slide, long-press menus and the trackpad, on both halves. Number pads and the emoji panel
  stay whole. Settings: Appearance, **Split keyboard**:
  - **Automatic** (default) splits only where nothing you chose says otherwise. While one-handed mode is on, or **Keyboard
    width on big screens** is Left, Right or Full, the keyboard stays whole and is placed as in 0.1.8. So if you set
    either of those in 0.1.8, nothing moves after the update. Turn one-handed mode off and choose Comfortable to get the
    split, or choose Always on big screens.
  - **Always on big screens** splits every big screen, in both orientations.
  - **Off** is exactly the 0.1.8 keyboard.

  **Repeat the middle keys** (on) puts G and V on both halves; off gives each to the half that holds more of it.
- **A theme gallery.** Settings, Appearance, **Themes** has 24 themes in eight families. Each theme is drawn as a small
  live keyboard, and the Appearance page has a short row of themes to try. The families:
  - Kaon and Material You, each as in 0.1.8 plus two new variants;
  - six solid colours, light and dark;
  - four soft gradients;
  - black, and black with outlines;
  - two high-contrast themes;
  - four textures drawn in code: dunes, starlight, tide and linen;
  - your own photo, with **Dim photo** (20 to 80 %) and **Soften** (Light, Medium or Strong).

  You can also choose key borders, key corners and the gap between keys. Every theme is checked so its text stays readable:
  key letters, the space bar's name, the suggestion bar's quieter words and the emoji panel's titles.

  A photo theme picks light or dark keys from the photo itself, and dimming never flips them. The photo is copied into
  Kaon's own storage and never backed up or sent anywhere. It is deleted when you leave the theme pages with another theme
  chosen, or tap **Remove photo**. It is decoded off the main thread, and Kaon lets go of it while the keyboard is hidden.

  Until you choose a theme, Kaon looks exactly as in 0.1.8, with Material You and pure black as before.
- **Kaon learns how you type** (Settings, Typing, **Learn how you type**, on). It learns where your taps land on each letter
  key and moves the edge between two neighbouring letters towards where you really tap, by at most a quarter of a key. The
  middle half of every key always stays that key. It learns only from words you clearly meant: real words, typed without a
  correction, a backspace or a suggestion instead. It keeps one profile per screen size and key arrangement, so the cover
  screen, the inner screen and the split keyboard each learn on their own. **Reset how you type** forgets it. Off is exactly
  0.1.8.
- **Kaon learns names and places you use** (Settings, Typing, **Learn names and places**, on). A name you keep typing after
  the same word ("with Priya", "in Pune") is offered there next time. Off is exactly 0.1.8.
- **Kaon learns your email addresses, phone numbers and postal addresses** (Settings, Privacy, **Learn email addresses,
  phone numbers and addresses**, on).
  - Learned only in fields made for them, only from what you typed on the keys yourself, and only after you have used the
    same value twice. Nothing is learned from a visit to a field where anything was pasted, autofilled or put in by the app.
  - Offered on the suggestion bar only in matching fields, or after you type `@` in an ordinary text field.
  - Never learned or offered while the phone is locked, in search fields, in password or incognito fields, or while
    **Never learn** is on.
  - Never kept: one-time codes, card numbers (also with an expiry date or code after them), IBANs anywhere in the text,
    social security numbers, ID or account numbers and long tokens. A phone number needs a `+` and its country code, or
    must look like a phone number (in India, 10 digits starting with 6 to 9, or a leading 0).
  - **Delete email addresses, phone numbers and addresses** forgets them all and keeps your words. Holding one on the
    suggestion bar forgets it.
- **See what Kaon has learned** (Settings, Privacy) lists your learned words, names and places, the corrections you undid,
  and your email addresses, phone numbers and addresses. Details are hidden until you tap one. While one is shown in full,
  the screen is kept out of screenshots and the recent apps view. Each can be removed on its own, and **Clear learned
  words** forgets everything, how you type included.

### Changed

- **What Kaon learns is now encrypted on the phone.** This covers your learned words, word pairs and undone corrections; the
  new personal details and touch data; and your recent emoji. They are encrypted with AES-256-GCM under a key that Android's
  Keystore protects. Your 0.1.8 words are moved over at the first start, and the plain file is deleted only once the
  encrypted copy is written, also for languages you no longer use. Nothing is lost. If the Keystore cannot be reached for a moment, Kaon keeps typing with the
  built-in dictionary and tries again; it never overwrites what it could not read. Your settings and the theme photo are not
  encrypted. As before, none of it is backed up or moved to a new phone. See docs/PRIVACY.md for what this does and does not
  protect against.
- The hint grey of the Kaon light look is a little darker (#68729A to #626C93), because it was hard to read on its bar
  (4.1:1). This is the only colour of 0.1.8 that changed.

### The Kaon Voice add-on

- Nothing changed in the add-on. It is released again as 0.1.9 so that its version matches the keyboard's.

### Known limits

- Not yet tried on a real phone:
  - where the split starts on your foldable (it decides from the window size, and the inner screen's exact size must be
    checked);
  - how the halves feel under your thumbs;
  - whether learned key edges help;
  - how long the plain colour shows before a photo theme comes back;
  - personal details in real apps (some apps change what you type as you type, which stops learning for that visit).
- The split keyboard does not use the hinge posture: a half-open phone splits or not by its window size, like an open one.
- A slide from the right half's backspace across the gap counts the gap as key steps.
- If the Keystore fails while your touch data is being read, keys learn in memory only until the next start.
- Learned names and places, like the emoji phrases, are English-shaped: they follow the word before a name.

## 0.1.8

Fixes for what you found on the phone in 0.1.7: voice typing that hears you only up close, a backspace slide that took
whole sentences, words on the keys that did not fit while typing, and too few emoji in the suggestion bar. Everything that
worked in 0.1.7 still works. Every new default has a setting that brings back the old behaviour, and a setting you chose
yourself is kept. As before, nothing here has been tried on a real phone yet; it is checked by unit tests and by the
emulators in CI.

### Changed (new defaults)

- **Voice typing hears quieter speech**, so the phone no longer has to be close to your mouth. Quiet speech is made louder
  (up to 16 times, +24 dB) before Kaon decides whether you are speaking, and each sentence is brought to a healthy level
  before it is turned into text. On the emulator, speech 32 to 44 dB quieter than normal, which 0.1.7 heard late (1.3 to
  6 s) or not at all, now starts in under 0.8 s. Normal speech is not changed. Steady room noise is kept well below speech,
  a noise that starts after you speak (a fan, taps) is turned back down within about half a second, and a crowd in the
  background (8 voices) does not start a dictation. Setting: Settings, Voice typing, **Hear quieter speech** (on); off is
  exactly 0.1.7.
- **The backspace slide deletes one word per key you cross.** In 0.1.7 each half key selected another word, so a short slide
  could take a whole sentence. Now the first word is selected after about two thirds of a key, and one more for each key
  after that (counted centre to centre, between 30 and 64 dp). Settings, Gestures, gesture sensitivity still changes it: Light
  needs a shorter slide, Firm a longer one. In password fields it still goes by letter, one per half key. Setting: Settings,
  Gestures, **Slide left from backspace to delete words** (on) switches the slide off altogether.
- **The words on the keys while you type are surer.** Once you have typed a letter, a key shows a word only when that word is
  quite likely (4 % with one letter typed, 3 % with more). On test text never used for tuning, this shows about two words
  where 0.1.7 often showed six or more, and the share of words that turn out wrong falls from 36-50 % to 20-25 %. The strip's best word is still on its key.
  Setting: Settings, Gestures, **Fill every key with a word** (off) brings back a word on every key.
- **More emoji in the suggestion bar, for whole phrases and for what a sentence is about.** Phrases count now, not only single
  words: "happy birthday" offers 🎂🎉, "good night" 😴🌙, "on my way" 🚗🏃, "get well soon" 🤒💐. A topic such as rain,
  coffee or being tired keeps its emoji for up to five more words of its sentence, so "so tired after work" still offers 😴
  at "work". Chat words such as "hbd", "omw" and "brb" have emoji too, and a phrase can show its emoji before you finish it
  ("happy birthd" offers 🎂). After "not" or "don't" there is no emoji ("i am not tired" offers none). Tapping an emoji that finishes the word you are typing
  completes the word first. If you pass emoji by, they come less often until the end of the sentence. On 184 test messages
  written after the tuning and never used for it, messages that call for an emoji get a fitting one 78 % of the time (0.1.6
  rules: 61 %), and wrong offers fall from 6.3 to 4.6 per 100 words. Missing someone, sad and funny messages are slightly
  worse than before. Setting: Settings, Typing, **Fewer emoji suggestions** (off); on is exactly the 0.1.6 and 0.1.7 rules.

### Fixed

- **Voice typing sometimes did not hear the start of a dictation, or any of it.** The speech detector (Silero) started each
  dictation from whatever was left in memory, not from a clean state. It now starts clean every time, with or without
  **Hear quieter speech**.
- **Tapping a suggestion, an emoji, a clipboard chip or a flick word in the middle of a backspace slide could lose words.**
  The slide is now cancelled first, and nothing is deleted.
- **Folding or unfolding the phone dropped the emoji the bar was offering.** It keeps them now.
- **A swiped word did not update the emoji and the words on the keys** until you typed again. It does now.

### The Kaon Voice add-on

- The add-on is updated too: it gets the Silero fix and takes the **Hear quieter speech** switch from the keyboard. With an
  older keyboard, the new add-on keeps the boost on, like the setting's default; an older add-on ignores the switch and
  works as in 0.1.7.

### Known limits

- A few people talking or a TV at about the level of a quiet speaker cannot be told apart from you by loudness alone. With
  **Hear quieter speech** on, they can start a dictation or keep it open. In a loud room with a TV on, switching **Hear
  quieter speech** off gives the 0.1.7 behaviour back.
- With **Hear quieter speech** on, Kaon follows you if you move the phone away while you talk, as long as you go on within
  about a second. After a longer pause, much quieter speech is heard as with the switch off until you speak up again. For
  the same reason, in a quiet room, another person who joins in within about a second of you can be taken for you. A
  first word said more than 2 s before the rest can be lost.
- Not yet tried on a real phone: how far away you can speak, the backspace slide's feel at each sensitivity, how many words
  the keys show while typing, how often emoji appear and how they look, and folding with emoji in the bar.
- The emoji phrases, topics and chat words are English only.

## 0.1.7

Fixes for what did not work well on a real phone in 0.1.6, and voice typing built into the keyboard. Everything that worked in
0.1.6 still works. Every new default has a setting that brings back the 0.1.6 behaviour, and a setting you chose yourself is
kept. As before, nothing here has been tried on a real foldable phone; it is checked by unit tests and by the emulators in CI.

### Added

- **Voice typing is built into the keyboard.** No second app is needed. The first time you tap the mic, Kaon asks for the
  microphone (Android's own dialog), then offers to download the speech model once (about 57 MB, from Kaon's own GitHub
  release `voice-models-1`). Each file is checked against the SHA-256 built into the app before it is used, and it stays on
  the phone. Speech is turned into text on the phone and is never sent anywhere. The model is loaded only while you dictate.
  Settings, Voice typing shows the model's state, with **Download speech model** and **Remove speech model**.
- **Slide left from backspace to delete words.** Put your finger on backspace and slide left: each half key more selects one
  more word, sliding back gives words back, and lifting deletes them in one step (undo can bring them back). A tap and a
  held backspace work as before. Setting: Settings, Gestures, **Slide left from backspace to delete words** (on).
- **A long flick up toward the suggestion bar** now picks the key's word, also with swipe typing on. Before, a long thumb
  flick from a lower row was taken for a swipe. A long flick from a key that has no word types nothing.
- **Recently copied text in the suggestion bar.** Text you copied in the last minute is offered once as a chip when the
  keyboard opens. Never in password or private (incognito) fields. Card numbers, IBANs, long codes and text an app marks as
  sensitive are shown only as "Paste". Nothing is stored. Setting: Settings, Privacy, **Show recently copied text** (on).

### Changed (new defaults)

- **The suggestion bar shows words and the mic sits at its right end** (left in right-to-left languages). In 0.1.6 the bar
  could look like an empty black band: the keys' background was painted over it. With nothing to suggest, the bar offers
  likely next words. Setting: Settings, Voice typing, **Mic in the suggestion bar** (on); off puts the mic key back on the bottom
  row.
- **An emoji key takes the mic key's place on the bottom row.** Setting: Settings, Typing, **Emoji key on the bottom row** (on). With both
  this and the bar's mic off, the bottom row is the 0.1.6 one.
- **Long-press the comma for Settings**, as on other keyboards. The comma's menu starts with the comma itself, so holding
  and letting go still types a comma. Setting: Settings, Typing, **Settings on the comma key** (on). Hold-to-move-the-caret works on keys
  without a long-press menu, so the comma now opens its menu instead.
- **With one language there is no globe key and no language name on the space bar.** The space bar gets the globe's room.
  The comma's menu (on the letters and the symbols page) offers "Choose keyboard" instead, and Settings, Appearance, **Full
  name on the space bar** is greyed out and says why. Setting: Settings, Languages, **Globe key and language name with one
  layout** (off).
- **The flick-up words follow the sentence.** A key shows a word only when that word is likely here; keys with no likely word
  stay empty instead of showing a random frequent word. Spam-like and offensive words are never offered unprompted. Setting:
  Settings, Gestures, **Fill every key with a word** (off) brings back the 0.1.6 rule.
- **With auto-capitalisation off, the words at the start of a sentence stay lower case**, in the flick-up words and in the
  suggestion bar (in 0.1.6 the bar's sentence starters were capitalised anyway).
- **The toolbar button (Emoji and Settings) is off by default**, now that emoji and Settings have their own keys. If you
  switched it on yourself, it stays on.
- **The keyboard now holds the microphone permission** (`RECORD_AUDIO`). Android asks the first time you tap the mic, never
  before. The microphone is open only after you tap the mic, with the keyboard on screen. It stops when the dictation ends,
  when the keyboard hides or when the screen goes off. There is still no foreground service and nothing runs at boot.

### Fixed

- **Tapping the mic could do nothing.** There were several silent ways out: a field that takes no dictation, a connection to
  the add-on that never answered, and an add-on that had never been allowed the microphone. Every tap now ends in something
  you can see: dictation, a message, or the setup screen.
- **A voice crash guard could switch voice typing off by mistake**, for example when Android closed Kaon for memory. Only a
  real crash switches the model off now; you can tap **Try again** after one. If Android closes Kaon three times in a row while
  the speech or swipe model is loading for the first time, the model is switched off too, so a phone low on memory is not
  stuck in a loop.

### The Kaon Voice add-on

- New users do not need it. If you already have it, nothing is switched on your behalf: until the speech model is downloaded,
  the setup screen offers **Use the Kaon Voice app for now** (also a switch in Settings, Voice typing: **Use Kaon Voice for now**). Once the model is there, Settings, Voice typing says the add-on
  can be uninstalled, with a button to its App info page.

### Known limits

- The feel of the long flick, the backspace slide, the mic permission dialog and the copied-text chip has not been tried on a
  real phone. Neither have the speech model's speed and memory on a phone; on the emulator it uses about 136 MB more while
  you dictate, and it is freed afterwards.
- Folding or unfolding during a dictation is meant to keep it going; this is not verified on a real foldable.
- The flick-up words were tuned on English and Hinglish. Other languages fall back to their most common short words.

## 0.1.6

The biggest batch so far: an emoji panel, a typing stats screen, a search box in Settings, Hinglish, a calmer layout on big
screens, and a careful auto-correct you can turn on. Everything that worked in 0.1.5 still works. A new feature that changes
how the keyboard behaves has a setting to get the old behaviour back. Nothing here has been tried on a real foldable phone;
it is checked by unit tests and by the emulators in CI.

### Added

- **Emoji.** A toolbar row in the suggestion strip (Emoji and Settings) opens an emoji panel: categories, search, recent emoji
  and remembered skin tones. When the word you type names an emoji ("love", "pizza"), a small emoji button appears in the
  suggestion row, and a chip lets you undo it. The emoji data is bundled in the app; nothing goes online. Settings, Typing has
  **Show toolbar button** and **Suggest emoji**; with the button off, emoji suggestions still work.
- **Typing stats** (Settings, Typing stats). A calm screen of plain counters: words learned, words typed, words by swiping and
  by suggestion, taps saved (an estimate), and auto-corrections you undid. They are only counts, kept in a small private file
  on your phone, never the words themselves. Nothing is counted in password fields or in private (incognito) typing. **Count my
  typing** switches counting off and **Reset** clears it.
- **Search in Settings**, and a **What runs in the background** page that explains in a few lines what Kaon does and does not do
  when you are not typing.
- **Hinglish** (Hindi written in English letters) as a language, with its own dictionary built from public word lists.
- **Install Kaon Voice from the keyboard.** Settings, Voice can download the add-on, check it and hand it to Android to
  install, when you tap it. Updates also covers the add-on. Same hosts, same signature check as the keyboard's own update.
- **Careful auto-correct** (Settings, Typing; **off by default**, so auto-correct works exactly as in 0.1.5 until you turn it
  on). When on, short words and names are fixed only for a clear reason, words from another language you have enabled are left
  alone, and a correction you undid is not made again.
- **Learned words** (Settings, Privacy): see the words Kaon learned from you and remove any of them.
- **Gesture sensitivity** (Settings, Gestures): Light, Normal or Firm for the flick-up and slide gestures. Normal keeps the
  0.1.5 distances and speeds.
- **Faster held backspace** (Settings, Typing; off by default).
- **The space bar shows the language name** ("English"). Settings, Appearance, **Full name on the space bar** restores the
  old label.

### Changed (new defaults)

- **On a big screen the keyboard is centred and narrower** ("Comfortable", from a 600 dp wide window). Settings, Appearance,
  **Keyboard width on big screens** lets you choose Full (the 0.1.5 look), or put it to the left or right. Phones and the
  cover screen of a foldable always use the full width.
- **The emoji button is on, emoji suggestions are on, and Count my typing is on.** Each has a switch.
- **A flick-up on a key is decided when you lift your finger**, shows a small cue of the character, and slides back to cancel.
  The distances and times are the 0.1.5 ones on Normal.
- **Updates shows a "Verifying" step** while it checks the download before offering to install.
- Clearing learned words also clears your recent emoji and skin tones, and keeps your typing totals.

### Fixed

- Long-pressing a suggestion to make Kaon forget a word now works for any word Kaon learned (and only those).

### Known limits

- Flick-up feel, folding and unfolding, TalkBack, emoji glyph drawing and battery use have not been measured on a real phone.
- The Hinglish dictionary and the layouts for the newer languages have not been read by native speakers.
- Swipe accuracy was measured on synthetic swipes only.
- There is still no clipboard history and no way to type in two languages at once; they are next.

## 0.1.5

A bug-fix release from a full read-through of the keyboard. Nothing here has been tried on a real foldable phone yet; it is
checked by unit tests and by the emulators in CI.

### Changed

- **Swipe left to delete the previous word is now off by default, and swipe right to undo is on.** With swipe typing off, a
  quick glide to the left from any letter used to delete a whole word. You can switch the delete gesture back on in Settings,
  Gestures. If you had never touched that switch it follows the new default; a choice you made is kept.
- **A tap of the space bar right after a swiped, flicked or picked word no longer turns into a full stop.** That word already
  ends in a space. The next tap is the first space of a double space.
- **Haptics default to the system keyboard tap.** If you chose a strength yourself it is kept.

### Fixed

- **After folding, unfolding or rotating the phone the keyboard kept its default dark look.** The theme, the background and
  the navigation bar icons now follow your setting, and the symbols page, Caps Lock and a running dictation stay as they were.
- **A slide on the keyboard that is too short to be a swipe typed nothing** (most visible on a wide screen). It now types the
  key under the finger.
- **Sliding from the edge keys could trigger Android's Back gesture.** The edges of the keyboard now ask the system to keep
  them for the keyboard. Whether a given phone honours that is not verified.
- **Two fingers:** a resting second finger no longer drops a swipe word, and a touch that never ended can no longer switch
  gestures off until the keyboard is hidden.
- **The space-bar slide could jump the cursor to the wrong place** after the keyboard was hidden and shown again, or after a
  rotation.
- **Auto-correct and capital letters no longer touch pieces of emails, web addresses, handles and numbers:** `john@gmail.com`
  stays as typed, `5ms` stays `5ms`.
- **Pressing backspace to undo an auto-correction no longer teaches Kaon the typo.** Words ending in an apostrophe or a
  hyphen are no longer learned, an emoji no longer counts as part of a word, and an all-caps word keeps its case.
- **A swipe now shows a fading trail**, and a swipe word that arrives after you typed something else is dropped instead of
  landing in the wrong place.
- **Swipe typing, flick hints and the long-press popup:** the flick hints come back after a page switch; a long-press on a
  top-row letter with accents gives the accent, not the digit; the popup no longer opens once your finger has moved away.
- **The dictionary and your learned words are no longer read on the main thread every time the keyboard opens.** The first
  keys after it appears can have no suggestions for a moment.
- **Key shapes:** the Shift, delete and ?123 keys are easier to see in the dark themes, and the enter key's label (such as
  "Sign in") is fitted to the key instead of running over its neighbours.
- **Settings:** the first-run steps survive a fold or rotation and no longer get stuck on Back; the language you set in
  Settings or reset follows into the open keyboard and the system; the update check says so when there is no published
  release, and keeps working if the repository is renamed; the Kaon Voice add-on says to uninstall an add-on signed with
  another key and no longer shows "Blocked" after an "Only this time" microphone grant ends; a note appears under the key
  sound switch when Android's touch sounds are off.
- **The suggestion bar keeps its height in address and email fields,** so the keyboard no longer changes height between fields.

### Added

- **Long-press a suggestion that Kaon learned to make it forget the word.** A word from the dictionary is unaffected.

### Known limits

- The keyboard still stretches across the whole inner screen of a foldable, with wide, short keys; a narrower layout for big
  screens is next.
- There is no emoji panel, no clipboard and no way to type in two languages at once.
- Slides starting at the very top row can still reach the Back gesture on some phones.

## 0.1.4

### Fixed

- **The space bar no longer draws its language name over the keys next to it.** On layouts that squeeze comma, slash and
  ".com" around the space bar (the address bar, for one), "English (QWERTY)" ran across its neighbours. The full name is
  shown when it fits, then just the part before the bracket ("English"), then as much as fits with an ellipsis, then nothing.

## 0.1.3

**New signing key.** Kaon moved to a fresh repository and a new release signing key. Android refuses to install an app over
one signed with a different key, so if an earlier Kaon (0.1.0 to 0.1.2, or the first 0.1.3) is installed, **uninstall it once
before installing this release**. Your settings and learned words are lost with the uninstall. From this release on, updates
install over each other and the in-app updater accepts only releases signed with the same key.

Kaon can now update itself, when you ask it to. This is a deliberate change of one of Kaon's rules, so it comes first.

### Changed

- **The keyboard app now has the `INTERNET` permission, and `REQUEST_INSTALL_PACKAGES`.** Until now it had neither. They
  are there for one thing: Settings, Updates. Nothing goes online by itself. When you tap **Check for updates**, Kaon asks
  `api.github.com` for the latest release of namanwtf/kaon (one request, with the user agent `Kaon-Updater` and nothing
  about you or your phone). If a newer version exists you can tap **Download**, which fetches the APK and its
  `SHA256SUMS.txt` from GitHub, and then **Install**, which hands the file to Android's own installer, which asks you to
  confirm. Kaon deletes the download unless its SHA-256 matches, it is Kaon's package, its version is higher and it is
  signed with exactly the same certificate as the installed app; and the file is hashed again while it is copied into
  the installer, so one that changed in between is refused. It never offers a downgrade or a pre-release. While the
  file is being handed over or Android's confirmation is on screen, **Dismiss** gives the attempt up.
- **How little it is used.** No background work, no polling, no alarms, no boot hook, no service. The keyboard itself
  (the part that sees what you type) has no network code. There is an optional switch, off by default, "Check when
  Kaon settings opens", which repeats the check step when you open the settings app from the launcher (not after a
  rotation, and not when another app starts it with a different intent; the settings screen is exported, so an app can
  still start it and cause that one check while the switch is on). HTTPS only, GitHub hosts only, cleartext traffic
  refused.
- **What this does not do.** Android grants `INTERNET` to the whole app, not to parts of it, so the separation between
  typing and the updater is a rule enforced in the source and in CI (all network code is in one module, tests and the
  APK check fail if network classes appear elsewhere, or if any keyboard class can reach the updater through any chain
  of helper classes, or if a native library imports networking functions; a callback registered at run time or a class
  named in a string is not seen by them and is left to review), not a wall the system enforces. See
  [docs/DECISIONS.md](docs/DECISIONS.md) and [docs/UPDATES.md](docs/UPDATES.md). If you do not accept that, stay on
  0.1.2 or earlier.
- **The Kaon Voice add-on is unchanged.** It still has no `INTERNET` permission and no network code, and CI still fails
  if it ever gets one. Only its version number moves, to 0.1.3. The updater does not install the add-on: it only says
  when a newer add-on is in the release and opens the release page in your browser.
- The wording that said the keyboard has no internet access (settings, setup, README) now says what is true, and no
  longer claims more than is enforced: the privacy screen says the update check never sends what you type, not that
  nothing can ever leave the phone.

### Fixed

- Small leftovers from 0.1.2 (their own commit, ab431013): wording in the testing notes, the settings row is named
  "Gestures and swipe typing" where the docs and the setup screen mean it, the `-Pkaon.qaSwipeDefault` build option now
  only accepts `true` or `false`, and a very long line in this changelog is wrapped.

### Not verified

- The update flow has not been run on a real phone, and no test calls GitHub. The install step through Android's
  installer has not been seen working on a device; it is covered by unit tests with fakes only.

## 0.1.2

A fix for 0.1.1, which closed down on at least one real phone (an Honor Magic V6, Android 16) the moment its keyboard
began to show on the second screen of Kaon's own setup. The one change you will notice is that swipe typing is now off
by default; the rest is safeguards and checks, and no other feature was changed.

### Changed

- **Swipe typing is off by default.** It is opt-in until it has been confirmed on real hardware: the swipe model is the
  only native code of Kaon's own (ONNX Runtime) and the main suspect for the crash below, which could not be
  reproduced. With it off, none of Kaon's own swipe code runs, which means the swipe model's ONNX Runtime native library
  is not loaded. Android itself and the Compose UI library still have native code of their own (Compose's graphics-path
  library is loaded only on Android 13 and older, when a path is iterated; on Android 14 and newer it is not), so this
  does not mean that no native code runs at all. To use swipe typing: Settings, Gestures and swipe typing, switch on
  Swipe typing. While it is off, a note under that row says it is off by default for now; the note goes away once you
  switch it on. The setup screen no longer suggests gliding over the letters. Anyone who has switched it on or off in
  the settings keeps that choice; everyone else gets the new default.

### Fixed

- The keyboard (and with it the settings app, which shares its process) could be taken down by its optional parts.
  The most likely cause is swipe typing's neural model: it runs in ONNX Runtime native code, which contains matrix
  kernels for the ARM scalable matrix extension (SME, in the newest Snapdragon chips), and a crash in native code
  cannot be caught. This has NOT been reproduced or confirmed: CI only has x86_64 emulators, no arm64 phone and no SME
  hardware was available, and the first run on the phone shows no stack trace. What changed, whatever the cause:
  - The neural model is not used at all on a CPU that lists SME in `/proc/cpuinfo`; swipe typing then uses the model-free
    decoder (less accurate, never crashes in native code). The swipe settings say so ("Using the simple decoder on this
    phone") wherever the model is off.
  - The first time the model is created on a phone it is bracketed by a marker written to disk first. If the process dies
    inside it, the marker is still there at the next start and the model is switched off on that phone: one bad start,
    then the model-free decoder, never a loop. The verdict is remembered together with Kaon's version code and the
    phone's system build, so a new Kaon release or a system update gives the model one new try.
  - Until the model has run once without trouble it is not built when the keyboard shows, only when a swipe needs it,
    so the swipe model can no longer be what crashes the keyboard as it opens.
  - Failures in the other optional features (suggestions, flick-up words, dictation, key vibration and sound, system
    colours) are now caught where they meet the keyboard, and Errors on the background threads of suggestions, flick
    words and swipe typing are caught too, so they degrade to "no suggestions", "no words" or "no vibration" instead of
    ending the process. Nothing is logged about what was typed. This catches Java exceptions and Errors only: it cannot
    stop a crash in native code, which is what the guard above is for.
- The shipped (minified) build is now run on emulators in CI at first run, through Kaon's own setup screen, with every
  setting at its default, and the build fails when the app crashes or its process is replaced. Four runs use a CI build
  with swipe typing switched on (Android 14, Android 16, Android 16 with 16 KB pages and an Android 16 tablet image), so
  that the swipe model is still run under minification and shown to have run. A fifth run (Android 16) uses the build
  as shipped, with swipe typing off, and checks that no swipe model runs and ONNX Runtime is not loaded. Before, CI
  only ever ran the debug build with every setting pinned. It cannot stand in for an arm64 phone.

### Known gaps

- Not run on a real phone, arm64 or otherwise: the fix for the crash above is unproven on the device that showed it.
  If 0.1.2 still closes down on keyboard open, swipe typing is not the cause.

## 0.1.1

Adds keyboards for 23 more languages (33 layouts for 32 languages in all) and tightens what the keyboard and the voice
add-on keep, run and trust. Nothing else about typing, swipe typing, gestures or dictation was redesigned. Like 0.1.0
it has only been run on an Android emulator, not on a real phone: please read "Known gaps" before relying on it.

### Added

- Keyboard layouts for 23 more languages, each with its word list for suggestions, autocorrect and swipe typing:
  Italiano, Português, Türkçe (Turkish Q), Nederlands, Polski, Svenska, Dansk, Norsk bokmål, Suomi, Čeština,
  Slovenčina, Slovenščina, Magyar, Română, Català, Bahasa Indonesia, Bahasa Melayu, Filipino, Lietuvių, Latviešu,
  Українська and (experimental, not yet reviewed by native speakers) Íslenska and Български. Accents and special
  letters are on long press or on their own keys, following the national keyboard where there is one. None of these
  layouts has been checked by a native speaker yet.
- Catalan: the middle dot of "l·l" is on long press of l, is part of a word while typing, and the Catalan word list
  keeps `col·legi`, `il·lusió`, `intel·ligent` and 302 more whole (before, only the fragments `col`, `legi` were there;
  those fragments stay in the list).
- The language list in Settings is sorted by name.

### Changed

- Swipe typing: the engine is no longer rebuilt every time the keyboard appears. It is prepared once per show (and not
  at all when swipe typing is off or the field is a password, email, URL or number field), kept for 45 seconds after
  the keyboard hides so that switching between fields is instant, and then freed by a single timer; switching swipe
  typing off or closing the keyboard service frees it at once.
- Kaon Voice add-on: the dictation service now serves only the Kaon keyboard (its package must own the sending uid, on
  top of the existing same-signature check), remembers that verdict per app while bound, and ignores other apps'
  messages cheaply, so a flood of messages from another app costs almost nothing.
- The keyboard no longer starts androidx's EmojiCompat and ProcessLifecycle initializers when it starts (EmojiCompat can
  ask a system font provider for a downloadable emoji font, which does not fit an app that never needs the network;
  neither is used). `tools/privacy_check.py` now also fails the build if the keyboard declares any component other
  than its input method service, settings activity, start-up provider and profile installer receiver, if an
  unexpected start-up initializer appears, or if `allowBackup` is not `false`.
- The Export learned words screen says that the file holds the typed words in plain text.
- Swiped, flicked and dictated words are no longer learned in fields that ask for no suggestions (the same fields where
  typed words were already not learned).
- Capital letters follow the language of the keyboard, not the phone's: with a Turkish keyboard a shifted swipe of
  "iyi" gives "İyi", a shifted flick gives "İyi" (caps lock "İYİ", "ılık" becomes "ILIK"), and the flick lands on the
  dotless ı key. Other languages are unchanged.
- The Portuguese layout is called "Português (Brasil)" (the same QWERTY is used in Portugal).
- Dictionaries: the Ukrainian list no longer contains the 187 Russian words that carry ы, э, ъ or ё (это, было, ...;
  a Russian word spelled with letters Ukrainian also has can still be there), and the Catalan list no longer holds the
  Spanish words with ñ. Both lists were rebuilt with `tools/dicts/build_dicts.py` and wordfreq 3.1.1 (the builder
  reproduces the other lists byte for byte).

### Known gaps

- Still not run on a real phone: the keyboard, swipe typing, gestures and settings are tested on an emulator, and
  dictation only with unit tests, never against the real add-on and microphone.
- None of the 23 new layouts has been reviewed by a native speaker; Íslenska, Български and Hindi are marked
  experimental in the app, and the Arabic and Hebrew layouts are unreviewed too.
- The swipe engine (a 3 MB model and the word list) now stays in memory for 45 seconds after the keyboard hides; what
  that costs on a phone has not been measured.
- Battery use, speed and speech-recognition accuracy are unmeasured on a phone, and the swipe accuracy figures are from
  synthetic paths (see `swipe/docs/swipe-accuracy.md`).

## 0.1.0

First release of Kaon, a private keyboard that goes easy on your battery. It has only been run on an Android 14
emulator so far, not yet on a real phone: please read "Known gaps" before relying on it.

### What it does

- **Typing**: Kaon's own keyboard with 10 layouts (English QWERTY and Dvorak, French AZERTY, German QWERTZ, Spanish,
  Russian, Greek, Hebrew, Arabic and Hindi), a number row option, symbols pages, automatic capitalisation, and Material
  You colours with a Kaon palette.
- **Swipe typing**: an open-source neural decoder that ships with the app (built on the GPL-3.0 CleverKeys encoder; no
  Google library, nothing downloaded).
- **Suggestions and autocorrect** from on-device word lists for English, French, German, Spanish, Russian, Greek, Hebrew,
  Arabic and Hindi (more lists are prepared and will ship together with their keyboard layouts), with learning of the
  words you use. Learned words stay on the phone and are never learned in incognito or password fields.
- **Gestures**, each one switchable in Settings: flick up on a key to insert the word the engine ranks first for it,
  swipe left to delete the previous word, swipe down on a key for its number or symbol, and slide on the space bar
  to move the cursor.
- **Voice typing** through the optional Kaon Voice add-on: a microphone key, on-device speech recognition (whisper.cpp
  and Silero VAD), punctuation and capitalisation, and clean-up of fillers, stutters and self-corrections in English and
  Hindi ("at 5, no wait, 6" becomes "at 6"; other languages get only basic tidy-up of sound tags, spacing and
  capitalisation). The model is loaded only while you dictate. The keyboard itself has no microphone or network
  permission; the add-on asks for the microphone.

### Privacy and battery

- No `INTERNET` permission in the keyboard (CI fails if it appears), no analytics, no accounts, no wake locks, no
  polling; the only service in the keyboard is the keyboard itself.
- The release APKs are signed with the project key; the certificate SHA-256 is in the release notes of each release.

### Known gaps

- Not yet tested on a real phone. Typing, swipe typing, settings and the gestures are tested on an emulator; dictation
  has only unit tests, not a run against the real add-on and microphone.
- Swipe accuracy figures are from synthetic paths, not recordings of real fingers (see `swipe/docs/swipe-accuracy.md`).
- Dictation: the add-on's microphone route from an input method is unverified; listening ends when you tap the key.
- Only 10 keyboard layouts for 9 languages: Italian, Portuguese, Turkish and others are not included yet. The Hindi
  (marked experimental in the app), Arabic and Hebrew layouts have had no review by native speakers.
- Battery use, memory and speed have not been measured on a phone, and speech recognition accuracy (the small speech
  model, Hindi, accented speech) is unmeasured.
- Flick-up hints and the first-letter word table are built on a background thread; their timing on a phone is unmeasured.
