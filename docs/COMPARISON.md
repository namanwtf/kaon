# How Kaon compares

Kaon 0.1.33 next to the keyboards people most often choose instead: Gboard, Microsoft SwiftKey and Samsung Keyboard, and the
open-source HeliBoard, FlorisBoard, FUTO Keyboard, AnySoftKeyboard, CleverKeys and Urik. The table was first checked on
7 December 2026 (Kaon 0.1.9) and refreshed on **19 December 2026** for Kaon 0.1.33. Keyboards change, so if a cell is out of
date, please open an issue with a link.

**How it was checked.** For the open-source keyboards, their own repositories: README, licence, release notes,
`AndroidManifest.xml`, strings and code. The permission rows read the source manifests on 7 December and were not read again;
a library can add a permission when the app is built, and the finished APKs were not inspected. For Gboard, SwiftKey, Samsung
and BlackBerry, the official help pages listed below, read through search summaries (marked **(S)**) because those sites could
not be opened from the build machine; a few news articles were read in full. A cell marked **?** could not be verified and is
left open rather than guessed. **N\*** means nothing was found in the source code, release notes or help pages, not a statement
by the project.

Key: **Y** yes · **N** no · **P** partly · **?** not verified

| | Kaon | Gboard | SwiftKey | Samsung | HeliBoard | FlorisBoard | FUTO | AnySoftKeyboard | CleverKeys | Urik |
|---|---|---|---|---|---|---|---|---|---|---|
| OSI open-source licence | Y, GPL-3.0 [1] | N [23] | N [32] | N [37] | Y, GPL-3.0 [2] | Y, Apache-2.0 [5] | N, source-first [8] | Y, Apache-2.0 [12] | Y, GPL-3.0 [13] | Y, GPL-3.0 [14] |
| No `INTERNET` permission | N, used only when you tap [1] | N [15][16][17] | N [27] | ? | Y [2][3] | Y [6] | Y [9][10] | Y [12] | Y [13] | Y [14] |
| No account | Y [1] | Y [16] | P, backup needs a Microsoft account [55] | ? [36] | Y [3] | Y [6] | Y [11] | Y [12] | Y [13] | Y [14] |
| Word suggestions and auto-correct | Y [1] | Y | Y | Y | Y [2] | N, planned for 0.6 [5][43] | Y [40] | Y [12] | Y [44] | Y [45] |
| Type in several languages at once | Y, up to 3, same alphabet [1] | Y (S) [20] | Y (S) [56] | ? | Y [2] | N [5] | Y (S) [63] | ? | P, two for swipe [44] | P, merged dictionaries [45] |
| Languages, as each states it | 54 (63 layouts) [1] | 900+ in 2019 [23] | 700+ (S) [56] | ? | ? | ? | ? | ? [12] | 21 for swipe [44] | 19 [45] |
| Offline voice typing built in | Y, multilingual [1] | P, supported Pixels [17][49] | P, English beta [52] | P, Galaxy only [35] | N, hands off [4] | N, hands off [7] | Y, Whisper models [11][64] | N, hands off [12] | P, English pack [44] | N [45] |
| Dictation tidied (fillers, self-corrections) | Y, on the phone, rules [1] | P, Rambler, Pixel 11 [49] | P, beta, after you stop [52] | ? | N | N | N\* [40] | N | N\* [44] | N |
| Translation inside the keyboard | Y, offline, 11 languages, a download [1] | P, online (S) [50] | P, online; offline via another app (S) [54] | Y, chat translation, offline packs (S) [57][58] | N\* | N, backlog [43] | N\* [40] | N\* | N\* [44] | N\* [45] |
| AI writing tools (proofread, rewrite, tone) | P, light grammar rules, English [1] | Y, Gemini Nano phones, device or cloud (S) [47][48] | Y, Copilot, online (S) [53] | Y, Writing assist (S) [57] | N\* | N\* | N\* [40] | N\* | N\* | N\* |
| Spell checker for other apps | Y, since 0.1.30 [1] | ? | ? | ? | Y [2] | N [5] | ? | ? | ? | ? |
| Swipe typing with an open-source engine | Y, opt-in [1] | N, closed [22] | N, closed [29] | N, closed [34] | P, closed library you add [2] | P, old engine, English; rework in 0.7+ [7][43] | P, source-available [8][40] | Y [12] | Y [13][44] | Y [14] |
| Words on the keys that you flick up | Y [1] | N\* | N\* | N\* | N\* [4] | N\* [7] | N\* [11] | N\* [12] | N\* [13] | N\* [14] |
| Emoji for whole phrases, on the phone | Y, English [1] | P, words; phrases ? [21] | ? | ? | P, words [2][4] | P, names [7] | P, one word [11][40] | P, `:tag` [12] | N\* [13] | P, search only [14] |
| GIFs and stickers | N [1] | Y (S) [51] | Y (S) [60] | Y (S) [59] | N\* | N, backlog [43] | N\* [40] | N\* | N\* | N\* |
| Handwriting | N [1] | P, some languages (S) [51] | ? | Y (S) [59] | N\* | N, backlog [43] | N\* [40] | N\* | N\* | N\* |
| Chinese or Japanese input | N [1] | Y [23] | ? | ? | ? | ? | Y [40] | ? | ? | ? |
| Hinglish with its own dictionary | Y [1] | Y [20] | Y [30] | ? | P, layout only [4] | N\* | P, name only [11] | N [12] | N\* | N\* |
| Type in Latin letters, get an Indian script | Y, 7 languages [1] | ? | Y [30] | ? | N\* | N\* | N\* | N\* | N\* | N\* |
| Slide from backspace deletes word by word | Y [1] | Y [18] | Y [28] | ? | Y [4][41] | Y [7] | Y [11] | P [12] | P [13] | Y [14] |
| Drag the space bar to move the cursor | Y [1] | Y [18] | P, hold space [28] | Y [34] | Y [4] | Y [7] | Y [11] | Y [12] | Y [13] | Y [14] |
| Split keyboard on big screens | Y [1] | Y [19] | Y [26] | Y [33] | Y [4][41] | N\* [7] | Y [11] | Y [12] | N\* [13] | Y [14] |
| Floating keyboard | Y, since 0.1.26 [1] | Y (S) [61] | ? | Y (S) [59] | Y [41] | P, 0.6 alpha [42] | ? | ? | ? | ? |
| Edit your own layouts | N [1] | N\* | N\* | N\* | Y [2] | N, backlog [43] | Y [40] | P, add-on packs [12] | Y, XML [44] | ? |
| Clipboard history | N, by design; last copy offered once [1] | Y [51] | Y (S) [53] | Y (S) [59] | Y [2] | Y [5][42] | Y, searchable, images [40] | ? | Y [44] | Y, encrypted [45] |
| Learned words encrypted on the phone | Y [1] | ? | ? | ? | N\* [4] | N\* [7] | N\* [11] | N\* [12] | P, backups only [13] | Y [14] |
| No background work | Y [1] | N [16][24] | N [27] | ? | P [3] | Y\* [6] | P [9][10] | Y\* [12] | ? | ? |
<<<<<<< HEAD
| Clipboard history | P, opt-in, after 0.1.33 [1] | Y | Y | Y | Y [2] | Y [7] | Y [11] | ? | Y [13] | Y [14] |
=======
| Works before the first unlock after a restart | Y, since 0.1.27 [1] | ? | ? | ? | ? | P, a "bfu mode" [42] | ? | ? | ? | ? |
>>>>>>> origin/market-audit
| Signed releases outside the app stores | Y [1] | N\* | N\* | N\* | Y [2] | Y [5] | Y [8] | P, F-Droid [12] | Y [13] | P, F-Droid [14] |
| Updates and downloads from inside the app | Y, on tap [1] | N, Play | N, Play | N, Galaxy Store | N | N | P [10] | N | N | N |
| Still developed | Y | Y | Y | Y | Y [41] | Y [42] | Y [40] | ? [12] | Y [44] | N, on hiatus [45] |

