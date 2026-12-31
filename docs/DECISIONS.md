# Decisions

Decisions taken while building Kaon, newest last. Each one says what was chosen and why.

## Written from scratch
Kaon is a new keyboard, not a fork: its own input method service, canvas keyboard view, layouts, prediction engine,
settings and gestures. Reason: a fork drags in a large legacy code base, its history and its upstream's design; a
small purpose-built code base is easier to keep fast, private and consistent with the other Cosmos apps. The only
third-party code is the swipe-decoder approach from CleverKeys (GPL-3.0, attributed in each file) and ONNX Runtime.

## No Google gesture library
Swipe typing never loads Google's closed gesture library, and Kaon gathers no gesture data. Swipe typing is Kaon's
own open-source engine (see `swipe/docs/swipe-accuracy.md`).

## Swipe engine: CleverKeys' CTC encoder + a lexicon beam search over Kaon's own dictionaries
Licence check (done from the CleverKeys repository): the code is GPL-3.0-only; its `NOTICE` says the bundled CTC
swipe encoder (`ctc_swipe_encoder.onnx`, 3 MB, sha256 `84718e6e...`) was trained from scratch by the CleverKeys
project on the FUTO swipe corpus and the How-We-Swipe corpus (both MIT) with no FUTO model weights or outputs, and
is distributed under GPL-3.0. GPL-3.0 and MIT are compatible, so Kaon reuses the encoder and ports the featuriser
and beam decoder, keeping attribution. Limits of this check: the dataset licences are CleverKeys' own statement; the
sandbox Kaon was built in could not reach huggingface.co or osf.io to confirm them. FUTO's own model weights
(non-OSI licence) are not used and nothing was copied from FUTO Keyboard. Words come from Kaon's own dictionaries, so every language with a dictionary can be swiped. The model takes key geometry as an input, so any layout with up to
64 letter keys works; a geometric (distance-based) emission model with the same decoder is the fallback if the
neural model cannot load.

## Voice: separate add-on APK, no INTERNET for the add-on
*Superseded on 2026-12-06 by "Voice typing is built into the keyboard" below: the keyboard now holds `RECORD_AUDIO` and runs the
same engine itself. Kept for the history; the add-on still exists for people who have it.*

The keyboard APK declared no INTERNET permission (until 0.1.3, see "In-app updates" below), and no RECORD_AUDIO. Dictation runs in a separate "Kaon
Voice" add-on (whisper.cpp + Silero VAD, multilingual base model bundled in the add-on) that owns the microphone
permission, has no INTERNET permission (and still has none), and only talks to a Kaon keyboard signed with the same
key. Reason: the 50+ MB model costs only those who install the add-on, and the main APK stays small, with the
microphone and the model out of the process that sees every keystroke. Transcript
cleanup (fillers, stutters, self-corrections, punctuation) is rules-based and lives in the keyboard; no on-device
language model, because rules fit the battery budget and are predictable.

## Releases
Every push to `main` builds minified release APKs (one per ABI plus a universal one), signs them with the repository
release key and verifies the signature against the expected certificate. A GitHub Release is published when the
version in `app/build.gradle.kts` has no release yet; versions ending in `-dev` are built and verified but not
published. The keystore is written to the runner's temp directory only and deleted at the end of the job; if the JDK
cannot load it, the release steps are skipped.

## In-app updates: the keyboard gets INTERNET, for a check the user taps (0.1.3)
**Date:** December 2026. **Decided by:** the project owner, explicitly and informed, after the alternatives below were
laid out. **This reverses** the earlier rule that the keyboard APK has no `INTERNET` permission (the Kaon Voice add-on
keeps its "no INTERNET" rule unchanged).

*Why.* A keyboard that can only be updated by hand is a keyboard people leave on a version with a known crash. Store apps
(Obtainium and similar) work, but not everyone has one, and a self-contained "is there a newer Kaon? download, verify,
install" flow, the way the sibling Atom app does it, is what the owner wants.

