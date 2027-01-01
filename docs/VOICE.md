# Voice typing

Voice typing is **built into the keyboard** (since the owner's decision of 2026-12-06, [DECISIONS.md](DECISIONS.md)). It runs
OpenAI's Whisper speech model through [whisper.cpp](https://github.com/ggml-org/whisper.cpp) entirely on the phone, inside the
keyboard's own process. The model is not in the APK: it is downloaded once, on the user's tap. The older separate app, the
`Kaon Voice` add-on (`io.github.namanwtf.kaon.voice`), can still be used by people who have it until the model is
downloaded, when they choose it on the setup screen ("Use the Kaon Voice app for now"); the sections after "Built in" describe
it.

## Built in

**The mic key.** It is on the keyboard when the *Microphone key* switch is on (the default), the field takes dictation (not
in password, email, web address, number and phone fields) and the phone is one the native library is built for (arm64-v8a,
armeabi-v7a, x86_64). Nothing has to be set up first: on a fresh install the key is there and its first tap starts the setup.
This is one rule, `voiceOffered()` in `dictation/VoiceKeyboardGlue.kt`, for every place that offers dictation.

**First tap of the mic key.** If Kaon may not use the microphone yet, or the speech model is not on the phone, the strip says
so with a **Set up** button and a small Kaon screen opens at once (`ui/VoiceSetupActivity`, a card over the app being typed
in, in the user's Kaon theme): first *"To turn your speech into text, Kaon needs the microphone. It listens only while you
dictate, and what you say never leaves this phone."* with **Allow** / **Not now** (Android's dialog; when Android will not
ask again, **Open settings** opens Kaon's page in Android's settings: `MicPermissionAsk` tells that from a dialog that was
only dismissed, by whether the dialog came up at all and by the rationale before and after, and remembers a final "no" in its
own small preferences file, `kaon_voice_mic`, so the next visit opens on that step instead of an Allow that does nothing); then *"Voice typing needs a speech model of about 57 MB.
Kaon downloads it once from its release page on GitHub, checks it, and keeps it on this phone. Wi-Fi is recommended."* with
**Download** / **Cancel**, a progress bar, Cancel during the download, and the reason with **Try again** after a failure;
then "Voice typing is ready". Someone who has a trusted Kaon Voice add-on installed is also offered **Use the Kaon Voice app
for now** on the first screen they see (the microphone step, also when Android will not ask again) and on the download step;
nobody is switched to the add-on without that tap: the choice (`voice_use_addon`, also a switch in Settings, Voice typing) is
remembered until the model is downloaded, which clears it. Nothing is asked at install or when the keyboard starts. The screen is not exported, and the
keyboard starts it by a component name kept in a string resource (`VoiceSetupLauncher`, `voice_setup_component`), so the
keyboard's code never refers to the settings side that holds the download code.

**The engine.** `:voiceengine` is the add-on's engine as a library (microphone capture, Silero voice detector, endpointer,
whisper.cpp through JNI, the clean-up), used by the keyboard (`dictation/BuiltInEngine`) and by the add-on. A dictation
creates a session, the session opens the microphone and loads the model on its own thread while it already records, and when
it ends it releases the microphone and frees the model; between dictations nothing is loaded and no thread runs. The voice
detector is opened on first use, and a detector that cannot be loaded falls back to the energy detector. A model that cannot
be loaded (a damaged file, not enough memory, a missing native library) ends the dictation with "The speech model could not
be loaded. Download it again." and a Set up button, never with a crash. A native crash while the model runs (the process
dies) is remembered by the same sentinel scheme as the swipe model's (own file `kaon_voice_guard`): the sentinel is written on
the session's decode thread right before the model loads, and a first use counts as proven only when the model loaded **and**
one transcription returned; any other ending (stopped while loading, no speech, an error) clears the sentinel without proving
anything. There is one guard per process (`VoiceEngineGuard.get`), shared by the keyboard, Settings and the setup screen; the
screens only read the stored verdict (`isOff`) and never the sentinel, so a screen that resumes while the keyboard's first
dictation runs cannot take that dictation for a crash. On Android 11 and later the sentinel left by a dead process is judged
with Android's own record of how that process ended (`ProcessExits`, `getHistoricalProcessExitReasons`): only a crash (Java or
native, a fault signal such as SIGSEGV, SIGILL or SIGABRT, an ANR, a failed start) switches voice typing off; a low-memory kill,
the user swiping Kaon away or an update gives it another guarded try, but only twice in a row: the third such death during a
first use switches it off as a crash does (a phone without the memory for the model would otherwise load it and be killed for
ever), and the count starts over once a first use comes back, after Try again, and with a new release. Without a record (Android 10 and older) the sentinel
alone decides, as before. The swipe model's guard uses the same rule. After a crash the built-in engine is off on that phone: the tap uses an installed add-on if there is one; otherwise
the strip says "Voice typing stopped working on this phone, so it is off. Tap Set up to try again." and the setup screen (and
Settings, Voice typing) show **Try again**, which forgets the verdict (the next dictation is again a guarded first use; a
second crash switches it off again). An update of Kaon or of the system also clears it, as before. A new dictation is not
started while the previous one is still freeing its microphone and model ("Still finishing the last dictation"), so two
models are never in memory together.

**When the microphone stops.** A second tap (the words are written), typing, another field, the keyboard hiding, closing the
input, and the screen going off (seen by the keyboard's own root view, `View.onScreenStateChanged`: no broadcast receiver;
nothing is written then). A foldable can report its display off for a moment while it folds or unfolds, so the report is
checked once more 300 ms later and stops the dictation only if the phone is then really not interactive
(`PowerManager.isInteractive`); the screen coming back on in between, or the window going away, drops the check. A fold, an unfold or a rotation does not stop it, as in 0.1.6: the system rebuilds the keyboard's
window, the dictation keeps going in the same field and the new window shows it at once; if the system hides the keyboard
during the fold, the hide stops it like any other hide. If the microphone does not start within 5 s the dictation ends
with a message, and the add-on gets 8 s to answer (it used to wait for ever).

**Which engine.** On every tap (`chooseVoiceRoute` in `KeyboardVoiceEngine`; no disk work on the tap: whether the verified
model is there is read on a background thread when the field starts, `VoiceReadiness`; a download or removal finished in
this process, by the setup screen or Settings, is reported to it at once, so a keyboard that stayed on screen uses the new
model at its next tap; and a tap whose answer is still "missing" looks at the pin note once more, a file lookup and a read of
at most 256 bytes of the app's private storage, before it opens the setup screen): the downloaded model wins; without
it, Kaon's own setup opens (microphone, then the download), also when an add-on is installed; the add-on is used only when the
user chose "Use the Kaon Voice app for now", or when the built-in engine is off after a crash. Every failure of the add-on
(it stopped, could not be bound, could not load its model, Android silenced its microphone, or it did not answer in 8 s)
shows a message whose **Set up** button opens the built-in setup.

**The download.** `updater/.../ModelDownload.kt` (`ModelDownloader`, the only network code is still in `:updater`), driven by
`updates/SpeechModelController` on a tap in the setup screen or in Settings, Voice typing:

| File | From | Pin | Cap |
| --- | --- | --- | --- |
| `ggml-base-q5_1.bin` (about 57 MB) | `https://github.com/namanwtf/kaon/releases/download/voice-models-1/ggml-base-q5_1.bin` | `422f1ae4...8898` | 80 MB |
| `ggml-silero-v6.2.0.bin` (under 1 MB) | `https://github.com/namanwtf/kaon/releases/download/voice-models-1/ggml-silero-v6.2.0.bin` | `2aa269b7...6987` | 4 MB |

* The pins are read from `tools/voice/models.sha256` when the app is built (`BuildConfig.VOICE_SPEECH_SHA256`,
  `VOICE_VAD_SHA256`); a file without a 64-hex pin is never downloaded. A test checks the compiled pins against the file.
* Fixed links, not GitHub's API: no request for the release document (and no rate limit), and what is accepted is decided by the
  pins in the app, not by anything the release says. github.com redirects to `release-assets.githubusercontent.com` (or
  `objects.githubusercontent.com`); every hop is checked against the updater's `HostPolicy.GITHUB` (the same four hosts, HTTPS
  only, no new host), with the same generic User-Agent and no other header except `Range`.
