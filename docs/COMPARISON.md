# How Kaon compares

Kaon next to the keyboards people most often choose instead: Gboard, Microsoft SwiftKey and Samsung Keyboard, and the
open-source HeliBoard, FlorisBoard, FUTO Keyboard, AnySoftKeyboard, CleverKeys and Urik. Everything here was checked on
**7 December 2026**. Keyboards change, so if a cell is out of date, please open an issue with a link.

**How it was checked.** For the open-source keyboards, their own repositories: README, licence, `AndroidManifest.xml`,
strings and code. The permission rows read the source manifests; a library can add a permission when the app is built,
and the finished APKs were not inspected. For Gboard, SwiftKey, Samsung and BlackBerry, the official help pages listed below,
read through search summaries (marked **(S)**) because those sites could not be opened from the build machine. A cell
marked **?** could not be verified and is left open rather than guessed. **N\*** means nothing was found in the source code,
not a statement by the project.

Key: **Y** yes · **N** no · **P** partly · **?** not verified

| | Kaon | Gboard | SwiftKey | Samsung | HeliBoard | FlorisBoard | FUTO | AnySoftKeyboard | CleverKeys | Urik |
|---|---|---|---|---|---|---|---|---|---|---|
| OSI open-source licence | Y, GPL-3.0 [1] | N [23] | N [32] | N [37] | Y, GPL-3.0 [2] | Y, Apache-2.0 [5] | N, source-first [8] | Y, Apache-2.0 [12] | Y, GPL-3.0 [13] | Y, GPL-3.0 [14] |
| No `INTERNET` permission | N, used only when you tap [1] | N [15][16][17] | N [27] | ? | Y [2][3] | Y [6] | Y [9][10] | Y [12] | Y [13] | Y [14] |
| No account | Y [1] | Y [16] | P, optional [26] | ? [36] | Y [3] | Y [6] | Y [11] | Y [12] | Y [13] | Y [14] |
| Offline voice typing built in | Y, multilingual [1] | P, supported Pixels [17] | N, not documented [25] | P, Galaxy only [35] | N, hands off [4] | N, hands off [7] | Y, English bundled [11] | N, hands off [12] | P, English pack [13] | N [14] |
| Swipe typing with an open-source engine | Y, opt-in [1] | N, closed [22] | N, closed [29] | N, closed [34] | P, closed library you add [2] | Y [7] | P, source-available [8] | Y [12] | Y [13] | Y [14] |
| Words on the keys that you flick up | Y [1] | N\* | N\* | N\* | N\* [4] | N\* [7] | N\* [11] | N\* [12] | N\* [13] | N\* [14] |
| Emoji for whole phrases, on the phone | Y, English [1] | P, words; phrases ? [21] | ? | ? | P, words [2][4] | P, names [7] | P, one word [11] | P, `:tag` [12] | N\* [13] | P, search only [14] |
| Hinglish with its own dictionary | Y [1] | Y [20] | Y [30] | ? | P, layout only [4] | N\* | P, name only [11] | N [12] | N\* | N\* |
| Slide from backspace deletes word by word | Y [1] | Y [18] | Y [28] | ? | Y [4] | Y [7] | Y [11] | P [12] | P [13] | Y [14] |
| Drag the space bar to move the cursor | Y [1] | Y [18] | P, hold space [28] | Y [34] | Y [4] | Y [7] | Y [11] | Y [12] | Y [13] | Y [14] |
| Split keyboard on big screens | Y, since 0.1.9 [1] | Y [19] | Y [26] | Y [33] | Y [4] | N\* [7] | Y [11] | Y [12] | N\* [13] | Y [14] |
| Learned words encrypted on the phone | Y, since 0.1.9 [1] | ? | ? | ? | N\* [4] | N\* [7] | N\* [11] | N\* [12] | P, backups only [13] | Y [14] |
| No background work | Y [1] | N [16][24] | N [27] | ? | P [3] | Y\* [6] | P [9][10] | Y\* [12] | ? | ? |
| Clipboard history | P, opt-in, after 0.1.33 [1] | Y | Y | Y | Y [2] | Y [7] | Y [11] | ? | Y [13] | Y [14] |
| Signed releases outside the app stores | Y [1] | N\* | N\* | N\* | Y [2] | Y [5] | Y [8] | P, F-Droid [12] | Y [13] | P, F-Droid [14] |
| Updates from inside the app | Y, on tap [1] | N, Play | N, Play | N, Galaxy Store | N | N | P [10] | N | N | N |

## Notes

