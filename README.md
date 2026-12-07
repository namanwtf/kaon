<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" alt="Kaon" width="128">
</p>

<h1 align="center">Kaon</h1>
<p align="center"><b>A private, beautiful keyboard that goes easy on your battery.</b><br>
Part of <i>Cosmos</i>, a suite of open-source Android apps, with <a href="https://github.com/namanwtf/atom">Atom</a> (assistant) and <a href="https://github.com/namanwtf/orbit">Orbit</a> (maps).</p>

<p align="center">
  <a href="LICENSE"><img alt="Licence: GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-blue"></a>
  <a href="https://github.com/namanwtf/kaon/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/namanwtf/kaon/actions/workflows/ci.yml/badge.svg"></a>
  <img alt="Network: only when you tap" src="https://img.shields.io/badge/network-only%20when%20you%20tap-yellow">
</p>

Kaon is an Android keyboard written from scratch: its own input method, layouts, prediction engine, swipe decoder,
gesture handling, voice typing and settings. It offers:

* **32 languages** with their own keyboard layouts and word lists (English has QWERTY and Dvorak); the layouts of
  23 of them are new in 0.1.1 and not yet reviewed by native speakers.
* **Swipe typing with Kaon's own open-source engine** (no Google gesture library, nothing to download). It is **off by
  default in 0.1.2** and opt-in: turn it on under Settings, Gestures and swipe typing (the first switch). See below.
* **BlackBerry-style gestures**, each one switchable: flick up from a key to insert its predicted word, swipe left to
  delete the previous word (off until you switch it on), swipe down for numbers and symbols, drag on the space bar to move the
  cursor.
* **On-device voice typing**, built into the keyboard, that cleans up fillers, stutters and self-corrections and adds
  punctuation. The speech model runs on your phone, only while you dictate, and your voice never leaves it. The first time you
  tap the mic, Kaon asks for the microphone and offers to download the speech model (about 57 MB) once from its GitHub
  release; the APK itself stays small. (People who have the older separate Kaon Voice add-on can choose to keep using it
  until the model is downloaded: the setup screen offers "Use the Kaon Voice app for now". It is also used if the built-in
  voice typing stopped working on the phone.)
* **Updates you start yourself** (0.1.3): Settings, Updates checks GitHub for a newer release when you tap, then
  downloads it, verifies it and hands it to Android's installer on two more taps. See [docs/UPDATES.md](docs/UPDATES.md).
* **A distinctive, Material You design** with smooth animations.

See [CHANGELOG.md](CHANGELOG.md) for what each release contains and what is still missing.

## Swipe typing is off by default in 0.1.2

Kaon 0.1.1 closed down on a real phone (an Honor Magic V6, Android 16) when its keyboard began to show. The crash could
not be reproduced and the phone gave no stack trace; the main suspect is swipe typing's neural model, which is the only
native code of Kaon's own (ONNX Runtime). So in 0.1.2 swipe typing is opt-in until it has been confirmed on real
hardware: with it off, none of Kaon's own swipe code runs, so the swipe model's ONNX Runtime native library is not
loaded (Android itself and Compose have native code of their own; Compose's graphics-path library is loaded only on
Android 13 and older, when a path is iterated, and not on Android 14 and newer). To use it, open Kaon's settings,
Gestures and swipe typing, and turn on Swipe typing. On a phone whose CPU the model is not trusted with, or where it crashed once, the
simple decoder is used and the settings say so. Details: [CHANGELOG.md](CHANGELOG.md).

## Install

