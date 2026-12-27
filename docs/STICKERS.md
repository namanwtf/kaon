# Stickers

Stickers from the emoji panel, sent into apps that take pictures (most messengers), all on the phone. The pictures are an
optional download (the sticker pack), the user's own pictures, or both; nothing about them leaves the phone except the sticker
you tap, to the app you are typing in, as Android's standard rich content.

With nothing on the phone (no pack, no own sticker) the keyboard is exactly 0.1.37: no Stickers tab, no empty tab, nothing
read, nothing started. The same with the setting *Stickers tab* off (Settings, Typing, Stickers). `EmojiStickersTest` holds
both.

## What you see

* **The Stickers tab**, the last tab of the emoji panel (after the kaomoji, if shown), drawn as the pack's first sticker (or
  your newest). It holds, top to bottom: *Recent stickers* (the last ones you sent, newest first), *Your stickers*, then the
  pack's stickers under the emoji panel's own category titles (Smileys, Animals, Food...), in the emoji panel's order. A
  sticker takes two emoji columns and a taller row; it is pressed like an emoji. A long press on a recent sticker removes it
  from the recents, as for the recent emoji.
* **Search**: the panel's search button on the Stickers tab searches stickers ("Search stickers"), typed with the keyboard
  as the emoji search is. It uses the emoji search itself (names and keywords, in English and in the keyboard's language when
  *Emoji names in your language* is on) and shows the stickers of the emoji it finds, as pictures in the strip. Before
  anything is typed it offers the recent stickers and your own. On any other tab the search is the emoji search of 0.1.37.
* **Where an app does not take pictures** (its field does not list `image/webp`, `image/*` or `*/*` in
  `EditorInfo.contentMimeTypes`): nothing is inserted, nothing is typed instead, and a calm band at the foot of the panel says
  "This app does not take stickers. Nothing was sent." with a **Share** button. Share opens Android's share sheet with that
  one sticker (no permission is needed for it; the app you pick gets a read grant for that picture only). Tapping the band
  elsewhere, an emoji or another tab dismisses it. When an app accepts the type but refuses the picture, the band says it could
  not be sent, and again nothing was inserted.
* **Never shown** in password fields, incognito fields (the app's flag or Kaon's own incognito switch), or before the first
  unlock after a restart (the stickers are in credential-encrypted storage). Nothing is remembered in an incognito field: the
  sticker is sent, but not added to the recents.

Settings, Typing, under the emoji rows: **Stickers** opens Settings, Stickers:

* the **Stickers tab** switch (on by default; it changes nothing until there are stickers);
* **Sticker pack**: its number of stickers and size, *Download* (after a confirmation that names the source, the licence
  and the size), *Delete* once it is on the phone. Until its release is published it says calmly that it is not available yet
  and tries nothing by itself;
* **Your stickers**: *Add pictures* opens Android's photo picker (several at a time), each picked picture becomes a sticker;
  your stickers are shown as small pictures, and a tap on one offers to remove it.

## The sticker pack

Microsoft's [Fluent Emoji](https://github.com/microsoft/fluentui-emoji) in their 3D style, under the MIT License (GPL-3.0
compatible; the notice travels in the archive, in the release, and is shown in Settings, About, Licences once the pack is on
the phone). Chosen over the other openly licensed sets because they look like stickers rather than like a second emoji font,
are drawn consistently, and come at 256 x 256 with transparency, which is the size a sticker cell needs.

* **596 stickers**, picked from Kaon's own emoji list (`tools/stickers/fluent_3d.tsv`: the emoji, the path at the pinned
  commit `1ffb34c752ecf5d402f04cfb4b392c77f57c54bc`, the source's SHA-256): faces, hearts, hands and gestures (the default
  skin tone), animals and plants, food, celebrations, weather and a few objects and symbols. No flags, no religious or
  political symbols. Two emoji whose Fluent pictures are the same file keep one sticker.
