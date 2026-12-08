# Themes

Kaon 0.1.8 had two looks: its own and Material You, each light or dark, with pure black for dark. Other keyboards offer
far more. This page has two parts:

* what Gboard, SwiftKey, Samsung Keyboard, HeliBoard and FlorisBoard offer, with sources;
* the theme gallery Kaon 0.1.9 adds as a result, and how it is built.

## 1. What other keyboards offer

Sources were read in December 2026. A few pages, including Microsoft's SwiftKey help and some 9to5Google articles, could
not be opened from the build machine. For those, the claim comes from the page's search summary and is marked *(summary)*.

### Gboard (Google)

**Kinds of theme.** The theme screen is a scrolling page of round swatches in sections:

* *My themes*: your own photo.
* *Colors*: solid colours, both light and dark.
* *Landscapes*: Google's photos.
* *Light gradients* and *Dark gradients*.

The December 2018 update added 25 light and 29 dark gradients, about 54 in all [1][2][3]. Since 2021 there is also a
*Dynamic color* theme that follows the wallpaper. Google reworked it in late 2024 and in 2025 [4][5][6] *(summary)*.

**Photo themes.** "My themes" (+) picks a photo. You then move and zoom a frame over it and set its brightness with a
slider [7][8].

**Options.** Each theme opens a sheet with one toggle, *Key borders*. Shape, gap and font cannot be changed. Gboard's own
help page describes only "choose a theme" and "key borders" [7].

**How the picker looks.** Each swatch is a small round or square chip, not a live keyboard. Tapping one opens a full-size
preview with the key-borders switch and *Apply*. You cannot type in the preview [7][8].

### Microsoft SwiftKey

**Kinds of theme.**

* *Gallery*: what the help calls "hundreds" of themes in categories such as colours, nature, patterns and seasonal. Some
  have animated key-press effects [9] *(summary)*.
* *Custom*: a photo theme.

Photo themes arrived in late 2017. They launched with 12 National Geographic photos by Keith Ladzinski as ready-made
backgrounds, plus any picture of your own [10][11][12][13].

**Photo themes.** You pick a picture, then move and zoom it in a crop frame. A *background darkness* slider sets the dim
(45% by default, Android only). There are toggles for key borders and for showing symbols on keys. Only JPG and PNG are
accepted. Photo themes are not synced with your Microsoft account [14][15] *(summary)*.

**How the picker looks.** The Gallery is a grid of keyboard thumbnails. The ones you have downloaded sit under *My
themes*, with a tick on the one in use [9] *(summary)*.

### Samsung Keyboard (One UI)

**Kinds of theme.** There are four built-in themes:

* *Light*
* *Solid Light*
* *Dark*
* *Solid Dark*

The *Solid* pair drops the key highlight and the border look of the other two [16][17]. A separate *High contrast
keyboard* switch gives yellow-on-black, black-on-white and a few other colourways, with clear borders around keys [18].
Galaxy Themes can restyle the keyboard too, but third-party theme keyboards often stop working after updates [19].

**Options.** The keyboard settings have no switch for key borders. Users who asked were sent to *Good Lock → Keys Cafe*
or *Theme Park* [20][21]. Size and transparency live under *Size and transparency* [17].

**How the picker looks.** It is a simple radio list of the four themes, each with a small preview strip. High contrast
is a separate switch on the same page [16][17].

### HeliBoard (open source, Helium314)

**Kinds of theme.** You choose a key *style*: Material, Holo or Rounded. You also choose a *colour preset*:

* Light, Holo White, Dark, Darker, Black
* Dynamic colors (Android 12+)
* Blue Gray, Brown, Chocolate, Cloudy, Forest, Indigo, Ocean, Pink, Sand, Violette
* *User-Defined*

User-Defined has separate day and night sets. Every colour can be edited, each with its own transparency except the
background. Sets can be saved to a file and loaded back [22][23][24].

**Options.**

* Key borders
* A background image, separate for portrait and landscape, and for day and night
* A custom font loaded from a file
* Split keyboard
* Navigation bar colour
* Key size and bottom padding

**How the picker looks.** It is a list of preferences, not a gallery. *Style* and *Colors* are drop-down lists, and the
keyboard preview shows at the top of the screen [23][24].

### FlorisBoard (open source)

**Kinds of theme.** FlorisBoard uses the *Snygg* theme engine, which has a stylesheet editor since 0.3.14. Separate
*day* and *night* themes are picked from a list. The theme mode can be *Always day*, *Always night*, *Follow system* or
*Follow time*, with set sunrise and sunset times. Material You themes take an accent colour [25][26].

