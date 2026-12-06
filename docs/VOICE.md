# Kaon Voice: offline dictation add-on

Dictation for the Kaon keyboard is a **separate small app**, `Kaon Voice`
(`io.github.namanwtf.kaon.voice`), not part of the keyboard APK. It runs OpenAI's Whisper speech model through
[whisper.cpp](https://github.com/ggml-org/whisper.cpp) entirely on the phone.

## Why a separate add-on

* **A small keyboard APK.** The multilingual Whisper base model is about 57 MB. Bundled into the keyboard it would
  make every install many times bigger for the people who never dictate. The keyboard APK stays free of it (the
  add-on is about 60 MB on its own; the keyboard ships its own, much smaller, models and dictionaries).
* **A keyboard with no microphone and almost no network.** The keyboard declares no `RECORD_AUDIO`. Since 0.1.3 it does
  declare `INTERNET`, for one thing only: the update check the user taps in Settings, Updates ([UPDATES.md](UPDATES.md)).
  CI (`tools/privacy_check.py`) fails the build if `RECORD_AUDIO` appears in the keyboard APK, or if `INTERNET` appears
  without the update-check flag. The add-on holds the only microphone permission, has **no `INTERNET`**, and CI fails if
  it ever declares `INTERNET` or anything but `RECORD_AUDIO`; so audio and dictated text cannot leave the phone from the
  add-on. A keyboard sees every keystroke including passwords; keeping the microphone and the 50 MB native model out of
  that process keeps its attack surface and its audit story small. From 0.1.6 the keyboard can download and install the
  add-on for you, on a tap in Settings, Voice typing (**Download add-on**, later **Update add-on**): the same checked
  download as the keyboard's own update ([UPDATES.md](UPDATES.md), "The Kaon Voice add-on"), with the same hosts and
  nothing else going online. The add-on stays offline; only the keyboard downloads it.
* **The model costs only those who want it.** People who never dictate never download, store or update it.
* **Independent lifecycle.** The model, the native library and the permission prompt can change without touching the
  keyboard, and the keyboard can ship without any of it.

The cost is one more APK to install. The keyboard handles that gracefully: `VoiceClient.isAvailable()` is false until
the add-on is installed, and the settings install it in-app (one tap, Android's confirmation); `VoiceClient.installIntent()`
and the screen's "Open the download page instead" link open the releases page in the browser as a fallback.

## Architecture

```
Kaon keyboard (:app)                              Kaon Voice add-on (:voice)
 no RECORD_AUDIO, INTERNET for the update               RECORD_AUDIO only, no INTERNET
 check only (docs/UPDATES.md)
 +-------------------------+   bind (Messenger)   +------------------------------------+
 | :voiceclient            | -------------------> | VoiceService                       |
 |  VoiceClient            |  START/STOP/CANCEL   |  checks caller signature           |
 |  VoiceProtocol          | <------------------- |  DictationSession                  |
 +-------------------------+  READY/PARTIAL/FINAL |   MicCapture (AudioRecord 16 kHz)  |
                              /ERROR/ENDED         |   Silero VAD  -> Endpointer        |
                                                   |   WhisperContext (whisper.cpp JNI) |
                                                   |   DictationTextCleaner             |
                                                   |     = WhisperArtifacts + TranscriptCleaner (:voicecleanup)
                                                   +------------------------------------+
```

Modules:

| Module | Kind | Role |
| --- | --- | --- |
| `:voice` | Android application | the add-on: service, onboarding screen, audio, model, JNI + whisper.cpp |
| `:voiceclient` | Android library, no permissions | `VoiceClient` and the wire protocol (`VoiceProtocol`); the keyboard depends on it, the add-on shares the protocol constants |
| `:voicecleanup` | pure Kotlin | written transcript clean-up (`TranscriptCleaner`), used by the add-on, and by the keyboard for a guard pass |
| `third_party/whisper.cpp` | git submodule | pinned to release tag **v1.9.6** |

### One dictation

1. The keyboard calls `VoiceClient.start(options, callback)`. The client checks the add-on is installed **and signed
   with the keyboard's own certificate**, binds `VoiceService` (flags `BIND_AUTO_CREATE | BIND_INCLUDE_CAPABILITIES`)
   and sends `MSG_START`.
2. The add-on opens the microphone first and reports `EVT_READY` at once. While the model loads on a second thread
   the audio is buffered, so the first words are not lost.
3. Every 128 ms of audio goes through Silero VAD (through whisper.cpp's streaming API). `Endpointer` turns the
   per-frame probabilities into "speech started" (3 frames over 0.5), "speech ended" (900 ms below 0.35), a no-speech
   timeout (8 s) and a 28 s utterance cap. About 320 ms of audio before the confirmed start is kept so the first word
   is not clipped. If the Silero model is missing or fails, a simple adaptive energy detector takes over.
4. While you speak, `EVT_PARTIAL` carries a running transcript (first after 1.2 s of speech, then about every 1.5 s,
   only if the model keeps up; one partial at a time, never queued up). Partials use a shortened encoder window
   (whisper.cpp `audio_ctx`) for speed and are less accurate than the final.
5. When speech ends (or the client sends `MSG_STOP`) the whole utterance is transcribed once more at full quality and
   passed through the cleaner: `EVT_FINAL`. Then the model is freed and `EVT_ENDED` arrives.
6. `continuous = true` keeps listening for further utterances (the model stays loaded for the duration of that
   dictation only) and ends after 6 s of silence, a stop/cancel or the `maxSeconds` cap.

### Protocol (version 1)

Client to service: `MSG_START` (replyTo + options bundle: `language` "auto" or an ISO 639-1 code, `partials`,
`continuous`, `maxSeconds` 5..300, `threads` 0 = automatic, `prompt` optional, <= 200 chars), `MSG_STOP` (finish the
current utterance now), `MSG_CANCEL` (discard), `MSG_QUERY_STATUS`.
Service to client: `EVT_READY`, `EVT_SPEECH_START`, `EVT_LEVEL` (0..1, about 8 per second, for a mic animation),
`EVT_PARTIAL`, `EVT_FINAL` (text, detected language, utterance index), `EVT_ERROR` (code, message), `EVT_ENDED`
(always last, with a reason), `EVT_STATUS`. Codes are in `VoiceProtocol.kt`, `VoiceError` and `EndReason`.

Keyboard-side use:

```kotlin
val voice = VoiceClient(this)                       // in the InputMethodService
if (!voice.isAvailable()) { startActivity(VoiceClient.installIntent()); return }
voice.start(DictationOptions(language = "auto"), object : VoiceClient.Callback {
    override fun onPartial(text: String) { currentInputConnection.setComposingText(text, 1) }
    override fun onFinal(text: String, language: String?, utterance: Int) { currentInputConnection.commitText(text, 1) }
    override fun onError(error: VoiceError, message: String?) {
        if (error == VoiceError.MIC_PERMISSION) startActivity(VoiceClient.onboardingIntent())
    }
})
```

`:app` depends on `:voiceclient` (`implementation(project(":voiceclient"))`). `:voiceclient`'s manifest only adds
`<queries>` for the add-on's package names (package visibility), so the merged keyboard manifest has no extra
permissions: `tools/privacy_check.py` still passes on the keyboard APK.

## In the keyboard

The code is in `app/.../dictation/` (`DictationController`, `DictationText`, `KaonVoiceAddon`) with the hooks in
`KaonInputMethodService`, `InputLogic`, `KeyboardView`, `SuggestionStripView` and the settings Voice screen.

**The mic key.** On the letters pages of a plain text field, a microphone key sits between the language-switch key and
the space bar (the space bar gives up the width). It exists only when the *Microphone key* switch (Settings, Voice
typing, on by default) is on **and** the add-on is installed (state is not `NOT_INSTALLED`); with no add-on the keyboard
is exactly as before. It is not shown in password, email, web-address, number or other fields that do not take free
text (`InputProfile.allowsDictation`), and the same check is repeated when a result arrives, so a dictation started in
one field is never inserted into another.

**The mic in the suggestion bar.** Since the release after 0.1.6, the microphone sits at the right end of the suggestion bar
by default (setting *Mic in the suggestion bar*, Settings, Voice typing), under the same conditions as the mic key (the
*Microphone key* switch on, the add-on installed, a field that allows dictation; one function, `voiceOffered()` in the
service, decides whether voice is offered). The bottom row's emoji key (setting *Emoji key on the bottom row*, Typing, on
by default) is separate: it is there with or without voice. It calls the same entry point (`DictationController.onMicTapped`), is drawn filled while a dictation runs
(a tap stops it, as on the key), and stays at the end of the bar while the voice status shows. In a right-to-left language
it is at the left end. With the setting off, the strip has no mic and the mic key is back on the bottom row; with *Emoji key on the bottom row*
off as well, the row is exactly the 0.1.6 one.

**Tap to start, tap to stop.** There is no push-to-talk. One tap starts a dictation (`continuous = false`, at most 60 s),
a tap while it listens stops it and transcribes what was said, a tap while it transcribes cancels it. Typing (or picking a suggestion) while it is
connecting or listening cancels it; while it is already transcribing, typing does not, so the result still arrives and
lands where the cursor is by then. Moving to another field (a restart of the same field does not count; a changed field
type or id does), hiding the keyboard or closing the input cancels it in every state.

**States.** `IDLE`, `CONNECTING`, `LISTENING` (mic key in the accent colour, a ring that follows the voice level,
partial text in the suggestion strip), `WORKING` (a spinning arc), `ERROR` (a message and, where there is one, an
action button in the strip). Errors: add-on missing (button: Get add-on, opens the release page in the browser),
signed with a different key (the same button), add-on too old, microphone permission not granted or model missing
(button: Open, starts the add-on's onboarding activity, which is where `RECORD_AUDIO` is requested: the keyboard never
asks), microphone busy, no speech heard, other failure. Transient errors clear themselves after 4 s. The screen-reader
descriptions of the key and strip follow the state, and changes are announced.

**Battery.** No polling, no timers while idle. The mic animation runs only while the state is `LISTENING` or `WORKING`,
the keyboard is visible and the system animations are enabled; it is throttled to about 30 frames per second and
stops when the window is hidden. The only timer is the 4 s one-shot that clears a transient error.

**Insertion.** Partial text is shown in the suggestion strip, not written into the field (switch *Show words while you speak* off to
hide it), so a half-recognised phrase never lands in the app. The final text goes in with one `commitText`: a pending
composing word is finished first without autocorrect, a selection is replaced, a space is added before it unless the
previous character is whitespace (or there is none), an opening bracket, a hyphen or a slash, and a space after it unless the next
character is whitespace or a closer. Nothing is sent (no Enter, no IME action). **One backspace right after a dictation
removes the whole insertion** and puts back the text it replaced, if a selection was replaced (the text comes back as plain
text with the caret after it, the selection itself is not re-created; the replaced text is kept in memory only, never
logged or stored, is not kept for selections over 4000 characters, and is forgotten by any other edit). A transcript is
inserted once: a repeated final event of the same dictation is ignored.

**Cleanup.** The add-on already runs the full `:voicecleanup` pipeline (`TranscriptCleaner`) and removes Whisper's
artefacts, so the keyboard does not do it again: `DictationText` runs only a narrow, idempotent guard pass (spacing and
Whisper artefacts, line breaks turned into spaces in single-line fields). Fillers, stutters, spoken punctuation and
capitalisation are not applied a second time.

**Learning.** Dictated words are added to the on-device user dictionary only outside incognito mode, password fields and fields that ask for no suggestions
(`TYPE_TEXT_FLAG_NO_SUGGESTIONS`), at most 60 words per dictation.

**Settings.** *Voice typing* (home screen) explains the add-on, shows its state (not installed, installed, needs setup,
signed with a different key), has *Download add-on (about 60 MB)* (one tap: the latest release is asked for, the add-on is
downloaded and verified, and Android's installer asks for confirmation; progress and Cancel are shown, and nothing is
requested before the tap), *Check for add-on update* / *Update add-on* when it is installed, a small *Open the download page
instead* link (a browser intent, no request by the keyboard) and *Open add-on setup* (the microphone step the add-on handles
itself, right after the install), plus the three switches: *Microphone key*, *Show words while you speak* and *Detect the language* (default
off: the language of the active layout is passed, which is faster and more reliable).

### Not verified on a device

There was no device, emulator or microphone while this was written. The wiring is covered by JVM and Robolectric tests
(state machine, status detection, insertion, field gating, the key and strip drawing, the settings screen) and by one
instrumented test that only needs the add-on to be absent; none of it ran against the real add-on. In particular:

* that the system lets the add-on record while bound from the input method (`BIND_INCLUDE_CAPABILITIES`, see below);
* that the add-on's onboarding activity can be started from the keyboard on every Android version (it is started with
  `NEW_TASK`; a failure is caught and shown as an error);
* how the animation feels and what it costs;
* the add-on reports no "speech ended" event, so the key goes from listening to transcribing only on the user's tap or
  when the add-on ends the session;
* the keyboard does not adjust capitalisation to the middle of a sentence: the text is inserted as the add-on cleaned it;
* the key is shown optimistically as ready until the status query returns.

## Trust: who may talk to the service

`VoiceService` is exported (another process has to bind it) but not open. It serves **the Kaon keyboard only**: a
message is acted on only if its sending uid (a) owns the keyboard package, `io.github.namanwtf.kaon` or its `.debug`
build (`getPackagesForUid(sendingUid)` contains it), **and** (b) is signed with the same certificate as the add-on
(`packageManager.checkSignatures(msg.sendingUid, Process.myUid()) == SIGNATURE_MATCH`). Any other message is
**ignored without any reply** and before its data is read (`CALLER_REJECTED` stays in the protocol for old clients but
is never sent). So another app signed with the Kaon key is not served either, which narrows what a leaked or reused
key could do, and an app that is not signed with it is ignored. Never answering an untrusted caller means a caller that
sends and dies cannot cause anything, and nothing it sends reaches the running session. The client does the mirror
check before binding, and ignores events whose `sendingUid` is not the add-on's.

The verdict for a uid is computed once (two Binder calls, `getPackagesForUid` and `checkSignatures`) and kept in memory
until the last client unbinds (at most 64 uids; the cache is cleared if a flood of distinct uids fills it), so an app
that floods the service with messages costs one map lookup per message on the main thread, not a Binder call. The
package name alone is not trusted: a rogue app cannot claim the keyboard's package because Android allows one install
per package name, and the signature check still has to match.

A signature-level custom permission on the service (`android:permission`) was considered and **not** added. It would
make Android refuse the bind itself, but the keyboard would have to declare `uses-permission` for a permission that the
add-on defines. When the keyboard is installed before the add-on (the usual order: the add-on is optional) the
permission does not exist yet and the grant depends on how the platform re-evaluates it at the add-on's install; it
cannot be verified without devices from several Android versions, and getting it wrong would silently break dictation.
It would also add a permission to the keyboard's manifest, which CI keeps to an exact list. The code-level check above
does the same job without install-order risk; its remaining cost (a Binder call per new uid) is paid once per binding.

Only the client that started the active dictation (same uid **and** same reply messenger) can stop or cancel it. If
a reply to that client cannot be delivered, or its process dies (death recipient on its reply binder), only that
session is cancelled and the microphone is released. A reply failing for any other caller never touches the session.
`VoiceClient` also sends an explicit `MSG_CANCEL` before it unbinds, so a dictation does not outlive its keyboard even
when another client keeps the service bound. A wall-clock watchdog (`maxSeconds` plus 3 s) ends a dictation whose
microphone stalls, and `cancel` unblocks a pending `AudioRecord.read`, so a stuck read cannot hold the microphone.

Consequence, by design: **a keyboard and an add-on signed with different keys do not work together.** Release
keyboard + release add-on: match (same release key, CI verifies both against the same certificate). Debug keyboard +
debug add-on built on one machine: match (same debug key). Debug keyboard + release add-on, or the reverse: no match.
Debug builds of both apps carry the `.debug` package suffix and the client looks for both package names, preferring
one whose signature matches.

## Microphone from the keyboard's process

Android (11+) silences microphone capture for apps that are not in the foreground. The add-on is not a foreground
app and, by design, runs no foreground service. The route used is the documented one: the client binds with
`Context.BIND_INCLUDE_CAPABILITIES` (API 29+; the flag is skipped below, where the restriction does not exist), which
lets the bound service inherit the *while-in-use* capabilities (microphone) of its client. The client is the input
method, which is visible while the keyboard is shown.

* Verified: the flag is passed (Robolectric tests cover the bind/message flow with a fake service, not the flag
  semantics, which Robolectric does not model); the add-on
  never opens the microphone outside a session; if the system silences capture, `AudioRecord` returns exact zeros and
  the session ends with `VoiceError.MIC_SILENCED` after 2 s instead of hanging.
* **Not verified** (no device or emulator in the sandbox): that a system input method really passes its capability
  on through this binding on every Android version, and the user-visible microphone indicator behaviour. If a device
  test shows silenced audio, the planned fallback is a transparent activity in the add-on that records while in the
  foreground and returns the text; `MIC_SILENCED` and `VoiceClient.onboardingIntent()` are the hooks for that.

## Privacy facts

* The add-on has **no `INTERNET`** permission (and none for network state), so it cannot upload audio or text.
  `tools/privacy_check.py --voice` allows `RECORD_AUDIO` and nothing else, in CI and in the release job; `--allow`
  can never grant `RECORD_AUDIO` (or `INTERNET` or `REQUEST_INSTALL_PACKAGES`) to any other APK, and `--updater` cannot be
  combined with `--voice`. With `--voice` the manifest may also contain only
  the dictation service and the onboarding activity: any receiver (boot or other), provider, additional service or
  foreground-service type fails the check.
* Audio exists only in memory while a dictation runs, is never written to disk and never logged. The model output is
  returned to the keyboard and not stored.
* The microphone is opened by the session and released when it ends; the model is loaded when dictation starts and
  freed before the end event. No idle caching, no foreground service, no wake lock other than the open
  `AudioRecord`, no boot receiver, no polling, no timers while idle.
* Models are loaded from the APK (`assets/models/`) or from a file the user imported into the add-on's private
  storage. Nothing is downloaded by the add-on at run time. (The keyboard, not the add-on, downloads the add-on's own APK
  when you tap Download add-on or Update add-on; the add-on never learns of it.)
* `allowBackup` is off.
* Native code: whisper.cpp built CPU-only, no OpenMP, no GPU backends. Without the `INTERNET` permission the system
  refuses sockets anyway; a manual check of the arm64 `libkaonwhisper.so` found no `socket`/`connect`/`getaddrinfo`/`curl`
  imports (not automated in CI).

## Models and how their hashes are pinned

Two files are bundled into the add-on and never committed to the repository:

| File | What | Size | Source |
| --- | --- | --- | --- |
| `ggml-base-q5_1.bin` | Whisper base, multilingual, 5-bit quantised | about 57 MB | `huggingface.co/ggerganov/whisper.cpp` |
| `ggml-silero-v6.2.0.bin` | Silero VAD v6.2.0 (the model whisper.cpp documents) | about 0.9 MB | `huggingface.co/ggml-org/whisper-vad` |

`tools/voice/fetch_models.sh` downloads them with `curl` into `voice/src/main/assets/models/`, refuses files smaller
than plausible (an HTML error page saved as a model), and compares the SHA-256 with `tools/voice/models.sha256`.

**Trust on first use, already done once.** The sandbox the add-on was written in cannot reach huggingface.co, so the
first CI run downloaded the files and printed their hashes (the `UNPINNED` banner and the job summary), and those
hashes were then committed to `tools/voice/models.sha256`. That makes the pins *"what CI downloaded the first time"*:
they have **not** been compared with the checksums shown on the Hugging Face file pages. **The maintainer should do
that comparison once before the first release** (the "SHA256" of the LFS file on each Hugging Face page). From now on
any other bytes fail the build. A pin can still be the literal `UNPINNED` (for example when adding a model): the script
then downloads, prints the computed hash prominently and appends it to the GitHub job summary.

* CI (`voice` job) accepts `UNPINNED` with the loud banner, so a new model can be introduced.
* The **release workflow runs the script with `--require-pinned`**, before the signing key is loaded, and ends with a
  `::error::` that lists the exact lines to paste while a pin is `UNPINNED`.
* After the build, `tools/voice/verify_apk_models.sh` hashes the `assets/models/*` entries **inside the finished
  APKs** against the pins (and rejects any other file under `assets/models/`); the release workflow requires pins, CI
  tolerates `UNPINNED`.
* `models.sha256` is also packaged into the add-on so it can recognise an imported file.
* The download uses https only (also across redirects), with connect and total timeouts and a size ceiling.
* What the onboarding screen calls "checksum matches the value recorded when this app was built" means the bundled
  model file, hashed on the device (streamed, cached per installed APK), equals the pin that ships in the same APK.
  It detects corruption; the APK signature is what protects the pair against tampering.

### Using a different model

The onboarding screen has **Import a model file...** (`ACTION_OPEN_DOCUMENT`). The chosen file is copied into private
storage while its SHA-256 is computed, its header is checked for the ggml magic, and then:

* the copy is capped at 1.6 GB and refused up front if the free space cannot hold it; a half-copied temp file is
  removed when the screen closes or the app restarts, and a new model only replaces the old one in one atomic rename;
* hash in the pin list: imported and marked verified;
* any other hash: the screen shows the full SHA-256 and asks for confirmation, so a person can compare it with the
  checksum published where they downloaded the file (for example a bigger `small` model for better Hindi).

An imported model takes precedence over the bundled one; **Remove imported model** goes back. Only whisper.cpp ggml
files work (a multilingual model is needed for anything other than English).

## Languages

The bundled model is multilingual Whisper: it recognises about 99 languages including **Hindi** (`hi`), Marathi,
Bengali, Tamil, Telugu, Urdu, Spanish, French, German, Arabic, Chinese and Japanese. `language = "auto"` lets the
model detect the language per utterance; a fixed code (`"hi"`, `"en"`) is faster and more reliable for short
phrases, so the keyboard should pass the active layout's language when it knows it.

Honest limits: the **base** model is the smallest practical size. Accuracy is clearly lower than the `small` and
`medium` models, particularly for Hindi, accented speech, noise and code-switching ("Hinglish" comes out in Devanagari
or Latin script depending on how it is spoken; whisper does not transliterate on request). The import path exists so
a larger model can be used on phones that can afford it. Measured accuracy per language: not measured.

**Voice typing on the Hinglish layout (`hi_latn_qwerty`) inserts Devanagari Hindi for now.** The layout's language is
Hindi, so the model is asked for `hi`, and it writes Hindi in Devanagari, not in the Latin letters the layout types.
Romanised dictation is not built: it would need a transliteration step after recognition (the rules of
`tools/dicts/hinglish_rules.py` go from Devanagari to Latin letters, so a first version is possible), and the choice of
spelling per word would have to be shown or learned, since Hinglish has no standard spelling. Until then, the text that
dictation inserts on that layout is Devanagari.

## Latency, memory and battery (estimates, not measured)

Nothing below was measured on a device; there was none. They are planning numbers from whisper.cpp's published
behaviour, to be replaced by measurements.

* Model load: reading about 57 MB from the APK, estimated 0.3-1 s; hidden by recording while it loads.
* Final transcript: estimated 1.5-4 s after the end of speech for a short phrase on a recent mid-range arm64 phone
  with 4 threads (the encoder pass over the 30 s window dominates and is fixed-cost); faster on flagships, slower on
  old 32-bit phones.
* Partials: estimated every 1.5-2.5 s with the shortened window.
* Memory while dictating: estimated 150-250 MB native (model plus compute buffers). Zero when idle.
* Battery: dictation is short bursts of 2-4 CPU cores for a few seconds per utterance, then nothing. There is no
  background cost between dictations. The build targets baseline ARMv8 NEON; whisper.cpp's dot-product code paths are
  not enabled, so a variant built for `armv8.2-a+dotprod` selected at run time is a known follow-up that should cut
  inference time substantially on phones from 2018 on.
* Size: add-on release APK, arm64: about 60 MB (1.8 MB code + 57 MB model + 0.9 MB VAD). Universal APK: about 65 MB.

## Building

```
tools/voice/checkout_whisper.sh                 # shallow + sparse whisper.cpp checkout (see below)
tools/voice/fetch_models.sh                     # optional locally: without it the add-on builds and shows "model missing"
./gradlew :voice:assembleDebug                  # NDK 28.0.13004108 and CMake 3.22.1 from the Android SDK
./gradlew :voice:testDebugUnitTest :voiceclient:testDebugUnitTest
```

The release workflow builds `:voice:assembleRelease` with the same keystore and environment variables as the
keyboard, verifies every APK against the release certificate, and publishes `kaon-voice-<version>-<abi>.apk` next to
the keyboard APKs. The add-on's version is `versionName` in `voice/build.gradle.kts`; bump it together with the
keyboard's when they should be released together.

### The whisper.cpp checkout

`tools/voice/checkout_whisper.sh` clones the submodule shallowly and applies a sparse checkout (`CMakeLists.txt`,
`cmake/`, `include/`, `src/`, `ggml/` without `ggml/src/ggml-virtgpu/`, which is never built). It keeps examples,
bindings, test models and unrelated upstream files out of the working tree. CI runs it instead of `submodules: true`.
Sparse-checkout settings live in the submodule's own git config, so it is per clone: run the script in every fresh clone
(a plain `git submodule update --init --depth 1 third_party/whisper.cpp` also works and builds the same library).

## Updating whisper.cpp

`git -C third_party/whisper.cpp fetch --depth 1 origin tag <tag> && git -C third_party/whisper.cpp checkout <tag>`,
commit the submodule pointer, change `whisperCppTag` in `voice/build.gradle.kts`, and re-run the `voice` job. The JNI
glue in `voice/src/main/cpp/kaon_whisper_jni.cpp` uses `whisper_full`, `whisper_init_with_params` and the streaming
`whisper_vad_*` functions. **Re-check the model loader's close behaviour on every update:** in v1.9.6
`whisper_init_with_params` closes the loader but `whisper_vad_init_with_params` never does, so the glue closes each
`AAsset` itself and hands whisper.cpp a no-op `close`.
