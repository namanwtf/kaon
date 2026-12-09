# Test data: rules_top1.tsv.gz

`rules_top1.tsv.gz` lists every word of the Hindi list of Kaon's Hinglish dictionary (`hi-latn.kdic`; 23,814 words) with the
first spelling that the spelling rules of `tools/dicts/hinglish_rules.py` give for it (empty where they give none).
`DevanagariRulesTest` checks that the Kotlin port of the rules (`DevanagariRules.kt`) gives the same. It is written by
`tools/voice/build_hinglish_voice.py`, with the voice table `app/src/main/assets/voice/hi-latn-voice.tsv`.

Sources and licence: the words are the Hindi word list of wordfreq 3.1.1 (Robyn Speer, https://github.com/rspeer/wordfreq;
its data is redistributable under CC BY-SA 4.0), filtered as `tools/dicts/build_hinglish.py` does for the dictionary, which
also uses the Dakshina dataset (CC BY-SA 4.0, see `tools/dicts/hinglish/README.md`). The spellings come from the rules
(CC0). This file is therefore licensed **CC BY-SA 4.0** (https://creativecommons.org/licenses/by-sa/4.0/). It is test data
only and is not in the APK.
