Run 47910456339 on 2026-12-07, Kaon at `611c83e69fda`; Android 14 (API 34) x86_64 emulator, Pixel 6 profile.

| metric | AnySoftKeyboard 1.13.1059 | AOSP LatinIME 14 | FlorisBoard 0.5.2 | HeliBoard 4.2 | Kaon 0.1.8-debug |
|---|---|---|---|---|---|
| clean typing: right words changed | - | 0.00 % | 0.00 % | - | 0.00 % |
| n1: WER before correction (taps as typed) | - | 4.88 % | 3.10 % | - | 3.10 % |
| n1: committed WER | - | 0.22 % | 3.10 % | - | 0.67 % |
| n1: false-correction rate | - | 0.00 % | 0.00 % | - | 0.00 % |
| n2: WER before correction | - | - | 30.82 % | - | 30.16 % |
| n2: committed WER | - | - | 31.93 % | - | 14.41 % |
| n2: false-correction rate | - | - | 1.60 % | - | 0.63 % |
| n3: WER before correction | - | - | 10.42 % | - | 9.98 % |
| n3: committed WER | - | - | 11.75 % | - | 5.54 % |
| n3: false-correction rate | - | - | 1.49 % | - | 0.49 % |
| next word in the strip (top-3, 20 sentences) | - | - | not measurable | - | 71.53 % |
| completion in the strip after 1 letter | - | - | not measurable | - | 68.94 % |
| completion in the strip after 2 letters | - | - | not measurable | - | 86.92 % |
| completion in the strip after 3 letters | - | - | not measurable | - | 90.28 % |
| keystroke savings (ideal user, 20 sentences) | - | - | not measurable | - | 69.11 % |
| tap to text, p50 | - | 201 ms | 198 ms | - | 115 ms |
| tap to text, p95 | - | 300 ms | 293 ms | - | 163 ms |
| letter keys found by calibration | - | 26 | 26 | - | 26 |
| status | partial: the harness could not find the letter keys | partial: the run stopped before the end | complete | partial: the harness could not find the letter keys | complete |

Swipe, Kaon 0.1.8-debug: top-1 95.00 % of 60 words (complete).

Packages and checksums: AnySoftKeyboard `com.menny.android.anysoftkeyboard` 1.13.1059 (code 9771), APK sha256 `760a8e92c4ca0d8be82cd45c8c17870ce9ca47cd6fc288a6fb60fec18722e446`; AOSP LatinIME `com.android.inputmethod.latin` 14 (code 30), preinstalled or built from the branch; FlorisBoard `dev.patrickgold.florisboard` 0.5.2 (code 117), APK sha256 `139624e579018e7fb28fc946cd7740096d964d4b97d88f65ffd37e1b23d20de0`; HeliBoard `helium314.keyboard` 4.2 (code 4201), APK sha256 `69b2b2fb349934371b1ed2d3569541cc0bda987f8aaf5eb5f5b157961f76de86`; Kaon `io.github.namanwtf.kaon.debug` 0.1.8-debug (code 108), preinstalled or built from the branch; Kaon `io.github.namanwtf.kaon.debug` 0.1.8-debug (code 108), preinstalled or built from the branch.

* FUTO Keyboard: not run: no official release APK with a published checksum that CI can pin and verify; its licence (FUTO Source First 1.1) was not what stopped it.
* Unexpected Keyboard: not run: no word suggestions or auto-correct to measure.
* Thumb-Key: not run: no word suggestions or auto-correct to measure.