* **Licence.** FUTO's "Source First License 1.1-kb" allows changes for non-commercial use and sharing only free of charge,
  so it is not an OSI licence [8].
* **Network.** Kaon goes online only when you tap Check for updates, Download or Download speech model; a switch to check
  when the settings open is off by default. There are no analytics or crash reports, and CI fails a build that puts network
  code outside the `:updater` module [1]. Gboard sends standard voice typing to Google, and its federated learning is on by
  default [16][17]. SwiftKey sends anonymous usage statistics and crash reports, and Backup & Sync is optional [26][27]. FUTO's
  source manifest has no `INTERNET`; its update check is compiled off [9][10].
* **Voice typing.** Kaon uses whisper.cpp with the multilingual Whisper base model, downloaded once (about 57 MB) and checked
  against a SHA-256 built into the app. It covers many languages, but accuracy per language has not been measured, and on the
  Hinglish layout it writes Devanagari [1]. Gboard's on-device "advanced voice typing" is documented for supported Pixels in English,
  French, German, Italian, Japanese and Spanish [17]. Samsung voice input has offline language packs on Galaxy phones [35].
  FUTO bundles an English Whisper model and imports others [11]; CleverKeys imports an English Moonshine pack [13]. HeliBoard,
  FlorisBoard and AnySoftKeyboard switch to another app's voice input.
* **Swipe typing.** Kaon's is off by default. HeliBoard's glide typing works "only with closed source library", which is
  "not included in the app" [2].
* **Words you flick up.** No other keyboard in the table has it in its help pages or source; FUTO, FlorisBoard and Urik use
  flicks for single characters. The BlackBerry Keyboard for Android had flick-up word suggestions [38] and reached end of
  life in 2022 [39].
* **Emoji.** HeliBoard needs an emoji dictionary you download [2], FlorisBoard matches emoji names [7], FUTO looks up one
  emoji for the current or previous word [11]. Kaon's phrases and topics are English only.
* **Encryption.** Urik documents an encrypted SQLCipher word database and AES-256 with the Android Keystore [14]. CleverKeys
  encrypts its backup files [13].
* **Background work.** Gboard trains its federated model while the phone is charging, on Wi-Fi and idle [16][24]. HeliBoard
  keeps the standard boot, locale and package receivers, with no scheduled jobs found [3]. FUTO declares boot, wake-lock and
  foreground-service permissions; its update job and training worker are switched off in the code [9][10].
* **Hinglish.** HeliBoard's Hinglish layout notes "there is no LM yet" [4]. FUTO lists Hinglish but has no Hinglish word list
  in its repository [11]. Kaon's spellings come from native speakers' romanisations (Dakshina) and still await a review by
  native speakers [1].

## Where the others are ahead

