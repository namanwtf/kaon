# What Kaon keeps, and how it is protected

Kaon learns from what you type so that its suggestions fit you. Everything it learns stays on the phone: no learning code
reaches the network (the boundary is checked in CI, see [TESTING.md](TESTING.md)), `android:allowBackup="false"` keeps it
out of Android's cloud and adb backups, and data extraction rules (`res/xml/data_extraction_rules.xml`) leave it out of a
device-to-device transfer too. After 0.1.8, what it learns is also **encrypted on the phone's storage**. This page says what
is kept, how it is encrypted, and what that does and does not protect against.

## What is kept

| What | Where (under the app's private storage) | How |
|---|---|---|
| Learned words, word pairs, words typed lately, corrections you undid, your own corrections (per language) | `files/learned/userdict_<language>.sealed` | encrypted |
| Learned email addresses, phone numbers and postal addresses | `files/learned/personal.sealed` | encrypted |
| Your words and shortcuts: the words and text shortcuts you added yourself in Settings | `files/learned/own_words.sealed` | encrypted |
| How you type: per-key tap offsets and counts | `files/learned/touch_model.txt` | encrypted |
| Recent emoji and the skin tone chosen per emoji | `shared_prefs/kaon_emoji.xml`, values `recents` and `tones` | encrypted (each value) |
| The clipboard history (*Keep a clipboard history*, off by default): the clips' text, when each was copied, which are pinned, and the time stamps (numbers only) of clips you deleted | `no_backup/clipboard/history.sealed` | encrypted, with the learned words' key (see [Clipboard history](#clipboard-history)); never backed up; deleted when the switch goes off |
| The wrapped data key (see below) | `files/learned/vault.key` | wrapped by the Keystore key |
| Previous wrapped data keys, kept when one had to be replaced (at most three) | `files/learned/vault.key.old`, `.old.1`, `.old.2` | wrapped by the Keystore key |
| A note that the data key did not open in a run (a random run id, nothing else) | `files/learned/vault.key.lost` | plain, holds no data |
| Typing stats: whole-number totals (words typed, letters, emoji picked...) | `shared_prefs/kaon_stats.xml` | plain, on purpose (below) |
| The language of each app (*Remember the language for each app*, off by default): an app's package name and a layout id, at most 200 apps | `shared_prefs/kaon_app_languages.xml` | plain, holds no typed text (below) |
| The language you chose last and the one the keyboard opened by itself for an app: two layout ids, so that the copy below keeps your own choice | `shared_prefs/kaon_layout_chosen.xml` | plain, holds no typed text, written only after an unlock |
| A copy of the look, layout and key feel settings only, for the keyboard before the first unlock after a restart (*Work before first unlock after a restart*, on by default) | device-protected storage: `/data/user_de/<user>/<package>/shared_prefs/kaon_before_unlock.xml` | plain, holds no typed text (see [Before the first unlock after a restart](#before-the-first-unlock-after-a-restart)) |
| Recorded swipes (*Record my swipes to improve swipe typing*, off by default): each swipe's stroke, the letter keys and the word you kept, about the last 2000 (at most about 4 MB) | `no_backup/swipes/swipes-new.jsonl`, `swipes-old.jsonl`; when you tap Share, one copy under a new random name in `cache/swipe-export/`, deleted the next time the screen is opened once it is 10 minutes old, at the next share, or with the swipes | plain, never backed up, never in password, incognito, no-learning fields or fields that declare themselves as personal-detail fields (below) |
| Downloaded on your tap, public files: language packs (dictionary, Latin-letters table, emoji names of a language added after 0.1.30), translation models, the translation engine, voice typing's speech model, writing help's model and engine | `no_backup/langpacks/`, `no_backup/translate/` (the engine in `no_backup/translate/engine/`), voice's model folder, `no_backup/writing/` (the engine in `no_backup/writing/engine/`) | plain (public files, each checked against the SHA-256 in the app), never backed up; listed with Delete in Settings, Updates, *What's downloaded* |

**Recorded swipes** (*Record my swipes to improve swipe typing*, Settings, Gestures and swipe; off by default, see
[GESTURES.md](GESTURES.md#recorded-swipes)) are single swiped words with the shape of the swipe: the points of the stroke, the
letter keys, the first words the keyboard offered and the word you kept. Never the text around them, the app or the time.
Nothing is recorded while the switch is off, over the lock screen, before the first unlock after a restart, or in password,
incognito, "Never learn" or no-suggestion fields, or fields that declare themselves as email, web address, phone, postal address
or name fields. A settings file restored never turns the switch on, and neither does a device-to-device transfer: the switch
counts only where it was turned on in this install (an empty mark next to the swipes, which never travels; a switch that is on
without it is turned off). They are not sent anywhere: *Share recorded swipes* hands
one file to the app you pick in Android's share sheet, only when you tap it, and only that app can read it, for that share; the
file has a new random name each time, and Kaon deletes its copy the next time you open the screen once it is 10 minutes old
(so an app that reads it later still can), when you share again, or with the swipes (the access the app was granted is taken
back first). *Delete recorded swipes* (under the switch) and *Clear learned words* delete them. They are kept plain in the app's
private storage (Android's file-based encryption protects it while the phone is locked), not sealed like the learned words.

**How you type** (*Learn how you type*, see [LEARNING_STYLE.md](LEARNING_STYLE.md)) is, per keyboard (layout, key arrangement
and screen width), for each letter key: the average offset of your taps from the key's centre, their spread, and how many
taps that is; with *Learn where you swipe* (docs/GESTURES.md) also one average, per keyboard, of how far your swipes lie from
the keys of the words you kept, with the same three numbers. Never a letter typed, a word, a stroke, the order of the taps or
when they were made. The file keeps the name it had
before it was encrypted (`touch_model.txt`) but is sealed like the others, under the label `touch`.

*Use where you tap to correct words* ([AUTOCORRECT.md](AUTOCORRECT.md)) keeps where each letter of the word being typed was
tapped, in memory only, and forgets it when the word is finished, deleted, replaced or left (backspace forgets the removed
letters; a word put back for editing has none). It is never written to a file and never learned from.

**Your corrections** (*Learn from your corrections*, see [LEARNING_STYLE.md](LEARNING_STYLE.md)) are kept in the same
encrypted file as the learned words of their language, as `C` lines: the word as you typed it, the word you fixed it into
(both lower case, letters and apostrophes only), a weight, the day it was last used and how many times in a row you undid it.
At most 300; a pair seen only once is held in memory and never written. Never learned from a name, an email address, a phone
number, a web address, a number or a postal address, nor from any word typed in an email, phone, web address, postal address
or person-name field, a password or incognito field, or while **Never learn** is on. The chat shorthand list
(`assets/shorthand/shorthand.txt`) is part of the app and learns nothing. The word you fixed it into must be a word of a
dictionary: of the language, or of another enabled language of the same alphabet that Kaon holds next to it ("graicas"
fixed to Spanish "gracias" while writing English); a word Kaon only learned is never the fixed side, in any language, because
it may be a name typed in lower case. A word you type and then fix by hand does not count
as typed, so a mistyped name you always fix ("Priay" fixed to "Priya") is never learned; only what that typing added is taken
back (a word typed only at the start of sentences keeps its uses). A slip fixed twice that is one key away from a dictionary
word is forgotten if it was learned only from such typing; a file not read yet is checked against its own data when it is
merged in, and nothing is forgotten from a fix made while nothing may be learned. A learned name is never forgotten by a fix,
and a word you also use on purpose is kept. A backup you import is checked pair by pair by the same rules, with dictionaries
read for the check only.

**Your words and shortcuts** (Settings, Typing, *Your words and shortcuts*) are only what you wrote there yourself: words to
add to the dictionary, and shortcuts such as "omw" for "On my way!", each for one language or for all of them. Nothing is ever
added to them by typing. They are sealed like the learned words (label `own`), read once in the background when the keyboard
starts, and held in memory while it runs; only the settings write them, at once, when you save, remove or delete. A shortcut's
text is refused if it looks like a secret (a number shaped like a US social security number, a card number, an IBAN, a run of
12 or more digits or a token: the same checks as for personal details below), so a card number cannot be kept as a shortcut.
Using a shortcut learns nothing: it works in incognito fields and while **Never learn** is on, and neither the shortcut nor its
text reaches the learning or the typing stats. Shortcuts are never offered or expanded in password fields, or in email, web
address, number or no-suggestion fields (the keyboard does not compose words there), and never while the phone is locked
(the keyguard is up), as with the learned personal details, so a shortcut's text never shows over the lock screen. A shortcut
is 2 to 24 letters or digits starting with a letter, and its text at most 1000 characters: the editor's fields stop taking
characters just past those limits and say what is wrong. In a single-line field a text's line breaks go in as spaces.

If the file of your words and shortcuts can never be read again (it is damaged, its key is gone, or a newer Kaon wrote it),
the keyboard has none of them, and the settings say "Your words and shortcuts file could not be read". The file is kept as it
is and never written over: nothing can be added until **Delete all your words and shortcuts** removes it. An export then
leaves them out (they cannot be read) and keeps the rest.

**The language of each app** (Settings, Languages, *Remember the language for each app*, off by default) keeps, for each app
you switched the keyboard's language in, its package name and the layout you switched to (`com.example.chat` and
`hi_latn_qwerty`): no text, no field, no time. It is how the keyboard knows to open in that language there the next time.
Nothing is remembered or used in incognito fields (the app's or **Never learn**), in password fields, or in Kaon's own
settings. It is not encrypted because it holds nothing typed, but which apps you use is personal, so it is off by default, is
left out of device-to-device transfers like the learned data, is deleted whenever the switch goes off (by hand, by a restored
settings file or by **Reset all settings**), by **Forget the languages of the apps** under it, and by **Clear learned words**.
While the switch is off the keyboard does not even open the file. With a work profile, Android normally types into the work apps
with the same keyboard, and so the same storage, so the work apps you switch the language in are remembered in the same list (by package
name only, like any other) and are deleted the same ways.

Not learned data, and not encrypted: your settings (`kaon_prefs`), the settings app's own state (`kaon_ui_state`), small
flags such as whether the microphone was asked for, when the keyboard last showed its language pack notice (`kaon_pack_notice`:
layout ids with the app version and a time, and whether the packs' release was found not published yet), the emoji font support cache (`cache/emoji_support.bin`, which emoji the
phone can draw), the downloaded voice model, translation models and update files. The photo you chose for a keyboard theme (a resized copy,
`no_backup/theme/photo.jpg`, and its average colour in `photo.txt`, see [THEMES.md](THEMES.md)) is not encrypted either,
but it is kept where no backup or device-to-device transfer copies it, and never leaves the phone. The clipboard chip and the words-typed-lately boost are kept
in memory only, as before: nothing of them is written anywhere (the clipboard history, off by default, is the one thing that
keeps copied text, encrypted; see [Clipboard history](#clipboard-history)). So is the undo history of the editing tools (0.1.17): one
field's edits, kept while that field is being typed in and dropped when another field starts (an app that restarts its input
counts as another field; only the window rebuilt by a fold or rotation keeps it), when the field submits or the app empties
it, and when the keyboard hides. It is made only where the keyboard may learn from what is typed, never in a password field,
an incognito field (the app's flag or the keyboard's own incognito switch, which drops it at once when switched on) or a
field that asks for no suggestions, and only while Undo or Redo can be reached (the toolbar on, not the classic toolbar,
with Edit, Undo or Redo among its buttons). Anywhere else no history exists at all. The editing keys' Copy, Cut and Paste
are the field's own commands (the app's copy, cut and paste, as from its own menu; a field that refuses to copy does not
cut either): the keyboard still never reads or changes the clipboard itself.

Never learned, anywhere: text typed in password fields, in fields that ask for no personalised learning
(`IME_FLAG_NO_PERSONALIZED_LEARNING`) or no suggestions, and anything while **Never learn** is on. The word dictionary keeps
its own rule: it never stores email addresses, numbers or web addresses as words.

Never kept as a personal detail:

* In any field: a number in the shape of a US social security number, three digits, two and four joined by dashes
  (`123-45-6789`), wherever it is in the value.
* In a phone field, a phone number must have 9 to 15 digits, with a `+` only at the start and only spaces, dashes, dots,
  slashes or brackets between the digits. Refused: **8 digits or fewer**, whatever is between them (a one-time code:
  `123456`, `1234 5678`); **12 digits or more without a `+` at the start** (an ID, account or card number: `123456789012`);
  **9 to 11 digits without a `+` at the start unless they are shaped like a phone number**, which is only: 10 digits
  starting with 6, 7, 8 or 9 (a mobile number in India, `98765 43210`); 10 or 11 digits starting with one trunk prefix `0`
  (`011 2345 6789`, `098765 43210`, `020 7946 0958`); or 10 digits whose first and fourth digits are 2 to 9 (the North
  American shape, `212 555 0123`). So any 9 digits (`98765 4321`), a bank routing number (`021000021`) or an 11-digit
  account number (`12345678901`) is refused; with a `+` and the country code in front, 9 to 15 digits are kept as before.
  And anything **card-shaped**: three or four groups of four digits separated by spaces or dashes, optionally followed by a
  last group of one to four digits (`4111 1111 1111 1111`, `4111-1111-1111-111`), whether or not it passes the Luhn check.
* In an email or address field:
  * **card numbers anywhere in the value**: in every row of digits with single spaces, dashes or dots between its groups,
    every stretch of 12 to 19 digits in a row is given the Luhn check, wherever it starts and ends, so a card number with an
    expiry date or security code after it (`4111 1111 1111 1111 12 27`), or other digits before it, is still found;
  * **IBANs anywhere in the value**: two letters, two digits and 11 to 30 more letters or digits (15 to 34 in all), whole or
    in groups split by single spaces, starting a word, that pass the IBAN check (ISO 13616, remainder 1 modulo 97), such as
    `Acct DE89 3704 0044 0532 0130 00`; and a value that is IBAN-shaped as a whole, checked or not;
  * runs of 12 or more digits, and tokens (20 or more letters and digits in a row that mix both, such as keys and hashes).

## Translation (offline)

Translation ([TRANSLATE.md](TRANSLATE.md)) runs on the phone. What it translates is read from the field (through the field's
own InputConnection, only when you tap Translate or, with *As I type*, after you pause), handed over Binder to the app's own
`:translate` process, translated there and handed back; it is kept nowhere, logged nowhere and sent nowhere. Nothing of a
translation is learned: the translated text is written with the toolbar's editing path, which never reaches the prediction
engine, and the next word you type is not paired with the translation's last word. Translation is not offered in password,
incognito (the app's flag or Kaon's switch) or no-suggestions fields, nor before the first unlock.

The only network traffic is the download of a language, and only when you tap Download in Settings, Translation (after a
confirmation that names every file group, its size and its source): `GET` requests for the language's model files from
Kaon's release `translate-models-2` (a model that `translate-models-1` carries byte for byte also from there, while
`translate-models-2` is not published) and, whenever it is not on the phone (with the first language, and again after it was
deleted; a phone that kept `translate-engine-1` from 0.1.37 keeps using it and asks for the new one only with a language new in
`translate-models-2`, or on Settings, Translation, Update), for the translation engine (`libkaontranslate-<abi>.so`) from
Kaon's release `translate-engine-2` (`translate-engine-1` for a language of `translate-models-1` while it is not published), on `github.com` (redirected to
`release-assets.githubusercontent.com` or `objects.githubusercontent.com`), with the same headers as the update check and
nothing else: no text, no language list, no identifier. When the engine is to come, the same tap first asks for its first
byte only (`Range: bytes=0-0`), so that an engine not published yet is known before the models are downloaded. Each file must match the SHA-256 compiled into the app before it is
unpacked or kept, and the engine is checked again in full before every load. The models and the engine are kept in
`no_backup/translate/` (left out of backups and device-to-device transfers, not encrypted: they are public files) and
deleted from Settings, Translation.

## Writing help (offline)

Writing help ([WRITING_HELP.md](WRITING_HELP.md)) runs on the phone. What it works on is read from the field (through the
field's own InputConnection, only when you tap Proofread, Clearer, Friendlier, Formal or Shorter on its panel), handed over
Binder to the app's own `:writing` process, rewritten there by the downloaded model and handed back as a suggestion; it is
kept nowhere, logged nowhere and sent nowhere, and the engine keeps nothing of it once the request is answered. The field
changes only when you tap Replace, as one edit that Undo takes back; nothing of a suggestion is learned, and the next word you
type is not paired with its last word. Writing help is not offered in password, email, web address, name, address,
incognito (the app's flag or Kaon's switch) or no-suggestions fields, nor before the first unlock.

The only network traffic is its download, and only when you tap Download in Settings, Writing help (after a confirmation that
names both files, their size and their source): first a request for the first byte of the model only (`Range: bytes=0-0`,
so that a release not published yet is known before anything is downloaded), then `GET` requests for the engine of the
phone's ABI (`libkaonwriting-<abi>.so`) and the model (`SmolLM2-135M-Instruct-Q4_K_M.gguf`, or with *Larger model*
`granite-4.0-350m-Q4_K_M.gguf`) from Kaon's release `writing-help-2` on `github.com`, with the update check's headers and nothing else. Each file must match the SHA-256 compiled into the app
before it is kept, and the engine is checked again in full before every load. They are kept in `no_backup/writing/` (left
out of backups and device-to-device transfers, not encrypted: they are public files) and deleted from Settings, Writing help
or Settings, Updates, *What's downloaded*.

## Stickers

Stickers ([STICKERS.md](STICKERS.md)) are pictures on the phone: the optional sticker pack (in `files/stickers/pack/`) and the
pictures you made stickers of (in `files/stickers/own/`, copies at most 512 pixels wide, re-encoded without EXIF, so without
location, date or camera). Your pictures are picked with Android's photo picker, which needs no permission and shows Kaon
only what you pick. A sticker leaves the keyboard only when you tap it, and only to the app you are typing in, through
Android's rich content (`commitContent`) with a temporary read grant for that one picture; where the app does not take
pictures nothing is inserted, and Share (on your tap) hands that one picture to the app you pick in Android's share sheet.
The provider that serves the links (`StickerProvider`) is not exported, serves only those two folders, read-only, and nothing
without a grant (`tools/privacy_check.py` fails the APK otherwise: its class, authority, grants and exact paths file). No new permission. The recent stickers are kept with the recent emoji (sealed, `kaon_emoji.xml`, left out of
device transfers); *Clear recent emoji* and *Forget everything* forget them. No sticker is shown, sent or remembered in a
password or incognito field, nor before the first unlock.

The pack's download is a request for one file, `kaon-stickers-fluent-3d-1.zip`, from Kaon's release `stickers-1` on
`github.com`, on a tap in Settings, Stickers (after a confirmation), first for its first byte (`Range: bytes=0-0`, to know
whether the release is published), with the update check's headers and nothing else; kept only if its SHA-256 is the one
compiled into the app. The offline edition imports it from a file you pick.

## What Kaon downloads, and from where

Nothing is downloaded without a tap, and each download is named before it starts. Every request goes to `github.com` (which
redirects to `release-assets.githubusercontent.com` or `objects.githubusercontent.com`), HTTPS only, with the update check's
headers (`User-Agent: Kaon-Updater`, no identifier):

| On a tap in | What | From (release on github.com/namanwtf/kaon) | Checked against |
|---|---|---|---|
| Settings, Updates, *Check for updates* | the release list, then `SHA256SUMS.txt` and the APK | `api.github.com`, the latest release | the release's SHA-256 list and Kaon's signing certificate |
| Settings, Voice typing | voice typing's speech model (2 files) | `voice-models-1` | pins compiled from `tools/voice/models.sha256` |
| Settings, Translation, *Download* | a language's model files (6, or 7 or 8 for Japanese, Korean and Chinese) | `translate-models-2` (the 22 models of 0.1.31 also `translate-models-1`) | `models.tsv` in the app |
| the same tap, when the engine is not on the phone (the first language; again after a delete), or a language new in `translate-models-2` with the engine of 0.1.37; Settings, Translation, *Update* (that engine kept) | the translation engine (1 file, for the ABI Kaon's own code was installed for) | `translate-engine-2` (`translate-engine-1` for the 11 first languages while it is not published) | `engine.tsv` in the app, and again in full before loading |
| Settings, Writing help, *Download* | the writing help engine (1 file, for the ABI Kaon's own code was installed for) and its model (1 file: the small one, or the larger one) | `writing-help-2` | `writing.tsv` in the app, and the engine again in full before loading |
| Settings, Languages, *App language*, or Home's offer of the phone's language | "Kaon in <language>": the table of Kaon's own texts (1 file) | `ui-translations-2` (the 15 files of `ui-translations-1` unchanged in it) | `uipacks.tsv` in the app |
| Settings, Languages, adding a language of after 0.1.30 (or the keyboard's *Download* notice, which opens that confirmation) | its language pack (2 to 4 files) | `language-packs-1` | `langpacks.tsv` in the app |
| Settings, Stickers, *Download* | the sticker pack (1 file) | `stickers-1` | `stickers.tsv` in the app |

Nothing in a request says what you type, which languages you use or who you are; what GitHub sees is the file asked for.
The release names are the ones the catalogs compiled into the app name on their `release` line; a published release is never
changed, so a build that pins other files asks a new release (CI checks this, see [UPDATES.md](UPDATES.md)).
Settings, Updates, *What's downloaded* lists every downloaded part with its size, its source and Delete.

**The offline edition** (`kaon-offline-<version>-<abi>.apk`, [UPDATES.md](UPDATES.md#the-offline-edition)) has no `INTERNET`
permission and downloads none of this: no request leaves the phone, not even the update check, so GitHub never learns that
you use Kaon. Each part of the table is instead imported from a file you pick with Android's file picker (no permission; Kaon
reads only the files you pick), and kept only if its SHA-256 is the same pin as above. The confirmation names the files and
their release, so they can be fetched on another device. `tools/privacy_check.py --offline` checks every offline APK for
both network permissions and for any network code.

## Clipboard history

*Keep a clipboard history* (Settings, Privacy) is **off by default**; off, the keyboard is exactly that of 0.1.33: no clip is
read for it, nothing is kept, there is no Clipboard button or comma entry and no panel view. On, the keyboard keeps a short
list of what you copied, to paste again from its Clipboard panel (the toolbar's Clipboard button, or the comma's long press).
A settings file can switch it off but never on: only your own tap turns it on (a saved file does not name it when it is on).
Turning it on also leaves an empty mark, `no_backup/clipboard/on`, and the history works only with it: settings carried to a
new phone (Android 12's device-to-device transfer carries the settings but never `no_backup`) or left after the app's storage
was cleared find the switch on and no mark, and the switch goes back off. Switching off deletes the mark with the history.

**When Kaon sees the clipboard.** Only while the keyboard is on screen and you are using it:

- when its input view starts for a new field: one look, shared with the copied-text chip (`ClipboardChip.look`);
- when the input restarts for a field that changed (another box of the same web page, a sign-in form's password box) or
  became private: for the history only, so that a password copied for that box is never kept;
- when you open the Clipboard panel;
- as the keyboard is hidden: the time stamp of the clip on the clipboard (a number, no text), only if clips were taken while it
  was shown (see below).

There is no clipboard listener, no background service, no job or timer, and no new permission; nothing is read while the
keyboard is hidden, and nothing while the phone is locked (below). So a clip is kept only if it is still on the clipboard at
one of those moments: copy two things in a row in another app and only the second is seen. This is what the platform allows
and what Kaon chooses to use of it, on the versions Kaon supports (Android 8.0, API 26, and later):

- Android 8 and 9 let any app read the clipboard at any time, and to listen to it; Kaon does neither outside those moments.
- From Android 10 only the app in focus and the keyboard in use (the default input method) may read it at all; Kaon reads it
  only as above, as the keyboard in use.
- From Android 12 the system shows a "pasted from your clipboard" notice when an app reads a clip another app copied; the
  keyboard in use is exempt from that notice in Android's own code, which is why it is said here instead.
- From Android 13 an app that copies something private can mark it sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`); password
  managers set the same extra on older versions too, and Kaon honours it on every version.

**Held in memory until it is safe to keep.** What is taken while the keyboard is shown is held in memory only (and offered
in the panel). When the keyboard is hidden, the clips that a newer copy replaced are sealed into the file, provided no private
field came in the meantime; the newest clip, if it is still on the clipboard, waits in memory until the next field starts,
whether the keyboard is shown in it or not (Android tells the keyboard about every field, also one typed into with a hardware
keyboard or a password manager's own keyboard). If that field is not private, the clip is sealed then; if it is a password,
incognito or no-suggestions field, the clip is dropped and never taken again. If the newest clip is gone from the clipboard
when the keyboard hides (a password manager clearing it after a while), it is dropped. After a clip was sealed that way, the
next private field to start, shown or not, takes it out of the file again while it may still be on the clipboard (until a
newer copy is seen), without reading the clipboard. A password manager that does not mark its clips sensitive is the main
risk this answers: copy a password, tap the user name box (the clip is taken), then the password box. The end of an input
alone seals nothing: in an app, moving from the user name box to the password box ends one input and starts the next, and
the password box must be seen first.

**What is never kept.**

- A clip marked sensitive by the app that copied it (its text is not even read), and anything that is not text.
- Anything while the keyboard is in a password field, an incognito field (the app's `IME_FLAG_NO_PERSONALIZED_LEARNING` or
  Kaon's own *Never learn*) or a field that asks for no suggestions, reached by a new field or by an input restart: only the
  clip's time stamp is looked at there, that clip is never kept afterwards, what this visit took is dropped, and if that clip
  was kept before it is taken out (unless you pinned it): a clip on the clipboard when the keyboard opens in a password field
  is most likely that password.
- Text that looks like a password, a one-time code, a card or account number or a key (the chip's `looksSecret` rule), blank
  text, and text longer than 4,000 characters (Android has no way to ask a clip's size first: it is read, then dropped).
- And, stricter than the chip, the history's own filter: lines that are all codes (a list of backup codes: digit groups, 4 to
  10 digits, `xxxx-yyyy`, list numbers allowed); 12 to 24 words of letters only in any case, list numbers left out (a
  recovery phrase); up to 60 characters naming a PIN, password, passcode, code, OTP, CVV or Wi-Fi with something shaped like a
  code or a password (`PIN: 4821`, `password: hunter22`, `Your code is 482913`, `CVV 123`); a code in two groups of 3 or 4
  digits (`123 456`, `123-456`, `1234 5678`); one word with a run of 9 or more digits (an account number; a phone number
  written in one run such as `+14155550132` too). And one word (not an email address, a web address, an ISO date, a domain
  with a path, a colour such as `#FF5733` or an IPv4 address: shapes that never look like a password) that is: 3 or more words joined by `-`, `_` or `.` (a generated passphrase such as `unworldly-drone-crisp`; a dotted
  name whose last part has at most 3 letters, such as `example.co.uk` or `report.pdf`, is kept); 8 to 64 characters of three
  or more kinds of upper case, lower case, digits and others (`BlueSky!Ocean`, `MyP@ssword`); 6 to 12 characters mixing
  letters and digits (`hunter22`).
- The chip's rule also hides harmless words (two kinds of characters in ten or more, say); the history keeps those of a known
  harmless shape, unless one of the rules above refuses them: an ISO date, a domain with a path, a file name with a common
  extension, a version, a colour, a handle or hashtag, an IPv4 address, an identifier with digits. Only the date, domain with
  a path, colour and IPv4 shapes also pass the one-word rules above; the others stay under them, because passwords take those
  shapes too (`Summer_2024`, `P4ss_word9`, `#Passw0rd`), so `v1.2.3`, `x86_64`, `Report_Final_v2.pdf` or `@kaon_app99` are
  refused while `report.final.pdf` is kept. Digits alone (a PIN, a code) and anything with a card-like run of digits are never
  kept.
- Kept, and so the limits: sentences, street addresses, web and email addresses, a phone number written with spaces, a single
  dictionary-looking word even when it is a password (`Sunshine`, `Password`), and a passphrase of words with spaces
  (`correct horse battery staple`). Some harmless text is refused (an identifier such as `my_variable_name` or `x86_64`, a
  version such as `v1.2.3`, a file name such as `Report_Final_v2.pdf`, a handle such as `@kaon_app99`, a product or promo
  code such as `SAVE20`, `Hello-World`, `McDonald's`, "Zip code 94110"): better a clip missing than a password kept.
- Anything while the phone is locked, after the first unlock too (the keyguard is shown or the device is locked, the same
  rule as the personal chips): no look at the clipboard for the history, no Clipboard button or comma entry, the panel does
  not open, and paste, pin, delete and clear all from it do nothing; an open panel closes when the screen goes off, and when
  the phone is found locked without the screen going off (as the panel draws or a button in it is tapped).
- Anything before the first unlock after a restart: the history lives in credential-encrypted storage, which the keyboard
  never opens then ([below](#before-the-first-unlock-after-a-restart)); no look at the clipboard is made for it, and there is
  no Clipboard button or entry.
- Images and other kinds of clip: text only. A copied image is shared as a `content://` address that the copying app may
  revoke or delete at any moment, and keeping one would mean copying the picture into Kaon's storage; that is neither simple
  nor safe, so it is left out.

**Users and work profiles.** Each clip is tagged with the Android user or profile of the app the keyboard was in when it was
taken (from that app's user id, as held dictation does), and is shown and pasted only in apps of that same user or profile: a
clip copied in the personal profile is not offered in the work profile, nor the other way round. In an app whose user is not
known, there is no history at all.

**How it is kept.** One file, `no_backup/clipboard/history.sealed`, sealed exactly like the learned words (AES-256-GCM with
the data key that the Keystore key wraps, label `clipboard`; [How it is encrypted](#how-it-is-encrypted)): never on the disk
in plain text, and a plain file put in its place is deleted, not read. `no_backup` is never part of a backup or a
device-to-device transfer, and the key never leaves the phone. The file is opened (decrypted) only when it is needed: when the
panel opens, when clips are sealed into it, and when a private field takes a clip out of it; never just because the keyboard
is shown. All of that runs on one background thread for the whole app that ends when idle (so switching off, on and off again
is done in that order). At most 20 unpinned clips (the oldest goes first) and 10 pinned ones. An unpinned clip expires 1 hour
after it was copied (or 15 minutes, or 1 day: *Forget unpinned clips after*); expiry is applied whenever the file is opened
and again when the keyboard is hidden after it was, never on a timer, so an expired clip may stay in the sealed file until the
file is next opened, but is never shown. Pinned clips
never expire; unpinning one starts its time again. A deleted clip (or one cleared with *Clear all*, which keeps pinned clips)
does not come back while it is still on the clipboard: its time stamp, a number, is remembered in the same file until it would
have expired anyway.

**In memory.** The clips leave memory when the keyboard is hidden: the store lets them go, and the panel drops its rows (it
also does when it closes, and when the switch goes off). The clips taken in a visit that were not sealed go when the keyboard
stops.

**What is done with it.** The panel is never shown in password, incognito or no-suggestion fields (the button and the
comma entry are not there, and an open panel closes when the field becomes one). A pasted clip is written into the field as
pasted text: it is never shown to the suggestions and never learned as words. Nothing of it is logged or sent anywhere.

**Deleting it.** Switching the setting off deletes the file and its folder at once, whichever way it goes off (the switch,
Reset all settings, a restored settings file), also when the keyboard is not running; *Clear all* and Delete in the panel
remove clips one by one. Uninstalling Kaon removes it with the rest of the app's storage.

## Before the first unlock after a restart

After a restart, Android keeps the app's storage locked (credential-encrypted storage, CE) until the phone is unlocked once:
nothing in the table above can be read then, by Kaon or anyone else. Up to 0.1.25 Kaon could not run at all before that
first unlock, so Android showed another keyboard on the lock screen. Now the keyboard itself is *direct boot aware*: only
the keyboard service, no other part of the app (the settings, the setup and the update check stay locked away), and
`tools/privacy_check.py` fails the build if any other component, or the whole app, is marked so.

**What is stored where the keyboard can read it before the unlock.** Android gives every app a second, small storage that is
readable before the first unlock (device-protected storage, DE). Kaon keeps exactly one file there,
`shared_prefs/kaon_before_unlock.xml`, holding a copy of these settings and nothing else:

* the languages: `enabled_layouts`, `current_layout`;
* the keys: `number_row`, `top_row_number_hints`, `key_height_percent`, `key_label_size`, `one_handed`, `one_handed_side`,
  `big_screen_width`, `split_keyboard`, `split_repeat_middle`, `split_gap`;
* the look: `theme_mode`, `dynamic_color`, `amoled_black`, `keyboard_theme`, `key_borders`, `key_corners`, `key_gap`,
  `key_preview`;
* how the keys feel and sound: `haptics_enabled`, `vibration_strength`, `key_sound`, `sound_volume`, and how long a key is
  held for its popup, `long_press_delay_ms`;
* and the switch itself, `work_before_unlock`.

A setting you never changed is not written there (the keyboard uses its default). The language is the one you chose
last: a language the keyboard opens by itself in an app (*Remember the language for each app*) is not copied. To tell the
two apart, also after the keyboard has been restarted, the keyboard notes the language you chose last and the one it opened by
itself, two layout ids, in normal storage (`shared_prefs/kaon_layout_chosen.xml`, written only after an unlock, and not part of
the settings export). The photo theme is not: neither the photo nor even the name
`photo` goes there, so with a photo theme the keyboard has its default look until the unlock. Never copied, in any version:
learned words, corrections, how you type, personal details, your words and shortcuts, recent emoji, copied text, typing
stats, the languages of apps, any other setting. The copy is made in the keyboard's settings code (`directboot/BeforeUnlock.kt`)
from that fixed list, written only while the phone is unlocked (when a setting changes, and when the settings are read after
an unlock), and only when it differs from what is there. It is not encrypted beyond Android's own device encryption, because
it holds nothing typed. `android:allowBackup="false"` keeps it out of cloud and adb backups, and the data extraction rules
leave it out of cloud backup and of a device-to-device transfer too (`device_sharedpref`, `kaon_before_unlock.xml`): a new
phone makes its own copy from its own settings.

**What the keyboard does before the unlock.** It types letters, numbers and symbols with the layouts, theme, key height and
the other settings above. It suggests and corrects from the dictionaries inside the app only, and offers the flick words
from them too. Everything typed then is treated as incognito, whatever the settings say: nothing is learned or counted, no
learned word, personal detail, own word or shortcut is offered (none can be read), there is no clipboard chip, no autofill
chip, no recent emoji, no remembered language per app, no voice typing (the speech model is in CE storage, and the voice
add-on is not reached), no translation (its models are in CE storage too), no update check, no settings button and no toolbar (the settings cannot open before the unlock).
Swipe typing is off until the unlock, because the guard that turns its native engine off after a crash keeps its record in CE
storage. A password field, such as the lock screen's own, is never learned from, as always. All of this happens in memory:
the keyboard reads the one file above and writes nothing anywhere.

Every access of the app to its storage goes through one gate (`directboot/AppStorage.kt`). Before the unlock it refuses CE
storage: in test and debug builds it throws, so a test that opens CE storage before the unlock fails; in a release build it
logs the refusal and hands back an empty in-memory file or a folder that cannot be created, so a mistake can never crash the
keyboard on the lock screen. A test also fails if any code opens a preference file or a folder of the app without the gate.

**After the unlock.** When Android says the phone is unlocked (`ACTION_USER_UNLOCKED`), or the next time a field starts if
that was missed, the keyboard builds itself again in full in place: it reads your real settings and learned words, and from
then on it is the keyboard as you set it up. If it is on screen, it gets new keys at once and the field goes on; the word
being typed stays in the field as typed. Nothing typed before the unlock is learned afterwards.

**Turning it off.** Settings, Privacy, *Work before first unlock after a restart* (on by default). Off: the copy above is
removed and the file holds only the switch, `work_before_unlock = false` (it has to be readable before the unlock to be
obeyed). Before the first unlock Kaon's service still starts, reads only that switch, and, as soon as its plain keyboard is
shown (it may be seen for a moment), hands the field to another keyboard
you have turned on that can type (one with a keyboard subtype: never a voice-only or handwriting-only input method),
preferring one that came with the phone, which is what Android itself did with 0.1.25. It asks once for as long as its process
runs, which is usually until the unlock: if you pick Kaon again on the lock screen, it stays, unless Android has ended Kaon's
process in between (it may end an idle keyboard), in which case the new process hands over once more. A change of keyboard before the first unlock is kept by Android in
memory only, so after the unlock Kaon is your keyboard again, as with 0.1.25. One difference remains, and it cannot be
avoided: Kaon's service now has to be direct boot aware to obey the switch at all, so if Kaon is the *only* keyboard turned
on, it stays and shows its plain keyboard with every default (nothing read but the switch, nothing learned), so that a phone
locked with a password can still be unlocked. With 0.1.25, Android turned on a keyboard of its own in that case.

## How it is encrypted

Envelope encryption, so that a save costs no trip to secure hardware:

* A **master key** is made in the Android Keystore on first use (alias `kaon-learned-data`): AES-256-GCM, non-exportable,
  in StrongBox when the phone has it (`FEATURE_STRONGBOX_KEYSTORE`), otherwise in the TEE. Its key material never leaves the
  secure hardware; the app can only ask the hardware to use it.
* A random 256-bit **data key** encrypts the files, in software, with AES-256-GCM. The data key is stored only wrapped
  (encrypted) by the master key, in `vault.key`: a version byte (1), the 12-byte IV the Keystore chose, then the encrypted key
  and its 16-byte tag. It is unwrapped once per process, on a background thread started when the keyboard is created, and
  kept in memory while the keyboard runs. One shared background thread does that, and a new attempt is not started while
  one is under way or during a pause after a failure (below). The keyboard's main thread never waits for the Keystore and
  never reads a learned file: until the key is ready, the emoji panel shows the recent emoji it already read (or none) and
  writes nothing; a word learned before its language's file was read is learned in memory and merged with the file once a
  background thread has read it; personal details are read on their own background thread. A word typed before the
  layout's dictionary is loaded (at the keyboard's start, or right after a switch to another layout) waits in memory, at most
  64 words, and is learned by the same rules once that layout's dictionary is loaded while it is the layout in use (with
  several languages at once, into the language it belongs to); never in a field that learns nothing (incognito,
  a password, no suggestions). A word fixed by hand while it waits is not learned. A swiped word never waits: one
  swiped while the dictionary loads, while typed words wait, or (several languages at once) before the keyboard can tell
  which language it belongs to, is not learned at all. A word typed in that last moment waits like the others.
  The waiting words are dropped when such a field starts, when the keyboard is hidden (what can be learned by then is
  learned first), when all learned data is cleared or any learned word is removed, when the word is forgotten (and no pair
  starts from it), when its dictionary cannot be read, and when the keyboard is let go.
* Each file is `KAONSEAL` (8 bytes), a format version (1), a fresh random 12-byte IV, then the ciphertext with its 16-byte
  tag. The header and a label (`userdict:en`, `personal`, `touch`, `emoji:recents`...) are authenticated, so a file copied over another
  one, or changed by a single bit, does not open. A preference value is `kaon-sealed:` and the same blob in Base64.
* Files are written to a temporary file, synced to the disk, and renamed into place, so a crash or a power cut mid-write
  never leaves half a file (the wrapped data key included); the folder is then synced too, so the rename itself is on the
  disk, where Android allows that (where it does not, the rename is left to the file system's own journal). Encryption
  happens only on the saves Kaon already made, about 30 seconds after the last change or when the keyboard hides: no extra
  writes, timers or background work.

### Moving from 0.1.8

The plain files of 0.1.8 (`userdict_<language>.txt`, plain emoji values) are read the first time they are needed, merged
with anything already encrypted, written encrypted by the next ordinary save, and only then deleted. Every plain
`userdict_<language>.txt` is moved this way, not only the languages you type in now: when the learned words are first opened
after the update, each plain file is read once, in the background (on the thread that does the encryption, never the main
thread), and saved encrypted, so no plain copy of a language you no longer use stays behind. Nothing is lost; if the
encrypted copy cannot be written yet, or that language's encrypted file is held (below), the plain file stays until it can. A plain `touch_model.txt` written before it was
encrypted (test builds of 0.1.9) is read as it is and written back encrypted in its place at once, but only if it is exactly
that format (valid text starting with the line `KAON-TOUCH 1`); anything else is a damaged file and starts fresh.

### When something goes wrong

`vault.key` is what every learned file depends on, so it is replaced only when what it protects is certainly gone:

* **The Keystore fails** (any exception it throws, `UnrecoverableKeyException` included, which Android also throws for passing
  errors; or a key it lists but does not return): nothing on the disk is touched. That file is **held**: Kaon keeps learning
  in memory, never writes over a file it could not open, and asks the Keystore again only after a pause, 2 seconds at first
  and doubling while it keeps failing, up to 5 minutes. A background read that meets the first pause waits it out, once,
  instead of failing; the main thread never waits, and nothing waits after a second failure. Email addresses, phone numbers and addresses are read again when the
  keyboard opens in a field where they can be offered, or the settings ask, after a pause of 30 seconds at first, doubling
  up to 10 minutes; once the read works, what was learned meanwhile is merged with the file and saved, and what you removed
  meanwhile stays removed. When the keyboard is closed for good the held copy in memory is let go, and the next start reads
  the file afresh. A held language of learned words is read again, in the background, as soon as the key is ready: when the
  next field starts, or when the settings ask; what was learned meanwhile is merged with the file and saved, and what you
  removed meanwhile is removed from the file's copy too (a word you removed and then typed again meanwhile stays, as
  learned again). If the file itself keeps failing to be read while the key is ready, it is read again only after a pause
  of 30 seconds at first, doubling up to 10 minutes, not at every field. Until then the settings say it cannot be read, and
  export and import stop. How you type is simpler: a held `touch_model.txt` is never written over while Kaon runs, the keys
  learn in memory meanwhile, from the standard edges, and the file is read again when Kaon next starts. The same holds when
  the storage itself fails to read the file for a moment (an input or output error): only a file that is missing, or that
  was read and is damaged, starts fresh. Resetting how you type, or clearing everything learned, deletes the file; it may be
  written again after that.
* **The Keystore says it has no key** (it was reset, or the files were copied to another phone): a new data key is made at
  once, the old wrapped one is kept, and every older file starts fresh, empty, replaced at its next save. A kept key is never
  written over: the first is `vault.key.old`, later ones `vault.key.old.1` and `vault.key.old.2`; only when all three are
  there does a newer one take the place of `vault.key.old.2`.
* **The key is there but does not open `vault.key`** (the file is damaged, or the Keystore's answer does not open it): nothing
  is replaced in that run; the run is noted in `vault.key.lost`. Only if a later run finds the same, a new data key is made
  (the old one again kept). A data key that opens again removes the note. Kaon tells this case from a missing key by what
  the Keystore did with the key in hand, never by asking it again whether the key exists, which some phones answer with a
  wrong "no" instead of an error.
* **`vault.key` is missing** while encrypted files are there: a key written just before a crash (`vault.key.tmp`) or a kept
  one is put back, the newest first, but only one that opens at least one of those files (a kept older key could
  otherwise make the newer files unreadable). Otherwise nothing is replaced in that run (noted in `vault.key.lost`), and a
  new data key is made only if a later run finds the same, the kept keys still kept. With no encrypted file at all, the
  newest kept key that the Keystore still opens is put back, or else a new data key is made at once.
* **A file is damaged** (it does not open, or it is neither encrypted nor exactly the plain format of 0.1.8): that file
  starts fresh and is replaced at the next save. A cut-off or zeroed file is never taken for plain data.

Kaon never crashes on any of these and never retries in a loop.

### Why the key does not require the phone to be unlocked

The master key is **not** bound to the lock screen (`setUnlockedDeviceRequired`) or to user authentication. The keyboard saves
when it is hidden, which is very often the moment the screen locks; a key that stops working at lock would lose those saves,
or force the data to wait in plain text. The cost is stated below.

## What this protects against

* **Files copied off the phone**: a forensic image, a copy taken through a broken or unlocked bootloader, a chip read, or a
  backup made by any route that copies the app's files. Without the phone's secure hardware the files are random bytes.
* **adb backup, cloud backup and device-to-device transfer**: excluded anyway (`allowBackup="false"`, and data extraction
  rules that leave out `files/learned/`, how you type included, and `kaon_emoji.xml` from both cloud backup and device
  transfer), and encrypted even
  if a vendor tool copied them.
* **Root file browsing that copies files elsewhere**: the copy cannot be opened on another device or after the Keystore
  is reset.
* **Before the first unlock after a restart**, Android's own file-based encryption keeps the app's storage locked as well.
  The keyboard then reads only the copy of its look and layout settings described in
  [Before the first unlock after a restart](#before-the-first-unlock-after-a-restart).

## What this does not protect against

* **A running phone that is unlocked, or that has been unlocked since it started.** The keyboard needs its words while you
  type, so the data is readable by the app then, and anyone who can act as the app can read it.
* **Malware with root, or a rooted phone you hand to someone**: root can run code as Kaon's own app and ask the Keystore to use
  the key, or read the data key from memory. Encryption at rest is not a defence against code running on the phone.
* **What you export yourself.** Settings, Privacy, **Export learned words** writes a plain text file, so you can read it and
  move it to another phone. The screen says so. It holds your corrections too (the `C` lines). Email addresses, phone numbers
  and addresses, and how you type, are never exported.
* **Typing stats** stay plain: they are a few whole-number totals, and they are read when the keyboard starts, on the main
  thread; encrypting them would put a Keystore call on the keyboard's start for numbers that say nothing about what you type.

## Moving to a new phone

What Kaon learned does not move to a new phone: not by cloud backup, and not by a device-to-device transfer when you set up
the new phone from the old one. Its key lives in the old phone's Keystore, so a copy could not be opened anyway. To move your
learned words, use **Export learned words** on the old phone and **Import** on the new one. The export includes your words and
shortcuts (at the end of the file, where Kaon 0.1.13 and earlier ignore them, so an older Kaon still imports the rest). Kaon
0.1.13 and earlier refuse a backup file larger than 4 MB as a whole, so a backup whose learned words are close to that size
and that carries many long shortcuts may import only on this version and later. Email addresses, phone numbers and
addresses are deliberately not exported: they are learned again on the new phone as you type them. How you type is not
exported either: it belongs to one phone's screens and is learned again on the new one. If some learned words
cannot be read at the moment of an export or import (the Keystore failed), it stops and says so, and nothing is written or
merged: a backup that silently lacks a language, or words merged into one that could never be saved, would look fine and
not be.

Your **settings** can be moved with Settings, Privacy, **Save settings to a file** and **Restore settings from a file**, in a
file you pick (no permission is needed). It holds the keyboard's settings only: nothing you typed, nothing learned, not the
recent emoji, not the language of each app, not the theme photo. A restore checks the file first, changes nothing if it is
not a Kaon settings file, and asks before it changes anything. A file that leaves out **Never learn**, a **Learn** switch or
**Show recently copied text** never turns them back on; see [SETTINGS.md](SETTINGS.md).

## Kaon as Android's spell checker

If you choose Kaon as Android's spell checker (Settings, System, Languages and input, Spell checker), other apps send it the
text of their fields to check. That text is looked at word by word, in memory, and dropped with the answer: it is never
learned from, never written anywhere, never logged and never sent; nothing is added to the table above.

Any app may ask a spell checker about any word, without a permission, so the spell checker gives away nothing you taught
Kaon. Its suggestions come only from the dictionaries shipped with Kaon: never your learned words, never your own words,
never your taught corrections or typing habits, whatever the settings. By default your learned words and own words are
underlined like any other word the dictionary does not have, and the spell checker does not touch them at all.
**Spell checker: accept my learned words** (Settings, Privacy, off by default) stops underlining them; with it on, an app
using the spell checker could tell whether a word is one you've taught Kaon, and your learned words are still never offered
as suggestions. Even then the spell checker reads nothing from disk for it: it looks only at the learned words Kaon's keyboard
already has in memory, and at your own words.

In password and incognito fields (and with Kaon's incognito switch on, also when you turn it on in the middle of a field) the
spell checker answers nothing at all, but only while Kaon is your active keyboard: Android does not tell a spell checker what
kind of field a text is in, so Kaon's keyboard tells it. That note is one value for the whole app, follows the field the
keyboard was last in, and starts open again when Kaon restarts, until the keyboard is next in a field. The spell checker does
not run before the first unlock after a restart (it is not direct boot aware). Details: [SPELLCHECK.md](SPELLCHECK.md).

## Seeing and deleting it

Settings, Privacy, **See what Kaon has learned** lists the words (names and places apart from other words, your own
corrections as **Your corrections**, "teh → the", and the corrections you undid apart again) and the email addresses, phone numbers and addresses, which are hidden (`n***@gmail.com`,
`+91 ••••• •3210`) until you tap one. While one is shown in full the screen is secure (`FLAG_SECURE`): it stays out of the
recent apps screenshot. Asking to remove one keeps only a fingerprint of it in the screen's saved state (the first 16 bytes
of a SHA-256 hash of the kind and the value with a random salt that is new in every process), never the value or its masked
form, so the question comes back about the same detail even if the list changed meanwhile. Each has a Remove button; **Clear learned words** at the bottom forgets all of it, how you type included. A row **How you type** opens Settings,
Typing, where *Learn how you type* and *Learn names and places* are switched off, and where **Reset how you type** forgets
where your taps land, for every screen size, and nothing else (the file is deleted in the background, never on the main
thread). A word or detail removed here is written to the encrypted file at once, in the background, not 30 seconds later, so
it is gone from the storage even if Kaon is stopped right after. The search box's text is not saved: it is cleared when the
screen is made again (on a fold or an unfold, or after Android ends the app in the background). If something
cannot be read right now the list says so ("cannot be listed right now") instead of showing nothing.

Two things kept with the learned words are not listed, so they cannot be removed one by one: how often a name came after a
word (the `N` lines of a language's file, such as "after `hi`, a name came next this often": the word and two counts, never
a name), and which dictionary words you chose (picked from the suggestion bar, swiped, or kept by undoing a correction: the
word and a flag). For a learned word that is listed, removing it removes its `N` line too. **Clear learned words** removes
them all.

On the keyboard, holding a learned email address, phone number or address on the suggestion bar forgets it, as holding a
learned word does. Holding the word one of your corrections writes ("the") forgets every correction into it. Turning off
*Learn from your corrections* (Settings, Typing) learns no more of them and makes none; it does not delete them: remove them
in the list, one by one or with **Remove all corrections** (which asks first, keeps your learned words, is hidden while a
search shows only some corrections, and also drops the fixes seen only once from memory), or with **Clear learned words**.
Turning on **Never learn** also drops the fixes seen only once from memory.

Settings, Typing, **Your words and shortcuts** lists the words and shortcuts you added: tap one to edit it, Remove to delete
it, or **Delete all your words and shortcuts** (it asks first). **Clear learned words** does not delete them: they are not
learned, you wrote them, so they stay until you remove them there (or uninstall Kaon).

Settings, Privacy, **Learn email addresses, phone numbers and addresses** (on by default) turns that learning off: nothing more
is learned or offered, and values seen only once are dropped. It does not delete what was learned; **Delete email addresses,
phone numbers and addresses**, right below it, does, and keeps your words. Uninstalling Kaon removes everything, the Keystore
key included.

## Personal details: when they are learned and offered

* Learned **only in fields made for them**, read from the field's input type: email addresses in email address fields,
  phone numbers in phone number fields (`TYPE_CLASS_PHONE`), postal addresses in postal address fields. Android does not give
  a keyboard the field's autofill hints when the field opens, so a field that does not say what it is counts as an ordinary text field, and
  nothing is learned there: an email address typed in a message or a note is not learned.
* The field's whole value is taken when you leave the field or press its action (Next, Send, Done...), and only if **you
  typed most of it on the keys** in that visit: more than half of its characters, spaces aside (letters swiped or flicked
  count as typed; characters you typed and then deleted stop counting, as the count is never more than the field holds).
  Each time Kaon reads the field (after each of its own edits, when the field reports a change Kaon did not make, and when
  you press the action), it compares the letters and digits there with those of the time before: any that appeared beyond
  what Kaon itself put in came from elsewhere (pasted from the menu, filled in by an autofill service or picked from its
  dropdown, or put in by the app), even when the app kept the length and left the cursor where it was. Then, or when Kaon's
  clipboard chip pasted, **nothing is learned from that visit**, however much of it you typed. A cursor move, a deletion,
  or spaces and separators the app adds as you type are not that, and neither is, in a phone field, a country code the app
  puts in front of the number you are typing: `+` and 1 to 3 digits (with or without a space or dash), when the number did
  not start with `+` and every digit typed is still there behind it; those digits count in the value's length, not as
  typed. A change that capitalises, completes or replaces letters (an app that turns "st" into "St." or adds a domain) is
  text from elsewhere. Leaving a field without its action takes the value as Kaon last read it, so a change made after that
  read is not learned. A learned value you pick from the bar counts as a use.
* Each value counts at most once per visit of a field, however often it is committed there, and is kept only when it has
  been seen twice; a value seen once is held in memory only, never written. Only the value the field holds when you leave it
  or press its action counts: what you typed on the way and then fixed (`naman@gmial.com` corrected to `naman@gmail.com`
  before leaving) is never counted.
* **A likely typo of a learned value** is kept only after it was seen **three** times: a new value whose key (an email
  address in lower case, a phone number by its digits and its `+`, an address in lower case with its spacing made even) is one
  or two character edits (a letter added, removed or changed, or two letters swapped) from the key of a value of the same
  kind learned before it, such as `naman@gmial.com` next to `naman@gmail.com` or a phone number one digit off. Its extra
  sighting is not counted as a use. Of two such near values, the one used less is never offered above the one used more (at
  equal uses, the one learned first stays above; it comes right after it when both fit what is typed), and neither changes,
  merges with or replaces the other: both stay apart, each removable on its own. So a typo learned first, as 0.1.10 could keep
  one, gives way to the real address as soon as that is used more (`PersonalDetails`, `PersonalDetailsTest`). This rule does
  not depend on any setting: it is the one deliberate change from 0.1.10 with *Leave chat shorthand as you type it* and
  *Learn from your corrections* both off. Hiding the keyboard and showing it again in the
  same field is the same visit: what was there when it hid is compared with what is there when it shows, so text pasted or
  filled in while it was hidden is text from elsewhere and nothing more is learned from that visit. Switching the language
  with the field open is not a new visit either and counts no use.
* **Search fields** (whose action is Search or Go) neither learn nor offer, and web address fields are not personal-detail
  fields at all.
* **While the phone is locked** (`KeyguardManager.isKeyguardLocked` or `isDeviceLocked`), nothing is learned or offered.
  This is asked when a field starts, when a value would be learned, and again at most once a second while the bar is
  refreshed, so the chips go away if the phone locks with the field open.
* In an ordinary text field, a learned email address is offered only after you type an `@` with something before it
  (`naman@`), as the one chip on the bar; never from the first letters of a word.
* Offered as the bar's usual chips (one or two, so a long address fits): an empty email field shows the learned addresses,
  and while you type, those that start with what you typed. Phone numbers only in phone fields (matched by their digits, with
  or without the country code), addresses only in address fields.
* Ranked by use and recency: each use adds one, and the weight halves after 120 days without use, like the learned words; at
  most 20 of each kind.

## Autofill on the bar (Android 11 and later)

With *Autofill on the bar* on (Settings, Typing; on by default), the logins, addresses and one-time codes your autofill
service (Google, Bitwarden, a browser's...) offers for a field show as chips on Kaon's suggestion bar instead of in a list
under the field. Each chip is drawn by Android for the autofill service, inside a surface Kaon places but cannot look into:
Kaon never receives what a chip holds, never reads it, never stores it and never learns from it, and the text is put into the
field by the autofill service, not typed by Kaon. All Kaon tells Android is the size and colours the chips should have and
the language of the keyboard. Kaon keeps nothing about the chips: they are dropped when you leave the field, close the
keyboard or turn the setting off. Off, Kaon makes no request and Android shows the service's own list under the field, as
before, a moment later: it cannot be exactly as in Kaon 0.1.24, because Android now asks Kaon first (see the last
paragraph). The setting was never shown before this version, so it starts on; a
value stored by an earlier build is kept.

**Where they show.** When a field opens, Android tells a keyboard its input type and action, not its autofill hints (those go
to the autofill service; the chips of an answer may carry hints the service chose, which Kaon does not use), so Kaon goes by
the input type, the action and whether the service answers at all (`ime/autofill/ChipField.kt`):

* **At once**, as soon as the service offers them: password fields (one autofill session covers the whole login form, so
  its password field gets chips like its username; the chips are the service's own drawing either way), email, phone,
  postal address, person name and web address fields, number and date fields (a one-time code, a card), and any other
  single-line text field the service answers for (a login's username, an address line: the service answering is what says
  the field is one of its own).
* **Only once you type**, in prose (a multi-line field, or one the app marks as a message or a subject) and in search boxes
  (action Search, or a list filter), when not one of the kinds above. On Android 11 these fields get no chips at all: Kaon
  answers no and the service shows its own list, as before. From Android 12: when the field opens, the service's answer for the empty field is dropped and its chips are never even
  made. Once you have typed in the field during this visit and it holds text before the cursor, Android's next answer, which
  it has filtered by the field's text, is shown; when the service has nothing for what you typed, Android sends an empty
  answer and the chips go. Emptying the field makes them wait again; moving the cursor to the start and back without typing
  brings back the chips that were shown. Kaon asks the field nothing for this: it uses the word being typed, where it
  expects the cursor after its own edits, or the field's last report of its cursor (kept across a rotation or a fold); where
  none is known, the chips wait. Android matches the service's entries against the whole text of the field, so in practice
  chips come while you type at its start. Another field takes the chips away and starts afresh, also a web page's other
  text box in the same view when its hint or name differs (two boxes alike in both cannot be told apart).

The chips step aside only while the bar holds something for the word being typed that they would hide: your shortcut, or,
in prose (a multi-line field, a message or a subject), its auto-correction: they never come up over a correction there. In
prose they stay aside while that word grows (or the bar is asked again for it) and come back when it is done or a backspace leaves nothing they would hide. In any other single-line
field (a login's username, a search box, an address line) they step aside only while the word is your shortcut, and a
correction never hides them; in a name or email field, or with suggestions off, they stay while you type. Chips that
arrive while something covers their place (an open toolbar, the voice status, the emoji search) are kept and shown when
it closes. With TalkBack on, the service's own list stays: from Android 14
because Kaon does not declare `supportsInlineSuggestionsWithTouchExploration`, and on Android 11 to 13 because Kaon answers no
when touch exploration is on. The chips' colours are those of the theme when the field was opened (for the first field
after the keyboard starts, read from the theme settings); a theme changed while a field is open applies to its chips from
the next field.

**What declaring chips costs when they are not used.** To get chips at all, Kaon tells Android it can show them
(`supportsInlineSuggestions`). Android then asks Kaon first for every field an autofill service wants to fill, even with the
setting off, and the service's own list waits for Kaon's answer. Kaon answers at once, before anything else it does for that
field (no when the setting is off, for a field without a text editor, on Android 11 for prose and search boxes, and for
TalkBack below Android 14), so the list usually comes a few milliseconds later than with 0.1.24; if Kaon's main thread is
busy at that moment (for example drawing the keyboard for the first time after it was started), the list waits until that
work is done: no time limit for Kaon's answer was found in Android's own code, so Android's own list waits for Kaon's answer
for as long as the main thread is busy. Android asks only once the keyboard has started input for the very view being filled. The declaration is one
value in the build (`kaon_inline_autofill` in `res/values/bools.xml`): a build with it false never declares chips, does
not show the setting and never runs the chip code.
