# Testing

Kaon is tested at three levels. Each pull request runs all of them in GitHub Actions.

| Level | Where | Runs in | Workflow |
|---|---|---|---|
| Pure logic: dictionary, prediction, swipe decoder, gesture classifier, dictation clean-up | `prediction`, `swipe`, `gestures`, `voicecleanup` | JVM, seconds | `ci.yml` |
| Keyboard logic: layouts, geometry, shift, typing brain (`InputLogic`), settings | `app/src/test` | JVM (no device) | `ci.yml` |
| End to end: the real keyboard on an emulator, typed on with injected touches | `app/src/androidTest` | Android 14 emulator | `e2e.yml` |

The updater has its own pure-JVM module (`updater`, JVM tests with a fake HTTP client: SemVer, release parsing, asset
choice by ABI, checksums, redirects, size caps, certificate comparison). `NetworkIsolationTest` there fails if network
classes or the `INTERNET` permission show up anywhere but in that module and the keyboard manifest, and
`UpdaterBoundaryTest` (in `app`) fails if any keyboard file reaches the updater, the update glue or the Updates screen,
directly or through any chain of helper files (a fixture with a one-hop helper proves the walk). The same closure is
checked on the finished APK's classes by `privacy_check.py` (`tools/test_privacy_check.py` has the one-hop and long-chain
fixtures). No test talks to GitHub.

Lint (`lintDebug`) and the privacy check (`tools/privacy_check.py`: permissions, components, network security config,
the hosts and network classes in the dex files, no trackers) are in `ci.yml`.

