# Offline translation

Translation inside the keyboard: you type or paste text, pick the languages on a small bar above the strip, and the
translation is shown there and put into the field with one tap. Everything runs on the phone. What you type is never sent
anywhere: the only things Kaon ever downloads for it are the model files and the engine, on your tap, from Kaon's own GitHub
releases.

It is **off for everyone** until a language is downloaded in Settings, Translation. Without a downloaded language the keyboard
is exactly 0.1.30 (no button, no engine, no extra process; an off-is-exact test holds it).

This page is the design note (the research and the decisions) and the description of what was built.

## The decision

| | Bergamot (Firefox Translations) | OPUS-MT, ONNX int8 |
|---|---|---|
| Engine | C++ (Marian, SentencePiece, the sentence splitter), built with the NDK into `libkaontranslate.so` | ONNX Runtime 1.23.0, already in the APK for swipe; SentencePiece would have to be written in Kotlin |
| APK growth | none since the engine became a download (below); the library itself is **7.9 MB** on arm64-v8a (stripped), 8.1 MB on x86_64; no engine on armeabi-v7a | about 0 (Kotlin only) |
| Model per direction | **14 MB** download, 20 MB on the phone (tiny: Hindi, Bengali, Tamil, Telugu); 23–25 MB / 34–36 MB (base-memory: the European languages and Arabic) | en-hi: encoder 51 MB + decoder 58 MB = **109 MB** (quantised encoder_model + decoder_model_merged of `Xenova/opus-mt-en-hi`) |
| A language (both ways) | Hindi **29 MB** download, 42 MB on the phone | Hindi about 218 MB |
| Quality, English↔Hindi | en-hi BLEU 32.3 / COMET 79.3, hi-en BLEU 33.8 / COMET 86.7 | en-hi BLEU 12.4 / COMET 60.0, hi-en BLEU 17.4 / COMET 74.6 |
| Pairs needed here | all 22 directions are released: hi, es, fr, de, pt, it, ru, ar, bn, ta, te, each way | no en-ta, en-te, en-bn models of OPUS-MT's main series |
| Licence | code MPL-2.0; **models MPL-2.0** ("The model files are distributed under the MPL 2.0 license", mozilla/translations README) | code MIT; models CC-BY 4.0 |

The quality numbers are Mozilla's own evaluation of the same test sets for both systems (flores, the archived
`mozilla/firefox-translations-models` evaluation, `bleu-results.md` and `comet-results.md`, averages over the datasets of a
pair). The current registry gives the shipped en-hi model 35.6 BLEU / 0.790 COMET-22 on flores200-plus.

