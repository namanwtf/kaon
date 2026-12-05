# Kaon Voice: offline dictation add-on

Dictation for the Kaon keyboard is a **separate small app**, `Kaon Voice`
(`io.github.namanwtf.kaon.voice`), not part of the keyboard APK. It runs OpenAI's Whisper speech model through
[whisper.cpp](https://github.com/ggml-org/whisper.cpp) entirely on the phone.

## Why a separate add-on

* **A small keyboard APK.** The multilingual Whisper base model is about 57 MB. Bundled into the keyboard it would
  make every install many times bigger for the people who never dictate. The keyboard APK stays free of it (the
  add-on is about 60 MB on its own; the keyboard ships its own, much smaller, models and dictionaries).
* **A keyboard that is verifiably offline.** The keyboard declares neither `INTERNET` nor `RECORD_AUDIO`. CI
  (`tools/privacy_check.py`) fails the build if either appears in the keyboard APK. The add-on holds the only
  microphone permission, and CI fails if it ever declares `INTERNET` or anything but `RECORD_AUDIO`. A keyboard sees
  every keystroke including passwords; keeping the microphone and the 50 MB native model out of that process keeps
  its attack surface and its audit story small.
* **The model costs only those who want it.** People who never dictate never download, store or update it.
* **Independent lifecycle.** The model, the native library and the permission prompt can change without touching the
  keyboard, and the keyboard can ship without any of it.

The cost is one more APK to install. The keyboard handles that gracefully: `VoiceClient.isAvailable()` is false until
the add-on is installed, and `VoiceClient.installIntent()` opens the releases page.

## Architecture

```
Kaon keyboard (:app)                              Kaon Voice add-on (:voice)
 no RECORD_AUDIO, no INTERNET                      RECORD_AUDIO only, no INTERNET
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
| `:voiceclient` | Android library, no permissions | `VoiceClient` and the wire protocol (`VoiceProtocol`); the keyboard depends on it later, the add-on shares the protocol constants |
| `:voicecleanup` | pure Kotlin | written transcript clean-up (`TranscriptCleaner`), used by the add-on |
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

`:app` needs `implementation(project(":voiceclient"))` (not wired yet: the module exists so the keyboard PR can add the
one line). `:voiceclient`'s manifest only adds `<queries>` for the add-on's package names (package visibility), so
the merged keyboard manifest still has no extra permissions.

## Trust: who may talk to the service

`VoiceService` is exported (another process has to bind it) but not open. It trusts **any app signed with the same
certificate as the add-on (the Kaon release key), not only the keyboard**: another Kaon app signed with that key could
dictate through it too, and any app that is not signed with it is ignored. For **every** message it checks
`packageManager.checkSignatures(msg.sendingUid, Process.myUid()) == SIGNATURE_MATCH` and **ignores the message
without any reply** otherwise (`CALLER_REJECTED` stays in the protocol for old clients but is never sent). Never
answering an untrusted caller means a caller that sends and dies cannot cause anything, and nothing it sends reaches
the running session. The client does the mirror check before binding, and ignores events whose `sendingUid` is not
the add-on's.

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
  can never grant `RECORD_AUDIO` (or `INTERNET`) to any other APK. With `--voice` the manifest may also contain only
  the dictation service and the onboarding activity: any receiver (boot or other), provider, additional service or
  foreground-service type fails the check.
* Audio exists only in memory while a dictation runs, is never written to disk and never logged. The model output is
  returned to the keyboard and not stored.
* The microphone is opened by the session and released when it ends; the model is loaded when dictation starts and
  freed before the end event. No idle caching, no foreground service, no wake lock other than the open
  `AudioRecord`, no boot receiver, no polling, no timers while idle.
* Models are loaded from the APK (`assets/models/`) or from a file the user imported into the add-on's private
  storage. Nothing is downloaded by the app at run time.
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
