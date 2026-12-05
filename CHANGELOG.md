# Changelog

## 0.1.0

First release of Kaon.

## Unreleased

### Added

- Voice typing in the keyboard, through the optional Kaon Voice add-on: a microphone key next to the space bar (letters
  pages of text fields only, off in password, email and address fields), tap to start and tap to stop. Dictation state
  (listening, working, error, add-on missing) shows on the key and in the suggestion strip, with partial text. The
  result is inserted as one step, never sent, and one backspace undoes it.
- Settings, Voice typing: what the add-on is, its status, a link to its release page, and switches for the microphone
  key, live text and automatic language detection.

### Privacy

- The keyboard still declares no `INTERNET` and no `RECORD_AUDIO`; the microphone permission is requested by the
  add-on's own setup screen. Dictated words are learned only outside incognito mode and password fields.
