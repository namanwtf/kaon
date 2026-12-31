# Kaon in your language

Kaon's own screens and keyboard texts (the settings, the first-run setup, the keyboard's panels and messages) can be shown in
the phone's language. The space bar keeps naming the layout as before. The translations are an optional download, one per
language, made only on a tap: without one, every screen is exactly that of 0.1.37, in English.

## Status

The translations are **machine-drafted and await review by native speakers**: they were written for Kaon, offline, by the
person who made the feature, with no translation service (none of Kaon's texts was sent anywhere), and nobody who speaks the
language has checked them yet. The download's own note on Home says so ("A first translation, not yet checked by native
speakers"). Help is welcome: see "Reviewing a translation" below.

| Language | Folder | Texts | Offline edition | Download | On the phone | Review |
|---|---|---|---|---|---|---|
| Spanish (Español) | `tools/i18n/ui/es` | 1577 of 1607 | 132 of 132 | 46.8 KB | 168 KB | machine-drafted, awaiting native-speaker review |
| Portuguese, Brazil (Português do Brasil) | `tools/i18n/ui/pt` | 1577 of 1607 | 132 of 132 | 46.8 KB | 166 KB | machine-drafted, awaiting native-speaker review |
| French (Français) | `tools/i18n/ui/fr` | 1577 of 1607 | 132 of 132 | 49.0 KB | 176 KB | machine-drafted, awaiting native-speaker review |
| German (Deutsch) | `tools/i18n/ui/de` | 1577 of 1607 | 132 of 132 | 49.6 KB | 172 KB | machine-drafted, awaiting native-speaker review |
| Italian (Italiano) | `tools/i18n/ui/it` | 1577 of 1607 | 132 of 132 | 47.2 KB | 168 KB | machine-drafted, awaiting native-speaker review |
| Hindi (हिन्दी) | `tools/i18n/ui/hi` | 1577 of 1607 | 132 of 132 | 56.1 KB | 314 KB | machine-drafted, awaiting native-speaker review |
| Indonesian (Bahasa Indonesia) | `tools/i18n/ui/id` | 1577 of 1607 | 132 of 132 | 43.8 KB | 158 KB | machine-drafted, awaiting native-speaker review |
| Russian (Русский) | `tools/i18n/ui/ru` | 1577 of 1607 | 132 of 132 | 58.0 KB | 256 KB | machine-drafted, awaiting native-speaker review |
| Turkish (Türkçe) | `tools/i18n/ui/tr` | 1577 of 1607 | 132 of 132 | 46.8 KB | 164 KB | machine-drafted, awaiting native-speaker review |
| Arabic (العربية), right to left | `tools/i18n/ui/ar` | 1577 of 1607 | 132 of 132 | 51.1 KB | 216 KB | machine-drafted, awaiting native-speaker review |
| Japanese (日本語) | `tools/i18n/ui/ja` | 1577 of 1607 | 132 of 132 | 48.4 KB | 191 KB | machine-drafted, awaiting native-speaker review |
| Korean (한국어) | `tools/i18n/ui/ko` | 1577 of 1607 | 132 of 132 | 47.6 KB | 177 KB | machine-drafted, awaiting native-speaker review |
| Chinese, Simplified (简体中文) | `tools/i18n/ui/zh` | 1577 of 1607 | 132 of 132 | 46.6 KB | 145 KB | machine-drafted, awaiting native-speaker review |
| Bengali (বাংলা) | `tools/i18n/ui/bn` | 1577 of 1607 | 132 of 132 | 56.0 KB | 306 KB | machine-drafted, awaiting native-speaker review |
| Urdu (اردو), right to left | `tools/i18n/ui/ur` | 1577 of 1607 | 132 of 132 | 52.7 KB | 231 KB | machine-drafted, awaiting native-speaker review |
| Vietnamese (Tiếng Việt) | `tools/i18n/ui/vi` | 1577 of 1607 | 132 of 132 | 49.9 KB | 191 KB | machine-drafted, awaiting native-speaker review |
| Polish (Polski) | `tools/i18n/ui/pl` | 1577 of 1607 | 132 of 132 | 49.7 KB | 167 KB | machine-drafted, awaiting native-speaker review |
| Dutch (Nederlands) | `tools/i18n/ui/nl` | 1577 of 1607 | 132 of 132 | 47.5 KB | 165 KB | machine-drafted, awaiting native-speaker review |
| Persian (فارسی), right to left | `tools/i18n/ui/fa` | 1577 of 1607 | 132 of 132 | 52.7 KB | 236 KB | machine-drafted, awaiting native-speaker review |
| Hebrew (עברית), right to left | `tools/i18n/ui/he` | 1577 of 1607 | 132 of 132 | 49.3 KB | 200 KB | machine-drafted, awaiting native-speaker review |
| Ukrainian (Українська) | `tools/i18n/ui/uk` | 1577 of 1607 | 132 of 132 | 58.1 KB | 257 KB | machine-drafted, awaiting native-speaker review |
| Thai (ไทย) | `tools/i18n/ui/th` | 1577 of 1607 | 132 of 132 | 53.4 KB | 307 KB | machine-drafted, awaiting native-speaker review |
| Malay (Bahasa Melayu) | `tools/i18n/ui/ms` | 1577 of 1607 | 132 of 132 | 44.5 KB | 166 KB | machine-drafted, awaiting native-speaker review |
| Swedish (Svenska) | `tools/i18n/ui/sv` | 1577 of 1607 | 132 of 132 | 46.3 KB | 161 KB | machine-drafted, awaiting native-speaker review |

The 30 texts left in English in every language are Kaon's name and the names of the layouts (`subtype_*`), which Android shows in
its own keyboard list and which are each written in their own language already.

The 24 languages are in two releases. `ui-translations-1` (published) carries the first 15; `ui-translations-2` carries all 24,
the 15 of the first release byte for byte the same, so a phone that has one of them keeps it and fetches nothing (the catalog
pins the same SHA-256). The texts of Urdu, Polish, Dutch, Persian, Ukrainian, Thai, Malay, Hebrew and Swedish are new in it,
with each language's own plural forms (Polish and Ukrainian one, few, many and other; Hebrew one, two and other; Thai and Malay
a single form). Urdu, Persian and Hebrew are mirrored like Arabic. Thai is written without spaces between words: Search splits
a Thai query into its words (Android's word breaker knows Thai) and finds a Thai word where the word breaker puts a word in the
settings' texts too, so typing several words in one run still finds the settings that name only some of them, and a two-letter
word such as สี (colour) is not found inside เสียง (sound).

## Why a download and not in the APK

Android keeps string resources in `resources.arsc`, which an APK stores uncompressed. Measured on 0.1.37 (1 510 texts, 182 KB of
`resources.arsc`): one language written in Latin letters adds about 147 KB to the APK, one in Devanagari about 535 KB, for every
phone, whatever its language. Twenty languages would be several megabytes. A download costs 44 to 60 KB, once, for the one
language the phone uses, and nothing for everyone else. The APK carries only the catalog of pins (`app/src/main/assets/
uipacks.tsv`, under 1 KB), the list of languages Android offers (`res/xml/locales_config.xml`) and the small lookup code.

## What the user sees

- **Settings, Languages, *Kaon's language***: *App language* (`languages.app_language`): the phone's language, English, or one of
  the translations, each with its size. Choosing a translation that is not on the phone downloads it (one tap; it is never
  downloaded by itself); deleting it in *What's downloaded* goes back to English. On Android 13 and later the choice is Android's
  own per-app language (Settings, Apps, Kaon, Language offers the same languages, and a choice there shows here); before Android 13
  it is kept in Kaon's settings (`ui_language`, empty: the phone's language).
