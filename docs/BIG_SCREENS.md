# Big screens, foldables and the space bar

## Keyboard width on big screens

Setting "Keyboard width on big screens" (Appearance > Size and position, key `big_screen_width`): **Full**, **Comfortable**
(default), **Left**, **Right**. The settings screen shows a small live sketch of the choice.

**Full is the keyboard exactly as it has always been on a big screen**: edge to edge, a 52 dp row (no boost). The other three are
the new, narrower choices. The empty areas beside a narrower keyboard are part of the keyboard's window: a touch there does not
reach the app underneath (Android gives a keyboard one window; this is also said in the setting's description). Choose Full to
get the whole width back.

For the width, a window is a big screen when it is at least 600 dp wide **and** the display's smallest side is at least
600 dp (`BigScreen.isBig`). (The split keyboard decides from the screen's shape instead, so that a raised display size does
not hide an unfolded screen: see "When it splits".) A phone turned sideways is wide but short and keeps its full width. Nothing depends on a device name:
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
- A split keyboard is the next section. The floating keyboard (a panel you move and resize over the app) is its own section,
  [Floating keyboard](#floating-keyboard); while it floats, none of the widths above applies.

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

Only from the screen the keyboard is on, in dp. A device name is never used. The same numbers come back after every fold,
unfold, rotation and resize, so the answer follows them.

**The screen** (`ScreenShapes`) is the whole display area the keyboard's window spans: `WindowManager.maximumWindowMetrics`
(Android 11 and later); before Android 11 the display's real size (`Display.getRealMetrics`), not the configuration's,
which leaves out the system bars there. It is never 0, it is the same in split screen or a small window (the keyboard
always spans the display), and it does not depend on whether the configuration counts the system bars (from Android 15 it
does, before it did not). Only if those fail, the configuration's screen size, then the display metrics. The keyboard reads
it once per configuration (`BigScreenFrame` keeps it while the configuration's size, density and orientation stay the same,
so the measures that follow a key press ask the system nothing); a fold, an unfold, a rotation or a new display size is a
new configuration, and the next measure reads the new screen. With Split keyboard Off the screen is not read at all.

**The display size.** Settings > Display size changes the density, so every size in dp changes with it: a Tecno Phantom V
Fold2's inner screen, 667 x 765 dp at its default, is 571 x 656 dp one step up, under 600 dp, which is how a phone-sized
smallest width looks. So the decision measures the screen at the **default** display size: its size in dp times the density
now over the phone's default density (`DisplayMetrics.DENSITY_DEVICE_STABLE`, which Display size does not change). Android
offers 0.85 to 1.5. A scale under 0.75 is held at 0.75 (a phone default density too high for this screen would make it
look bigger than it is: a flip phone's square cover screen drawn at 300 dpi where the phone's default is 420 is 563 x 570
dp, 0.71, held at 0.75, 422 dp at the default display size, whole; taken as 1 it would have split). A scale above 1.75 is
not believed and taken as 1; then the shape test below still keeps every phone whole.

**The physical size.** The display also says how many dots it has per inch (`xdpi`, `ydpi`). When those are believable
(100 to 800 dpi, the two within 15 % of each other) and agree with the dp (80 to 240 dp per inch at the default display
size; every device in the table has 129 to 172), the panel's short side in inches comes first:

- under **3.3 in** it is never big, whatever its size in dp (phones are 2.5 to 2.9 in across, cover screens 2.2 to 2.7 in,
  a 7 in tablet 3.5 in);
- from **4.5 in**, and at most 1.6 times longer than wide, it is big, whatever its size in dp (unfolded inner screens are
  4.86 to 5.57 in across): this keeps an unfolded screen split where the phone's default density is not the inner screen's
  own (a default of 640 where the inner screen's is 480 makes the Tecno's 667 dp look like 500 dp);
- in between, and when the inches are not known or not believed, the dp decide as below. A display that reports wrong dots
  per inch (a flip cover saying 160 dpi would be 6.75 in across, 61 dp per inch) falls outside the agreement band and is
  judged by its dp.

| screen | short side px | dots per inch | short side, inches | dp per inch at the default size |
|---|---|---|---|---|
| Pixel 9 | 1080 | 421 | 2.56 | 160 |
| Pixel 9 Pro XL | 1344 | 482 | 2.79 | 161 |
| Galaxy S24 Ultra | 1440 | 505 | 2.85 | 162 |
| Galaxy Z Fold5 cover | 904 | 401 | 2.25 | 153 |
| Pixel Fold cover | 1080 | 406 | 2.66 | 155 |
| Tecno Phantom V Fold2 cover | 1080 | 431 | 2.50 | 144 |
| Motorola Razr+ cover | 1080 | 417 | 2.59 | 159 |
| Amazon Fire 7 (7 in tablet) | 600 | 170 | 3.54 | 170 |
| Lenovo Tab M8 | 800 | 189 | 4.24 | 142 |
| Galaxy Tab A9 | 800 | 179 | 4.46 | 135 |
| Lenovo Legion Y700 | 1600 | 343 | 4.66 | 172 |
| Galaxy Z Fold5 inner | 1812 | 373 | 4.86 | 142 |
| Pixel Fold inner | 1840 | 378 | 4.87 | 144 |
| Tecno Phantom V Fold2 inner | 2000 | 388 | 5.16 | 129 |
| OnePlus Open inner | 2268 | 426 | 5.32 | 142 |
| vivo X Fold3 inner | 2200 | 413 | 5.33 | 138 |
| Honor Magic V2 / V3 inner | 2156 | 402 | 5.36 | 134 |
| Pixel 9 Pro Fold inner | 2076 | 374 | 5.55 | 142 |
| Pixel Tablet | 1600 | 276 | 5.80 | 138 |

**The phone's default density need not be the screen's own.** `DENSITY_DEVICE_STABLE` is one number for the whole phone,
while a foldable's two screens can have different defaults. `SplitKeyboardTest.aDefaultDensityThatIsNotTheScreensOwnBothWays`
and `FoldableSplitTest.aDefaultDensityThatIsNotTheScreensOwnBothWays` check 420 against 480 and 480 against 640, both
ways: every inner screen splits and no cover screen does. A default too low for the screen (the screen's own 480, the
phone's 420) makes the screen look 14 % bigger: inner screens split anyway, cover screens stay far under 520 dp (411 dp
at most) and under 3.3 in. A default too high (480 against 640) makes it look 25 % smaller: the Tecno's inner screen looks
500 dp across, and it is its 5.2 in that split it.

- **Big screen** (`isBigScreen`), at the default display size: the short side is at least **600 dp** (a tablet, any shape),
  **or** it is at least **520 dp** and the long side is at most **1.6** times the short one (an unfolded inner screen: 1.04
  to 1.2). Phones and cover screens are at most about 450 dp across and 1.9 to 2.6 times longer than wide, so they are never
  big, upright or sideways, at any display size (a phone held sideways is short; a phone or a cover screen held upright is
  narrow).
- **Automatic** (the default): splits a big screen held sideways (width at least height), and one held upright when it is
  near square, at most 1.3 times taller than wide: the unfolded inner screen of a book-style foldable (about 1.0 to 1.2),
  not a tablet held upright (1.6, which stays whole). **One-handed mode and "Keyboard width on big screens" have no say:**
  one-handed mode is one switch for both screens of a foldable, and someone who uses it on the cover screen still wants the
  halves on the inner one; the width is a choice for a whole keyboard on a big screen, and where the keyboard splits the
  halves go to the edges instead. Both apply where the keyboard is whole: the cover screen, a phone, a tablet held upright,
  and every big screen with Split keyboard Off. (So under Automatic the width applies on a tablet held upright, and with
  Off on every big screen, as in 0.1.8; it never applies on the unfolded inner screen under Automatic.)
- **Small tablets held sideways now split.** The unfolded-screen rule (both sides 520 dp or more, at most 1.6 times longer
  than wide) also takes in a 7 to 8 in tablet of 16:10 whose short side is 520 to 599 dp (aspect exactly 1.6): held
  sideways it splits under Automatic, as a tablet of 600 dp or more always did; upright it stays whole. A 5:3 tablet of
  that size (1340 x 800 px at 240 dpi: 533 x 893 dp, 1.67) is long and thin, and stays whole both ways.
- **Always on big screens:** every big screen, in both orientations.
- **Off:** never. Off is the 0.1.8 keyboard exactly, with one-handed mode and the width as before.
- Whatever the mode, the keys need at least **400 dp** of width for two halves (`MIN_KEYBOARD_DP`); every unfolded screen in
  the table has at least 444 dp, even at the largest display size.

(Before this, Automatic split only when the screen's smallest side was at least 600 dp, the keyboard was at least 600 dp
wide, one-handed mode was off and the width was Comfortable. One-handed mode on, a width other than Comfortable, or a raised
display size each left the unfolded screen whole.)

Why the unfolded screen splits upright too: it is held like a book, with a thumb at each side and both hands on the device.
A whole 600 dp keyboard there leaves the middle keys out of both thumbs' reach. Samsung Keyboard splits
there by default for that reason. A tablet held upright is usually rested or held from below, and typing on it is
two-handed with fingers, so it keeps the comfortable centred keyboard.

Postures (tabletop, book) are not used. Reading them needs a new library (Jetpack WindowManager) and a callback stream
while the keyboard is shown, for little gain: the half-open phone gives the same window size as the open one.

| screen (dp) | Automatic | Always on big screens | Off |
|---|---|---|---|
| cover screen, about 411 x 891 | whole | whole | whole |
| phone sideways, 891 x 411 | whole | whole | whole |
| unfolded, upright, about 690 x 829 (any one-handed mode or width) | **split** | split | whole |
| unfolded, sideways, about 841 x 701 | **split** | split | whole |
| unfolded at a raised display size, 571 x 656 | **split** | split | whole |
| flip phone's square cover drawn at 300 dpi (phone's default 420), 563 x 570 | whole | whole | whole |
| tablet upright, 800 x 1280 | whole | split | whole |
| tablet sideways, 1280 x 800 | **split** | split | whole |

#### Screen sizes

Pixels and diagonals are the makers' published specifications (GSMArena, DXOMARK, the makers' pages). The default density
is the one Samsung and Google ship on the Fold and Pixel phones (420 dpi); a density marked * is not published and is an
estimate (480 dpi is common on 1080p-class panels); the split does not depend on it, because the inner screens need a
default above 600 dpi (none ships one) to fall under 520 dp, and then their 4.86 in or more still split them, and phones
and cover screens are kept whole by their shape and their inches whatever their density. The smallest and largest display sizes are Android's own range (`DisplayDensityUtils`: 0.85 to
1.5 times the default; a narrow screen gets less than 1.5, and makers may offer a different range). The two last columns
are what Automatic does at the default size and, where different, at the largest; `SplitKeyboardTest.theScreensOfRealDevicesAtEveryDisplaySize`
checks every row at 0.85, 1, 1.1, 1.2, 1.3 and 1.5, and `FoldableSplitTest` drives the real keyboard service on every
foldable of the table, folded and unfolded, both ways round, at the default and largest sizes.

