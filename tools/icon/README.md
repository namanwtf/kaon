# App icons

The launcher icons of Kaon and Kaon Voice are the Kaon mark (`tools/readme/kaon-mark.svg`): a key on a dark disc, with a
particle's orbit around it. Kaon's key carries the K, Kaon Voice's a microphone.

- `python3 -I tools/icon/make_icon.py` writes each app's adaptive icon layers (`ic_launcher_background`, `_foreground`
  and `_monochrome` in `res/drawable`, all vectors) and an SVG of each whole icon here (`kaon.svg`, `voice.svg`).
  The monochrome layer is the one-colour icon of themed launchers (Android 13 and later).
- `node tools/icon/store_icon.js tools/icon/kaon.svg fastlane/metadata/android/en-US/images/icon.png` renders the store
  icon (needs Node.js with Playwright).

Change the script, not the files it writes.