Built-in themes include Floris Day and Night, and *Pure Night* (pure black). Theme extensions (`.flex` files) can hold
several themes; Dracula is a well-known one [26][27].

**Options.** A stylesheet can set per element:

* background colour or image
* foreground
* border
* corner shape
* shadow
* font family, size, style and weight [25][26]

**How the picker looks.** Each theme is a list entry with a small keyboard thumbnail, grouped by extension. *Edit*
opens the stylesheet editor [25] *(summary)*.

### What this means for Kaon

| | Gboard | SwiftKey | Samsung | HeliBoard | FlorisBoard | **Kaon 0.1.9** |
|---|---|---|---|---|---|---|
| Built-in themes | ~100 (colours, landscapes, gradients) | hundreds (downloads) | 4 + high contrast | ~17 presets × 3 styles | a few + extensions | **24 in 8 families** |
| Solid colours, light and dark | yes | yes | yes | yes | yes | yes (5 pairs) |
| Gradients | yes | yes | no | no | via stylesheet | yes (4) |
| Landscape or texture | photos | photos | no | no | via stylesheet | drawn textures (4) |
| Your own photo | yes | yes, dim slider | no | yes | yes | yes, dim and soften |
| Key borders | toggle | toggle | high contrast only | toggle | stylesheet | toggle; built into high contrast and black outline |
| Key shape and gap | no | no | no | style (3) | stylesheet | corners (4 steps), spacing (3 steps) |
| Transparency | no | no | size and transparency | per colour | stylesheet | keys over gradients, textures and photos |
| Fonts | no | some themes | system | from a file | stylesheet | not in 0.1.9 (system font) |
| Live preview picker | no (swatches) | thumbnails | small strips | top preview | thumbnails | every tile is a live keyboard |
| High contrast | no | some themes | switch | via colours | via stylesheet | 2 themes, WCAG checked |
| Contrast checked | not stated | not stated | high contrast only | no | no | every theme, ≥ 4.5:1, by test |

Kaon's choices follow from this. There are fewer themes than Gboard or SwiftKey, but each is chosen and checked.
Every tile is the real keyboard, drawn small. Kaon offers the options people asked for elsewhere: borders, which Samsung
lacks; and shape, which Gboard lacks. Kaon adds no downloads, no store and no animated themes.

### Sources

