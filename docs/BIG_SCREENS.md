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
- Floating and split keyboards are out of scope (idea: a draggable floating keyboard for tablets, a split thumb layout).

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