The offline edition (docs/UPDATES.md, "The offline edition") has `PickedFilesClientTest` (in `updater`: an import found by its
SHA-256 whatever its name, a missing or wrong file refused, no file read that is too big) and `OfflineEditionTest` (in `app`:
the standard edition unchanged, its strings and manifest; `ci.yml`'s `offline` job runs it again with `-Pkaon.edition=offline`,
where it renders that edition's Updates screen and import wording instead). That job also builds the offline release APKs and
checks them with `privacy_check.py --offline`. The `reproducible` job builds the release
APKs twice from clean and compares them (`tools/ci/compare_apks.py`).

## Running the emulator tests

In CI: `e2e.yml` runs on every pull request and on pushes to `main` (not for changes that only touch docs). It boots an
API 34 x86_64 emulator with hardware acceleration (`reactivecircus/android-emulator-runner`, KVM), animations off, and runs

    ./gradlew :app:connectedDebugAndroidTest

The same run takes pictures of the keyboard and the settings app (see "Screenshots" below) and uploads them as `ui-screenshots`.

When something fails, the job uploads `e2e-reports` (the HTML and XML test results, the emulator's logcat and
`dumpsys input_method`), pass or fail.

The job log itself says why a keyboard test failed, without downloading anything: `tools/ci/print_test_failures.py` prints
every failure of the XML results in full, and `DeviceContextOnFailure` (a rule of `KeyboardTestBase`) attaches to the
failure, as a suppressed exception so the assertion and its message stay as they are, what the device was doing at that
moment: the windows on screen and which has the focus, the touches the test injected with how long the system took to take
each (`TouchInjector`), the touches the keyboard's views were given and what they made of them ("keys down DELETE", "keys
commit SPACE"; `InputViewEvents`, kept in memory by the debug build only, kinds of keys only, never what was typed), and the
recent log lines about input, input methods, ANRs and the app. The editors a test opened are closed after that, so the
picture is taken with the field and its keyboard still up. A strip that shows nothing also says what it offers to a screen
reader and whether content came later after all.

After those tests the same job runs `tools/ci/direct_boot_e2e.sh`, the keyboard before the first unlock after a restart
([PRIVACY.md](PRIVACY.md#before-the-first-unlock-after-a-restart)): it installs the debug APK, selects Kaon, writes a few
settings, sets a lock screen password and restarts the emulator twice. With *Work before first unlock after a restart* on, the
copy in device-protected storage must hold only look, layout and key feel keys (the list is the one `BeforeUnlockTest` checks against
`BeforeUnlock.COPIED`), the user must still be locked after the restart, Kaon must be the keyboard shown on the lock screen's
password box with its process running, the log read from the start of the phone may show no crash and no request for
credential-encrypted storage (`KaonStorage`; the debug build throws on it) and must show the keyboard's own line for a start
before the unlock (`KaonDirectBoot`), the password typed into the box must unlock the phone (unlocking with `locksettings`
instead is a failure; the box is emptied and the keys injected up to three times, with what the box holds and the lock
screen's log lines printed after each try) with the same Kaon process going on, the lock screen must then be gone, and Kaon
types in an app afterwards. Off, the copy must hold only
the switch, the log must show that Kaon started and read the switch, another keyboard must be the one on the lock screen
(Kaon's idle process being ended by Android then is not a crash; a crash still is), and Kaon must be the keyboard again after
the unlock. Its logs, the copies and pictures of the lock screen are in `e2e-reports` (`direct-boot`).
The password is typed with key events, not on Kaon's keys: the typing itself before the unlock is covered by
`DirectBootServiceTest` (Robolectric, the user locked with `ShadowUserManager.setUserUnlocked(false)`).

Locally you need an emulator or a spare device (the tests switch the device's keyboard to Kaon and put it back afterwards,
and clear Kaon's own settings):

    ./gradlew :app:connectedDebugAndroidTest
    ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.namanwtf.kaon.e2e.TypingTest

The suite compiles without a device: `./gradlew :app:assembleDebugAndroidTest`.

## How the tests drive the keyboard

* `EditorTestActivity` (in `app/src/debug`, so only debug builds contain it) is one focused text field that asks for the
  keyboard. The field's input type can be chosen with an intent extra.
* `ImeRule` enables and selects Kaon (`ime enable`, `ime set`), lets the soft keyboard show although the emulator has a
  hardware keyboard, sets every setting that could change what a key types to a fixed value (no suggestions, no
  auto-correction, no swipe, no gestures, no haptics), and restores the previous keyboard afterwards. A test class passes
  the settings it needs: `ImeRule { swipeTyping = true }`.
* `KeyboardRobot` finds the keyboard through accessibility (the view's content description gives its bounds on screen),
  computes where every key is with the production `KeyboardGeometry` and the layout file the keyboard shows, and injects
  touches with `UiAutomation`: `tapText("a")`, `type("hello world")`, `shift()`, `backspace()`, `switchLayer(...)`,
  `setNumberRow(true)`, `swipe("hello")`, `dragFrom(key, dx, dy)`. `text()` and `assertText()` read the field.
* Nothing in the release build is there for the tests (the activity is debug only). Waiting is done by polling a condition with a timeout
  (`Waits`): for the keyboard to appear, for the text to arrive, for a frame to be drawn after a layout change. The only
  pauses are inside a gesture itself (the 30 ms a tap lasts, the 8 ms between the points of a stroke).

## What is covered

* `EmojiPanelTest`: the empty strip shows the Emoji and Settings buttons; the Emoji button swaps the keys for the panel at the same height; an emoji tapped in it lands in the field whole; backspace in the panel deletes it; the way back brings the letters back (found through the accessibility tree).
* `ImeSmokeTest`: Kaon is enabled and selected; the keyboard appears for a text field with the size its layout implies; the
  key positions the robot computes agree with the ones the keyboard reports to accessibility (if this fails, every other
  test taps the wrong places, so look here first).
* `TypingTest`: letters, spaces, punctuation, shift, automatic capitalisation (sentence and all-caps fields), backspace,
  the symbols page, the number row.
* `SwipeTypingTest`: sliding through the letters of `world`, `quick`, `this`, `hello`, `there` types exactly that word and a
  space; two swipes; backspace removes a swiped word; taps still work with swipe typing on. `hello` and `there` caught a
  ranking problem on the first emulator run (the neural decoder returned `help` and `the`), fixed in `:swipe` by free doubled
  letters and stroke-shape rescoring.
* `GestureTest`: flick up, swipe left to delete a word, swipe down, space-bar trackpad. Run by default in CI.
* `SplitKeyboardTest`: on a big screen (the tablet leg of the minified job, below) the letters are in two halves at the
  edges with G and the space bar on both, typing on both halves works, Automatic splits a tablet held sideways, an
  unfolded screen with a raised display size emulated with `wm size 1180x1300` and `wm density 340` (555 x 612 dp; 590 x 650
  dp at the tablet's default density 320, so the unfolded-screen rule, not the tablet one, splits it; one-handed mode on)
  splits and a
  phone held sideways (`wm size 2400x1080`) stays whole (the size is reset afterwards), and a picture
  of the split keyboard is saved (`90-split-keyboard.png` in the leg's `shots`). On every screen, Off is the whole keyboard
  exactly where the robot computes it; on a phone Automatic never splits. Keys are found in the accessibility tree.
  `ImeRule` pins the split keyboard Off for every other test. JVM tests: `SplitKeyboardTest` (the decision, the cut and the
  geometry of every layout and page), `SplitKeyboardGestureTest` (typing, swipe typing across the gap, flicks, backspace,
  long press and trackpad on both halves), `SplitKeyboardFrameTest` and `SplitRecreationTest` (fold and unfold), `FoldableSplitTest` (the real service on
  the inner and cover screens of every foldable in BIG_SCREENS.md, both ways round, at the default and largest display sizes,
  with a phone default density that is not the screen's own both ways, a flip phone's cover and a physically small panel),
  `ScreenShapesTest` (reading the screen before and after Android 11, and the panel's inches), `Off018BaselineTest` (Off against key rectangles
  recorded before the split keyboard), `SplitGapBaselineTest` (the Wide space between the halves against key rectangles
  recorded on 0.1.12; Medium is the default), `SplitGapSettingTest`, `SplitOneHandedSettingTest`. The swipe words in `SplitKeyboardGestureTest` use the
  geometric decoder. "Learn how you type" on the split keyboard: `TouchKeysSplitTest` (the two copies of G learn apart, the
  split and whole profiles through folds, no learned edge in the gap at 840 and 600 dp, swipes across the gap with a learned
  model) and `SplitTouchServiceTest` (the service's profile per screen and field, nothing recorded in password or incognito
  fields). Themes on the split keyboard: `SplitThemeServiceTest` (a solid theme's key colour on both halves and its
  background in the gap; with a backdrop the gap is clear and shows the backdrop).
* `VaultDeviceTest`: the real Android Keystore, which the JVM tests cannot reach (Robolectric has none, so there the vault
  uses a key held in memory): the master key wraps and unwraps the data key and cannot be read out; StrongBox where the
  emulator or phone has it, else the TEE; learned words and personal details sealed with it come back in a new sealer; a
  deleted Keystore key starts the data fresh without a crash (the old wrapped key kept); a key that is there but does not
  open the data key is held in the first run and replaced only in a later one. The meaning of each Keystore answer
  (`UnrecoverableKeyException` and every other exception: held, never lost) is tested on the JVM through a fake
  `KeystoreAccess` (`KeystoreMasterKeyTest`), as are a Keystore that answers a wrong "no" when asked whether the key
  exists, a missing `vault.key` (put back from `vault.key.tmp` or a kept key, else held until a later run) and the warm-up
  being started at most once at a time (`EnvelopeSealerTest`). Own key alias and a temporary folder, never the keyboard's own.
  How you type is sealed too, tested on the JVM: `TouchModelStoreSealedTest` (a round trip, the plain file of before moved,
  a held file never written over while the keys learn in memory, a reset writes it again), `HeldForgetSwipeTest` (a word
  forgotten by a long press while its file is held: the swipe words hear of it, and the merge keeps it gone) and
  `LearnedHowYouTypeLinkTest` (See what Kaon has learned shows How you type, which opens Typing).
* `SubtypeFollowTest`: Kaon's language against Android's subtype for the keyboard ([MULTILANGUAGE.md](MULTILANGUAGE.md),
  "Kaon's language and Android's"). Japanese 12 keys chosen with the globe key, chosen in the settings while another keyboard
  is used, and picked in Android's own keyboard picker (`showInputMethodPicker`, the row of that subtype that names Kaon)
  is still drawn and stored after switching to another keyboard of the emulator and back (`ime set`), and Android's subtype is
  then that language too; English picked in Android's picker after that is taken. A language stored at 0, 40, 120 and 300 ms after Kaon is
  selected again (while Android makes the keyboard anew) is drawn and told to Android. The picker test switches both subtypes on
  in `enabled_input_methods` and puts the setting back. Each step notes what the keyboard drew, what it stored and what
  Android said, with the keyboard's last subtype events (`InputViewEvents.state`, debug builds only), in the robot report.
  JVM tests: `LanguageStateTest` (a stale subtype after the keyboard is shown again is replaced by the keyboard's language
  once the field has settled; a change Android passes on meanwhile is taken and not told back; one look per showing; nothing told while another
  keyboard is selected or the lock screen is handed to one, which the emulator's direct-boot check caught on the first try; a fresh keyboard draws the stored language and tells
  Android, and a stored language the keyboard did not hear of is drawn at the next field).
* `SettingsSmokeTest`: the settings app renders its home screen, the gestures screen opens and a switch changes the
  preference the keyboard reads. The screen texts are looked up by string resource name (`ui_home_tagline`,
  `ui_nav_gestures`, `ui_gestures_title`, `ui_g_flick`); a missing string or node fails the test. Each switch row is one
  toggleable node whose merged text holds its title and summary, which is what the test matches.
* `SpellCheckerDeviceTest`: Kaon as Android's spell checker ([SPELLCHECK.md](SPELLCHECK.md)). It selects Kaon in the secure
  settings, as Android's Settings app does, opens a session through `TextServicesManager` and checks Android's own answers: a
  typo with suggestions at its place in the sentence, known words, a link left alone, a recommended correction; it times the
  first and later answers (tag `KaonSpellCheck`, printed by the job) and puts the device's settings back. JVM tests:
  `SpellTextTest`, `KaonSpellCheckerTest` (the real dictionaries and the real session class; learned words, own words and
  taught corrections never suggested, and known only with their setting on; six languages in turn within the dictionary
  cap), `SpellCheckGateServiceTest` (the real keyboard service tells the spell checker about incognito and password fields,
  and about the incognito switch changed in the middle of a field). The device test needs Android 12 (`@SdkSuppress`).

## The minified build (first run)

The build people install is minified with R8 and its resources are shrunk; the emulator tests above run the debug build,
which is neither, with every setting pinned by `ImeRule`. Bugs of the "works in debug" kind (R8 removing or renaming
something, a default setting nobody tests) therefore need their own check: the `minified` job in `e2e.yml`.

* The `qa` build type (`app/build.gradle.kts`) is the release configuration (same R8 and resource shrinking, same
  `proguard-rules.pro`, split per ABI like the release workflow) signed with the debug key, with its own application id
  (`.qa`) and the debug-only `EditorTestActivity`. It is never published.
* `tools/ci/minified_smoke.sh` installs it on a fresh emulator, enables and selects Kaon, leaves every setting at its
  default, opens Kaon's own onboarding, walks it to the "Try it" text box (`tools/ci/ui_find.py` reads the `uiautomator`
  dump), taps the box so that the keyboard opens, then taps and slides over the keys; it repeats that in a plain editor. The
  job has five legs (all x86_64 emulators), see "What each leg tests" below. It fails when:
  * the log (all buffers) shows a Java crash of the app (`FATAL EXCEPTION`, then `Process: <package>`), a native `Fatal
    signal N` of the app (the kernel names the process by the last 15 characters of its package name, which is matched,
    so another process's signal does not fail the run), the tombstone header `>>> <package> <<<`, `ANR in <package>`, `Process <package> (pid N) has died`, or
    `am_crash` / `am_anr` / `am_proc_died` for the package (`tools/ci/crash_patterns.py`);
  * the app's process id or start time differs between the keyboard being up and the end of the typing (the system restarts
    a keyboard that died, so "a process exists" proves nothing), or no process is left;
  * the keyboard does not show within 30 s;
  * on the swipe-on legs, the neural swipe model did not run (the app logs one line, `KaonSwipe: neural swipe model ran`,
    no user data); on the swipe-off leg, any `KaonSwipe` line appears, or any native code of the APK is mapped as executable
    in the app's process (read from `/proc/<pid>/maps` after `adb root`, which is done only at that point; Android maps the libraries out of the APK, so the
    check is "an executable mapping of the app's own APK", not a library name. If the maps cannot be read the swipe-off leg
    fails rather than pass without evidence).
  A slow emulator sometimes shows a "System UI isn't responding" dialog over everything; the script presses "Wait" on any
  such dialog and looks again (an ANR of the app itself is still found in the log and fails the run).
  When the process is gone or changed, the script prints (in a collapsed group of the job log) the kills, deaths, process
  starts, activity and keyboard changes of the log, the dead process's own last lines, the emulator's free memory and memory
  pressure, and which keyboard and window have the focus. After each `am force-stop` it waits until the app's process has
  stayed the same for three checks a second apart before it clears the log: the system starts the keyboard again during the
  stop, and the death of that short-lived process, logged late, once failed a run as a crash. If it has not settled after
  20 s it clears the log all the same, but first keeps it (`unsettled-N.txt` in the artifacts) and prints a warning.
  The log is uploaded as the `minified-e2e-<api>-<target>-swipe-<on|off>` artifacts. The Java detection was proven on a throwaway branch
  with a deliberate uncaught Error; the native patterns are unit tested against realistic log lines
  (`python3 -I tools/test_crash_patterns.py`, samples in `tools/ci/samples/`, run in `ci.yml`), not against a real
  native crash.
* What each leg tests. All five install the minified `qa` APK and run the same onboarding and plain-editor scenarios.
  The `qa` build type has `SWIPE_TYPING_DEFAULT` true so that CI runs the swipe model under R8; the shipped release build
  has it false.
  * API 34, API 36, API 36 with 16 KB pages, API 36 tablet: the `qa` build as is (swipe typing on by default). Beyond the
    common checks, the swipe model must have run (log line) and, when the maps are readable, native code of the APK must be
    mapped: this is the control that shows the swipe-off check can fail.
  * API 36, shipped default (swipe off): the same `qa` build built with `-Pkaon.qaSwipeDefault=false`, so its
    swipe-typing default is the one users get. Beyond the common checks, no `KaonSwipe` line may appear and
    no native code of the APK may be mapped: the ONNX Runtime libraries are the only native code the APK loads on these
    Android versions without a path being iterated (Compose's graphics-path library is only loaded on Android 13 and older).
    That is the claim that, with swipe typing off, the swipe model's native library
    is not loaded. It says nothing about Android's or Compose's own native code.
* What it cannot be is an arm64 phone: the emulators are x86_64, so a crash in native code that only arm64 (or one CPU
  feature such as SME) reaches is invisible to it. `NeuralGuard` (in `ime/swipe`) mitigates that class of failure for the
  swipe model; it does not remove it.
* The tablet leg also runs `SplitKeyboardTest` (see above) with `NativeVoiceTest`. Its emulator is held sideways, so the
  default (Automatic) splits the keyboard there: `minified_smoke.sh` then taps and strokes across the whole width (the strokes
  start on the left half and cross the gap) instead of the centred 600 dp keyboard.
* Every leg also runs `NativeVoiceTest` on its emulator (the debug build, `connectedDebugAndroidTest` with that class only):
  voice typing's `libkaonwhisper.so` loads in the keyboard app (also with 16 KB memory pages) and its entry points refuse an
  empty path, a missing file and a file that is not a model without a crash. On a fresh install the mic key is on the
  keyboard, so a blind tap of the script can open the voice setup screen: the script logs that and closes it with Back.
* Every leg (and the API 34 keyboard job) also runs `TranslationEngineDeviceTest`: the translation engine is a download now
  (docs/TRANSLATE.md, "The engine is a download"), so E2E's `engine` job builds the x86_64 `libkaontranslate.so`, fails
  unless it is byte for byte the pin in the app, and hands it (with the English to Hindi model when it can be fetched) to the
  emulator jobs in the test APK's assets. The test puts it where a download puts it (`no_backup/translate/engine/`, read-only,
  with its pin note), checks the pin and loads it with `System.load` from there, on API 34, API 36 and API 36 with 16 KB
  pages; a copy with one changed byte is refused; with the model, a sentence goes through `TranslationService` in the
  `:translate` process. `kaonEngine=true` makes a missing engine a failure.
* Every leg also runs `OnnxRuntimeReferenceDeviceTest`: the swipe model, through `OnnxEmissionModel`, on the ONNX Runtime
  the APK carries (Kaon's reduced build, tools/onnxruntime), gives the full runtime's outputs on the 19 fixed inputs of
  `swipe/src/test/resources/swipe/ort/encoder_reference.bin` (within 1e-4), on API 34, API 36 and API 36 with 16 KB pages.
  A model that needs an operator the runtime lacks fails here instead of silently falling back to geometric swipe typing.
  The workflow "ONNX Runtime" does the same for arm64-v8a and x86_64 under qemu (docs/DECISIONS.md, "The APK's size").
* `MinifiedBuildRulesTest` (JVM, seconds) fails when a shipped source looks something up by name (`getIdentifier`,
  `Class.forName`, `ServiceLoader`...): those break under R8 and the resource shrinker unless a keep rule is added.

## Keeping CI from failing for reasons outside the code

* Robolectric's Android jars (about 150 MB each, one per SDK the tests run on) are fetched by the `build` and `voice` jobs
  before the unit tests, one at a time, with retries and a second mirror, checked against the SHA-512 pinned in
  `tools/ci/robolectric_jars.tsv`, and kept in the Actions cache (keyed on that file). Robolectric then finds them in
  `~/.m2` and downloads nothing (a jar restored from the cache is checked against its pin too, every run, and fetched
  again if it is not the pinned one): before, every test worker downloaded its own copy at once, and Maven Central answered
  with HTTP 429. When a Robolectric version or a test's `@Config(sdk = ...)` changes, add the jar to the list: the unit test
  step warns about any jar in that folder that is not listed. A failed fetch is a warning; the tests then download as before.
* `tools/ci/retry_on_download_error.sh` runs a Gradle step again only when Gradle's failure summary names a refused
  download (HTTP 429, 502, 503 or 504, "Could not resolve/download/GET"), or says tests failed and every failed test failed in
  Robolectric's jar fetcher; a download error logged anywhere else does not count. Up to four runs, 60, 120 and 240 s apart. Gradle itself tries a failed
  dependency download up to 8 times, 1 s apart at first and doubling (`gradle.properties`).
* Gradle runs with a 4 GB heap: packaging an APK after R8 in the same build ran out of 2 GB now and then
  (`OutOfMemoryError` in `ApkFlinger`, which reads each large asset into memory). The minified and size builds run with
  `--stacktrace`, so a packaging failure names its cause.
* The robot reads the keyboard's bounds again once the field has settled, and waits for them to hold still again if they
  moved: a new connection given to the field just after the keyboard appears can lay it out again (once, for a moment,
  without the navigation bar's inset), and taps computed from the earlier bounds landed a row low or on the navigation bar
  (home: the test app left, and the next touch was refused as going to another app's window). Each move is a warning in
  the job log even when the test passes (`RobotReport`, through `/data/local/tmp/kaon-robot-report.txt`), and a keyboard
  that moves more than twice after the field has settled fails the test, with the moves in the message. A skipped test
  (an assumption not met) is not a failure: no device context is recorded for it.
* A test that opens a field on a language other than English (`openEditor(language = ...)`: the Korean and Japanese
  tests) waits until the keyboard draws that layout (`InputViewEvents.shownLayout`, kept by debug builds only) before the
  first tap. As Kaon is selected again for a test, the system may hand it the subtype an earlier test left behind, and the
  keyboard follows that language: taps computed for Hangul or kana then typed the Latin letters at the same places ("rkqt"
  for 값, "t fsj" for こんにちは). When the layout is not drawn within 3 s, the test chooses it in the settings again, as a
  user would, the robot's report says so as a warning, and the keyboard's bounds are read again on the right page.

Some flakes were the keyboard's own bugs, fixed in the app: a dictionary load that finished just as the keyboard asked
again (the bar shown or hidden moves the keys, so the engine built meanwhile is out of date) dropped that question as
"loading already", and the bar stayed empty until the next key: the empty bar with the emoji panel open in
`NewDefaultsTest`. The load is now marked over before the keyboard is told, and `KdicSuggestionProviderTest` covers it.

## Gesture tests

They need the keyboard service to use the gesture classifier, which it now does. They are skipped (reported as skipped, not
passed, and before any device setup) unless the instrumentation argument `kaonGestures=true` is given (so a plain local run skips them). In CI that comes
from the repository variable `KAON_E2E_GESTURES`, which defaults to `true`; set it to `false` (Settings, Secrets and
variables, Actions, Variables) to skip them. The expectations follow `ActionPolicy` in the `:gestures` module: flick down on `e`
types `3`, flick up on a letter inserts the first predicted word for it, flick left on any letter key deletes the word
before the cursor, a slide along the space bar moves the cursor, flick down on the symbols key opens the symbols page.
The flick-up test is the loosest (it needs a word starting with the letter, not a specific one); tighten it when the
prediction engine's behaviour for it is fixed.

## Voice typing on the emulator

`VoiceMicKeyTest` checks the first tap through the real path: with the *Microphone key* switch on and no model, the key is
on the keyboard (the robot's layout includes it exactly when `voiceOffered()` says so, and the accessibility node "Dictate"
is where the robot computes it), and a real touch on it opens the voice setup screen. `VoiceSetupTest` opens that screen the
way the keyboard does and walks the microphone and download steps without downloading.

`VoiceModelOnDeviceTest` is skipped unless the instrumentation argument `kaonVoiceModel=true` is given; the keyboard job of the
e2e workflow gives it. It downloads the two model files (about 60 MB) from the `voice-models-1` release with the app's own
downloader (checked against the pins) into the app's voice folder, loads the model, transcribes a generated 3 s test signal
(silence and a 440 Hz tone, made in the test: no recording, nobody's voice) once with flash attention off and once on, and
runs the voice detector. Meanwhile it samples the native heap every 10 ms and the process's PSS every 200 ms and adds a
`dumpsys meminfo` summary while the model is loaded. The lines go to the logcat tag `KaonVoiceMem` and to
`/data/local/tmp/kaon-voice-mem.txt`; the workflow prints them at the end of the step and keeps them as
`e2e-reports/voice-memory.txt`. The files are deleted afterwards. Results: docs/VOICE.md, "Memory".

`VoicePackOnDeviceTest` needs the instrumentation argument `kaonVoicePack=true` (the keyboard job gives it) and then fails,
never skips, without its files. E2E's `voicepack` job builds the x86_64 TinyASR engine from source (compared with its pin) and
fetches the English and Hindi voice packs and both voice detectors, each checked against the catalog's SHA-256
(`tools/voice/fetch_device_test_packs.sh`); the build puts them into the androidTest APK's assets (`speech-pack/`, never the
app's). The test imports them through the offline edition's import path, then dictates `jfk.wav` at a microphone's pace with
the English pack alone and no speech model (at most 15 % word errors, no error reported), with "Show words as I speak"
(previews must come), and with "Detect the language" on only packs (the layout's pack), and loads the Hindi pack alone. Its
lines are under the logcat tag `KaonVoicePack`, printed at the end of the step and kept as `e2e-reports/voice-pack.txt`. The
packs are removed afterwards. docs/VOICE.md, "Voice packs", "On the emulator".

The same test measures "Hear quieter speech" with the real Silero detector and the real model: whisper.cpp's
`samples/jfk.wav` (a public domain recording, put into the androidTest APK's assets by the build task
`speechSampleForDeviceTests`, never into the app) made 0 to -44 dB quieter goes through Silero with the gain stage off and on,
through Silero with background sound (talkers with no user, babble or a fan after a quiet user), through Silero at four
caps of the gain (x8 to x16: when quiet speech starts, whether talkers or a distant voice start), through Silero after
knocks (also after a 1.5 s pause), during barks and after a 20 dB drop (`theVoiceDetectorWithTheBoostAfterLoudSoundsAndADrop`: the share of the
speech heard, on against off), and through three whole
dictations (`FileSessions`, the samples fed by a fake microphone: 0 dB off, -26 and -32 dB on): speech detected or not, the
transcript and its word error rate, as lines starting with "quiet speech" in the same report. Results: docs/VOICE.md,
"Hearing quieter speech". The JVM side of it is `QuietSpeechEvaluationTest`, `BackgroundSceneEvaluationTest` and
`LoudSoundsAndPausesTest` (a loud sound before or in the middle of quiet speech, knocks, barks and taps under the gain's
target, a user who drops by 20 dB, someone else who talks after the user, an utterance that reaches back kept under 30 s,
a quiet first word before a pause, through the whole session) and `TheGainNeverHearsLessTest` (over all of those scenes and
the background ones, with the energy detector and a more sensitive stand-in for Silero: the switch on gives the model all
of the user's speech the switch off does) in `:voiceengine`.

## Screenshots

`ScreenshotTour` and `SettingsScreenshotTour` (in `app/src/androidTest`) are not tests of behaviour: they walk through the
keyboard and the settings app on the emulator and take full-screen pictures, so that the design can be looked at without
a phone. Like the gesture tests they are skipped (before any device setup) unless the instrumentation argument
`kaonScreenshots=true` is given; the e2e workflow always passes it. Nothing in them asserts what is on the screen, and
a step that fails (a layout that is missing, a screen that cannot be reached, a picture that cannot be saved) is logged
under the logcat tag `KaonShots` and skipped, so the tours never fail the run. The keyboard tour includes the toolbar in the empty strip, the emoji panel, the skin-tone popup, the Undo chip, and the suggestion bar with this version's defaults (sentence starters, the mic at its right end when the add-on is installed, the emoji key and no globe with one layout), the copied-text chip and the comma's settings gear (light pass; the screen is the emulator's, so the tablet job shows the unfolded width). They add about a minute and a half.

Where the pictures are: the tours write PNGs to `/data/local/tmp/kaon-shots` on the emulator (a directory the shell owns;
the test APK's own storage is deleted when Gradle uninstalls the APKs). The workflow pulls that directory with `adb pull`
into `app/build/ui-screenshots`, together with `screenshot-log.txt` (the `KaonShots` log lines), and uploads it as the
artifact `ui-screenshots` (kept 14 days, uploaded whether the tests passed or not). Locally:

    adb shell rm -rf /data/local/tmp/kaon-shots   # first: pictures of an earlier run would be mixed in
    ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.kaonScreenshots=true \
        -Pandroid.testInstrumentationRunnerArguments.class=io.github.namanwtf.kaon.e2e.ScreenshotTour
    adb pull /data/local/tmp/kaon-shots .

Each picture is taken with `UiAutomation.takeScreenshot()` and streamed into the shell directory (`dd of=...` through
`executeShellCommandRw`); if that fails, `screencap -p` is used.

Files are named `NN-name-mode.png`, numbered in the order taken, so they sort:

* `01` to `33`, `ScreenshotTour`, keyboard in the Kaon palette: `01` to `27` from `keyboardTourLight`, `28` to `33` from
  `keyboardTourDark` (two tests, so that each has its own time limit). Light mode: letters, shifted, symbols 1 and 2, number row,
  suggestions strip with typed text, flick hints, key preview (finger down), long-press popup (finger down), swipe typing
  mid-stroke (finger still down) and the result, one-handed mode, Material You colours, then the layouts `fr_azerty`,
  `de_qwertz`, `ru_jcuken`, `hi_inscript`, `ar_standard`, `he_standard`, `tr_q`, `uk_jcuken`, `hi_latn_qwerty` (Hinglish; a few letters typed in each),
  then the email, URL, password, number and phone fields. Dark mode (`cmd uimode night yes`): letters, symbols 1,
  suggestions, popup, the black palette and Material You. Each pass ends with a theme of each gallery family
  (`theme-<id>-<mode>`: Sage, Dawn, High contrast, Dunes and Linen in light mode; Ocean, Aurora, Black outline, Yellow on
  black, Starlight and Tide in dark mode). The device's day/night setting is put back afterwards.
* `40` to `59` (light) and `60` to `79` (dark), `SettingsScreenshotTour`: the home screen, then each screen reachable from it
  (typing, gestures, appearance, languages, voice, privacy, about, the licences), most of them also scrolled down. The dark
  run covers home, gestures, appearance and languages.
* `90` and up, the first-run setup, which opens on its "Try it" step on the emulator (Kaon is already switched on and
  selected), with the keyboard up, then the "Make it yours" step and the way back.

A layout id that is not in the build is skipped. The tours switch layouts with the globe key (the keyboard only changes
language that way) and put the keyboard back on English before they end, because the keyboard service outlives the test.

## Kaon Bench

`./gradlew kaonBench` measures prediction, keystroke savings, auto-correct under simulated taps, swipe, flick-up words, emoji
and cost on held-out text, and regenerates [BENCHMARK.md](BENCHMARK.md) and `docs/benchmark/kaon-bench.json`. It is not part
of `./gradlew test` (only the deterministic `BenchBaselineTest` is). On the emulator, `BenchTimingTest` logs the per-key cost
in the E2E run, and `HeadToHeadBench` (skipped unless the argument `kaonH2HPackage` is given) is what the hand-run
`bench-keyboards.yml` workflow uses to type on Kaon and other keyboards alike. See BENCHMARK.md for the definitions.

## Adding a test

    @RunWith(AndroidJUnit4::class)
    class MyTest : KeyboardTestBase() {
        @get:Rule val ime = ImeRule { /* settings this test needs */ }

        @Test fun typesSomething() {
            val keyboard = openEditor()          // field with the keyboard up
            keyboard.type("hello")
            keyboard.assertText("hello")
        }
    }

Keep tests deterministic: assert with `assertText` or `Waits.until` (they poll), never with a fixed sleep, and set every
setting the outcome depends on.