* Each 256 x 256 PNG becomes a lossy WebP (quality 80, alpha kept, libwebp 1.6.0 through Pillow 13.0.0): about 5 KB a sticker.
* One archive, `kaon-stickers-fluent-3d-1.zip`, **2,965,374 bytes** (2.8 MiB), uncompressed entries in a fixed order with fixed
  dates, so it builds again byte for byte (`tools/stickers/build_stickers.py --check`). It holds `stickers.txt` (the index:
  `kaon-stickers 1`, then `<file><TAB><emoji>`), `NOTICE.txt` and the pictures. The built archive is committed in
  `tools/stickers/`, so publishing needs neither the network nor Pillow.
* Pinned by `app/src/main/assets/stickers.tsv` (release `stickers-1`, name, SHA-256, bytes, count) and recorded once in
  `tools/downloads/manifests/stickers-1.tsv` (`tools/downloads/downloads.py`, kind `stickers`). Published by the owner with
  the **Publish downloads** workflow (kind `stickers`, `tools/stickers/publish_stickers.sh`); see [UPDATES.md](UPDATES.md).

The download is the updater's `ModelDownloader`, as for writing help: HTTPS to GitHub only, first a request for the first byte
(so a release that is not published yet is known before anything is downloaded), then the archive, checked against its
SHA-256 before it is kept, an interrupted download continued on the next tap. Then it is unpacked (`StickerPack`) into a new
folder that replaces the old one only when complete: only the index, the notice and plain picture names are taken (no
folder, no path), each at most 1 MiB and 64 MiB in all, every listed picture must be there; then the archive is deleted.

**The offline edition** imports the archive from a file you pick (Android's file picker, no permission), checked against the
same pin; the confirmation names the file and its release.

## Your own stickers

*Add pictures* uses Android's photo picker (`PickMultipleVisualMedia`, images only): no storage permission, Kaon sees only the
pictures you pick. Each is decoded at a reduced size, turned upright (its EXIF orientation), scaled to at most 512 pixels on
its longer side, and saved as a new WebP (quality 85) in Kaon's private storage: the copy keeps no EXIF, so no location, date
or camera. The original stays where it is. At most 200 own stickers; one that cannot be read is said, not kept. Removing one
deletes its copy.

## How a sticker is sent

`StickerSender`: only into a field whose `EditorInfoCompat.getContentMimeTypes` covers `image/webp`
(`StickerMime.accepts`: the exact type, `image/*` or `*/*`, case aside). The word being typed is finished as it is (never
corrected), as before an emoji; then `InputConnectionCompat.commitContent` with a `content://<app>.stickers/pack/<file>` (or
`/own/<file>`) link, the description `image/webp`, and `INPUT_CONTENT_GRANT_READ_URI_PERMISSION`: Android gives the app being
typed in a temporary read grant for that one picture, which ends when the app lets it go (or at the latest when it ends). No
text, no file path and no name is sent with it.

The link is served by `StickerProvider`, a `FileProvider` (androidx, already in the APK) that is not exported and serves
exactly two folders, read-only: `files/stickers/pack/` and `files/stickers/own/` (`res/xml/sticker_paths.xml`). Any other file
of the app has no link (`StickerProviderTest`). No app can open a link without a grant. It is listed in Settings, Privacy, *What
Kaon does in the background*.

## Privacy

* No new permission. The photo picker and the share sheet need none; the provider asks for none and serves only stickers.
* Nothing typed is sent. The pack's download is a request for a file of Kaon's GitHub release, on a tap; the offline edition
  makes none.
* The recent stickers (their ids, at most as many as the recent emoji) are kept with the recent emoji, sealed the same way, in
  the same small file (`kaon_emoji`); *Clear recent emoji* and *Forget everything* forget them too. Not in the settings file.
* The pack, your stickers and the recents stay on the phone: Kaon allows no cloud backup. A device-to-device transfer to a new
  phone (Android 12 and later) carries the pack and your own stickers like Kaon's other files, but not the recents (they are in
  `kaon_emoji.xml`, which the transfer rules leave out; see [PRIVACY.md](PRIVACY.md)).

