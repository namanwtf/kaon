Run 47899131255 on 2026-12-07, Kaon at `fd951b56ca5e`; Android 14 (API 34) x86_64 emulator, Pixel 6 profile.

| metric | AnySoftKeyboard 1.13.1059 | AOSP LatinIME 14 | FlorisBoard 0.5.2 | HeliBoard 4.2 | Kaon 0.1.8-debug |
|---|---|---|---|---|---|
| clean typing: right words changed | - | 0.00 % | 0.00 % | - | 0.00 % |
| n1: WER before correction (taps as typed) | - | 41.46 % | 3.10 % | - | 3.10 % |
| n1: committed WER | - | 27.49 % | 3.10 % | - | 0.67 % |
| n1: false-correction rate | - | 0.00 % | 0.00 % | - | 0.00 % |
| n2: WER before correction | - | 57.43 % | 29.49 % | - | 29.49 % |
| n2: committed WER | - | 35.03 % | 31.93 % | - | 14.41 % |
| n2: false-correction rate | - | 0.52 % | 3.46 % | - | 0.94 % |
| n3: WER before correction | - | 46.34 % | 8.20 % | - | 8.43 % |
| n3: committed WER | - | 28.60 % | 11.75 % | - | 5.54 % |
| n3: false-correction rate | - | 0.41 % | 4.59 % | - | 1.69 % |
| next word in the strip (top-3, 20 sentences) | - | 54.86 % | not measurable | - | 0.00 % |
| completion in the strip after 1 letter | - | 78.51 % | not measurable | - | 0.00 % |
| completion in the strip after 2 letters | - | 88.78 % | not measurable | - | 0.00 % |
| completion in the strip after 3 letters | - | 86.15 % | not measurable | - | 0.00 % |
| keystroke savings (ideal user, 20 sentences) | - | 50.07 % | not measurable | - | 0.00 % |
| tap to text, p50 | - | 23 ms | 28 ms | - | 210 ms |
| tap to text, p95 | - | 112 ms | 95 ms | - | 342 ms |
| letter keys found by calibration | - | 25 | 26 | - | 26 |
| status | partial: the harness could not find the letter keys | complete | complete | partial: the harness could not find the letter keys | complete |

Swipe, Kaon 0.1.8-debug: top-1 95.00 % of 60 words (complete).

Packages and checksums: AnySoftKeyboard `com.menny.android.anysoftkeyboard` 1.13.1059 (code 9771), APK sha256 `760a8e92c4ca0d8be82cd45c8c17870ce9ca47cd6fc288a6fb60fec18722e446`; AOSP LatinIME `com.android.inputmethod.latin` 14 (code 30), preinstalled or built from the branch; FlorisBoard `dev.patrickgold.florisboard` 0.5.2 (code 117), APK sha256 `139624e579018e7fb28fc946cd7740096d964d4b97d88f65ffd37e1b23d20de0`; HeliBoard `helium314.keyboard` 4.2 (code 4201), APK sha256 `69b2b2fb349934371b1ed2d3569541cc0bda987f8aaf5eb5f5b157961f76de86`; Kaon `io.github.namanwtf.kaon.debug` 0.1.8-debug (code 108), preinstalled or built from the branch; Kaon `io.github.namanwtf.kaon.debug` 0.1.8-debug (code 108), preinstalled or built from the branch.

* FUTO Keyboard: not run: no official release APK with a published checksum that CI can pin and verify; its licence (FUTO Source First 1.1) was not what stopped it.
* Unexpected Keyboard: not run: no word suggestions or auto-correct to measure.
* Thumb-Key: not run: no word suggestions or auto-correct to measure.