## Notes

* **Licence.** FUTO's "Source First License 1.1-kb" allows changes for non-commercial use and sharing only free of charge,
  so it is not an OSI licence [8]. FUTO says its new swipe engine, FUTO Swipe, is released for use in other open-source
  projects [40].
* **Network.** Kaon goes online only when you tap Check for updates or a Download: the speech model, a translation language
  (with the translation engine the first time) and the language packs of the 21 languages added in 0.1.32. Settings, Updates,
  What's downloaded lists every file with its size and a Delete button, and says what a download will fetch before it starts. A
  switch to check for updates when the settings open is off by default. There are no analytics or crash reports, and CI fails a
  build that puts network code outside the `:updater` module [1]. Gboard sends standard voice typing to Google, and its federated
  learning is on by default [16][17]. SwiftKey sends anonymous usage statistics and crash reports [27]; since 31 May 2026 its
  Backup & Sync needs a Microsoft account and OneDrive, and without one the data stays on the phone [55]. FUTO's source manifest
  has no `INTERNET`; its update check is compiled off [9][10].
* **Voice typing.** Kaon uses whisper.cpp with the multilingual Whisper base model, downloaded once (about 57 MB) and checked
  against a SHA-256 built into the app. Since 0.1.33 the mic turns into a stop button while it listens, the screen stays on for up
  to 3 minutes of dictation, and what was heard is kept for 5 minutes if dictation is interrupted. It covers many languages, but
  accuracy per language has not been measured [1]. Gboard's on-device "advanced voice typing" is documented for supported Pixels
  in six languages [17]; its newer Rambler (Pixel 11) removes fillers and self-corrections in about a dozen languages, Hindi and
  English-Hindi switching included, and offline keeps only basic cleanup and punctuation [49]. SwiftKey's "AI voice" beta
  (9.13.16.4, September 2026) works offline after a model download of about 163 MB, tidies the text after you stop, shows no live
  text, and is reported as English only [52]. Samsung voice input has offline language packs on Galaxy phones [35]. FUTO imports
  Whisper models from its site [11][64]; CleverKeys imports an English Moonshine pack (about 45 or 142 MB) [44]. HeliBoard,
  FlorisBoard and AnySoftKeyboard switch to another app's voice input.