| screen | px | default dpi | dp, default size | dp, smallest size (x0.85) | dp, largest size (x1.5) | 0.1.10 Automatic: upright / sideways | now: upright / sideways |
|---|---|---|---|---|---|---|---|
| Galaxy Z Fold5 inner (7.6 in) | 1812 x 2176 | 420 | 690 x 829 | 812 x 975 | 460 x 553 | split / split; largest: whole / whole | split / split |
| Galaxy Z Fold6 inner (7.6 in) | 1856 x 2160 | 420 | 707 x 823 | 832 x 968 | 471 x 549 | split / split; largest: whole / whole | split / split |
| Galaxy Z Fold5 cover (6.2 in) | 904 x 2316 | 420 | 344 x 882 | 405 x 1038 | 230 x 588 | whole / whole | whole / whole |
| Galaxy Z Fold6 cover (6.3 in) | 968 x 2376 | 420 | 369 x 905 | 434 x 1065 | 246 x 603 | whole / whole | whole / whole |
| Pixel Fold inner (7.6 in) | 1840 x 2208 | 420 | 701 x 841 | 825 x 990 | 467 x 561 | split / split; largest: whole / whole | split / split |
| Pixel Fold cover (5.8 in) | 1080 x 2092 | 420 | 411 x 797 | 484 x 938 | 274 x 531 | whole / whole | whole / whole |
| Pixel 9 Pro Fold inner (8.0 in) | 2076 x 2152 | 420* | 791 x 820 | 930 x 964 | 527 x 547 | split / split; largest: whole / whole | split / split |
| Pixel 9 Pro Fold cover (6.3 in) | 1080 x 2424 | 420* | 411 x 923 | 484 x 1086 | 274 x 616 | whole / whole | whole / whole |
| OnePlus Open inner (7.82 in) | 2268 x 2440 | 480* | 756 x 813 | 889 x 957 | 504 x 542 | split / split; largest: whole / whole | split / split |
| OnePlus Open cover (6.31 in) | 1116 x 2484 | 480* | 372 x 828 | 438 x 974 | 248 x 552 | whole / whole | whole / whole |
| Honor Magic V2 / V3 inner (7.92 in) | 2156 x 2344 | 480* | 719 x 781 | 845 x 919 | 479 x 521 | split / split; largest: whole / whole | split / split |
| Honor Magic V2 / V3 cover (6.43 in) | 1060 x 2376 | 480* | 353 x 792 | 416 x 932 | 236 x 528 | whole / whole | whole / whole |
| vivo X Fold3 inner (8.03 in) | 2200 x 2480 | 480* | 733 x 827 | 863 x 973 | 489 x 551 | split / split; largest: whole / whole | split / split |
| vivo X Fold3 cover (6.53 in) | 1172 x 2748 | 480* | 391 x 916 | 460 x 1078 | 260 x 611 | whole / whole | whole / whole |
| Tecno Phantom V Fold / Fold2 inner (7.85 in) | 2000 x 2296 | 480* | 667 x 765 | 784 x 900 | 444 x 510 | split / split; largest: whole / whole | split / split |
| Tecno Phantom V Fold / Fold2 cover (6.42 in) | 1080 x 2550 | 480* | 360 x 850 | 424 x 1000 | 240 x 567 | whole / whole | whole / whole |
| Pixel 9 (6.3 in) | 1080 x 2424 | 420 | 411 x 923 | 484 x 1086 | 274 x 616 | whole / whole | whole / whole |
| Pixel 9 Pro XL (6.8 in) | 1344 x 2992 | 480* | 448 x 997 | 527 x 1173 | 299 x 665 | whole / whole | whole / whole |
| Galaxy S24 (6.2 in) | 1080 x 2340 | 450* | 384 x 832 | 452 x 979 | 256 x 555 | whole / whole | whole / whole |
| a 6.7 in 20:9 phone | 1080 x 2400 | 420* | 411 x 914 | 484 x 1076 | 274 x 610 | whole / whole | whole / whole |
| Motorola Razr+ cover (4.0 in, flip) | 1080 x 1272 | 420* | 411 x 485 | 484 x 570 | 274 x 323 | whole / whole | whole / whole |
| Galaxy Tab A9 (8.7 in) | 800 x 1340 | 213* | 601 x 1007 | 707 x 1184 | 401 x 671 | whole / split; largest: whole / whole | whole / split |
| Lenovo Tab M8 (8 in) | 800 x 1280 | 213* | 601 x 962 | 707 x 1131 | 401 x 641 | whole / split; largest: whole / whole | whole / split |
| Lenovo Legion Y700 (8.8 in) | 1600 x 2560 | 320* | 800 x 1280 | 941 x 1506 | 533 x 853 | whole / split; largest: whole / whole | whole / split |

