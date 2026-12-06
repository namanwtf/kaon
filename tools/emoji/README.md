# Emoji data build

Builds Kaon's emoji files (`app/src/main/assets/emoji/`) from the Unicode emoji data and the CLDR annotations. Details,
formats and licences: `docs/EMOJI.md`. The files are committed, so nobody needs Python or network access to build the app.

```
python3 tools/emoji/build_emoji.py                  # downloads the pinned sources (cached) and writes the files
python3 tools/emoji/build_emoji.py --cache DIR      # keep the downloaded sources in DIR
python3 tools/emoji/build_emoji.py --check          # fail if the committed files differ from a fresh build
```

Only the Python standard library is used. The output is deterministic.

`curated_suggest_<lang>.txt` is the hand-written list behind the emoji suggestions (word, then one or two emoji). It is
original to Kaon and released under CC0.
