# Testing

Kaon is tested at three levels. Each pull request runs all of them in GitHub Actions.

| Level | Where | Runs in | Workflow |
|---|---|---|---|
| Pure logic: dictionary, prediction, swipe decoder, gesture classifier, dictation clean-up | `prediction`, `swipe`, `gestures`, `voicecleanup` | JVM, seconds | `ci.yml` |
| Keyboard logic: layouts, geometry, shift, typing brain (`InputLogic`), settings | `app/src/test` | JVM (no device) | `ci.yml` |
| End to end: the real keyboard on an emulator, typed on with injected touches | `app/src/androidTest` | Android 14 emulator | `e2e.yml` |

Lint (`lintDebug`) and the privacy check (no network permission, no trackers) are in `ci.yml`.

## Running the emulator tests

In CI: `e2e.yml` runs on every pull request and on pushes to `main` (not for changes that only touch docs). It boots an
API 34 x86_64 emulator with hardware acceleration (`reactivecircus/android-emulator-runner`, KVM), animations off, and runs

    ./gradlew :app:connectedDebugAndroidTest

The same run takes pictures of the keyboard and the settings app (see "Screenshots" below) and uploads them as `ui-screenshots`.

When something fails, the job uploads `e2e-reports` (the HTML and XML test results, the emulator's logcat and
`dumpsys input_method`), pass or fail.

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
* `SettingsSmokeTest`: the settings app renders its home screen, the gestures screen opens and a switch changes the
  preference the keyboard reads. The screen texts are looked up by string resource name (`ui_home_tagline`,
  `ui_nav_gestures`, `ui_gestures_title`, `ui_g_flick`); a missing string or node fails the test. Each switch row is one
  toggleable node whose merged text holds its title and summary, which is what the test matches.

## Gesture tests

They need the keyboard service to use the gesture classifier, which it now does. They are skipped (reported as skipped, not
passed, and before any device setup) unless the instrumentation argument `kaonGestures=true` is given (so a plain local run skips them). In CI that comes
from the repository variable `KAON_E2E_GESTURES`, which defaults to `true`; set it to `false` (Settings, Secrets and
variables, Actions, Variables) to skip them. The expectations follow `ActionPolicy` in the `:gestures` module: flick down on `e`
types `3`, flick up on a letter inserts the first predicted word for it, flick left on any letter key deletes the word
before the cursor, a slide along the space bar moves the cursor, flick down on the symbols key opens the symbols page.
The flick-up test is the loosest (it needs a word starting with the letter, not a specific one); tighten it when the
prediction engine's behaviour for it is fixed.

## Screenshots

`ScreenshotTour` and `SettingsScreenshotTour` (in `app/src/androidTest`) are not tests of behaviour: they walk through the
keyboard and the settings app on the emulator and take full-screen pictures, so that the design can be looked at without
a phone. Like the gesture tests they are skipped (before any device setup) unless the instrumentation argument
`kaonScreenshots=true` is given; the e2e workflow always passes it. Nothing in them asserts what is on the screen, and
a step that fails (a layout that is missing, a screen that cannot be reached, a picture that cannot be saved) is logged
under the logcat tag `KaonShots` and skipped, so the tours never fail the run. They add about a minute and a half.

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

* `01` to `32`, `ScreenshotTour`, keyboard in the Kaon palette: `01` to `26` from `keyboardTourLight`, `27` to `32` from
  `keyboardTourDark` (two tests, so that each has its own time limit). Light mode: letters, shifted, symbols 1 and 2, number row,
  suggestions strip with typed text, flick hints, key preview (finger down), long-press popup (finger down), swipe typing
  mid-stroke (finger still down) and the result, one-handed mode, Material You colours, then the layouts `fr_azerty`,
  `de_qwertz`, `ru_jcuken`, `hi_inscript`, `ar_standard`, `he_standard`, `tr_q`, `uk_jcuken` (a few letters typed in each),
  then the email, URL, password, number and phone fields. Dark mode (`cmd uimode night yes`): letters, symbols 1,
  suggestions, popup, the black palette and Material You. The device's day/night setting is put back afterwards.
* `40` to `59` (light) and `60` to `79` (dark), `SettingsScreenshotTour`: the home screen, then each screen reachable from it
  (typing, gestures, appearance, languages, voice, privacy, about, the licences), most of them also scrolled down. The dark
  run covers home, gestures, appearance and languages.
* `90` and up, the first-run setup, which opens on its "Try it" step on the emulator (Kaon is already switched on and
  selected), with the keyboard up, then the "Make it yours" step and the way back.

A layout id that is not in the build is skipped. The tours switch layouts with the globe key (the keyboard only changes
language that way) and put the keyboard back on English before they end, because the keyboard service outlives the test.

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