* Each file is written as `<name>.part` in `noBackupFilesDir/voice/`, then hashed; only a file whose SHA-256 matches its pin is
  renamed (atomically, same folder) to its final name, and next to it a pin note `<name>.sha256` holds the pin it was verified
  against. A file is trusted only when its note equals the pin of the running build (a file without a note, or verified for
  another build's pin, counts as missing and is downloaded again); checking is a file lookup and a 64-byte read, never a hash
  of the whole file. A broken connection
  keeps the part and the next try asks for the rest with an HTTP range request (a server that sends the whole file instead
  starts it over, and one whose answer starts at another byte than asked deletes the part); a body without a length that ends
  before the file's known size is kept as a part and continued; a wrong hash, a file over its cap, or Cancel deletes the part. Before it starts it checks for the room
  still needed plus 50 MB.
* The release `voice-models-1` is a pre-release that is never marked latest, so the update check, which reads
  `/releases/latest`, never sees it (and would refuse a non-version tag anyway). The job `voice-models` in
  `.github/workflows/release.yml` creates it (or adds a missing file) from `tools/voice/fetch_models.sh --require-pinned` (the
  Hugging Face files are taken at pinned commits), and checks what is published against the pins. It runs on main, or on a
  manual run with its input `voice_models`; it is the only job besides the app release with write access, and an upload that
  broke off (an asset stuck in the state `starter`) stops it with the command that deletes that asset.
* **Remove speech model** in Settings, Voice typing deletes the files (after a confirmation); voice typing then asks again.

**Settings, Voice typing.** One card first, **Voice typing for your languages** (after 0.1.39; before, the speech model, the
more accurate voice and each voice pack had a card of their own): one line on what is on the phone and, while something is
missing, one recommended download with its size, "Download (57 MB)". Kaon picks per language: the voice pack where a language
has one (with **Use voice packs** on), the speech model for the languages without one; the shared files are counted once
(`VoicePlan`). *Detect the language* adds nothing to it: as in 0.1.39, a phone whose languages all have their pack is "ready"
without the speech model (a dictation is then in the keyboard's language), and the speech model stays under More voice options. While it runs: how far, with Cancel; when it stopped: why, with Try again. Once everything
is there: "Ready for Hindi. Works without the internet." with a small **Manage**. Every other choice is under **More voice
options**, folded (and opened by Manage, or by a settings search for "more accurate voice", "voice pack" or "speech model"):
the speech model (download, progress and Cancel, "On this phone, 57 MB" with **Remove**, asked first), each voice pack, the
more accurate voice and the switch **Use voice packs**, one short row each. Then a card with **Allow
microphone** while Kaon may not use it, **Voice typing stopped working** with **Try again** after a crash, the three existing
switches unchanged, the switch **Hear quieter speech** (on; see "Hearing quieter speech" below), the choice **Write Hindi voice
typing in** (*Latin letters*, the default, or *Devanagari*; it only matters on the Hinglish layout, see "Hinglish in Latin
letters"), and, below the speech model and only for people who have the add-on: while the model is not downloaded,
the switch **Use Kaon Voice for now** and the add-on's cards as in 0.1.6; once it is, a note that the add-on is no longer used with
**Uninstall Kaon Voice** (it opens the add-on's page in Android's settings, where Uninstall is: an uninstall request from the
app would need `REQUEST_DELETE_PACKAGES`). **Download add-on** is no longer offered to people who do not have it.

**Sizes.** The APK carries `libkaonwhisper.so` for each ABI it ships (the numbers per ABI are in the release notes of the
change that added it); the model is not in it.

### Hearing quieter speech

The owner, on 0.1.7: *"The voice typing works fine now but sometimes it doesn't hear my stuff unless I put phone close to
mouth."*

**Why.** The microphone is opened with Android's `VOICE_RECOGNITION` source (`audio/MicCapture.kt`). It is the source Android
documents for speech recognition, and the compatibility rules (CDD, "Capture for voice recognition") ask that it comes
without the phone's automatic gain control and noise reduction, calibrated so that a 1 kHz tone at 90 dB SPL reads RMS 2500
of 32767 (0.076, -22 dBFS). The level is the true level, then: a voice at arm's length is about 60-65 dB SPL at the phone,
which is RMS 0.002-0.005 (-54 to -46 dBFS). In 0.1.7 those samples went unchanged (`session/DictationSession.kt`, the loop) to
the voice detector, to the level meter and to Whisper:

* the energy detector (used until the Silero file loads, and when it fails) has a fixed minimum of RMS 0.01
  (`EnergyVad.MIN_THRESHOLD`), so such speech never counts as speech: the dictation ends with "no speech" after 8 s;
* Silero (the detector once the model is downloaded) was made for speech at ordinary recording levels; how it does with
  quiet speech was measured on the emulator (below);
* Whisper's input features are the log of the spectrum, clamped and shifted by fixed amounts, so a very quiet utterance is
  not just a scaled copy of a loud one for the model;
* the level meter (RMS x 6) hardly moved, so nobody could see that they were not being heard.

**What it does** (Settings, Voice typing, **Hear quieter speech**, on by default; `SessionConfig.quietSpeech`):

1. **A gain stage for each 128 ms the microphone delivers** (`audio/SpeechGain.kt`), before the detector, the level meter and
   the utterance buffer. Per 32 ms frame it keeps:
   * a noise floor: the quietest frame of the last 1.5 s (digital silence is left out);
   * a background: the level a fifth of the frames of the last 2 s stay under. A voice's pauses bring it down to the room,
     while a crowd (many people talking at once, a TV) keeps it near its own level;
   * the room's level: the average of the frames that are not clearly above the floor, and of the frames of a loud run that
     has not dipped for half a second;
   * a speech level that follows only *syllables*: runs of frames at least 10 dB above the floor and above -66 dBFS that fall
     again by 6 dB within half a second, and whose peak stands 10 dB above the background. It is the median of the last five
     syllable peaks, so one loud sound in a quiet dictation (a cough, a knock, the phone put down) does not move it, and a
     voice that changes level is followed within three syllables.

   A noise that switches on (a fan) never falls again, and a crowd's syllables never stand out of their own background, so
   neither is taken for a voice. The gain brings the speech level to -22 dBFS (the calibration tone above: how a loud, close
   voice arrives), with these limits:
   * at most x16 (+24 dB; chosen from measurements, below);
   * never so high that the room comes out above -46 dBFS (half the energy detector's minimum);
   * never so high that a frame's peak passes 0.9;
   * **never below 1**: loud, close speech passes untouched, sample for sample (tested).

   A loud run that has not dipped after 0.38 s (as long as any syllable) is held to -46 dBFS too, from that frame on, and the
   gain is down within the next four frames. So a noise that switches on just after the user spoke is lifted for about half
   a second at most; the room's level then takes over once the run is half a second old.

   The gain moves at most 6 dB per frame and is interpolated sample by sample (no zipper noise). A sample that still overshoots
   goes through a soft limiter (never over 1, never quieter than it was). There is no allocation per chunk (tested with the
   JVM's allocation counter), and the few numbers of state are gone with the dictation.
2. **Each utterance is brought to a healthy level before Whisper hears it** (`UtteranceLevel`, partials and finals, on the
   decode thread, in the copy the model gets anyway): its loudest 32 ms frame to RMS 0.25 (-12 dBFS, about the level of
   whisper.cpp's own sample recording), at most x10, the peak at most 0.9, never quieter; a buffer whose loudest frame is
   under -50 dBFS or less than 12 dB above its quietest one (noise, no words) is left alone.
3. **What the gain lifted must be the user** (`TalkerGate`, in the same file), for the energy detector and Silero alike.
   **The rule: a frame the gate does not accept counts exactly as it would with the switch off.** The gain may only add
   speech; it never takes away anything the detector would have heard without it (the fifth review found that it did: the
   gate gave the endpointer silence for lifted frames it rejected, so after a pause a user Silero could hear unaided was
   lost for the rest of the dictation). How, with one detector call per frame:
   * a frame the gain left at 1 reaches the endpointer with the detector's own probability, as in 0.1.7;
   * a lifted frame more than 12 dB under the user's level is given to the detector as the microphone delivered it, without
     the gain (the gate decides this before the detector, from the level it knows by the start of each 128 ms chunk), and
     the detector's verdict reaches the endpointer unchanged. Not in the first 256 ms after the user's last frame within
     the range: that tail, the quieter edges of their words and the short gaps between them, goes on lifted and the gate
     accepts it as theirs. A neural detector judges each frame in the light of those before it; switched frame by frame,
     the user's words were chopped into their loudest frames, and Silero on the emulator called 68 frames of the
     recording at -38 dB speech instead of 210 (110 instead of 220 at -32 dB);
   * as that tail can end an utterance a little later than without the gain, the session keeps the frames of the 128 ms
     chunk after the end for the next utterance (0.1.7 drops them): a user who starts again right then loses nothing
     (`TheGainNeverHearsLessTest` found the first word of the recording clipped by 3 frames after a babble scene). A cut
     at the maximum length trims no tail, so those frames are already in the utterance it ends: it keeps none, as 0.1.7,
     and no audio reaches the model twice;
   * a lifted frame the gate holds back while waiting for a syllable (below) counts at least as much as the quieter frame
     before it that the detector heard unaided, so a user at the very edge of the range still starts where they would
     without the gain.

   The audio Whisper gets is the same as before (the chunk after the gain). A test runs every scene below, with the
   energy detector and with a stand-in about as sensitive as Silero unaided (`TheGainNeverHearsLessTest`), and checks that
   all of the user's speech the switch off gives the model, the switch on gives it too. What the gate does with the frames
   it accepts:
   * **A start needs a syllable.** While waiting, such a frame never reaches the endpointer by itself. The gate counts the
     ones the detector calls speech, and starts the utterance once there are three of them and the gain stage has confirmed a
     syllable (it rose and fell again) within 0.64 s of them: Silero can call the first lifted word speech 0.2 s after the
     syllable before it was confirmed. A noise that switches on never falls again, so it never starts an utterance.
   * **From the phrase's first syllable.** A quiet first word comes before the gain has risen (it is what raises it), so the
     detector may only hear the next word, after a pause ("Okay ... send a message"). The gain stage reports where each
     syllable began; the gate follows the syllables back while each is within 1.28 s of the next (at most 2 s), and the
     session keeps the audio from the first one's onset, with the usual 416 ms before it. Before the dictation's first
     utterance it follows them back to the first syllable however long the pause after it (still at most 2 s), so "Okay"
     and a 1.4 s pause are kept too; later, a pause over 1.28 s begins a new phrase.
   * **Taps and knocks are not words.** A syllable shorter than 0.1 s from its onset to its fall (a tap, a knock, a click)
     counts for nothing: it does not start an utterance, it is not followed back into, and it does not set the level.
   * **Only the user's level.** The gate learns the user's level from the syllables confirmed inside their utterances. From
     then on, a frame more than 12 dB under it is not lifted for the detector: background talk, a TV or taps well under the
     user keep an utterance open or start the next one only as they would with the switch off. The one exception
     is the way back down below: a single clear voice that carries straight on from the user's last syllable, with no pause
     over 1.28 s (a pause within a phrase), is taken for the user further away.
   * **How the level is learned.** Only from syllables the gain lifted: a sound loud enough on its own (at gain 1) is judged
     by the detector as in 0.1.7 and says nothing about how quiet the user is. Never from one syllable alone: the median of
     the utterance's last three (the quieter of the first two), so a knock or a cough at the start of a dictation, or one in
     the middle, does not become the user's level (the review found that it did, and then shut the quieter user out of the
     rest of the dictation). It rises at most 3 dB per syllable and never falls during an utterance, so a murmur under it
     cannot pull the gate down and let itself in. Each utterance's own level replaces it when that utterance ends, so a user
     who moves further away between sentences (by up to 12 dB) is followed.
   * **The way back down.** Sounds under the gain's target are lifted too, so three knocks at 0.05 before the user, a dog
     barking during quiet speech, or the user's own first sentence close to the phone followed by the phone put down on
     the table (from 0.05 to 0.004), could each still set a level the user is then more than 12 dB under (the third
     review found all three locked the user out for the rest of the dictation). So three syllables more than 12 dB under
     the level bring it down to their median, mid-utterance or between utterances, when within 2 s of each other, with
     none at the level between them, each one standing at least 18 dB above its own background (the p20 of the last 2 s):
     one voice close to the microphone in a quiet room (the detector hears them without the gain, so it is not asked;
     until the round before, it had to call them speech). And they must follow on
     from the user's own last syllable: syllables of any level, none more than 1.28 s after the one before (the pause
     the gate already treats as within a phrase). While waiting,
     the utterance then starts from the first of the three. Babble or a TV 14 dB under the user stands only 10-16 dB
     above its own background (the gaps between the voices are filled by the other voices), so it does not open the way
     down and is still shut out 920 ms after the user's last word, as before. Someone else who starts talking after the
     user has paused does not follow on from them, so they are not let in either (the fourth review found that one other
     voice 14 or 18 dB under the user, from 1.5 s after them, took over the dictation: an utterance from 6.6 s to 19.9 s).

     What this leaves, measured and accepted:
     * a single clear voice more than 12 dB under the user, in a quiet room, that carries straight on from the user's last
       word (starting 1 s after it, in the test; from 1.2 s it is kept out) cannot be told from the user stepping back from
       the phone, and is heard;
     * a user who goes more than 12 dB quieter across a longer pause (1.5 s in the test) cannot be told from someone else,
       and is not lifted: heard exactly as with the switch off (Silero hears a voice at arm's length unaided; the energy
       detector does not), until they come back within 12 dB of their level;
     * a user who drops to less than about 18 dB over the room (a noisier room, or further away) is not followed either:
       their syllables do not stand clear of the room, as babble's do not;
     * a first word more than 2 s before the rest of the first phrase is not in the utterance (the gate reaches back at
       most 2 s).

**Off** gives exactly the 0.1.7 audio path: the detector and the model get the microphone's samples unchanged, and the
endpointer gets the detector's own probabilities. A test runs a whole session and compares every sample the detector and the
model were given with what the microphone delivered.

**Not changed, after measuring.** The energy detector's minimum (RMS 0.01), Silero's start threshold (0.5 over 3 frames) and
the 900 ms hangover stay as they were: with the gain stage, the measurements below start every utterance at the same point and
end it at the same pause as the loud recording, so nothing was gained by moving them. The recording's own 1.15 s pause after
"Americans" ends an utterance at every level, loud or quiet, as it did in 0.1.7: that is the hangover doing its job, not
distance.

**The audio source.** `VOICE_RECOGNITION` stays: `VOICE_COMMUNICATION` would bring the phone's call processing (echo
cancellation, noise suppression tuned for calls) and can change the audio mode and routing. The platform's
`AutomaticGainControl` effect is not enabled: on `VOICE_RECOGNITION` it is off by design, where a phone has it at all its
tuning is the maker's (for calls), and two gain loops in a row (the phone's and this one) chase each other and pump. The
software stage is the same on every phone and is tested.

**Privacy and battery.** No new permission, nothing stored or logged, nothing that runs outside a dictation. The gain stage
costs about 0.1 ms of CPU per second of audio on a desktop JVM (0.01 % of real time; a phone's core is a few times slower,
still far under 1 %).

**The add-on.** It shares `:voiceengine`, so a rebuilt add-on hears quieter speech too, on by default (it has no settings
screen). The keyboard sends its switch with the dictation's options (`quietSpeech`, a new optional key of the protocol): an
add-on that knows it follows the keyboard's switch, an older one ignores it.

**Measured on the JVM** (`QuietSpeechEvaluationTest`, energy detector and endpointer exactly as the session runs them).
whisper.cpp's `samples/jfk.wav` (11 s, "And so my fellow Americans, ask not what your country can do for you, ask what you can
do for your country.", a public domain recording; read from the submodule's git objects in the tests, never packaged) made
quieter by 0 to -44 dB, with 1 s before and 10 s after of the recording's own background. The recording is loud: its voiced
frames are at RMS 0.2-0.39, so -26 dB puts them at 0.01-0.02, -32 dB at 0.005-0.01, -38 dB at 0.0025-0.005 (a voice at arm's
length). Start: when the endpointer starts the first utterance, in ms from the first sample of the recording (its first word
begins at 320 ms; the 416 ms kept before a start reach back to it). Coverage: the share of the clearly voiced frames inside
an utterance.

| Level | added noise | 0.1.7 (off): start | utterances | coverage | on: start | utterances | coverage | highest gain |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 0 dB | none | 384 ms | 1 | 100 % | 384 ms | 1 | 100 % | x1.0 (0 dB) |
| -12 dB | none | 384 ms | 3 | 100 % | 384 ms | 3 | 100 % | x2.3 |
| -20 dB | none | 416 ms | 3 | 100 % | 416 ms | 3 | 100 % | x5.9 |
| -26 dB | none | 448 ms | 3 | 100 % | 448 ms | 3 | 100 % | x11.7 |
| -32 dB | none | never | 0 | 0 % | 736 ms | 3 | 100 % | x16 (cap) |
| -38 dB | none | never | 0 | 0 % | 736 ms | 3 | 100 % | x16 (cap) |
| -44 dB | none | never | 0 | 0 % | 768 ms | 3 | 100 % | x16 (cap) |
| 0 dB | -66 dBFS | 384 ms | 1 | 100 % | 384 ms | 1 | 100 % | x1.0 (0 dB) |
| -12 dB | -66 dBFS | 384 ms | 3 | 100 % | 384 ms | 3 | 100 % | x2.3 |
| -20 dB | -66 dBFS | 416 ms | 3 | 100 % | 416 ms | 3 | 100 % | x5.0 |
| -26 dB | -66 dBFS | 448 ms | 3 | 100 % | 448 ms | 3 | 100 % | x6.5 |
| -32 dB | -66 dBFS | never | 0 | 0 % | 736 ms | 3 | 100 % | x9.2 (room) |
| -38 dB | -66 dBFS | never | 0 | 0 % | 768 ms | 3 | 100 % | x9.9 (room) |
| -44 dB | -66 dBFS | never | 0 | 0 % | 768 ms | 3 | 100 % | x10.0 (room) |

* 0.1.7 stops hearing the recording between -26 and -32 dB: its loud frames fall under the energy detector's RMS 0.01. With
  the gain stage every level down to -44 dB starts within "And so" and puts all of the speech in an utterance.
* At 0 dB the gain stays exactly 1 and every number is the 0.1.7 one (and the samples are bit for bit the same, tested).
* "(cap)": the +24 dB limit; "(room)": held down so that the added -66 dBFS noise comes out at most at -46 dBFS.
* With a cap of +16 to +22 dB every start and coverage in this table is the same for the energy detector; Silero is what
  needs the +24 dB (see "Background sound").
* Every utterance ends where the loud recording's does (first end 2.9-3.0 s, the pause after "Americans"), so distant speech
  is not cut early and the hangover stays 900 ms. (At 0 dB the recording's tape hiss keeps the energy detector "in speech"
  through the pauses, so one long utterance: the same with and without the gain.)
* 10 s with no speech (white noise at -66 dBFS; the recording's background at 0 and -32 dB): never an utterance that 0.1.7
  did not start too; the -66 dBFS noise comes out unchanged (x1: no syllables), the -32 dB background (which has breaths in it)
  at RMS 0.0024 on average, under the -46 dBFS ceiling.

The whole session (energy detector, continuous dictation, a model that only keeps what it was given):

| Level | 0.1.7 (off): ends with | utterances | loudest frame given to the model | meter peak | on: ends with | utterances | loudest frame given to the model | meter peak |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 0 dB | done | 1 | 0.39 (-8 dBFS) | 1.00 | done | 1 | 0.39 (-8 dBFS) | 1.00 |
| -20 dB | done | 3 | 0.039 (-28 dBFS) | 0.23 | done | 3 | 0.25 (-12 dBFS) | 0.62 |
| -26 dB | done | 3 | 0.020 (-34 dBFS) | 0.11 | done | 3 | 0.25 (-12 dBFS) | 0.61 |
| -32 dB | no speech | 0 | - | 0.06 | done | 3 | 0.25 (-12 dBFS) | 0.74 |
| -38 dB | no speech | 0 | - | 0.03 | done | 3 | 0.25 (-12 dBFS) | 0.46 |

**Cost.** `SpeechGain` over the -32 dB scene: 33-93 µs of CPU per second of audio on the build machines' JVMs (under 0.01 %
of real time), the background's quantile and the median of the syllable peaks included.

#### Background sound

The review of the first version found that the gain also lifted what was not the user:
* a fan switching on just after quiet speech got the full gain for about 1.6 s;
* babble with no user started a dictation that never ended;
* babble or taps well under the user kept the utterance open.

The design answers above (the background test of a syllable, the hold of a loud run that does not dip, the room's level
from such a run, and `TalkerGate`) come from these scenes, built from the same recording and seeded noise in
`BackgroundScenes`.

**Scenes.**
* The user is the recording at -34 dB (speech at RMS 0.0043, a voice at arm's length) in a -74 dBFS room.
* Talkers are 2, 4 or 8 copies of it at even offsets.
* Taps are 4 ms clicks.
* The fan is white noise at RMS 0.003 (-50 dBFS).

**How they run.** `BackgroundSceneEvaluationTest` uses the energy detector and the endpointer as the session runs them, in a
continuous dictation. "At the review" is the gain stage as it was then (kept in the tests as `SpeechGainAtReview`, with no
gate). The user's last word ends at 10.18 s of the recording; the hangover is 0.9 s.

**Expectations.**
* No start for the crowd.
* With a user: an end within the hangover and 0.5 s of their last word (of the fan switching on, for the fan 0.5 s after),
  and nothing starting after it.
* `theWholeSessionEndsAfterTheUserWhateverFollows` runs the user scenes through the whole session too: each ends "done" with
  the recording's three utterances and no other.

| Scene | 0.1.7 (off) | on, at the review | on, now |
| --- | --- | --- | --- |
| 8 talkers at -56 dBFS (a crowd), no user | no start | no start | no start |
| 4 talkers at -56 dBFS, no user | no start | starts at 0.7 s, never ends | starts at 3.0 s, 4 utterances, the last still open at 20 s |
| 4 talkers at -56 dBFS from 1 s in, no user | no start | starts at 1.4 s, never ends | starts at 1.4 s, 4 utterances, the last still open |
| 2 talkers at -56 dBFS, no user | no start | starts at 0.4 s, never ends | starts at 0.4 s, never ends |
| one distant voice, speech at RMS 0.002 | no start | 5 utterances | 6 utterances (ends with the voice) |
| one distant voice, speech at RMS 0.001 | no start | 6 utterances | 6 utterances |
| one distant voice, speech at RMS 0.0007 | no start | 6 utterances | 6 utterances |
| one distant voice, speech at RMS 0.0005 | no start | 6 utterances | 6 utterances |
| user, then babble 14 dB under | user not heard | never ends | ends 0.89 s after the last word |
| user over babble 14 dB under from the start | user not heard | ends 2.17 s after, then 1 more start | ends 0.89 s after |
| user, then taps every 400 ms, 16 dB under | user not heard | ends 15.5 s after | ends 0.89 s after |
| user, then a fan 0.5 s after the last word | user not heard | ends 3.03 s after | ends 1.78 s after (1.28 s after the fan) |
| user, then a fan 2 s after the last word | user not heard | ends 1.72 s after, then 1 more start (the fan) | ends 0.89 s after |

("User not heard": 0.1.7 does not hear the quiet user at all; that is the point of the switch.)

**The cap, measured** with both detectors. The JVM runs the energy detector
(`theCapAndTheBackgroundTestWereChosenFromTheseNumbers`, the same scenes, both rooms of the quiet-speech table). The emulator
runs Silero (`theVoiceDetectorWithTheBoostAtEachCap`, E2E run 47770261687; the quiet-speech scene, the talkers with no user,
and one distant voice in a -74 dBFS room).

| Cap | energy: -32 / -38 / -44 dB start | energy: voice at 0.0007 / 0.0005 | Silero: -32 / -38 / -44 dB start | Silero: 4 talkers | Silero: voice at 0.0007 / 0.0005 |
| --- | --- | --- | --- | --- | --- |
| x16 (+24 dB) | 728 / 728 / 760 ms | heard / heard | 568 / 632 / 728 ms | starts at 3.2 s | heard / heard |
| x12.6 (+22 dB) | 728 / 728 / 760 ms | heard / heard in part | 568 / 696 / 1016 ms | starts at 3.2 s | heard / heard |
| x10 (+20 dB) | 728 / 728 / 760 ms | heard / no start | 568 / 1208 / 1208 ms | starts at 3.2 s | heard / heard |
| x8 (+18 dB) | 728 / 760 / 760 ms | in part / no start | 568 / 1240 / 1208 ms | no start | heard / heard |
| x6 (+16 dB) | -44 dB coverage 72-75 % | | | | |
| x4 (+12 dB) | -44 dB not heard; 4 talkers still start | | | | |

(Silero alone, without the gain, starts -38 dB at 1304 ms and -44 dB at 6296 ms.) The energy detector starts the quiet
speech equally well from x8 up and stops hearing the faintest distant voice under x12.6. Silero does not: below x16 its
probability on the quiet "And so" stays just under 0.5 (0.41-0.46 at x10, frame by frame), and the start moves from 0.6-0.7 s
to 1.2 s, the 0.5 s by which the gain stage was meant to help. Silero also hears the distant voice at every cap, so a lower
cap buys nothing against it where Silero decides (every dictation after the download). Only x8 kept Silero from starting on
the 4 talkers, at the same cost to -38 and -44 dB, and the energy detector starts on them at every cap. So the cap stays
x16, as first built. What a fan that switches on after quiet speech gets is set by the hold (0.38 s and four frames down) and the room's level,
not by the cap: `aNoiseThatSwitchesOnAfterQuietSpeechIsHeldDownWithinAFewHundredMilliseconds`.

**Releasing the gain while waiting**, if nothing starts within a few seconds at the cap, was considered. It does not apply:
the talkers that start do so within 0.4-3 s, and a crowd never lifts the gain at all.

**A syllable must stand out of the background.** Peaks 10 dB over the level a fifth of the last 2 s stay under are what
keep the 8-talker crowd at gain 1. A stricter 15 dB loses -44 dB speech with the -66 dBFS room noise entirely, and still
does not stop 4 talkers.

**Loud sounds and pauses** (the second review; `LoudSoundsAndPausesTest`, the whole session with the energy detector,
synthetic speech: syllables of a tone, the level being their loudest 32 ms, in a -74 dBFS room):

| Scene | 0.1.7 (off) | on, at the second review | on, now |
| --- | --- | --- | --- |
| a knock at 0.15, then the user at 0.02 for 9.5 s | 10.39 s to the model, 1 utterance | 2.97 s (the user shut out after 1.5 s) | 10.39 s, 1 utterance |
| a knock at 0.05, then the user at 0.008 | 10.39 s | 0.92 s (only the knock) | 10.39 s |
| a knock at 0.05 or 0.15, then the user at 0.004 | 0.92 s (only the knock) | 0.92 s | 10.39 s |
| a cough at 0.15, then the user at 0.004 | 0.92 s | 7.79 s in 2 utterances | 10.39 s, 1 utterance |
| the user at 0.004 for 10 s, a knock at 0.15 in the middle | (not heard) | 9.00 s in 2 utterances; one utterance only: 5.08 s | 10.55 s, 1 utterance |
| the user at 0.002, a cough at 0.15 in the middle | (not heard) | 8.24 s in 2 utterances; one utterance only: 4.95 s | 10.52 s, 1 utterance |
| a quiet first word (200 ms), a 0.7 s pause, the rest | (not heard) | the first word not in the utterance | all of it |

The first word was measured at 200 and 350 ms with pauses of 0.3, 0.5, 0.7, 1.1 and 1.4 s: all of it reaches the model
in each case.

The third review (sounds under the gain's target, which are lifted too, and a user who drops by 20 dB; the same test, the
whole session, `continuous` as the keyboard runs it; each against 0.1.7 with the same audio):

| Scene | 0.1.7 (off) | on, at the third review | on, now |
| --- | --- | --- | --- |
| 3 or 5 knocks at 0.02 or 0.05, then the user at 0.004 for 9.5 s | 1.56-2.33 s (the knocks) | the user shut out | 10.54-10.60 s in 2 utterances |
| 3 or 5 knocks at 0.05, then the user at 0.008 | 11.03-11.16 s, 1 utterance | (not measured) | 11.16 s, 1 utterance |
| the user at 0.004 for 10 s, 5 barks at 0.02-0.05 at 5 s | 2.33 s (the barks) | cut off after the barks | 10.48-10.51 s in 2 utterances |
| the user at 0.05 / 0.03 / 0.02 for 5 s, then 20 dB quieter mid-sentence | 5.40 s (the near half) | cut off at the drop | 9.74 s in 2 utterances |
| the same with a 1.5 s pause before the quieter half | 5.40 s | not heard after the pause | 5.40 s, as off (the fourth review, below) |
| taps (0.006, 60 ms every 400 ms) for 3 s, then the user at 0.006 for 4 s | | starts on the taps and keeps them | 4.57 s, 1 utterance, no tap in it |

The fourth review (`someoneElseWhoTalksAfterTheUserDoesNotTakeOver` and the pauses in `aUserWhoPutsThePhoneDownIsStillHeard`;
"now" is after the fifth review's rule, which changed the rows above only as shown):

| Scene | 0.1.7 (off) | on, at the fourth review | on, now |
| --- | --- | --- | --- |
| the user at 0.014 for 3.5 s, then from 5.5 s one other voice 14 or 18 dB under for 13.5 s | 3.86 s, 1 utterance | the other voice starts at 6.6 s and holds the utterance to 19.9 s | 3.99 s, 1 utterance: the other voice never starts |
| the same, the other voice starting 1.2, 1.3, 1.5 or 2.5 s after the user's last syllable | 3.86 s | | 3.99 s, 1 utterance |
| the same, the other voice starting 1.0 s after it | 3.86 s | | 18.32 s in 2 utterances: taken for the user (the limit above) |
| the user at 0.05 / 0.03 / 0.02, a 0.5 or 0.8 s pause, then 20 dB quieter | 5.40 s | (not measured) | 10.25-10.64 s in 2 utterances |
| the same with a 1.5 s pause | 5.40 s | 9.93 s in 2 utterances | 5.40 s, as off (the limit above) |

The continuity limit was first 0.8 s. The emulator's Silero run of the recording's lock-out scenes
(`theVoiceDetectorWithTheBoostAfterLoudSoundsAndADrop`) then heard only 75 % of the user after the barks and 49 % after the
drop, against 100 % with the switch off: the recording pauses for 1.1 s where the drop is, and for 0.8 s after the barks.
At 1.28 s, the pause the gate already allows within a phrase, the same scenes through the energy detector
(`theRecordingAfterLoudSoundsAndADropIsHeard`, BackgroundSceneEvaluationTest) are heard in full again: knocks then the user
100 % (off 6 %), barks during the user 100 % (off 26 %), the drop 100 % (off 49 %).

The fifth review (`afterAPauseTheGainNeverHearsLessThanWithoutIt`, the whole session; "sensitive" is the stand-in for Silero,
the energy detector's rule with a threshold of RMS 0.002 instead of 0.01): sound the gate takes for the user's level, a
pause that ends what follows on from it, then a quieter user the gate does not lift. With the sensitive detector, before
the rule, the switch on timed out where off heard the user:

| Scene | detector | off | on, now |
| --- | --- | --- | --- |
| 3 knocks at 0.03 or 0.05, 1.5 or 3 s, then the user at 0.008 or 0.012 for 8 s | sensitive | 9.90-10.03 s in 2 utterances | the same, or 10.03 s where off gives 9.90 s |
| the same | energy | 1.56 s (knocks only) at 0.008; 9.90 s at 0.012 | the same, except after knocks at 0.03: 9.96-10.06 s (lifted: within 12 dB of the knocks) |
| the user at 0.05 or 0.03 for 3.5 s, 1.5 or 2.5 s, then at 0.008 or 0.006 | sensitive | 10.03-10.92 s in 2 utterances | the same |
| the same | energy | 3.99 s (the near part) | the same |

`TheGainNeverHearsLessTest` holds the rule over 88 scenes (every scene of this section, the background scenes with a user,
the recording's lock-out scenes) with both detectors: no frame of the user's speech that off gives the model is missing
with the switch on, beyond 2 frames at an utterance's edge. In all, of the user's frames, the energy detector gives the
model 5198 with the switch off and 10510 with it on; the sensitive one 11328 and 11658. The emulator's Silero test adds the
scene "3 knocks at 0.05, 1.5 s, then the user" (-34 dB) and still requires on to hear at least what off hears.

**Longer than the model's window.** A start the gate asked for keeps up to 2 s from before it; those frames now count
towards the utterance's 28 s maximum (`Endpointer.forceStart`). A quiet first word, a 1.4 s pause, then 42 s of speech
without a pause: the first utterance was 30.37 s, over Whisper's 30 s window; now 28.45 s, with the first word in it
(`anUtteranceThatReachedBackStillFitsTheModelsWindow`).

**The remaining limit.** A few people talking near the phone, or a TV with dialogue, at about the level of the user's own
voice at arm's length, cannot be told from the user by their level. With the switch on, a dictation started with no user
can be started and held open by them, as a loud TV can without the switch. Once the user has spoken, sound more than 12 dB
under them is shut out, except a single clear voice that carries straight on from the user's last word (within about 1 s, see
"The way back down"). In a loud room with a TV, Settings, Voice typing, **Hear quieter speech** turns the boost off and
gives the 0.1.7 behaviour back.

**Measured on the emulator** (`VoiceModelOnDeviceTest`, E2E keyboard job, API 34 x86_64, run 47773538544; the real Silero
and Whisper files, the same scenes with a faint -80 dBFS noise added).

Silero alone, run over the scene in the session's 128 ms chunks from a cleared state (frames it calls speech, of about 344
voiced in the recording; its highest probability; when the endpointer would start, in ms from the first sample of the
recording):

| Level | off: speech frames | highest | start | on: speech frames | highest | start |
| --- | --- | --- | --- | --- | --- | --- |
| 0 dB | 235 | 1.000 | 408 ms | 235 | 1.000 | 408 ms |
| -12 dB | 232 | 1.000 | 408 ms | 229 | 1.000 | 408 ms |
| -20 dB | 221 | 1.000 | 536 ms | 225 | 1.000 | 536 ms |
| -26 dB | 216 | 0.999 | 536 ms | 225 | 1.000 | 536 ms |
| -32 dB | 193 | 0.980 | 600 ms | 222 | 1.000 | 568 ms |
| -38 dB | 148 | 0.824 | 1304 ms | 210 | 1.000 | 632 ms |
| -44 dB | 65 | 0.652 | 6296 ms | 201 | 1.000 | 728 ms |

Silero copes with quiet speech better than the energy detector: on its own it hears the recording down to about -32 dB and
starts late and loses words from -38 dB, where the gain stage keeps it close to the loud recording's numbers. So its start
threshold stays 0.5.

Silero with background sound (the scenes above, fewer of them; "after the last word": when the user's utterance ends):

| Scene | off (0.1.7) | on |
| --- | --- | --- |
| 8 talkers at -56 dBFS, no user | no start | no start |
| 4 talkers at -56 dBFS, no user | no start | starts at 3.2 s, 1 utterance (the remaining limit below) |
| user, then babble 14 dB under | ends 1208 ms after the last word | ends 888 ms after the last word |
| user, then a fan 2 s after | ends 1176 ms after the last word | ends 888 ms after the last word |

Whole dictations (`FileSessions` with both downloaded files, continuous, the scene fed by a fake microphone; three
utterances in each because of the recording's two long pauses; Whisper base on the emulator). The E2E job runs three: the
loud recording with the switch off (0.1.7) and the two quiet levels with it on; the off column at -26 and -32 dB is from
run 47749317800, before the background work, with the same files:

| Level | off: speech detected | word error | transcript | on: speech detected | word error | transcript |
| --- | --- | --- | --- | --- | --- | --- |
| 0 dB | yes | 0 % | And so my fellow Americans. ASK NOT! What your country can do for you, ask what you can do for your country. | (not run) | | |
| -26 dB | yes | 5 % | And so my fellow America. Ask not. What your country ... | yes | 5 % | And so my fellow America! Ask not! What your country ... |
| -32 dB | yes | 9 % | And so my fellow America. As not. What your country ... | yes | 5 % | And so my fellow America. Ask not! What your country ... |

(The word error rate ignores case and punctuation; "America" for "Americans" is Whisper base's, at every level below -20 dB.)
With Silero, which hears quieter speech than the energy detector, and Whisper, which copes with a quiet input, the emulator
shows little difference down to -32 dB: the gain stage matters most where the energy detector decides (the first dictation
after a download, before Silero loads, and whenever Silero fails) and below -32 dB, where Silero alone starts late and drops
words (the table above). **Still to check on a phone.** The emulator has no microphone: the levels a real phone's `VOICE_RECOGNITION` source
delivers at arm's length (the -32 to -46 dBFS above come from the CDD's calibration, not a measurement), Silero and Whisper
on arm64, how the meter feels when it now moves for distant speech, and whether clearing Silero's state is what ends the
"sometimes" (it would be a dictation that heard nothing although the phone was close).

### Silero started from whatever was in memory

Found while measuring the above (E2E run 47746109009): of seven whole dictations through the downloaded files, six ended
with "no speech" in 150 ms, the one at full level among them, while one (-26 dB, off) heard and transcribed everything; the
same Silero file, reset by hand, heard every level. The "the detector loads and runs" check, a 440 Hz tone that is not
speech, gives a different highest probability from load to load: 0.997 on main, 0.005 in that run, 0.022 from a cleared
state (run 47749317800, the same before and after an explicit reset).
whisper.cpp keeps Silero's LSTM state (hidden and cell) in a buffer it allocates without clearing
(`whisper_vad_init_*`, third_party/whisper.cpp src/whisper.cpp), and only clears it in `whisper_vad_detect_speech` or
`whisper_vad_reset_state`; the keyboard uses the streaming `whisper_vad_detect_speech_no_reset` and never reset it before the
first frame. So the detector began each fresh load from whatever the heap block held before: sometimes harmless, sometimes
a state that called clear speech silence until the dictation timed out. That fits "sometimes it doesn't hear my stuff"
whatever the distance, and is fixed whatever the switch says:

* `wrap_vad` (kaon_whisper_jni.cpp) clears the state right after loading; `SileroVad.load` resets it again;
* `LazyDetector` resets the detector it opens before the first frame; `DictationSession` resets its detector when the
  dictation starts.

With the switch off the detector and the model still get the microphone's samples unchanged; only the detector's own memory
now starts from zero, as whisper.cpp's non-streaming API always does. Tests: the session resets before the first frame, the
lazy detector before its first frame (JVM). An emulator check that a freshly loaded Silero gives the same probabilities as
after an explicit reset was dropped: `SileroVad.load` resets the state itself, so the two are the same call and the check
could not fail.

### Why a tap could do nothing (0.1.6, with the add-on installed)

Found by reading the code path; none of it could be reproduced on a device here. Each now ends in a message with an action:

1. A field where dictation is not allowed: `DictationController.begin()` went back to idle without a word
   (`if (!host.canDictate()) { set(DictationUi.IDLE) ... }`). Now: "Voice typing does not work in this field."
2. A binding that never connects: `bindService` returned true but `onServiceConnected` never came (a vendor "auto-start" or
   "associated launch" block for another app's service, common on Chinese ROMs and some Samsung settings, or an add-on that
   was installed and never opened). The strip stayed on "Starting the microphone..." for ever: there was no timeout. Now 8 s,
   then "Kaon Voice did not answer. Set up the built-in voice typing instead." with Set up.
3. The add-on ignores a caller it does not trust without any reply (`VoiceService.handle`: `if (!mayTalk(msg.sendingUid))
   return`): a failed `getPackagesForUid` / `checkSignatures` gave the same endless "Starting". Covered by the same timeout.
4. An add-on installed from the 0.1.6 settings and never opened has no microphone permission; its Open button starts another
   app's activity from the keyboard, which Android may refuse. Built in, the permission is Kaon's own and asked by Kaon's screen.
5. A native library or model that cannot be loaded throws an `Error` (`UnsatisfiedLinkError`, `OutOfMemoryError`), which the
   add-on's `catch (e: Exception)` and its decode thread did not catch: the add-on process died, and the keyboard showed only
   "Dictation did not work". The engine now catches `Throwable` at the model load (built in and in the add-on).
6. The microphone capability passed by `BIND_INCLUDE_CAPABILITIES` from the input method to another app's service has never
   been verified on Android 14 to 16; silenced audio ended after 2 s with "Android blocked the microphone here". Built in, the
   input method records itself, the way other keyboards do.
7. While the emoji search is open the mic does nothing on purpose (`onMic`: the keys type into the search). Unchanged.

## Why it was a separate add-on (until 2026-12-06)

* **A small keyboard APK.** The multilingual Whisper base model is about 57 MB. Bundled into the keyboard it would
  make every install many times bigger for the people who never dictate. The keyboard APK stays free of it (the
  add-on is about 60 MB on its own; the keyboard ships its own, much smaller, models and dictionaries).
* **A keyboard with no microphone and almost no network.** (No longer: the keyboard holds `RECORD_AUDIO` since 2026-12-06.)
  The keyboard declared no `RECORD_AUDIO`. Since 0.1.3 it does
  declare `INTERNET`, for one thing only: the update check the user taps in Settings, Updates ([UPDATES.md](UPDATES.md)).
  CI (`tools/privacy_check.py`) failed the build if `RECORD_AUDIO` appeared in the keyboard APK (now allowed, with no
  foreground service or other background permission), or if `INTERNET` appears without the update-check flag. The add-on holds the only microphone permission, has **no `INTERNET`**, and CI fails if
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
   is not clipped. If the Silero model is missing or fails, a simple adaptive energy detector takes over. With "Hear
   quieter speech" (on by default) the audio first goes through a small gain stage, and each utterance is brought to a
   healthy level before the model hears it ("Hearing quieter speech" above).
4. While you speak, `EVT_PARTIAL` carries a running transcript (first after 1.2 s of speech, then about every 1.5 s,
   only if the model keeps up; one partial at a time, never queued up). Partials use a shortened encoder window
   (whisper.cpp `audio_ctx`) for speed and are less accurate than the final. With *Show words as I speak* (built-in
   engine, `SessionConfig.live`) they are made from new speech instead of the clock: see "Words as you speak" below.
5. When speech ends (or the client sends `MSG_STOP`) the whole utterance is transcribed once more at full quality and
   passed through the cleaner: `EVT_FINAL`. Then the model is freed and `EVT_ENDED` arrives.
6. `continuous = true` keeps listening for further utterances (the model stays loaded for the duration of that
   dictation only) and ends after 6 s of silence, a stop/cancel or the `maxSeconds` cap.

### Protocol (version 1)

Client to service: `MSG_START` (replyTo + options bundle: `language` "auto" or an ISO 639-1 code, `partials`,
`continuous`, `maxSeconds` 5..300, `threads` 0 = automatic, `prompt` optional, <= 200 chars, `quietSpeech` optional, missing
means true: "Hear quieter speech", see "Built in"; `textLanguage` optional: the language the clean-up treats the text as when it
differs from the one the model was asked for, for example `hinglish` while the model is asked for `en`; a value that does not
match `^[a-z]{2,8}(-[a-z]{2,4})?$` (2 to 8 lower-case letters, optionally a hyphen and 2 to 4 more) is ignored, and missing
means the model's language, as before), `MSG_STOP` (finish the
current utterance now), `MSG_CANCEL` (discard), `MSG_QUERY_STATUS`.
**Which add-on reads `textLanguage`.** An add-on that does not know an option ignores it, so for `textLanguage` the keyboard
asks first: the add-on's service carries `<meta-data android:name="io.github.namanwtf.kaon.voice.TEXT_LANGUAGE"
android:value="true"/>` (`VoiceProtocol.META_TEXT_LANGUAGE`, in `voice/src/main/AndroidManifest.xml`), and the keyboard reads it
from the package manager before a dictation (`VoiceClient.readsTextLanguage`; no round trip, no new message, the protocol
version stays 1). The add-on of 0.1.13 and older has no such entry, so on the Hinglish layout it is sent exactly 0.1.13's
request; the built-in engine always reads it.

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
typing, on by default) is on **and** voice typing is usable: the speech model is downloaded, or the add-on is installed
(state is not `NOT_INSTALLED`); with neither the keyboard is exactly as before. It is not shown in password, email, web-address, number or other fields that do not take free
text (`InputProfile.allowsDictation`), and the same check is repeated when a result arrives, so a dictation started in
one field is never inserted into another.

**The mic in the suggestion bar.** Since the release after 0.1.6, the microphone sits at the right end of the suggestion bar
by default (setting *Mic in the suggestion bar*, Settings, Voice typing), under the same conditions as the mic key (the
*Microphone key* switch on, a field that allows dictation, a phone the native library is built for; the one rule,
`voiceOffered()` in `dictation/VoiceKeyboardGlue.kt`, decides for both). Its first tap, like the key's, opens the setup
while the microphone or the speech model is missing. The bottom row's emoji key (setting *Emoji key on the bottom row*, Typing, on
by default) is separate: it is there with or without voice. It calls the same entry point (`DictationController.onMicTapped`), is drawn filled while a dictation runs
(a tap stops it, as on the key), and stays at the end of the bar while the voice status shows. In a right-to-left language
it is at the left end. With the setting off, the strip has no mic and the mic key is back on the bottom row; with *Emoji key on the bottom row*
off as well, the row is exactly the 0.1.6 one.

**Tap to start, tap to stop.** There is no push-to-talk. One tap starts a dictation (`continuous = false`, at most 60 s),
a tap while it listens stops it and transcribes what was said, a tap while it transcribes cancels it. Typing (or picking a suggestion) while it is
connecting or listening cancels it; while it is already transcribing, typing does not, so the result still arrives and
lands where the cursor is by then. Moving to another field (a restart of the same field does not count; a changed field
type or id does), hiding the keyboard or closing the input cancels it in every state, unless *Keep what I said if dictation
is interrupted* is on (the default after 0.1.32; see "While dictating" below): then what was heard is kept, and written or
offered as that section says.

### While dictating (after 0.1.32)

The owner's report: while speaking there was no clear "recording" state on the suggestion bar's mic and no stop button, and
the screen could turn off mid-sentence, after which everything said was gone. Three switches on Settings, Voice typing, after
*Detect the language*, all on by default; each one off is exactly 0.1.32.

| Setting | Key | Default | On | Off (0.1.32) |
|---|---|---|---|---|
| Show a stop button while dictating | `voice_stop_button` | on | starting and recording: the strip's mic is a stop button (a rounded square on the accent circle) with a soft disc and a thin ring around it that grow with the voice level; writing the text: a turning ring, a tap cancels; the mic key shows a stop square instead of the microphone (its halo unchanged) | the strip's mic is only drawn filled, the key shows the microphone |
| Keep the screen on while dictating | `voice_keep_screen_on` | on | `FLAG_KEEP_SCREEN_ON` on the keyboard's window while the phase is `CONNECTING`, `LISTENING` or `WORKING` and the keyboard is on screen | the screen turns off when the phone's timeout says |
| Keep what I said if dictation is interrupted | `voice_keep_interrupted` | on | the words heard before the screen went off, the keyboard hid or the field was left still become text: written by themselves only into the very same, untouched field, otherwise offered on the strip ("Insert what you said") in the same app for 5 minutes | everything heard is thrown away |

**The stop button.** Drawn in code (`SuggestionStripView.drawStopButton`, `KeyboardView.drawStopGlyph`): no new image, font or
library, so the APK does not grow. Screen readers say "Stop dictating" while it starts or records and "Cancel dictation" while
the text is written (`key_mic_stop`, `key_mic_cancel`, as the key already did). The ring follows the same level the key's halo
gets (`DictationHost.onLevel` goes to both). It animates only with the switch on, while recording or writing, while the strip
is on screen in a visible window, and when animations are allowed: about 30 frames a second (`postOnAnimationDelayed`, 33 ms),
nothing at all otherwise. Through silence the ring is at rest: once the level and the ring are both under 0.01 the frames
stop, and only a level above that starts them again (the reports of silence the engine keeps sending do not); with the switch
on, the mic key's halo does the same (its picture is unchanged, it only stops redrawing a halo that does not move). With the
switch off the halo's frames are those of 0.1.32, frame for frame. The turning ring while the
text is written keeps turning. With Android's "Remove animations" (`ValueAnimator.areAnimatorsEnabled()` false) or the lighter
keyboard it is a still stop button, and a still ring with a small microphone while the text is written. It is mirrored with
the row in right-to-left languages and uses the theme's accent colours, so every theme, light or dark, draws it.
`StopButtonTest` holds all of this, and that with the switch off the strip and the key are pixel for pixel the 0.1.32 pictures.

**The screen.** A window flag, not a wake lock: no permission (the manifest still has no `WAKE_LOCK`, `tools/privacy_check.py`
and `BackgroundFactsTest` hold that), Android drops it with the window, and once the screen is off it keeps nothing awake.
Set only while a dictation starts, records or turns the speech into text and the input view is started; cleared at once when
the phase leaves those states, when the input view finishes or hides, and when the keyboard ends (`onDestroy`). A dictation is
bounded anyway (at most 60 s of recording, a "did not answer" limit of 5 s built in or 8 s for the add-on while starting, the
engine's own 2 minute limit for the last transcription), and the flag has its own cap of 3 minutes per dictation
(`KaonInputMethodService.KEEP_SCREEN_MAX_MS`), counted from the tap: a keyboard hidden and shown again, or a field restarted
in place, does not start the count again. With the switch off not even that timer is posted. So a stuck engine cannot hold the screen on. The settings' "What Kaon does in the
background" page says so next to "No wake locks".

**An interruption: what 0.1.32 did.** The screen going off (`BigScreenFrame.onScreenOff`, confirmed 300 ms later), the
keyboard hiding (`onWindowHidden`) and the field finishing (`onFinishInputView(finishingInput = true)`, also an app switch or
another field) all called `DictationController.cancel()`: the engine was released at once, the session's events were dropped
and the partial text on the strip went with it. Nothing heard was ever written. That is the "everything goes away".

**With *Keep what I said if dictation is interrupted*.** The same three moments call `interruptDictation()`:

* starting (nothing recorded yet), a problem shown, or idle: cancelled, as before;
* recording: the microphone stops at once, as on a tap (`engine.stop()`: the built-in session finishes the utterance and
  releases the microphone within one audio chunk; the add-on is sent `MSG_STOP`), and the speech heard so far is turned into
  text out of sight (`DictationController.interrupt()`, `finishingInBackground`); writing the text already: it goes on, out of
  sight. Where it happened is noted (`HeldDictation`, memory only): the input connection, the number of edits the keyboard
  had made (`InputLogic.edits`), the selection, the app's package, its user id (`getCurrentInputBinding().uid`, read when that
  field's input view started, together with its `EditorInfo`, so another app bound meanwhile, as in split screen, cannot lend
  its id; a work-profile copy of the app has another one), and whether the field was **private**: incognito (the app's
  `IME_FLAG_NO_PERSONALIZED_LEARNING`, or Kaon's incognito switch when the dictation started or at the interruption),
  no suggestions, or a field that takes no dictation. The connection itself is let go of as soon as the words can no longer
  be written by themselves (that input finished, or the keyboard edited since);
* while it finishes, a keyboard on screen says so on the strip: "Finishing what you said…". A tap on the mic then does not
  throw the words away: the strip asks, "Still finishing what you said.", with "Drop it, start again" (drops them and starts a
  new dictation) and an x, "Wait for it" (back to waiting);
* the final text goes to `DictationHost.insertInterrupted`, and is **written by itself only** when all of this holds
  (`heldUntouched`): the keyboard is on screen on the very same input connection the dictation was interrupted on (that input
  has not finished since: `onFinishInput` or `onFinishInputView(finishingInput = true)` ends it), the keyboard has made no
  edit since, and the selection is where it was. That covers the screen going off and on with the keyboard up, the keyboard
  hidden and shown again in the field it was in, and the text arriving while the keyboard is still there. Typing in the field
  meanwhile, or a selection moved, means it is not written over. Words from a private field written back this way are never
  learned, even if Kaon's incognito switch was turned off meanwhile (`insertDictation(learn = false)`);
* words from a **private** field are never offered anywhere else, not even in another connection of the same field: once they
  can no longer be written by themselves they are dropped, and the strip says so for 4 seconds, "What you said in a private
  field was dropped: it goes back only into that field." (the next time the keyboard is shown, if it is away);
* **every other case** (another input connection, even one that looks the same in every way, such as another chat's empty
  message box of the same app): never written unasked. The strip offers it instead: the start of the words in quotes, a pill
  "Insert what you said" (a tap writes them where the cursor is, with `InputLogic.insertDictation`, as any dictation) and an x,
  "Drop what you said". The offer is shown only for words from a field that was not private, in a field of the same app and
  the same user (both user ids known and equal: an unknown one is never taken for the same), that dictation may write in and
  that learns: never a password, incognito (the app's flag or Kaon's switch) or no-suggestions field, never before the first
  unlock, and never over the lock screen (`KeyguardManager.isKeyguardLocked` or `isDeviceLocked`). The screen going off takes
  it off the strip at once, so no preview stays drawn behind the lock screen; it comes back when a field starts or the
  keyboard is shown again once the phone is unlocked. Typing puts the offer away until a field starts again. TalkBack is told when the offer appears ("What you said is ready: ...") and when words are written by
  themselves ("Inserted what you said.");
* the words wait at most 5 minutes (`HELD_KEEP_MS`). Then they are dropped and the strip says so for 4 seconds, "What you said
  was dropped after 5 minutes." (at once if the keyboard is up, otherwise the next time it is shown): never silently. One
  interrupted dictation is kept at a time. An engine that never ends is given up after the engine's own limit for the last
  transcription (`DictationEngine.finishTimeoutMs`, the voice session's `finishTimeoutMs`, 120 s) and 10 s more
  (`DictationController.backgroundMaxMs()`), so it is never cut short before the engine itself would give up.

`VoiceWhileDictatingServiceTest` (the service with a fake add-on) and `DictationControllerTest` cover the screen flag set and
cleared and its count per dictation, the hide, the screen going off, another field, two empty look-alike fields of one app,
typing before a late final, a moved selection, another app, another or an unknown user id, words from an incognito or
no-suggestions field or spoken with Kaon's incognito switch on, a password, incognito and no-suggestions field, the screen
going off with an offer shown, the lock screen,
`becomeUnlocked` with words waiting, the offer's pill and x, the question while finishing, the five minutes and their notice,
learning, and each switch off being 0.1.32.

**Only a real phone can confirm:** that Android honours `FLAG_KEEP_SCREEN_ON` on the input method's window on every vendor
build (it is an ordinary window flag, and the IME window is a visible window, but a ROM could ignore it); what a given phone
does on the power button (whether the keyboard is first told the screen is off, hidden, or the input finished, and whether
Android gives the keyboard the same input connection back after unlocking, which decides between the words written by
themselves and the offer); that the
microphone is not silenced by Android before the stop arrives once the screen is off; how the ring looks and feels at 30 frames
a second and what it costs.

**States.** `IDLE`, `CONNECTING`, `LISTENING` (mic key in the accent colour, a ring that follows the voice level,
partial text in the suggestion strip), `WORKING` (a spinning arc), `ERROR` (a message and, where there is one, an
action button in the strip). Errors: add-on missing (button: Get add-on, opens the release page in the browser),
signed with a different key (the same button), add-on too old, microphone permission not granted or model missing
(button: Open, starts the add-on's onboarding activity, which is where the add-on's `RECORD_AUDIO` is requested; built in,
Kaon's own setup screen asks for Kaon's), microphone busy, no speech heard, other failure. Transient errors clear themselves after 4 s. The screen-reader
descriptions of the key and strip follow the state, and changes are announced.

**Battery.** No polling, no timers while idle (the only other timer is the one-shot "did not answer" timeout while a
dictation starts, cancelled as soon as it records or ends). The mic animation runs only while the state is `LISTENING` or `WORKING`,
the keyboard is visible and the system animations are enabled; it is throttled to about 30 frames per second and
stops when the window is hidden. The only timer is the 4 s one-shot that clears a transient error.

**Insertion.** Partial text is shown in the suggestion strip (switch *Show words while you speak* off to hide it), or, with
*Show words as I speak* (after 0.1.36, on by default), in the field as underlined composing text that the final text replaces
(see "Words as you speak" below); in incognito and no-suggestion fields it stays on the strip. Never is a half-recognised
phrase committed to the app: composing text the final does not replace is taken out again. The final text goes in with one `commitText`: a pending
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

**Settings (the add-on's cards, as in 0.1.6; shown now only to people who have the add-on, see "Built in").** *Voice typing* (home screen) explains the add-on, shows its state (not installed, installed, needs setup,
signed with a different key), has *Download add-on (about 60 MB)* (one tap: the latest release is asked for, the add-on is
downloaded and verified, and Android's installer asks for confirmation; progress and Cancel are shown, and nothing is
requested before the tap), *Check for add-on update* / *Update add-on* when it is installed, a small *Open the download page
instead* link (a browser intent, no request by the keyboard) and *Open add-on setup* (the microphone step the add-on handles
itself, right after the install), plus the three switches: *Microphone key*, *Show words while you speak* and *Detect the language* (default
off: the language of the active layout is passed, which is faster and more reliable).

### Words as you speak (after 0.1.36)

*Show words as I speak* (Settings, Voice typing, right under *Show words while you speak*; key `voice_live_in_text`, on by
default) puts the words heard so far into the field while you talk, the way Gboard does, instead of on the suggestion strip;
when you stop, the final, tidied text takes their place. Off, voice typing is exactly 0.1.36's: the words heard so far on the
strip, made every 1.5 s of audio by re-hearing the whole utterance.

**What 0.1.36 already did.** 0.1.36 was not "record, then transcribe": *Show words while you speak* was on by default and the
session re-decoded the whole utterance (silence at its end included) after 1.2 s and then after every further 1.5 s of audio,
whenever the model was free, and showed the result on the strip. That is today's cost baseline below.

**How it works.**

* *Previews come from speech, not from the clock.* The capture thread counts the detector's speech frames inside the
  utterance (`DictationSession`, `SessionConfig.live`): the first preview after 0.8 s of speech, then one per further 1 s of
  speech (`liveFirstMs`, `liveStepMs`). Silent frames count nothing, so a pause, the 900 ms that end an utterance, and the
  time before the first word never cause a decode. One preview at a time, never queued: while one runs, speech only adds up.
* *Each preview hears only the current stretch.* After a pause of 256 ms inside an utterance whose current stretch is at least
  4 s long, the stretch ends there: its text is kept, and the following previews hear only what came after (`liveSettleMs`,
  `livePauseMs`). If nothing was said since the last preview, that preview's text is kept without decoding again. So a
  preview costs about the same however long you talk, where 0.1.36's grew with the utterance.
* *A short window.* A preview gets an encoder window of 50 frames a second of its audio plus 100 (at least 384 of the
  full 1500; `liveWindowHeadroom`, `liveMinWindow`), greedy decoding without fallback, at most 2 threads, and at most 30
  text tokens a second plus 32 (`WhisperContext.previewTokens`, so a decoder that starts repeating itself stops early).
* *Low priority.* The decode thread drops to Java priority 4 (Android's background nice level 10) for a preview and is
  back at normal priority for the final pass, so a preview never slows the keyboard, the app or the final.
* *The final is untouched.* When the utterance ends, the whole of it is transcribed exactly as in 0.1.36 (full window,
  temperature fallback, normal priority) and cleaned by the same cleaner (Hinglish, spoken punctuation, Hindi script and
  every other rule). A running preview is aborted for it.
* *In the field.* `DictationController` passes each preview through the layout's style as a final would be (so the
  Hinglish layout's prompt echo never shows) and `InputLogic.showDictationPreview` writes it as composing text where
  `insertDictation` would put the final: the first preview finishes the word being typed (as typed, never corrected), takes a
  selection out (kept in memory to be put back), and gets the same leading space the final would. `insertDictation` then
  replaces the composing text with the final text in one batch, so the result, its spacing and the one-backspace undo are the
  same as without previews (`InputLogicDictationPreviewTest` compares the two). Previews are never learned.
* *Taken out again.* A cancel, a dictation that hears nothing or whose text is dropped, an error, typing (the key goes where
  the words were), leaving the field, the keyboard hiding and the screen going off take the words out
  (`InputLogic.endDictationPreview`): the space added after a finished word goes, a replaced selection comes back, and the
  field is as it was. When *Keep what I said if dictation is interrupted* holds a dictation, the words come out first, and
  the field is noted as they leave it, so the held final still finds it untouched.
* *Where it stays on the strip.* Incognito fields, fields that ask for no suggestions and incognito forced in Settings keep
  the words on the strip, as in 0.1.36, so a private app never sees interim text. With the Kaon Voice add-on, its partials
  (still 0.1.36's, made by the add-on) are shown in the field the same way.

**What it costs (measured).** `LiveTextCostBench` (voiceengine tests, opt-in: `-Pkaon.voiceBench=DIR`) dictates recordings
through the real `DictationSession` with the real whisper.cpp (v1.9.6, the submodule's commit, built for the host by the
same JNI file), Silero v6.2.0 and `ggml-base-q5_1.bin`, the audio played in real time, 2 model threads, and times the
process's CPU around every model call. 15 recordings, 96.5 s in all: 10 English and 4 Hindi sentences of 0.9 to 15 s
spoken by espeak-ng, and whisper.cpp's `jfk.wav` (the keyboard ends that one at its first long pause, as on a phone). An
x86-64 computer shared with other work, so the absolute numbers are this computer's, not a phone's; the ratios are what
carries over.

| per minute of speech | model calls for previews | preview CPU | final CPU | all model CPU | vs. no previews | vs. 0.1.36 |
| --- | --- | --- | --- | --- | --- | --- |
| no previews (*Show words while you speak* off) | 0 | 0 s | 41.3 s | 41.3 s | | -55% |
| 0.1.36 (strip, every 1.5 s of audio) | 34.8 | 48.6 s | 42.5 s | 91.1 s | +120% | |
| *Show words as I speak* | 42.9 | 52.4 s | 40.8 s | 93.2 s | +125% | **+2%** |

* A second run of all 15 recordings, with the preview's token limit at 10 a second plus 16 (the shipped one is looser, 30
  plus 32, which only matters when the decoder repeats itself), gave 39.3 / 86.5 / 90.0 s: +4% over 0.1.36, +129% over no
  previews, and again the same final texts.
* Against today's behaviour (0.1.36, whose words while speaking were already on by default) the extra CPU is 2-4%,
  well under the 35% that was the bar for turning it on by default, so it is on. Turning off *Show words while you speak*
  saves more than half of all the model's work, as it did in 0.1.36; that switch's description says so ("Switch it off to save
  battery: voice typing does about half as much work without it").
* The first words appear about 1.5 s after you start speaking (median 1.48 s and 1.46 s in the two runs; 0.1.36: 1.43 s and
  1.26 s), then about every second of speech while the model keeps up.
* The final text was the same, character for character, with and without previews for all 15 recordings, English and Hindi.
* Shorter windows were tried (second run): headroom 64 and minimum 128 saves 21% of the preview CPU (5% under 0.1.36 in all),
  headroom 32 and minimum 64 saves 26% (10% under), and the 64/128 window with a preview per 1.5 s of speech 38% (16% under);
  but on the shortest stretches the model then repeats itself ("Can you send me the done? Can you send me the done? ..."),
  which in the field is worse than a later word, so the 384 minimum and the 1 s step stay.
* **Battery, estimated from these numbers.** A phone's cores are slower than this computer's, so take about twice the CPU
  seconds at about 1 W per busy core. *Show words as I speak* over 0.1.36: about 4-7 CPU-s, about 4-7 J or 0.3-0.5 mAh per minute
  of speech (at 3.85 V). Previews at all, over none: about 100 CPU-s, about 100 J or 7 mAh per minute of speech, about 0.15% of a
  5000 mAh battery. Between dictations nothing runs either way: no thread, no timer, no model in memory.

**Limits.**

* An app sees the words as composing text, as it sees a word being typed: a search box that searches as you type searches
  for the interim words too. An app that commits composing text by itself (some do when the focus or the selection changes
  under them) keeps the interim words; the final text then goes after them.
* A preview is less accurate than the final (a quarter of the encoder window, no fallback): words change while you speak,
  and the last word is often cut. The tidying (capitals, punctuation, Hinglish spelling) is done on the previews as well, but
  only the final is complete.
* Not verified on a phone: there was none. The cost was measured on a computer, the field behaviour in Robolectric
  (`VoiceWhileDictatingServiceTest`).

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

* Built in: the keyboard holds `RECORD_AUDIO` and uses it only in a dictation the user started, with the keyboard on screen.
  `tools/privacy_check.py` allows it for the keyboard and still fails any foreground service (any type), `SYSTEM_ALERT_WINDOW`,
  `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` or other new permission, and an exported setup screen. Audio is never written to disk
  or logged; the model file is the only thing downloaded, once, on a tap.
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
`medium` models, particularly for Hindi, accented speech, noise and code-switching (asked for `hi`, base mostly writes Urdu
script; see "Hinglish in Latin letters" for how the Hinglish layout asks for Latin letters instead). The import path exists so
a larger model can be used on phones that can afford it. Measured accuracy per language, Whisper base and small next to
TinyASR: "Voice packs" below, where a language whose voice pack is on the phone is dictated with TinyASR.

### Hinglish in Latin letters

**What happens.** On the Hinglish layout (`hi_latn_qwerty`), voice typing writes Hindi in Latin letters, as people type it in
chat ("kal milte hain"), and keeps English words in English ("meeting", "office"). Settings, Voice typing, **Write Hindi voice
typing in**: *Latin letters* (the default) or *Devanagari*. Key `voice_hindi_script`, values `latin` / `devanagari`
(`KaonPrefs.voiceHindiLatin`). *Devanagari* gives back exactly what 0.1.13 did. Every other layout is unchanged whatever the
choice: the keyboard only changes anything when the active layout's language is Hindi and its script is Latin
(`HinglishVoice.isHinglish`). The Hindi (Devanagari) layout still dictates with `hi`. So does the layout Hindi (Latin → देवनागरी)
(`hi_translit_qwerty`): its keys are Latin but it writes Devanagari, so the keyboard passes its script as Devanagari to the
style and voice typing there writes Devanagari whatever this choice (`HindiTransliterationTest`, docs/MULTILANGUAGE.md).

**How.** `app/.../dictation/HinglishVoice.kt` gives the dictation a style (`DictationStyle`), taken once when the dictation
starts (`DictationController.begin`). The plain style changes nothing. The Latin style does two things:

1. **It asks the model for Latin letters.** It sends `language = "en"` with a short romanised Hinglish prompt
   (`HinglishVoice.PROMPT`: "yeh Hindi aur English mein likha hai, jaise chat mein likhte hain. Hindi ke words Roman
   spelling mein, English ke words English spelling mein.") and asks the clean-up to treat the text as Hinglish (`textLanguage = "hinglish"`, which is English and Hindi
   fillers together). Whisper writes text in the language it is told; told English and given a romanised example, base mostly
   writes what it hears in Latin letters instead of translating it. This happens only when the engine in use reads
   `textLanguage` (`DictationEngine.readsTextLanguage`): the built-in engine always, the Kaon Voice add-on only when its
   service declares it (see "Protocol"). The add-on of 0.1.13 ignores `textLanguage` and would clean the English-tagged text
   as English, without its Hindi clean-up, so it gets 0.1.13's request (`hi`, no prompt) and only step 2 applies.
2. **It romanises whatever Devanagari is still there** (`voicecleanup/.../HinglishRomaniser.kt`). Each Devanagari word is looked
   up in `assets/voice/hi-latn-voice.tsv` (7,545 words, 205 KB, about 75 KB gzipped in the APK), the spelling the Hinglish
   dictionary prefers for that word, stored only where it differs from the rules; any other word is spelled by
   `DevanagariRules`, a Kotlin port of `tools/dicts/hinglish_rules.py` (the same rules that built the dictionary; a test checks
   the port against the Python's first choice for all 23,814 words of the dictionary's Hindi list, the table's words
   included). The danda becomes a full stop on the word before it (none after "?" or "!"), with a space after it when a word or an opening quote follows; Devanagari
   digits become 0-9; a Devanagari word glued to a Latin word or a number ("meetingमें", "5बजे") becomes two words; joiners, Vedic signs
   (U+1CD0-1CFF) and Devanagari Extended signs (U+A8E0-A8FF) are left out of a word's spelling, ॲ is read as अ and ऀ as ँ.
   Text without Devanagari is returned as it is, and so are other scripts: **Urdu (Perso-Arabic) letters, which base writes
   for Hindi speech asked for `hi` (with *Detect the language*, or with the add-on of 0.1.13), are left as they are**. The
   table is read once, on the `kaon-voice-io` executor (`VoiceReadiness.IO`), the first time a Hinglish dictation starts;
   until it is read, and if it cannot be read, the rules alone are used.
3. **It drops the prompt coming back.** On noise, a cough or silence Whisper can write its prompt again instead of what was
   said, usually its last sentence. In a dictation that sent the prompt (not with *Detect the language*, not with the add-on
   of 0.1.13: with no prompt there is nothing to come back), a final made only of the prompt is not typed
   (`HinglishVoice.isEcho`): the whole prompt, its last sentence, or a run of its sentences that ends with the last one, once
   or repeated. It is compared after step 2 (so an echo in Devanagari is caught), in any capitals and punctuation, with the
   spellings of one word folded together ("hain", "hai", "he"; "mein", "me"; "kuchh", "kuch"; "rehte", "rahte"); digits and
   emoji are not read, so they are ignored only when every word matches. An earlier sentence or clause of the prompt on its
   own ("Jaise chat mein likhte hain."), part of the last sentence, or the last sentence with any other word, is speech and
   is typed. Partials are never dropped (the strip does not blank for a moment). A dictation that ends, normally or at the
   time limit, with only such a final says "Did not hear anything. Tap the mic to try again.", as for silence
   (`DictationController`: a final the style drops ends as `NO_SPEECH`). The prompt says nothing anyone would send (it
   describes how the text is written), and its last sentence, the part that comes back, is the least likely thing to be said
   on its own. Earlier versions: the first had "kal office mein meeting hai" in it, which reads like a real message when it
   comes back; the second ended with "kuch words English mein hi rehte hain", close to things people say.

With **Detect the language** on, the keyboard does not choose a language or a prompt (the model decides, as before), and only
step 2 applies (no prompt was sent, so step 3 has nothing to drop). Partial text and the final text are romanised the same way (only the final is checked for an echo). Nothing goes over the network and nothing runs
between dictations; the table takes an estimated 1-2 MB of memory once read (7,545 pairs of short strings).

**Why Latin by default on this layout.** The layout types Latin letters, its dictionary, suggestions and next words are Latin, and
someone who chose it over the Hindi layout writes Hindi that way. Devanagari text in the middle of a chat typed in Latin letters
is what people asked to stop. And base asked for `hi` mostly does not write Devanagari at all: it writes Urdu script (see
below), which neither choice wants, so asking for Latin letters is also the more accurate request with this model.

**Measured with real speech** (whisper.cpp v1.9.6 on a desktop CPU, `ggml-base-q5_1.bin`, the same parameters as the app's
final pass: greedy, `no_context`, `single_segment` off, temperature fallback 0.2, 4 threads (2 for the shipped prompt below); 11 recordings of Hindi speech, 7 different sentences, men and
women, 3 s to 30 s; the recordings are not in the repository):

| request | what base wrote |
| --- | --- |
| `hi` (0.1.13 on this layout) | **Urdu (Perso-Arabic) script for 9 of 11**, one mostly Latin, one mixed with Tamil script; one 8 s clip took 144 s (the decoder fell back to higher temperatures again and again) |
| `hi` with a Devanagari prompt | mixed Devanagari, Urdu and Latin in the same sentence; several cut off |
| `hi` with a romanised prompt | Latin for 4, Urdu or mixed for 7 |
| `en`, no prompt | an **English translation** for 10 of 11 ("We all met in the evening and talked..."): the words said are lost |
| `en` with a two-word romanised prompt | romanised Hindi for 7, an English translation for 3 |
| `en` with the first prompt ("haan bhai, main theek hoon. tum kya kar rahe ho? kal office mein meeting hai.") | **romanised Hindi for 10 of 11**, English words kept in English ("settings", "personal details", "update address", "save button"); one (a 21 s customer-care message) came out as a shortened English translation |

**The shipped prompt, measured** (2026-12-09, the same 11 recordings, model and parameters, 2 threads, one clip at a time;
the text after the clean-up and step 2 is what the keyboard's own code made of it: `DefaultDictationCleaner`, the Latin style
and `DictationText.prepare`, run on the JVM). **It does as well as the first prompt: romanised Hindi for 10 of 11, and the
same clip translated.** The two give almost the same words for every clip; the shipped one starts sentences with a capital,
the first often did not (the clean-up capitalises both the same way). Otherwise the clean-up only turned a lone "i" into "I"
("jankar I dharj", a mis-heard syllable). Base wrote no Devanagari with either prompt, so step 2 had nothing to romanise, and
nothing was dropped as an echo.

| recording | length | `en` + shipped prompt, as typed | `en` + first prompt | `hi` (0.1.13) |
| --- | --- | --- | --- | --- |
| restaurant review, English words inside | 20.6 s | romanised: "May shahir mein kholne wale ne restorant kholikar, sach mein utsahit hum. We authentic south Indian vianjan paroste hai aur sab reviews bhi shandar hai. ..." | romanised, nearly the same words | Urdu script |
| app help, English words inside | 23.7 s | romanised, English kept: "Man nishchitrupp se is mein madad kar sakti ho. Bus app khole aur settings per press kare, fir personal details per jai. Vaha aapko update address ka vikalp mile ga. ..." | romanised, nearly the same words | Latin with one Urdu word ("Man Nishchit Rupse اس میں Madadkar ...") |
| evening in the garden (woman) | 3.5 s | romanised: "Sham ko hamsab milkar baghi ce mein deer tag bathe karte tete." | romanised: "Sham ko ham sab milkar bhagi ce me deer tak bata karte karte te." | Urdu script |
| evening in the garden (man) | 3.6 s | romanised: "Shams ko hamsam milkar bhaji chhe mein deer tag bhaati karte the." | romanised | Urdu script |
| morning sun, 4 speakers | 5.0-6.8 s | romanised, 4 of 4: "Subay ki dhob ki garmahad din ke liye shanti aur ispastita ka asas lati hai." | romanised, 4 of 4, nearly the same words | Urdu script for 3, Urdu and Latin mixed for 1 |
| democracy | 20.0 s | romanised: "Lug tantra wahpranali hai, jis mein janta khud neernei lehti hai. ..." | romanised ("Loktandra vahpranali hai, ...") | Urdu and Tamil script mixed |
| affirmations | 29.4 s | romanised: "Sakaraat makbatoon ko dohrae. Khod se kahi ki, mein masbut hum. Me shant hum. ..." | romanised | Urdu script |
| customer-care message | 21.3 s | **English translation**: "Sir, I have asked you the Bihl Bhuktan. If you have any questions, then please contact us on our customer care. ..." | **English translation**, nearly the same | Urdu script |

Time per clip on the desktop CPU, 2 threads: 3.7-8.4 s with the shipped prompt, 2.2-14.7 s with the first, 2.1-10.0 s with
`hi` (a shared machine; the spread is the machine, not the prompt).

**Noise, with the speech detection skipped** (the clips were given to the model directly; in the keyboard the speech detectors
come first): 2 s near-silence, a cough-like burst in 2 s of near-silence, 3 s of low white noise.

| clip | `en` + shipped prompt | `en` + first prompt | `hi` (0.1.13) |
| --- | --- | --- | --- |
| near-silence | "You" | "You" | a run of one Chinese character, 38 s |
| cough | "You" | "You" | "Raat. ta Cut.", 49 s |
| low white noise | "English" | "You" | Devanagari, Latin, Cyrillic and Turkish letters mixed, 65 s |

Neither prompt came back whole or as its last sentence, so `isEcho` had nothing to drop. One word of the shipped prompt came
back on white noise ("English") and is typed: one word of the prompt is not an echo by step 3's rule, on purpose, since a
single word can be what was said. "You" is base's usual answer to silence with any English request and is typed too. Both
are less than 0.1.13 typed on the same clips. Still to do before release: the same check on a phone.

**For the CHANGELOG at release.** People who upgrade the keyboard but keep the Kaon Voice add-on of 0.1.13 (used when they
chose it during setup, or after the built-in engine was switched off) get the same request as before on the Hinglish layout,
but the Devanagari in what it writes is now romanised; Settings, Voice typing, *Write Hindi voice typing in*, *Devanagari*
gives the 0.1.13 output back. Urdu letters it writes stay as they are.

Examples, `en` with the first prompt: "sham ko ham sab milkar bhagi ce me deer tak bata karte te." (said: "shaam ko hum sab
milkar bagiche mein der tak baatein karte the"); "man nishchit rupe se is mein madad kar sakti ho. bus app khole aur settings per
press kare, fir personal details per jai." The words are recognised as well as base recognises Hindi, which is not very well; the
spelling is Whisper's own, not the dictionary's, because no Devanagari is left for the romaniser to spell. Synthetic speech
(espeak-ng Hindi) was tried first and is useless: base heard no words in it whatever was asked, and with a prompt it wrote
the YouTube phrases it learned ("Plz subscribe and turn on the notifications").

**The romaniser, measured on text** (`HinglishVoiceEvaluationTest`, run by `./gradlew :voicecleanup:test`): 30 development
sentences (`tools/voice/hinglish/dev.tsv`) and 70 held-out sentences (`heldout.tsv`, 272 words, never used to choose anything),
everyday chat written for Kaon (CC0): Devanagari as Whisper writes Hindi with English words, and how the sentence is typed in
chat. Scored per word against the chat spelling written by hand:

| held-out | words like the chat line | whole sentences like the chat line |
| --- | --- | --- |
| rules alone | 69.9 % | 21.4 % |
| rules + dictionary table (shipped) | **86.4 %** | **54.3 %** |

The development set: 96.5 % of words. Not a measurement but a consistency check, also in the test: with the table, every
held-out word that the dictionary's Hindi list has (264 of 272) comes out as the dictionary spells it. That is true by
construction, since the table holds the dictionary's spelling of every word where it differs from the rules; the test keeps
it to catch a table, a reader or a rules port that drifted apart. The rules alone agree with the dictionary on 74.6 % of those
words, which is how many the table changes. What is left on the held-out set is English words in Devanagari that the dictionary
spells by rule because Dakshina has no spelling for them (मिनट "minat" for "minute", नंबर "nambar", प्रॉब्लम "problam",
टेंशन "tenshan", लैपटॉप "laiptop"), standalone आ written "a" (as the dictionary spells it), and spelling variants of a
language with no standard spelling. A hand-written table of English loanwords would fix the first group; it was not added,
because the only list at hand was the held-out set.

**Options that were compared** (the task: transliteration, prompting or both):

* **Transliteration alone** (keep `hi`, romanise the Devanagari): would score as above on Devanagari, but base asked for `hi`
  writes Urdu script for most speech, which no Devanagari romaniser can read; romanising Urdu script would need a second,
  much harder table (Urdu script drops most vowels).
* **Prompting alone** (`en` + prompt): Latin letters for all 11 recordings (one of them an English translation), but anything that still comes out in Devanagari
  (with *Detect the language*, or a model that ignores the prompt) would be written as it came.
* **Both (shipped)**: the request above, and the romaniser for any Devanagari that still appears, spelled as the dictionary
  spells it.

**Limits.** Speech in Hindi can still come out as an English translation (1 of the 11 recordings, a long formal one); turning the choice to *Devanagari* goes back to 0.1.13's request. The spelling of words Whisper writes in Latin
letters itself is Whisper's, not the dictionary's. Proper nouns are spelled by rule. Not checked on a phone, and not checked by
a native speaker beyond the sentences above.

### More accurate voice (optional download, after 0.1.36)

**What it is.** Settings, Voice typing, *More voice options*, *More accurate voice*: "Fewer misheard words, but slower. 181 MB"
(up to 0.1.39 a card under the speech model, "More accurate voice, larger download (181 MB)"). One tap downloads `ggml-small-q5_1.bin`, OpenAI's multilingual Whisper small (244 M parameters) as whisper.cpp's
5-bit file, from the release `voice-models-2`; when it is on the phone and verified, every dictation uses it instead of the base
model. **Remove more accurate voice** goes back to the base model. The base model stays the default and is still needed (the
row offers the download once it is on the phone, "Needs the speech model first" before, and removing the speech model removes
this one too).

**The pin.** `app/voicemodels.tsv` (compiled into the app as `BuildConfig.VOICE_ACCURATE_*` by app/build.gradle.kts):
`release<TAB>voice-models-2` and `ggml-small-q5_1.bin`, SHA-256
`ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb`, 190,085,487 bytes, which is what the Hugging Face page of
`ggerganov/whisper.cpp` publishes for that file (its LFS object) at commit `5359861c739e955e79d9a303bcbc70fb988958b1`, the
commit the base model is pinned to. tools/downloads/downloads.py knows it as kind `voice` and checks it against its committed
manifest (`tools/downloads/manifests/voice-models-2.tsv`); `voice-models-1` stays the release workflow's (base model and
Silero, `tools/voice/models.sha256`), unchanged. The file could not be downloaded where this was written (Hugging Face's
download host was not reachable), so the bytes were not hashed here: the publish job downloads them and refuses anything but
the pin.

**Publishing (the owner's step).** Actions, Publish downloads, kind `voice`: the build job runs
`tools/voice/publish_voice_models.sh` (downloads the file from Hugging Face at the pinned commit, checks size and SHA-256,
writes the MIT licence and the notes), the publish job checks again and creates the pre-release `voice-models-2`. Until then a
tap answers HTTP 404 and the card says "The more accurate voice is not available yet. Nothing was downloaded, and Kaon will
not try again by itself." Nothing is asked before a tap. The offline edition (docs/UPDATES.md, "The offline edition") offers
**Import more accurate voice** instead, names `ggml-small-q5_1.bin` of `voice-models-2` on the card, and uses a picked file only
if it is that pin, byte for byte.

**On the phone.** The download is the base model's (`ModelDownloader`, `SpeechModelController.accurate`) into its own
folder `no_backup/voice/accurate/`, private, out of backups, with its pin note; a file without the note for this build's pin
is not used. Each dictation decides on its decode thread, right before the model loads (`BuiltInEngine.loadSpeech`): the
more accurate model when it is verified **and** the phone has room for it now (`VoiceModels.roomForAccurate`: at least
3.5 GB of memory, 700 MB available, not a low-RAM phone and Android not reporting low memory), otherwise, or if it does not
load, the base model in the same dictation. It is freed at the end of the dictation like the base model, and nothing else
changes: the same session, cleaner, previews and pins.

**Licence.** Whisper's weights (OpenAI) and whisper.cpp's conversion are MIT, compatible with GPL-3.0; the release carries
`LICENSE-whisper.txt`.

**What was weighed (the research before it was added).**

| model | file | params | speed vs base | memory while dictating | Hindi | licence |
| --- | --- | --- | --- | --- | --- | --- |
| base q5_1 (shipped) | 57 MB | 74 M | 1x | +136 MB PSS peak (measured, see "Memory") | weak; asked for `hi`, writes Urdu script | MIT (weights and whisper.cpp) |
| small q5_1 | 181 MB (190,085,487 bytes) | 244 M | about 3-4x slower (compute scales with the parameters; see below) | estimated +350-450 MB (not measured) | much better than base on Hindi in the Whisper paper's FLEURS tables (not measured here) | MIT |
| medium q5_0 | about 515 MB | 769 M | about 10x slower | estimated over 1 GB | better again | MIT |
| distil-whisper (small, medium, large) | | | 2-6x faster than the model it comes from | | **English only**: no Hindi | MIT |
| Hindi fine-tunes of small/medium (community models on Hugging Face, for example trained on Common Voice Hindi) | as small/medium | | as small/medium | | better on read Hindi by their own model cards; trained to write **Devanagari only**, English words included | varies per model and could not be checked from here (Hugging Face is not reachable); the training data's licence matters too |

* **Speed on a mid-range phone (estimate).** Not measured: there is no phone here, and small could not be downloaded to time
  it on a computer. Compute scales with the parameters, so small spends about 3-4 times what base spends per pass: with base's
  planning estimate of 1.5-4 s for the final pass of a short phrase on a recent mid-range phone (4 threads, see "Latency and
  battery"), small takes about 5-12 s. That is why it is an option with its cost on the card ("each dictation takes about three
  times as long to finish"), not the default. Live previews follow the same rule as with base (one at a time, never queued):
  with small they simply come less often.
* **Battery.** Energy follows compute: about 3-4 times base's per dictated phrase, all of it while dictating; nothing between
  dictations either way.
* **Memory.** Estimated +350-450 MB while dictating (not measured); hence the memory check above, so that a phone without the
  room uses base instead of being stopped by Android (which the crash guard would count against voice typing).
* **Accuracy.** Small recognises markedly more words than base, Hindi above all (the Whisper paper's FLEURS tables; not
  measured here). It does not change the script: Whisper's Hindi and Urdu are one spoken language, so the request for `hi`
  and the romaniser above are still needed.
* distil-whisper is English only, and the Hindi fine-tunes of small and medium on Hugging Face write Devanagari only and have
  licences that vary per model, so neither was chosen.

### Voice packs (TinyASR, after 0.1.38)

**What it is.** Settings, Voice typing: the switch **Use voice packs** (`voice_packs`, on) and one row per pack that serves one
of the user's languages (from the enabled layouts), "Voice pack for Hindi, Hinglish", "More accurate, far less battery. 47 MB",
with Download, progress and Cancel, and Remove once it is there, all under *More voice options*; one calm line there names the
user's languages that have no pack ("Welsh: no voice pack, voice typing uses the speech model."). The packs a user needs are
offered first by the card *Voice typing for your languages*, as part of its one recommended download (above, "Settings, Voice
typing"). Up to 0.1.39 the switch and the packs were a section of their own. A language whose pack is on the phone is
dictated with it; every other language, and *Detect the language* while the speech model is on the phone, with the Whisper
model exactly as before (the base model, or the more accurate one).

**A pack works alone.** A pack brings everything a dictation of its languages needs (the engine, TinyASR's voice detector, and
the session's own voice detector, below), so a phone needs the Whisper model only for languages without a pack and for
*Detect the language*. A Hindi user fetches the 47 MB pack and nothing else, not 57 MB of speech model plus the pack. The mic tap
asks for setup only when neither the speech model nor a verified pack of the layout's language is on the phone
(`KeyboardVoiceEngine.forKeyboard`, `PackReadiness`, read off the main thread when a field starts, as `VoiceReadiness` reads the
speech model), and the dictation then runs on the pack with no speech file at all (`FileSessions.create`'s `loadFirst`; an
empty `loadFirst`, the add-on's and every other caller's, is the session of 0.1.38).

**The setup screen** (the mic's first tap, `VoiceSetupActivity`), with the switch on and a pack for one of the user's languages,
reads like the settings card (after 0.1.39; before, the packs and the speech model were offered one by one): titled "Voice
typing for your languages", one sentence, "Voice typing for Hindi, Hinglish needs about 47 MB of files, added once. Kaon checks
them and keeps them on this phone.", and one **Download (47 MB)** for everything the languages need
(`VoicePlan`: each language's pack where it has one, the speech model for the others, the shared files once; two packs,
"about 82 MB"). While it runs, one line and one bar for all of it, with Cancel; when it stopped, why,
with Try again. When packs cover every language and the speech model is not there, a quiet **Speech model instead (57 MB)**
stays under the buttons (heavier, for every language, and it can detect the language). Once everything is there the step is
"ready". With *Detect the language* on and the speech model not there, the speech model is still not asked for (0.1.39's choice,
kept: asking would put 57 MB in front of someone whose languages all have their pack, for a feature they get by switching
layouts); one calm sentence says so, "Detect the language needs the speech model. With only voice packs, Kaon listens for the
language of the keyboard you are typing on.", and a dictation with only packs stays in the layout's language (`SpeechPacks.spokenLanguage`; the layout's locale reaches the built-in
engine with *Detect the language* too, never the add-on). Switch off, or no pack for any of the user's languages: the step of
0.1.38. A phone with the base or more accurate model never sees the step and keeps everything, with nothing fetched. When the
speech model was set up and no pack is there, the ready step points to Settings, Voice typing.

A pack is [TinyASR](https://github.com/dkaraush/tinyasr) (Telegram's speech recogniser: a 4-bit Zipformer-style transducer of
about 30-40 MB per family of languages, in Rust without dependencies). Its code and its model files are under the
**Apache License 2.0**; the models were trained primarily on YODAS v3 (CC BY 3.0); its voice detector is Silero VAD (MIT). Both
licences allow redistribution and are compatible with Kaon's GPL-3.0; the release carries `LICENSE-tinyasr.txt` (the full
Apache text, the training data's and Silero's notices).

**Off is exactly 0.1.38.** With the switch off no pack is offered, looked at or loaded: `KeyboardVoiceEngine.packLoader` reads
the switch on the decode thread and returns nothing, and `BuiltInEngine.files` loads Whisper as in 0.1.38
(`VoicePacksTest.offIsExactly0138`). Downloaded packs stay on the phone until removed.

**Updating keeps what is on the phone.** The default is on, but nothing happens until a pack is downloaded on a tap: a phone
that has the base model (`voice-models-1`) or the more accurate one (`voice-models-2`) keeps dictating with them in every
language and fetches nothing (`VoicePacksTest.aPhoneWithItsSpeechModelsKeepsUsingThemWithNothingFetched`). The packs are new
files in a folder of their own and replace nothing, so no `older` line is needed (docs/UPDATES.md). The packs and the speech
model are independent downloads: removing the speech model leaves the packs (`VoicePacksTest.removingTheSpeechModelKeepsThePacksAndEachHasItsOwnRoom`),
each pack has its own row in *What's downloaded* ("Voice pack for Hindi, Marathi, Urdu, Hinglish"), and the engine and the voice
detectors go with the last pack.

**The files.** `app/src/main/assets/voice/speechpacks.tsv` (kind `speech` of tools/downloads/downloads.py, release
`speech-packs-1`, manifest `tools/downloads/manifests/speech-packs-1.tsv`) pins every file by SHA-256 and size:

* `libkaontinyasr-<abi>.so` for arm64-v8a (866,824 bytes), armeabi-v7a (621,004) and x86_64 (1,230,144): TinyASR's library at
  commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` with Kaon's JNI glue (`voiceengine/src/tinyasr/kaon_tinyasr_jni.c`), built
  by `tools/voice/build_tinyasr.sh` with Rust 1.97.0 and NDK 28.0.13004108, 16 KB aligned (every LOAD segment 0x4000), stripped,
  without build id. The build is reproducible: two checkouts in different folders gave the same bytes, `--check` compares
  them with the pins, and CI ("Voice pack engine rebuilds to its pins") does so on every run. armeabi-v7a is built with NEON (TinyASR's kernels need it; every armeabi-v7a phone Android supports has it).
  At run time TinyASR picks its kernels by the CPU (arm64: i8mm, dotprod or NEON; x86_64: AVX-512 VNNI, AVX2).
* `silero_vad.onnx.gz` (1,936,861 bytes, 2,204,103 unpacked): TinyASR's voice detector, which its loader requires.
* `ggml-silero-v6.2.0.bin` (885,098 bytes): the session's voice detector, the very file of the published `voice-models-1`
  that the speech model brings, with the same pin (`tools/voice/models.sha256`), fetched from that release. When the speech
  model's verified copy is on the phone it is hard-linked into the packs' folder instead (no fetch, no room taken twice;
  `SpeechPacks.adoptDetector`), so either folder can be removed alone.
* one `<pack>.tzf.gz` per pack, 24 of them (30-37 MB to download, 35-48 MB unpacked; 811 MB for all, of which a phone
  fetches only the packs of its user's languages), unchanged from TinyASR's repository at that commit.

The engine is native code that came as a download, so it is handled exactly as the translation engine (docs/TRANSLATE.md, "The
engine is a download"): kept read-only, opened once, its size and full SHA-256 checked through that open file, and the very file
that was hashed is what is loaded (`/proc/self/fd/N`; `SpeechPacks.loadEngine`), once per process, on the decode thread of the
first dictation that uses a pack. It links only libc, libm and libdl and imports no networking function (`tools/privacy_check.py --native`,
in CI); it reads the two model files it is given. **The APK does not grow** by any of it: the engine, the detector and the packs are downloads;
the APK gains the Kotlin side, the screen's texts and the catalog (26,774 bytes on the arm64 release APK, 36,848,415 against 36,821,641 on main, CI's size job).

**On the phone.** The download is the speech model's (`SpeechModelController`, `ModelDownloader`, `SpeechPackController`) into
`no_backup/voice/tinyasr/`, private and out of backups, with the same pin notes; the gzip files are unpacked once verified, and
a file of another size than the catalog's is not used. A first pack brings the engine and both detectors with it; later packs
find them in place. Each dictation decides on its decode thread, right before a model loads (`BuiltInEngine.loadWithPack`): the
pack when the switch is on, the dictation's language has a `lang` line, and every file of its pack is verified; otherwise, or if
it does not load, the Whisper model in the same dictation. The same session runs either way: the microphone, the gain stage,
Silero (whisper.cpp's) and the endpointer find the utterances, the same clean-up and Hinglish romaniser tidy the text, the same
crash sentinel guards the native code. Without the speech model, Silero is the packs' copy (`BuiltInEngine.PackLoader.detector`). TinyASR is asked for one language (`TinyAsrContext`): the final text is its full-context
pass with its default beam of 4, a live preview its greedy pass; TinyASR's own punctuation and capitals are kept, and the "..."
it puts on a sentence it thinks was cut off is left out at the end of an utterance. The pack is freed at the end of every
dictation, as Whisper is.

**Languages.** TinyASR hears one language per pass, chosen by the keyboard's layout: `lang` lines map Kaon's dictation language
(`dictationLanguage`) to its pack and TinyASR's code. Hinglish (the Hinglish layout, which asks Whisper for English with a
Hinglish prompt) asks the Hindi pack for `hi`: TinyASR writes Hindi in Devanagari with English words in Latin letters ("US Corps
of Engineers ने अंदाज़ा ..."), and Kaon's romaniser writes the Devanagari in Latin letters as it does for Whisper. Each pack is
multilingual by family (`hi-mr-ur` hears Hindi, Marathi and Urdu; `en-es-it-pt` English, Spanish, Italian and Portuguese).

**Scripts.** TinyASR writes one script per code, so the `lang` line can depend on the layout (DictationOptions' `locale`, the
layout's `locale:`, read only by the keyboard's own engine and never sent to the add-on; the most specific line decides):
Serbian on the Latin layout (`sr-Latn-RS`) is asked for TinyASR's `sr_latn` (WER 6.7 on the 40 FLEURS utterances, scored in
Latin letters; `sr`, Cyrillic, 6.9), on the Cyrillic one for `sr`; Norwegian (Kaon
dictates `nb` as `no`) for `no-Bokmål`; Uzbek for `uz-Latn` (Kaon's layout is Latin); Chinese for `zh-Hans` on the
Simplified layout, while the Traditional layout (`zh-TW`) has a line of `-` and stays on Whisper: TinyASR's `zh-Hant` was
not measured (FLEURS has no Traditional Mandarin). The screen names a language with its script when the line has one
("Serbian (Latin)").

**How it was measured.** On a computer, not a phone: an x86_64 machine of 4 shared cores (load 10-20 from other work while
these ran, so a run's CPU time is what it used, and wall time is not comparable between runs). Whisper is the app's own
whisper.cpp (v1.9.6) and parameters (greedy final pass, temperature fallback 0.2, no context, Silero's detector off as in the
final pass); TinyASR is the pinned commit in file mode as `TinyAsrContext` calls it (beam 4 for the final text, greedy for
previews), one utterance at a time. Test sets: LibriSpeech test-clean (English), FLEURS test (every other language; 40
utterances each, read speech of about 10 s). WER after Whisper's English normaliser for English, otherwise after NFKC, case
folding and removing punctuation; **CER for Japanese and Chinese** (no spaces between words), and for Hinglish (see below).
Serbian is scored in Latin letters (both scripts are correct Serbian; Whisper writes Latin). "CPU s per s" is user plus system
CPU time over the audio's length. Whisper is slow on this machine, so it ran on the first 3 to 15 utterances of each set
(column "utterances"); TinyASR ran on all of them, and its number on the same utterances is next to Whisper's. The samples
are small: a difference of a few points on 5 utterances is noise; the differences that decide below are not.

**English, LibriSpeech test-clean (WER %)**

| engine / setting | utterances | WER | TinyASR WER, same utterances | Whisper base WER, same utterances | CPU s per s of audio |
| --- | --- | --- | --- | --- | --- |
| TinyASR en-es-it-pt, beam 4 (final text) | 100 | 5.8 | 5.8 | - | 0.036 |
| TinyASR greedy (previews) | 100 | 5.8 | 5.8 | - | 0.037 |
| TinyASR streaming session (128 ms chunks) | 100 | 4.8 | 5.8 | - | 0.307 |
| Whisper base q5_1 (today's default) | 50 | 5.5 | 5.1 | 5.5 | 1.199 |
| Whisper small q5_1 (More accurate voice) | 20 | 6.3 | 3.6 | 5.1 | 3.412 |
| base, beam 5 | 5 | 3.1 | 2.1 | 3.1 | 1.821 |
| base, no temperature fallback | 5 | 3.1 | 2.1 | 3.1 | 1.349 |
| base, whisper.cpp VAD in the final pass | 3 | 6.5 | 4.3 | 4.3 | 25.544 |
| base q8_0 | 5 | 3.1 | 2.1 | 3.1 | 0.977 |
| base, initial prompt (fixed) | 5 | 3.1 | 2.1 | 3.1 | 2.991 |
| base, prompt of the utterance's rare words | 5 | 2.1 | 2.1 | 3.1 | 1.850 |
| distil-small.en q5_1 | 5 | 1.0 | 2.1 | 3.1 | 2.224 |
| large-v3-turbo q5_0 | 3 | 41.3 | 4.3 | 4.3 | 14.698 |
| distil-large-v3 q5_0 | 3 | 2.2 | 4.3 | 4.3 | 16.005 |

**English, FLEURS test (WER %)**

| engine / setting | utterances | WER | TinyASR WER, same utterances | Whisper base WER, same utterances | CPU s per s of audio |
| --- | --- | --- | --- | --- | --- |
| TinyASR en-es-it-pt | 60 | 7.9 | 7.9 | - | 0.028 |
| Whisper base q5_1 | 10 | 13.7 | 13.7 | 13.7 | 1.979 |
| Whisper small q5_1 | 5 | 5.0 | 6.4 | 6.4 | 1.998 |

**Hindi, FLEURS test (WER %)**

| engine / setting | utterances | WER | TinyASR WER, same utterances | Whisper base WER, same utterances | CPU s per s of audio |
| --- | --- | --- | --- | --- | --- |
| TinyASR hi-mr-ur, `hi` | 100 | 11.9 | 11.9 | - | 0.055 |
| TinyASR `hi-Deva` | 100 | 10.2 | 11.9 | - | 0.057 |
| TinyASR greedy (previews) | 100 | 12.5 | 11.9 | - | 0.045 |
| TinyASR streaming session | 100 | 11.9 | 11.9 | - | 0.300 |
| Whisper base q5_1 | 15 | 103.4 | 9.8 | 103.4 | 3.551 |
| Whisper small q5_1 | 10 | 57.4 | 7.9 | 103.4 | 10.609 |
| large-v3-turbo q5_0 | 3 | 24.4 | 10.3 | 101.3 | 8.916 |

**Hinglish in Latin letters: Hindi FLEURS, reference and text romanised with Kaon's Hinglish table (CER %)**

| engine / setting | utterances | CER | TinyASR CER, same utterances | Whisper base CER, same utterances | CPU s per s of audio |
| --- | --- | --- | --- | --- | --- |
| TinyASR `hi`, Devanagari romanised by Kaon | 100 | 3.9 | 3.9 | - | 0.055 |
| Whisper base `hi`, romanised | 15 | 24.3 | 1.8 | 24.3 | 3.551 |
| Whisper base, Kaon's Hinglish way (`en` + Hinglish prompt), romanised | 5 | 46.2 | 1.4 | 27.7 | 5.921 |
| Whisper small, Hinglish way | 5 | 12.3 | 1.4 | 27.7 | 5.302 |
| large-v3-turbo, Hinglish way | 3 | 13.2 | 1.9 | 32.0 | 9.036 |

**CPU per second of audio, the same 5 utterances, one and two threads.** Whisper's threads wait by spinning, which costs
CPU time when the cores are shared, so the one-thread row is the cleaner comparison; the app uses half the cores, 2 to 4.

| set | threads | TinyASR | Whisper base q5_1 | Whisper small q5_1 |
| --- | --- | --- | --- | --- |
| en-ls | 1 | 0.029 (wall 0.059) | 0.411 (wall 1.649) | 1.486 (wall 2.989) |
| en-ls | 2 | 0.036 (wall 0.122) | 2.684 (wall 5.397) | - |
| hi-fleurs | 1 | 0.036 (wall 0.071) | 0.621 (wall 3.984) | 1.485 (wall 3.002) |

Memory (peak resident size of one whole pass on the computer, the model loaded): TinyASR 69 MB (English pack) and 87 MB (Hindi
pack); Whisper base 151 MB; small 345 MB.

**Every Kaon language TinyASR has a pack for.** FLEURS test, the first utterances (3 or 5; 15 for Malay and 12 for Japanese,
where the first ones were too close to call), the same ones for the three; "TinyASR, all 40" is TinyASR on the whole set. CPU: TinyASR at 2 threads; Whisper
at 1 thread, except the first runs (base: Arabic; small: Arabic, Azerbaijani, Bulgarian, Lithuanian), at 2 threads. Pack: the
download, without the engine and detector (2.8 MB, once).

| language | metric | utterances | TinyASR | Whisper base | Whisper small | TinyASR, all 40 | TinyASR CPU s/s | base CPU s/s | small CPU s/s | pack (download MB) | choice |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| ar | WER | 5 | 23.5 | 61.8 | 50.0 | 13.8 | 0.05 | 1.95 | 3.55 | ar (30) | TinyASR |
| az | WER | 5 | 10.7 | 83.5 | 47.6 | 12.6 | 0.04 | 0.35 | 3.14 | tr-az (30) | TinyASR |
| bg | WER | 5 | 15.0 | 62.8 | 41.6 | 8.7 | 0.07 | 0.35 | 5.55 | bg-sr-hr-bs-sl-mk (35) | TinyASR |
| bn | WER | 5 | 14.3 | 112.1 | 114.3 | 12.9 | 0.07 | 0.34 | 2.56 | bn (34) | TinyASR |
| bs | WER | 5 | 9.7 | 67.7 | 51.6 | 8.3 | 0.07 | 0.34 | 1.07 | bg-sr-hr-bs-sl-mk (35) | TinyASR |
| cs | WER | 5 | 11.6 | 68.6 | 44.6 | 8.6 | 0.05 | 0.28 | 1.12 | pl-cs-sk (30) | TinyASR |
| da | WER | 5 | 14.6 | 76.8 | 51.2 | 19.3 | 0.07 | 0.37 | 1.49 | nl-sv-no-da-is-af (37) | TinyASR |
| de | WER | 5 | 1.8 | 17.3 | 7.3 | 8.5 | 0.04 | 0.30 | 1.13 | fr-de (31) | TinyASR |
| el | WER | 5 | 5.2 | 57.7 | 27.8 | 12.0 | 0.07 | 0.40 | 1.47 | el (34) | TinyASR |
| es | WER | 5 | 10.8 | 18.0 | 12.9 | 8.0 | 0.02 | 0.26 | 0.91 | en-es-it-pt (31) | TinyASR |
| fi | WER | 5 | 15.0 | 56.7 | 35.0 | 9.1 | 0.06 | 0.31 | 1.07 | hu-fi-et (36) | TinyASR |
| fr | WER | 5 | 9.1 | 34.4 | 13.4 | 10.2 | 0.06 | 0.31 | 0.88 | fr-de (31) | TinyASR |
| gu | WER | 5 | 16.1 | 100.0 | 103.4 | 12.9 | 0.07 | 0.38 | 2.00 | gu-bn-pa-si-or-as (37) | TinyASR |
| he | WER | 5 | 27.4 | 71.0 | 59.7 | 24.0 | 0.07 | 0.50 | 1.49 | he (36) | TinyASR |
| hr | WER | 5 | 7.4 | 63.8 | 42.6 | 10.8 | 0.07 | 0.40 | 1.17 | bg-sr-hr-bs-sl-mk (35) | TinyASR |
| hu | WER | 5 | 19.1 | 80.0 | 55.5 | 15.1 | 0.07 | 0.27 | 1.16 | hu-fi-et (36) | TinyASR |
| hy | WER | 3 | 0.0 | 105.4 | 100.0 | 9.6 | 0.07 | 0.34 | 2.62 | ka-hy (35) | TinyASR |
| id | WER | 3 | 1.9 | 25.9 | 5.6 | 6.9 | 0.04 | 0.30 | 1.49 | id-ms (30) | TinyASR |
| is | WER | 3 | 9.1 | 101.5 | 56.1 | 10.6 | 0.08 | 0.37 | 1.53 | nl-sv-no-da-is-af (37) | TinyASR |
| it | WER | 3 | 8.6 | 28.6 | 20.0 | 4.8 | 0.02 | 0.25 | 1.38 | en-es-it-pt (31) | TinyASR |
| ja | CER | 12 | 7.9 | 25.2 | 13.1 | 8.9 | 0.06 | 0.31 | 1.38 | ja (37) | TinyASR |
| ka | WER | 3 | 20.6 | 109.5 | 98.4 | 17.0 | 0.07 | 0.30 | 2.76 | ka-hy (35) | TinyASR |
| kn | WER | 3 | 16.3 | 155.8 | 100.0 | 16.2 | 0.07 | 0.26 | 3.32 | ta-te-kn-ml (37) | TinyASR |
| ko | WER | 3 | 16.3 | 32.6 | 25.6 | 13.7 | 0.07 | 0.25 | 1.20 | ko (36) | TinyASR |
| lt | WER | 5 | 13.2 | 93.4 | 67.9 | 13.5 | 0.07 | 0.39 | 5.24 | lt-lv (35) | TinyASR |
| lv | WER | 5 | 7.8 | 91.3 | 59.2 | 5.4 | 0.07 | 0.31 | 1.13 | lt-lv (35) | TinyASR |
| ml | WER | 5 | 22.4 | 121.1 | 102.6 | 23.0 | 0.06 | 0.39 | 2.92 | ta-te-kn-ml (37) | TinyASR |
| mr | WER | 5 | 17.4 | 129.1 | 103.5 | 19.7 | 0.05 | 0.30 | 1.05 | hi-mr-ur (30) | TinyASR |
| ms | WER | 15 | 8.0 | 43.7 | 18.9 | 9.9 | 0.06 | 0.35 | 1.27 | id-ms (30) | TinyASR |
| nb | WER | 5 | 18.1 | 45.7 | 31.4 | 13.4 | 0.09 | 0.27 | 0.87 | nl-sv-no-da-is-af (37) | TinyASR |
| nl | WER | 5 | 15.7 | 44.4 | 21.3 | 11.4 | 0.07 | 0.37 | 1.12 | nl-sv-no-da-is-af (37) | TinyASR |
| pa | WER | 5 | 11.9 | 100.0 | 100.0 | 15.2 | 0.07 | 0.38 | 1.61 | gu-bn-pa-si-or-as (37) | TinyASR |
| pl | WER | 5 | 7.1 | 50.0 | 20.2 | 7.0 | 0.05 | 0.39 | 1.85 | pl-cs-sk (30) | TinyASR |
| pt | WER | 3 | 0.0 | 9.1 | 5.5 | 6.4 | 0.03 | 0.33 | 1.76 | en-es-it-pt (31) | TinyASR |
| ro | WER | 3 | 14.5 | 58.0 | 40.6 | 9.1 | 0.09 | 0.40 | 1.91 | ro-sq (35) | TinyASR |
| ru | WER | 3 | 6.0 | 18.0 | 18.0 | 7.8 | 0.03 | 0.33 | 1.53 | en-ru-uk (32) | TinyASR |
| sk | WER | 3 | 2.4 | 70.7 | 41.5 | 5.7 | 0.05 | 0.39 | 1.95 | pl-cs-sk (30) | TinyASR |
| sl | WER | 3 | 9.0 | 100.0 | 61.5 | 12.9 | 0.07 | 0.34 | 1.43 | bg-sr-hr-bs-sl-mk (35) | TinyASR |
| sr | WER | 3 | 11.4 | 64.6 | 49.4 | 6.9 | 0.07 | 0.28 | 1.18 | bg-sr-hr-bs-sl-mk (35) | TinyASR |
| sv | WER | 3 | 12.9 | 45.2 | 27.4 | 18.3 | 0.07 | 0.40 | 1.63 | nl-sv-no-da-is-af (37) | TinyASR |
| ta | WER | 3 | 54.0 | 116.0 | 66.0 | 21.8 | 0.07 | 0.26 | 1.34 | ta-te-kn-ml (37) | TinyASR |
| te | WER | 3 | 29.6 | 100.0 | 122.2 | 23.7 | 0.06 | 1.02 | 3.42 | ta-te-kn-ml (37) | TinyASR |
| tr | WER | 3 | 10.0 | 32.5 | 22.5 | 8.6 | 0.05 | 0.42 | 1.52 | tr-az (30) | TinyASR |
| uk | WER | 3 | 7.5 | 56.6 | 9.4 | 5.8 | 0.03 | 0.36 | 1.40 | en-ru-uk (32) | TinyASR |
| ur | WER | 3 | 14.3 | 58.1 | 41.0 | 14.6 | 0.05 | 0.29 | 1.18 | hi-mr-ur (30) | TinyASR |
| uz | WER | 3 | 45.5 | 100.0 | 107.6 | 45.8 | 0.05 | 0.73 | 1.56 | uz (33) | TinyASR |
| vi | WER | 3 | 16.1 | 51.6 | 33.9 | 7.7 | 0.07 | 0.37 | 1.40 | vi (35) | TinyASR |
| zh | CER | 3 | 1.2 | 23.5 | 18.8 | 12.1 | 0.04 | 0.35 | 1.54 | zh (36) | TinyASR |

**The choice, per language.** A `lang` line only where TinyASR made fewer mistakes than both Whisper models on the same
utterances, or, for English, as few: English is the one language where it is close (LibriSpeech: TinyASR 5.1, base 5.5 on 50
utterances, small 6.3 against TinyASR's 3.6 on 20; FLEURS: a tie with base on 10, small one word better on 5), and there the
choice rests on the CPU, about a thirtieth of base's. That is every language in the table, plus English and Hindi above and
Hinglish below; everywhere else Whisper stays. Most are not close: for Indic, Caucasian, Baltic and South Slavic languages
Whisper base is mostly unusable (WER near or above 100: another script, or invented words), small halves that, and TinyASR is
at 5 to 25. The weakest TinyASR languages are Uzbek (46) and Tamil, Telugu and Hebrew (22-30), still far ahead of Whisper.

**Hinglish.** TinyASR's Hindi pack writes Devanagari with English words in Latin letters; Kaon's romaniser makes it Hinglish,
as it does Whisper's Devanagari. Scored by CER after romanising reference and text with the same table and folding spelling
variants (Hinglish has no one spelling, so WER would mostly count spellings): TinyASR 1.4 to 3.9 against Kaon's Hinglish way
today (Whisper base asked for English with a Hinglish prompt) at 46, small at 12 and large-v3-turbo at 13. TinyASR's `hi-Deva`
(English words in Devanagari too) scores better on FLEURS' all-Devanagari references, but `hi` is how people write Hindi, so
`hi` is used.

**The Whisper options (English, the same 5 LibriSpeech utterances, base 3.1).** Beam search 5, no temperature fallback, q8_0
and a fixed prompt: 3.1, no change. A prompt of the utterance's own rare words, taken from the reference (an upper bound for
"learned words in the prompt"): 2.1, one word fewer of 96. whisper.cpp's own detector in the final pass: worse (6.5 against 4.3
on 3) and far more CPU. distil-small.en: 1.0 (one word against three), English only and a 133 MB download; distil-large-v3 (538
MB) 2.2 against 4.3 on 3 at about 16 CPU s per s; large-v3-turbo (574 MB) cut one utterance short (41.3), 24 on Hindi against
TinyASR's 10, at 9-15 CPU s per s. None is a default within twice today's CPU and 100 MB that comes near TinyASR, so nothing
about Whisper changed; small stays the optional more accurate voice for the languages without a pack.

**Languages and packs.** Kaon's languages with no TinyASR pack stay on Whisper: Catalan, Welsh, Basque, Filipino, Galician,
Swahili (and *Detect the language*, in every language). TinyASR has packs for languages Kaon has no layout for: af am as ba be et
fa kk km ku ky lo mk mn my nn or si sq tg th tk tt yue (not offered: no layout dictates them).

**On the emulator (E2E).** `VoicePackOnDeviceTest` runs the real engine on E2E's x86_64 emulator (API 34), with no speech
model anywhere. E2E's `voicepack` job builds the x86_64 engine from source and compares it with its pin, and fetches the English
and Hindi packs, TinyASR's detector and the session's detector, each checked against the catalog's SHA-256
(`tools/voice/fetch_device_test_packs.sh`: from the packs' release once it is published, until then from TinyASR's repository
at the release's commit, and the detector from `voice-models-1`); a file that cannot be fetched fails the job, so the test is never
skipped silently. The build puts them into the test APK's assets (never the app's), and the test imports them into the app's
folder through the offline edition's import path (`PickedFilesClient`, the same downloader, pins, unpacking and folder as a tap).
It then dictates the repository's speech recording (whisper.cpp's `samples/jfk.wav`, as "Hear quieter speech" does) at a
microphone's pace through `BuiltInEngine.files` with an empty speech model folder: the English pack alone must give at most
15 % word errors with no error reported (none could be Whisper: there is no Whisper file), with *Show words as I speak* its
previews must stream, and *Detect the language* with only packs must use the layout's pack. The Hindi pack is imported and
loaded alone (the repository has no Hindi recording to score). The numbers are printed under the tag `KaonVoicePack`. Before
dictating, the test loads the engine and opens the English pack on their own; when one does not, it says which, and why: the
glue keeps TinyASR's reason of the last failed load (`nativeLoadError`, `TinyAsrContext.lastLoadError`). That is how the
emulator found a real fault: Android's runtime knows a loaded library by the name it was loaded under, and the translation
engine, loaded earlier in the same process from `/proc/self/fd/N` and its descriptor then closed, had left the name that the
voice engine's descriptor got next. `System.load` took the voice engine for loaded without opening it, and the pack failed
with "No implementation found for nativeLoad" (in most runs: it depends on which descriptor numbers are free). On a phone the
translation engine and writing help run in processes of their own (`:translate`, `:writing`), so the keyboard's process loads
no other engine this way; the test's process does, and the guard costs nothing. The voice engine
now checks that its own code answers after loading (`nativeVersion`), loads the file's own path (checked to be the same file)
when it does not, and keeps its descriptor open for the life of the process, so that its name is never handed on to an
engine loaded after it.

Measured there (E2E run 52976217518, x86_64 emulator, API 34, 2 cores, 4 threads asked): the English pack opens in about
170 ms; the 11 seconds of speech (22 s with the quiet around it) come out word for word, 0 % word errors, *"And so my fellow
Americans. Ask not What your country can do for you, ask what you can do for your country."*, in 3 utterances, for 1.2 s of
the process's CPU time over the 22 s (0.055 s per second of audio); with *Show words as I speak*, 6 previews and the same
words, for 3.1 s of CPU (0.14 s per second: each preview is a greedy pass); *Detect the language* with only packs, on an
English layout, 0 %. The Hindi pack imports (42.9 MB on the phone with the shared files) and loads alone in 180 ms. An
emulator on a computer is not a phone: these say that the engine, the import and the session work together, not how fast a
phone is.

**Limits.**
* Measured on a computer with AVX-512, not a phone. TinyASR's arm64 kernels (NEON, dotprod, i8mm) and Whisper's NEON build
  were not timed on a device; the ratio of CPU between them is expected to hold roughly, the absolute numbers are not.
* Read speech (LibriSpeech, FLEURS), short samples for Whisper; no noisy, accented or conversational speech, no real Hinglish
  recordings (FLEURS Hindi romanised stands in for them).
* Run on an emulator (above), not on a phone: the download, the verification and the loading are also covered by unit tests
  (`VoicePacksTest`), the glue by its host test (`tools/voice/test_tinyasr_glue.sh`), the engine's build by CI (rebuilt to its
  pins, imports checked).
* The Kaon Voice add-on stays Whisper only; *Detect the language* stays Whisper while the speech model is on the phone (TinyASR
  hears one language); with only packs it is the layout's language.
* TinyASR ends a sentence it thinks was cut off with "...": dropped at the end of an utterance, kept as a full stop inside one.


## Latency and battery (estimates, not measured)

Nothing below was measured on a device; there was none. They are planning numbers from whisper.cpp's published
behaviour, to be replaced by measurements.

* Model load: reading about 57 MB from the APK, estimated 0.3-1 s; hidden by recording while it loads.
* Final transcript: estimated 1.5-4 s after the end of speech for a short phrase on a recent mid-range arm64 phone
  with 4 threads (the encoder pass over the 30 s window dominates and is fixed-cost); faster on flagships, slower on
  old 32-bit phones.
* Partials: estimated every 1.5-2.5 s with the shortened window. *Show words as I speak*: about every second of speech,
  measured on a computer (see "Words as you speak"), at about the CPU 0.1.36's partials cost.
* Memory while dictating: see "Memory" below (measured on an emulator). Zero when idle.
* Battery: dictation is short bursts of 2-4 CPU cores for a few seconds per utterance, then nothing. There is no
  background cost between dictations. The build targets baseline ARMv8 NEON; whisper.cpp's dot-product code paths are
  not enabled, so a variant built for `armv8.2-a+dotprod` selected at run time is a known follow-up that should cut
  inference time substantially on phones from 2018 on.
* Size: add-on release APK, arm64: about 60 MB (1.8 MB code + 57 MB model + 0.9 MB VAD). Universal APK: about 65 MB.

## Memory

Measured by `VoiceModelOnDeviceTest` in the E2E workflow's keyboard job (run 47711401667, 2026-12-06): the API 34 x86_64
emulator (4 GB RAM, 2 cores), the debug build of the keyboard app, `ggml-base-q5_1.bin` and the Silero detector downloaded with
the app's own downloader from `voice-models-1` (60,592,851 bytes in 4.4 s, pins checked). One load, then a partial (shortened
window) and a final transcription of a generated 3 s signal (silence and a 440 Hz tone, made in the test), 4 threads. PSS is
what `dumpsys meminfo` reports, sampled every 200 ms; "Native Heap PSS" is `dumpsys meminfo` while the model was loaded;
"allocated" is `Debug.getNativeHeapAllocatedSize()` sampled every 10 ms.

| | flash attention off | flash attention on |
| --- | --- | --- |
| process PSS, peak over the baseline | +204 MB (192 to 397 MB) | +136 MB (204 to 340 MB) |
| process PSS while loaded (`dumpsys meminfo`, TOTAL PSS) | 406 MB | 348 MB |
| Native Heap PSS while loaded | 260 MB | 208 MB |
| native heap allocated, peak over the baseline | +713 MB | +652 MB |
| after close (allocated) | 49.6 MB (baseline 50.8) | 41.8 MB (baseline 49.6) |
| load / partial + final | 54 ms / 35.8 s | 59 ms / 29.4 s |
| text | "you" | "you" |

* Flash attention is **on** (`WhisperContext.FLASH_ATTENTION`, also whisper.cpp's own default): about 55 MB less at the peak
  (PSS and Native Heap PSS), a little faster, the same output. Both the keyboard and the add-on load with it.
* "Allocated" is far above PSS because whisper.cpp reserves its compute and KV-cache buffers up front and touches only part
  of them for a short dictation; what the phone really spends is the PSS line, and it all goes when the dictation ends.
* Only x86_64 was measured (the CI emulators); arm64 and armeabi-v7a run the same code and were not run on a device. An
  emulator's timings say nothing about a phone's: the 30 s are a software-emulated CPU on a shared CI runner.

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