## Battery and memory

Nothing runs while the panel is closed: no thread, no file read, no timer.

* When the panel opens with *Stickers tab* on (in a field where stickers may be shown), the sticker folders are listed once on
  the emoji worker thread (two directory reads and the 9 KB index; a few milliseconds), and the tab appears if there are
  stickers. The list is kept with the emoji data and freed with it.
* The pictures are decoded on that worker, one at a time, only those the panel or the strip draws, at the smallest
  power-of-two sample still as big as the cell (128 x 128 for the 256-pixel pack on a phone of 3x density: 64 KB each), the
  latest 24 asks only (a quick scroll decodes where it stops, not everything it passed), and kept in memory only while the
  panel is open, at most 6 MiB (about 96 pictures); everything is dropped when the panel closes, the keyboard hides or Android
  asks for memory.
* The worker thread is the emoji panel's own: it exists only while there is work, and ends a few seconds after it.

## Measured

* The APK: the stickers' code and resources add 25,357 bytes to the arm64 release APK (CI's size job: 41,549,459 bytes
  unsigned, against 41,524,102 for 0.1.37); the pack is never in it. Most of it is code: the panel's tab, the sender and provider, the pack's unpacking, the photo import
  and Settings, Stickers. To keep it small, Settings, Stickers and Writing help now share one card for a download's state and
  one confirmation (`ui/screens/PackCards.kt`), and only the texts that must be string resources are (the settings search,
  the switch, the page of background facts): a `<string>` costs the APK about 350 bytes besides its text, because the table
  of strings holds a slot for it in each of the ~86 languages the libraries bring, while a line of a `<string-array>` costs
  only its text. The other texts are the lines of `sticker_texts` and `sticker_pack_texts` (the offline edition has its own),
  read by their index in `keyboard/stickers/StickerText.kt`; `StickersTest` checks that both agree.
* The pack: 596 stickers, 2,965,374 bytes to download, 2,909,132 bytes on the phone once unpacked (the pictures are stored,
  not compressed, in the archive, being WebP already).

## Settings

| Setting | Screen | Key | Default | Off |
|---|---|---|---|---|
| Stickers tab | Stickers (`stickers.switch`) | `stickers` | on | the emoji panel of 0.1.37 |

The pack and your stickers are files, not settings: a settings file neither carries nor removes them. Registry lines:
`page.stickers`, `stickers.switch`, `stickers.download`, `stickers.own` (`ui/state/registry/StickerEntries.kt`).

## Limits

* Static stickers only: no animated WebP or GIF.
* An app that takes only PNG or GIF gets no sticker (the band and Share are offered); the pictures are not converted.
* Stickers are not in the emoji suggestions of the strip, nor in the recent emoji.
* The pack is one size for every screen: on a large tablet a sticker is drawn at most from its 256 pixels.
* In the emulator test the field is in Kaon's own test app, so the read grant is used but not needed there; that another app
  can read the link only with the grant is Android's `FileProvider` contract, and the provider's manifest entry is tested.

## Code

`keyboard/stickers/` (`Stickers.kt`: the catalog, the files, the MIME check; `StickerPack.kt`, `StickerImport.kt`,
`StickerThumbs.kt`, `StickerPins.kt`, `StickerProvider.kt`, `StickerText.kt`), `ime/StickerSender.kt`, the Stickers tab in
`keyboard/emoji/EmojiController.kt` and `EmojiPanelView.kt`, the strip's pictures in `keyboard/SuggestionStripView.kt`,
Settings in `updates/StickersController.kt`, `ui/screens/StickersScreen.kt` and `ui/screens/PackCards.kt`. Tests: `StickersTest`,
`StickerProviderTest`, `EmojiStickersTest`, `StickerInsertTest` (emulator), and the settings tests.