Thresholds and the margins they leave:

| limit | value | unfolded inner screens | phones and cover screens |
|---|---|---|---|
| short side at the default display size | at least 520 dp | 667 to 791 dp | at most 448 dp (Pixel 9 Pro XL) |
| long side over short side | at most 1.6 | 1.04 to 1.20 | 1.94 (Pixel Fold cover) to 2.56 |
| or: short side at the default display size (tablets) | at least 600 dp | (all) | none |
| keyboard width, as drawn | at least 400 dp | 444 dp at the least (Tecno, largest size) | (never big) |
| upright, under Automatic: height over width | at most 1.3 | 1.04 to 1.20 | tablets: 1.6 to 1.68 (whole) |
| physical short side: never big under | 3.3 in | 4.86 to 5.57 in | 2.25 to 2.85 in (a 7 in tablet: 3.54 in) |
| physical short side: big from (and at most 1.6) | 4.5 in | 4.86 to 5.57 in | none (tablets of 4.24 to 4.46 in are judged by their dp) |
| inches believed: dp per inch at the default size | 80 to 240 | 129 to 144 | 144 to 162 |
| display size scale | held at 0.75 below; above 1.75 taken as 1 | Android offers 0.85 to 1.5 | |

A flip phone's square-ish cover screen (Motorola Razr+, 411 x 485 dp) is under 520 dp, and is phone-sized.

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
- **Space between the halves** (Appearance, under Split keyboard, key `split_gap`): **Narrow** (each half 44 % of the
  width), **Medium** (41 %, the default, about what Gboard gives on a foldable: halves of 41 % and a gap of 18 %) and
  **Wide** (36 %, exactly the halves of 0.1.11 and 0.1.12, `SplitSizing.HALF_SHARE`; `SplitGapBaselineTest` compares Wide
  with key rectangles recorded on 0.1.12). A half is at least 200 dp and at most 300 dp (about the reach of a thumb from
  the edge it holds; 340 dp for Narrow, `SplitSizing.NARROW_HALF_MAX_DP`), and the gap is never under 48 dp: at 400 to 500 dp of width (a raised display
  size) the halves give way to it. The choice is dimmed only when Split keyboard is Off; under Automatic it stays usable
  on the cover screen, as "Repeat the middle keys" does, because it is set for the inner screen. A sketch beside it shows
  the halves on a 667 dp screen. (0.1.11 and 0.1.12 had 36 % only: on an unfolded phone upright the gap was about 30 % of
  the screen, which felt too big.)

  | width (dp) | Narrow: half, gap | Medium (default) | Wide (0.1.11) |
  |---|---|---|---|
  | 667 (Tecno Phantom V Fold inner, upright) | 293, 80 (12 %) | 273, 120 (18 %) | 240, 187 (28 %) |
  | 724 (a screenshot from an unfolded phone, upright) | 319, 87 (12 %) | 297, 130 (18 %) | 261, 203 (28 %) |
  | 765 (Tecno inner, sideways) | 337, 92 (12 %) | 300, 165 (22 %) | 275, 214 (28 %) |
  | 840 (an unfolded phone sideways) | 340, 160 (19 %) | 300, 240 (29 %) | 300, 240 (29 %) |
  | 1280 (10 in tablet, sideways) | 340, 600 (47 %) | 300, 680 (53 %) | 300, 680 (53 %) |
  | 444 (Tecno inner at the largest display size) | 198, 48 | 198, 48 | 198, 48 |

  Narrow has its own, higher cap so that it stays clearly narrower than Medium on unfolded phones of 700 to 770 dp: with
  300 dp it would have been held at almost Medium's halves there (300 against 297 dp at 724 dp). Medium and Wide meet at
  the 300 dp cap from 833 dp of width, so on a tablet held sideways they are the same and Narrow is 40 dp wider per half;
  past the caps the middle takes the rest. The setting matters most on unfolded phones, 650 to 850 dp wide.
  Every row uses one key width (the widest half fills its share), and the rows are as tall as on a centred keyboard as wide
  as both halves together (`SplitSizing.rowBoost`, for the chosen space). On an unfolded screen (667 to 841 dp) a half is
  240 to 300 dp: keys about 39 to 50 dp wide and 47 dp tall, the size of a phone's, under each thumb. The key-height
  setting scales them as before. (Until 0.1.11 a half was everything but a 48 dp gap, up to 300 dp: on a 667 dp screen that
  left 55 to 65 dp in the middle, so the split looked almost like the whole keyboard.)