**Bergamot wins**: a seventh of the download for Hindi, much better English↔Hindi, every pair asked for, and models that may
be redistributed. The cost is the native library (7.9 MB on arm64, downloaded with the first language, see "The engine is a
download") and a C++ build in CI, which the NDK the voice engine already uses can do. OPUS-MT was rejected on size (a 218 MB download for one language) and on Hindi quality. Nothing else
small and permissively licensed was close: NLLB-200 distilled 600M is CC-BY-NC (not redistributable for this) and about
600 MB even quantised; MADLAD and M2M-100 are larger still.

**Hinglish.** The Hindi models were trained on Devanagari. Hindi typed in Latin letters went through hi-en mostly untranslated
("mujhe nahi pata ki woh kab aayega" came back as itself), while the same sentences written in Devanagari first by Kaon's own
Latin-to-Devanagari table (the one of the "Hindi (Latin to Devanagari)" layout) came back right ("I don't know when he will
come"): 7 of 8 test sentences good against 0 of 8. So Hindi in Latin letters is transliterated word by word before it is
translated (`Hinglish` in `:translate`). English loanwords suffer ("wait" becomes वैट, translated as "VAT").

**Speed and memory (measured on this computer, estimated for a phone).** The engine ran here on an x86_64 server core
(Xeon 2.1 GHz, AVX-512, one thread): loading en-hi and translating one short sentence took 0.19 s; 50 sentences of 8–12
words in one call took 0.13 s more (about 3 ms a sentence); the process peaked at 119 MB with Firefox's 128 MB workspace.
The figures of "Performance" below come from the host library through JNI (one sentence per call, as the keyboard
calls it) and an assumed factor for a mid-range phone; no phone or ARM emulator was available here.

## Where the models come from

**Not in the APK.** A language is downloaded only when you tap Download in Settings, Translation, after a confirmation that
names every part and where it comes from, for example:

> Download Hindi?
> • Hindi ↔ English translation: 6 files (models, vocabularies, word lists), 29.0 MB, from github.com/namanwtf/kaon (Mozilla's translation models)
> • Translation engine (arm64-v8a), 7.6 MB, from github.com/namanwtf/kaon (built by Kaon from Mozilla's Bergamot sources)
> In all 36.5 MB to download, 49.8 MB on this phone, in Kaon's private storage. Each file is checked against the SHA-256 in the app. […]

Sizes are in MB of 1,048,576 bytes, rounded up, as everywhere in Settings (the engine's 7,885,864 bytes show as 7.6 MB).
The engine line is there only for the first language (or after the engine was deleted, or an update pinned another one).
Both directions with English come together, then the engine: the models first, so that a release that is not published yet
leaves nothing behind. Models whose engine did not come (deleted, not published yet, or another one pinned) stay and say so:
"on this phone (29.0 MB), but it needs the translation engine (7.6 MB to download) to translate", with *Download engine* and
Delete, and they are listed in *What's downloaded* the same way. While it downloads the row shows the file being fetched and the megabytes done of the total, with Cancel; once on the
phone it shows what is stored ("6 model files, 42 MB on the phone"), and the engine has a row of its own with its size and
Delete. Settings, Updates, *What's downloaded* lists the same with their sources.

**Hosting: Kaon's own GitHub release**, tag `translate-models-2` (0.1.31 to 0.1.37: `translate-models-1`, the eleven first
languages; see "More languages" below), a pre-release that is never marked latest (like `voice-models-1`). The app asks only
`https://github.com/namanwtf/kaon/releases/download/translate-models-2/<file>` (for a file of the first eleven languages, also
`.../translate-models-1/<file>` when that answers "not found", docs/UPDATES.md), which
github.com redirects to its download hosts: the same hosts as the updater, no new one. The files are Mozilla's, unchanged
(gzip compressed, as Mozilla publishes them); MPL-2.0 allows the redistribution, and the release carries Mozilla's licence
text and a note of where each file comes from. **Creating the release is the owner's step**:
`tools/translate/make_catalog.py --stage DIR` downloads the chosen models from Mozilla's registry, checks them against the
registry's hashes and writes the catalog with the pins (already done: the catalog is committed).
`tools/translate/publish_models.sh [--dest DIR]` fetches the 293 files of the catalog (2.1 GB) from Mozilla's bucket, checks
each against its pin, its size and its unpacked size, adds Mozilla's licence and a note, and prints the `gh release create
translate-models-2 --prerelease --latest=false ...` command; with `--run` it creates the release itself (refusing when it
exists) and checks every published file against its pin again. **Until the release exists**, Download gets HTTP 404 for
the language's first file and Settings, Translation says calmly "language downloads are not available yet" (its own state,
`LanguageModelState.NotPublished`, not an error), with *Check again* and *Dismiss*. Nothing is retried and nothing goes online
by itself; with no language on the phone the keyboard shows no Translate button. A 404 for a later file (a release with a
file missing) stays an error.

**Checked against pins in the app.** The catalog, `translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv`,
is compiled into the app: for every file its name, its SHA-256 and its size. The download reuses the updater's
`ModelDownloader` (`:updater`): HTTPS only, github.com and its two download hosts only (every redirect checked), a size
limit per file, `<name>.part` while it downloads, kept on a failed connection and continued with a `Range` request, deleted
on Cancel, on a wrong SHA-256 or when too big. Only after the SHA-256 matched is the file unpacked (gzip, its own CRC and a
size limit) into its final name, with a pin note next to it; a file without a matching note, or whose size is not the
unpacked size in the catalog (cut short or changed on the phone), counts as missing, so the next Download fetches it again.
A file that unpacks to another size is refused. Delete, and refreshing the list, run on a thread of their own: deleting one
language does not wait for the download of another (deleting the language being downloaded cancels it first).

**Stored** in the app's private no-backup folder, `no_backup/translate/<direction>/` (the engine in `no_backup/translate/engine/`):
other apps cannot read it and Android's backup leaves it out. Settings, Translation shows each language's size on the phone
and deletes it. Deleting the last language deletes the engine too; deleting the engine alone keeps the models, and the
languages then say they need the engine (Download fetches only it).

## More languages

Since the release after 0.1.37 the catalog has 37 more languages, 48 in all, each with English both ways and through English
with each other: Japanese, Korean, Chinese in Simplified and in Traditional characters, Turkish, Dutch, Polish, Indonesian,
Vietnamese, Ukrainian, Persian, Urdu, Marathi, Gujarati, Thai, Kannada, Malayalam, Malay, Filipino, Romanian, Hungarian,
Greek, Czech, Swedish, Hebrew, Bulgarian, Catalan, Danish, Basque, Finnish, Galician, Icelandic, Lithuanian, Latvian,
Norwegian Bokmål, Slovak and Slovenian. They are Mozilla's Firefox Translations models too, chosen the same way by
`tools/translate/make_catalog.py` from Mozilla's registry (December 2026): a released model each way, Android's where Mozilla
marks one, else the smallest (tiny before base-memory). Same engine, same licence (MPL-2.0, redistributable, compatible with
Kaon's GPL-3.0), same download path; the only new thing the engine is given is a vocabulary for each side: the newer
Japanese, Korean and Chinese models (English to Japanese, Korean and Chinese, and both ways for Traditional Chinese) have a
`srcvocab` and a `trgvocab` instead of one `vocab` (`EngineConfig.yaml` writes both, the Firefox way). CI's engine job runs
the real English-Japanese models both ways and Japanese to Hindi through English (`BergamotEngineTest`).

| Language | Models (Mozilla's architecture) | Download, MB | Mozilla: chrF / COMET22, English to it | back to English | Here: chrF / BLEU, English to it | back to English |
|---|---|---|---|---|---|---|
| Japanese | base-memory, 2 vocabularies to Japanese | 74.4 | 39.6 / 0.900 | 56.3 / 0.862 | 31.7 / 35.2 | 48.4 / 19.0 |
| Korean | base-memory, 2 vocabularies to Korean | 75.3 | 38.0 / 0.871 | 56.8 / 0.864 | 28.9 / 32.0 | 56.1 / 26.4 |
| Chinese (Simplified) | base-memory, 2 vocabularies to Chinese | 75.0 | 33.1 / 0.863 | 57.4 / 0.860 | 25.7 / 28.9 | 55.6 / 23.3 |
| Chinese (Traditional) | base-memory, 2 vocabularies both ways | 74.2 | 28.4 / 0.870 | 55.1 / 0.849 | 19.1 / 21.1 | 50.8 / 19.9 |
| Turkish | tiny | 30.3 | 62.2 / 0.875 | 60.8 / 0.866 | 56.3 / 18.7 | 55.0 / 26.0 |
| Dutch | base-memory | 51.6 | 58.4 / 0.865 | 59.3 / 0.866 | 55.5 / 26.2 | 59.0 / 28.9 |
| Polish | base-memory | 50.4 | 52.2 / 0.868 | 56.9 / 0.847 | 45.2 / 15.3 | 52.7 / 20.7 |
| Indonesian | tiny | 29.8 | 71.2 / 0.905 | 65.5 / 0.874 | 67.1 / 39.6 | 63.0 / 33.9 |
| Vietnamese | base-memory to vi, tiny back | 42.1 | 60.5 / 0.871 | 59.1 / 0.849 | 57.2 / 39.6 | 56.7 / 30.9 |
| Ukrainian | base-memory to uk, tiny back | 39.7 | 59.5 / 0.879 | 61.8 / 0.846 | 57.4 / 28.9 | 55.1 / 25.2 |
| Persian | tiny | 30.6 | 53.3 / 0.846 | 60.3 / 0.857 | 47.8 / 19.9 | 52.2 / 21.7 |
| Urdu | base-memory | 49.7 | 52.7 / 0.832 | 59.6 / 0.848 | 51.1 / 22.6 | 59.9 / 31.7 |
| Marathi | base-memory | 49.8 | 55.3 / 0.760 | 60.9 / 0.864 | 50.6 / 12.2 | 59.2 / 31.2 |
| Gujarati | tiny | 30.0 | 55.8 / 0.861 | 60.8 / 0.870 | 46.5 / 10.5 | 54.7 / 22.8 |
| Thai | base-memory | 50.7 | 56.0 / 0.859 | 57.6 / 0.865 | 46.4 / 50.7 | 55.1 / 24.2 |
| Kannada | tiny | 30.5 | 58.1 / 0.843 | 57.0 / 0.843 | 43.5 / 4.3 | 51.5 / 20.7 |
| Malayalam | tiny | 29.8 | 59.0 / 0.868 | 57.8 / 0.849 | 47.3 / 8.9 | 53.0 / 21.2 |
| Malay | tiny | 30.6 | 69.0 / 0.881 | 65.0 / 0.866 | 71.4 / 46.5 | 63.9 / 37.1 |
| Filipino (Mozilla's `tl`) | base-memory | 51.4 | 62.4 / 0.834 | 66.8 / 0.854 | 58.0 / 25.8 | 61.3 / 36.0 |
| Romanian | tiny | 29.7 | 65.1 / 0.885 | 66.6 / 0.877 | 53.9 / 27.9 | 59.3 / 28.3 |
| Hungarian | base-memory to hu, tiny back | 41.5 | 60.4 / 0.886 | 60.3 / 0.859 | 45.6 / 16.4 | 50.0 / 21.0 |
| Greek | tiny | 29.5 | 53.7 / 0.872 | 59.4 / 0.855 | 54.5 / 28.7 | 59.6 / 31.2 |
| Czech | base-memory | 51.2 | 59.8 / 0.891 | 64.8 / 0.875 | 55.6 / 27.4 | 62.2 / 33.3 |
| Swedish | tiny | 30.5 | 69.5 / 0.892 | 69.2 / 0.886 | 61.1 / 30.4 | 61.7 / 35.0 |
| Hebrew | tiny | 30.6 | 61.7 / 0.868 | 65.1 / 0.857 | 46.9 / 19.1 | 56.8 / 26.3 |
| Bulgarian | base-memory | 50.4 | 68.6 / 0.899 | 66.3 / 0.872 | 53.5 / 25.6 | 58.5 / 27.8 |
| Catalan | base-memory | 51.1 | 67.3 / 0.870 | 68.8 / 0.878 | 56.8 / 29.3 | 60.9 / 28.7 |
| Danish | tiny | 29.8 | 69.6 / 0.891 | 70.4 / 0.892 | 63.1 / 39.3 | 67.4 / 43.5 |
| Basque | base-memory | 50.7 | 59.6 / 0.863 | 57.7 / 0.862 | 46.5 / 8.8 | 49.3 / 17.2 |
| Finnish | base-memory | 50.8 | 60.4 / 0.908 | 60.6 / 0.886 | 56.6 / 18.1 | 56.7 / 26.8 |
| Galician | base-memory | 51.1 | 62.4 / 0.862 | 65.5 / 0.873 | 62.7 / 36.8 | 63.7 / 35.0 |
| Icelandic | base-memory | 50.6 | 55.4 / 0.837 | 59.2 / 0.847 | 52.0 / 24.7 | 57.3 / 30.7 |
| Lithuanian | base-memory to lt, tiny back | 40.3 | 60.0 / 0.883 | 58.0 / 0.837 | 61.7 / 28.7 | 59.2 / 29.1 |
| Latvian | base-memory to lv, tiny back | 41.1 | 60.6 / 0.869 | 60.4 / 0.850 | 49.9 / 16.4 | 57.1 / 25.0 |
| Norwegian Bokmål | tiny | 31.2 | 76.7 / 0.901 | 74.6 / 0.896 | 56.2 / 29.0 | 61.6 / 33.7 |
| Slovak | base-memory to sk, tiny back | 40.6 | 62.4 / 0.886 | 62.9 / 0.856 | 51.3 / 21.8 | 56.6 / 25.6 |
| Slovenian | base-memory | 51.1 | 59.0 / 0.879 | 60.4 / 0.860 | 59.8 / 32.1 | 58.9 / 28.2 |

* Download: both directions in MB of 10^6 bytes (Settings shows MiB, rounded up). The first eleven languages are 29 to 53 MB.
* Mozilla's figures are from the registry (`flores200-plus`, their own evaluation of exactly these files). For comparison:
  English to Hindi 60.1 / 0.790, Spanish 56.1 / 0.854, German 65.9 / 0.867.
* "Here": the 100 first sentences of NTREX-128 (news, an independent test set, CC-BY-SA-4.0), translated with these files by
  the host build of Kaon's engine (`tools/translate/build_host_engine.sh`) and Firefox's options, scored with sacrebleu 2.6
  (BLEU on characters for Japanese, Chinese, Korean and Thai, whose words have no spaces, so their BLEU is not comparable
  with the others). Everyday sentences read well both ways in every language; translations into English are better
  than out of it, and the Traditional Chinese, Kannada, Malayalam and Gujarati outputs are the weakest (often understandable,
  word choice off).
* Japanese and Chinese write no space between sentences, and this build of the engine puts the gap the source had after each
  translated sentence: "おはようございます。駅はどこですか？" came back as "Good morning.Where is the station?", and English
  to Japanese gave "おはようございます。 駅はどこですか?". `SentenceGaps` puts a space after a Japanese or Chinese sentence
  before it is translated and takes it out of a translation into Japanese or Chinese, so both read normally.
* Time and memory (the same host core as below, one thread): about 20 to 45 ms per news sentence with a tiny model and 40
  to 60 ms with a base-memory one (up to 100 ms while the computer was busy with a build). The Japanese, Korean and Chinese
  models are bigger (a 44 MB model each way against 32 MB for the other base-memory ones, and bigger vocabularies): the
  engine process peaked at about 330 MB with English to Japanese or Korean open, against 220 MB for English to Spanish and
  150 MB for English to Hindi (the JVM included). Phones short of memory already run the engine with a smaller workspace and
  without *As I type*.

## The engine is a download

`libkaontranslate.so` is not in the APK (it was 7.9 MB of every arm64-v8a APK in 0.1.31 and 0.1.32, whether translation was
used or not). It is one file per ABI in Kaon's release `translate-engine-2` (0.1.31 to 0.1.37: `translate-engine-1`), fetched
with the first language, on that tap only, after the language's models.

**Updating from 0.1.37.** A phone that has `translate-engine-1` keeps it and keeps translating, with nothing downloaded:
engine.tsv names that release's files on `older` lines (CI checks them against `tools/downloads/manifests/translate-engine-1.tsv`),
and a file whose pin note, size and, before it is loaded, full SHA-256 are one of them is used as it is
(`EngineStore.installedPin`, `VerifiedEngine`). It runs the languages of `translate-models-1` it ran then, one model at a time
(`BergamotEngine(oneModelAtATime = true)`): a direct route works as in 0.1.37, switching direction closes one model and opens
the other (in 0.1.37 that failed), and a pair without English runs its two models one after the other (in 0.1.37 it failed).
Settings, Translation shows the engine with a quiet offer, "Faster language switching: 7.6 MB update", and Update fetches
`translate-engine-2` after a confirmation with its size and source; nothing fetches it by itself. The old file stays until
the new one is verified, so a failed or cancelled update leaves translation as it was. A language new in `translate-models-2`
brings `translate-engine-2` with it (its release is asked first, as for a first language); a language of `translate-models-1`
does not. The engine process keeps the library it loaded until it ends, so after an update it goes on one model at a time
until then (a minute after the last translation). A phone with no engine while `translate-engine-2` is not published yet gets
`translate-engine-1` with a language of `translate-models-1`, as 0.1.37 did; the offline edition imports either file (the
confirmation names both releases for those languages). `EngineUpgradeTest` covers each case, including engine-1 and English
to Hindi on the phone: Hindi translates after the update and nothing is fetched.

**Which ABI.** The one Kaon's own native code was installed for (the last part of `ApplicationInfo.nativeLibraryDir`:
`arm64` is arm64-v8a, `x86_64` is x86_64), not the phone's first 64-bit ABI: a phone that runs ARM apps on an x86-64
processor (a Chromebook, an emulator with ARM translation) installs the arm64-v8a APK as ARM, and its process can load only
ARM code. A 32-bit install (armeabi-v7a, x86) gets no engine, and Settings says translation needs a 64-bit phone.

**Why a download loaded with System.load, not an add-on APK.** Both keep the engine out of the keyboard's APK. The add-on
APK (like Kaon Voice) would be a second app to install from a file, with its own signature check, an `INSTALL_PACKAGES`
session flow and a bound service across apps; the engine already runs in a process of its own (`:translate`) inside the
keyboard app, and `BergamotNative` already took a path (the JVM tests load the host build that way). A pinned file in the
app's private folder needs no new permission, no second install, no new component, and Settings shows it like any other
download. Android allows it:

- SELinux lets an untrusted app map a file of its own data folder (`app_data_file`) executable; what Android 10 took away for
  apps targeting API 29+ is `execve()` of such files ("Untrusted apps that target Android 10 cannot invoke `execve()`
  directly on files within the app's home directory"), and mapping `PROT_EXEC` through a *writable* file descriptor.
  `System.load` opens the file read-only, and the library has no text relocations.
- Android 14 asks that dynamically loaded code be read-only (enforced with an exception for dex loaded by class loaders;
  native libraries are not checked, but the same is done): the engine file is made read-only as soon as it is verified, and
  its SHA-256 is checked in full again before every load ("re-label ... read-only ... verify the integrity of the files
  first"), after its read-only mode is set again and checked (`EngineStore.verifiedFile`).
- **What is loaded is what was hashed.** `VerifiedEngine` opens the file once, read-only, checks with `fstat` that it has the
  pinned size and no write permission for anyone, hashes it through that descriptor and loads it through the same one:
  `System.load("/proc/self/fd/N")`. The linker opens that path, which is the same open file (its real path, in the app's
  own data folder, is one the namespace allows), so no other file can be swapped in between the check and the load. Should
  a phone's linker refuse the `/proc/self/fd` path, the file's own path is the fallback, and only while it is still the
  same file (device and inode) and still read-only; the log (tag `KaonTranslate`) says which was used. The E2E job prints
  it for API 34, 36 and 36 with 16 KB pages.
- Evidence: `TranslationEngineDeviceTest` puts the pinned x86_64 file where the download puts it, checks it and loads it on
  the E2E emulators: API 34, API 36 and API 36 with 16 KB pages, plus a translation through `TranslationService` when the
  English to Hindi model can be fetched. A file with one changed byte is refused before anything loads it.
- Not for an app store that forbids downloaded code (Google Play's policy); Kaon is published as APKs on GitHub.

**Pinned and reproducible.** The app accepts only the bytes pinned in `translate/src/main/resources/.../engine.tsv` (name,
SHA-256, size, per ABI), compiled into the app. `tools/translate/build_engine.sh` builds them from this repository, and
CI's *engine* job rebuilds both ABIs and fails unless they are byte for byte the pins. The build is:

| | |
|---|---|
| NDK | 28.0.13004108 (clang 19.0.0, r530567c) |
| CMake, generator | the SDK's CMake 3.22.1 and its Ninja |
| Target | `ANDROID_PLATFORM=android-28`, `ANDROID_STL=c++_static`, `ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON` (16 KB aligned), `CMAKE_BUILD_TYPE=Release`, target `kaontranslate` |
| Paths | `-ffile-prefix-map=<repo>/=./` and `-ffile-prefix-map=<NDK>/=/android-ndk/` for every file (CMakeLists.txt; the NDK's headers are named in the debug information the toolchain's `-g` writes, and the build id hashes the file before it is stripped), a fixed build folder, and Marian's `build_info.cpp` written empty (it would hold the compile flags with the paths) |
| Strip | `llvm-strip --strip-unneeded` |
| Sources | `third_party/translations` at 69c16b73f5e9 (mozilla/translations), `third_party/pcre2` at 52c08847921a (10.42), as the superproject pins them |

The same sources built in two different checkout folders and with the NDK at two different places (`/opt/android-sdk` and the CI runners' `/usr/local/lib/android/sdk`) gave identical files (`translate-engine-1`: arm64-v8a f06f73f9…, x86_64 cca572df…).

`translate-engine-2` changes only the JNI glue (`kaon_translate_jni.cpp`): the open models share one Bergamot service, made
with the first and gone with the last. With one service per model (`translate-engine-1`) a second model could not be opened
while one was (Marian's loggers are process-wide by name: "logger with name 'general' already exists"), so a pair without
English and switching back to the other direction failed. Measured on the host build with the real models: switching back
to English to Japanese right after Japanese to English 8 ms (still open; before: a failure, and with one model at a time a
reload of about 290 ms), Japanese to Hindi through English 145 ms the first time (loading English to Hindi) and 12 ms the
next (nothing loaded; one model at a time would load both, about 430 ms, at every translation, *As I type* too).

| File in `translate-engine-2` | Bytes | SHA-256 |
|---|---:|---|
| `libkaontranslate-arm64-v8a.so` | 7,885,864 | `da9068855fd3659b36d1e1c0168be9c4ca4cb11df541d6f8f8d9b75dae6d99d7` |
| `libkaontranslate-x86_64.so` | 8,093,424 | `f34b9401173ef7aba625de5280771d77d64e8b3c2e0699c43b9ab0777e8a23f7` |

The release also carries the licence notice (the same as Settings, About shows) and a note of the build. It is made by
`tools/translate/publish_engine.sh` (it rebuilds, checks the pins, stages; `--run` publishes and checks every file back), or by
the owner's *Publish downloads* workflow (docs/UPDATES.md). Until it exists, Download says downloads are not available yet,
as for the models: the engine's release is asked for one byte (a range request for its file) before the models are
downloaded, so an engine not published yet stops the tap with nothing downloaded; models already on the phone say they wait
for it.

**Off stays off.** Without a language nothing of this happens: no file, no request, no process. The keyboard asks only
whether a language is on the phone, which now also needs the engine to be there.

## How it works on the phone

- **Its own process.** The engine runs in `TranslationService`, a bound service of the app in the process `:translate`, not
  exported. The keyboard binds it only while the translation bar is open and unbinds a minute after the last translation;
  the service is then destroyed, closing the models and freeing their native memory, so the 40–120 MB the engine needs is
  given back (Android removes the empty `:translate` process when it needs the room). A native crash,
  an out-of-memory kill or Marian's own error handlers (it installs signal handlers) stay in that process: the keyboard only
  sees the service go away, says so on the bar and unbinds at once, so Android does not start the process again on its own (the
  next Translate binds anew). The text goes to it over Binder, inside the app, and nothing is kept.
- **The button.** A Translate button joins the toolbar (at its end, after the user's own buttons, in the classic toolbar too)
  once at least one language is on the phone and the *Translate button* switch is on (it is on by default, and off is
  exactly 0.1.30's toolbar). It is on the toolbar, so it shows where the toolbar does: with *Show toolbar button* on, in plain
  text fields (never in password, email, web address, number or phone fields).
- **The bar** (above the strip, made the first time it opens, so until then the keyboard's views are those of 0.1.30): the two languages (tap to change, ⇄ to swap), **Translate** (the field's text, or the
  selection), **As I type** (translates the field's text again after each pause of 0.6 s), the translation, and **Replace**,
  which puts the translation in place of what was translated, through the field's InputConnection, as one edit that Undo
  takes back. Text over 2000 characters is refused, not cut.
- **Where it is off.** In password fields, incognito fields (the app's flag or Kaon's incognito switch), fields that ask
  for no suggestions and personal-detail fields (postal address, person's name, email, phone), the button is not shown and
  an open bar closes. Before the first unlock after a restart it is not
  offered (the models are in credential-encrypted storage).
- **Nothing is learned.** The translation is written with the editing path the toolbar's tools use, which never shows text
  to the prediction engine: no word of a translation is learned, and the text that was translated is not learned again.
  Replace also counts the field visit as not the user's own typing, so no personal detail (an address) is learned from it.
  The next word typed after it is learned as a word, but not as a pair with the translation's last word (`learnedPrevious`
  in `InputLogic`, at all five places that learn a pair). The field's text is read only through its InputConnection (the
  selection, or at most 2001 characters either side of the caret), only on Translate or, with *As I type*, after a pause.
- **Only the newest request counts.** Each request has an id; the service skips a request when a newer one is already
  queued and the keyboard ignores an answer that is not for the newest one. Replace checks that the field still holds the
  text that was translated, and otherwise says "The text changed".
- **The bar closes** when another field starts, the keyboard hides, or the field becomes one where translation is off (a
  language deleted in Settings counts from the next field on). The connection to the service is dropped when the keyboard hides.
- **Phones short of memory.** On a phone with Android's low-RAM flag or less than 3 GB in all, the engine runs with a 32 MB
  workspace (not 64 MB) and the bar offers no *As I type*: translating at every pause could make the low-memory killer end
  the engine's process and the next pause load the model again, over and over. Translate and Replace work as elsewhere.
- **Under the strip.** The bar sits above the strip; the autofill chips (passwords, addresses from the autofill service)
  still cover the strip, not the bar (`BigScreenFrame.strip`).
- **Phones.** 64-bit ARM (arm64-v8a) and x86_64, Android 9 and later (Marian's file code needs `iconv` and `glob`, which
  Android has from 9). On a 32-bit phone or Android 8 Settings, Translation says it is not available, and nothing else
  changes. No build compiles the engine into the APK any more (`tools/translate/build_engine.sh` builds it on its own).
- **Licences.** Settings, About, Open-source licences lists the engine's parts (Bergamot, Marian, SentencePiece, ssplit,
  PCRE2, intgemm, ruy, cpuinfo, simd_utils, Eigen) and the models, with their sources, and shows the full notice
  (`app/src/main/assets/translate/NOTICE.txt`): every licence text the vendored sources carry, made from the submodules by
  `tools/translate/make_notice.py` (CI checks it is current, at the submodule commits HEAD pins). The list was checked
  against every file the compiler reads for the library on both ABIs. Eigen is built with `EIGEN_MPL2_ONLY`.

## Performance

Measured with the real engine through the same JNI library (built for this computer by `tools/translate/build_host_engine.sh`)
and the real en-hi model, in the JVM test `BergamotEngineTest` (one thread, Firefox's options, a 64 MB workspace), on an
x86_64 server core (Xeon 2.1 GHz):

| | Measured here | Expected on a mid-range phone (estimate, 2–4× slower) |
|---|---|---|
| First translation (loading the model and one sentence) | 149–155 ms | 0.3–0.6 s |
| One sentence, per call | median 8.3 ms, at most 13 ms | 20–50 ms |
| A paragraph of 10 sentences, one call | 30 ms | 60–120 ms |
| Memory of the engine with one direction open | about 92 MB (the process: 105 MB before, 197 MB after) | about the same; in the `:translate` process, never the keyboard's |
| Peak of the test process (JVM included) | 214 MB | |

The keyboard's own process does not grow: it holds only the bar and a Binder connection. The engine process is started on
the first Translate, keeps at most two models (a pair through English needs two, and both directions of a pair stay open
while you switch between them) and is destroyed, its native memory freed, a minute after the last translation. Up to
`translate-engine-1` the native library made a Bergamot service for each model, and a second one fails while the first lives
("logger with name 'general' already exists"): every pair without English, and switching direction (Hindi to English after
English to Hindi), failed with "could not be opened". Since `translate-engine-2` the open models share one service, which
goes with the last of them (see "The engine is a download"); a phone that still has `translate-engine-1` runs it one model at a
time, so those no longer fail either, they reload a model instead ("Updating from 0.1.37"). No phone, KVM or ARM emulator was available where this was built, so the phone column is an estimate, not a
measurement.

**Sizes.** The engine adds nothing to the APK: it is a 7.9 MB download on arm64-v8a (8.1 MB on x86_64; stripped
`libkaontranslate.so`, no network imports, 16 KB aligned), with the first language. A language is 29 MB to download for Hindi
(42 MB on the phone), about 47–50 MB (68–72 MB) for the base-memory languages, and about 71 MB (97–101 MB) for Japanese,
Korean and Chinese ("More languages" above).

## Settings

| Key | Default | Where | What |
|---|---|---|---|
| `translate_button` | on | Settings, Translation, *Translate button* | The Translate button on the toolbar once a language is on the phone. Off, or with no language: exactly the toolbar of 0.1.30 (`TranslateToolbarTest.offIsExactlyTheToolbarOf0130`) |

The languages themselves are not settings: they are the files in `no_backup/translate/`, listed with their sizes in Settings,
Translation, each with Download (after a confirmation with the sizes), Cancel while it downloads, and Delete. The engine is
listed the same way, with Delete, and on a phone that kept `translate-engine-1` with Update (after a confirmation with its
size): not a setting either, nothing changes until it is tapped.

## Limits

- The releases `translate-models-2` and `translate-engine-2` do not exist yet (`translate-models-1` and `translate-engine-1`
  are published, December 2026): the owner creates them with the *Publish downloads* workflow (docs/UPDATES.md, "models" and
  "engine"). Until `translate-engine-2` exists the eleven first languages download with `translate-engine-1` (from
  `translate-models-1` while `translate-models-2` does not exist either), and the 37 others say not available yet; the
  engine update says the same. A phone that kept `translate-engine-1` translates as before.
- With `translate-engine-1` a switch of direction reloads the model (about 0.3 s on the host, more on a phone) and a pair
  without English loads both of its models each time; the update removes that.
- Of Kaon's typing languages these have no translation: Croatian, Serbian and Bosnian (Mozilla has English to each, but only
  one Serbo-Croatian model back, `hbs-en`, and no released `hr-en`, `sr-en`, `bs-en`), Azerbaijani (only English to it is
  released), Armenian, Georgian, Welsh, Swahili, Uzbek, Punjabi, Macedonian (no released model either way, December 2026).
- Japanese and Chinese typed with Kaon's own keys: Translate first writes a reading still being typed as Space would
  (its best conversion), so check the text before Replace; *As I type* waits while a reading is being typed.
- The phone numbers above are estimates from a server core, not measurements on a phone.
- Hinglish is transliterated word by word first; English words inside Hinglish are sometimes transliterated too.
- 2000 characters per translation; longer text must be selected in parts.
- Not on 32-bit phones or before Android 9; not before the first unlock after a restart.
- *As I type* translates the whole field again after each pause (the field's text at most 2000 characters); it is not
  offered on phones short of memory.
- The native side refuses more than 8008 bytes of text (4 × 2000 + 8), whatever the caller; `Translator` says "too long"
  before that (Hinglish written in Devanagari can be longer than the 2000 characters typed).

## Code

| Where | What |
|---|---|
| `:translate` (pure Kotlin) | `EngineCatalog` (engine.tsv, with the older engines still accepted) and `EngineStore` (the engine on the phone, the pinned one or `translate-engine-1`, checked in full before loading), `ModelCatalog` (models.tsv, its fallback lines), `ModelStore` (files, pin notes, routes through English), `Translator` (white space, the 2000 character limit, Hinglish, `SentenceGaps` for Japanese and Chinese), `TranslationEngine`, `EngineConfig` (Firefox's decoding options, one vocabulary or one per side) |
| `:translateengine` (Android library; its native code is built by `build_engine.sh`, not by Gradle) | `src/main/cpp`: the CMake build of Bergamot from `third_party/translations` (mozilla/translations, pinned) and PCRE2 (`third_party/pcre2`, 10.42, no JIT), and the JNI glue; `BergamotEngine` (two models open, or one at a time for `translate-engine-1`) |
| `:updater` | `ModelDownloader` downloads, verifies and now also unpacks (`ModelFile.unpackTo`) |
| app, `translation/` | `TranslationService` (the `:translate` process), `TranslationClient` (the keyboard's side), the bar, the settings screen and its download controller |
| `tools/translate/` | `checkout_engine.sh` (the sources), `make_catalog.py` (catalog and staging), `publish_models.sh` (the release, owner only), `make_notice.py` (the licence notice), `build_engine.sh` (the phone's library, reproducible, `--check` against the pins), `publish_engine.sh` (its release, owner only), `build_host_engine.sh` and `fetch_test_model.sh` (the real-model test, which loads the host library through an `EngineStore` as the app does) |