- **Home**, when the phone's language (or the one chosen) has a translation that is not on the phone: a card *Kaon in Español,
  43.7 KB download* with *Download* and *Not now*. *Not now* turns the offer off for good; *Suggest Kaon in the phone's language*
  (`languages.app_language_suggest`, `ui_language_offer`, on) under *App language* turns it back on. With the phone in English, or
  in a language without a translation, nothing is shown: Home is that of 0.1.37.
- **What's downloaded** (Settings, Updates) lists the translation with its size and the release it came from, with Delete.
- **Search** finds the settings by their translated words as well as by the English ones: the keyword lists (`ui_kw_*`) are
  translated too, and the index joins both.
- **Right to left**: with Arabic, Hebrew, Persian and Urdu the settings are mirrored (Compose's layout direction follows
  the translation's language, also before Android 13); the keyboard's panels follow the direction Android gives Kaon, as before.
  The keys themselves never move.

Neither setting is in the settings file (`SettingsBackup`): the language is the phone's, and a restored file on another phone
should not change it.

## How it works on the phone

- `langpacks/UiPacks.kt` reads the catalog, downloads with the same `Fetcher` and checks as the language packs (one file per
  language, gzip, kept only if its SHA-256 is the pinned one; the offline edition imports it from a picked file), and keeps it in
  Kaon's private storage (`no_backup/uipacks/<lang>.kui`).
- `UiResources` wraps the app's `Resources` (`getText`, `getQuantityText`, and so `getString` and Compose's `stringResource`) for
  Kaon's own texts only (package `0x7f`): a text the table has is returned from it, any other text (and every other kind of
  resource) is Android's. So a text the table lacks is shown in English, and a damaged or wrong table is never used (English).
  Plurals use the language's own rules (`android.icu.text.PluralRules`). The offline edition prefers its own `offline:` texts.
- `SettingsActivity`, `VoiceSetupActivity` and the keyboard (`KaonInputMethodService`) return it from `getResources()`. The table is
  read on first use (a few milliseconds; one text at a time, cached) and only when a translation is chosen and on the phone. With
  none, `getResources()` is Android's own object, untouched (`UiPacksTest.withoutATranslationTheResourcesAreAndroidsOwn`).
- Nothing runs in the background: no check for new translations, no polling. A new translation reaches the phone with a new Kaon
  release whose catalog names a new tag, and only when the user taps Download.

