# Big screens, foldables and the space bar

## Keyboard width on big screens

Setting "Keyboard width on big screens" (Appearance > Size and position, key `big_screen_width`): **Full**, **Comfortable**
(default), **Left**, **Right**. The settings screen shows a small live sketch of the choice.

**Full is the keyboard exactly as it has always been on a big screen**: edge to edge, a 52 dp row (no boost). The other three are
the new, narrower choices. The empty areas beside a narrower keyboard are part of the keyboard's window: a touch there does not
reach the app underneath (Android gives a keyboard one window; this is also said in the setting's description). Choose Full to
get the whole width back.

A window is a big screen when it is at least 600 dp wide **and** the display's smallest side is at least 600 dp
(`BigScreen.isBig`). A phone turned sideways is wide but short and keeps its full width. Nothing depends on a device name:
the decision is made from the real width at every measure, so unfolding, folding, rotating and resizing a window just give
another answer. The input view is also rebuilt on those changes (`ViewRecreationTest`), and the shift state is carried over.

- Comfortable: at most 600 dp wide, centred. Left/Right: at most 520 dp, against that edge (for a thumb).
- The suggestion strip and the keys are in one column (`BigScreenFrame`), so they line up. Previews and long-press popups are
  positioned from the keys, so they follow.
- With Comfortable, Left and Right the row height grows with the width (`BigScreen.rowBoost`: (width / 480 dp)^0.6, at most
  x1.25) so that keys stay close to as wide as they are tall. Full has no boost (1.0), as before. The usual "at most half the
  screen height" cap still applies.
- The system back gesture is kept off an edge of the keys only where that edge is the window's edge (Full: both; Left: left;
  Right: right; Comfortable: none). On a phone, as before, both.
- One-handed mode on a big screen puts the keyboard on its side (Left/Right width, whatever Comfortable was chosen); the
  view's own one-handed squeeze (80 % of that) and its exit button stay. With Full width one-handed mode is as on a phone.
- A split keyboard is the next section. A floating keyboard is still out of scope (idea: a draggable floating keyboard for tablets).

### Key sizes (dp), `BigScreenTest.keySizesInDp`

One row of ten keys, gaps 5 dp, row height 52 dp x boost, keys 5 dp smaller each way than their slot.

| window | width setting | keyboard width | row height (boost) | key w x h | w / h |
|---|---|---|---|---|---|
| cover screen, about 411 | any | 411 | 52 (1.00) | 35.6 x 47 | 0.76 |
| phone sideways, 900 x 411 | any | 900 | 52 (1.00) | 85 x 47 | 1.81 |
| unfolded portrait, about 840 | Comfortable | 600 | 59.4 (1.14) | 54.5 x 54.4 | 1.00 |
| unfolded portrait | Left / Right | 520 | 54.5 (1.05) | 46.5 x 49.5 | 0.94 |
| unfolded portrait | Full | 840 | 52 (1.00) | 78.5 x 47 | 1.67 |
| unfolded landscape, about 900 | Comfortable | 600 | 59.4 (1.14) | 54.5 x 54.4 | 1.00 |
| unfolded landscape | Full | 900 | 52 (1.00) | 84.5 x 47 | 1.80 |

(Before this version the unfolded screen always used Full with a 52 dp row: keys 78.5 x 47 dp, a ratio of 1.67: that is what Full is now. Comfortable is the new default from 600 dp smallest width.) The
exact window widths of the foldable depend on the device and on the navigation bar; they must be checked on the real phone.

## Split keyboard

Setting "Split keyboard" (Appearance, key `split_keyboard`): **Automatic** (default), **Always on big screens**, **Off**.
**Off is the keyboard as it was before the split keyboard** (`Off018BaselineTest` compares Off with the key rectangles
recorded on the tree just before it, commit a6e3e91, for six pages, three screens and one-handed mode off and on; on phones
and cover screens, 360 to 411 dp and a phone held sideways, it checks Automatic and Always on big screens too). A second switch, "Repeat the middle keys" (`split_repeat_middle`, on by
default), puts G and V (on QWERTY) on both halves. The settings screen shows a small sketch of the choice.

### What other keyboards do (research, December 2026)

