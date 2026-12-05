# Decisions

Decisions taken while building Kaon, newest last. Each one says what was chosen and why.

## Written from scratch
Kaon is a new keyboard, not a fork: its own input method service, canvas keyboard view, layouts, prediction engine,
settings and gestures. Reason: a fork drags in a large legacy code base, its history and its upstream's design; a
small purpose-built code base is easier to keep fast, private and consistent with the other Cosmos apps. The only
third-party code is the swipe-decoder approach from CleverKeys (GPL-3.0, attributed in each file) and ONNX Runtime.

## No Google gesture library
Swipe typing never loads Google's closed gesture library, and Kaon gathers no gesture data. Swipe typing is Kaon's
own open-source engine (see `swipe/docs/swipe-accuracy.md`).

## Swipe engine: CleverKeys' CTC encoder + a lexicon beam search over Kaon's own dictionaries
Licence check (done from the CleverKeys repository): the code is GPL-3.0-only; its `NOTICE` says the bundled CTC
swipe encoder (`ctc_swipe_encoder.onnx`, 3 MB, sha256 `84718e6e...`) was trained from scratch by the CleverKeys
project on the FUTO swipe corpus and the How-We-Swipe corpus (both MIT) with no FUTO model weights or outputs, and
is distributed under GPL-3.0. GPL-3.0 and MIT are compatible, so Kaon reuses the encoder and ports the featuriser
and beam decoder, keeping attribution. Limits of this check: the dataset licences are CleverKeys' own statement; the
sandbox Kaon was built in could not reach huggingface.co or osf.io to confirm them. FUTO's own model weights
(non-OSI licence) are not used and nothing was copied from FUTO Keyboard. Words come from Kaon's own dictionaries, so every language with a dictionary can be swiped. The model takes key geometry as an input, so any layout with up to
64 letter keys works; a geometric (distance-based) emission model with the same decoder is the fallback if the
neural model cannot load.

## Voice: separate add-on APK, no INTERNET anywhere
The keyboard APK declares no INTERNET permission, and no RECORD_AUDIO either. Dictation runs in a separate "Kaon
Voice" add-on (whisper.cpp + Silero VAD, multilingual base model bundled in the add-on) that owns the microphone
permission, has no INTERNET permission, and only talks to a Kaon keyboard signed with the same key. Reason: the
50+ MB model costs only those who install the add-on, and the main APK stays tiny and verifiably offline. Transcript
cleanup (fillers, stutters, self-corrections, punctuation) is rules-based and lives in the keyboard; no on-device
language model, because rules fit the battery budget and are predictable.

## Releases
Every push to `main` builds minified release APKs (one per ABI plus a universal one), signs them with the repository
release key and verifies the signature against the expected certificate. A GitHub Release is published when the
version in `app/build.gradle.kts` has no release yet; versions ending in `-dev` are built and verified but not
published. The keystore is written to the runner's temp directory only and deleted at the end of the job; if the JDK
cannot load it, the release steps are skipped.