1. 9to5Google, "Gboard rolling out light and dark gradient themes", 14 Dec 2018. https://9to5google.com/2018/12/14/gboard-light-and-dark-gradient-themes/ *(summary)*
2. XDA Developers, "Gboard adds new dark and light gradient themes". https://www.xda-developers.com/gboard-dark-light-gradient-themes/
3. Android Authority, "Gboard gets gradient themes". https://www.androidauthority.com/gboard-gradient-themes-934944/ ; PhoneArena, https://www.phonearena.com/news/Gboard-Light-Dark-gradient-themes_id111950
4. 9to5Google, "Gboard Material You colour", 2021. https://9to5google.com/2021/08/22/gboard-material-you/ *(summary)*
5. 9to5Google, "Gboard new dynamic color theme", 29 Oct 2024. https://9to5google.com/2024/10/29/gboard-new-dynamic-color-theme/ *(summary)*
6. 9to5Google, "Gboard dynamic color update", 4 Feb 2025. https://9to5google.com/2025/02/04/gboard-dynamic-color-update/ *(summary)*; PhoneArena, https://www.phonearena.com/news/google-tests-a-new-look-for-dynamic-color-themes-in-gboard_id164247
7. Gboard Help, "Change how your keyboard looks / sounds". https://support.google.com/gboard/answer/6102154
8. MundoBytes, "How to create your own dynamic themes and get the most out of Gboard". https://mundobytes.com/en/How-to-create-your-own-dynamic-themes-and-get-the-most-out-of-Gboard
9. Microsoft Support, "Which themes are available for my Microsoft SwiftKey Keyboard?". https://support.microsoft.com/en-us/swiftkey-keyboard/which-themes-are-available-for-my-microsoft-swiftkey-keyboard *(summary)*
10. Windows Central, "SwiftKey now lets you customize your keyboard with your own photos". https://www.windowscentral.com/swiftkey-now-lets-you-customize-your-keyboard-your-own-photos
11. Android Police, 29 Oct 2017. https://www.androidpolice.com/2017/10/29/switkey-betas-new-photo-themes-lets-use-images-create-custom-keyboards/
12. PhoneArena, "SwiftKey announces new Photo Themes feature and partnership with National Geographic". https://www.phonearena.com/news/SwiftKey-announces-new-Photo-Themes-feature-and-partnership-with-National-Geographic_id99703
13. eWeek, "SwiftKey keyboard app gains some picturesque personalization options". https://www.eweek.com/mobile/swiftkey-keyboard-app-gains-some-picturesque-personalization-options/
14. Microsoft Support, "How to use Photo Themes in Microsoft SwiftKey Keyboard". https://support.microsoft.com/en-us/topic/how-to-use-photo-themes-in-microsoft-swiftkey-keyboard-839761ea-04dd-4779-bba6-0c21dc5a01dc *(summary)*
15. Microsoft Support, "My themes are missing in Microsoft SwiftKey Keyboard". https://support.microsoft.com/en-gb/topic/my-themes-are-missing-in-microsoft-swiftkey-keyboard-56773d92-a2f6-4a0a-8280-0b672c29f17d *(summary)*
16. Beebom Gadgets, "How to enable dark mode on Samsung Keyboard". https://gadgets.beebom.com/guides/how-to-enable-dark-mode-on-samsung-keyboard
17. Samsung Australia support, "Samsung Keyboard". https://www.samsung.com/au/support/mobile-devices/keyboard-language/
18. Gadget Hacks, "Samsung's high contrast keyboard will actually help you type faster". https://android.gadgethacks.com/how-to/samsungs-high-contrast-keyboard-will-actually-help-you-type-faster-0243398
19. Samsung Community (EU), "Keyboard themes from Samsung Themes not working". https://eu.community.samsung.com/t5/galaxy-note10-series/keyboard-themes-from-samsung-themes-not-working/td-p/1845969/page/2
20. Samsung Community (EU), "Samsung keyboard app: remove key borders option". https://eu.community.samsung.com/t5/mobile-apps-services/samsung-keyboard-app-remove-key-borders-option/m-p/5100907
21. Samsung Community (EU), "Samsung keyboard key borders". https://eu.community.samsung.com/t5/mobile-apps-services/samsung-keyboard-key-borders/td-p/9033897 ; SamMobile, "What is the difference between keyboard themes and keyboard layouts". https://www.sammobile.com/news/what-is-the-difference-between-keyboard-themes-and-keyboard-layouts/
22. HeliBoard README. https://github.com/HeliBorg/HeliBoard (raw: https://raw.githubusercontent.com/Helium314/HeliBoard/main/README.md)
23. HeliBoard wiki, "4. Appearance". https://raw.githubusercontent.com/wiki/HeliBorg/HeliBoard/4.-Appearance.md
24. HeliBoard strings (theme and colour names). https://raw.githubusercontent.com/HeliBorg/HeliBoard/main/app/src/main/res/values/strings.xml
25. FlorisBoard discussion #1531 (Snygg and the stylesheet editor). https://www.github.com/florisboard/florisboard/discussions/1531
26. FlorisBoard strings (theme mode, day and night, accent colour, properties). https://raw.githubusercontent.com/florisboard/florisboard/main/app/src/main/res/values/strings.xml
27. Dracula for FlorisBoard. https://draculatheme.com/florisboard

## 2. The gallery in Kaon 0.1.9

### The themes

There are 24 themes in eight families, in picker order. "Light and dark" themes follow *Theme* (System, Light, Dark).
The others look the same in both modes, and their tile says so. *Pure black* applies to the dark variant of the themes
marked ●.

