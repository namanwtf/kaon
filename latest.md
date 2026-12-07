Run 47895413605 on 2026-12-07, Kaon at `18633ac6c987`; Android 14 (API 34) x86_64 emulator, Pixel 6 profile.

| metric | AOSP LatinIME 14 | FlorisBoard 0.5.2 | HeliBoard 4.2 | Kaon 0.1.8-debug |
|---|---|---|---|---|
| clean typing: right words changed | - | - | - | - |
| n1: WER before correction (taps as typed) | - | - | - | - |
| n1: committed WER | - | - | - | - |
| n1: false-correction rate | - | - | - | - |
| n2: WER before correction | - | - | - | - |
| n2: committed WER | - | - | - | - |
| n2: false-correction rate | - | - | - | - |
| n3: WER before correction | - | - | - | - |
| n3: committed WER | - | - | - | - |
| n3: false-correction rate | - | - | - | - |
| next word in the strip (top-3, 20 sentences) | - | - | - | - |
| completion in the strip after 1 letter | - | - | - | - |
| completion in the strip after 2 letters | - | - | - | - |
| completion in the strip after 3 letters | - | - | - | - |
| keystroke savings (ideal user, 20 sentences) | - | - | - | - |
| tap to text, p50 | - | - | - | - |
| tap to text, p95 | - | - | - | - |
| letter keys found by calibration | - | - | - | - |
| status | partial: no result (see the job's instrument.txt) | partial: no result (see the job's instrument.txt) | partial: the harness could not find the letter keys | partial: no result (see the job's instrument.txt) |

Swipe, Kaon 0.1.8-debug: top-1 95.00 % of 60 words (complete).

Packages and checksums: AOSP LatinIME `com.android.inputmethod.latin` 14 (code 30), preinstalled or built from the branch; FlorisBoard `dev.patrickgold.florisboard` 0.5.2 (code 117), APK sha256 `139624e579018e7fb28fc946cd7740096d964d4b97d88f65ffd37e1b23d20de0`; HeliBoard `helium314.keyboard` 4.2 (code 4201), APK sha256 `69b2b2fb349934371b1ed2d3569541cc0bda987f8aaf5eb5f5b157961f76de86`; Kaon `io.github.namanwtf.kaon.debug` 0.1.8-debug (code 108), preinstalled or built from the branch; Kaon `io.github.namanwtf.kaon.debug` 0.1.8-debug (code 108), preinstalled or built from the branch.

* FUTO Keyboard: not run: no official release APK with a published checksum that CI can pin and verify; its licence (FUTO Source First 1.1) was not what stopped it.
* Unexpected Keyboard: not run: no word suggestions or auto-correct to measure.
* Thumb-Key: not run: no word suggestions or auto-correct to measure.