- **The middle is empty and calm:** nothing is drawn there. A thumb that lands a little past the last key of a half still
  types it, up to half a key and never more than a third of the gap. The rest of the gap ignores touches. This holds at
  every space between the halves: at Narrow on a 667 dp screen (an 80 dp gap) the reach is about 26 dp from each side,
  half a key and a third of the gap being about the same there, and at 765 dp (a 92 dp gap) about 30 dp, so the middle
  third is still empty (`SplitKeyboardTest`, `SplitKeyboardGestureTest` and `TouchKeysSplitTest` check each
  choice).
- The suggestion bar stays across the top, over the whole width.
- Split pages: the letters of every language (with or without the number row, the voice key or the emoji key) and both
  symbols pages. **Number and phone pads stay whole**, planned as Comfortable and centred, whatever the width setting says
  (a Left, Right or Full width is set aside on a screen that splits, so the pads do not jump to one side or stretch between
  pages). They are short pads typed with a finger, and cutting a 3-column pad into halves would only scatter it. The
  Japanese 12 kana keys (`ja_12key`, a flick pad of five columns) stay whole the same way; their symbols pages split. The **emoji panel** spans the full width
  while the keys are split.
- **One-handed mode** is set aside on a screen that splits, because the two halves are already under the two thumbs; the
  number pads shown whole there are centred too (also where a raised display size puts the screen's smallest width under
  600 dp), so the keyboard does not jump to one side between pages. It applies again as soon as the keyboard is whole
  (cover screen, Off).