| Family | Id | Name | Look | Notes |
|---|---|---|---|---|
| Kaon | `kaon` | Kaon | light and dark ● | the look of 0.1.8, unchanged; the default |
| | `kaon_violet` | Kaon violet | light and dark ● | Kaon with Kaon's violet on Enter and the popup selection |
| Material You (Android 12+) | `material_you` | Wallpaper | light and dark ● | the Material You look of 0.1.8, unchanged |
| | `material_you_vibrant` | Vibrant | light and dark ● | the wallpaper's accent tones on the background and keys |
| | `material_you_muted` | Muted | light and dark ● | the wallpaper's neutral tones, colour only on Enter |
| Solid colours | `graphite` | Graphite | light and dark ● | the neutral one; the others have tinted keys and background in dark |
| | `sage` | Sage | light and dark ● | |
| | `rose` | Rose | light and dark ● | |
| | `sand` | Sand | light and dark ● | |
| | `ocean` | Ocean | light and dark ● | |
| | `plum` | Plum | light and dark ● | |
| Soft gradients | `aurora` | Aurora | always dark | navy, violet and teal |
| | `dawn` | Dawn | always light | peach, pink and lilac |
| | `lagoon` | Lagoon | always dark | deep teal to blue |
| | `haze` | Haze | always light | mint, sky blue and lilac |
| Black | `black` | Black | always dark | #000 background and bar, near-black keys |
| | `black_outline` | Black outline | always dark | black keys with a thin outline; Enter filled deep blue |
| High contrast | `high_contrast` | High contrast | light and dark | black on white or white on black, 1.5 dp outlines |
| | `high_contrast_yellow` | Yellow on black | always dark | yellow outlines and labels, after Samsung's high contrast |
| Nature and texture | `dunes` | Dunes | always light | sand ripples, drawn in code |
| | `starlight` | Starlight | always dark | night sky with stars, drawn in code |
| | `tide` | Tide | always dark | layered waves, drawn in code |
| | `linen` | Linen | always light | woven texture, drawn in code |
| Your photo | `photo` | Your photo | matches your photo | your own picture, dimmed and softened; light or dark frosted keys in the photo's colours |

The ids are stored, so none may be renamed or removed. `ThemeResolverTest` pins them.

No image files ship with the app. The textures are drawn in code with a fixed seed (`PatternPainter` in
`BackdropDrawable.kt`), so there is nothing to license.

### Each theme sets everything

A theme is a `KeyboardTheme`, as in 0.1.8. It sets:

* the background
* letter keys, modifier keys and Enter, each with a pressed colour
* the labels on those keys, and hints
* the suggestion bar, its text and the corrected word
* popups and their selection, and the key preview
* the emoji panel, which uses the modifier and bar colours

It also carries an optional **backdrop** (a gradient, a texture or the photo) and an optional **key outline**.

### Contrast

Every theme in every variant is checked by `ThemeContrastTest`. The variants are:

* light and dark, with and without pure black;
* Material You over 20 generated wallpaper palettes around the colour wheel, vivid and quiet;
* three sets of key options;
* the photo with 16 average colours (black, white, greys, strong and soft colours round the wheel), at every dim from
  20 to 80% and every softness, each worked out over pure black and over white dimmed by the least dim allowed (the two
  extremes any photo can show).

Every text the keyboard draws must reach WCAG AA 4.5:1 against what is behind it, worked out over every colour the
backdrop can show. `ThemeContrast.check` lists each one with what it is drawn on:

* the keys: letter, modifier and Enter labels, and the language name on the space bar;
* popups, the popup selection and the key preview;
* the suggestion bar: suggestions, the corrected word, a suggestion while pressed, the toolbar, the copied-text chip,
  the undo chip and voice button, and the quiet words drawn in the hint colour (incognito, "no results");
* emoji search: the query and the placeholder;
* the emoji panel: its buttons, the search pill and the section titles (on a backdrop they sit on a band of the
  suggestion bar's colour).

The hint colour is the theme's, darkened or lightened only as far as it takes to reach 4.5:1 where it is drawn
(`ThemeContrast.readable`), so a theme whose hint already reads keeps it. The views paint exactly these colours
(`ThemeTextWiringTest` reads them off the canvas for every backdrop theme).

**The one colour of 0.1.8 that changes.** Kaon light's hint grey (incognito words, "no results", the emoji search
placeholder and the emoji section titles) reached only 4.1:1 on its suggestion bar, below AA. It moves from #68729A to
#626C93, as far as 4.5:1 needs and no further. Every other colour of the 0.1.8 themes is unchanged.

Stated exceptions, at WCAG's 3:1 (non-text contrast, SC 1.4.11, and large text):

* icons: the modifier and Enter icons, the bar's icons, the microphone's problem colour and the emoji search cursor;
* three secondary marks: the small long-press hints in a key's corner, the layout variant after the language name on
  the space bar, and a label while its key is held down.

Not checked: the flick hints that fade in while a key is held (a transient cue, drawn at most half strength over the
key) and emoji, which are colour pictures.

The same test also checks that:

* keys stand out from the background, or are outlined;
* Enter is a filled shape against what is around it in every theme (an outlined theme too);
* the modifier keys of the light glass themes (Dawn, Haze, Dunes, Linen) stand apart from the letters;
* the dark variants of the solid colours are each their own colour;
* the photo theme takes its look, its strip and its Enter from the photo;
* popups are opaque;
* a pressed key looks different.