* Six of the open-source keyboards here have no `INTERNET` permission at all; Kaon holds it for updates and the speech model.
* Gboard and SwiftKey are far more mature: more languages, proven swipe typing, typing in several languages at once.
* HeliBoard, AnySoftKeyboard, CleverKeys and Urik suggest in more than one language at once; Kaon in one at a time.
* Kaon's clipboard history is opt-in (off by default) and sees only what is on the clipboard when the keyboard opens or its
  panel opens, never in the background ([PRIVACY.md](PRIVACY.md#clipboard-history)): copies made in a row in another app are
  not all caught, as the others' always-listening histories catch them; and it keeps text only.
* Kaon is young and has had little real-phone testing, swipe typing is opt-in, and it is not on F-Droid yet.

## Sources

All read on 7 December 2026. **(S)**: read through a search summary of the official page.

1. Kaon: [README.md](../README.md), [CHANGELOG.md](../CHANGELOG.md), [docs/VOICE.md](VOICE.md), [docs/DECISIONS.md](DECISIONS.md), `app/src/main/AndroidManifest.xml`
2. HeliBoard README: https://github.com/Helium314/HeliBoard
3. HeliBoard manifest: https://github.com/Helium314/HeliBoard/blob/main/app/src/main/AndroidManifest.xml
4. HeliBoard strings and method.xml: https://github.com/Helium314/HeliBoard/blob/main/app/src/main/res/values/strings.xml
5. FlorisBoard README: https://github.com/florisboard/florisboard
6. FlorisBoard manifest: https://github.com/florisboard/florisboard/blob/main/app/src/main/AndroidManifest.xml
7. FlorisBoard strings: https://github.com/florisboard/florisboard/blob/main/app/src/main/res/values/strings.xml
8. FUTO Keyboard README and LICENSE.md: https://github.com/futo-org/android-keyboard
9. FUTO manifests: https://github.com/futo-org/android-keyboard/blob/master/java/AndroidManifest.xml
10. FUTO build.gradle (`UPDATE_CHECKING_NETWORK`), UpdateChecking.kt, TrainingWorker.kt: https://github.com/futo-org/android-keyboard
11. FUTO source: voice models (Models.kt), EmojiDictionary.kt, LayoutEngine.kt, strings, dictionaries: https://github.com/futo-org/android-keyboard
12. AnySoftKeyboard README, licence, manifest, strings, language packs: https://github.com/AnySoftKeyboard/AnySoftKeyboard
13. CleverKeys README, manifest, strings, BackupCrypto.kt: https://github.com/tribixbite/CleverKeys
14. Urik README, manifest, build file: https://github.com/urikdev/Urik
15. (S) Gboard Data safety: https://play.google.com/store/apps/datasafety?id=com.google.android.inputmethod.latin
16. (S) Learn how Gboard gets better: https://support.google.com/gboard/answer/12373137
17. (S) Gboard voice typing: https://support.google.com/gboard/answer/11197787 and https://support.google.com/gboard/answer/2781851
18. (S) Gboard space bar: https://support.google.com/gboard/answer/2842292; gesture delete (press): https://techwiser.com/best-gboard-tips-and-tricks/amp
19. (S) Split keyboard on Pixel Tablet: https://support.google.com/googlepixeltablet/answer/13555948
20. (S) Gboard languages: https://support.google.com/gboard/answer/6380730
21. (S) Gboard emoji suggestions (press): https://9to5google.com/2020/10/02/gboard-for-android-adds-extra-emoji-suggestions-to-word-and-spelling-bar/
22. (S) Gboard glide typing: https://support.google.com/gboard/answer/2811346
23. (S) Gboard: https://en.wikipedia.org/wiki/Gboard
24. (S) Federated learning: https://research.google/blog/federated-learning-collaborative-machine-learning-without-centralized-training-data/
25. (S) SwiftKey voice to text: https://support.microsoft.com/en-us/swiftkey-keyboard/how-do-i-use-voice-to-text-with-microsoft-swiftkey-keyboard
26. (S) SwiftKey Backup & Sync: https://support.microsoft.com/en-us/swiftkey-keyboard/how-to-use-backup-sync-in-microsoft-swiftkey-keyboard
27. (S) SwiftKey data collected: https://support.microsoft.com/en-us/swiftkey-keyboard/what-data-is-collected-sent-while-using-microsoft-swiftkey-keyboard
28. (S) SwiftKey gestures: https://support.microsoft.com/en-us/swiftkey-keyboard/what-gestures-can-i-use-on-my-microsoft-swiftkey-keyboard
29. (S) SwiftKey Flow: https://support.microsoft.com/en-gb/topic/what-is-flow-and-how-do-i-enable-it-with-microsoft-swiftkey-keyboard-3dd7b33e-4caf-4e05-afc1-74cf82df80ba
30. (S) SwiftKey transliteration: https://support.microsoft.com/en-us/topic/which-languages-support-transliteration-and-how-does-it-work-in-microsoft-swiftkey-for-android-00819751-f597-4f17-b38c-3d2e1a8c946e
31. (S) SwiftKey Data safety (third-party copy): https://mixrank.com/playstore/apps/com.touchtype.swiftkey
32. (S) SwiftKey: https://en.wikipedia.org/wiki/Microsoft_SwiftKey
33. (S) Samsung split keyboard: https://www.samsung.com/uk/support/mobile-devices/how-to-change-the-split-keyboard-on-my-galaxy/
34. (S) Samsung swipe or cursor control: https://www.samsung.com/nz/support/mobile-devices/enabling-swype-mode-in-samsung-keyboard-settings/
35. (S) Samsung voice input: https://www.samsung.com/us/support/answer/ANS10001592
36. (S) Samsung keyboard sync ended (press): https://www.sammobile.com/news/samsung-cloud-no-longer-syncs-samsung-keyboard-data-and-that-is-a-shame/
37. (S) Samsung Keyboard on the Galaxy Store: https://galaxystore.samsung.com/detail/com.samsung.android.honeyboard
38. (S) BlackBerry Keyboard help: https://docs.blackberry.com/en/apps-for-android/keyboard/latest/help/vmw1479407276458/cst1480026762760
39. (S) BlackBerry software lifecycle: https://blackberry.com/software-lifecycle

Clipboard history for Gboard, SwiftKey and Samsung is common knowledge from the apps themselves and is not separately sourced.
Kaon's own speed and accuracy figures, against published numbers for the big keyboards, will be in the Kaon Bench.