- **The settings on a screen that splits** (`splitHere`, in Appearance):
  - "Keyboard width on big screens" has no effect there, under Automatic and Always on big screens alike: it is dimmed,
    does nothing, and says why (the halves go to the edges and number pads stay in the middle), that it still applies where
    the keyboard is whole, and that Off lets it apply on this screen. Its own description says where it applies (a whole
    keyboard on a big screen: a tablet held upright under Automatic, every big screen with Off).
  - **Under Automatic, one-handed mode and its side stay usable**: it is set for the cover screen, where the keyboard is
    whole, and a foldable's owner sets it from whichever screen is open. Its description then says so: it applies where the
    keyboard is whole, such as the cover screen, and has no effect on this screen, where Automatic splits the keyboard.
  - Under **Always on big screens**, which splits every big screen, one-handed mode and its side are dimmed with the reason,
    as the width.
  - Where the keyboard is whole they work and read as before. What is dimmed follows the screen Settings is open on (the
    same decision the keyboard makes, from the whole display).
- **The status line** under the Split keyboard choice is read-only and says what the keyboard **really decided** the last
  time it was measured (`KeyboardSplitStatus`: `BigScreenFrame` leaves its mode, verdict and screen there whenever they
  change; the keyboard and Settings run in one process, the manifest declares no other): "The keyboard last decided: split
  (667 × 765 dp).", "The keyboard last decided: whole, because the screen is phone-sized, such as the cover screen (360 ×
  850 dp).", "The keyboard last decided: whole, because Split keyboard is Off.", "...whole, because Automatic splits a
  tablet only when it is held sideways (...)", "...whole, because the keyboard is too narrow for two halves (...)". The
  size is that of the screen the keyboard was on, which may be the other screen of a foldable. With a display size other
  than the default the size at the default display size follows ("571 × 656 dp, 667 × 765 at the default display size"),
  which is what the decision uses. Settings follows a new decision at once. Until the keyboard has been shown since the app
  started, or when the setting was changed since its last decision, the line is the decision for the screen Settings is
  open on, read the same way (`ScreenShapes`), labelled as an estimate: "Estimate for this screen, until the keyboard is
  shown with this setting: split (690 × 829 dp)."