Download the APK from the [latest release](https://github.com/namanwtf/kaon/releases/latest), or add this repository
to [Obtainium](https://obtainium.imranr.dev/). Almost every phone needs `kaon-<version>-arm64-v8a.apk`. Then open
Kaon and follow the setup. Releases are signed with the project key; the certificate SHA-256 is printed in each
release's notes.

Each release may also hold the older voice add-on (`kaon-voice-<version>-<abi>.apk`), only for people who already use it:
voice typing is built into the keyboard now. In Obtainium set the APK filter to `^kaon-[0-9]` for the keyboard, or
`^kaon-voice-` for the add-on.

## Privacy and battery

* **Network, since 0.1.3: only what you tap in the settings.** The keyboard app declares `INTERNET` (and
  `REQUEST_INSTALL_PACKAGES`) for one feature, Settings, Updates: **Check for updates** asks `api.github.com` for the newest
  release, a second tap downloads the APK and its checksum list from `github.com`, a third hands it to Android's
  installer. Since 0.1.6 the same, with the same hosts, serves **Download add-on** / **Update add-on** in Voice typing: the
  add-on's APK and the checksum list, checked (checksum, package name, signing key) before Android's installer is
  asked. Over HTTPS only, with the name `Kaon-Updater` and nothing else of yours: no account, no device id, no
  cookies, no telemetry, nothing you type. It never runs on its own (the option "Check when Kaon settings opens" is off
  by default), and there is no background service, job, alarm or boot hook for it. Before 0.1.3 the keyboard had no
  `INTERNET` permission at all; this was a deliberate change, with its trade-off written down in
  [docs/DECISIONS.md](docs/DECISIONS.md). It is a code boundary enforced by tests and by CI (`tools/privacy_check.py`
  reads the finished APK), not an operating-system one: the app holds the permission as a whole. Details, and what is not
  verified: [docs/UPDATES.md](docs/UPDATES.md). The same code, with the same hosts, downloads voice typing's speech model
  once when you tap Download (two files from the fixed release `voice-models-1`, checked against the SHA-256 built into the
  app). The Kaon Voice add-on still has **no `INTERNET` permission**.
* **Microphone, since 2026-12: only while you dictate.** The keyboard declares `RECORD_AUDIO` for voice typing. Android asks
  the first time you tap the mic key, never before. The microphone is open only after you tap the mic, with the keyboard on
  screen, and stops when you tap again, switch fields, close the keyboard or turn the screen off (a fold or unfold keeps it
  going, in the same field).
  Speech is turned into text on the phone; no recording is kept or sent. No foreground service, nothing in the background
  (checked in CI by `tools/privacy_check.py`). The decision and its trade-off: [docs/DECISIONS.md](docs/DECISIONS.md).
* No analytics, no crash reporting that phones home, no accounts. What Kaon learns about your typing stays on your
  device, encrypted (AES-256-GCM with a key in the phone's secure hardware). Incognito fields, and fields that ask for no
  suggestions, are respected: nothing is learned from them. Email addresses, phone numbers and addresses you use twice in
  fields made for them are learned too (Settings, Privacy, to turn off), and everything learned is listed and deletable in
  Settings, Privacy, See what Kaon has learned. What is protected and what is not: [docs/PRIVACY.md](docs/PRIVACY.md).
* Clipboard: when the keyboard opens in a text field (plain, email or web address), Kaon asks Android how old the copied
  item is and what kind it is; only text copied in the last minute is then read, and offered as a chip on the suggestion bar
  (tap to paste, hold to dismiss; it goes when you type, when the keyboard hides or when the minute is over). It is never read
  in password, incognito or no-suggestion fields, and nothing listens to the clipboard in the background; Kaon never changes
  it. The text is held in memory only while the chip shows and is never saved, logged, learned or sent. A clip that was
  pasted or dismissed is not offered again, and a clip is offered at most once in each field: for that Kaon keeps, in memory
  while it runs, the clip's time stamp (a number, not the text) and the fields it was offered in (their kind, id and app,
  the last 16). A clip already dealt with is not read again. Reading the text copies the
  whole item from the system (Android cannot tell its size first); text over 20,000 characters is then dropped. Text that
  the copying app marks as sensitive, or that looks like a password, a one-time code, a card or account number or a key, is
  offered as "Paste" without a preview. Settings, Privacy, **Show recently copied text** switches it off.
* No background services, wake locks or polling. With swipe typing off (the default in 0.1.2) none of Kaon's own swipe
  code runs and the swipe model's ONNX Runtime library is not loaded. With it on, the swipe engine (a 3 MB model and the
  word list) is created when the keyboard is shown on a phone where the model has already run once without trouble, and
  otherwise at the first swipe; it does nothing while no finger is swiping, and is freed 45 seconds after the
  keyboard hides (one timer, no polling) or as soon as you switch swipe typing off; the voice model is loaded only while
  you dictate.

## Credits and licences

Kaon is free software under the **GNU General Public License v3.0** ([LICENSE](LICENSE)).

* [CleverKeys](https://github.com/tribixbite/CleverKeys) (GPL-3.0): the neural swipe-typing approach and its trained
  CTC encoder, which is distributed under GPL-3.0 and was trained on MIT-licensed data (see `NOTICE`).
* [ONNX Runtime](https://github.com/microsoft/onnxruntime) (MIT): runs the swipe model.
* [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT) and Silero VAD (MIT): voice typing (built into the keyboard, and in the Kaon Voice add-on).
* [wordfreq](https://github.com/rspeer/wordfreq) (word-frequency data, CC BY-SA 4.0): the word lists behind the
  dictionaries and the swipe test lexicon.
* [Dakshina](https://github.com/google-research-datasets/dakshina) (Roark et al., Google, CC BY-SA 4.0): the Hindi
  romanisations that native speakers wrote, which shaped the spellings of the Hinglish dictionary (changed: reduced to word
  counts and word pairs).
* [LDNOOBW](https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words) (List of Dirty, Naughty,
  Obscene, and Otherwise Bad Words, CC BY 4.0): the lists that mark words as offensive so they are never suggested.
* Google Books Ngrams (data free to use with acknowledgement of the Google Books Ngram Viewer,
  <http://books.google.com/ngrams>) through [SymSpell](https://github.com/wolfgarbe/SymSpell) (MIT, copyright (c) 2021 Wolf
  Garbe) and its Python port [symspellpy](https://github.com/mammothb/symspellpy) (MIT, copyright (c) 2025 mmb L, user mammothb): the
  English next-word table and the filter for typo-like entries. Full terms of every dictionary source:
  `app/src/main/assets/dicts/NOTICE.txt`.
* [Unicode emoji data and CLDR annotations](https://github.com/unicode-org/cldr) (Unicode License v3): the emoji, their names
  and search keywords. Provenance and the licence text: [docs/EMOJI.md](docs/EMOJI.md), `app/src/main/assets/emoji/NOTICE.txt`.

## Building

Everything is built in CI (GitHub Actions). Locally: JDK 21, the Android SDK (platform 37, NDK 28.0.13004108) and
`./gradlew :app:assembleDebug` (the keyboard and the `voice` add-on both need CMake 3.22.1 and the whisper.cpp checkout,
`tools/voice/checkout_whisper.sh`, see [docs/VOICE.md](docs/VOICE.md)). Modules: `app` (keyboard), `prediction`, `swipe`, `gestures`, `voicecleanup` (pure Kotlin, fast unit tests), `voiceengine` (voice typing's engine: microphone, voice detector, whisper.cpp; used by the keyboard and the add-on), `voiceclient` (the keyboard's side of the add-on's protocol) and `voice` (the add-on). Release signing keys are never stored in the repository.