The weakest case of each theme, from `ThemeContrast.check`, is below. Material You rows give the worst of the 20
palettes; the photo row the worst of 16 photo colours at every dim. "Space bar" is the language name, "Quiet words" the
hint-coloured words on the suggestion bar, "Emoji titles" the emoji panel's section titles. Several sit at exactly 4.5:
those are hint colours moved only as far as AA needs.

| Theme | Variant | Key label | Modifier | Enter | Space bar | Suggestions | Quiet words | Emoji titles | Weakest pair (needs) |
|---|---|---|---|---|---|---|---|---|---|
| kaon | light | 17.9 | 9.0 | 4.8 | 4.7 | 10.9 | 4.5 | 4.5 | strip hint (incognito, no results) 4.5 (4.5) |
| kaon | dark | 13.3 | 8.8 | 6.1 | 5.0 | 13.0 | 5.8 | 5.8 | emoji search placeholder 4.6 (4.5) |
| kaon_violet | light | 17.9 | 9.0 | 6.4 | 4.7 | 10.9 | 4.5 | 4.5 | strip hint (incognito, no results) 4.5 (4.5) |
| kaon_violet | dark | 13.3 | 8.8 | 5.7 | 5.0 | 13.0 | 5.8 | 5.8 | emoji search placeholder 4.6 (4.5) |
| material_you | light, worst of 20 wallpapers | 17.0 | 10.0 | 6.4 | 5.3 | 13.2 | 7.2 | 7.2 | microphone problem icon 3.0 (3.0) |
| material_you | dark, worst of 20 wallpapers | 10.1 | 7.2 | 7.7 | 4.7 | 13.2 | 10.0 | 10.0 | space bar language name 4.7 (4.5) |
| material_you_vibrant | light, worst of 20 wallpapers | 15.1 | 13.2 | 6.4 | 4.5 | 10.0 | 5.4 | 5.4 | space bar language name 4.5 (4.5) |
| material_you_vibrant | dark, worst of 20 wallpapers | 11.5 | 7.2 | 7.7 | 4.6 | 13.2 | 10.0 | 10.0 | space bar language name 4.6 (4.5) |
| material_you_muted | light, worst of 20 wallpapers | 15.1 | 10.0 | 6.4 | 5.0 | 13.2 | 7.2 | 7.2 | microphone problem icon 3.0 (3.0) |
| material_you_muted | dark, worst of 20 wallpapers | 10.1 | 7.2 | 7.7 | 4.7 | 13.2 | 10.0 | 10.0 | space bar language name 4.7 (4.5) |
| graphite | light | 16.9 | 9.3 | 10.4 | 5.3 | 11.3 | 4.5 | 4.5 | strip hint (incognito, no results) 4.5 (4.5) |
| graphite | dark | 11.7 | 7.5 | 12.8 | 4.6 | 13.1 | 7.3 | 7.3 | space bar language name 4.6 (4.5) |
| sage | light | 15.4 | 8.3 | 6.0 | 4.9 | 10.0 | 4.5 | 4.5 | strip hint (incognito, no results) 4.5 (4.5) |
| sage | dark | 10.8 | 7.4 | 9.8 | 4.9 | 12.5 | 7.7 | 7.7 | space bar layout variant 3.0 (3.0) |
| rose | light | 16.8 | 8.9 | 6.4 | 5.3 | 10.6 | 4.9 | 4.9 | strip hint (incognito, no results) 4.9 (4.5) |
| rose | dark | 12.6 | 8.2 | 9.3 | 4.8 | 12.1 | 7.2 | 7.2 | space bar language name 4.8 (4.5) |
| sand | light | 15.6 | 7.8 | 5.9 | 5.0 | 9.4 | 4.7 | 4.7 | strip hint (incognito, no results) 4.7 (4.5) |
| sand | dark | 11.8 | 7.6 | 9.7 | 4.6 | 12.1 | 6.9 | 6.9 | space bar language name 4.6 (4.5) |
| ocean | light | 15.9 | 7.9 | 6.0 | 5.0 | 9.3 | 4.6 | 4.6 | strip hint (incognito, no results) 4.6 (4.5) |
| ocean | dark | 11.9 | 7.7 | 9.1 | 4.7 | 12.6 | 7.3 | 7.3 | space bar language name 4.7 (4.5) |
| plum | light | 16.3 | 8.5 | 8.0 | 5.2 | 10.6 | 4.8 | 4.8 | strip hint (incognito, no results) 4.8 (4.5) |
| plum | dark | 13.2 | 8.4 | 9.4 | 4.9 | 12.5 | 7.5 | 7.5 | space bar layout variant 3.3 (3.0) |
| aurora | always dark | 7.6 | 5.3 | 8.1 | 4.7 | 11.1 | 7.0 | 7.0 | space bar language name 4.7 (4.5) |
| dawn | always light | 14.5 | 6.3 | 6.9 | 4.8 | 9.4 | 4.5 | 4.5 | strip hint (incognito, no results) 4.5 (4.5) |
| lagoon | always dark | 7.6 | 5.3 | 10.0 | 4.7 | 11.3 | 7.6 | 7.6 | space bar language name 4.7 (4.5) |
| haze | always light | 14.8 | 6.9 | 6.1 | 4.8 | 10.0 | 4.6 | 4.6 | strip hint (incognito, no results) 4.6 (4.5) |
| black | always dark | 16.5 | 10.9 | 17.9 | 5.6 | 14.4 | 7.5 | 7.5 | space bar layout variant 3.5 (3.0) |
| black_outline | always dark | 17.9 | 11.2 | 10.1 | 5.5 | 11.2 | 6.1 | 6.1 | space bar layout variant 3.2 (3.0) |
| high_contrast | light | 21.0 | 16.8 | 9.8 | 4.7 | 21.0 | 11.4 | 11.4 | space bar language name 4.7 (4.5) |
| high_contrast | dark | 21.0 | 16.5 | 14.9 | 6.2 | 21.0 | 13.1 | 13.1 | space bar layout variant 3.7 (3.0) |
| high_contrast_yellow | always dark | 16.5 | 13.7 | 16.5 | 5.1 | 16.5 | 12.2 | 12.2 | space bar layout variant 3.1 (3.0) |
| dunes | always light | 12.8 | 6.5 | 6.2 | 4.5 | 8.8 | 4.6 | 4.6 | space bar language name 4.5 (4.5) |
| starlight | always dark | 9.3 | 7.5 | 10.6 | 5.0 | 9.9 | 5.7 | 5.7 | space bar layout variant 3.2 (3.0) |
| tide | always dark | 12.2 | 8.3 | 9.0 | 4.7 | 9.1 | 5.6 | 5.6 | space bar language name 4.7 (4.5) |
| linen | always light | 14.2 | 6.9 | 6.3 | 4.6 | 8.4 | 4.5 | 4.5 | strip hint (incognito, no results) 4.5 (4.5) |
| photo | any of 16 photo colours, dim 20 to 80% | 7.4 | 8.8 | 4.6 | 4.5 | 9.8 | 4.5 | 4.5 | space bar language name 4.5 (4.5) |

