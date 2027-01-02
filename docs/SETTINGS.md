# Settings: search, groups and the background page

This page is for people who change the settings app. The user-facing wording lives in `app/src/main/res/values/strings_*.xml`.

## One list of settings: `SettingsRegistry`

The settings are listed once, in small files next to each other: `app/src/main/kotlin/io/github/namanwtf/kaon/ui/state/registry/`
(`TypingEntries.kt`, `GesturesEntries.kt`, `AppearanceEntries.kt` ...), one file per screen or feature. Each line is one setting
(id, screen, title, description, synonyms, the stored preference it edits). `SettingsRegistry.entries` joins the files, one list
per line, with a slot (a comment line) for each feature that is still to come. Settings search is built from it, and tests hold
it against the code:

| Test | What it catches |
|---|---|
| `PrefControlCoverageTest` | a key in `KaonPrefs.Keys.ALL` (or in `UiPrefs`, found by reflection) with no registry entry, or an entry for a key that does not exist |
| `PrefControlsRenderTest` | an entry whose control is not on its screen (for the theme and the one-handed side: the choice itself); a switch or slider on a screen that has no entry; an anchor text (a heading, a button) that is not on its screen; a page that no screen links to; an entry whose `group` is not the group its screen really puts the row in; a row without `settingAnchor` |
| `SettingsRegistryTest` | duplicate ids, missing or empty texts, synonym lists that are not clean lower case, a screen without a page entry, two rows of one screen with the same text, a row revealed by a switch on another screen, a registry line that passes its resources by position, a registry file that `SettingsRegistry.entries` does not list |
| `PreferenceCompatibilityTest` | any stored key or default of 0.1.5 that changed or disappeared |
| `SettingsBackupTest` | a key of `KaonPrefs.Keys.ALL` that is a number or a text but is not described in `SettingsBackup` (the settings file would not know how to check it) |

### Adding a setting

1. Build the row on its screen (`PrefSwitchRow`, `SliderRow`, `SwitchRow`, `ActionRow`). The row's title is its anchor: nothing else to
   add to the row.
2. Add one line to the registry file of your screen or feature, every argument by name (all the resources are plain `Int`s, so
   by position two could be swapped unseen):
   `setting(id = "area.name", route = Route.APPEARANCE, title = R.string.ui_title, summary = R.string.ui_summary, keywords = R.string.ui_kw_name, key = KaonPrefs.Keys.NAME)`.
   Options: `revealedBy = SettingEntry.Reveal(parentId, KaonPrefs::someSwitch)` (the row only exists while a switch is on; any
   boolean preference property will do), `group` (it sits in a collapsible group), `available = { env -> ... }` (not on every
   phone: `env` has the SDK, whether voice typing is offered, and the `Context`; `Available.DYNAMIC_COLOUR` and `Available.VOICE_ADDON`
   are ready made), `anchor` (scroll to a heading instead of the title), `searchable = false`. `page(...)` is a screen,
   `action(...)` a button.
3. Add the synonyms to `res/values/strings_search_<feature>.xml` (`ui_kw_name`, comma separated, lower case).
4. A **new feature file** (say `registry/EmojiEntries.kt` with `internal val emojiSettings: List<SettingEntry> = listOf(...)`)
   is listed once in `SettingsRegistry.entries`: replace your slot's comment (`// slot: emoji`) with `emojiSettings,`. The comment
   lines between the slots keep two features from changing adjacent lines, so their merges do not conflict. A feature that is
   a screen of its own also adds its `Route` at the END of the `Route` enum and a `page(...)` line.

5. A setting that is a **number or a text** (not a switch) is also added to `settings/SettingsBackup.kt`: `NUMBERS` with its
   range, `CHOICES` with every choice, or `TEXTS` with a check of its own. Switches need nothing: every other key is one.

If you forget step 2, `PrefControlCoverageTest` and `PrefControlsRenderTest` fail and say which key or row is missing; if you
forget step 5, `SettingsBackupTest` does.

### How search works

- The index is built the first time the Search screen opens, off the main thread (`SearchIndexSource`); nothing runs when the
  settings start (`SettingsApp` takes the factory as a parameter so that a test can count the builds). It holds the registry plus
  one item per language layout, which is found by its own name and by the language's English name and the phone's ("french"
  finds "Francais"); the generic words ("language") belong to the Languages entry, not to thirty layouts.
- Matching (`SettingsIndex`) ignores case and accents (and folds o-with-stroke, ae, l-with-stroke, sharp s). Bands: title above
  description above synonym; inside a band, a match at the start beats one at a word start beats one inside a word. A word may be
  typed half way (`vib`), and from four letters up one wrong letter still matches. Ties: shorter title, then registry order. A
  word with combining marks (Devanagari, Arabic) is one word. The query is cut at 100 characters.
- Every word typed should match. When some row matches all of them only such rows are shown; when none does ("how to change the
  theme", or one word that means nothing here) the rows that match the most words are shown. Filler words ("how", "to", "the",
  "turn", "off" ...) are left out when something else was typed. At most 30 results are shown at first, with "Showing 30 of N" and a
  "Show all N" button.
- Tapping a result pushes the screen and sets a "show this row" request (`SettingFocus`, saved with the navigation, withdrawn
  after four seconds). The row whose title equals the request (or the section: heading and card together, `AnchoredSection`)
  scrolls into view with 24 dp of room above and 96 dp below, so that it is not under the navigation bar, and glows for about
  three seconds (`GlowPlan`; with animations switched off in the system there is no fade, the highlight just stays and goes). A
  result for a row that is hidden by a switch that is off points at that switch and the row says "Turn this on to see ...". A
  result inside a collapsible group opens the group first.
- TalkBack: a polite live region (`SettingFocusAnnouncer`) says "Showing ..." (and the hint). Input focus is not requested: in
  touch mode a switch does not take it. (Needs a real phone to check how TalkBack speaks it.)
- The search text is kept while you look at a result (Back returns to the same results) and across a fold or rotation, and is
  emptied when Search itself is left.
- It works offline and reads nothing but Kaon's own strings.

### Settings that change what the keyboard did before

The owner's rule: a new behaviour that changes what an existing user sees gets a setting that brings back what 0.1.13 did. The
ones added with text shortcuts and inline autofill (`registry/ShortcutsEntries.kt`):

