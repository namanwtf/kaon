# In-app updates

From 0.1.3 the keyboard app can check for a newer release, download it and hand it to Android's installer, **only when
you tap**. This reverses the earlier rule that the keyboard has no `INTERNET` permission, on purpose (see
[DECISIONS.md](DECISIONS.md)); this page says exactly what it does, what it costs in privacy, and how that is held in
place. From 0.1.6 the same code also downloads and installs the optional **Kaon Voice add-on** on a tap in Settings, Voice
typing (see "The Kaon Voice add-on" below), under every rule of this page. The add-on itself is unchanged: it has no
`INTERNET` permission and never goes online.

## What you see

Settings, **Updates** (a row on the home list):

1. **Check for updates** (one tap): one request to GitHub for the newest release. The screen says whether you are up to
   date, or shows the new version, its release notes (plain text, cut at 1200 characters) and the size.
2. **Download** (second tap): the APK for your phone and the release's checksum list are downloaded; progress is shown
   and **Cancel** works at any time. The file is then checked (below).
3. **Install** (third tap): the checked file is handed to Android's own installer, which asks you to confirm. If Android
   has not yet allowed Kaon to install apps ("Install unknown apps"), the system screen for that opens first and you come
   back and tap Install again.

The Kaon Voice add-on has its own, shorter path in Settings, **Voice typing**; see "The Kaon Voice add-on" below.

There is one option, **Check when Kaon settings opens**, **off by default**. If you turn it on, the check of step 1 runs
once each time you open the settings app (a fresh start, not a rotation), only while the settings are on screen. It never
downloads or installs anything by itself.

## What goes over the network

Only these, HTTPS only (`usesCleartextTraffic=false` and a network security config that allows no cleartext traffic and
trusts only the system certificate authorities):