### Key options

These apply on top of any theme. Their defaults change nothing (`ThemeResolverTest` checks this).

* **Key borders** (off): a 1 dp outline in the theme's border colour. Themes that always outline their keys (high
  contrast, black outline, your photo) keep their outline when this is off.
* **Corners**: Square, Small, Medium, Round. Medium (stored as `default`) is 0.1.8's 28% of the key height.
* **Spacing**: Tight (3 dp), Normal (stored as `default`; 5 dp, as in 0.1.8), Wide (7 dp). This is the gap between keys. The keys' touch
  areas still fill the row, so a wider gap does not create dead zones.

### Your own photo

* **Picking.** Android's photo picker (`PickVisualMedia`, image only). Kaon asks for no storage permission and sees only
  the one picture you pick. If the picker cannot open (no app for it), a message says so and nothing stays waiting.
* **Processing, once.** `PhotoImport` runs `PhotoThemeStore.import` on a background thread in the app's own scope, so a
  fold, a turn of the phone or Back while it works neither loses the photo nor leaves an unused copy: it is used when it
  is ready, and a cancelled import (Remove photo) deletes what it wrote. The import:
  1. reads the size first and refuses pictures smaller than 64 px or larger than 20 000 px on a side, over 100
     megapixels, or over 64 MB;
  2. applies the EXIF rotation to the size, and refuses a picture whose crop would be under 256 px wide (a 20 000 x 64
     panorama is refused, not stored as a sliver);
  3. decodes at a sample size chosen for the crop, never more than 16 megapixels at once;
  4. turns it upright, crops the centre to the keyboard's shape (aspect between 1:1 and 2.4:1) and checks the crop again;
  5. scales the long side to at most 1080 px;
  6. softens it with a light blur and works out its average colour;
  7. writes a JPEG (a few hundred KB at most) through a temporary file, and the average colour to `photo.txt`.

  A corrupt or unreadable file leaves the old photo in place and shows a message. The temporary file is deleted
  whatever happens.
