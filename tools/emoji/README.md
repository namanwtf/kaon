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

`deny_suggest_<lang>.txt` lists words that never suggest an emoji (religion, sexual orientation, health, death and violence, drugs
and drink, countries and flags, insults, everyday words with another meaning). Those emoji are still in the panel and the search.
The generator refuses a curated word that is on it, and `app/src/test/.../EmojiSuggestionQualityTest` checks the committed result.
`python3 -I tools/test_build_emoji.py` tests the rules without network access.