- **Gboard** shipped a split layout for foldables in 2022 and for tablets in 2023. It is turned on and off with a button in
  the toolbar above the keys. The halves sit at the two edges with an empty middle, and one long space bar crosses the gap.
  The keys that the middle line cuts through are on both halves ("Split layout to include duplicated keys", Preferences >
  Layout, on by default; when it is off they go to the left half). Google's Pixel Tablet help says split is "particularly
  advantageous in landscape".
  Sources:
  [Android Central, foldables](https://www.androidcentral.com/apps-software/gboard-split-keyboard-layout-for-foldable-phones-and-tablets),
  [Android Central, tablets](https://www.androidcentral.com/apps-software/gboard-split-keyboard-tablets),
  [SamMobile](https://sammobile.com/news/gboard-split-keyboard-foldables-tablets),
  [Android Authority](https://androidauthority.com/gboard-split-keyboard-layout-3140104),
  [9to5Google, 2022](https://9to5google.com/2022/05/25/gboard-split-keyboard-foldables/),
  [9to5Google, 2023](https://9to5google.com/2023/05/14/gboard-split-keyboard-tablets/),
  [Digital Trends, Gboard v Samsung on the Z Fold 3](https://digitaltrends.com/mobile/google-gboard-vs-samsung-keyboard-split-screen-galaxy-z-fold-3),
  [Pixel Tablet help](https://support.google.com/googlepixeltablet/answer/13555948).
- **Samsung Keyboard** is split by default the first time it is used on the Galaxy Z Fold's inner screen. It has a wide gap, keeps the stagger of the rows, and gives each half its own space bar. The mode is changed
  under Keyboard settings > Style and layout > Modes (Standard, One-handed, Split, Floating) or from the toolbar. Samsung's US
  page says split mode is for landscape and for wider devices such as tablets or the Z Fold.
  Sources:
  [Samsung UK](https://www.samsung.com/uk/support/mobile-devices/how-to-change-the-split-keyboard-on-my-galaxy/),
  [Samsung US](https://www.samsung.com/us/support/answer/ANS10001592),
  [Samsung community, Fold keyboard modes](https://eu.community.samsung.com/t5/community-newsroom/change-the-keyboard-mode-on-your-galaxy-fold/ba-p/4655037).
  The pages were read through search summaries because samsung.com could not be fetched from the build machine.
- **Microsoft SwiftKey** has the modes Full, One-handed, Float, Thumb (its split mode) and, on tablets, a wider layout. Thumb
  is for "larger devices or landscape", and the user picks it from the toolbar's Modes.
  Source: [SwiftKey support](https://support.microsoft.com/topic/how-to-use-the-microsoft-swiftkey-keyboard-224dcf29-0401-4c82-b6dc-e303b44e28ca).
- **iPad** (for comparison): its split keyboard has hidden keys. Typing where Y, H and B would be on the left half types them,
  and the same for T, G and V on the right half. This is the duplicate idea again, without drawing the duplicates.
  Source: [TapSmart](https://www.tapsmart.com/tips-and-tricks/ios-10-hidden-keys-ipad-split-keyboard/?amp=1).
- **Studies.**
  - Trudeau et al., "Tablet keyboard configuration affects performance, discomfort and task difficulty for thumb typing in a
    two-handed grip", PLoS ONE 2013, [doi:10.1371/journal.pone.0067525](https://dx.doi.org/10.1371%2Fjournal.pone.0067525).
    With 12 tablet owners, a split layout cut thumb reach and discomfort (2.76 v 4.56) but was a little slower than they were
    used to (113 v 127 characters a minute).
  - Oulasvirta et al., KALQ (CHI 2013, [Max Planck news](https://www.mpg.de/7104427/kalq_keyboard)), an optimised split
    layout, reached 37 words a minute only after long training.

  So Kaon keeps QWERTY (and every other layout) in two halves rather than inventing a new layout.
- **Android's guidance.**
  - Window size classes are made from the window's size in dp, never from the device type
    ([Use window size classes](https://developer.android.com/develop/ui/views/layout/use-window-size-classes)).
    By width: compact under 600, medium 600 to 839, expanded from 840. By height: compact under 480, medium under 900,
    expanded from 900.
  - Jetpack WindowManager reports postures through `FoldingFeature`: tabletop is HALF_OPENED with a horizontal hinge, book is
    HALF_OPENED with a vertical one
    ([foldable postures](https://developer.android.com/guide/topics/large-screens/foldable-postures-and-states),
    [make your app fold aware](https://developer.android.com/develop/ui/compose/layouts/adaptive/foldables/make-your-app-fold-aware),
    [the WindowManager codelab](https://developer.android.com/codelabs/android-window-manager-dual-screen-foldables)).
  - No guidance aimed at keyboards (IMEs) was found. A keyboard is an app window like any other here.

### When it splits (`SplitDecision`)

Only from the keyboard window's width and height and the display's smallest side, in dp. A device name is never used. The
same numbers come back after every fold, unfold, rotation and resize, so the answer follows them.

- Never on a phone. The width class must be medium or wider and the screen must be big (`BigScreen.isBig`: at least 600 dp
  wide and a smallest side of at least 600 dp). A phone turned sideways is wide but short, so it stays whole.
- **Automatic:** splits a big screen held sideways (width at least height). A big screen held upright splits only when it is
  near square, at most 1.3 times taller than wide. That is the unfolded inner screen of a book-style foldable (about 1.0 to
  1.2), not a tablet held upright (1.4 to 1.6, which stays whole). If the height is not known, Automatic does not split.
  **Automatic never sets aside a choice the user made:** while one-handed mode is on, or "Keyboard width on big screens" is
  Left, Right or Full (anything but the default Comfortable), the keyboard stays whole and that choice applies as in 0.1.8.
  Someone who upgrades with one of those set sees the keyboard they had.
- **Always on big screens:** every big screen, in both orientations, whatever one-handed mode and the width say (they are set
  aside while it is split). **Off:** never.

Why the unfolded screen splits upright too: it is held like a book, with a thumb at each side and both hands on the device.
A whole 600 dp keyboard there leaves the middle keys out of both thumbs' reach. Samsung Keyboard splits
there by default for that reason. A tablet held upright is usually rested or held from below, and typing on it is
two-handed with fingers, so it keeps the comfortable centred keyboard.

Postures (tabletop, book) are not used. Reading them needs a new library (Jetpack WindowManager) and a callback stream
while the keyboard is shown, for little gain: the half-open phone gives the same window size as the open one.

| window (dp) | Automatic | Automatic, with one-handed mode on or a Left, Right or Full width | Always on big screens | Off |
|---|---|---|---|---|
| cover screen, about 411 x 891 | whole | whole | whole | whole |
| phone sideways, 891 x 411 | whole | whole | whole | whole |
| unfolded, upright, about 690 x 829 | **split** | whole | split | whole |
| unfolded, sideways, about 841 x 701 | **split** | whole | split | whole |
| tablet upright, 800 x 1280 | whole | whole | split | whole |
| tablet sideways, 1280 x 800 | **split** | whole | split | whole |

The settings screen decides "does it split on this screen" from the whole display (its largest window, less the system bars
and the cutout: `WindowManager.maximumWindowMetrics`), not from the settings' own window, so in split-screen or a small
window it still says what the keyboard really does there (`splitHere`).

### Shape (`SplitLayouts`, `KeyboardGeometry.layoutSplit`)

- Each row is cut at its middle. Every key keeps the place it has on the whole keyboard, counted in key widths, so each half
  is a piece of the whole keyboard: the stagger of the rows is kept, and the right half is the right part of the keyboard
  moved to the right edge.
- **A key that the middle cuts in two** (G and V on QWERTY): with "Repeat the middle keys" on, it is on both halves, as
  Gboard does. With it off, the key goes to the side that holds more of it; on a tie, to the side the script starts from
  (left, or right for Arabic and Hebrew).
- **The space bar** is cut into two space keys, as Samsung does, so each thumb has one, on every page: the keys before the
  bar stay on the left half, the keys after it on the right, and the bar fills the rest of each half. When the small keys
  beside it (symbols, globe, mic, emoji, comma, `@`, `.com`, period, enter) would leave a piece narrower than one key, as
  in an email or URL field with the globe and mic keys, they are narrowed together on that half (they keep their order and
  side, and never get narrower than 0.6 of a key) rather than the bar being dropped from a half. The language's name is
  drawn on one piece only: the larger one (on a tie, the one on the side where the script starts).
- Other keys (shift, delete, the symbols key, enter) stay where they are, on their own side.
- Each half is at most 300 dp wide, about the reach of a thumb from the edge it holds. The gap between the halves is at least
  48 dp, and wider on most screens. Every row uses one key width (the widest half fills its 300 dp), and the rows are as
  tall as on the 600 dp centred keyboard, so the keys are about the same size as Comfortable's. The key-height setting
  scales them as before.
- **The middle is empty and calm:** nothing is drawn there. A thumb that lands a little past the last key of a half still
  types it, up to half a key and never more than a third of the gap. The rest of the gap ignores touches.
- The suggestion bar stays across the top, over the whole width.
- Split pages: the letters of every language (with or without the number row, the voice key or the emoji key) and both
  symbols pages. **Number and phone pads stay whole**, planned as Comfortable and centred, whatever the width setting says
  (a Left, Right or Full width is set aside on a screen that splits, so the pads do not jump to one side or stretch between
  pages). They are short pads typed with a finger, and cutting a 3-column pad into halves would only scatter it. The **emoji panel** spans the full width
  while the keys are split.
- **One-handed mode** is set aside on a screen that splits, because the two halves are already under the two thumbs; the
  number pads shown whole there are centred too, so the keyboard does not jump to one side between pages. It applies
  again as soon as the keyboard is whole (cover screen, Off). Automatic does not split while it is on (above), so it is set
  aside only with Always on big screens.
- **The settings on a screen that splits** (`splitHere`, in Appearance):
  - **Automatic:** the one-handed switch, its side picker and "Keyboard width on big screens" stay usable. Their summaries
    say, in plain words, that the keyboard is split on this screen and that turning one-handed mode on (or choosing Left,
    Right or Full) keeps it whole, so it can be placed. Once one is chosen the keyboard is whole there and the usual
    summaries come back.
  - **Always on big screens:** they have no effect on the letters there, so they are dimmed and do nothing, and each says
    why (the halves are already under the thumbs; the halves go to the edges and number pads stay in the middle) and that
    Automatic or Off lets them apply on this screen. One-handed mode still applies on the cover screen.
- **TalkBack** reads every key on screen, both copies included, in reading order (the left half's row, then the right
  half's). The right-hand copy of a key on both halves says so ("G, right half", "Space, right half"). Both copies stay in
  the reading order and under the finger in explore by touch, so a TalkBack user finds the key under either thumb and
  the tree matches the screen; dropping the copy from the order would make it a key that can be touched but not reached
  by swiping, which is worse.

### Gestures on a split keyboard

- **Swipe typing** works within a half and across the gap. The stroke's points are mapped back onto the whole keyboard
  (`KeyboardGeometry.toUnsplitX`): in each row the right half moves back by its row's shift, and the gap closes up to a
  narrow band where the halves meet. The key on each side of the band (each copy of a repeated key) is squeezed to make
  room for it. So a stroke that changes rows while it crosses the gap becomes a steep slant, not a jump. Between the
  centres of two rows the two rows' mappings are blended by height, so a straight vertical stroke on a half stays a
  continuous line where rows of different widths (Bulgarian BDS: 10, 11 and 11 keys) meet, slanting by at most the
  rows' offset over one row's height. The decoders, geometric and neural, are given the letter keys once each, where
  they are on the whole keyboard, so they see the geometry they know. `SplitKeyboardGestureTest` swipes twelve words across
  and within the halves on the real view and gets the same word as on the whole keyboard; that test runs the **geometric**
  decoder (`SwipeEngine.geometricOnly()`), not the neural model, which is not loaded in JVM tests. The neural model on a
  split keyboard is only exercised by the emulator smoke run (strokes, not checked words).
- **Flick up words, the long flick, swipe left to delete, the backspace slide, long-press menus, key previews, and the space
  bar's trackpad** work on both halves and on both copies of a repeated key. They are measured from the key the finger
  started on, which is where it is drawn.
- **Swipe down** types the symbol under the key on the whole keyboard, from both copies of a repeated key: the symbol is
  found from the key's place on the whole page (`KeyboardView.wholeLayout` and `stableKeyId`), not on the split page,
  whose rows are wider. Anything else that gives a key a meaning (flick words, long-press menus, previews, TalkBack) reads
  it from the key itself, which is the same on both copies.

### For data kept per geometry

`KeyboardView.geometryVariant` is `kind.hash`: kind is `full`, `split` or `split-repeat`, hash is 8 hex digits of the keys
as drawn (each key's type, text and width, row by row). It changes whenever the key set or its arrangement changes (number
row on or off, the keys of a password, email or URL field, the mic, emoji or globe key, split or not, repeated middle keys
or not) and is the same for the same page and geometry across rebuilds, recreation and processes; it does not change with
the keyboard's size or place (height, one-handed side, width on a big screen). A password field shows the number row, so
it has the number row page's variant. The variant does not name the layout: key the data by the layout's id and the
variant together. Key types are hashed by name, so adding a key type changes no variant; `SplitKeyboardTest` pins a few
known variants so that an accidental change to the hash fails.
`KeyboardView.touchKeyId(index)` is one id per physical key on screen: the key's index on the whole page for a key drawn
once and for the left copy or piece; for the right copy of a repeated key or the right piece of the space bar, the number
of keys on the whole page plus that index. On a whole keyboard it is the key's index. It is stable for the same key while
the variant is the same. `KeyboardView.stableKeyId(index)` is the index on the whole page for both copies: use it for what
a key means, and `touchKeyId` with the variant for how it is pressed. "Learn how you type" does exactly that: its profile
is `layout|variant|wNNN` and each copy of a repeated key learns on its own (see [LEARNING_STYLE.md](LEARNING_STYLE.md)).

### Limits

- The backspace slide counts key steps by distance. A slide from the right half into the gap counts the gap's width too.
- The swipe mapping squeezes the keys next to the middle a little (the centre of every key still lands on that key). A
  stroke that dwells in the gap reads as a stroke over the middle of the keyboard. A vertical stroke on a half slants a
  little over the whole keyboard where rows of different widths meet (it no longer jumps).
- On the space bar's row the small keys beside the bar may be narrowed (see above), so on that row they are not exactly
  where they are on the whole keyboard; no letter is on that row.
- A long-press menu stays over its own half and the gap, never over the other half's keys: it is moved inwards from the
  key, and if it is wider than the half and the gap together it takes more rows of the same cells (the cells keep their
  size, so the letters stay as readable). At 600 dp, e's and o's menus sit partly over the gap.
- Postures are not used (see above). A half-open tabletop phone splits or not by its window size, like the open one.
- The 1.3 near-square limit and the 300 dp half come from published screen sizes and thumb reach. They must be checked on
  the owner's phone.

## Space bar

Shows the language's own name ("English", "Deutsch", "हिन्दी"), one line, centred, in a calm colour that is blended from the
key's own text colour towards its fill only as far as needed for a contrast of 4.5:1 (the layout part: 3:1), in every theme
(`SpaceBarTextTest` checks all six). When two enabled layouts share a language, the layout follows small and lighter
("English · Dvorak", no brackets); the screen reader always hears "Space, English, QWERTY layout". Too long: the name is cut
with an ellipsis, the layout keeps up to half the width, and if nothing fits nothing is drawn (`SpaceLabel.fitBoth`).
"Full name on the space bar" (`space_bar_full_name`) brings back the older "English (QWERTY)".

There is no swipe along the space bar and no arrows or slide animation on it: a tap types a space, a slow drag is the trackpad, and
the globe key changes language, as in every earlier version. With only one enabled layout there is no globe key (its width goes
to the space bar) and the space bar has no name, as on other keyboards; "Globe key and language name with one layout"
(`one_language_globe`, off by default) brings both back as in 0.1.6. Appearance:

| case | space bar |
|---|---|
| one layout | blank (with `one_language_globe` on: `English`) |
| two languages (English, Deutsch) | `English` / `Deutsch` |
| two layouts of one language | `English · QWERTY`, `English · Dvorak` (layout smaller and lighter) |
| long name on a narrow bar | `Bahasa Indon…`, the layout part kept: `Bahasa… · Dvorak` |
