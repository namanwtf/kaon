#!/usr/bin/env python3
"""Refresh tools/dicts/offensive/<lang>.txt from the LDNOOBW project (CC BY 4.0).

The files are committed so that build_dicts.py works offline; run this only to update them.
Only single words are kept (the dictionary flag is per word); phrases are dropped.
"""
import os
import sys
import urllib.request

BASE = "https://raw.git" + "hubusercontent.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words/master/"
# our language tag -> LDNOOBW file name
LANGS = {
    "en": "en", "de": "de", "fr": "fr", "es": "es", "it": "it", "pt": "pt", "nl": "nl",
    "sv": "sv", "da": "da", "nb": "no", "fi": "fi", "pl": "pl", "cs": "cs", "ru": "ru",
    "tr": "tr", "ar": "ar", "hi": "hi", "hu": "hu", "fa": "fa", "fil": "fil",
}


def main():
    out_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "offensive")
    os.makedirs(out_dir, exist_ok=True)
    for lang, name in LANGS.items():
        try:
            raw = urllib.request.urlopen(BASE + name, timeout=60).read().decode("utf-8")
        except Exception as e:  # noqa: BLE001
            print("skip", lang, e, file=sys.stderr)
            continue
        words = sorted({w.strip().lower() for w in raw.splitlines() if w.strip() and " " not in w.strip()})
        with open(os.path.join(out_dir, lang + ".txt"), "w", encoding="utf-8") as f:
            f.write("\n".join(words) + "\n")
        print(lang, len(words))


if __name__ == "__main__":
    main()