| Id | Where | Stored key | Default | Off means |
|---|---|---|---|---|
| `typing.inline_autofill` | Typing, under Suggestions (Android 11 and later only; shown since the chips ship, `kaon_inline_autofill` true in `res/values/bools.xml`). On: chips at once in login fields (passwords included) and personal-details fields; in prose (a multi-line field, a message, a subject) and search boxes only once something is typed and the service still offers chips for it, and on Android 11 not at all there (see [PRIVACY.md](PRIVACY.md#autofill-on-the-bar-android-11-and-later)). The setting was never shown before this version, so no one can have chosen it; a value stored by an earlier build is kept | `inline_autofill` | on | no request is made: the autofill service's own list under the field, as before, a moment later (the declaration makes Android ask Kaon first, so it cannot be exactly 0.1.24, which did not declare chips) |
| `own.text_shortcuts` | Typing, *Your words and shortcuts* | `text_shortcuts` | on | shortcuts are not offered on the bar (none exist until you add one, so nothing changes for a user who has none) |
| `own.shortcuts_on_space` | the same screen, shown while `own.text_shortcuts` is on | `shortcuts_on_space` | off | a shortcut is only offered on the bar; space types the shortcut as written |

`page.own_words` is the *Your words and shortcuts* screen (`Route.OWN_WORDS`, opened from Typing) and `own.delete_all` its
**Delete all your words and shortcuts** button. Words you add there have no switch: they change nothing until you add one.

## Collapsible groups: `DisclosureGroup`

A card with a title, a summary and an arrow that folds the settings under it. What the user chose is stored in `UiPrefs`
(`group_open_<id>`), so it is the same next time and after a fold or unfold. **A group that holds a setting that already existed
starts open** (`defaultOpen = true`): the owner's rule for 0.1.6 is that nothing is hidden by default. Only brand-new settings may
sit in a group that starts closed. Groups today: `typing_fine_tuning` (long-press delay), `gestures_advanced` (the "Delete and undo swipes" card: swipe left to
delete words with its undo; its summary says how many of the two are on, undo counting only while it can act). The gesture cards are
in the order they always had, and "Hold a key to move the cursor" stays on the space-bar trackpad card. The flick-up card lists, after
its hints switch and "Fill every key with a word". The Typing screen has, after "Suggestions", "Next-word suggestions from the new
language data" (`typing.next_word_data`, `next_word_language_data`, on; greyed out while suggestions are off): off, the languages
that got word pairs and sentence starters after 0.1.15 read none, so the strip after a space, the ranking of suggestions and the
flick-up words are exactly those of 0.1.15, and "Pick swiped words by the sentence" (0.1.16) reads only the user's own pairs
there. Hinglish, whose pairs the new data changed, reads its pairs of 0.1.16 instead (shipped next to its dictionary in
`assets/dicts/older/hi-latn.kdp`, 51 kB, `tools/dicts/older_pairs.py`; seven violent pairs of 0.1.16 left out), so off it is
0.1.16 there too; English uses its pairs either way.
Right under it (after 0.1.33), "Next-word suggestions in downloaded languages" (`typing.next_word_pack_languages`,
`next_word_pack_languages`, on; greyed out while suggestions are off): the next-word tables of the language packs (`<lang>.kdp`,
downloaded with a pack from language-packs-2 on, docs/MULTILANGUAGE.md "Next-word tables of the language packs") are read
with their dictionaries. Off, a pack's dictionary is read without its table, exactly as 0.1.33 read it; the languages of the
APK are not touched either way. Off, a new download leaves the table out and a pack without it is not offered it as an update
(docs/UPDATES.md). Switching it lets go of every dictionary and table the keyboard holds (`LanguagePacks.changed`) so the next
field reads them again. With "from the new language data" off the packs' pairs are left out too, as every language's but
English's and Hinglish's.
Right under "Pick swiped words by the sentence" in the swipe typing card (after 0.1.36), "Read the words before with Better
suggestions" (`gestures.swipe_model_context`, `swipe_model_context`, on; dimmed while swipe typing or "Pick swiped words by
the sentence" is off): with the optional "Better suggestions" model of the language already open for the bar
(docs/PREDICTION_PACKS.md), the two words before a swipe help pick it (docs/GESTURES.md). Without the download nothing
changes; off, swiped words are picked exactly as in 0.1.36 (`SwipeContextSourceTest`). A new key with nothing to migrate; a
user's own choice is kept (`PreferenceCompatibilityTest`). Tested by `SwipeModelPriorTest`, `SwipeContextSourceTest`,
`PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`.
The swipe typing card of Gestures and swipe has, after "Sharper swipe matching" (`gestures.swipe_sharper`, `swipe_sharper`, on;
off is the matching of 0.1.22), "Better short words" (`gestures.swipe_short_words`, `swipe_short_words`, on; dimmed while swipe
typing is off): off, every stroke is matched exactly as in 0.1.26 (`SwipeEngine.shortWords`; docs/GESTURES.md,
swipe/docs/swipe-accuracy.md), and "Better long words" (`gestures.swipe_long_words`, `swipe_long_words`, on; dimmed while swipe
typing is off): off, every stroke is matched exactly as in 0.1.27 (`SwipeEngine.longWords`). The three switches are
independent: all off is the matching of 0.1.22. Then "Sharper word choice" (`gestures.swipe_word_choice`,
`swipe_word_choice`, on after 0.1.37; dimmed while swipe typing is off): the decoder's best 12 words are put in order once
more by 16 fixed numbers in the code (`SwipeReranker`; nothing learned or stored; a short stroke and a list whose best word
has an apostrophe keep their order); off, every stroke is matched exactly as in
0.1.37 (`SwipeEngine.rerank`, `SwipeWordChoiceTest`). And "Learn where you swipe" (`gestures.swipe_learn_offset`,
`swipe_learn_offset`, on after 0.1.37; dimmed while swipe typing is off): one average per keyboard of how far the user's swipes
lie from the keys of the words they keep, encrypted in the file of *Learn how you type*, never learned in a private field,
over the lock screen or in incognito, forgotten by *Reset how you type*; each new stroke is moved back by it before it is
decoded. Off, nothing is learned or read and strokes are decoded as drawn, as in 0.1.37 (`TouchKeysSwipeOffsetTest`). Both
are new keys with nothing to migrate; a user's own choice is kept (`PreferenceCompatibilityTest`, block `swipe0137`). Tested
by `SwipeWordChoiceTest`, `SwipeHandOffsetTest`, `TouchKeysSwipeOffsetTest`, `SwipeOutcomesPairTest`,
`SwipeTypingControllerTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`; docs/GESTURES.md,
swipe/docs/swipe-accuracy.md. Then "Swipe through every key (Indian scripts)" (`gestures.swipe_indic_keys`, `swipe_indic_keys`,
on after 0.1.39; dimmed while swipe typing is off): on the InScript layouts a word is drawn through every key it is typed
with, the vowel signs and the virama too, and a letter on shift or a long press through its key (भ through ब, आ through ा);
every other layout is unchanged. Off, a swipe on InScript reads the consonant keys only, as in 0.1.39 (`SwipeIndicKeysTest`).
A new key with nothing to migrate; a user's own choice is kept (`PreferenceCompatibilityTest`, block `swipeIndic0139`).
Then "Elided words in one swipe" (`gestures.swipe_elisions`, `swipe_elisions`, on after 0.1.39;
dimmed while swipe typing is off): on a French, Italian or Catalan layout "l'homme", "c'est", "qu'il" or "dell'arte" is swiped
in one stroke through all its letters (the glued forms are added to the swipe words from lists in the swipe module, and heads
such as "qu" that are hardly ever words alone are no longer swipes of their own), the sentence context reads such a word by the
word after its apostrophe, and a word swiped right after a typed "l'" joins it with no space. Other layouts never change. Off,
the swipe words, the context and the text are exactly as in 0.1.39 (`SwipeElisionsAppTest`, `InputLogicSwipeTest`). A new key
with nothing to migrate; a user's own choice is kept (`PreferenceCompatibilityTest`, block `swipe0139`). Tested by
`SwipeElisionsTest`, `SwipeElisionsAppTest`, `InputLogicSwipeTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and
`SettingsIndexTest`; docs/GESTURES.md, docs/BENCHMARK.md. After it comes "Record my swipes to improve swipe typing"
(`gestures.swipe_record`, `swipe_record`, **off**; dimmed while swipe typing is off): on, each swipe's stroke, the letter keys
and the word finally kept are written to the app's private no-backup storage, about the last 2000 swipes, never in a password,
incognito, no-learning or no-suggestion field, a field that declares itself as a personal-detail field (email, phone, web
address, postal address, person name), over the lock screen or before the first unlock; under it, *Share recorded swipes* (one
file through Android's share sheet, only on the user's tap, under a new random name each time, deleted the next time the screen
is opened once it is 10 minutes old, at the next share or with the swipes; shows
how many swipes are kept and their size) and *Delete recorded swipes* (after a confirmation). Off, nothing is held or written.
A settings file restored never turns it on (one that has it off turns it off), and it counts only where it was turned on in this
install (a mark in `no_backup`; on without it, after a device-to-device transfer, a restore or cleared data, it is turned off). Format and replay tool: docs/GESTURES.md,
"Recorded swipes"; privacy: docs/PRIVACY.md.
The Typing screen has, after "Also for swiped words", "Pick its or it's by the sentence" (`typing.its_by_sentence`,
`its_by_sentence`, on; never dimmed, as it acts on typed words too): on an English layout, a swiped "it's" goes in as "its"
right after a word that takes a noun ("of", "for", "changed"; not after a comma, nor after "on", "in", a conjunction or a chat
word such as "no" or "ok"), with "it's" next on the bar, and for a typed "its" there "it's" leaves the bar's middle slot. Off,
swiped and typed words are exactly as in 0.1.28 (`ItsOffGoldenTest`, against outputs recorded from tag v0.1.28;
docs/AUTOCORRECT.md, swipe/docs/swipe-accuracy.md).
Right after it come "Fix it's/its-like pairs by the sentence" (`typing.pairs_by_sentence`, `pairs_by_sentence`, on) and "Light
grammar fixes" (`typing.light_grammar`, `light_grammar`, on), both never dimmed and both for English layouts only. The first
lets the word right before pick a word of were/we're, well/we'll, ill/I'll, hell/he'll, shell/she'll, id/I'd, lose/loose,
then/than and affect/effect: a swipe of a pair whose words share their keys goes in as the word asked for ("I think we're",
"to lose"), and for a typed word the bar offers the word asked for first, never putting it in by itself ("better then" offers
"than"). The second turns "alot" into "a lot" on space and offers "have" for an "of" typed after should, could, would, must
or might. Both also drive the spell checker's grammar marks (Android 12 and later: a or an, a small word typed twice, should
of, a small i, alot, the pairs, and your welcome, their is, me to as a sentence of its own). Nothing is ever changed in text already written. Off,
typed and swiped words, the bar and what is learned are exactly as in 0.1.30 (`PairsOffGoldenTest`), and the spell checker's
answers too (`SpellSentencesOffGoldenTest`), both against outputs recorded from tag v0.1.30 (docs/AUTOCORRECT.md,
docs/SPELLCHECK.md).
Between the two sits "Also das/dass, a/à and the like" (`typing.pairs_de_fr`, `pairs_de_fr`, on, after 0.1.33; dimmed while the
pairs are off, as it then does nothing): the same pairs by the sentence on German and French layouts and in the spell checker
for German and French text, with lists of their own (das/dass, den/denn, wen/wenn, seid/seit, wieder/wider; a/à, son/sont,
on/ont, et/est, ce/se, la/là, quelle/qu'elle, peu/peut, ma/m'a, ta/t'a). It is a switch of its own, not a widening of the
English one, so that off is exactly 0.1.33 while the English pairs stay on: off, German and French layouts (typed and swiped
words, the bar, what is learned) are as in 0.1.33 (`PairsDeFrOffGoldenTest`) and so are the spell checker's answers for
German and French text (`SpellSentencesDeFrOffGoldenTest`), both against outputs recorded from tag v0.1.33. English layouts
never read it. With "Fix it's/its-like pairs by the sentence" off it does nothing whatever its own value.
Under the first comes "Let the next word fix a swiped pair" (`typing.pairs_word_after`, `pairs_word_after`, on; dimmed while
the pairs switch or swipe typing is off): a swiped word the pairs rule changed goes back to the word as swiped when the word
right after rules the change out: a contraction before a word on fixed lists that never follows one ("think I'll of me"
becomes "think ill of me", "do you think he'll exists" becomes "hell exists", "now we'll known" becomes "well known";
`SentenceCheck.contractionRuledOutStrictly`: never by a word's ending, so "I'll bring", "she'll string", "we'll embed" stay;
"of", "and", "or" never rule out we're, you're, they're ("glad we're of use"), and "no", "yes" never rule out he'll ("he'll no
longer")),
or the same word again after a hyphen ("a loose-lose" becomes "a lose-lose"). Only the swiped word itself, where it was put:
the cursor moving, a paste, an emoji, a new line or another language in between ends it. The first backspace right after puts
the contraction back (after a swiped word after, it takes that swipe back too); Enter, a new word, a word deletion or its undo
end that chance (docs/GESTURES.md). A word the user swapped on the strip or typed is never changed; what the swipe taught is taken back as
for a swap on the strip, and learned again if backspace restores it. Off, typed and swiped words, the bar and what is learned are exactly as in 0.1.33 (`WordAfterOffGoldenTest`,
against outputs recorded from the code of v0.1.33).
The Languages screen's language-mix group, under the list of layouts in use, starts with *Type in several languages at once*
(`languages.mix_languages`, `mix_languages`, on; docs/MULTILANGUAGE.md): suggestions and auto-correct in up to three of the
languages in use at once. After 0.1.36 the row is shown only while two languages written with the same letters are in use
(`showsMixSwitch`: English with Spanish, Russian with Ukrainian; not English alone, two English layouts, or English with
Russian), the only case in which it changes anything; search finds it either way, and a choice made stays while it is hidden.
Off types one language at a time, as before it; with one language it is exact either way (`OneLanguageMixExactTest`).
**Korean, Japanese and Chinese** (docs/CJK.md) add no setting: each is a layout of its own in Settings, Languages, *More
layouts*, off until the user adds it (its pack downloaded on that tap), and removed again there. On the Japanese and Chinese
layouts the strip's conversions show whatever "Suggestions" says: they are how kanji and characters are chosen, as a space
takes the first of them. Nothing else changes for any other layout, so every setting's "off" is as it was.
The Languages screen has, after the language-mix group, a group *Latin letters → Indian scripts* (until 0.1.30 named
*Hindi (Latin → देवनागरी)*) with two switches that act only on the layouts that type Latin letters and write an Indian script
(Hindi's and, after 0.1.30, Bengali's, Marathi's, Tamil's, Telugu's, Gujarati's and Kannada's; after 0.1.33 Malayalam's and
Punjabi's too), shown only while one of them is
enabled (search finds them either way; `showsTranslitSwitches`): "Space writes the word in the script" (`languages.translit_space`,
`translit_space`, on; off, a space keeps the Latin word and the words in the script are on the strip to tap) and "Swipes write
the script" (`languages.translit_swipe`, `translit_swipe`, on; off, a swiped word stays in Latin letters). Both are booleans, so
the settings file carries them as it carries the other switches. See docs/MULTILANGUAGE.md, "Hindi in Latin letters, written in
Devanagari".
After them (after 0.1.33), a group *Vietnamese* with "Telex" (`languages.vietnamese_telex`, `vietnamese_telex`, off), shown
only while the Vietnamese layout (`vi_qwerty`) is in use (search finds it either way): letters typed after a word put its
marks and tones on it (aa â, aw ă, ee ê, oo ô, ow ơ, uw and w ư, dd đ; s f r x j the tones, z none; the same key again takes
it back; a d typed later in a word starting with d makes that d đ). A word of another language in use whose keys Telex changed
ends as typed when that word is clearly the more frequent one, or not much less frequent right after an English word ("this"
stays "this", "sex" gives sẽ, "did" gives đi alone and stays "did" after "I"), and only with auto-correct on (not on Enter, a
paste or dictation). Off, every key types its own
letter, exactly as 0.1.33. Only tapped letters on that layout, and not in password, email, web address or no-suggestion
fields; swiped words are the dictionary's (docs/MULTILANGUAGE.md, "Vietnamese Telex").
After them (after 0.1.37), a group *Japanese and Chinese*, shown only while a Japanese or Chinese layout is in use (search
finds it either way): "Learn the words you convert" (`languages.cjk_learn`, `cjk_learn`, on): the word picked on the strip for
a reading comes first for it next time, kept with the learned words (encrypted; Settings, Learned words lists and forgets
them; never in incognito, no-learning or no-suggestion fields, nor with "Never learn" on); off, nothing is learned from a
conversion and the strip is the dictionary's, exactly as 0.1.37. Then, only while a Chinese layout is in use, "Pinyin
initials and syllable breaks" (`languages.zh_shortcuts`, `zh_shortcuts`, on): consonants alone are read as words' initials (zg
中国) and an apostrophe after a letter splits two syllables (xi'an 西安); off, the consonants are only letters and the
apostrophe ends the reading and is typed, exactly as 0.1.37. Both are booleans. See docs/CJK.md.

## Choosing and ordering the toolbar's buttons

Settings, Typing, under "Show toolbar button": "Classic toolbar" (`toolbar_classic`, off) and "Toolbar buttons"
(`toolbar_items`, an `ActionRow` that opens a dialog). The choice is stored as one comma-separated list of ids in the order shown
(`ToolbarChoice`: `edit`, `undo`, `redo`, `paste`, `one_handed`, `float`, `incognito`, `emoji`, `settings`); never set, it reads as the
default `edit,undo,redo,emoji,settings`, and an id this version does not know is skipped, so a newer value does no harm. The dialog
has a check box and up and down buttons per row (each with its own TalkBack label), Done, and Default. "Classic toolbar" shows
exactly the toolbar of 0.1.16 (Emoji, then Settings) whatever is chosen, and dims "Toolbar buttons". Both rows are dimmed while
"Show toolbar button" is off (it stays off by default, as since 0.1.7). The trackpad's selecting has its own switch on the
trackpad card of Gestures ("Select text with the trackpad", `gesture_trackpad_select`, on); see [GESTURES.md](GESTURES.md).

The upgrade keeps an existing toolbar as it was: `KaonPrefs.migrate()` runs once, when the keyboard or the settings start
(the step done is kept as `prefs_version`, which is not a setting: not in `Keys.ALL`, never shown; "Reset all" keeps it, as
the defaults it leaves need no upgrade). A user who ever set "Show toolbar button" (0.1.13 stores it only once it is
touched: on, or on and then off again) and never chose buttons gets `toolbar_items` = `emoji,settings`, exactly the two
buttons of 0.1.13, in that order, now or when they switch the toolbar back on (their own choice, which they can change;
"Classic toolbar" stays off). A new install, a user who never touched the switch, or one who reset all settings, gets the
new default when switching the toolbar on. The undo history exists only while Undo or Redo can be reached
from the toolbar (Edit, Undo or Redo chosen, the toolbar on and not classic) and only where the keyboard learns; see
[PRIVACY.md](PRIVACY.md). Where it does not exist (a password, incognito or "no suggestions" field, the incognito
switch), Undo and Redo stay where they are, greyed out, on the toolbar and in the editing keys, as in any field with
nothing to take back. One limit: typing over a selection the app made (a word long-pressed in the app) forgets the
history before it, and the new word is held as new text only. One Undo takes the whole new
word away, but the selected text it replaced was never read, so Undo cannot bring it back. Letters typed into the app's own
completion of the word (a search or web field that selects the rest of the word after each letter) are not held at all, and
Undo stays greyed there. Every undo and redo also checks that the text after it is still what followed it. A selection made by the keyboard
(Select word, Select all, the editing keys, the trackpad) is undone to the text it replaced.

## Kaon's language

Settings, Languages ends with a section *Kaon's language* (docs/TRANSLATIONS.md): *App language* (`languages.app_language`, an
`ActionRow` that opens a dialog: the phone's language, English, or a translation with its download size) and *Suggest Kaon in
the phone's language* (`languages.app_language_suggest`, `ui_language_offer`, on). On Android 13 and later the app language is
Android's per-app language (`LocaleManager.applicationLocales`, the languages of `res/xml/locales_config.xml`); before 13 it is
`ui_language` (a text: "" the phone's language, the default; "en" English; or a translation's id). A translation is used only
once it is downloaded (a tap: picking it in the dialog, or Download on Home's offer or on the section's card); without one every
screen is that of 0.1.37 whatever the two settings say (`UiPacksTest.withoutATranslationTheResourcesAreAndroidsOwn`). Home's offer
shows only when the phone's language (or the one chosen) has a translation that is not on the phone and the switch is on; *Not
now* turns the switch off. Neither key is in the settings file (`SettingsBackup.NOT_SAVED`: the language belongs to the phone).
*Reset all settings* sets the app language back to the phone's, and Android's per-app language with it.

## The floating keyboard

Settings, Appearance, Size, after one-handed mode: "Floating keyboard" (`floating_keyboard`, off: the docked keyboard of
0.1.25) and, shown while it is on, "Reset position and size" (`floating_place`, an `ActionRow`, dimmed while nothing is kept).
`floating_place` is one string, `portrait=x,y,width,height;landscape=x,y,width,height` (x and y shares 0..1 of the free room,
width in dp, height a key-height percent 60..150); "" (the default) means the default place. An unreadable part is skipped
and the numbers are clamped. The toolbar's `float` button turns the switch on and off. Behaviour:
[BIG_SCREENS.md](BIG_SCREENS.md#floating-keyboard).

## "What Kaon does in the background"

Settings, Privacy, `BackgroundScreen`. Every list on it comes from `BackgroundFacts`, and `BackgroundFactsTest` holds the lists
against reality:

- the permissions of the merged manifest equal `BackgroundFacts.permissions` (and the manifest file says the same);
- every service, receiver, provider and activity Android knows about is in `BackgroundFacts.components` and the other way round;
  the keyboard service needs `BIND_INPUT_METHOD`; the spell checker service (docs/SPELLCHECK.md) needs `BIND_TEXT_SERVICE` and is not
  direct boot aware; the start-up provider runs only the profile installer; the provider that shares recorded swipes
  (`SwipeExportProvider`, docs/GESTURES.md "Recorded swipes") is not exported and grants access per share, and so is the one
  that serves stickers (`StickerProvider`, docs/STICKERS.md); the speed-up receiver
  needs `DUMP` and listens for nothing at boot; `allowBackup` is off;
- the hosts shown equal the updater's `HostPolicy.GITHUB`;
- no shipped source (comments removed; the removal knows strings, so a string like `"*/*"` does not hide the lines after it) matches the patterns behind each "Kaon does not ..." sentence (alarms and jobs, wake locks,
  changing or watching the clipboard, notifications, accessibility, boot, own services, analytics); the clipboard is read in one file
  only, `app/.../ime/ClipboardChip.kt` (by path), which asks how old the clip is before it reads the text, and the keyboard calls it
  in one place, `lookAtClipboard`: when an input view starts for a new field (the copied-text chip, "Show recently copied text" in
  Privacy, and the clipboard history, off by default), and for the history only on an input restart that changed the field or
  made it private and when its panel opens; the history also reads one time stamp (no text) as the keyboard is hidden,
  `endClipVisit`, only when it took clips while shown (`tools/privacy_check.py`
  also fails an APK whose own classes change or watch the clipboard); the only receivers registered while running are the one
  waiting for an install result (`app/.../updates/ApkInstaller.kt`, by path) and the keyboard's wait for the first unlock after a
  restart (`app/.../ime/KaonInputMethodService.kt`: `ACTION_USER_UNLOCKED` only, not exported); (that the keyboard has no network code is pinned by `NetworkIsolationTest` in `:updater` and by `tools/privacy_check.py`);
- the Kaon Voice add-on asks for the microphone and nothing else; learned words are in `files/learned`.

If you add a feature that does any of those things, a test fails on purpose: change the feature, or change the page and the fact
list together, so the page stays true.

## The settings file: `SettingsBackup`

Settings, Privacy, "Your settings": **Save settings to a file** and **Restore settings from a file**. The file is picked with the
system's file picker (`CreateDocument` / `OpenDocument`), so Kaon needs no storage permission. It holds the keyboard's settings,
the keys of `KaonPrefs.Keys.ALL` that differ from their defaults, as JSON:

```json
{ "format": "kaon-settings", "version": 2, "settings": { "key_label_size": 120, "light_mode": "always", "toolbar_items": "edit,undo,emoji" } }
```

`version` 1 is the file of 0.1.14 to 0.1.16, whose toolbar had no choice of buttons; 2 knows `toolbar_items`
(`SettingsBackup.TOOLBAR_ITEMS_SINCE`).

Never in it: what Kaon learned (learned words have their own export, which says it is plain text), the recent emoji, the language
remembered for each app, the app language (`ui_language`), typing totals, the settings app's own state, and a photo used as the keyboard's background (the file
names the photo theme; a restore keeps the theme in use instead).

A restore reads and checks the file, asks "Restore settings from this file?" (nothing changes on Cancel; the question survives a
rotation, fold or unfold, and the file is read again on yes), then applies it in one edit:

- not JSON, another `format`, no `settings` object, nested deeper than a settings file, or bigger than 256 KB: nothing changes
  ("not a Kaon settings file");
- a key this version does not know: skipped (a file from a newer Kaon restores what this one has);
- a value of the wrong type, a choice that does not exist, a theme this version does not have: skipped;
- a number: a whole number, clamped into the setting's range (key height 60..150, letter size 80..140 ...);
- the languages: layouts this version does not have are left out; the open language is always one of the languages in use
  after the restore (the file's, or the default when the file has none): otherwise the keyboard opens in the first of them,
  and the message says so;
- a setting the file does not mention goes back to its default, so the keyboard is as it was when the file was saved, except
  the privacy switches (`SettingsBackup.KEEP_WHEN_MISSING`: Never learn, the four Learn switches, Show recently copied text, Work before
  first unlock after a restart, Spell checker: accept my learned words and Keep a clipboard history),
  which stay as they are: a file can set them but never loosens them by leaving them out;
- the toolbar's buttons (`toolbar_items`): the buttons this version has, in the file's order (an empty value is an empty
  toolbar). A version 1 file that has `toolbar_button` (on, or off after being on) and no `toolbar_items` gets Emoji, then
  Settings, the toolbar of that version, as the upgrade gives it (`KaonPrefs.migrate()`); in a version 2 file, no
  `toolbar_items` means the default buttons;
- the restored settings are this version's: `prefs_version` is set to the current step, so the upgrade never runs over them;
- when *Remember the language for each app* is off afterwards, the remembered apps are forgotten (`AppLanguages.forgetIfOff`,
  also called by the switch and by Reset all settings).

- the floating keyboard's position and size (`floating_place`) are never saved or restored (`SettingsBackup.NOT_SAVED`): they
  belong to a screen, and a restore keeps the place in use; the switch (`floating_keyboard`) is saved like any other.

The message says how many settings were restored and how many entries of the file could not be used.

## The comfort settings

| Setting | Screen | Key | Default | Off / 0.1.13 |
|---|---|---|---|---|
| Letter size | Appearance, Size | `key_label_size` | 100 % | 100 % is exactly the letters of 0.1.13 |
| Lighter keyboard | Appearance, Feedback | `light_mode` | While Battery Saver is on | Off |
| Emoji names in your language | Typing, Emoji | `emoji_local_search` | on | off: English names only |
| Kaomoji tab | Typing, Emoji | `kaomoji_tab` | on | off: no kaomoji tab |
| Remember the language for each app | Languages | `remember_app_language` | off | off |

- **Letter size** (`keyboard/LabelSize.kt`) scales the letters (`rowHeight × 0.40 × size`); the digit hints (drawn only with
  *Show numbers on the top row* on, see below), the flick words, the
  space bar, the key bubbles and the popups are sized from the letter, so they follow; icons follow at half the rate and the
  emoji of the panel grow with it up to 80 % of their cell. The keys keep their size; `KeyTextPlan` still fits the letter, the
  digit and the word into each key (shrinking the word first), and a long label still shrinks to the key's width.
- **Lighter keyboard** (`keyboard/LightMode.kt`): no key sound, no vibration, no key bubbles, no swipe word preview, no animations (fades end at once,
  no swipe trail, no microphone halo). The user's own sound, vibration and bubble settings are not changed. Battery Saver is
  read from `PowerManager.isPowerSaveMode` when the keyboard is shown or its settings change, and on a key press at most once a
  minute (after the key's own feedback). No broadcast receiver: a hidden keyboard reads nothing. Battery Saver turned on while
  the keyboard is hidden is seen when the next field starts.
- **Remember the language for each app** (`ime/AppLanguages.kt`): see docs/PRIVACY.md. A remembered layout that is no longer
  in use is ignored; Kaon's own settings are never remembered.

## The digits on the top row

| Setting | Screen | Key | Default | On / 0.1.24 |
|---|---|---|---|---|
| Show numbers on the top row | Typing, Keys (under Number row) | `top_row_number_hints` | off | on: the small digits in the corners of the top row, exactly as 0.1.24 drew them |

- Only the drawing changes (`KeyboardView.digitHintsVisible`, set from the setting by the keyboard and by the preview in the
  settings; the open keyboard redraws when it changes). The digit stays on its key (`KeyDef.hint`): a swipe down types it, the
  long-press popup offers it, and the flick words and letters keep their places. The number pages, the phone pad and the number
  row show their digits whatever this says.
- Dimmed while *Number row* is on: the number row takes the digits off the letter keys (`LayoutTransforms.withNumberRow`), so
  there is nothing to show or hide. The switch keeps its value meanwhile.
- A new key with nothing to migrate: a user who never touched it gets the default, one who switched it on keeps that
  (`PreferenceCompatibilityTest`). Tested by `TopRowDigitHintsTest` (every letters layout draws no digit by default and every
  digit in its corner when on; swipe down and long press still type the digit), `KeyTextRenderTest`, `LabelSizeTest`,
  `PrefControlsRenderTest`, `SettingsRegistryTest`, `SettingsIndexTest`, and on a device by `NewDefaultsTest`.

## Working before the first unlock after a restart

| Setting | Screen | Key | Default | Off / 0.1.25 |
|---|---|---|---|---|
| Work before first unlock after a restart | Privacy, under Show recently copied text (`privacy.before_unlock`) | `work_before_unlock` | on | off: only the switch is kept for before the unlock; until the first unlock Kaon's service still starts, reads only the switch and hands each field to another keyboard that is turned on and can type, as Android did while 0.1.25 could not run then; if there is none, Kaon stays with its defaults (not as 0.1.25) |

- On: the keyboard service is direct boot aware and works on the lock screen before the first unlock with the user's
  layouts and look (and vibration, key sound and long-press delay), from a copy of those settings only, kept in device-protected storage (`kaon_before_unlock.xml`); nothing
  typed then is learned. The language copied is the one the user chose last, not one opened by itself for an app
  (`BeforeUnlock.automatic`; the two layout ids are noted in `kaon_layout_chosen.xml`, normal storage, not a setting and not
  exported). What is copied, what runs and what does not, and the switch to the full keyboard on unlock:
  [PRIVACY.md](PRIVACY.md#before-the-first-unlock-after-a-restart).
- Off: the copy is deleted and the file keeps only `work_before_unlock = false`, which must be readable before the unlock for
  the keyboard to obey it. Before the first unlock the keyboard then asks Android, right after its own plain keyboard is
  shown (Android shows the new keyboard in its place only for a switch made while one is shown), to switch to another enabled keyboard,
  that can type (a non-auxiliary keyboard subtype, or no subtypes), preferring one that came with the phone
  (`InputMethodService.switchInputMethod`), once per process (`KaonInputMethodService.steppedAside`), usually once until
  the unlock, but again if Android ended Kaon's idle process and the user picked Kaon once more; Android keeps a switch made before the
  first unlock in memory only, so after the unlock Kaon is the keyboard again, as with 0.1.25. 0.1.25 itself was simply not
  direct boot aware, and a service cannot change that while it runs, so this is the closest the same app can come: the one
  difference is a phone where Kaon is the only keyboard turned on, where Kaon stays (with every default, nothing read or
  learned) instead of Android turning on a keyboard of its own, so the phone can still be unlocked.
- A privacy switch: a settings file that leaves it out does not change it (`SettingsBackup.KEEP_WHEN_MISSING`). A new key
  with nothing to migrate (`PreferenceCompatibilityTest`). Tested by `DirectBootServiceTest`, `BeforeUnlockTest`,
  `AppStorageTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`.

## The spell checker's learned words

| Setting | Screen | Key | Default | Off / 0.1.29 |
|---|---|---|---|---|
| Spell checker: accept my learned words | Privacy, under Work before first unlock after a restart (`privacy.spell_accept_learned`) | `spell_accept_learned` | off | off: when Kaon is Android's spell checker (new after 0.1.29), words Kaon learned and *Your words* are underlined like any word the dictionary lacks, and the spell checker never touches them |

- On: the spell checker reports a word Kaon learned (only while the keyboard has that language's learned words in memory) or
  one of *Your words* as known, so it is not underlined. The summary says plainly that apps using the spell checker could then
  tell whether a word is one you've taught Kaon. On or off, learned words, own words and taught corrections are never
  offered as spell checker suggestions: they come only from the shipped dictionaries ([SPELLCHECK.md](SPELLCHECK.md)).
- Read by `SpellResources` on each request (so it applies at once); not copied for before the first unlock (the spell checker
  does not run then). A privacy switch: a settings file that leaves it out does not change it
  (`SettingsBackup.KEEP_WHEN_MISSING`). A new key with nothing to migrate (`PreferenceCompatibilityTest`). Tested by
  `KaonSpellCheckerTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`.

## The clipboard history

| Setting | Screen | Key | Default | Off / 0.1.33 |
|---|---|---|---|---|
| Keep a clipboard history | Privacy, under Spell checker: accept my learned words (`privacy.clipboard_history`) | `clipboard_history` | off | off: no clip is ever kept or read for it, no Clipboard button, no comma entry, no panel view; the keyboard is that of 0.1.33. Switching it off deletes the history |
| Forget unpinned clips after | Privacy, under Keep a clipboard history, shown while it is on (`privacy.clipboard_history_keep`) | `clipboard_history_keep` | `1h` | 15 min (`15m`), 1 hour (`1h`), 1 day (`1d`); an unknown value reads as `1h` |

- On: the text Kaon sees on the clipboard while the keyboard is in use (an input view starting for a field, as the copied-text
  chip; an input restart that changed the field; the Clipboard panel opening) is held in memory while the keyboard is shown,
  then sealed with the learned words' key in `no_backup/clipboard/history.sealed`: the clips a newer copy replaced when the
  keyboard is hidden, the newest one when the next field starts (shown or not: `onStartInput`) and is not private. A private
  field drops what is held (a password box reached by a new field, an input restart, or a field the keyboard is not shown
  in), and takes a clip sealed that way out of the file while it may still be on the clipboard; a newest clip that left the
  clipboard (a password manager clearing it) is dropped. The file is decrypted only when the panel opens, clips are sealed
  or a private field takes one out. Never over the lock screen (no look, no button or entry, no panel; an open
  panel closes when the screen goes off or the phone is found locked), never across Android users or profiles (each clip is offered only in apps of the
  user or work profile it was taken in), and never text the history's own filter takes for a password: a recovery phrase, a
  generated passphrase, a code in two digit groups, a word with 9 or more digits in a row, a short word mixing letters and
  digits, a word of three kinds of characters, a list of backup codes, a short labelled secret ("PIN: 4821"); dates, domains
  with paths, colours and IPv4 addresses are kept though the chip's rule hides some (versions, identifiers, handles and file
  names with mixed characters stay under the history's rules: passwords take those shapes)
  ([PRIVACY.md](PRIVACY.md#clipboard-history) lists the rules and their limits). The panel lists the clips: a **Clipboard** button at the end of the toolbar (before Translate; where the toolbar is shown, which
  is its own switch, off by default) and a **Clipboard** entry on the comma's long press (with *Settings on the comma*, on by
  default). Tap a clip to paste it (never learned), pin it, delete it, or *Clear all* (the unpinned ones). What is never kept,
  what is in the file and why, and what Android allows: [PRIVACY.md](PRIVACY.md#clipboard-history).
- Off, and every way it goes off (the switch, Reset all settings, a restored settings file, read by the keyboard as a setting
  change and by the settings after each of those even when the keyboard is not running: `ClipboardHistoryStore.forgetIfOff`):
  the file and its folder are deleted at once (on the history's one thread, after any work queued before), the panel lets go of
  its rows and the clips held in memory go; a file found while the switch is off is deleted wherever the store looks. The
  panel also lets go of its rows when it closes and when the keyboard is hidden, and the store of its clips.
- A privacy switch: a settings file that leaves it out does not change it (`SettingsBackup.KEEP_WHEN_MISSING`), and a file
  may switch it off but never on (`SettingsBackup.check`; it is not written to a file while on). It also needs its mark,
  `no_backup/clipboard/on`, made when the user turns it on in this install (`ClipboardHistoryStore.markOn`): on without it
  (settings carried by a device-to-device transfer, cleared storage) is off, and the switch is put back off
  (`ClipboardHistoryStore.confirmOn`, by the keyboard and the Privacy screen); the time is a
  choice (`SettingsBackup.CHOICES`). Neither is copied for before the first unlock (the history is never read or kept then).
  New keys with nothing to migrate (`PreferenceCompatibilityTest`). Tested by `ClipboardHistoryTest`,
  `ClipboardHistoryServiceTest`, `BackgroundFactsTest`, `SettingsBackupTest`, `PrefControlsRenderTest`, `SettingsRegistryTest`
  and `SettingsIndexTest`.

## Pairs by the sentence and light grammar

| Setting | Screen | Key | Default | Off |
|---|---|---|---|---|
| Fix it's/its-like pairs by the sentence | Typing, under Pick its or it's by the sentence (`typing.pairs_by_sentence`) | `pairs_by_sentence` | on | off: typed and swiped words, the bar and the spell checker as in 0.1.30 |
| Also das/dass, a/à and the like | Typing, under Fix it's/its-like pairs by the sentence (`typing.pairs_de_fr`) | `pairs_de_fr` | on | off: German and French layouts and the spell checker's answers for German and French text as in 0.1.33 (after 0.1.33; does nothing while the pairs are off) |
| Let the next word fix a swiped pair | Typing, under Also das/dass, a/à and the like (`typing.pairs_word_after`) | `pairs_word_after` | on (after 0.1.33) | off: swiped words as in 0.1.33 (a word the pairs rule changed stays whatever follows) |
| Light grammar fixes | Typing, under Let the next word fix a swiped pair (`typing.light_grammar`) | `light_grammar` | on | off: "alot" stays, no "have" offered, no grammar marks from the spell checker, as in 0.1.30 |

- "Fix it's/its-like pairs by the sentence" and "Light grammar fixes": English layouts and text only; never dimmed. Read by the keyboard with its other settings (`KaonInputMethodService` sets
  `InputLogic.Config.pairsBySentence` / `lightGrammar`) and by the spell checker on each request (`SpellResources`, so it
  applies at once). The spell checker's grammar marks are made only on Android 12 and later, where an app can show one
  (`RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR`); before that its answers are 0.1.30's whatever the switches (0.1.33's for the
  German and French row).
- New keys with nothing to migrate; a user's own choice is kept (`PreferenceCompatibilityTest`). Tested by
  `ContextFixesTest`, `ContextFixesTypingTest`, `SpellGrammarTest`, `PairsOffGoldenTest`, `SpellSentencesOffGoldenTest`,
  `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`.
- "Also das/dass, a/à and the like": German and French layouts and text only, dimmed while the pairs are off. It is read with
  "Fix it's/its-like pairs by the sentence" (`InputLogic.Config.pairsDeFr`, `SpellResources.Settings.deFr`), and only on
  German and French layouts and text (an English layout never reads it); off is 0.1.33, not 0.1.30. Tested by `ContextPairsDeFrTest`,
  `ContextFixesDeFrTypingTest`, `PairsDeFrOffGoldenTest`, `SpellSentencesDeFrOffGoldenTest` and the same settings tests.

## Translation

| Setting | Screen | Key | Default | Off / 0.1.30 |
|---|---|---|---|---|
| Translate button | Translation, On the keyboard (`translation.button`) | `translate_button` | on | off: the toolbar of 0.1.30, no translation bar, the engine never started |

- On: once a language is on the phone (downloaded in Settings, Translation, page `page.translation`, the action
  `translation.languages`), a Translate button joins the end of the toolbar in plain text fields, never in password, email,
  web address, incognito or no-suggestions fields, and not before the first unlock. Without a downloaded language it changes
  nothing, so every phone without one keeps the keyboard of 0.1.30 although the default is on; `TranslateToolbarTest`
  holds both (off, and on without a language). The bar, the download and what is sent: [TRANSLATE.md](TRANSLATE.md).
- The downloaded languages are files, not settings: a settings file neither carries nor removes them. A new key with nothing to
  migrate (`PreferenceCompatibilityTest`). Tested by `TranslateBarTest`, `TranslateToolbarTest`,
  `TranslationModelsControllerTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`.
- The languages (48 since the release after 0.1.37, each with English both ways, each with its download size and the room it
  takes) are not settings but downloads. Settings, Translation lists first the languages the keyboard types (in the order of
  Settings, Languages), then the others by their name in the phone's language (`inSettingsOrder`); a download does not move a
  row. Chinese is listed as "Chinese (Simplified)" and "Chinese (Traditional)", Mozilla's Tagalog model as Filipino. No new
  setting: with no language downloaded the keyboard is still exactly that of 0.1.30.
- A phone updated from 0.1.37 keeps its engine (`translate-engine-1`) and its languages, which translate with nothing
  downloaded; the engine's row offers "Faster language switching: 7.6 MB update" with an Update button (after a confirmation
  with its size). Not a setting: nothing changes until it is tapped (docs/TRANSLATE.md, "Updating from 0.1.37";
  `EngineUpgradeTest`, `TranslationScreenTest`).

## Writing help

| Setting | Screen | Key | Default | Off (as in) |
|---|---|---|---|---|
| Writing help button | Writing help, On the keyboard (`writing.button`) | `writing_help_button` | on | off: the toolbar of 0.1.36, no writing panel, the engine never started |
| Show it before the download | Writing help, On the keyboard (`writing.before_download`) | `writing_button_before_download` | on | off: the button comes with the download, nothing on the toolbar before it (0.1.38) |
| Show what changed | Writing help, On the keyboard (`writing.show_changes`) | `writing_show_changes` | on | off: the suggestion as plain text, no line about a lost detail (0.1.37) |
| Try again button | Writing help, On the keyboard (`writing.try_again`) | `writing_try_again` | on | off: Replace alone beside the suggestion (0.1.37) |
| Check suggestions before showing them | Writing help, On the keyboard (`writing.check_suggestions`) | `writing_check_suggestions` | on | off: the prompt and the cleaning of 0.1.37, every suggestion shown as the model wrote it |
| First when text is selected | Writing help, On the keyboard (`writing.selection_first`) | `writing_selection_first` | on | off: the Writing help button always at the toolbar's end (0.1.37) |

- On: once writing help is on the phone (downloaded in Settings, Writing help, page `page.writing`, the action
  `writing.download`), a Writing help button joins the very end of the toolbar in plain text fields, never in password, email,
  web address, name, address, incognito or no-suggestions fields, and not before the first unlock. Turned off by the user, it
  stays off after an update, before and after the download (`PreferenceCompatibilityTest`); `WritingToolbarTest` holds the
  toolbar of 0.1.36 without the button.
- *Show it before the download* (after 0.1.38): with the button above on, the Writing help button is on the toolbar before
  writing help is on the phone too, on a phone that can run it (Android 9 or later, 64-bit; never where it cannot). A tap opens
  the panel with one calm line, "Writing help proofreads and rewrites your text on this phone. It needs 105.6 MB of files, added
  once in Settings, Writing help. Your text is never sent anywhere." and a Download button: no kind of help is offered, nothing is asked of the engine and
  nothing is downloaded. Download closes the panel and opens Settings, Writing help with the download's confirmation and its
  size; only Download there downloads. The offline edition says Import and opens the same screen. Off: exactly 0.1.38, the
  button only comes with the download (`WritingPanelTest.writingHelpIsOfferedOnlyWhereTheKeyboardMayLearnAndOnlyThenIsTheDiskAsked`,
  `WritingPanelTest.beforeTheDownloadThePanelOffersItAndSendsNothing`, `WritingHelpPanelTest.beforeTheDownloadTheButtonOffersItWithItsSize`).
  The toolbar makes room for it as for any button: labels become icons, then icons narrow, when the row is full. The panel, the download and what is sent: [WRITING_HELP.md](WRITING_HELP.md).
- *Show what changed*: the words the suggestion changed are marked with a light wash of the keyboard's accent, and a line
  under it ("Check before you replace: it leaves out 8, Priya.") names a number, link, email address, emoji or name of the
  text that the suggestion does not have (`WritingDiff`). *Try again button*: ↻ beside Replace asks the model for another
  version of the same suggestion (the instruction in other words, docs/WRITING_HELP.md, "Try again"). *Check suggestions
  before showing them*: the prompt asks to keep the text's language and emoji, and a suggestion that is not a rewrite of the
  text (a translation into English, the model talking as an assistant, a blank to fill in, markup, a run-on; for Shorter, a
  lost number, link, email address, name or emoji) is not shown (docs/WRITING_HELP.md, "What is never shown"); off, the
  prompt and the cleaning are 0.1.37's (`WritingPromptTest.withoutTheChecksThePromptIsAsItFirstCame`,
  `WritingResultTest.withoutTheChecksTheCleaningIsAsItFirstCame`, `WritingHelperTest.withoutTheChecksEverySuggestionIsShown`).
  *First when text is selected*: while text is selected, the Writing help button is the toolbar's first button instead of
  its last. These five only matter with the button above on (their switches rest while it is off), and each one off is
  exactly the panel, prompt and toolbar of 0.1.37 (`WritingPanelTest.withTheSwitchesOffThePanelIsAsItWas`,
  `WritingToolbarTest.withTextSelectedTheButtonComesFirstOnlyWithItsSwitch`).
- The download is files, not a setting: a settings file neither carries nor removes it. New keys with nothing to migrate
  (`PreferenceCompatibilityTest`). Tested by `WritingPanelTest`, `WritingToolbarTest`, `WritingHelpPanelTest` (emulator),
  `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`.

## Stickers

| Setting | Screen | Key | Default | Off / 0.1.37 |
|---|---|---|---|---|
| Stickers tab | Stickers (`stickers.switch`), opened from Typing, under the emoji rows | `stickers` | on | off: the emoji panel of 0.1.37, nothing read, nothing decoded |

- On: once there are stickers on the phone (the sticker pack, downloaded in Settings, Stickers, page `page.stickers`, the
  action `stickers.download`; or your own pictures, the action `stickers.own`), a Stickers tab ends the emoji panel, never in
  password or incognito fields and not before the first unlock. Without any sticker it changes nothing, so every phone without
  one keeps the panel of 0.1.37 although the default is on; `EmojiStickersTest` holds both (off, and on without stickers). The
  tab, the pack, sending and what is sent: [STICKERS.md](STICKERS.md).
- The pack and your stickers are files, not settings: a settings file neither carries nor removes them; the recent stickers are
  forgotten with the recent emoji. A new key with nothing to migrate (`PreferenceCompatibilityTest`). Tested by
  `EmojiStickersTest`, `StickersTest`, `StickerProviderTest`, `StickerInsertTest` (emulator), `PrefControlsRenderTest`,
  `SettingsRegistryTest` and `SettingsIndexTest`.

## While dictating

| Setting | Screen | Key | Default | Off / 0.1.32 |
|---|---|---|---|---|
| Show a stop button while dictating | Voice typing, after Detect the language (`voice.stop_button`) | `voice_stop_button` | on | off: the strip's mic only drawn filled and the mic key's microphone, as in 0.1.32 |
| Keep the screen on while dictating | Voice typing, after Show a stop button (`voice.keep_screen_on`) | `voice_keep_screen_on` | on | off: the keyboard's window never gets `FLAG_KEEP_SCREEN_ON`, as in 0.1.32 |
| Keep what I said if dictation is interrupted | Voice typing, after Keep the screen on (`voice.keep_interrupted`) | `voice_keep_interrupted` | on | off: the screen going off, the keyboard hiding or the field finishing cancels the dictation and throws away what was heard, as in 0.1.32 |

- What each does, the limits (3 minutes of screen at most per dictation; words kept in memory 5 minutes, written by
  themselves only into the very same untouched field, otherwise offered as "Insert what you said" in the same app and user,
  never in password, incognito or no-suggestions fields nor over the lock screen; words from such a private field are never
  offered and never learned) and what only a phone can confirm:
  [VOICE.md](VOICE.md), "While dictating". The screen is kept on with a window flag,
  never a wake lock; the background page's "No wake locks" sentence says so (`ui_bg_never_wake_lock`).
- Shown only where voice typing is offered (`Available.VOICE_ADDON`, like the other voice rows). New keys with nothing to
  migrate (`PreferenceCompatibilityTest`, map `voice0132`). Tested by `StopButtonTest`, `VoiceWhileDictatingServiceTest`,
  `DictationControllerTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsIndexTest`.

## Words as you speak and the more accurate voice

| Setting | Screen | Key | Default | Off / 0.1.36 |
|---|---|---|---|---|
| Show words as I speak | Voice typing, right after Show words while you speak (`voice.live_in_text`) | `voice_live_in_text` | on | off: the words heard so far are on the suggestion strip only, made the way 0.1.36 makes them, and nothing is written into the field before the final text |
| More accurate voice | Voice typing, More voice options (`voice.accurate`, a button, not a preference; group `voice_more`) | none | not downloaded | not downloaded or removed: the base model, as in 0.1.36 |

- *Show words as I speak* needs *Show words while you speak* (it is dimmed while that is off). On, the words heard so far are
  underlined composing text in the field, where the final text will go, about every second of new speech and never during
  silence; the final, tidied text replaces them. In incognito and no-suggestion fields they stay on the strip. Typing, another
  field, the keyboard hiding, a cancel or a dictation that hears nothing take them out again, leaving the field as it was.
  What it costs, how it works and its limits: [VOICE.md](VOICE.md), "Words as you speak".
- *More accurate voice* is an optional download of about 181 MB (Whisper small, MIT), offered once the speech model is on the
  phone, from the release `voice-models-2` its catalog (`app/voicemodels.tsv`) names. Until that release is published the tap
  says it is not available yet. Its file is not a setting: a settings file neither carries nor removes it. Removing the speech
  model removes it too. [VOICE.md](VOICE.md), "More accurate voice".
- Shown only where voice typing is offered (`Available.VOICE_ADDON`). A new key with nothing to migrate
  (`PreferenceCompatibilityTest`, map `voiceLive0136`). Tested by `LiveTextSessionTest`, `DictationControllerTest`,
  `InputLogicDictationPreviewTest`, `VoiceWhileDictatingServiceTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and
  `SettingsIndexTest`.

## Voice packs

| Setting | Screen | Key | Default | Off / 0.1.38 |
|---|---|---|---|---|
| Use voice packs | Voice typing, More voice options, before Dictation (`voice.packs`; group `voice_more`) | `voice_packs` | on | off: no pack is offered, looked at or loaded; every language is dictated with the Whisper model (base, or the more accurate one), exactly as in 0.1.38 |

- On: a language with its voice pack on the phone (TinyASR, Apache-2.0) is dictated with it; every other language, and
  detecting the language while the speech model is on the phone, with the Whisper model as before. A pack works alone: with
  only packs, the mic needs no speech model for their languages, and detecting the language uses the layout's pack.
- The screen (after 0.1.39, presentation only: the key, its default and what it does are unchanged): one card, *Voice typing
  for your languages* (`voice.languages`), says what is on the phone and offers one recommended download with its size, the
  pack where a language has one and the speech model for the others, shared files counted once (*Detect the language* adds
  nothing, as in 0.1.39: with a pack for every language it is ready without the speech model); ready, it says so with **Manage**. Everything else is under *More voice options* (group `voice_more`, closed; a search
  for "more accurate voice", "voice pack" or "speech model" opens it): the speech model (`voice.speech_model`), one row per pack
  that serves one of the user's languages (its size and Download, progress, Remove, or "not available yet" while its release
  `speech-packs-1` is not published), the more accurate voice, one calm line naming the languages without a pack ("Welsh: no
  voice pack, voice typing uses the speech model.") and the switch. A pack is offered with or without the speech model; it is
  never fetched by itself. Removing the speech model leaves the packs; each pack has its own row in What's downloaded, and the
  engine goes with the last pack.
- The mic's setup screen, with the switch on, reads the same way: "Voice typing for Hindi, Hinglish needs about 47 MB of files,
  added once", one **Download (47 MB)** for all of it, and "Speech model instead (57 MB)" as a quiet second choice when packs cover
  every language. Off: the speech model's step of 0.1.38. [VOICE.md](VOICE.md), "Voice packs".
- Which pack and code a dictation uses follows the layout: Serbian's Latin layout gets TinyASR's Latin Serbian, its Cyrillic
  layout Cyrillic; the Traditional Chinese layout stays on the speech model (Traditional characters were not measured); the
  card names such a language with its script ("Serbian (Latin)"). The setup screen's last step says where the packs are when one
  would serve a language of the user's; nothing is downloaded from there.
- The default is on, yet nothing changes on a phone until a pack is downloaded on a tap: a phone updated from 0.1.38 keeps
  dictating with its base or more accurate model and fetches nothing (`VoicePacksTest.aPhoneWithItsSpeechModelsKeepsUsingThemWithNothingFetched`);
  off is exactly 0.1.38 (`VoicePacksTest.offIsExactly0138`: the switch is read and nothing else, Whisper loads as before).
- The packs are files, not settings: a settings file neither carries nor removes them. The offline edition imports them from
  picked files (the card's button is the edition's **Import files**, and the card names the release and files to pick). A new key with nothing to migrate (`PreferenceCompatibilityTest`, map
  `voicePacks0138`). Tested by `VoicePacksTest`, `TinyAsrContextTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and
  `SettingsIndexTest`. Which language uses which engine, and the measurements behind it: [VOICE.md](VOICE.md), "Voice packs".

## Your own layouts (no setting)

Settings, Languages, **Your own layouts** (`Route.CUSTOM_LAYOUTS`, `ui/screens/CustomLayoutsScreen.kt`): the layout editor,
docs/MULTILANGUAGE.md, "Your own layouts". It adds **no preference**: the layouts are files in `files/layouts/`, so there is no
default to turn off and with no layout of the user's own the keyboard is that of 0.1.33. A saved layout is listed among the
languages (its id `<base>_custom<N>` goes into `enabled_layouts` and `current_layout` like any layout's, and into the copy kept
for before the first unlock, where it reads as its base). Registry lines: the page `page.custom_layouts` and the actions
`layouteditor.new` and `layouteditor.import` (`registry/LayoutEditorEntries.kt`; the page's synonyms, which cover both
actions, in `strings_search_layout_editor.xml`); Languages links to the page. The settings file carries a custom layout's id but not the
layout: a restore keeps the id only on a phone that has that layout (the known layouts are the built-in ones and the user's
own). Tests: `CustomLayoutsScreenTest`, `PrefControlsRenderTest`, `SettingsRegistryTest`, `SettingsIndexTest`.

## Catch slips when typing quickly

| Setting | Screen | Key | Default | Off / 0.1.33 |
|---|---|---|---|---|
| Catch slips when typing quickly | Typing, under Use where you tap to correct words (`typing.strong_correct`); dimmed while Auto-correct or Use where you tap is off | `strong_correction` | on | off: every word is corrected exactly as in 0.1.33 |

- What it adds, how it was chosen and measured, and its limits: [AUTOCORRECT.md](AUTOCORRECT.md), "Catch slips when typing
  quickly". It only adds corrections where the rules of 0.1.33 make none; nothing is stored. It works from where the letters
  were tapped, so it does nothing while Use where you tap is off (the switch is then dimmed and keeps its own value).
- The missed space is put back only in English, French, Spanish, Italian and Portuguese. The summary says "English and
  four Romance languages": naming French there would put this switch above the French layout when searching "french".
- A new key with nothing to migrate (`PreferenceCompatibilityTest`, map `strong0133`). Off is checked against outputs
  recorded from tag v0.1.33 (`StrongCorrectionOffGoldenTest`); tested by `StrongCorrectionTest` (prediction),
  `StrongCorrectionTypingTest`, `StrongCorrectionReviewTest`, `PrefControlsRenderTest`, `SettingsRegistryTest` and
  `SettingsSearchScenarioTest` (it is found by its own words and takes no other setting's first place in search).

## More slips caught when typing in a hurry

| Setting | Screen | Key | Default | Off / 0.1.39 |
|---|---|---|---|---|
| More slips caught when typing in a hurry | Typing, under Catch slips when typing quickly (`typing.hurried_correct`); dimmed while Auto-correct or Use where you tap is off | `hurried_correction` | on | off: every word is corrected exactly as in 0.1.39 |

- What it adds, how it was chosen and measured, and its limits: [AUTOCORRECT.md](AUTOCORRECT.md), "Hurried typing". It only
  adds corrections where the rules of 0.1.39 make none, for a word that is no word, when where its letters were tapped makes
  the correction likely; nothing is stored. It works from where the letters were tapped, so it does nothing while Use where
  you tap is off (the switch is then dimmed and keeps its own value). It does not depend on Catch slips when typing quickly.
- A new key with nothing to migrate (`PreferenceCompatibilityTest`, map `hurried0139`). Off is checked against outputs
  recorded from v0.1.39 (`HurriedCorrectionOffGoldenTest`); tested by `HurriedCorrectionTest` (prediction),
  `StrongCorrectionReviewTest` (on, with Catch slips, must end as 0.1.33 for every sentence a review found),
  `PrefControlsRenderTest`, `SettingsRegistryTest` and `SettingsSearchScenarioTest` (it is found by its own words and takes
  no other setting's first place in search).

## Downloads (no setting)

The language packs, the translation engine and the What's downloaded list (docs/MULTILANGUAGE.md, "Language packs";
docs/TRANSLATE.md, "The engine is a download"; docs/UPDATES.md, "What's downloaded") add **no setting**: nothing downloads
without a tap, so there is no default to turn off. What is on the phone is files in `no_backup/`, not preferences: a settings
file neither carries nor removes them, and no key was added (`PreferenceCompatibilityTest`, `SettingsRegistryTest` unchanged).
A language added after 0.1.30 is switched on in `enabled_layouts` only once its pack is on the phone; a layout switched on in
0.1.31 or 0.1.32 stays on after the update and shows "Get everything for Bengali" for its pack in Settings, Languages. After
0.1.39 each layout in use there has one line for all its language's downloads (its pack, its "Better suggestions" model, its
emoji in the language): "Get everything for Hindi, 3.2 MB" or "Ready, 3.2 MB on this phone", and **Choose** for each part with
Download or Delete ([MULTILANGUAGE.md](MULTILANGUAGE.md), "Downloads per language"). No setting was added.

The "Better suggestions" downloads (docs/PREDICTION_PACKS.md) add no setting either: Settings, Typing has a section
"Better suggestions" (registry action `typing.better_suggestions`, after "Smart punctuation") with one row per language of
an enabled layout that has a model in `assets/predictionpacks.tsv` (Download after a confirmation, Cancel, Delete; failed and
not-yet-published states as for the language packs), and What's downloaded lists each model with Delete. Without a model on
the phone the keyboard suggests exactly as 0.1.33 (`NoModelGoldenTest` compares the engine with 0.1.33's answers,
`PredictionPackOffTest` the whole typing path). With one, the model is used for that language's next words and completions;
deleting it is the way back.

The "Emoji in your languages" downloads (docs/EMOJI.md) add no setting either: Settings, Typing has a section "Emoji in your
languages" (registry action `typing.emoji_languages`, after the emoji settings) with one card per language of an enabled layout
that has lists in `assets/emojipacks.tsv` (the same rows, dialogs and states as "Better suggestions"), and What's downloaded
lists each with Delete. "Suggest emoji" off still turns every emoji suggestion off, "Fewer emoji suggestions" brings back the
rules of 0.1.6 for every language, and "Emoji names in your language" off keeps Korean's search in English. Without a download
the keyboard is exactly 0.1.37 (`EmojiLanguagesTest`).