* **Translation.** Kaon's runs on the phone with Mozilla's Bergamot engine: Hindi, Spanish, French, German, Portuguese,
  Italian, Russian, Arabic, Bengali, Tamil and Telugu, each with English both ways; each language is a download of about 29 to
  50 MB, and the engine (7.6 MB) comes with the first one [1]. Gboard's translate-as-you-type is reported as online only [50];
  SwiftKey's Translator is online unless the separate Microsoft Translator app is installed [54]; Samsung's chat translation
  runs on the phone once a language pack is downloaded, with "Process data only on device" available [57][58].
* **Writing tools.** Gboard offers Proofread, Rephrase, Professional, Friendly, Emojify, Elaborate and Shorten on phones with
  Gemini Nano, "on your device or in the cloud" [47]; on the Pixel 11 it adds drafts in your own style and smart replies from what
  is on screen, processed "on your device and in the cloud", not in the EEA [48]. SwiftKey's Tone and Compose use Copilot online
  [53]. Kaon has rules only: its/it's and similar pairs picked by the sentence, "alot", "should of", and grammar marks in its spell
  checker, English only [1].
* **Swipe typing.** Kaon's is off by default; on 16 719 swipes drawn by people (FUTO's public test split) it gets 89.4 % right
  first [1]. FUTO reports top-1 errors of 7.38 % for FUTO Swipe against 11.05 % for Gboard on its own test [40]; that is not the
  same test as Kaon's, but it suggests Kaon's swipe is behind FUTO's and near Gboard's. HeliBoard's glide typing works "only with
  closed source library", which is "not included in the app" [2]. FlorisBoard plans a new glide typing for 0.7 or later [43].
* **Several languages at once.** Kaon mixes up to three switched-on languages of the same alphabet (English with Hinglish,
  Spanish or German, for example) since 0.1.19; different alphabets are not mixed [1].
* **Words you flick up.** No other keyboard in the table has it in its help pages or source; FUTO, FlorisBoard and Urik use
  flicks for single characters. The BlackBerry Keyboard for Android had flick-up word suggestions [38] and reached end of
  life in 2022 [39].
* **Emoji.** HeliBoard needs an emoji dictionary you download [2], FlorisBoard matches emoji names [7], FUTO looks up one
  emoji for the current or previous word and since 0.1.29.1 searches emoji in several languages [11][40]. Kaon's phrases and
  topics are English only. Kaon cannot put images into apps, so it has no GIFs or stickers [1].
* **Clipboard.** Kaon keeps no clipboard history on purpose: text copied in the last minute is offered once as a chip, held in
  memory only while it shows [1]. FUTO's history is searchable and can hold images [40]; CleverKeys' is unlimited, with pins and
  export [44]; Urik's is encrypted [45].
* **Encryption.** Urik documents an encrypted SQLCipher word database and AES-256 with the Android Keystore [14][45]. CleverKeys
  encrypts its backup files [13].
* **Background work.** Gboard trains its federated model while the phone is charging, on Wi-Fi and idle [16][24]. HeliBoard
  keeps the standard boot, locale and package receivers, with no scheduled jobs found [3]. FUTO declares boot, wake-lock and
  foreground-service permissions; its update job and training worker are switched off in the code [9][10].