* **Where it is kept.** `noBackupFilesDir/theme/photo.jpg` and `photo.txt`, so it is private and never backed up or
  copied to a new phone (the app also keeps `allowBackup=false`). Nothing is uploaded: the photo never leaves the phone.
* **Removal.** The photo is kept while you browse the themes, so going back to it costs nothing, and while you leave
  the app to try another theme in a chat. It is deleted when:
  * you go from Appearance and Themes to another page of the settings with another theme chosen, and no other
    settings window still shows those pages;
  * the settings app starts afresh and the photo is not in use (unless it opens on Appearance or Themes);

  never while the photo picker is open or a photo is coming in, and never because the screen is only recreated by a
  fold or a turn of the phone. It is also deleted when:
  * *Remove photo* is tapped (the keyboard then goes back to its standard look: Kaon, or Material You when that is on);
  * *Reset all settings* is used.
* **Dim and soften.** *Dim photo* runs from 20 to 80% (40% by default). *Soften* is Light, Medium or Strong. Both
  apply when the photo is drawn, so changing them does not touch the stored file.
* **Light or dark keys, whatever the dim.** The photo's own average colour (worked out once, stored in `photo.txt`; if that
  file is missing it is worked out again on the background thread, never on the main thread, and a mid grey stands in until
  the theme is next resolved) decides the keys: light frosted glass with dark labels from a luminance of 0.36, dark frosted glass with light labels
  and a faint light rim below. The dim never changes that choice, so dragging the slider never flips the look. The
  slider darkens the photo within the range that suits the choice (`PhotoDim`), evenly from 20 to 80%:
  * light glass: the photo as drawn keeps a luminance of at least 0.18, so the light keys always sit on a light ground
    (a white photo can be dimmed to about half);
  * dark glass: the photo as drawn has a luminance of at most 0.08, so the ground under the dark keys always reads dark
    (a mid-grey photo is dimmed by about half even at 20%).
* **Colours from the photo.** The keys (74 to 90% opaque), the suggestion bar and a solid Enter take the photo's hue. Whatever the
  picture, every text stays readable: the rules are worked out over black and over white at the least dim (see the
  table).

### Battery and smoothness

* **One backdrop, drawn once.** The backdrop is a `BackdropDrawable` on the keyboard's container. It covers the
  suggestion bar, the keys, the emoji panel, the margins at the side of a big screen and the gap between the halves of a
  split keyboard (`SplitThemeServiceTest`). The views on
  top paint no background of their own (`KeyboardTheme.paintedBackground` is transparent when there is a backdrop).
* **Work only when needed.** A gradient is a shader set up when the size changes. A texture is drawn once into a
  half-size bitmap. The photo is decoded on a background thread (the plain background colour shows until it is ready,
  then the view redraws), one picture per softness, kept while the keyboard is shown. It is dropped, by the store and by
  every view that holds it, when the keyboard is hidden (`onTrimMemory` from `TRIM_MEMORY_UI_HIDDEN`) or the system is
  short of memory, and decoded again when the keyboard next shows. A decode that was under way when the picture was
  dropped or removed is not kept, and not handed to the view either: the view holds nothing and asks again when it is next
  drawn. A texture's bitmap is let go of at the same moments and drawn again when the keyboard next shows, so a hidden
  keyboard holds no picture at all. The dim is a colour filter applied as it is
  drawn, so moving the slider decodes nothing. `draw()` only copies pixels, and nothing is allocated while drawing. Tests
  check that redrawing and a new dim prepare nothing again.
* **No animation.** No theme is animated, and there are no timers or background work. Switching themes uses the
  existing short colour fade.
* **Solid themes as before.** They keep the plain colour background of 0.1.8, so a 0.1.8 user's keyboard draws exactly
  as it did.

### Theme mode, Material You and pure black (compatibility)

* **Old keys keep their meaning.** `theme_mode`, `dynamic_color` and `amoled_black` keep their keys, defaults and
  meaning. The new key `keyboard_theme` is empty by default, and empty means "what those three say", which is 0.1.8's
  rule. `ThemeResolverTest` checks all 72 combinations against the 0.1.8 function.
* **What a 0.1.8 user sees.** The gallery marks their look as **Kaon** (`dynamic_color` off) or **Wallpaper** (Material
  You; on, Android 12+). Until they pick a tile, the *Material You colours* switch moves the keyboard between those two,
  exactly as in 0.1.8.
* **A tile sets only the keyboard.** Picking any tile, Kaon and Wallpaper included, stores `keyboard_theme` and nothing
  else. Once a theme is chosen, the *Material You colours* switch colours only the settings app, and its summary says so.
