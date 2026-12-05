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
* `SwipeTypingTest`: sliding through the letters of `world`, `quick`, `this` types exactly that word and a space; two
  swipes; backspace removes a swiped word; taps still work with swipe typing on. `hello` and `there` are written but
  `@Ignore`d: on a perfect path through the key centres the neural decoder returns `help` before `hello` and `the` before
  `there` (reproduced on the JVM with the `:swipe` engine and the app's word list; the geometric fallback gets both). Remove
  the `@Ignore` when the decoder ranks them first.
* `GestureTest`: flick up, swipe left to delete a word, swipe down, space-bar trackpad. Skipped until the gesture classifier
  is wired into the keyboard service (see below).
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
