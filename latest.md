Run 50573820961 on 2026-12-20, Kaon at `0965dc39a955`; Android 14 (API 34) x86_64 emulator, Pixel 6 profile.

| metric | AnySoftKeyboard 1.13.1059 | AOSP LatinIME 14 | FlorisBoard 0.5.2 | HeliBoard 4.2 | Kaon 0.1.33-debug |
|---|---|---|---|---|---|
| clean typing: right words changed | - | 0.00 % | 0.00 % | 0.00 % | 0.00 % |
| n1: WER before correction (taps as typed) | - | 6.74 % | 3.09 % | 6.46 % | 2.53 % |
| n1: committed WER | - | 2.81 % | 3.09 % | 3.09 % | 0.56 % |
| n1: false-correction rate | - | 0.30 % | 0.00 % | 0.60 % | 0.58 % |
| n2: WER before correction | - | - | 30.03 % | 31.13 % | 30.85 % |
| n2: committed WER | - | - | 31.40 % | 5.79 % | 11.57 % |
| n2: false-correction rate | - | - | 1.97 % | 0.00 % | 0.80 % |
| n3: WER before correction | - | 11.35 % | 17.18 % | 13.19 % | 8.90 % |
| n3: committed WER | - | 3.37 % | 17.79 % | 2.15 % | 4.91 % |
| n3: false-correction rate | - | 0.00 % | 0.74 % | 0.00 % | 0.00 % |
| next word in the strip (top-3, 20 sentences) | - | 0.74 % | not measurable | 13.24 % | 21.32 % |
| completion in the strip after 1 letter | - | 29.37 % | not measurable | 28.57 % | 42.86 % |
| completion in the strip after 2 letters | - | 49.00 % | not measurable | 45.00 % | 53.00 % |
| completion in the strip after 3 letters | - | 53.62 % | not measurable | 52.17 % | 59.42 % |
| keystroke savings (ideal user, 20 sentences) | - | 19.52 % | not measurable | 20.93 % | 41.57 % |
| tap to text, p50 | - | 166 ms | 189 ms | 143 ms | 112 ms |
| tap to text, p95 | - | 247 ms | 290 ms | 223 ms | 159 ms |
| letter keys found by calibration | - | 26 | 26 | 26 | 26 |
| status | partial: the harness could not find the letter keys | partial: n2 stopped with an error | complete | complete | complete |

Swipe, Kaon 0.1.33-debug: top-1 - % of - words (partial: swipe stopped with an error).

Packages and checksums: AnySoftKeyboard `com.menny.android.anysoftkeyboard` 1.13.1059 (code 9771), APK sha256 `760a8e92c4ca0d8be82cd45c8c17870ce9ca47cd6fc288a6fb60fec18722e446`; AOSP LatinIME `com.android.inputmethod.latin` 14 (code 30), preinstalled or built from the branch; FlorisBoard `dev.patrickgold.florisboard` 0.5.2 (code 117), APK sha256 `139624e579018e7fb28fc946cd7740096d964d4b97d88f65ffd37e1b23d20de0`; HeliBoard `helium314.keyboard` 4.2 (code 4201), APK sha256 `69b2b2fb349934371b1ed2d3569541cc0bda987f8aaf5eb5f5b157961f76de86`; Kaon `io.github.namanwtf.kaon.debug` 0.1.33-debug (code 133), preinstalled or built from the branch; Kaon `io.github.namanwtf.kaon.debug` 0.1.33-debug (code 133), preinstalled or built from the branch.

* FUTO Keyboard: not run: no official release APK with a published checksum that CI can pin and verify; its licence (FUTO Source First 1.1) was not what stopped it.
* Unexpected Keyboard: not run: no word suggestions or auto-correct to measure.
* Thumb-Key: not run: no word suggestions or auto-correct to measure.
