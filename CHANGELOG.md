# Changelog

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
  does not mean that no native code runs at all. To use swipe typing: Settings, Gestures and swipe, switch on Swipe
  typing. While it is off, a note under that row says it is off by default for now; the note goes away once you switch
  it on. The setup screen no longer suggests gliding over the letters. Anyone who has switched it on or off in the settings keeps that choice; everyone else gets the new default.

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
  as shipped, with swipe typing off, and checks that no swipe model runs and ONNX Runtime is not loaded. Before, CI only ever ran the debug build with every
  setting pinned. It cannot stand in for an arm64 phone.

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
