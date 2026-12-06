# Contributing to Kaon

Thanks for helping. Kaon is a private, battery-friendly keyboard, so a few rules matter more than usual.

## Ground rules

* **No network, except the update check the user taps.** The one network feature is Settings, Updates (`:updater` and
  `app/.../updates`, see `docs/UPDATES.md`): it runs only on a tap, talks only to GitHub over HTTPS, and sends nothing
  of the user's. Network code (`java.net`, sockets, HTTP libraries) may exist only in `:updater`, the keyboard service
  must never reach it, and `INTERNET` is declared only by the keyboard (never the Kaon Voice add-on); CI fails if that
  changes (`NetworkIsolationTest`, `tools/privacy_check.py`). Do not add analytics, crash reporters, or anything else that
  talks to a server.
* **No background work.** No wake locks, polling or foreground services. The only services are the keyboard itself and
  the Kaon Voice add-on's dictation service.
* **Learned data stays on the device** and is never learned in incognito or password fields.
* **Everything is built in CI.** For a small change you can just open a pull request: the checks (build, unit tests,
  lint, privacy check, and emulator tests for code changes) run for you.
* To run tests locally you need a JDK 21 and the Android SDK (`ANDROID_HOME` set). Then `./gradlew test` runs the whole
  unit suite, and for one module, for example `./gradlew :prediction:test` (also `:swipe`, `:gestures`, `:voicecleanup`, `:updater`).
* Keep pull requests small and focused, and describe what changed and why in the commit message.
* Kaon is GPL-3.0. Do not paste in code you cannot license that way, and do not copy code from other keyboards. The
  few third-party pieces are credited in the README and `NOTICE` files.

## Good first contributions

Look for issues labelled **good first issue**. Typical ones:

* **A keyboard layout.** A layout is a plain text file in `app/src/main/assets/layouts/` (the format is described in the
  documentation comment of `LayoutParser`). A new language also needs a `<subtype>` entry in
  `app/src/main/res/xml/method.xml`, a label string, and its id in `ShippedLayoutsTest`. No app logic changes.
  Reviewing the layouts that already ship is just as useful: Hindi is marked experimental, and Arabic and Hebrew need a
  native speaker's eye. Missing languages (Bengali, Tamil, Thai, Korean and more) are welcome.
* **Dictionary quality.** Word lists are built by `tools/dicts/build_dicts.py` from wordfreq data (Python needed; see
  `tools/dicts/README.md`). The `.kdic` files are committed, so a fix means changing the generator and regenerating.
  Spotting bad entries or missing common words is valuable.
* **Voice clean-up rules.** Filler words and self-correction phrases for more languages (`voicecleanup`; only English
  and Hindi exist so far), with tests.
* **Translations** of the app: copy `strings.xml` and `strings_ui.xml` into `values-<language>/` and translate them,
  including the keyboard names (`subtype_*`).
* **Testing on a real phone** and reporting what happens: device, Android version, and the exact steps.

## Pull request checklist

* [ ] Tests added or updated for behaviour changes.
* [ ] The unit tests pass (or CI is green).
* [ ] No new permissions, no new network use (the update check is the only one), no tracking.
* [ ] Docs updated when behaviour changes (`docs/`, module `docs/` folders), and a line in `CHANGELOG.md` for
      user-visible changes (add an "Unreleased" section at the top if there is none).

## Reporting problems

Open an issue with your device, Android version, the app you were typing in, and what you expected. Please do not paste
private text. For a security problem, do not post details in a public issue: open one titled "security" with no
details and ask for a private way to send them.