| When | Request | Host |
|---|---|---|
| Check | `GET /repos/namanwtf/kaon/releases/latest` | `api.github.com` |
| Download | `GET` of `SHA256SUMS.txt` and of `kaon-<version>-<abi>.apk` from the release | `github.com`, which redirects to `release-assets.githubusercontent.com` or `objects.githubusercontent.com` |
| Download add-on, Update add-on (Voice typing) | the same release request, then `GET` of `SHA256SUMS.txt` and of `kaon-voice-<version>-<abi>.apk` | the same hosts |
| Download speech model (voice typing's setup, or Settings, Voice typing), once | `GET` of `ggml-base-q5_1.bin` and `ggml-silero-v6.2.0.bin` from the fixed release `voice-models-1` (no request for the release itself); a `Range` header when an interrupted download continues | `github.com`, which redirects to the same download hosts |
| Download more accurate voice (Settings, Voice typing, once the speech model is on the phone), on a tap | `GET` of `ggml-small-q5_1.bin` from the fixed release `voice-models-2` (app/voicemodels.tsv); a `Range` header when an interrupted download continues | the same hosts |
| Download voice pack (Settings, Voice typing, Voice packs, or voice typing's setup; with or without the speech model), on a tap | `GET` of the pack's `<pack>.tzf.gz`, and for the first pack the speech engine `libkaontinyasr-<abi>.so` and `silero_vad.onnx.gz`, from the fixed release `speech-packs-1` (app/src/main/assets/voice/speechpacks.tsv); for the first pack also `ggml-silero-v6.2.0.bin` from `voice-models-1`, unless the speech model's verified copy is on the phone (then it is linked, not fetched); a `Range` header when an interrupted download continues | the same hosts |
| Download a language (Settings, Translation), on a tap after a confirmation | `GET` of that language's model files (six: model, vocabulary and shortlist for each direction with English, gzip; seven or eight for Japanese, Korean and Chinese, whose models may have a vocabulary for each side) from the fixed release `translate-models-2` (a model of `translate-models-1`, the eleven languages of 0.1.31, from there when `translate-models-2` answers "not found"); a `Range` header when an interrupted download continues | `github.com`, which redirects to the same download hosts |
| The same tap, for the first language only (or after the engine was deleted, or a language new in `translate-models-2` on a phone that kept `translate-engine-1`) | `GET` of the translation engine `libkaontranslate-<abi>.so` from the fixed release `translate-engine-2` (with no engine on the phone and a language of `translate-models-1`, `translate-engine-1` when `translate-engine-2` answers "not found") | the same hosts |
| Update the translation engine (Settings, Translation, on a phone that kept `translate-engine-1` from 0.1.37), on a tap after a confirmation | `GET` of `libkaontranslate-<abi>.so` from `translate-engine-2`; nothing else, the languages stay | the same hosts |
| Add a language of after 0.1.30 (Settings, Languages), on a tap after a confirmation | `GET` of its language pack's files (dictionary, next-word table, Latin-letters table and rules, emoji names; 3 to 5 files, gzip) from the fixed release `language-packs-4`; for a file `language-packs-1` carries byte for byte, `language-packs-1` when `language-packs-4` answers "not found" (below, "Language packs from the first release") | the same hosts |
| Download the files a newer release added to a pack already on the phone (Settings, Languages, *Downloaded languages*, Download), on a tap | `GET` of only those files (the next-word table; for Malayalam and Punjabi also the Latin-letters table and rules) from `language-packs-4` | the same hosts |
| Download "Better suggestions" for a language (Settings, Typing), on a tap after a confirmation | `GET` of that language's next-word model (one file, gzip) from the fixed release `prediction-packs-2` | the same hosts |
| Download "Emoji in your languages" for a language (Settings, Typing), on a tap after a confirmation | `GET` of that language's two emoji lists (for Korean also its emoji names; gzip) from the fixed release `emoji-packs-1` | the same hosts |
| Download the sticker pack (Settings, Stickers), on a tap after a confirmation | the first byte of the archive (`Range: bytes=0-0`, to learn whether the release is published), then `GET` of `kaon-stickers-fluent-3d-1.zip` from the fixed release `stickers-1`; a `Range` header when an interrupted download continues | the same hosts |
| Download "Kaon in <language>" (Settings, Languages, *App language*, or the offer on Home), on a tap | `GET` of that language's table of Kaon's texts (`<lang>.kui.gz`, one file) from the fixed release `ui-translations-2` (docs/TRANSLATIONS.md) | the same hosts |
| Download writing help (Settings, Writing help), on a tap after a confirmation | the first byte of the model (`Range: bytes=0-0`, to learn whether the release is published), then `GET` of the engine `libkaonwriting-<abi>.so` and of the model `SmolLM2-135M-Instruct-Q4_K_M.gguf` (or, with *Larger model*, `granite-4.0-350m-Q4_K_M.gguf`) from the fixed release `writing-help-2`; a `Range` header when an interrupted download continues | the same hosts |

Every request carries `User-Agent: Kaon-Updater`, an `Accept` header and `Accept-Encoding: identity`. No cookies (none
are stored or sent), no account, no token, no device or install identifier, no version of Kaon, no locale, no list of
apps, no telemetry. What GitHub necessarily sees is what any web request shows: your IP address, the time, the TLS
handshake, and that the client calls itself Kaon-Updater and asked for these two files. A redirect to any other host,
to plain http, with user info or on another port is refused; so are more than five redirects.

Not sent, ever: anything you type or say, your learned words, your settings, which languages you use.

The speech model's files are accepted only when their SHA-256 matches the pin compiled into the app from
`tools/voice/models.sha256` (see [VOICE.md](VOICE.md), "Built in"); the release `voice-models-1` is a pre-release that is never
marked latest, so the check above (`/releases/latest`) never sees it.

The translation models are accepted the same way, against the SHA-256 of the catalog compiled into the app
(`translate/src/main/resources/io/github/namanwtf/kaon/translate/models.tsv`, see [TRANSLATE.md](TRANSLATE.md)); then they are
unpacked (gzip, with a size limit). `translate-models-2` is a pre-release that is never marked latest too. So are
`translate-engine-2` (the engine, against `engine.tsv`, see [TRANSLATE.md](TRANSLATE.md), "The engine is a download") and
`language-packs-4` (the language packs, against `app/src/main/assets/langpacks.tsv`, see
[MULTILANGUAGE.md](MULTILANGUAGE.md), "Language packs"), `prediction-packs-2` (the "Better suggestions" models, against
`app/src/main/assets/predictionpacks.tsv`, see [PREDICTION_PACKS.md](PREDICTION_PACKS.md)), `emoji-packs-1` (the
"Emoji in your languages" lists, against `app/src/main/assets/emojipacks.tsv`, see [EMOJI.md](EMOJI.md)), `stickers-1` (the
sticker pack, against `app/src/main/assets/stickers.tsv`, see [STICKERS.md](STICKERS.md)) and `ui-translations-2` ("Kaon in
<language>", against `app/src/main/assets/uipacks.tsv`, see [TRANSLATIONS.md](TRANSLATIONS.md)).

## What's downloaded

Settings, Updates ends with *What's downloaded*: every file group Kaon downloaded on a tap, each with its size on the phone,
where it came from (the release and whose files they are) and Delete: the language packs, the translation languages, the
translation engine, voice typing's speech model (one row with the more accurate voice, which goes with it), each voice pack (one row each, independent of the speech model; the last one takes the speech engine and voice detectors with it), the "Better suggestions" models, writing help (its model and engine,
one row), the sticker pack (your own stickers are not a download: they stay, and are removed in Settings, Stickers) and "Kaon in <language>". With nothing downloaded it says so. Deleting there is the same as
deleting from the screen the download was made on (a language pack's layouts stay and type without its data; the last
translation language takes the engine with it). A language pack's row names what of it is on the phone ("Bengali language
pack (dictionary, next-word table, ...)"); one downloaded from an older release lists only the files it has, and Settings,
Languages offers the rest.

While something downloads, its row says which file is being fetched and how many megabytes of the total are done, with
Cancel; a cancelled or refused download keeps nothing and, for a language pack, adds no language.

## Publishing the downloads (owner)

The eleven releases the app downloads from are made by hand, once, by the owner: `voice-models-1` (already published),
`voice-models-2` (the more accurate voice, docs/VOICE.md), `speech-packs-1` (the voice packs, TinyASR, docs/VOICE.md, "Voice packs"; not published yet: each card says so until it is), `translate-models-2` (after `translate-models-1`, which 0.1.31 to
0.1.37 name, published December 2026; `translate-models-2` holds its 66 files and the 227 of the 37 languages added after
0.1.37, docs/TRANSLATE.md), `translate-engine-2` (after `translate-engine-1`, published December 2026, whose engine cannot
open two models at once; a phone that has it keeps using it, one model at a time, and is offered the new one, docs/TRANSLATE.md,
"Updating from 0.1.37"), `language-packs-4` (after
`language-packs-1`, which 0.1.33 names; `language-packs-2` was never published, `language-packs-3` holds its files and those
of Korean, Japanese and Chinese, and `language-packs-4`, after 0.1.37, those with Chinese rebuilt and Traditional Chinese,
docs/CJK.md), `prediction-packs-2` (after `prediction-packs-1`, which 0.1.37 names), `emoji-packs-1`, `writing-help-2` (after `writing-help-1`, which 0.1.37 names: `writing-help-2` holds its files, the same
bytes, and the small model that Download now fetches first, docs/WRITING_HELP.md), `stickers-1` (not published yet: Settings, Stickers says so until it is) and `ui-translations-2` (after `ui-translations-1`, which 0.1.38 names, published: `ui-translations-2` holds its 15 files, the same bytes, and the 9 languages added after 0.1.38; not published yet). The last ten are made by the **Publish downloads**
workflow (`.github/workflows/publish-downloads.yml`), and so is one release that no phone asks: `onnxruntime-1`, Kaon's ONNX
Runtime with the swipe model's operators only, which the APK's *build* fetches (docs/DECISIONS.md, "The APK's size"):

1. On github.com: **Actions › Publish downloads › Run workflow**.
2. Pick what to publish (models, packs, engine, prediction, emoji, voice, speech, writing, stickers, ui or onnxruntime) and run it. It always uses `main`, and the release tag is the one the
   catalog on `main` names on its `release` line.

The workflow has two jobs, so that nothing but the repository's own small checker runs with a token that can write:

* **build** (`contents: read`, and the token is not even kept in git's config; its output, the tag, reaches the next job's
  scripts only through an environment variable) checks out `main` and runs the prepare script
  without `--run`: `tools/translate/publish_models.sh` (the 293 model files, 2.1 GB, fetched from Mozilla's bucket on
  storage.googleapis.com), `tools/dicts/publish_language_packs.sh` (the packs, compressed from the files in the repository),
  `tools/translate/publish_engine.sh` (the engine, rebuilt with the pinned NDK), `tools/dicts/publish_prediction_packs.sh`
  (the "Better suggestions" models, committed compressed in `tools/dicts/predpacks/`), `tools/emoji/publish_emoji_packs.sh`
  (the "Emoji in your languages" lists, compressed from `app/src/main/assets/emoji/`), `tools/voice/publish_speech_packs.sh`
  (the voice packs: TinyASR's packs and voice detector fetched from its repository at the pinned commit, and the speech engine
  rebuilt from source with the pinned Rust and NDK by `tools/voice/build_tinyasr.sh`, which must give the pinned bytes), `tools/writing/publish.sh` (writing
  help: the engine rebuilt with the pinned NDK, and IBM's model fetched from huggingface.co at the pinned revision; see
  [WRITING_HELP.md](WRITING_HELP.md)), `tools/stickers/publish_stickers.sh` (the sticker pack, committed in `tools/stickers/`;
  see [STICKERS.md](STICKERS.md)), `tools/i18n/publish_ui_packs.sh` ("Kaon in <language>", the tables committed in
  `tools/i18n/packs/`) or `tools/onnxruntime/publish.sh` (ONNX Runtime, built from its pinned sources for the three ABIs, about
  two hours, and checked against the swipe model's reference outputs). Each checks every file against the pins
  compiled into the app (ONNX Runtime's: `tools/onnxruntime/onnxruntime.tsv`, which the build reads); `tools/downloads/downloads.py verify` then checks that the folder holds exactly the pinned files and
  the release's notes and licences, and the folder is handed on as an artifact.
* **publish** (`contents: write`) runs nothing the build made: it checks out `main` again and downloads the artifact, drops
  its notes and licences and writes them again from the checkout (each script's `--extras-only`; Mozilla's licence text is
  pinned by its SHA-256), checks every file once more against the pins of the catalog it checked out (`downloads.py check`
  and `verify`), stops if the release exists, creates it with `gh release create --prerelease --latest=false` (a pre-release, never "latest", so the update check
  never sees it), then downloads every file back from github.com and checks it against the pins (`downloads.py
  verify-release`).

Each script can also be run locally without `--run`: it stages the files into a folder and prints the `gh release create`
command; with `--run` (signed in with `gh`) it publishes from that computer.

### A release is never changed: pins, tags and manifests

The catalogs compiled into the app (`translate/.../models.tsv`, `translate/.../engine.tsv`, `app/src/main/assets/
langpacks.tsv`, `app/src/main/assets/predictionpacks.tsv`, `app/src/main/assets/emojipacks.tsv`, `app/src/main/assets/uipacks.tsv`, ...) each start with a `release<TAB><tag>` line: the release the app asks for those files. A published release is
never changed, because phones of every build that names it download from it. So a changed pin needs a new tag
(`translate-models-2`, ...):

* `tools/downloads/manifests/<tag>.tsv` records, once, the files of each tag (name, SHA-256, bytes), written with
  `tools/downloads/downloads.py write-manifest KIND` (it refuses to change one that exists).
* CI (`ci.yml`, job *dicts*) runs `downloads.py check --base origin/main --online`: every catalog's pins must be its tag's
  manifest (a pin changed with the same tag fails), no manifest `main` has may change or go, and a release already published
  must carry exactly those files (by name, size and GitHub's SHA-256 digest) and be a pre-release.
* To change the files: give the catalog a new tag (`language_packs.py --write --release language-packs-2`,
  `prediction_packs.py --write --release prediction-packs-3`, `emoji_packs.py --write --release emoji-packs-2`, `tools/i18n/translations.py write --release ui-translations-2`,
  `make_catalog.py --release translate-models-2`, or the engine's line by hand), run `downloads.py write-manifest KIND`,
  merge, then run the Publish downloads workflow for it.

### An app release before its downloads

Nothing stops an app release whose downloads are not published yet; the app copes: Download offers them as usual, and a
tap on a release that does not exist yet says calmly that it is not available yet and downloads nothing (Settings,
Languages and Translation; for translation the engine's release is asked for one byte first, so a missing engine stops the
tap before the models come). After such a tap the keyboard's pack notice says "not available yet" without a button, for a
week at most and only in the same version of Kaon, then offers Download again. Nothing else changes. The app release workflow (`release.yml`) adds a line to the
release notes naming any download release the build asks for that does not exist yet (`downloads.py unpublished`); it never
fails the release for it. For the language packs, when the first release is published and the newer one is not, the line
says the packs are partly available (from the first release).

### Language packs from the first release

The language packs' catalog names `language-packs-4`, but most of its files (the dictionaries, the emoji names, the six
Latin-letters tables and rules of 0.1.32) are byte for byte those of `language-packs-1`. Each such file has a `fallback` line in
`app/src/main/assets/langpacks.tsv` (`fallback<TAB>language-packs-1<TAB>name<TAB>sha256<TAB>bytes`, written by
`tools/dicts/language_packs.py` from `tools/downloads/manifests/language-packs-1.tsv`, which never changes). When
`language-packs-4` answers "not found" for such a file, the app asks `language-packs-1` for it (`ModelDownloader`'s
`fallbackUrl`), and checks it against the same pin as always: a fallback line whose SHA-256 or size is not the file's own pin is
refused (`LanguagePackCatalog.fallbackFor`), and CI (`downloads.py check`) fails unless every fallback line is exactly a file
of the first release's manifest and pinned so in the catalog (with `--online`, also present in that release once published).
A file only `language-packs-4` has (the next-word tables, Malayalam's and Punjabi's Latin-letters files, the Korean, Japanese and Chinese dictionaries and OpenCC's table) never comes from the
first release.

So the owner may publish the releases in either order, or late:

* Neither published: a tap says "not available yet" and downloads nothing, as in 0.1.33.
* Only `language-packs-1`: a pack downloads and types exactly as in 0.1.33; its next-word table (and Malayalam's or Punjabi's
  Latin-letters files) is "not available yet", noted on the pack in Settings, Languages, with Check again, never an error.
  Malayalam's and Punjabi's Latin-letters layouts say "not available yet" and download nothing: the files a layout needs that
  only `language-packs-4` has are asked for first, so their "not found" comes before any file of the first release. Whether a
  release is published is decided per file (a 404 before a byte of that file arrived), and a pack that cannot type keeps
  nothing of a download that ends so (what it brought is deleted again).
* `language-packs-4` published: every file comes from it; `language-packs-1` is not asked.

A pack that was on the phone stays usable whatever a later tap finds: a file not published, or a download that stops, is noted
on its row (with Check again or Try again) and the pack keeps typing. Only the files a layout needs decide whether it is added: a next-word table that
does not come (not published, a server error, the network dropping) is noted the same way and the language is added without it. With "Next-word suggestions in downloaded languages" off,
the next-word table is neither downloaded nor offered.

### Translation models from the first release

The translation models' catalog names `translate-models-2`; its 66 files of the eleven languages of 0.1.31 to 0.1.37 (Hindi,
Spanish, French, German, Portuguese, Italian, Russian, Arabic, Bengali, Tamil, Telugu) are byte for byte those of
`translate-models-1`, and each of their 22 directions has a `fallback<TAB>translate-models-1<TAB>direction` line in
`models.tsv` (written by `tools/translate/make_catalog.py` only for a direction all of whose files are in
`tools/downloads/manifests/translate-models-1.tsv`; one line per direction rather than per file keeps the app about 1 KB
smaller). It works as for the language packs: when `translate-models-2` answers "not found" for such a file the app asks
`translate-models-1` (`TranslationModelsController.fallbackUrl`) and checks the same pin, and CI (`tools/downloads/downloads.py
check`) checks every file of such a direction against the first release's manifest. So:

* Only `translate-models-1` and `translate-engine-1` (published, December 2026; what 0.1.31 to 0.1.37 ask): the eleven
  languages download from them, with `translate-engine-1` when no engine is on the phone (docs/TRANSLATE.md, "Updating from
  0.1.37"); the 37 added languages say "not available yet" (the engine's release is asked first, so nothing of them is left
  behind). A phone that kept `translate-engine-1` translates as before, with nothing downloaded.
* `translate-models-2` published too (the *Publish downloads* workflow, "models", once this is on `main`): every file comes
  from it. Phones on 0.1.37 keep asking `translate-models-1`, which stays.

### Updating keeps what is on the phone

An update of Kaon never takes away what a download already gave: a file whose pin changed since the last published release
stays in use where an earlier Kaon put it, and its newer version is only offered. Each such file has an `older` line in its
catalog (`older<TAB>release<TAB>name<TAB>sha256<TAB>bytes<TAB>unpacked_bytes`: that release's compressed file and its size once
unpacked); in this build:

* `langpacks.tsv`: `zh.kconv.gz` of `language-packs-3` (the Chinese dictionary of 0.1.37; `language-packs-4` adds the
  readings of initials and apostrophes, which the older dictionary does not have, so those two shortcuts find nothing with it).
* `predictionpacks.tsv`: `en.kdlm.gz`, `de.kdlm.gz`, `fr.kdlm.gz` and `pt.kdlm.gz` of `prediction-packs-1` (the models
  0.1.37 downloads, read by the same code: the `.kdlm` format did not change).
* `engine.tsv`: `translate-engine-1` (docs/TRANSLATE.md, "Updating from 0.1.37"), the same rule with its own line format.

Voice typing's files need no such line: the voice packs (`speech-packs-1`, after 0.1.38) are new files in a folder of their own
(`no_backup/voice/tinyasr/`) and replace nothing. A phone that has the base model (`voice-models-1`) or the more accurate one
(`voice-models-2`) keeps both, under the same pins, and keeps dictating with them in every language until a pack is downloaded
on a tap; nothing is fetched by itself (`VoicePacksTest.aPhoneWithItsSpeechModelsKeepsUsingThemWithNothingFetched`).

On the phone (`LanguagePackStore.usableFile`) a file whose pin note and size are those of an `older` line counts as there: the
keyboard reads it as before (Chinese converts, Better suggestions suggests), nothing is fetched, and Settings shows the newer
version as an update ("New for this language: ...", with Download) that comes only on a tap and replaces the older file only
once it is verified. A newer version that is not published yet, does not match its pin or stops leaves the older one in use.
The whole file was hashed against the older pin when it was downloaded (or imported); the later checks are, as for every
pack, its note and its size. While the catalog's release answers "not found" (before a byte arrived), a phone without the file
gets the older version from its own release, checked against the older pin, with the newer one still offered; in the offline
edition an imported file of either version is accepted (the dialog names both releases).

The writers keep these lines (`language_packs.py --write`, `prediction_packs.py --write`): with a new release tag, a file
whose pin differs from the catalog's on disk gets a line for the version it replaces, and a line goes once the file is that
version again or no longer pinned. CI (`downloads.py check`) fails unless every `older` line is exactly a file of an earlier
release's manifest, a file the catalog pins under that name, and not its current pin (with `--online`, also present in that
release once published). The emoji and interface translation catalogs accept such lines too; they have none yet.

## How the download is checked

Before the installer sees the file (and the file is deleted when any of these fails):

1. Its SHA-256 equals the entry for it in `SHA256SUMS.txt` of the same release (a size over the limit of its target, 100 MB
   for the keyboard and 128 MB for the add-on, a size different from the release's listing, or a cut-off download also fail).
2. `PackageManager.getPackageArchiveInfo` can read it, and its **package name is ours**, its **version code is higher**
   than the installed one, and its **signing certificates (all of them) are exactly those of the installed app**.
3. When the file is handed to Android's installer it is hashed again **while it is copied into the install session**, and
   the digest must still equal the one it was verified with in step 1; if the file changed on disk in between, the
   session is abandoned and the file deleted. (The signer check of step 2 is not repeated: the bytes that reach the
   session are the bytes that passed it.)
4. Later, Android's installer applies its own rule, which is the same: an update must be signed by the same key.

The checksum list comes from the same GitHub release as the APK, so step 1 catches corruption and mix-ups, not a
compromised release; what protects against a replaced APK is the signing key check (2 and 3).

Release files are accepted only under the repository the release document itself names (its page link), not under a
fixed `owner/name`: if the repository is renamed or moved, GitHub redirects the request (same host, allowed) and the
new name is followed; files of a different repository than the release's own are still ignored, and the signing key
check above is what ultimately decides. The trust anchor is therefore the release document served by `api.github.com` for
the fixed `/repos/namanwtf/kaon` path (the owner's account), not the page link inside it, and the signing key is the
final check. A 404 on the latest release is shown as "No published release was found", not as an HTTP error (and
not as a claim that the repository is gone).

Other rules: only the latest *published* release is considered (drafts and pre-releases are ignored); an update is
offered only when its version is **higher** than the installed one (never a downgrade); the APK is chosen by your phone's
ABI list in its own order of preference, falling back to the universal APK. If the release has a newer Kaon Voice add-on
than the one installed, the Updates screen says so, with a button to Voice typing, where it can be updated, and the release-page button as
before (it never downloads the add-on from the Updates screen). Debug and QA builds (other application ids) can check but not download.

A downloaded file is **not** kept across a restart of the app: it is deleted at every start of the settings (below), so if
Android closes Kaon while you are in the "Install unknown apps" screen, you check and download again (the screen says so).
Keeping a verified file and re-checking it after a restart is possible but was not built: it adds stored state, and a
file that waits on disk is something to defend, for a case that costs one more tap.

Files live in the app's cache folder `updates/`, are deleted after the installer has taken them, on failure, when you
discard the download, and every time the settings start with nothing in progress (also after Android restored the
screen following a killed process). While the file is being handed over, or the installer's confirmation is on screen,
**Dismiss** gives the attempt up: the install session is abandoned, the file deleted and the offer shown again; a late
answer of the abandoned session is ignored. A Dismiss that comes while the session is still being created is caught too:
the installer step checks a cancelled flag right after the session exists and again before the commit, and the flag is
set before the session is abandoned, so a Dismiss is noticed before the commit (tested with a fake PackageInstaller that
cancels at exactly that point). A Dismiss that lands in the instant between the last check and the system's own commit can
still lose that race: the session is then committed but no confirmation is ever shown to the user, and Android never
installs an update without the user's confirmation.

The optional check ("Check when Kaon settings opens", off by default) runs once, only when the settings are started with
the `MAIN` action (the launcher, or the keyboard's entry in Android's input settings), never after a rotation or a
restore, and never from the keyboard. `SettingsActivity` is exported (it is the launcher entry), so any app can start it
with a `MAIN` intent; with the switch on that costs one request to GitHub, which carries nothing about you or the
caller. With the switch off, starting the activity does nothing on the network.

## The Kaon Voice add-on

Settings, **Voice typing** can fetch and install the add-on instead of sending you to a browser. It is the same engine, with
a small `UpdateTarget` that says what differs (`:updater`, `Target.kt`): the keyboard, or the add-on.

What you see, all on taps:

* Add-on **not installed**: one button, **Download add-on (about 60 MB)**. That one tap asks GitHub for the latest release
  (one request), downloads `SHA256SUMS.txt` and the add-on, shows the progress with **Cancel**, then "Verifying", then hands
  the file to Android's installer, which asks you to confirm. If Android has not yet allowed Kaon to install apps, the
  system screen for that opens and you come back and tap Install. The add-on's own first-run steps (microphone permission,
  speech model) then show on the same screen as before. A small link, **Open the download page instead**, remains for a
  browser download.
* Add-on **installed**: **Check for add-on update** (one request). The answer is "Up to date" or **Update add-on** (about the
  size shown), which downloads and installs as above. Nothing is checked when the screen opens.
* The screen cannot know that a newer add-on exists without asking GitHub, so it never says so by itself; the Updates
  screen mentions a newer add-on when its own check has found one.

How the add-on file differs from the keyboard's:

* **Which file.** `kaon-voice-<version>-<abi>.apk`, by your phone's ABI order with the universal APK as the fallback. The
  add-on has its **own version**, which can be older than the release it is published in (the release workflow normally
  attaches the add-on's current file to every keyboard release, but not when the add-on's version is a `-dev` build; such a
  release has no add-on and the screen says so): the highest stable add-on version in the release is taken, and only that
  version (an older file never stands in for a newer one that has nothing for your phone). It is offered when no add-on is
  installed, or when its version is higher than the installed one's.
* **Size limit.** 128 MB (the keyboard's is 100 MB): the add-on is about 60 MB with its speech model, and the universal
  APK holds every ABI's libraries. Twice that leaves room for a model change, and it is still a hard bound on what one tap
  can write to the phone. A release that lists more, or a body that grows past it, is refused and deleted.
* **Checks before the installer sees it** (the rules of "How the download is checked", for the add-on's package): the
  checksum entry; the **package name equals `io.github.namanwtf.kaon.voice`** (a test compares it with the add-on's build
  file); the **version code is higher** than the installed add-on's (an absent add-on has none to compare with); and **all
  signing certificates equal the keyboard's own installed certificates**. The add-on is signed with the same release key as
  the keyboard, and the keyboard talks only to an add-on signed like itself (docs/VOICE.md), so "same as the keyboard's"
  is the rule that matters. A debug or QA build of the keyboard (another key and application id) cannot install the
  release add-on: it says so before any request.
* **An old add-on with another key** (signed before Kaon changed its key in 0.1.3) cannot be updated: Android refuses an
  update across keys, and the keyboard would not use it. When the installed add-on's certificates differ from the keyboard's,
  the screen says to uninstall it in Android's app settings first, and makes no request; after the uninstall the screen
  offers the download.
* **Install.** A `PackageInstaller` session for the add-on's package, with the user's confirmation, as for the keyboard
  (its own result action and its own work folder `cache/updates-addon/`, so the two never clean up each other's file; the
  add-on install abandons only sessions of its own package; the keyboard's abandons all of the app's, as before). The file is deleted after the installer has taken it, on any
  failure, on cancel and at every start of the settings. **Dismiss** and **Cancel** work as for the keyboard. After a
  rotation, a fold or an unfold the controller (a process singleton, not part of the activity) still holds the state, so the
  screen comes back at the same step.
* **Errors**, each one plain sentence: no connection, GitHub asking for a pause (rate limit), no published release, no
  add-on in the release, no add-on for your phone, the download not matching its checksum, not the add-on's package, not
  newer, not signed like the keyboard, too large, no space, Android refusing the install.

What did not change: the add-on has no `INTERNET` permission and the keyboard gains no permission; the add-on's files are
release assets of the same repository, so there is no new host.

## What it adds to the app

* Permissions `INTERNET` and `REQUEST_INSTALL_PACKAGES` (the second only so that Android lets the app ask to install an
  update). Nothing else for the updater: no network state, no foreground service, no wake lock. (`RECORD_AUDIO` is voice
  typing's, see VOICE.md; it has nothing to do with the network.)
* No new component at all: no service, receiver, job, alarm or provider. The installer's result arrives on a receiver
  that is registered only while an install session is open. No FileProvider is needed either: the APK is streamed into a
  `PackageInstaller` session.
* Code: `updater/` (a pure Kotlin module: the only code that opens a connection, through `HttpURLConnection`, no new
  dependency) and `app/.../updates/` (the glue: one background thread, PackageManager, PackageInstaller), reached from
  the settings screens only.

## How it is held in place

The honest statement first: this is a **code and review boundary, not an operating-system one**. The keyboard service and
the updater share a process and a UID, and Android grants `INTERNET` to the whole app. A keyboard that holds `INTERNET`
could, in principle, be changed to send typing; what stops that is that the code to do it cannot be added without failing
these checks (and without a reviewer seeing the diff), not that the system forbids it. The checks:

* `updater/.../NetworkIsolationTest` (runs with `./gradlew test`): no source of any other module uses `java.net`,
  `javax.net`, sockets, OkHttp, Retrofit, Ktor, `HttpURLConnection`, `WebView`, `DownloadManager`,
  `ConnectivityManager`, `ProcessBuilder` or the like; no native source uses sockets; `INTERNET` and
  `REQUEST_INSTALL_PACKAGES` are declared only in the keyboard's main manifest, never network *state*; only `:app`
  depends on `:updater`, and `:updater` depends on no module.
* `app/.../updates/UpdaterBoundaryTest`: only the `ui` and `updates` packages refer to the updater; the keyboard
  service and its packages (`ime`, `keyboard`, `gesture`, `dictation`, `settings`) reach neither the updater, nor the
  glue, nor the Updates screen **through any chain of helper files**: it builds a file-level reference graph of the
  sources and walks its transitive closure from every keyboard file (a helper in `ui/state` that the keyboard calls and
  that calls the glue is found, and a test with exactly that case proves it). A source scan cannot see a member that is
  only implied by type inference, so the source scan is a tripwire that over-approximates (a name two files declare links
  to both) and the APK check below is the authoritative one. The manifest has no application class, receiver,
  boot hook, job service or extra service.
* `tools/privacy_check.py --updater` on every built keyboard APK (debug in CI, the minified QA builds in the emulator
  jobs, the signed release APKs before publishing): `INTERNET` and `REQUEST_INSTALL_PACKAGES` only with the flag and
  only together; cleartext off and a network security config with a single base rule and no user certificates; in the
  **dex files** (read with the SDK's `dexdump`), network classes (sockets, `HttpURLConnection`, `InetAddress`, proxies,
  cookie handlers, OkHttp, WebView, `DownloadManager`, ...) are referenced only by classes of the updater package; the
  class reference graph of our own classes is walked from every keyboard class (service, view, gestures, dictation,
  settings preferences) and fails if it reaches the updater, the glue, the Updates screen or its host interface, directly
  or through any number of helper classes, printing the chain; every URL string in the updater is https to one of the
  four hosts above; and no native library (`.so`, checked with `readelf --dyn-syms`) imports `socket`, `connect`,
  `getaddrinfo` and the like (a tripwire by name, not a proof). Intermediate classes could be exempted from the walk in
  `TRANSITIVE_ALLOW` in the script; it is empty, and filling it is a decision to review. `--allow` cannot grant
  `INTERNET` or `REQUEST_INSTALL_PACKAGES`, and a Python test compares the hosts the check allows with the ones in
  `HostPolicy.GITHUB`.
  The same script rejects `INTERNET` for the voice add-on whatever flag is given. The class names are kept by an R8 rule
  so that this works on the minified APKs, and the check fails if it cannot find them.
* Unit tests: version comparison (SemVer), release JSON parsing (drafts, pre-releases, malformed documents, foreign
  asset links), asset choice by ABI, checksum parsing and verification, redirect handling, size limits and cancellation
  against a fake HTTP client, the package/version/signer decision, the digest check at the installer, the controller's
  states (including Dismiss while installing and while waiting), and every state of the Updates screen. For the add-on:
  the choice of its file by its own version and the phone's ABIs, a checksum mismatch, a wrong package, a lower version
  code, another signing key (of the download, and of the installed add-on), the size cap, the chain from one tap to the
  installer with fakes, and every state and error of the Voice typing screen on the phone's outer and unfolded screen.
  The boundary tests name the new classes (`UpdateTarget`, `UpdateContext`, the add-on's card), so the keyboard still
  cannot reach any of them, and `tools/test_privacy_check.py` pins that the keyboard's permissions are unchanged and the
  add-on's allow-list is still the microphone only.
* The emulator jobs open the Updates screen and the Voice typing screen (with its "Download add-on" button) on the minified
  build and on the debug build. **No test taps "Check for updates" or "Download add-on"**: nothing in CI calls GitHub.

### What the closure check cannot see

The walk follows references that are written down in the code (in the dex files: calls, fields, types, constants,
superclasses, interfaces). It does **not** see:

* a **runtime registry**: an interface or `Runnable` held in a shared object that the settings side fills in at run time
  and the keyboard calls (the keyboard would never name the updater, only the interface);
* **reflection and class names in strings** (`Class.forName("...")`, a component name in an `Intent`);
* what happens in another process.

These are closed by review, not by the tool: a change that adds a callback hook shared between the keyboard and the
settings side is exactly what a reviewer must read. The URL check only covers the updater's own strings.

Code in the keyboard that needs to open the settings must **start them by action or component string** (an `Intent` with
the class name as a string, or the `MAIN` action and the package), never by writing `SettingsActivity` in the keyboard's
sources: the activity's class references the settings app, and with it the Updates screen, so the closure check would
(rightly) fail. If a reference is ever really needed, the class in between goes into `TRANSITIVE_ALLOW` in
`tools/privacy_check.py` with a written reason, and a test pins the entry (the one that pins the list empty today,
`test_an_allowed_intermediate_class_is_not_walked_through`, is changed in the same commit).

## Turning it off

There is no setting that removes the permission: for a Kaon without it, install **the offline edition** (below). In the
standard edition, if you do not want the keyboard to use it: do not tap Check for updates (it never runs on its own unless you
switch on the option), do not allow "Install unknown apps" for Kaon, or install updates by hand or with a store app
(Obtainium, for example) as before. A phone or ROM that lets you revoke the network permission of an app can do so; the
keyboard works without it.

## The offline edition

Every release also has `kaon-offline-<version>-<abi>.apk`: the same keyboard, built from the same commit with
`-Pkaon.edition=offline`, **without the `INTERNET` and `REQUEST_INSTALL_PACKAGES` permissions**. Android itself then refuses
any connection the app could try. Everything works as in the standard edition, except three things:

* **No update check.** Settings, Updates says which version you have, where new ones are, and lists what was imported (with
  Delete). It has no button and no switch, and checks nothing. Update by hand or with Obtainium (APK filter `^kaon-offline-`).
* **Imports instead of downloads.** Where the standard edition offers *Download* (the speech model for voice typing and the
  more accurate voice, a translation language and the translation engine, a language pack (Korean, Japanese and Chinese
  included), a "Better suggestions" pack, writing help's model and engine), the offline edition offers **Import files**. Its
  confirmation names every file to get and the GitHub release it is in (for example `voice-models-1`: `ggml-base-q5_1.bin`
  and `ggml-silero-v6.2.0.bin`; `voice-models-2`: `ggml-small-q5_1.bin`; `writing-help-2`: `SmolLM2-135M-Instruct-Q4_K_M.gguf`
  (or `granite-4.0-350m-Q4_K_M.gguf`) and `libkaonwriting-<abi>.so`; `language-packs-4`: `ja.kconv.gz`). Writing help's first question to its release (is it
  published?) is answered by the picked files too: a file not picked is named as still needed, never "not available yet". Get them on any device from
  [the releases page](https://github.com/namanwtf/kaon/releases), put them on the phone, tap Import files and pick them. Picking
  several at once, or a few at a time, both work.
* **No add-on install.** Settings, Voice typing does not download the old Kaon Voice add-on; voice typing is built in.

**How an import is checked.** The file picker is Android's own (the Storage Access Framework, `ACTION_OPEN_DOCUMENT`): no
permission, and Kaon can read only the files you pick, only while it runs. A file is chosen by its **SHA-256, not its name**:
for each file it needs, Kaon hashes the picked files of exactly the pinned size first (the catalogs know every size), and
reads no file larger than the pin allows. The match is then read through the very same code as a download
(`updater/.../ModelDownloader.kt`): copied into Kaon's private storage, checked against the same pin again, unpacked if it is a
`.gz`, and recorded with its pin. So the pins, the checks and the files on the phone are exactly those of the standard
edition, and a renamed file still works while a file with the right name and other bytes is refused. A file that was not
picked is named on screen ("Still needed: ..."), and nothing half-imported is used. The list of picked files (at most 64) is
kept in memory only, never on storage, and is gone when Android ends the app.

**Same package, same key, same version.** The two editions are one app (`io.github.namanwtf.kaon`, the one release
certificate, the same versionCode), so either installs over the other, both ways, and keeps your settings, learned words and
everything downloaded or imported. Two packages would have let both be installed side by side, but would split your learned
words and settings in two, and moving between them would mean exporting and importing; one app keeps the switch to a single
install. The standard edition's updater only ever picks `kaon-<version>-<abi>.apk`, so it never moves you to the offline
edition, and the offline edition cannot move you back. (F-Droid signs with its own key: see "F-Droid" below.)

**How it is built and held in place.** `-Pkaon.edition=offline` on any Gradle command (unset, or `standard`, is the standard
edition; any other value fails the build). It adds:

* `app/src/offline/AndroidManifest.xml`: removes both network permissions (`tools:node="remove"`);
* `app/src/offline/kotlin`: `Edition.OFFLINE = true`, and the `Transport` that serves the downloads from the picked files
  (`updater/.../PickedFiles.kt`) and refuses the update check. The standard edition's `app/src/standard/kotlin` returns the
  same connection as before, so its behaviour does not change at all. Every download of the shared code is made from
  `Transport` (`OfflineEditionTest` fails on a `Fetcher` made from anything else, or on any mention of the connection class);
* `app/src/offline/res`: its own words, and the standard ones that would say "download", replaced. Each keeps the arguments
  of the string it replaces (`OfflineEditionTest`, which CI's `offline` job also runs in this edition).

The shared screens ask `Edition.OFFLINE`, a constant, so R8 removes the other edition's branches: the standard edition's APK
carries none of the import code, and none of the offline edition's own words, which live in `app/src/offline/res` and are
reached through `OfflineWords` (the standard edition's `OfflineWords` is never read). Nothing in the offline edition refers to
the updater's connection class (`UrlConnectionClient`), so R8 removes it from its release APK. `tools/privacy_check.py --offline` reads every finished offline APK and fails on either permission, on any
network class anywhere (the updater package included), and on the connection class being there. CI's `offline` job builds the
offline release APKs, runs that check and holds them to the same size limits as the standard edition; release.yml builds,
signs, verifies and checks them the same way and lists them in `SHA256SUMS.txt`.

**Not verified:** the picker and the import were tested with fakes in unit tests and on no real phone. Some file managers
offer files they cannot open, or report no size; the import then hashes them too, or says the file is still needed.

## Reproducible builds

The same commit should give the same APK bytes on any machine, so that anyone (F-Droid included) can check that a published
APK was built from these sources. CI's `reproducible` job builds the release APKs twice from clean, in two checkouts in
different folders and without Gradle's build cache, and `tools/ci/compare_apks.py` compares them: it names every entry that
differs (contents, compression, dates, order, and a native library's build id). What keeps the bytes the same:

* the voice engine (`voiceengine/src/main/cpp/CMakeLists.txt`) maps the checkout, its build folder and the NDK to fixed names
  (`-ffile-prefix-map`), as the translation engine does: otherwise the folder the build ran in would be written into the
  library's debug information, and with it into its build id, which survives stripping;
* the APK carries no "dependency metadata" signing block (`dependenciesInfo`), a blob encrypted for Google Play;
* AGP writes zip entries with fixed dates, R8 and D8 are deterministic, and the dependencies are pinned by version.

The check compares unsigned APKs, since CI has no release key; a signature only adds the signing block.

## F-Droid

The store texts and pictures are in `fastlane/metadata/android/en-US/` (title, short and full description, the icon,
screenshots made from the README's real emulator screenshots by `tools/fastlane/make_screenshots.py`, and
`changelogs/<versionCode>.txt`). CI checks them (`tools/fastlane/check_metadata.py`); a missing changelog for the current
versionCode is a warning, to be written at release time with CHANGELOG.md.

What a build recipe in fdroiddata needs (adding it is the owner's step):

* the **offline edition**: `gradleprops: [kaon.edition=offline]`. F-Droid does not accept an app that updates itself, and the
  offline edition has no updater and no network permission at all;
* `subdir: app`, `gradle: [yes]`, `ndk: 28.0.13004108`, and only the `third_party/whisper.cpp` submodule
  (`tools/voice/checkout_whisper.sh`, or `submodules: true`); the translation engine's submodules are not needed to build the
  app;
* one APK per versionCode: the universal APK (`app-universal-release-unsigned.apk` with `-Pkaon.splitAbis=true`, or the
  single APK of a build without it), since the split APKs share one versionCode.

What cannot work there, or needs F-Droid's reviewers to decide:

* **Signing.** F-Droid signs with its own key, so an F-Droid install cannot be updated by a GitHub APK (or the other way
  round) without uninstalling first, which deletes learned words unless they were exported. With reproducible builds F-Droid
  can instead ship the APK signed with Kaon's key (`Binaries:` and `AllowedAPKSigningKeys:` in the recipe), so both sources
  are the same app; for that its build must give exactly the bytes of `kaon-offline-<version>-universal.apk`.
* **The translation engine is native code built by Kaon's CI, not by F-Droid** (`libkaontranslate-<abi>.so`, release
  `translate-engine-2`, rebuilt and compared by CI's `engine` job). The offline edition only imports it from a file the user
  picks, but F-Droid may still want an anti-feature, or translation left out of its build.
* **The language, prediction and speech data** are files from Kaon's releases (open data, pinned); they are imported, not
  bundled, as in every edition.
* **ONNX Runtime** (swipe typing, MIT licence): its Java API and JNI library come from Maven Central's onnxruntime-android
  like every other dependency; its `libonnxruntime.so` is Kaon's, built from ONNX Runtime v1.23.0's sources with the swipe
  model's operators only, fetched by the build from the release `onnxruntime-1` and checked against
  `tools/onnxruntime/onnxruntime.tsv`. A recipe that builds it from source runs `tools/onnxruntime/checkout.sh` and
  `tools/onnxruntime/build.sh --check` (the NDK, python3, and the archives ONNX Runtime's CMake fetches from GitHub at pinned
  SHA-1s), then Gradle with `-Pkaon.ortDir=build/onnxruntime`; the build is reproducible, so the APK keeps the same bytes
  (docs/DECISIONS.md, "The APK's size"). The prebuilt JNI library of the AAR may still be a question for F-Droid.

## Not verified

* No real phone: the check, the download and the install (the keyboard's and the add-on's) were exercised only against
  fakes in unit tests, and the screens only on emulators without a tap on the button. For the add-on in particular: the
  install of a second package through a `PackageInstaller` session whose `appPackageName` is the add-on's, the "Install
  unknown apps" screen coming back to the add-on's step, and the add-on's microphone step directly after the install. The first real run is the first time the code talks to GitHub and to
  Android's installer (session API, the confirmation, the "Install unknown apps" screen on real devices, the behaviour of
  OEM installers).
* The signer comparison uses the app's *current* signers; a key rotation (APK Signature Scheme v3 lineage) would be
  refused as a mismatch until this is changed. Kaon has not rotated its key.
* GitHub's anonymous API limit (60 requests an hour per IP) is reported as "asking for a pause"; shared networks can
  reach it.