- **The preview** at the top of Appearance shows the keyboard split where it splits on the screen Settings is open on.
- **TalkBack** reads every key on screen, both copies included, in reading order (the left half's row, then the right
  half's). The right-hand copy of a key on both halves says so ("G, right half", "Space, right half"). Both copies stay in
  the reading order and under the finger in explore by touch, so a TalkBack user finds the key under either thumb and
  the tree matches the screen; dropping the copy from the order would make it a key that can be touched but not reached
  by swiping, which is worse.

### Gestures on a split keyboard

- **Swipe typing** works within a half and across the gap, at every space between the halves. The stroke's points are mapped back onto the whole keyboard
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
the keyboard's size or place (height, one-handed side, width on a big screen, space between the halves). A password field shows the number row, so
it has the number row page's variant. The variant does not name the layout: key the data by the layout's id and the
variant together. Key types are hashed by name, so adding a key type changes no variant; `SplitKeyboardTest` pins a few
known variants so that an accidental change to the hash fails.
`KeyboardView.touchKeyId(index)` is one id per physical key on screen: the key's index on the whole page for a key drawn
once and for the left copy or piece; for the right copy of a repeated key or the right piece of the space bar, the number
of keys on the whole page plus that index. On a whole keyboard it is the key's index. It is stable for the same key while
the variant is the same. `KeyboardView.stableKeyId(index)` is the index on the whole page for both copies: use it for what
a key means, and `touchKeyId` with the variant for how it is pressed. "Learn how you type" does exactly that: its profile
is `layout|variant|wNNN` and each copy of a repeated key learns on its own (see [LEARNING_STYLE.md](LEARNING_STYLE.md)).
The space between the halves changes neither part of the name on purpose: the keys and their order are the same, `wNNN`
is the width of the whole keyboard area, not of a half, and what is learned is kept in key widths, so it carries over to
the slightly larger or smaller keys of another choice (`TouchKeysSplitTest` learns under each choice into one profile).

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
- The limits (520 dp, 1.6, 600 dp, 1.3, 400 dp, halves of 44, 41 and 36 %, 300 and 340 dp) come from published screen sizes and thumb reach; the default
  densities of some foldables are estimates (see "Screen sizes"). The status line shows what a real phone decided.
- A phone default density (`DENSITY_DEVICE_STABLE`) that is not the screen's own shifts the sizes at the default display
  size by that ratio. 420 against 480 and 480 against 640 either way are covered (by the margins, and by the inches when the
  display reports believable dots per inch). Without believable dots per inch, a default 25 % too high (640 against an
  inner screen's 480) makes the inner screen look about 500 dp across: whole. And with the largest display size on top of a
  screen whose own default is a third above the phone's (scale 2, more than any display size), the scale is not believed,
  the screen is judged as drawn (302 to 406 dp), and it stays whole.
- A display that reports dots per inch that agree with its dp but are wrong by a lot is believed; no device in the table
  does.

## Floating keyboard

Off by default (`floating_keyboard`): with it off the keyboard is exactly the docked keyboard of 0.1.25. Turned on (Settings,
Appearance, Size, "Floating keyboard"; or the toolbar's *Float* button, which is not among the default buttons and is added
under "Toolbar buttons"), the keyboard leaves the bottom edge and becomes a smaller panel over the app.

- **The app keeps the screen.** The keyboard's window covers the screen, but `onComputeInsets` reports the content and
  visible tops at the bottom of the window (the app is not pushed up or resized) and the touchable area as
  `TOUCHABLE_INSETS_REGION` holding only the panel's rectangle, so a tap beside the panel reaches the app. Docked, the
  insets are the framework's own, as before.
- **The panel.** A bar on top (`FloatingKeyboardFrame` / `FloatingHandleBar`): the dock button on the left, a grip in the
  middle, the resize corner on the right. Under it the same column as the docked keyboard (suggestion strip, keys, emoji
  panel, editing panel, clipboard, voice): it is moved into the panel, not rebuilt, so typing, swipe, gestures, the strip
  and the panels work as docked. The theme's backdrop (colour, gradient or photo) is drawn on the panel.
- **Move.** Drag the grip (or anywhere on the bar between the buttons). The panel stops at the edges of the usable area: the
  window less the system bars and the display cutout, so it never goes under the status bar, the navigation bar or a
  cutout. While the finger moves the panel is only offset (nothing is measured); the place is kept when it lifts, and a
  tap on the grip or the corner that moves nothing keeps nothing.
- **Resize.** Drag the corner: left and right change the width (240 dp up to the usable width), up and down the height of
  the keys (60 to 150 % of the normal key height, the range of the Key height setting). The keys and the strip scale with
  it. The corner opposite the handle stays where it is while resizing: the lower-left one, or in a right-to-left language,
  where the bar is mirrored and the corner is on the left (its arrow mirrored too), the lower-right one.
- **Dock.** The dock button, the toolbar's *Float* button again, or the switch in Settings. The docked keyboard comes back
  exactly as it was: same view, same height, width, one-handed side and split.
- **Remembered** (`floating_place`): position and size, for portrait and landscape separately. The position is kept as a
  share of the free room in the usable area (0 = left or top, 1 = right or bottom), not in pixels, so after a rotation,
  a fold or unfold, or a window that gets smaller (multi-window), the panel is put back at the same relative place and is
  always on screen; a width wider than the new area is narrowed to it (the kept width comes back when there is room). The
  first time in an orientation: bottom centre, 90 % of the usable width in portrait and 55 % in landscape, at most 480 dp,
  keys at 85 % of the user's own Key height (85 % with the default), within 60 to 150 %. Settings, "Reset position and size" forgets both. Not in the settings file (it belongs to a screen).
- **Split, one-handed and the big-screen widths do not apply while floating**: the panel has its own width, so the keyboard
  never splits, one-handed mode's squeeze and side are set aside, and Comfortable / Left / Right are not used. The settings
  are untouched and all of it comes back when docked. The toolbar's One-handed button is dimmed while floating (a tap does
  nothing). The Key height setting is the docked height; the floating height starts from it and is then the corner's.
- **The window.** While floating the window covers the screen and its input area fills it; docked, both get back their own
  size. After a rotation, fold or unfold the system makes a new window: the new input area is set up again, and a keyboard
  that was hidden at the time gets new views when it is shown (the old ones are never put in the new window). The
  navigation bar's colour (before Android 15) and its light or dark icons are the keyboard's while docked, as before, and
  the window's own while floating (the bar is under the app then). A frame that is not on screen leaves no touchable area.
- **TalkBack.** The dock button, the grip ("Move the keyboard") and the corner ("Resize the keyboard") are described. The
  grip has the actions Move up / down / left / right and Dock; the corner Wider / Narrower / Taller / Shorter and Dock (one
  step: a tenth of the free room, 24 dp, 10 %). Each says what it did (where the keyboard is now, or its width and key
  height); an action that cannot do anything (at an edge, at a limit) says so and reports failure.
- **Battery.** Nothing runs while the panel is still: no timers, no polling; the place is written once at the end of a drag,
  a move event allocates nothing, and the stored place is read again only when it or the orientation changed.
- **The toolbar with every button.** When even the icons alone would run past the end of the strip (all nine buttons on a
  narrow screen), they share the row and their tap areas meet halfway between them; a row that fit before is unchanged.

Tests: `FloatingKeyboardServiceTest` (insets and touchable region, drag and resize limits, each orientation's place, a
smaller window, reset, docking restores the docked keyboard exactly, typing while floating, the toolbar button, TalkBack),
`FloatingKeyboardSplitTest` (split set aside and back), `FloatingKeyboardTest` (the stored place and the clamps) and the
emulator test `e2e/FloatingKeyboardTest` (float, type, move, resize, tap the app beside the panel, dock, type).

### Limits

- The insets and the touchable region need checking on real phones: apps that react to the keyboard's insets see none while
  it floats (that is the intent), and gesture navigation's bar area is outside the panel.
- On a foldable the place is per orientation, not per screen: the inner and cover screens in portrait share it (clamped to
  each).
- A panel taller than the usable area (very large keys on a small landscape window) keeps its top on screen; its bottom
  may be cut off until it is made shorter.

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