Privacy: the only request is the `GET` of one file from Kaon's release `ui-translations-N` on github.com, on a tap, like every
other download (docs/UPDATES.md). No permission is added.

## Files

| Path | What |
|---|---|
| `tools/i18n/ui/<lang>/*.xml` | the translations, in Android's string format, one file per file of `app/src/main/res/values` (same names); `offline/` for the offline edition's own texts |
| `tools/i18n/packs/<lang>.kui.gz` | what the phone downloads (written by `translations.py write`; the same sources always give the same bytes) |
| `app/src/main/assets/uipacks.tsv` | the catalog compiled into the app: every pack's SHA-256 and size, and the release that carries them |
| `app/src/main/res/xml/locales_config.xml` | the languages Android 13 and later offers for Kaon: English and each translation |
| `tools/downloads/manifests/ui-translations-N.tsv` | the files of each release, recorded once |

The table, unpacked: a first line `kaon-ui<TAB>1<TAB><lang>`, then one `name<TAB>text` line per text, sorted; backslash, new line
and tab written `\\`, `\n`, `\t`; plural forms `name#one`, `name#other`; the offline edition's texts `offline:name`.

## The checks (CI)

`tools/i18n/translations.py check` (CI job *dicts*, with `tools/i18n/test_translations.py`) fails when a translation does not keep,
against the English text it translates:

- its placeholders (`%1$s`, `%2$d`, `%d`, `%%`): the same ones, each as often (numbered ones may move); a plural's form for
  exactly one (or zero, or two) may write the number as a word instead;
- its line breaks and markup (Kaon's texts have none, so a tag is an error);
- its plurals: exactly the forms the language has (CLDR: Arabic six, Russian and Polish four, Japanese one), `other` always;
- a valid Android string: apostrophes escaped, names that exist in English and are translatable, nothing empty, no empty item in a
  search keyword list;

and when the packs, the catalog or `locales_config.xml` are not what `translations.py write` makes from the sources. The app's
tests (`UiPacksTest`) format every translated text with the arguments of its English text, read each pack, and check the fallback;
`TranslatedScreensTest` draws Home and the Languages screen in Spanish, Japanese and Arabic (mirrored), and English untouched;
`UiPacksTest` reads every pack in the catalog.

## Reviewing a translation

Open `tools/i18n/ui/<lang>/` next to `app/src/main/res/values/` (same file names, same `name`s) and, for each text:

1. **Meaning**: says what the English says, no more and no less; promises (what is sent, what is kept, "only when you tap") are
   kept exactly.
2. **Words**: the words the phone itself uses in that language for Android's own things (Settings, Apps, keyboard, Wi-Fi,
   download, swipe), and the same word for the same thing everywhere.
3. **Names of Kaon's screens and settings**: when a text names another one ("Settings, Languages", "turn on *Floating keyboard*"),
   it uses that text's translation, word for word.
4. **Tone**: calm and plain, as the English; the polite or neutral form the language's phones use; no exclamation marks.
5. **Placeholders** stay (`%1$s` is a name or a size, `%1$d` a number); the order may change to suit the language.
6. **Length**: titles and buttons short enough for a phone screen (look at the screen: `KAON_SCREENSHOTS=1` with
   `TranslatedScreensTest` writes them to `app/build/screenshots`).
7. **Right to left** (Arabic, Hebrew, Persian, Urdu): Latin words and numbers inside a sentence read correctly.
8. **Search keywords** (`strings_search_*.xml`): words people of that language would type to find the setting, lower case,
   comma separated.

Then run the one step that rebuilds everything from the sources, and note the review in the table above ("reviewed by a native
speaker"):

```
python3 -I tools/i18n/translations.py regenerate
```

It lints every language, writes the packs, the catalog and `locales_config.xml`, and writes the manifest of the catalog's release
again, so that `check` (CI) passes. That is right only while the catalog's release is unpublished. Once a release is published, its
manifest must not change: a changed pack then needs a new tag, `translations.py write --release ui-translations-N+1` and
`python3 -I tools/downloads/downloads.py write-manifest ui`, and `regenerate` keeps that tag from then on.

## Adding a language

Copy `tools/i18n/ui/es/` to `tools/i18n/ui/<lang>/` (the folder names `translations.py` knows are listed in its `LANGUAGES`; the
offline edition's texts in `offline/`), translate, run `translations.py lint <lang>` until it says OK, then `regenerate` (see
above). Any number of texts may be left out: they stay in English. `translations.py todo <lang>` lists the English texts a
language still lacks; `todo <lang> --since <git ref>` adds those whose English changed since that commit, so a translation can
follow Kaon's new and reworded texts.

## Publishing (owner)

`ui-translations-1` is published. The catalog of this version names `ui-translations-2`, which is not published yet: until it
is, a tap on Download says calmly that the translation is not available yet and downloads nothing (a translation already on the
phone from `ui-translations-1` stays and is used, since its pin is unchanged). Publish all 24 files of the catalog as
`ui-translations-2`. To publish: Actions, **Publish downloads**, kind `ui` (docs/UPDATES.md, "Publishing the
downloads"), or `tools/i18n/publish_ui_packs.sh --run` from the owner's computer.
