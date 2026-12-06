# Settings: search, groups and the background page

This page is for people who change the settings app. The user-facing wording lives in `app/src/main/res/values/strings_*.xml`.

## One list of settings: `SettingsRegistry`

`app/src/main/kotlin/io/github/namanwtf/kaon/ui/state/SettingsRegistry.kt` lists every setting once (id, screen, title,
description, synonyms, the stored preference it edits). Settings search is built from it, and tests hold it against the code:

| Test | What it catches |
|---|---|
| `PrefControlCoverageTest` | a key in `KaonPrefs.Keys.ALL` (or in `UiPrefs`) with no registry entry, or an entry for a key that does not exist |
| `PrefControlsRenderTest` | an entry whose control (or heading) is not on its screen; a switch or slider on a screen that has no entry |
| `SettingsRegistryTest` | duplicate ids, missing or empty texts, synonym lists that are not clean lower case, a screen without a page entry, two rows of one screen with the same text, a row revealed by a switch on another screen |
| `PreferenceCompatibilityTest` | any stored key or default of 0.1.5 that changed or disappeared |

### Adding a setting

1. Build the row on its screen (`PrefSwitchRow`, `SliderRow`, `SwitchRow`, `ActionRow`). The row's title is its anchor: nothing else to
   add to the row.
2. Add one line to the block of its screen in `SettingsRegistry`:
   `setting("area.name", Route.APPEARANCE, R.string.ui_title, R.string.ui_summary, R.string.ui_kw_name, KaonPrefs.Keys.NAME)`.
   Options: `revealedBy` (the row only exists while a switch is on), `group` (it sits in a collapsible group), `requires` (not on
   every phone), `anchor` (scroll to a heading instead of the title), `searchable = false`.
3. Add the synonyms to `strings_search.xml` (`ui_kw_name`, comma separated, lower case) inside the block of your screen.

If you forget step 2, `PrefControlCoverageTest` and `PrefControlsRenderTest` fail and say which key or row is missing.

### How search works

- The index is built the first time the Search screen opens, off the main thread (`SearchIndexSource`); nothing runs when the
  settings start. It holds the registry plus one item per language layout (so "french" finds the language list).
- Matching (`SettingsIndex`) ignores case and accents. Every typed word must match. Bands: title above description above
  synonym; inside a band, a match at the start beats one at a word start beats one inside a word. A word may be typed half way
  (`vib`), and from four letters up one wrong letter still matches. Ties: shorter title, then registry order.
- Tapping a result pushes the screen and sets a "show this row" request (`SettingFocus`, saved with the navigation, withdrawn
  after four seconds). The row whose title equals the request scrolls into view, glows for about two seconds, and TalkBack says
  "Showing ...". A result for a row that is hidden by a switch that is off points at that switch. A result inside a collapsible
  group opens the group first. The search text is kept while you look at a result, so Back returns to the same results.
- It works offline and reads nothing but Kaon's own strings.

## Collapsible groups: `DisclosureGroup`

A card with a title, a summary and an arrow that folds the settings under it. What the user chose is stored in `UiPrefs`
(`group_open_<id>`), so it is the same next time and after a fold or unfold. **A group that holds a setting that already existed
starts open** (`defaultOpen = true`): the owner's rule for 0.1.6 is that nothing is hidden by default. Only brand-new settings may
sit in a group that starts closed. Groups today: `typing_fine_tuning` (long-press delay), `gestures_advanced` (swipe left to
delete words with its undo, hold a key to move the cursor; its summary says how many of the two are on).

## "What Kaon does in the background"

Settings, Privacy, `BackgroundScreen`. Every list on it comes from `BackgroundFacts`, and `BackgroundFactsTest` holds the lists
against reality:

- the permissions of the merged manifest equal `BackgroundFacts.permissions` (and the manifest file says the same);
- every service, receiver, provider and activity Android knows about is in `BackgroundFacts.components` and the other way round;
  the keyboard service needs `BIND_INPUT_METHOD`; the start-up provider runs only the profile installer; the speed-up receiver
  needs `DUMP` and listens for nothing at boot; `allowBackup` is off;
- the hosts shown equal the updater's `HostPolicy.GITHUB`;
- no shipped source (comments removed) matches the patterns behind each "Kaon does not ..." sentence (alarms and jobs, wake locks,
  clipboard, notifications, accessibility, boot, own services, analytics); the only receiver registered while running is the one
  waiting for an install result (`ApkInstaller.kt`); (that the keyboard has no network code is pinned by `NetworkIsolationTest` in `:updater` and by `tools/privacy_check.py`);
- the Kaon Voice add-on asks for the microphone and nothing else; learned words are in `files/learned`.

If you add a feature that does any of those things, a test fails on purpose: change the feature, or change the page and the fact
list together, so the page stays true.