* **Hinglish and Indian scripts.** HeliBoard's Hinglish layout notes "there is no LM yet" [4]. FUTO lists Hinglish but has no
  Hinglish word list in its repository [11]. Kaon's spellings come from native speakers' romanisations (Dakshina) and still await
  a review by native speakers; typing in Latin letters writes Hindi, Bengali, Marathi, Tamil, Telugu, Gujarati or Kannada in its
  script (62 to 75 % right on space for the newer six, 96 % for Hindi) [1].
* **Before the first unlock.** Kaon types the lock-screen password with your own layouts and look before the first unlock
  after a restart, learning nothing [1]. FlorisBoard's release notes mention a "bfu mode" [42].
* **Distribution.** Google has announced that apps on certified Android phones must come from verified developers, whatever
  the source; F-Droid's open letter of 24 February 2026 says this starts in September 2026 and opposes it [62]. How it applies to
  Kaon's own signed APKs was not checked.
* **Urik** is on an indefinite hiatus; its last releases stay available [45].

## Where the others are ahead

<<<<<<< HEAD
* Six of the open-source keyboards here have no `INTERNET` permission at all; Kaon holds it for updates and the speech model.
* Gboard and SwiftKey are far more mature: more languages, proven swipe typing, typing in several languages at once.
* HeliBoard, AnySoftKeyboard, CleverKeys and Urik suggest in more than one language at once; Kaon in one at a time.
* Kaon's clipboard history is opt-in (off by default) and sees only what is on the clipboard when the keyboard opens or its
  panel opens, never in the background ([PRIVACY.md](PRIVACY.md#clipboard-history)): copies made in a row in another app are
  not all caught, as the others' always-listening histories catch them; and it keeps text only.
* Kaon is young and has had little real-phone testing, swipe typing is opt-in, and it is not on F-Droid yet.
=======
* Six of the open-source keyboards here have no `INTERNET` permission at all; Kaon holds it for updates and downloads.
* Gboard, SwiftKey and Samsung are far more mature: many more languages (Chinese and Japanese among them), handwriting, GIFs
  and stickers, AI writing tools, and years of real-phone use.
* Clipboard history is left out of Kaon on purpose; every other keyboard here that was checked has it.
* FUTO, HeliBoard and CleverKeys let you edit layouts; Kaon does not.
* FUTO reports a more accurate swipe engine than Kaon's and Gboard's [40]. On an emulator, Kaon's auto-correct was behind
  HeliBoard's and AOSP's under heavier noise before it learned where taps land, and has not been re-measured since [1].
* Kaon is young and has had little real-phone testing, swipe typing is opt-in, and it is not on F-Droid or Google Play.
>>>>>>> origin/market-audit

## Sources

1 to 39 were read on 7 December 2026; 40 to 64 on 19 December 2026. **(S)**: read through a search summary of the page.

1. Kaon 0.1.33: [README.md](../README.md), [CHANGELOG.md](../CHANGELOG.md), [docs/VOICE.md](VOICE.md), [docs/TRANSLATE.md](TRANSLATE.md), [docs/MULTILANGUAGE.md](MULTILANGUAGE.md), [docs/BENCHMARK.md](BENCHMARK.md), [docs/DECISIONS.md](DECISIONS.md), `app/src/main/AndroidManifest.xml`, the settings registry in `app/src/main/kotlin/io/github/namanwtf/kaon/ui/state/registry/`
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
40. FUTO Keyboard release notes 0.1.27 to 0.1.30 (clipboard history with search and images, FUTO Swipe and its benchmark, Chinese and Japanese, theme editor, custom layouts, multilingual emoji search): https://github.com/futo-org/android-keyboard/releases
41. HeliBoard release notes 4.0 to 4.3-beta2 (delete swipe by words, split keyboard fix, floating keyboard handles, spell checker): https://github.com/Helium314/HeliBoard/releases
42. FlorisBoard release notes 0.5.0 to 0.6.0-alpha02 ("word suggestions and spell checking are not included", clipboard history, floating window, "bfu mode"): https://github.com/florisboard/florisboard/releases
43. FlorisBoard roadmap (suggestions in 0.6, glide typing in 0.7+, backlog: layout editor, voice, translation, stickers/GIFs, handwriting): https://github.com/florisboard/florisboard/blob/main/ROADMAP.md
44. CleverKeys README, v2.0.0 (21 swipe languages, primary and secondary language, Moonshine voice packs, clipboard history, XML layouts): https://github.com/tribixbite/CleverKeys
45. Urik README (indefinite hiatus, 19 languages, merged dictionaries, encrypted clipboard history): https://github.com/urikdev/Urik
46. AnySoftKeyboard README (incognito, voice, language packs): https://github.com/AnySoftKeyboard/AnySoftKeyboard
47. (S) Use writing tools with Gboard: https://support.google.com/gboard/answer/16515540; About proofread with Gboard: https://support.google.com/gboard/answer/14164531
48. Pixel 11 Gboard personalised suggestions, 9to5Google, 20 August 2026: https://9to5google.com/2026/08/20/pixel-11-personalized-suggestions/
49. (S) Rambler voice input on Gboard: https://support.google.com/gboard/answer/17468539
50. (S) Gboard translate as you type: https://support.google.com/gboard/answer/7421372; online only (press): https://androidcentral.com/apps-software/how-to-use-gboard-to-automatically-translate-as-you-type
51. (S) Gboard Emoji Kitchen, stickers and clipboard (press): https://www.xda-developers.com/gboard-gains-1500-emoji-kitchen-stickers-smart-clipboard-suggestions-smart-compose/; handwriting: https://support.google.com/nexus/answer/6122956
52. SwiftKey AI voice beta, 9to5Google, 15 September 2026: https://9to5google.com/2026/09/15/swiftkey-ai-voice-pixel-11-rambler-copy-android/
53. (S) SwiftKey Tone (Copilot): https://support.microsoft.com/en-us/swiftkey-keyboard/how-to-use-tone-in-microsoft-swiftkey-keyboard; clipboard (press): https://tech.yahoo.com/apps/articles/tried-swiftkey-month-features-made-134311328.html
54. (S) SwiftKey Translator: https://support.microsoft.com/en-US/SwiftKey-Keyboard/how-to-use-microsoft-translator-with-your-microsoft-swiftkey-keyboard
55. (S) SwiftKey account retirement, 31 May 2026: https://support.microsoft.com/en-US/SwiftKey-Keyboard/account and https://heise.de/-11217783
56. (S) SwiftKey with more than one language: https://support.microsoft.com/en-us/swiftkey-keyboard/how-to-use-microsoft-swiftkey-keyboard-with-more-than-one-language; 700+ languages: https://www.microsoft.com/swiftkey
57. (S) Samsung Writing assist and chat translation: https://www.samsung.com/us/support/answer/ANS10000943/
58. (S) Samsung on-device and cloud Galaxy AI features: https://www.samsung.com/ae/support/mobile-devices/how-to-distinguish-between-on-device-functions-and-cloud-based-functions-among-new-ai-features/; on-device only (press): https://androidauthority.com/samsung-galaxy-ai-on-device-only-3488445
59. (S) Samsung keyboard on Galaxy tablets (handwriting, clipboard, translation provider): https://www.samsung.com/us/support/answer/ANS10002016; toolbar with GIFs and stickers: https://www.samsung.com/ca/support/mobile-devices/galaxy-phone-adjust-samsung-keyboard-settings/; floating keyboard: https://www.samsung.com/uk/support/mobile-devices/how-do-i-use-the-keyboard-on-my-phone
60. (S) SwiftKey GIFs: https://support.microsoft.com/en-us/swiftkey-keyboard/how-to-add-and-search-for-gifs-in-microsoft-swiftkey-keyboard; stickers: https://support.microsoft.com/en-us/swiftkey-keyboard/how-to-use-stickers-with-your-microsoft-swiftkey-keyboard
61. (S) Gboard floating mode (press): https://www.androidcentral.com/how-get-out-one-handed-mode-or-floating-mode-gboard
62. (S) F-Droid, An Open Letter Opposing Android Developer Verification, 24 February 2026: https://f-droid.org/en/2026/02/24/open-letter-opposing-developer-verification.html
63. (S) FUTO Keyboard FAQ (multilingual typing): https://docs.keyboard.futo.org/troubleshooting/faq
64. (S) FUTO Voice Input README (Whisper, languages): https://github.com/futo-org/voice-input

Clipboard history for Gboard, SwiftKey and Samsung was common knowledge from the apps themselves on 7 December and is now
sourced above. Kaon's own speed and accuracy figures, against published numbers for the big keyboards, are in the
[Kaon Bench](BENCHMARK.md).