* **Light and dark.** Themes that have both looks follow *Theme* (System, Light, Dark). The others are labelled
  *Always light* or *Always dark* on their tile.
* **Fallback.** If a stored theme cannot be shown, Kaon falls back to what the old settings describe. That happens with
  Material You before Android 12, the photo theme after the photo is gone, or an id from a newer version.

### The picker

*Settings → Appearance → All themes*

* **Appearance** keeps the live preview, *Theme* (System, Light, Dark), *Material You colours* and *Pure black*, and a
  short *Keyboard theme* row: the theme in use, a few tiles to try (the one in use, the standard look, and others of
  other kinds) and *All themes*. The row holds three tiles where four would be narrower than 96 dp (a phone or a
  foldable's cover screen) and four on wider screens; each name keeps to one line.
* **Themes page.** A live keyboard is pinned at the top (on screens at least 560 dp tall) and changes as tiles are
  tapped; below it scroll the gallery, the key options and the photo.
* **Tiles.** Grouped by family, each family title a heading: 2 columns on a phone, 3 or 4 on a tablet or a foldable's
  inner screen, the same for every family, so all tiles are one size. Each tile is a small keyboard (`MiniKeyboard`) drawn from the real
  `KeyboardTheme`, with the user's corner, spacing and border options applied; names may take two lines.
* **The theme in use.** Its tile has a primary-colour frame and a check badge by its name (never over the keyboard).
  TalkBack reads it as "*name*, *look*, in use", and it is a radio button in a group.
* **Your photo.** The family shows the photo's tile and a tile to choose another.
* **Tapping.** A tap stores the theme. An open keyboard follows at once through its preference listener, and so does the
  preview above.
* **Settings colours.** Tiles sit on the settings app's own Material 3 surfaces, so the picker reads well in light and
  dark system modes.
* **Search.** The Themes page ("All themes"), the gallery, the key options and the photo settings are in Settings
  search and open the Themes page.

### Where the code is

| What | File |
|---|---|
| Themes and families | `keyboard/theme/ThemeGallery.kt` |
| Choosing the theme from the settings; key options | `keyboard/theme/ThemeResolver.kt` |
| Backdrops (gradient, texture, photo) | `keyboard/theme/Backdrop.kt`, `keyboard/theme/BackdropDrawable.kt` |
| Contrast rules | `keyboard/theme/ThemeContrast.kt` |
| Photo processing and storage | `keyboard/theme/PhotoProcessing.kt`, `keyboard/theme/PhotoThemeStore.kt` |
| Themes page, Appearance's theme row, key options, photo section | `ui/screens/ThemeSections.kt`, `ui/components/MiniKeyboard.kt`, `ui/state/ThemeChoice.kt`, `ui/state/PhotoImport.kt` |
| Settings registry | `ui/state/registry/ThemeEntries.kt` |

### Tests

| Test | What it covers |
|---|---|
| `ThemeContrastTest` | contrast of every theme and variant |
| `ThemeTextColoursTest` | the space bar name, the bar's quiet words and the emoji titles over every backdrop; 0.1.8's space bar kept |
| `ThemeResolverTest` | the 0.1.8 to 0.1.9 mapping, fallbacks, ids, options, preferences |
| `ThemeTextWiringTest` | the colours the space bar, the suggestion bar and the emoji panel really paint their quiet words in, on every backdrop theme |
| `PhotoProcessingTest`, `PhotoThemeStoreTest` | size, megapixel and megabyte limits, a thin panorama, EXIF rotation, a corrupt image, the temporary file, decoding off the main thread, the dim at draw, the memory cache, dropping it when hidden and decoding again, a late decode after a drop, removal, backup and transfer |
| `PhotoImportTest` | an import outlives its screen and is used; one cancelled mid-work keeps nothing; a picker that cannot open |
| `PhotoTidyTest` | when the unused photo is deleted: leaving the theme pages, a fresh start; not leaving the app, a recreation or another window |
| `ThemeGalleryUiTest` | the Themes page in light and dark, the pinned preview, Appearance's theme row, tiles that set only the theme, the Material You switch, keeping and deleting the photo |
| `ThemeSwitchServiceTest` | Robolectric: the open keyboard follows, the backdrop is drawn once, a fold or unfold keeps it |
| `PreferenceCompatibilityTest` | the new keys and their defaults |
| `ThemeSwitchTest` (emulator) | switching themes and key options with the keyboard open while typing |
| `ScreenshotTour` | one picture per family in each mode |