*What was chosen.* A built-in updater in the keyboard APK, which does nothing until the user taps: Settings, Updates,
**Check for updates** (one request to `api.github.com`), then **Download** (the APK and `SHA256SUMS.txt` from
`github.com`), then **Install** (Android's own installer, which asks to confirm). An optional switch, off by default,
repeats the first step when the settings open. Full description: [UPDATES.md](UPDATES.md).

*Alternatives considered.* (1) Keep the keyboard offline and ship the updater as a second add-on APK (like Voice):
keeps the keyboard's manifest clean, but the user then has to find and install an updater by hand first, which defeats the
point. (2) Only a link to the releases page in the browser, no download: no permission needed, but nothing is verified and
the user does the work. (3) Built into the keyboard: chosen.

*The trade-off, stated plainly.* The keyboard process now holds `INTERNET`, and it sees every keystroke, passwords
included. Android grants the permission per app, not per class, so the separation between "the code that handles typing"
and "the code that checks for updates" is a boundary in the source and in CI, not one the operating system enforces: a
future change (or a compromised dependency or build) could in principle send typing out, and the checks below are what
should make that visible, not what makes it impossible. The code is on GitHub and the APKs are built there; a user who
does not accept this trade-off can stay on 0.1.2 or earlier, or keep updating by hand. (There is no build flag that
leaves the updater out: a source build would have to remove the `:updater` module, its glue and the two permissions by hand.)

*Mitigations (all enforced in CI).* Network only on a user tap, no background work of any kind (no service, receiver,
job, alarm, boot hook, wake lock); only GitHub hosts, HTTPS only, cleartext off in the manifest and in a network
security config; a generic User-Agent and no identifiers, cookies or telemetry; all network code in one pure Kotlin
module (`:updater`) with no dependency on the keyboard code, and a test that fails if network classes appear in any other
module; a test that the keyboard service and its packages do not reach the updater, directly or through any chain of
helper files (the transitive closure of the reference graph); `tools/privacy_check.py --updater` checks the finished APK,
including in its dex files that only the updater package references network classes, that none of the keyboard's classes
reach the updater through any chain of classes, that the native libraries import no networking functions, and that URLs
in the updater are https to the four allowed hosts (the closure follows written-down references only: it does not see a
callback that the settings side registers at run time in a shared object, reflection or class names in strings, so
those stay a matter for review; the source test over-approximates and the dex check is the authoritative one; the
keyboard must start the settings by action or component string, not by naming `SettingsActivity`; see UPDATES.md); the add-on still cannot have `INTERNET`; the download is deleted unless
its SHA-256 matches the release's checksum list, its package is ours, its version code is higher and it is signed by
exactly the installed app's certificates; never a downgrade, never a pre-release.

*Not covered.* A compromised GitHub release is only caught by the signing-key check, not by the checksum (the checksum
list is in the same release). Nothing here has run on a real phone yet.

## The Kaon Voice add-on is downloaded and installed from the keyboard's settings (0.1.6)
**Date:** December 2026. **Decided by:** the project owner's request: the add-on should install inside the app, like the
keyboard's own update, instead of sending the user to a browser page.

*What was chosen.* Settings, Voice typing gets **Download add-on (about 60 MB)** (and, with the add-on installed, **Check for
add-on update** / **Update add-on**). One tap asks GitHub for the latest release, downloads and verifies the add-on, and hands
it to Android's installer (which asks the user to confirm). It is the keyboard's updater, generalised by a small `UpdateTarget`
(which package, which asset name, which size limit): no second copy of the code, no new permission, no new host, no new
component. The add-on stays offline and unchanged; `tools/privacy_check.py --voice` still fails it on `INTERNET`.

*Rules kept.* Network only on a tap; HTTPS to the same four hosts; every redirect hop checked; the file is accepted only when
its SHA-256 is in the release's `SHA256SUMS.txt`, its package is `io.github.namanwtf.kaon.voice`, its version code is higher than
the installed add-on's (or none is installed) and **all its signing certificates are exactly the keyboard's own** (the add-on
is signed with the same release key; the existing signer-equality check generalises to "the keyboard's"). An installed
add-on signed with another key is refused with "uninstall it first" before any request, because Android would refuse the
update anyway. The size cap for the add-on is 128 MB (the keyboard's stays at 100 MB): about twice the add-on's size, so a
model change does not need a new keyboard build, and still a fixed bound.

*Alternatives considered.* (1) Keep the browser link only: nothing verified, and the user does the work; kept as the small
"Open the download page instead" fallback. (2) Make the add-on update itself: it would need `INTERNET`, which it must never have.
(3) A separate downloader app: one more thing to install first, which is the problem being solved.

*Cost.* The keyboard's reachable network code grows by one more caller of the same code path (the Voice typing screen); the
isolation tests and the APK check name the new classes and still prove that the keyboard cannot reach them. Nothing has run
against the real GitHub or a real installer yet (see UPDATES.md, "Not verified").

## One language, two lists: the app's list owns it, the system follows

The keyboard has two notions of "language": the layouts the user turned on in Settings (`enabled_layouts`, what the globe key
visits) and the subtypes Android keeps per keyboard (the system picker, the navigation-bar switcher, what the system
re-announces when Kaon becomes the active keyboard again). Before, the two drifted: switching with the globe never told the
system, so after another keyboard had been used the system could announce its older subtype and silently put the keyboard
back to a previous language; a language chosen in Settings, or "Reset all", changed the stored language but not the open
keyboard.

Decision: **the app's own state is the source of truth** for which layout is shown, and it tells the system. On every
language change made inside Kaon (globe key, Settings, reset) the keyboard announces the matching subtype to the system
(`switchInputMethod(own id, subtype)`, API 28+; any failure is ignored and the keyboard simply works as before). A choice in
the system picker (long-press on the globe, or the navigation-bar switcher) is an explicit user action and is followed, but it
does not add the language to the globe's list. Answers the system sends within 1.5 s of an announcement are not read as a
choice (so two quick taps on the globe cannot make the keyboard bounce back), and an open keyboard follows a language that
Settings writes. What is *not* done: the list of Settings is not derived from Android's enabled subtype list, because that
would make the keyboard's behaviour depend on a system screen most people never open; the globe's list stays Kaon's.

## Dictionaries and learned words: loaded once, in the background, kept until memory is short

The `.kdic` dictionary (0.2 to 0.6 MB) and the learned words used to be read on the typing thread the first time suggestions
were asked for after each show of the keyboard, and freed on every hide. Now the keyboard never reads them on the typing
thread: a background thread loads them when input starts, until then the strip shows the typed word only and the flick-up
hints are absent, and both ask again as soon as the load is done. Hiding the keyboard saves what was learned (30 s after a
change, and on hide) but keeps the dictionary in memory for the next show; it is freed when Android reports memory pressure
(`onTrimMemory`) while the keyboard is hidden, and when the service ends. Looking at the loaded dictionary never waits for a
file being read, and neither does freeing it: a release while a load is queued or running marks a new generation, the load
finishes (or is skipped), finds it is stale and keeps nothing, and nobody is told it is ready. A language without a
dictionary, or with a damaged file, is tried once and then left alone.

## Typing stats: totals only, on the phone, counted where learning is allowed
**Date:** December 2026. Settings, Typing stats shows a few totals (words by method, taps saved, auto-corrections and how many
were undone) next to the size of the learned-words store. *Chosen:* whole numbers only, in their own private preferences file;
counted in memory and written with one `apply()` when the keyboard hides or at most every five minutes; never in password,
incognito or no-suggestion fields; a master switch and a confirmed reset; no export, no sharing, no network. *Left out:* a
per-day history (a record of when you type is more than the totals need) and any chart. See [STATS.md](STATS.md).

**Counting is on by default, deliberately.** A page of totals that starts empty and needs a switch before it shows anything
would be a page most people never see. The reasons it is safe to start on: the numbers are aggregate counters, with no
content (no word, app, field kind or time of a key press); they live in a private file that is not backed up and has no export
or share path; and they are strictly less sensitive than the learned-words store, which already holds the words themselves and
is on by default. The switch is on the page itself, one tap away, and turning it off keeps what was counted until Reset. To start
off instead, change `PrefsStatsStore.DEFAULT_ENABLED` to `false` (one line in `stats/StatsStore.kt`); nothing else depends on it.

## Voice typing is built into the keyboard: one app, the model downloaded once (2026-12-06)
**Date:** 2026-12-06. **Decided by:** the project owner, in these words: "voice is built into the keyboard. One app. Kaon asks
for microphone permission. The first time the user taps the mic, Kaon offers to download the offline speech model (about 57 MB)
once; audio never leaves the phone; the keyboard APK stays small." **This reverses** the rule above that the keyboard never
holds `RECORD_AUDIO`.

*Why.* With the add-on installed, a tap on the mic key did "nothing" on the owner's Android 16 foldable. A second app that has
to be installed, opened once, granted the microphone and then bound across apps has too many ways to fail quietly (see
VOICE.md, "Why a tap could do nothing"). One app removes the cross-app binding, the second permission prompt and the second
install.

*What was chosen.* The add-on's engine (whisper.cpp, the Silero voice detector, the clean-up) is now a library module,
`:voiceengine`, used by both the keyboard and the add-on. The keyboard runs it in its own process, only after a tap on the
mic key, only while the keyboard is on screen, and frees the model when the dictation ends; nothing is loaded when the keyboard
starts. The mic key is on the keyboard from a fresh install (the *Microphone key* switch, in fields that take dictation, on
phones the native library is built for). On its first tap a small Kaon screen asks for the microphone (Allow / Not now;
Android's app settings when it will not ask again: a dialog that was only dismissed is not taken for that, and a final "no" is
remembered so the next visit opens on the settings step), then offers the speech model: about 57 MB, downloaded once from the fixed
GitHub release `voice-models-1` of this repository, checked against the SHA-256 pins compiled into the app
(`tools/voice/models.sha256`), kept in the app's private no-backup folder. The APK carries the native library only (see VOICE.md for the sizes), not the model.

*The old add-on.* Someone who has the Kaon Voice add-on and has not downloaded the model gets Kaon's own setup on the mic tap
(the owner's decision after review: the add-on had kept the built-in path out of sight), with **Use the Kaon Voice app for
now**, remembered until the model is downloaded (also a switch in Settings, Voice typing); every failure of the add-on leads
to the built-in setup. Once the model is downloaded the keyboard uses its own engine, and Settings, Voice typing says the add-on can be
uninstalled (the button opens its page in Android's settings: an uninstall request would need `REQUEST_DELETE_PACKAGES`, one
more permission). The in-app "Download add-on" is no longer offered to people who do not have it. The add-on APK is still
built; whether releases keep shipping it is decided later.

*Rules kept, and checked in CI.* `tools/privacy_check.py` lets the keyboard hold `RECORD_AUDIO` and still fails it (and the
add-on) on any foreground service, `SYSTEM_ALERT_WINDOW`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` or any other new permission; the
setup screen must not be exported. No network code outside `:updater`; the model download uses the updater's fetcher with the
same four GitHub hosts and HTTPS only, and no new host. The keyboard's code reaches the setup screen by a component name kept in
a string resource, never by naming it, so it still cannot reach the download code (closure check). The microphone stops when
the user taps again, types, switches fields, hides the keyboard, or turns the screen off; a fold or unfold keeps it going, as
before.

*Alternatives considered.* (1) Keep the add-on and fix its binding: the cross-app microphone rules of Android 14 to 16 and
vendor "auto-start" blocks are outside Kaon's control, and the owner wants one app. (2) Bundle the model in the APK: about 60 MB
more for everyone, including people who never dictate. (3) Download from huggingface.co: a new host. (4) Ask GitHub's API for
the release and take its asset links: one more request and a rate limit, while the pins in the app decide what is accepted
anyway; the fixed links were chosen.

*Cost.* The process that sees every keystroke now also holds the microphone permission. Android shows its own indicator while
the microphone is open. What runs is the same code the add-on ran, and nothing of it has run on a real phone in this build yet.

## Learned data is encrypted at rest; email addresses, phone numbers and addresses are learned (after 0.1.8)

*Decision.* Everything Kaon learns (learned words, emoji recents and tones, and the new personal details) is written encrypted:
AES-256-GCM with a random data key, which is stored only wrapped by a non-exportable Android Keystore key (StrongBox when the
phone has it, else the TEE). Details and the threat model: [PRIVACY.md](PRIVACY.md). Email addresses, phone numbers and postal
addresses are learned only in fields whose input type says what they are (an email address only in an email field), only when
the user typed most of the value on the keys and nothing came into the field from elsewhere in that visit (no paste, no
autofill), once per value per visit, once the same value was
used twice; never in search fields or while the phone is locked. They are offered only in matching fields (a learned email
address also in a text field, only after an `@`). The setting "Learn email addresses, phone numbers and addresses" (on) turns
it off without deleting; a separate Delete action deletes.

*Why the data key is replaced so reluctantly.* Every learned file depends on `vault.key`. Android throws
`UnrecoverableKeyException` and other Keystore exceptions for passing faults too (a busy or restarting keystore daemon), so
treating any of them as "the key is gone" would erase everything the user taught Kaon after one bad moment. Only a key the
Keystore certainly does not have counts as lost; a key that is there but does not open the file is acted on only when a later
run sees it again, as is a missing `vault.key` while encrypted files are there (after trying a key written just before a
crash, or a kept one, newest first, that opens the data there); a replaced wrapped key is always kept (`vault.key.old`, then `.old.1`, `.old.2`, never written over
until all three are taken). A language held after a passing failure is read again as soon as the key is ready, in the same
process, and merged with what was learned meanwhile.

*Why learned data does not move to a new phone.* The key cannot leave the old phone's Keystore, so a transferred copy could
not be opened; the data extraction rules leave it out of backups and device transfer, and Export and Import move the words.
Personal details are deliberately not exported.

*Why envelope encryption.* A Keystore call costs milliseconds (more in StrongBox); with the data key unwrapped once per process,
a save is a software AES pass over a few kilobytes, on the saves that already existed.

*Why no unlock requirement.* The keyboard saves when it hides, often as the screen locks; a key bound to the unlocked state
would lose those saves. So a running phone that was unlocked once, or root on it, can use the key. Encryption at rest protects
copies of the files, not a phone that is running.

*Why stats stay plain.* They are a few totals read on the main thread when the keyboard starts; encrypting them would add a
Keystore call to every start for numbers that hold nothing typed.

*Alternatives considered.* (1) Jetpack Security's EncryptedFile and EncryptedSharedPreferences: deprecated, and a new
dependency for what a few dozen lines of `javax.crypto` do. (2) SQLCipher: a native library and a database for kilobytes.
(3) Encrypt each file with the Keystore key directly: a secure-hardware call per save, slow in StrongBox and costly in battery.
(4) Use the field's autofill hints: Android gives them to the autofill service, not to the keyboard.


## An offline edition without the internet permission: a build switch, one app (after 0.1.36)

**Decision.** Every release also publishes `kaon-offline-<version>-<abi>.apk`, built with `-Pkaon.edition=offline`: no
`INTERNET` and no `REQUEST_INSTALL_PACKAGES`, no update check, and every download replaced by an import of files the user
picks, checked against the same pins ([UPDATES.md](UPDATES.md#the-offline-edition)). It is the same package, signed with the
same key, with the same versionCode as the standard edition.

*Why.* Some people want a keyboard that cannot go online at all, and F-Droid does not take apps that update themselves. The
standard edition's network use was already only on a tap; the offline edition makes "never" something Android enforces.

*Why a Gradle property and not a product flavour.* A flavour renames every task and output (`assembleStandardRelease`,
`testStandardDebugUnitTest`, new APK folders), so CI, the release workflow, the docs and every developer command would change
for the standard edition. The property adds two source folders and two overlays only when it is set; without it the build is
the one of 0.1.36.

*Why the same package and key.* Settings, learned words and imported files stay when switching editions, in both directions,
with one install. Two packages could be installed side by side but would split the user's data. The cost: no one can have
both at once, and an F-Droid build (signed by F-Droid) cannot replace a GitHub one without a reinstall unless F-Droid ships the
reproducible, developer-signed APK.

*Why imports are matched by SHA-256.* Browsers and file managers rename downloads ("file (1).bin"); the pin is what the app
trusts anyway. Matching by pin, the same size first, keeps one rule for both editions and never reads a file that is too big.

## The APK's size: what it is made of, and what was made smaller without removing anything (after 0.1.37)

CI holds every keyboard APK to its 0.1.30 size plus 0.5 MB (`tools/ci/check_apk_size.py`, the jobs "APK sizes" and "Offline
edition"). After 0.1.37 only 49,102 bytes of that were left. These changes gave room back without removing a function, a
language, a translation or a setting; what the app reads and runs is the same.

What the arm64-v8a APK of 0.1.37 is made of (compressed bytes of each part in the published APK):

| part | bytes | |
|---|---:|---|
| `libonnxruntime.so` (swipe typing's model runtime, from Maven) | 19,242,472 | stored, 16 KiB aligned |
| the 33 dictionaries of the languages with a layout (`assets/dicts`) | 13,028,069 | stored until this change |
| the swipe model (`swipe/kaon_swipe_encoder.onnx`) | 2,826,248 | half-precision weights, hardly compress |
| `classes.dex` | 2,074,300 | R8 (full mode), Kotlin metadata already gone |
| `libkaonwhisper.so` (voice typing's engine) | 1,729,488 | stored, 16 KiB aligned |
| emoji names and keywords in 33 languages (`assets/emoji`) | 1,087,934 | |
| `resources.arsc` (every string in every language) | 799,868 | stored, as Android requires from targetSdk 30 |
| Hindi's Latin-letters table (`assets/translit/hi.tsv`) | 364,929 | |
| everything else | 294,263 | |

What changed, measured on the unsigned release APKs as CI builds them (bytes; CI's size tables give the totals):

| change | arm64-v8a | armeabi-v7a | x86_64 | universal |
|---|---:|---:|---:|---:|
| `libkaonwhisper.so` linked with `--pack-dyn-relocs=android` | −65,536 | −16,384 | −49,152 | −131,072 |
| the dictionaries compressed like every other asset | −4,738,721 | −4,738,721 | −4,738,721 | −4,738,721 |
| build-tool-only files of the libraries left out | −24,863 | −24,863 | −24,863 | −24,863 |
| **standard edition, all together** | **−4,829,120** | **−4,779,968** | **−4,812,736** | **−4,894,656** |
| room left under the limit, standard edition | 4,878,222 | 4,829,070 | 4,861,838 | 4,943,758 |
| room left, offline edition | 4,894,094 | 4,844,942 | 4,877,710 | 4,959,630 |
| Kaon Voice add-on (the library and the builtins tables) | −78,034 | −36,458 | −74,930 | −156,850 |

The offline edition gets the same savings as the standard one (arm64-v8a 41,508,234 to 36,679,110 bytes).

The native libraries are stored and aligned to 16 KiB (for phones with 16 KiB pages), so a library that shrinks moves the
ones after it by whole 16 KiB steps: the APK's change is the library's change rounded to such a step, which is why the same
whisper change is worth 64 KiB on arm64 and 16 KiB on armeabi-v7a.

* **Packed relocations.** The voice engine is linked with `-Wl,--pack-dyn-relocs=android`
  (`voiceengine/src/main/cpp/CMakeLists.txt`): the table that tells the loader which addresses to fix up is written in
  Android's packed form, which Android has read since 6.0 (minSdk is 26). The code is unchanged, only that table is smaller:
  the library is 64,496 bytes smaller on arm64, 22,920 on armeabi-v7a and 61,392 on x86_64, in the keyboard and in the
  Kaon Voice add-on. Still 16 KiB page aligned. Tried and not kept: `-fdata-sections` for all of whisper.cpp (no change),
  `--icf=safe` (no change) and `--icf=all` (36 KB, but it may merge functions whose addresses are compared).
* **Dictionaries compressed.** They were stored uncompressed "so that they are not decompressed twice", but nothing maps them
  from the APK: `KdicDictionaries` reads each one on its loading thread into one array (`KdicDictionary.read(stream.readBytes())`),
  and Android's asset stream inflates as it is read, without a second whole copy. So the only cost is the inflating, on the
  loading thread, once per load: on a desktop JVM 4.3 ms for English (0.62 MB to 0.41 MB), 5.0 ms for German, 1.3 ms for
  Hindi, next to the 2.2 ms the parsing itself takes (Kaon Bench, "Cost"); a phone takes a few times longer. Nothing is read
  on the typing thread, and the bytes read are the same. The language packs' dictionaries are files and are not affected.
* **Build-tool-only files.** `META-INF/*.version` (AndroidX version stamps for Android Studio's inspectors),
  `kotlin/**.kotlin_builtins` (tables for kotlin-reflect, which Kaon does not use) and `DebugProbesKt.bin` (the coroutines
  debug agent's) are left out of the keyboard and the add-on (`packaging.resources.excludes`). The licence files stay.

* **ONNX Runtime with the swipe model's operators only** (0.1.39). The Maven AAR's `libonnxruntime.so` carries every
  operator and the XNNPACK provider, for a model whose graph, as the runtime optimises it, uses 32 operator types. ONNX
  Runtime's own, documented way to drop the rest is a *reduced operator build*: `tools/ci_build/build.py` of the same tag
  (v1.23.0) with `--include_ops_by_config`, here `tools/onnxruntime/ops.config` (the model's operators before and after the
  runtime's graph optimisations, basic to all, so the optimiser finds every fused kernel it uses).
  `tools/onnxruntime/build.sh` builds it with the AAR's options where they matter (`--android --build_shared_lib
  --enable_lto --use_nnapi --config Release`, NDK 28.0.13004108, API 26; not `--use_xnnpack`; plus `--disable_ml_ops`), the
  relocations packed as above, stripped. The same exported C API (`OrtGetApiBase` and the CPU and NNAPI provider entry
  points, `VERS_1.23.0`), so the AAR's Java classes and JNI library are kept and only its `libonnxruntime.so` is replaced.
  The model stays the `.onnx` file and the session the same (`ALL_OPT`, CPU provider, one thread).

  | `libonnxruntime.so` | Maven AAR | Kaon's | less |
  |---|---:|---:|---:|
  | arm64-v8a | 19,242,472 | 9,510,624 | 9,731,848 |
  | armeabi-v7a | 13,923,568 | 6,301,108 | 7,622,460 |
  | x86_64 | 23,048,768 | 11,739,856 | 11,308,912 |

  The APKs (release, unsigned, standard edition, against 0.1.38's as CI built them): arm64-v8a 36,821,637 to 27,089,541
  bytes (−9,732,096), armeabi-v7a 31,028,765 to 23,410,205 (−7,618,560), x86_64 40,931,689 to 29,626,729 (−11,304,960),
  universal 77,190,139 to 48,534,523 (−28,655,616); the offline edition by the same. Swipe typing, the model and its outputs
  are unchanged. A *minimal* build would be smaller still, but needs the model converted to ONNX Runtime's own format.

  How it gets into the APK, and how it is checked:
  * **Where the libraries come from.** Not from the repository and not built by Gradle: the release `onnxruntime-1`, made
    once by the owner with the Publish downloads workflow (kind `onnxruntime`, `tools/onnxruntime/publish.sh`: built from the
    pinned sources, checked, then uploaded). `tools/onnxruntime/onnxruntime.tsv` names the release and pins each ABI's file
    (SHA-256 and size); a new library needs a new tag. The app's build (`onnxRuntimeLibs` in `app/build.gradle.kts`) fetches
    each file once into Gradle's cache (`~/.gradle/caches/kaon-onnxruntime/`), checks it against the pin and packages it in
    place of the AAR's; after the native libraries are merged it checks again that each ABI's `libonnxruntime.so` is the
    pinned one (never the AAR's), and packaging leaves it as it is, so the APK carries exactly the pinned bytes. With no
    network and nothing cached the build stops and says what to do; it never falls back to the AAR's library.
  * **Reproducible.** The workflow "ONNX Runtime" (`.github/workflows/onnxruntime.yml`, run when anything ONNX Runtime is
    built from or checked with changes, and on request) builds each ABI again on a fresh runner and compares it with the pin
    byte for byte; each of the three pins was first built here and then again, the same to the byte, on GitHub's runner. What
    makes that work is in `tools/onnxruntime/build.sh` (the commit, the tools at pinned versions from PyPI,
    `-ffile-prefix-map`, fixed folders).
  * **The same outputs as the full runtime.** `tools/onnxruntime/reference_check.sh` runs the swipe model with a library
    the way the app does, on Android's own C library and dynamic linker (from the emulator's system image) under qemu's user
    mode, on 19 fixed inputs (the golden traces, two people's swipes, a straight line; layouts of 10, 26, 33 and 64 keys),
    and compares with the full runtime's outputs (`swipe/src/test/resources/swipe/ort/encoder_reference.bin`, written by the
    :swipe module's `OnnxRuntimeReferenceTest`, which fails when the model's outputs change). Kaon's library and Maven's give
    **exactly the same outputs, bit for bit**, on arm64-v8a as a Cortex-A53 and as a Cortex-A76, and on x86_64 as a Nehalem
    (SSE4) and as a Haswell (AVX2); both are within 2.3e-5 of the reference made on the desktop. armeabi-v7a cannot be run
    that way: qemu stops a 32-bit ARM process at a misaligned word read that the Linux kernel completes, and ONNX Runtime
    makes such reads while parsing a model, Maven's library too. Its kernels are the same sources and the same operator list.
  * **On the emulators.** `OnnxRuntimeReferenceDeviceTest` runs the same inputs through `OnnxEmissionModel` with the APK's
    runtime and JNI library on every E2E emulator (x86_64, 16 KB pages included); the minified legs still require that the
    neural swipe model ran under R8.
  * **A model that needs another operator** does not load with this runtime (the swipe engine would fall back to its
    geometric model): `tools/onnxruntime/check_ops.py` (in the workflow) compares the model's operators at every optimisation
    level with the list and names what is missing, and the reference test above fails until the reference is written again.
  * **Building it from source** (F-Droid, or anyone who does not want the release's files): `tools/onnxruntime/checkout.sh`
    (ONNX Runtime v1.23.0, about 900 MB, plus the archives its build fetches from GitHub at the SHA-1s its
    `cmake/deps.txt` pins), then `ANDROID_HOME=... tools/onnxruntime/build.sh --check` (the NDK, python3; 30 to 60 minutes
    per ABI on 4 cores; `--check` fails unless each library is the pinned one), then build the app with
    `-Pkaon.ortDir=build/onnxruntime`: the build takes the files from there instead of the release, and checks them against
    the same pins.

Looked at and left as they are:

* `classes.dex`: R8 already runs in full mode with resource shrinking (R8's own, which removes unused resources more
  precisely than the old shrinker) and strips the Kotlin metadata. Kaon's own class names are kept on purpose: the privacy
  check reads them (`app/proguard-rules.pro`); obfuscating them would save about 10 KB. `-keep class ai.onnxruntime.**` keeps
  about 60 KB of ONNX Runtime's Java classes, some unused (training, other providers); a narrower rule would save perhaps
  20 KB, but the JNI library looks classes and constructors up by name, so a mistake would only show as a crash at the first
  swipe in a release build.
* `resources.arsc`: aapt2's sparse and compact encodings would make it smaller, but aapt2 applies them only from minSdk 32
  (`aapt2 optimize --enable-sparse-encoding` leaves this APK's table as it is). No locale or translation is removed (no
  `localeFilters`).
* No PNG or WebP is in the APK; the icons are vectors.
* The text assets (emoji names, `hi.tsv`, Hinglish voice table) are already deflated; a binary format would save perhaps a
  quarter of each, for new readers and writers.

Options with a cost, left for a decision:

* **The native libraries compressed in the APK** (`jniLibs.useLegacyPackaging = true`): about 13 MB less to download on
  arm64, but Android then extracts the 21 MB of libraries on install, so the app takes about 8 MB *more* space on the phone,
  and they can no longer be mapped straight from the APK.
* **The emoji names of the languages other than English moved to the language packs**: about 1 MB, but emoji search in those
  languages would then need a download (or a picked file in the offline edition), which it does not today.
