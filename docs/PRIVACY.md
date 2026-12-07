# What Kaon keeps, and how it is protected

Kaon learns from what you type so that its suggestions fit you. Everything it learns stays on the phone: no learning code
reaches the network (the boundary is checked in CI, see [TESTING.md](TESTING.md)), and `android:allowBackup="false"` keeps
it out of Android's cloud and adb backups. After 0.1.8, what it learns is also **encrypted on the phone's storage**. This page
says what is kept, how it is encrypted, and what that does and does not protect against.

## What is kept

| What | Where (under the app's private storage) | How |
|---|---|---|
| Learned words, word pairs, words typed lately, corrections you undid (per language) | `files/learned/userdict_<language>.sealed` | encrypted |
| Learned email addresses, phone numbers and postal addresses | `files/learned/personal.sealed` | encrypted |
| Recent emoji and the skin tone chosen per emoji | `shared_prefs/kaon_emoji.xml`, values `recents` and `tones` | encrypted (each value) |
| The wrapped data key (see below) | `files/learned/vault.key` | wrapped by the Keystore key |
| Typing stats: whole-number totals (words typed, letters, emoji picked...) | `shared_prefs/kaon_stats.xml` | plain, on purpose (below) |

Not learned data, and not encrypted: your settings (`kaon_prefs`), the settings app's own state (`kaon_ui_state`), small
flags such as whether the microphone was asked for, the emoji font support cache (`cache/emoji_support.bin`, which emoji the
phone can draw), the downloaded voice model and update files. The clipboard chip and the words-typed-lately boost are kept
in memory only, as before: nothing of them is written anywhere.

Never learned, anywhere: text typed in password fields, in fields that ask for no personalised learning
(`IME_FLAG_NO_PERSONALIZED_LEARNING`) or no suggestions, and anything while **Never learn** is on. Never kept as a personal
detail: card numbers (12 to 19 digits that pass the Luhn check), IBAN-shaped account numbers, runs of 12 or more digits,
one-time codes (bare numbers of 8 digits or fewer), and long mixed letter-and-digit tokens such as keys and hashes. The word
dictionary keeps its own rule: it never stores email addresses, numbers or web addresses as words.

## How it is encrypted

Envelope encryption, so that a save costs no trip to secure hardware:

* A **master key** is made in the Android Keystore on first use (alias `kaon-learned-data`): AES-256-GCM, non-exportable,
  in StrongBox when the phone has it (`FEATURE_STRONGBOX_KEYSTORE`), otherwise in the TEE. Its key material never leaves the
  secure hardware; the app can only ask the hardware to use it.
* A random 256-bit **data key** encrypts the files, in software, with AES-256-GCM. The data key is stored only wrapped
  (encrypted) by the master key, in `vault.key`. It is unwrapped once per process, the first time learned data is read
  (normally on the background thread that loads the dictionary), and kept in memory while the keyboard runs.
* Each file is `KAONSEAL` (8 bytes), a format version (1), a fresh random 12-byte IV, then the ciphertext with its 16-byte
  tag. The header and a label (`userdict:en`, `personal`, `emoji:recents`...) are authenticated, so a file copied over another
  one, or changed by a single bit, does not open. A preference value is `kaon-sealed:` and the same blob in Base64.
* Files are written to a temporary file and renamed into place, so a crash mid-write never leaves half a file. Encryption
  happens only on the saves Kaon already made, about 30 seconds after the last change or when the keyboard hides: no extra
  writes, timers or background work.

### Moving from 0.1.8

The plain files of 0.1.8 (`userdict_<language>.txt`, plain emoji values) are read the first time they are needed, merged
with anything already encrypted, written encrypted by the next ordinary save, and only then deleted. Nothing is lost; if the
encrypted copy cannot be written yet, the plain file stays until it can.

### When something goes wrong

* **The key is gone** (the Keystore was reset, or the files were copied to another phone) **or a file is damaged**: that
  file starts fresh, empty, and is replaced at the next save. Kaon never crashes and never retries in a loop; a new data key is
  made once.
* **The Keystore cannot be used right now** (a transient error): nothing on the disk is touched. Kaon keeps learning in
  memory for that run and tries the file again the next time it starts; it never writes over a file it could not open.

### Why the key does not require the phone to be unlocked

The master key is **not** bound to the lock screen (`setUnlockedDeviceRequired`) or to user authentication. The keyboard saves
when it is hidden, which is very often the moment the screen locks; a key that stops working at lock would lose those saves,
or force the data to wait in plain text. The cost is stated below.

## What this protects against

* **Files copied off the phone**: a forensic image, a copy taken through a broken or unlocked bootloader, a chip read, or a
  backup made by any route that copies the app's files. Without the phone's secure hardware the files are random bytes.
* **adb backup and cloud backup**: excluded anyway (`allowBackup="false"`), and encrypted even if a vendor tool copied them.
* **Root file browsing that copies files elsewhere**: the copy cannot be opened on another device or after the Keystore
  is reset.
* **Before the first unlock after a restart**, Android's own file-based encryption keeps the app's storage locked as well.

## What this does not protect against

* **A running phone that is unlocked, or that has been unlocked since it started.** The keyboard needs its words while you
  type, so the data is readable by the app then, and anyone who can act as the app can read it.
* **Malware with root, or a rooted phone you hand to someone**: root can run code as Kaon's own app and ask the Keystore to use
  the key, or read the data key from memory. Encryption at rest is not a defence against code running on the phone.
* **What you export yourself.** Settings, Privacy, **Export learned words** writes a plain text file, so you can read it and
  move it to another phone. The screen says so. Email addresses, phone numbers and addresses are never exported.
* **Typing stats** stay plain: they are a few whole-number totals, and they are read when the keyboard starts, on the main
  thread; encrypting them would put a Keystore call on the keyboard's start for numbers that say nothing about what you type.

## Seeing and deleting it

Settings, Privacy, **See what Kaon has learned** lists the words (names and places apart from other words, corrections you
undid apart again) and the email addresses, phone numbers and addresses, which are hidden (`n***@gmail.com`,
`+91 ••••• •3210`) until you tap one. Each has a Remove button; **Clear learned words** at the bottom forgets all of it.

Settings, Privacy, **Learn email addresses, phone numbers and addresses** (on by default) turns that learning off: nothing more
is learned or offered, and values seen only once are dropped. It does not delete what was learned; **Delete email addresses,
phone numbers and addresses**, right below it, does, and keeps your words. Uninstalling Kaon removes everything, the Keystore
key included.

## Personal details: when they are learned and offered

* Learned from fields made for them, read from the field's input type: email address fields, phone number fields
  (`TYPE_CLASS_PHONE`) and postal address fields. Android does not give a keyboard the field's autofill hints, so a field that
  does not say what it is counts as an ordinary text field.
* The field's whole value is taken when you leave the field or press its action (Next, Send, Done...), and only if you typed
  in it during that visit: a value an autofill service filled in alone is not learned. It is counted once per visit, and
  kept only when the same value has been seen twice; a value seen once is held in memory only, never written.
* In an ordinary text field (a message, a note), an email address you type is learned the same way when a space or Enter
  ends it. A learned email address is offered there only after you type an `@` with something before it (`naman@`), as the
  one chip on the bar; never from the first letters of a word.
* Offered as the bar's usual chips (one or two, so a long address fits): an empty email field shows the learned addresses,
  and while you type, those that start with what you typed. Phone numbers only in phone fields (matched by their digits, with
  or without the country code), addresses only in address fields.
* Ranked by use and recency: each use adds one, and the weight halves after 120 days without use, like the learned words; at
  most 20 of each kind.
