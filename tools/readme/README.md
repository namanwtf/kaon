# README pictures

Builds the pictures of the project README in `docs/images`: the hero (dark and light), the section pictures (`plate-*`),
the download and star buttons and the Kaon mark. Every keyboard in them is a real screenshot from the emulator, cropped
and not edited.

You need Python 3 with Pillow, Node.js with Playwright and its Chromium, the fonts Inter, Inter Display and JetBrains Mono,
and a network connection (the hero's italic accent, Instrument Serif, comes from Google Fonts).

1. Take fresh screenshots: Actions › Screenshots › Run workflow. It commits them to the branch `screenshots-out`.
2. Unpack them: `mkdir -p /tmp/shots && git archive origin/screenshots-out | tar -x -C /tmp/shots`
3. Build every picture: `tools/readme/make.sh /tmp/shots`

`make.sh` crops the screenshots (`crops.py`), renders the hero (`hero.html` through `shoot.js`), the buttons (`badges.js`),
the mark (`mark.js`) and each section picture (`plate.py` with `plate.html`), then turns the hero and the section pictures
into WebP (`webp.py`). To change which screenshot a picture uses, edit the table in `crops.py` or the lines in `make.sh`.

The `a/` folder holds the crops while it works and is not committed.
