#!/usr/bin/env python3
"""Builds Kaon's emoji data files (app/src/main/assets/emoji/) from the Unicode emoji data and the CLDR annotations.

    python3 tools/emoji/build_emoji.py                 # downloads (and caches) the pinned sources, writes the assets
    python3 tools/emoji/build_emoji.py --cache DIR     # keep the downloaded sources in DIR (default: a temp folder)
    python3 tools/emoji/build_emoji.py --check         # build into memory and fail if the committed files differ

Only the Python standard library is used. The output is deterministic: the same sources give the same bytes, so the
committed files can be verified with --check (CI does not need network access for that, only a maintainer who
regenerates the data).

Sources, both from the unicode-org/cldr repository at the tag below (the emoji data file is the copy CLDR keeps for its
own build; the same file is published by Unicode as emoji-test.txt). Licence of both: Unicode License v3
(SPDX Unicode-3.0), a permissive licence: permission is granted to use, copy, modify, merge, publish and distribute the
data files provided the copyright and permission notice appear with the copies or in the documentation. The notice is in
app/src/main/assets/emoji/NOTICE.txt and docs/EMOJI.md. Nothing is taken from any keyboard or from any other emoji list.

  * tools/cldr-code/src/main/resources/org/unicode/cldr/util/data/emoji/emoji-test.txt (Unicode emoji 18.0 test data):
    the emoji, their order, the groups, the English names and which skin tones exist.
  * common/annotations/en.xml and common/annotationsDerived/en.xml (CLDR 49, English annotations): the search keywords of
    every emoji.

Output files (all UTF-8, LF, tab separated; lines starting with '#' are comments):

  emoji.txt       the emoji, in the order the panel shows them, by category:
                    "=smileys"            starts a category (smileys people animals food activities travel objects symbols flags)
                    "<emoji>"             an emoji without skin tones
                    "<emoji>\\t<v1> <v2> <v3> <v4> <v5>"  an emoji with its five uniform skin-tone variants (light .. dark)
                  Only fully-qualified emoji of the Unicode emoji data are listed. Variants whose people have different
                  skin tones (a handshake of a light and a dark hand) are left out, only the five uniform ones are kept.
  names_<lang>.txt  one line per emoji of emoji.txt, in the same order (so the files line up without repeating the emoji):
                    "<name>\\t<keyword>|<keyword>|..."
                  The first non-comment line is "set <n> <hash>": the number of emoji of emoji.txt and the first 12 hex
                  digits of the SHA-1 of its emoji list, so a names file for a different emoji.txt is noticed.
                  Another language is another names file: add its code to LANGS (the CLDR file must exist) and rebuild.
  chat_<lang>.txt  chat words and short phrases from tools/emoji/curated_chat_<lang>.txt (CC0, see its header):
                    "<word> [<word>...]\t<index> [<index>] [p<n>] [t] [w]"   "t": a topic (its emoji stays for a few more words
                    of the sentence); "w" as in suggest_<lang>.txt; "p<n>" on a phrase: its last word may be offered from its
                    first n letters, worked out for that word as for suggest_<lang>.txt (see phrase_starts()); a phrase with
                    "x" and no emoji ("rain check") offers nothing and keeps a topic word in it from counting as one.
                    The first non-comment line is "set <n> <hash>".
  suggest_<lang>.txt  the words that suggest an emoji while typing (the "Suggest emoji" setting), one line per word:
                    "<word>\t<index> [<index>] [p<n>]"   one or two emoji, as zero-based positions in emoji.txt, best first;
                    "p<n>" (optional): the word may already be suggested after its first n letters (see prefix_starts())
                    "w" (optional): the word begins another common word ("late", later): offered after its space, not while typed
                    (see waiting_words()); Kaon 0.1.6's rules ("Fewer emoji suggestions") do not read it
                  The first non-comment line is "set <n> <hash>" like the names file. Words are folded (lower case, accents
                  and apostrophes removed). A word gets a suggestion only if
                    - tools/emoji/curated_suggest_<lang>.txt (written for Kaon, CC0) lists it: every common word is there on purpose, or
                    - it is the whole name of an emoji ("pizza", "taco": derive_suggestions()), is not among the most frequent
                      words of the language (swipe/src/test/resources/swipe/en_wordfreq_50k.tsv, top 2,000), and the emoji is not a
                      person, a symbol or a flag.
                  Nothing is derived from keywords or from parts of names. tools/emoji/deny_suggest_<lang>.txt (religion, sexual
                  orientation, health, death and violence, drugs and drink, countries and flags, insults, and everyday words with
                  another meaning) removes any word, and the generator stops if the curated file names one. Those emoji stay in
                  the panel and in the search. Another language: add curated_suggest_<lang>.txt, deny_suggest_<lang>.txt and its
                  code to LANGS.
"""
import argparse
import hashlib
import os
import re
import sys
import tempfile
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET

CLDR_TAG = "release-49"
RAW = "https://raw.githubusercontent.com/unicode-org/cldr/" + CLDR_TAG + "/"
EMOJI_TEST = ("tools/cldr-code/src/main/resources/org/unicode/cldr/util/data/emoji/emoji-test.txt",
              "795882e52a15dfb97e2cbc42037b7ebf58fc58d4bf17af28db6a3bd84c4ad79b")
# language code -> [(CLDR path, sha-256), ...]: the annotations and the derived annotations (hair colours, gendered and
# right-facing variants that CLDR derives from the others), the later file does not override the earlier
LANGS = {
    "en": [
        ("common/annotations/en.xml", "14d0e9bb5003c085250df4ac7bd7ba1e26d92e74174d7a3a2f42dc16e07fb155"),
        ("common/annotationsDerived/en.xml", "a4a6c1a4c341d94179cb116623c5f44c47400a5bc55da483423ef7430ecf622e"),
    ],
}
UNICODE_VERSION = "18.0"

# The names and search keywords in the other languages of Kaon's layouts: layout language -> (CLDR locale, sha-256 of
# common/annotations/<locale>.xml, sha-256 of common/annotationsDerived/<locale>.xml), all from the same CLDR tag and under
# the same licence as the English files. The file written is names_<layout language>.txt; the keyboard reads the one of its
# layout's language (names_hi_latn.txt for Hinglish) and falls back to English. Norwegian Bokmål is CLDR's "no". The name of
# an emoji is CLDR's spoken name ("tts") in that language; an emoji the language has no annotation for (or one marked to
# inherit, "↑↑↑", as Hinglish does for many) gets the English name and keywords, so no emoji is nameless.
NAME_LANGS = {
    "ar": ("ar", "818b10e50a5e81a05603f088aba6746584f88a03bb290b1fcf78b792b916de43", "a4260d541919c459b8adc9e125e7410a42114dee12f75b32766cca3dba54290d"),
    "bg": ("bg", "090ee3d749929105e07d829ca9d6eecff5e7c637dcf0869984426f29e6b104fc", "4e852c1273bd10886f6772c014e11a15537c4e99c664d2ac6b1471ffd5934aee"),
    "ca": ("ca", "687bdc0f4723228fd1d2f953f71179e28287c44d6c486b786d08bcecdfc8e793", "8e36d8ff57c9f3ca51288411ed0845a8107673f9328f374a745a709a4f0db46f"),
    "cs": ("cs", "89a1f9db41e310fd71d0e2fdde63d9b0d783d5c2f2373d00f83639cfca90ce78", "4e34aa1e3d9fa5f8cdfaf6360f66c3e0f8fe7b48785811292c8302195f9223a8"),
    "da": ("da", "ea70ab0e6e254760fefb3b4ba5e042ed769244959dc739564b613dd09a4dc14d", "723e6053b7667801e80595bab697b142cdf46e7962aedebdff86d9c10e9090fb"),
    "de": ("de", "af724a245fc334274db3f6c0b15189d54d1fb339bc60599407baab6079925b88", "d2b2d279c353cd2b0e29c908339b5536e665436c3fe362e38554ee3a2d15f7d8"),
    "el": ("el", "69ad259c476bf64f21394d25bf57ca29b6a5561ff750226fd4ca049d20802739", "618aaaa2c6116b4e8f711f112b1715e813852ea72ff0e4c60d0f2a9d575e574f"),
    "es": ("es", "af090fb0b18517b5692a710e74ff52dcbffe1c18ff5de54e35d8e5f3ba97edd7", "f436e202a35e123c53afce849662bb6ac8b14bc4225a378394cc00502c5c4aa8"),
    "fi": ("fi", "ddcdc2d4226ab81900d29bfcc837654078b4c56068c7823e415613aa3014db6c", "1688513ce95ef8f0c711e26f55b5a9449627f5ce027ffc9e1431b054f72191d9"),
    "fil": ("fil", "842914f44c41cdd8c191a66dac7259122669ff6aebe6f4b787f1a641a5f72d5b", "270605dd93fb2daf84793696c75c4e4f7507c454382e0781f8c9b61c019a31d4"),
    "fr": ("fr", "0260cb3610c3c3a0aea24093f679f18e8e8f4bb42c8093aac7608ebbde70a6d5", "68162c5d006c308b1ed99c6dfc8cdebe611e55ccd0addddfe375dce2510d0fcc"),
    "he": ("he", "3e5495988601ecbb31e7ddfe048766f0439467b6281b9b3cb3736d73087caf06", "bf9c80527cb63cdf198160cff449198ecb0a56f4edaf971718da392d47310ed8"),
    "hi": ("hi", "c86d28c1ad8aadc2e087d230ac3dab36bd974798782d24d8583dfb6ad9ff99a0", "0efcaeca75876119d93cb09630ab6af55453a9281feff823a542b0688fe8fdd7"),
    "hi_latn": ("hi_Latn", "e1f42ccc4bc11658cf136d673b43fd5e44d8117c947caaed0940b3f0ee8849c5", "eae6eb13461896bd235c8b6013a13cd4dd97041ffcb0d296ba4619b85d8c4b75"),
    "hu": ("hu", "25727079e3328262e72beed62d1a4a574bbc1fbb88778eadbf2e8dcb194f47c1", "6aec7f7ebca4a6b18125fb395218da524611c630f38246bbda996e5697f853cc"),
    "id": ("id", "05aca0ed4d49fbdf231e658d9d3956a7896527cad6444fcd912f0dc2346d6f64", "1f369ed34456ec7ee3f2597bbd48536d8c71590810683f1acc82c312ffc5e4d8"),
    "is": ("is", "4a05b31186043a38c90c4f76b63932070d99b278719d490eb315aed75c910c65", "229562c0e542ba409c4c650263e504bca98d54e15686ce54c3afa3b8f0d83e26"),
    "it": ("it", "80488694c4a6428d725de005a875fb8dd199f1c5d290522648a988a724aaf1ff", "4da3e936bf05488b07139ba6f67703c53de2a53e5393c50a4f7b035a4689c5fd"),
    "lt": ("lt", "0a0fd3c479c8d1070d03cf510dc4e453688f1dc5f4123048bf72bcef9f887fdc", "c03367925d70bb3ce11f60dbeba0f2f7e12163e533cf01a662df4daba86c563b"),
    "lv": ("lv", "72ddc075f1cd7f2351bf99705ecde7059c93add61f3608c4cd36c593d77caf60", "5b4d7c6d04521edcb4ed209a8660d42b2f3a8274083211165f4c08c82d2f2da1"),
    "ms": ("ms", "361d1f784ae5de82297024f280e0f703467e03a3d330db8d71be9493e4f8b2d1", "887085c6c58307ef858849bc63e1956fb0e77c1d6b57283d190c91f0e239de55"),
    "nb": ("no", "505919747510fb8685f3b920ff8478449e93d17c9a71693784d2a803098d0d21", "2e3aa74170cfbd78d2a2e363a4d86ce07cda0e6830430cd2e68591f682e3c777"),
    "nl": ("nl", "3a5cb016c557a2175855c392d753eb7d28a2b11f817d6c0e151a0bba50cfa162", "0dfd098f7358030d96046bf005b90a1e7f146456934fb40a93e29ff1c9f712d2"),
    "pl": ("pl", "eeec2511a6552995f294ed113fe977f8fdc66df34410ed0463380d14ad0376a6", "c40d0eb42e699fcf739e775775dfc680912dd7210f635ed6d439d72c8e65104b"),
    "pt": ("pt", "aa680b9ef75ac15843cb39cada6b7fd7f0bb1a8084bd237252bbc79fe1a8a336", "253bfeefb239a8b92d6987abc2c9ea29b254123679e30b98a4045dedd7e47ab0"),
    "ro": ("ro", "00da0cb6944195b3bf187fc59c96761b6db9c28c920e64300d157f2769604d29", "0c830db1341e75fc231a28bf3b18e64231f40e71c60af44d6f2070814ecedf64"),
    "ru": ("ru", "4567afe74b0b65a1f07ce259867cd9b4b30901d56b8464be5d748873f97e792c", "509fc079decc3ae19a0fbdd7426d5cdd8dfc3d3038dc473115882f052b23f5f3"),
    "sk": ("sk", "25f2eaa7e9fb50e7a08bfa848fac3b8b1bcedca1089dbf414b832c8a10150fb1", "987e39708f77272eaf0d7413620628239c22125bab90c708f530037713279c11"),
    "sl": ("sl", "14c3744fe86602a537396ce83e7f36a1eeb64b1d39b8bd99a799b8f075d809d3", "f33bd523288da02e01fd712aa0d50e405be5c49436cfce996522f04828fa4a9a"),
    "sv": ("sv", "b74f191fc6df0f947f767252a4b2a37e87e02709d98e0ebd757f45d0b8e8b92a", "de1ee29791d9bc2f448c688612a4a1c4620def79849c5d0621da796ab0d86ac3"),
    "tr": ("tr", "903d227cefd905301157fe2f3fac20db905b173ce254586d727d5efee4570909", "a85c756e6736963d17e4a3c63ee90378ec6f565be712155174571601c75c7f13"),
    "uk": ("uk", "1247fc11f058a65a7c63c1766d611b58e5f22d3ec6e47d8656e195b1c1ac70cc", "387eb4b9d70cb7e049856b3cba2e504610080c5d9889351f7a07d22826c46d1f"),
    # the Indian languages after Hindi (after 0.1.30); their Latin-letters layouts (bn_translit_qwerty...) use the English names
    "bn": ("bn", "9b7bf4bd7b5deafd4370c5085d9a6a5e04029e21c005ace782fbd54c937fca1d", "46aafaaf8b74f17773cce1bac76dbd09d23611a5cfa34915fd017fd9ef26295e"),
    "mr": ("mr", "7b0c2df1cb4248cb1fed35a1f52db668505e6b88749efae79435a6d569f61cbf", "308430dc2de3f7f45823d6c765f919023d8b239309ce35f4ec15e48418166239"),
    "ta": ("ta", "2b3d93c8ef4e1f185c74900cb1141992728fd956d14d41bd0eaa84b5decc3302", "0dcffbea9d83416655a511d88c73b322fa641bce62268d35562978e12f699c82"),
    "te": ("te", "dcd5beaa30b90cc2c59babfc3e45fef3b48b0425ed19e016a349d6cfee438cf9", "5fbdc7afef9ad247b572b6de22bcba18eccf50f14b4c2d96b3d6fa555e373508"),
    "gu": ("gu", "4398e53da8d62137fa9c8994ad7b6d8e01c76d92c318154865f6a7eb59e47cc1", "c031ea8e3be30a2b91b6de8ddcba5103a5bec3077270b146bceb4cd51bdcfe24"),
    "kn": ("kn", "546fe8077fb22506ecc4b805c33c8c9de46533cb0e435c2c771561de108f74ed", "40386459f58bdd71971b886989448131876b22d78627b723abd77714d3573519"),
    "ml": ("ml", "dc715654a2505f407a1c6cd82ac312b7c60f6a1fb814484662c2e693a71b96ec", "c13a064ef79c2eaf88f9fd80604ef7107678511ea49ce6497d99084cd17a4729"),
    "pa": ("pa", "33b67a25a4c0a2f80cdab7ba364c87e6045b80cd0d9cb28e1f2c8c298eece366", "beed435c472a878bb17a7ef662404d4b5d5f3a3e577b13c2e6e757c24237d08c"),
    "ur": ("ur", "05c34a364bbeff1e6cbcfd0bab6a29675a6bef5eec79294efe827527e4c97e39", "a227f55e228c352f0914946ee5b10cffebc656f76fd1b949472aaee8573609db"),
    # the languages after the Indian ones (after 0.1.30); Croatian, Bosnian and Serbian each have their own names
    "vi": ("vi", "3fffc2f2e662330cb965e5be13b8224e417822ad0b20ae0b8f205f098a212cb0", "bc0dd605678bee7f8b0af81f30f41c27a51de02b894b39d9f7379233c3ede274"),
    "hr": ("hr", "c49efb90949ec6ce23391f2c028e4ebfe50c5497bfb1b42f89962a9aba03b8c7", "3c6da1d6d0dbadda03b000b4529a5ee86ba173d51c319543551d89042294bcfc"),
    "bs": ("bs", "0e3ecda98a02ad99d0edf62849ea352a53ae0c7e1d141fe469f631e401f46dbf", "0793dfa82f9335a3b2905101d5f23065838a59e6af29f386c3de2877a39b24c1"),
    "sr": ("sr", "6931624315324f4140ecf78bd0e1d76af08e59fe7c4be0de6ebf46c42be511eb", "c608974e3a4504b067769bd111fe49096386254934d2e9580cd48ccb41bec6e5"),
    "sr_latn": ("sr_Latn", "c887439b24316897e995c7c9e63ab1460b806872e6550336e70d5f2dc25a836a", "6884b642339297d559530c51b3171597573c21cc0b4f1eb267d0011c58f0726b"),
    "az": ("az", "d11728c373e471e2fbc61ea430f1e0b27f7b6132cb3393683bcfc1ed4751ca5a", "71c946a2e8519fd6633a5c4d652ec65e3eeb5bccff3cf887733b286f2d4e08cd"),
    "uz": ("uz", "7b78baf5f926abc1881e71f4173529204371f25aef49bc453dc8c70abc8767d4", "5e4fec0aee958ba7aead82e9ceab4bdf93e6351c956607fe0c95d46128f95282"),
    "sw": ("sw", "670c86e4c276f6bca496bf2a3794e9367fcbacf8a39b32961f440a410bd85ba5", "58a69f9374cf8e2fe89bd5ae481937260e6f23ffae4551924692f7ee8783ef78"),
    "eu": ("eu", "c8389cdcf3789542945d12a704a791aaf878d0f6aaedf885548f9e6a7c684c77", "b392ceb5f2358f73915b982fef36ef9d9d7c319740018b1c8982865fbf310780"),
    "gl": ("gl", "d3f2825d5b6ec2e9a9b761ad6e463d5de72c8b8e9dfe0afc60f90877e8bbb267", "50f7b144d39752dd518056b19299e268541dd6ce58e2c8f3e49d4fcc8caa17c7"),
    "cy": ("cy", "c7ceb80b8985805d8270fccaf14fc3d9bc8565827f1c455b6ad09f1caf5719c1", "c0c65e5a4295becc6f8c404fdff9586bddd42ab4c8c6684d4e4ca1ea1da2e9ce"),
    "ka": ("ka", "7222c832c1ca9a01fdd83d32f75b5eb0ddb071d58705e2362a479cdede697946", "5b8d6bbf7ac2eb410cb12ef47e4117803d1cbbe89bfd6c2cdd527ed339e91edb"),
    "hy": ("hy", "bead4c0c0c27d412a282c8ea4625d8718b370905dde1ff29a09cd9e5747a9011", "30577c7f9307cc3546e61cef41ab963db830dc02fcb4856e82d89a0d6a0f213c"),
    # Korean: not in the APK, in its "emoji in your language" download (tools/emoji/emoji_packs.py); the search composes the
    # keys into Hangul syllables as the layout does. Japanese and Chinese keep English: their keys type romaji and Pinyin,
    # which names written in kanji and Hanzi cannot be searched with.
    "ko": ("ko", "a218aeb90eb919826ed8bddc174941ba45713e03be87ae11f8d0529363c3a2e6", "f03e72542e5178babfa085aeabda6e33f88191a41164c7806ebf6e07701d392c"),
}
INHERIT = "↑↑↑"
# Locales whose parent is English: CLDR names only what differs (Hinglish names 618 of the 1,923 emoji itself), the rest is English.
INHERITS_ENGLISH = {"hi_Latn"}

# Unicode group name -> Kaon category, in the order the panel shows them.
GROUPS = [
    ("Smileys & Emotion", "smileys"),
    ("People & Body", "people"),
    ("Animals & Nature", "animals"),
    ("Food & Drink", "food"),
    ("Activities", "activities"),
    ("Travel & Places", "travel"),
    ("Objects", "objects"),
    ("Symbols", "symbols"),
    ("Flags", "flags"),
]
GROUP_TO_CAT = dict(GROUPS)
TONES = [0x1F3FB, 0x1F3FC, 0x1F3FD, 0x1F3FE, 0x1F3FF]
VS16 = 0xFE0F

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "emoji")


def fetch(rel, sha, cache):
    os.makedirs(cache, exist_ok=True)
    path = os.path.join(cache, rel.replace("/", "_"))
    if not os.path.exists(path):
        req = urllib.request.Request(RAW + rel, headers={"User-Agent": "kaon-emoji-build"})
        with urllib.request.urlopen(req, timeout=60) as r, open(path, "wb") as f:
            f.write(r.read())
    with open(path, "rb") as f:
        data = f.read()
    got = hashlib.sha256(data).hexdigest()
    if got != sha:
        sys.exit("%s: sha-256 is %s, expected %s (delete %s to download it again, or update the pin deliberately)" % (rel, got, sha, path))
    return data.decode("utf-8")


def text_of(cps):
    return "".join(chr(c) for c in cps)


def norm(cps):
    """The emoji without variation selectors and skin tones: how a base emoji and its variants are matched."""
    return tuple(c for c in cps if c != VS16 and c not in TONES)


def parse_emoji_test(src):
    """Returns {category: [(cps, name, {tone_index: cps})]} for the fully-qualified emoji, variants folded into their base."""
    cats = {c: [] for _, c in GROUPS}
    group = None
    entries = {c: [] for _, c in GROUPS}  # category -> [(cps, name)] in file order, tone variants included
    for line in src.splitlines():
        m = re.match(r"# group: (.+)$", line)
        if m:
            group = m.group(1).strip()
            continue
        if not line or line.startswith("#"):
            continue
        m = re.match(r"([0-9A-F ]+?)\s*;\s*(\S+)\s*# \S+ E[0-9.]+ (.+)$", line)
        if not m:
            sys.exit("unreadable line: " + line)
        cps = tuple(int(x, 16) for x in m.group(1).split())
        status, name = m.group(2), m.group(3)
        if status != "fully-qualified" or group not in GROUP_TO_CAT:
            continue  # components (skin tone swatches, hair), minimally-qualified and unqualified forms
        entries[GROUP_TO_CAT[group]].append((cps, name))
    for cat, items in entries.items():
        bases = {}  # normalised key -> index in cats[cat]
        for cps, name in items:
            tones = [c for c in cps if c in TONES]
            if not tones:
                bases[norm(cps)] = len(cats[cat])
                cats[cat].append([cps, name, {}])
        for cps, name in items:
            tones = [c for c in cps if c in TONES]
            if not tones:
                continue
            if len(set(tones)) != 1:
                continue  # people of different skin tones: not offered
            idx = bases.get(norm(cps))
            if idx is None:
                sys.exit("skin tone variant without a base emoji: " + text_of(cps))
            cats[cat][idx][2][TONES.index(tones[0])] = cps
    for cat, items in cats.items():
        for cps, name, variants in items:
            if variants and sorted(variants) != [0, 1, 2, 3, 4]:
                sys.exit("%s has %d uniform skin tone variants, expected 5" % (text_of(cps), len(variants)))
    return cats


def parse_annotations(src):
    """CLDR annotations: {emoji without variation selectors: [keywords]} (CLDR already removes U+FE0F from its keys)."""
    root = ET.fromstring(src)
    out = {}
    for a in root.iter("annotation"):
        if a.get("type") == "tts":
            continue
        cp = a.get("cp", "").replace(text_of([VS16]), "")
        out[cp] = [k.strip() for k in (a.text or "").split("|") if k.strip()]
    return out


def parse_tts(src):
    """CLDR spoken names: {emoji without variation selectors: name}."""
    root = ET.fromstring(src)
    out = {}
    for a in root.iter("annotation"):
        if a.get("type") != "tts":
            continue
        cp = a.get("cp", "").replace(text_of([VS16]), "")
        name = (a.text or "").strip()
        if name:
            out[cp] = name
    return out


def clean_keywords(kws):
    return [k for k in kws if "\t" not in k and "|" not in k and "\n" not in k]


def lean_keywords(name, kws):
    """The keywords without those the name already says: a keyword that is the name, or one word of it, is found by the name.
    The keyboard's search splits names and keywords into words the same way (letters and digits), so nothing is lost."""
    words = set(w for w in re.split(r"[^\w]+", name.lower()) if w)
    out = []
    for k in kws:
        kl = k.lower()
        if kl == name.lower() or kl in words:
            continue
        out.append(k)
    return out


def other_names(lang, locale, ann_sha, derived_sha, order, english, cache):
    """names_<lang>.txt for a language other than English: CLDR's spoken name and keywords, English where it has none."""
    ann, tts = {}, {}
    for d, sha in (("annotations", ann_sha), ("annotationsDerived", derived_sha)):
        src = fetch("common/%s/%s.xml" % (d, locale), sha, cache)
        for k, v in parse_annotations(src).items():
            if v and v != [INHERIT]:
                ann.setdefault(k, v)
        for k, v in parse_tts(src).items():
            if v != INHERIT:
                tts.setdefault(k, v)
    out = [
        "# Kaon emoji names and search keywords (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
        "# Source: CLDR %s annotations/%s.xml and annotationsDerived/%s.xml, English (names_en.txt) for emoji it does not name;"
        " Unicode emoji %s. Licence: Unicode License v3, see NOTICE.txt." % (CLDR_TAG, locale, locale, UNICODE_VERSION),
        "# An empty line: the emoji has no name in this language, the English one is used.",
        "set %d %s" % (len(order), english["digest"]),
    ]
    own = 0
    for s, _ in order:
        key = s.replace(text_of([VS16]), "")
        en_name, en_kws = english["lines"][s]
        kws = ann.get(key)
        name = tts.get(key)
        if kws is None and name is None:
            out.append("")  # an empty line: the keyboard uses the English name and keywords (it reads names_en.txt too)
            continue
        own += 1
        name = (name or en_name).replace("\t", " ")
        out.append(name + "\t" + "|".join(lean_keywords(name, clean_keywords(kws if kws is not None else en_kws))))
    if own < len(order) * 0.6 and locale not in INHERITS_ENGLISH:
        sys.exit("%s: only %d of %d emoji are named in CLDR %s" % (lang, own, len(order), locale))
    print("%s: %d emoji, %d named in CLDR %s, the rest in English" % (lang, len(order), own, locale))
    return "\n".join(out) + "\n"


# Words that are too common (function words, very general words) to suggest an emoji, in every language file the same
# English list is applied to the derived entries only; the curated file is trusted.
STOP = set("""
the and for with from that this these those there their them they then than what when where which while who whom whose why
how all any are was were has have had not but you your yours our ours his her hers its out off over under into onto upon
about above across after against along among around before behind below beside between beyond down during except inside
near next outside past since through throughout till toward towards until upward within without can could would should
will shall may might must did does doing done get got let just also very too only own same such some more most much many
few other another each every both either neither one two three four five six seven eight nine ten first second third last
new old big small little long short high low top bottom left right front back side face man woman men women person people
boy girl male female adult child children mark sign symbol button square circle shape sign key mark point line
type kind part whole piece thing stuff item object way use used using make made making take took taken give gave given
come came going went gone see saw seen look looks looking want like need let say said tell told ask asked
now here still even ever never always often again once soon already yet maybe really quite rather
bag bags arrow drops drop print root level hail ring mean well light talk hands hand location easy clearly creative suit
links link seat worker trim watch list mild wonder cards card shot drip beat wave float search action glow shine cycle
energy plant queen speak silence stress fail rage memo pin fork forest mercy neck feelings convenience comfortable
casual danger beauty disease writing paying worldwide classical manual liquid cooked cooking creative colorful
relaxed suspicious annoyed uneven grateful clouds stunned dying lust troops shedding sting wonder zest arrivals
hands story paper plate cover house home work room place table door window floor road street city town world
free open close closed open full empty fresh clean hard soft hot cold warm cool dry wet fast slow quick
good bad best better worse worst nice great fine true false real fake safe sure ready busy
time day days week month year years night morning evening today tomorrow yesterday hour minute
call calls help love like play game games point score win lose private bar view round extra send weight gear opening bare force mistake evidence repairs flash incoming outdoors
""".split())

# tier C is for concrete things: smileys keywords are fuzzy, the curated file covers those
COMMON_WORDS = "swipe/src/test/resources/swipe/en_wordfreq_50k.tsv"
COMMON_TOP = 2000

TIER_CATS_SKIP = ("people", "symbols", "flags")


def fold_word(w):
    """The folded form of a word: lower case, accents and apostrophes removed, a trailing possessive dropped.
    Kaon's Kotlin side (TextFold) folds typed words the same way."""
    w = unicodedata.normalize("NFD", w.lower())
    w = "".join(c for c in w if not unicodedata.combining(c))
    for suffix in ("'s", "’s", "ʼs"):
        if w.endswith(suffix):
            w = w[: -len(suffix)]
    for a in ("'", "’", "ʼ", "`"):
        w = w.replace(a, "")
    return w


def words_of(text):
    out = []
    for raw in re.split(r"[^\w'’ʼ]+", text):
        w = fold_word(raw)
        if len(w) >= 3 and re.fullmatch(r"[a-z0-9]+", w):
            out.append(w)
    return out


def read_word_list(path):
    """A word list file: words separated by spaces, comment lines start with '# '. Returns the folded words."""
    out = set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("# ") and line != "#":
                out.update(fold_word(w) for w in line.split())
    return out


def common_words(path, limit):
    """The first [limit] words of the English test lexicon (most frequent first), folded."""
    out = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            out.append(fold_word(line.split("\t")[0].split()[0]))
            if len(out) >= limit:
                break
    return set(out)


def derive_suggestions(order, cat_of, names, deny, common):
    """Words -> up to two emoji indices, derived from the English names: only the words that are the whole name of an
    emoji ("pizza", "taco", "banana"), as a plain single word, and only for things, animals, food, places and activities.
    Nothing is derived from keywords or from parts of names, from people, symbols or flags, from the deny list
    (tools/emoji/deny_suggest_<lang>.txt) or from the most frequent words of the language: those are suggested only when
    the curated file names them, so every common word has been looked at by a person."""
    out = {}
    for i in range(len(order)):
        if cat_of[i] in TIER_CATS_SKIP or ":" in names[i]:
            continue
        nw = words_of(names[i])
        if len(nw) != 1 or fold_word(names[i]) != nw[0]:
            continue
        w = nw[0]
        if w in STOP or w in deny or w in common:
            continue
        out.setdefault(w, [])
        if len(out[w]) < 2:
            out[w].append(i)
    return out


PREFIX_MIN = 4
ENDINGS = ("", "s", "es", "d", "ed", "ing", "er", "ers", "y", "ies")


def prefix_starts(words, lexicon):
    """word -> the shortest typed prefix (at least PREFIX_MIN letters, shorter than the word) at which the word may already be
    suggested, or no entry. A prefix qualifies only if no word of [lexicon] (the 50,000 most frequent words) starts with it
    unless that word is the suggested word with an ending ("birthd" for birthday: only birthday and birthdays begin with it),
    so a common word that merely begins like the suggested one ("compa" for company, compass) never shows its emoji."""
    out = {}
    lex = sorted(lexicon)
    for w in words:
        for n in range(PREFIX_MIN, len(w)):
            pre = w[:n]
            clash = False
            for c in lex:
                if c.startswith(pre) and not (c.startswith(w) and c[len(w):] in ENDINGS):
                    clash = True
                    break
            if not clash:
                out[w] = n
                break
    return out


# the "p<n>" and "w" marks are worked out against the test lexicon (COMMON_WORDS); the shipped files say so
LEXICON_NOTE = ("# p<n> and w are worked out from the most frequent English words in %s, derived from wordfreq data "
                "(https://github.com/rspeer/wordfreq, CC BY-SA 4.0) via the CleverKeys lexicon; no word list is shipped." % COMMON_WORDS)

WAIT_TOP = 20000
# endings after which a longer word is still the same word ("pizzas", "coolest"); not "y": "read" and "ready" are two words
WAIT_ENDINGS = ("", "s", "es", "d", "ed", "ing", "er", "ers", "est", "ier", "iest")


WAIT_MARGIN = 10


def word_frequencies(path, limit):
    """{folded word: frequency (0..255, a log scale)} of the first [limit] words of the English test lexicon."""
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            parts = line.rstrip("\n").split("\t")
            w = fold_word(parts[0].split()[0])
            out.setdefault(w, int(parts[1]) if len(parts) > 1 and parts[1].strip().isdigit() else 0)
            if len(out) >= limit:
                break
    return out


def waiting_words(words, freq):
    """The words that begin another common word about as frequent as themselves ([freq], the 20,000 most frequent words, on
    its log scale within WAIT_MARGIN): "late" (later), "hi" (him), "cat" (catch), "star" (start). While such a word is typed it
    may well become the other word, so its emoji waits for the space ("w" in the file). A word followed only by an ending
    ("pizzas", "coolest"), or whose longer words are much rarer than itself ("lol": lola, "love": lovely), does not wait."""
    import bisect
    lex = sorted(freq)
    out = set()
    for w in words:
        own = freq.get(w, 0)
        i = bisect.bisect_left(lex, w)
        while i < len(lex) and lex[i].startswith(w):
            c = lex[i]
            if c != w and c[len(w):] not in WAIT_ENDINGS and freq[c] >= own - WAIT_MARGIN:
                out.add(w)
                break
            i += 1
    return out


def parse_curated(path, order):
    """tools/emoji/curated_suggest_<lang>.txt: "word emoji [emoji]" lines -> {word: [index]}. Every emoji must exist."""
    pos = {}
    for i, (s, _) in enumerate(order):
        pos.setdefault(s.replace(text_of([VS16]), ""), i)
    out = {}
    if not os.path.exists(path):
        return out
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split()
            w = fold_word(parts[0])
            if len(w) < 2 or not re.fullmatch(r"[a-z0-9]+", w):
                sys.exit("%s:%d: unusable word %r" % (path, n, parts[0]))
            idx = []
            for e in parts[1:3]:
                k = e.replace(text_of([VS16]), "")
                if k not in pos:
                    sys.exit("%s:%d: %r is not in the emoji list" % (path, n, e))
                if pos[k] not in idx:
                    idx.append(pos[k])
            if not idx:
                sys.exit("%s:%d: no emoji" % (path, n))
            out.setdefault(w, idx)  # the first line of a word wins
    return out


CHAT_MAX_WORDS = 4


def phrase_starts(keys, lexicon):
    """phrase -> the letters of its last word from which the phrase may be offered while that word is typed (as prefix_starts()
    works it out for a single word: never where a common word, the typed letters themselves included, merely begins like it:
    "have a good week" is not "have a good weekend"). Single words and blocking phrases get none."""
    lasts = sorted({k.split(" ")[-1] for k in keys if " " in k})
    starts = prefix_starts(lasts, lexicon)
    return {k: starts[k.split(" ")[-1]] for k in keys if " " in k and k.split(" ")[-1] in starts}


def parse_chat(path, order, deny):
    """tools/emoji/curated_chat_<lang>.txt: "<one to four words> = <emoji> [<emoji>] [topic]" lines ->
    {folded words joined by one space: ([index], topic)}. Every emoji must exist. "<two to four words> = -" is a phrase that
    offers nothing (an empty index list) and keeps a topic word in it from counting ("rain check"). A line holding a word of the deny list must
    start with "!" (the entry was looked at as a whole); without it the generator stops. Returns (entries, allowed), allowed
    being the entries that needed the "!"."""
    pos = {}
    for i, (s, _) in enumerate(order):
        pos.setdefault(s.replace(text_of([VS16]), ""), i)
    out = {}
    allowed = set()
    if not os.path.exists(path):
        return out, allowed
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if " = " not in line:
                sys.exit("%s:%d: no ' = ' in %r" % (path, n, line))
            left, right = line.split(" = ", 1)
            bang = left.startswith("!")
            words = [fold_word(w) for w in left.lstrip("!").split()]
            if not 1 <= len(words) <= CHAT_MAX_WORDS or any(not re.fullmatch(r"[a-z0-9]+", w) for w in words):
                sys.exit("%s:%d: unusable words %r" % (path, n, left))
            key = " ".join(words)
            denied = [w for w in words if w in deny]
            if denied and not bang:
                sys.exit("%s:%d: %r holds words of the deny list (%s); start the line with '!' if the whole entry is fine"
                         % (path, n, left, ", ".join(denied)))
            if bang and not denied:
                sys.exit("%s:%d: '!' on an entry without a word of the deny list" % (path, n))
            parts = right.split()
            if parts == ["-"]:
                if len(words) < 2:
                    sys.exit("%s:%d: only a phrase can block" % (path, n))
                if key in out:
                    sys.exit("%s:%d: %r is listed twice" % (path, n, key))
                out[key] = ([], False)
                continue
            topic = bool(parts) and parts[-1] == "topic"
            if topic:
                parts = parts[:-1]
            if not 1 <= len(parts) <= 2:
                sys.exit("%s:%d: one or two emoji expected" % (path, n))
            idx = []
            for e in parts:
                k = e.replace(text_of([VS16]), "")
                if k not in pos:
                    sys.exit("%s:%d: %r is not in the emoji list" % (path, n, e))
                if pos[k] not in idx:
                    idx.append(pos[k])
            if key in out:
                sys.exit("%s:%d: %r is listed twice" % (path, n, key))
            out[key] = (idx, topic)
            if bang:
                allowed.add(key)
    return out, allowed


# ---- emoji suggestions in the other languages (the "emoji in your language" downloads, docs/EMOJI.md) ----
#
# Each language below gets suggest_<lang>.txt and chat_<lang>.txt like English, from its own hand-written lists (CC0):
# tools/emoji/curated_suggest_<lang>.txt, curated_chat_<lang>.txt and deny_suggest_<lang>.txt. They are not in the APK but in
# the language's small download (tools/emoji/emoji_packs.py pins them in app/src/main/assets/emojipacks.tsv); English stays
# as it is. Their words are folded the "wide" way (fold_wide: any script, accents removed only from Latin letters), which the
# file says with "@fold<TAB>wide", so the keyboard folds what is typed the same way (TextFold.foldWide). A curated chat file
# may start with "@not <words>" (the words after which nothing is offered: "no", "nunca") and "@plural <endings>" (endings
# that are the same word: "s es"); both are copied into suggest_<lang>.txt, folded.
#
# The words derived from emoji names (as English does for "pizza", "taco") come only from the emoji English derives them
# for (concrete things, animals, food, places, reviewed there), and only when the language's own CLDR spoken name of the
# emoji is one word, not among its 2,000 most frequent words and not on its deny list. The "p<n>" and "w" marks and the
# most frequent words come from the language's own dictionary (app/src/main/assets/dicts/<dict>.kdic, CC BY-SA 4.0, built
# from wordfreq data): no word list is shipped.
#
# language -> (CLDR names language of NAME_LANGS, dictionary, endings that leave a word the same word for the "p<n>" marks)
SUGGEST_LANGS = {
    "es": ("es", "es", ("", "s", "es")),
    "fr": ("fr", "fr", ("", "s", "x", "e", "es")),
    "de": ("de", "de", ("", "e", "en", "n", "s", "es", "er", "ern")),
    "it": ("it", "it", ("", "a", "e", "i", "o")),
    "pt": ("pt", "pt", ("", "s", "es")),
    "nl": ("nl", "nl", ("", "s", "en", "e")),
    "hi": ("hi", "hi", ("",)),
    "hi_latn": ("hi_latn", "hi-latn", ("",)),
    "ru": ("ru", "ru", ("", "а", "у", "ы", "и", "ом", "ой", "е")),
    "tr": ("tr", "tr", ("", "lar", "ler", "ı", "i", "u", "ü")),
    "pl": ("pl", "pl", ("", "a", "u", "y", "i", "e", "ów", "ami")),
    "id": ("id", "id", ("", "nya")),
    "ko": ("ko", "ko", ("",)),
}
WIDE_SPECIAL = {"ı": "i", "İ": "i", "ł": "l", "Ł": "l", "ß": "ss", "ẞ": "ss", "ё": "е", "Ё": "е", "\u0901": "\u0902"}
WIDE_DROP = {"\u093c", "\u200c", "\u200d", "'", "’", "ʼ", "`"}
WIDE_KEEP = {"Lu", "Ll", "Lt", "Lm", "Lo", "Nd", "Mn", "Mc"}
MAX_WORD = 24  # TextFold.MAX_WORD


def is_latin_letter(c):
    o = ord(c)
    return "a" <= c <= "z" or "A" <= c <= "Z" or 0xC0 <= o <= 0x24F or 0x1E00 <= o <= 0x1EFF


def fold_wide(w):
    """The folded form of a word of any language, as TextFold.foldWide folds what is typed: lower case; accents removed from
    Latin letters only ("café" is "cafe", "дом" and "दिल" keep every letter and sign); ı and İ are i, ł is l, ß is ss, ё is е; the
    Devanagari nukta, zero-width joiners and apostrophes are dropped, candrabindu is anusvara. None when anything but letters,
    digits and the signs of a script is left, or when it is empty or longer than MAX_WORD."""
    if len(w) > 2 * MAX_WORD:
        return None
    out = []
    for ch in w:
        if ord(ch) > 0xFFFF:
            return None  # TextFold works on UTF-16 units: no letter of these languages lies outside the BMP
        if ch in WIDE_SPECIAL:
            out.extend(WIDE_SPECIAL[ch])
            continue
        if ch in WIDE_DROP:
            continue
        if unicodedata.category(ch) == "Mn" and out and is_latin_letter(out[-1]):
            continue  # an accent typed on its own after a Latin letter
        if is_latin_letter(ch):
            for c in unicodedata.normalize("NFD", ch.lower()):
                if unicodedata.category(c) != "Mn":
                    out.append(c)
            continue
        low = ch.lower()
        if len(low) != 1:
            return None
        out.append(low)
    if not out or len(out) > MAX_WORD or any(unicodedata.category(c) not in WIDE_KEEP for c in out):
        return None
    return "".join(out)


def kdic_words(name):
    """(word, frequency) of a Kaon dictionary, most frequent first (equal ones alphabetically): read with tools/dicts/kdic.py."""
    import importlib.util
    spec = importlib.util.spec_from_file_location("kdic", os.path.join(ROOT, "tools", "dicts", "kdic.py"))
    kdic = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(kdic)
    with open(os.path.join(ROOT, "app", "src", "main", "assets", "dicts", name + ".kdic"), "rb") as f:
        k = kdic.KdicFile(f.read())
    return sorted(((w, fr) for w, fr, _ in k.words), key=lambda x: (-x[1], x[0]))


def lexicon_of(ranked, fold, limit):
    out = {}
    for w, fr in ranked:
        f = fold(w)
        if f and f not in out:
            out[f] = fr
            if len(out) >= limit:
                break
    return out


def prefix_starts_fast(words, lexicon, endings):
    """prefix_starts() for a large lexicon and the language's own endings (bisect instead of a scan of every word)."""
    import bisect
    lex = sorted(lexicon)
    out = {}
    for w in words:
        for n in range(PREFIX_MIN, len(w)):
            pre = w[:n]
            i = bisect.bisect_left(lex, pre)
            clash = False
            while i < len(lex) and lex[i].startswith(pre):
                c = lex[i]
                if not (c.startswith(w) and c[len(w):] in endings):
                    clash = True
                    break
                i += 1
            if not clash:
                out[w] = n
                break
    return out


def waiting_words_with(words, freq, endings):
    """waiting_words() with the language's own endings."""
    import bisect
    lex = sorted(freq)
    out = set()
    for w in words:
        own = freq.get(w, 0)
        i = bisect.bisect_left(lex, w)
        while i < len(lex) and lex[i].startswith(w):
            c = lex[i]
            if c != w and c[len(w):] not in endings and freq[c] >= own - WAIT_MARGIN:
                out.add(w)
                break
            i += 1
    return out


def read_wide_list(path):
    out = set()
    if not os.path.exists(path):
        return out
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#"):
                for w in line.split():
                    fw = fold_wide(w)
                    if fw is None:
                        sys.exit("%s: unusable word %r" % (path, w))
                    out.add(fw)
    return out


def parse_curated_wide(path, order):
    """parse_curated() for a language folded the wide way."""
    pos = {}
    for i, (s, _) in enumerate(order):
        pos.setdefault(s.replace(text_of([VS16]), ""), i)
    out = {}
    if not os.path.exists(path):
        return out
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split()
            w = fold_wide(parts[0])
            if w is None or len(w) < 2:
                sys.exit("%s:%d: unusable word %r" % (path, n, parts[0]))
            idx = []
            for e in parts[1:3]:
                k = e.replace(text_of([VS16]), "")
                if k not in pos:
                    sys.exit("%s:%d: %r is not in the emoji list" % (path, n, e))
                if pos[k] not in idx:
                    idx.append(pos[k])
            if not idx or len(parts) > 3:
                sys.exit("%s:%d: one or two emoji expected" % (path, n))
            if w in out:
                sys.exit("%s:%d: %r is listed twice" % (path, n, w))
            out[w] = idx
    return out


def parse_chat_wide(path, order, deny):
    """parse_chat() for a language folded the wide way; also returns its directives ({"not": [...], "plural": [...]})."""
    pos = {}
    for i, (s, _) in enumerate(order):
        pos.setdefault(s.replace(text_of([VS16]), ""), i)
    out, allowed, directives = {}, set(), {}
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if line.startswith("@"):
                name, _, rest = line[1:].partition(" ")
                if name not in ("not", "plural") or name in directives:
                    sys.exit("%s:%d: unknown or repeated directive %r" % (path, n, line))
                vals = [fold_wide(w) for w in rest.split()]
                if not vals or None in vals:
                    sys.exit("%s:%d: unusable words in %r" % (path, n, line))
                directives[name] = vals
                continue
            if " = " not in line:
                sys.exit("%s:%d: no ' = ' in %r" % (path, n, line))
            left, right = line.split(" = ", 1)
            bang = left.startswith("!")
            words = [fold_wide(w) for w in left.lstrip("!").split()]
            if not 1 <= len(words) <= CHAT_MAX_WORDS or None in words:
                sys.exit("%s:%d: unusable words %r" % (path, n, left))
            key = " ".join(words)
            denied = [w for w in words if w in deny]
            if denied and not bang:
                sys.exit("%s:%d: %r holds words of the deny list (%s); start the line with '!' if the whole entry is fine"
                         % (path, n, left, ", ".join(denied)))
            if bang and not denied:
                sys.exit("%s:%d: '!' on an entry without a word of the deny list" % (path, n))
            if key in out:
                sys.exit("%s:%d: %r is listed twice" % (path, n, key))
            parts = right.split()
            if parts == ["-"]:
                if len(words) < 2:
                    sys.exit("%s:%d: only a phrase can block" % (path, n))
                out[key] = ([], False)
                continue
            topic = bool(parts) and parts[-1] == "topic"
            if topic:
                parts = parts[:-1]
            if not 1 <= len(parts) <= 2:
                sys.exit("%s:%d: one or two emoji expected" % (path, n))
            idx = []
            for e in parts:
                k = e.replace(text_of([VS16]), "")
                if k not in pos:
                    sys.exit("%s:%d: %r is not in the emoji list" % (path, n, e))
                if pos[k] not in idx:
                    idx.append(pos[k])
            out[key] = (idx, topic)
            if bang:
                allowed.add(key)
    return out, allowed, directives


def derive_other(order, tts, english_derived, deny, common):
    """The derived words of another language: its own one-word CLDR spoken name of an emoji English derives a word for."""
    out = {}
    for i in sorted(english_derived):
        name = tts.get(order[i][0].replace(text_of([VS16]), ""))
        if not name or len(name.split()) != 1:
            continue
        w = fold_wide(name)
        if w is None or len(w) < 3 or w in deny or w in common:
            continue
        out.setdefault(w, [])
        if len(out[w]) < 2:
            out[w].append(i)
    return out


def tts_of(locale, ann_sha, derived_sha, cache):
    tts = {}
    for d, sha in (("annotations", ann_sha), ("annotationsDerived", derived_sha)):
        for k, v in parse_tts(fetch("common/%s/%s.xml" % (d, locale), sha, cache)).items():
            if v != INHERIT:
                tts.setdefault(k, v)
    return tts


def build_language(lang, order, digest, english_derived, cache):
    """suggest_<lang>.txt and chat_<lang>.txt of a language of SUGGEST_LANGS."""
    names_lang, dict_name, endings = SUGGEST_LANGS[lang]
    here = os.path.dirname(os.path.abspath(__file__))
    deny = read_wide_list(os.path.join(here, "deny_suggest_%s.txt" % lang))
    curated = parse_curated_wide(os.path.join(here, "curated_suggest_%s.txt" % lang), order)
    chat, allowed, directives = parse_chat_wide(os.path.join(here, "curated_chat_%s.txt" % lang), order, deny)
    clash = sorted(set(curated) & deny)
    if clash:
        sys.exit("curated_suggest_%s.txt names words of the deny list: %s" % (lang, ", ".join(clash)))
    ranked = kdic_words(dict_name)
    common = set(lexicon_of(ranked, fold_wide, COMMON_TOP))
    lexicon = lexicon_of(ranked, fold_wide, 60000)
    wait_lex = lexicon_of(ranked, fold_wide, WAIT_TOP)
    locale, ann_sha, derived_sha = NAME_LANGS[names_lang]
    derived = derive_other(order, tts_of(locale, ann_sha, derived_sha, cache), english_derived, deny, common)
    merged = dict(derived)
    merged.update(curated)
    note = ("# p<n> and w are worked out from the most frequent words of Kaon's dictionary app/src/main/assets/dicts/%s.kdic "
            "(CC BY-SA 4.0, built from wordfreq data); no word list is shipped." % dict_name)
    head = ["@fold\twide"]
    if "not" in directives:
        head.append("@not\t" + " ".join(directives["not"]))
    if "plural" in directives:
        head.append("@plural\t" + " ".join(directives["plural"]))
    sug = [
        "# Kaon emoji suggestions (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
        "# From tools/emoji/curated_suggest_%s.txt (CC0) and the CLDR %s names (Unicode License v3, see NOTICE.txt)." % (lang, CLDR_TAG),
        note,
        "set %d %s" % (len(order), digest),
    ] + head
    starts = prefix_starts_fast(merged, lexicon, endings)
    waits = waiting_words_with(merged, wait_lex, endings)
    for w in sorted(merged):
        sug.append(w + "\t" + " ".join(str(i) for i in merged[w]) + (" p%d" % starts[w] if w in starts else "") + (" w" if w in waits else ""))
    lines_chat = [
        "# Kaon chat words and phrases that suggest an emoji (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
        "# From tools/emoji/curated_chat_%s.txt (CC0). Words are folded and joined by one space; \"t\" marks a topic, \"w\" a word that waits for its space, \"p<n>\" the letters of a phrase's last word from which it is offered, \"x\" a phrase that offers nothing." % lang,
        note,
        "set %d %s" % (len(order), digest),
    ]
    chat_waits = waiting_words_with([k for k in chat if " " not in k], wait_lex, endings)
    lasts = sorted({k.split(" ")[-1] for k in chat if " " in k and chat[k][0]})
    last_starts = prefix_starts_fast(lasts, lexicon, endings)
    for key in sorted(chat):
        idx, topic = chat[key]
        if not idx:
            lines_chat.append(key + "\tx")
            continue
        p = last_starts.get(key.split(" ")[-1]) if " " in key else None
        lines_chat.append(key + "\t" + " ".join(str(i) for i in idx) + (" p%d" % p if p else "")
                          + (" t" if topic else "") + (" w" if key in chat_waits else ""))
    print("%s: %d suggestion words (%d curated, %d derived only), %d chat entries (%d phrases, %d topics)" % (
        lang, len(merged), len(curated), len(set(derived) - set(curated)), len(chat), sum(1 for k in chat if " " in k),
        sum(1 for v in chat.values() if v[1])))
    return {"suggest_%s.txt" % lang: "\n".join(sug) + "\n", "chat_%s.txt" % lang: "\n".join(lines_chat) + "\n"}


def build(cache):
    emoji_src = fetch(EMOJI_TEST[0], EMOJI_TEST[1], cache)
    m = re.search(r"# Version: (\S+)", emoji_src)
    if not m or m.group(1) != UNICODE_VERSION:
        sys.exit("emoji-test.txt is version %s, expected %s" % (m and m.group(1), UNICODE_VERSION))
    cats = parse_emoji_test(emoji_src)

    lines = [
        "# Kaon emoji list, generated by tools/emoji/build_emoji.py. Do not edit by hand.",
        "# Source: Unicode emoji %s (emoji-test.txt) via CLDR %s. Licence: Unicode License v3, see NOTICE.txt." % (UNICODE_VERSION, CLDR_TAG),
        "kaon-emoji 1",
    ]
    order = []  # (emoji text, name)
    cat_of = []
    for _, cat in GROUPS:
        lines.append("=" + cat)
        for cps, name, variants in cats[cat]:
            s = text_of(cps)
            if variants:
                s += "\t" + " ".join(text_of(variants[i]) for i in range(5))
            lines.append(s)
            order.append((text_of(cps), name))
            cat_of.append(cat)
    files = {"emoji.txt": "\n".join(lines) + "\n"}
    digest = hashlib.sha1("\n".join(e for e, _ in order).encode("utf-8")).hexdigest()[:12]

    english_lines = {}
    for lang, sources in sorted(LANGS.items()):
        ann = {}
        for path, sha in sources:
            for k, v in parse_annotations(fetch(path, sha, cache)).items():
                ann.setdefault(k, v)
        out = [
            "# Kaon emoji names and search keywords (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
            "# Source: CLDR %s annotations/%s.xml and Unicode emoji %s. Licence: Unicode License v3, see NOTICE.txt." % (CLDR_TAG, lang, UNICODE_VERSION),
            "set %d %s" % (len(order), digest),
        ]
        missing = 0
        for s, name in order:
            kws = ann.get(s.replace(text_of([VS16]), ""))
            if kws is None:
                missing += 1
                kws = []
            kws = [k for k in kws if "\t" not in k and "|" not in k]
            out.append(name + "\t" + "|".join(kws))
            english_lines[s] = (name, kws)
        if missing > len(order) // 50:
            sys.exit("%s: %d emoji have no annotation" % (lang, missing))
        print("%s: %d emoji, %d without keywords" % (lang, len(order), missing))
        files["names_%s.txt" % lang] = "\n".join(out) + "\n"

        curated = parse_curated(os.path.join(os.path.dirname(os.path.abspath(__file__)), "curated_suggest_%s.txt" % lang), order)
        here = os.path.dirname(os.path.abspath(__file__))
        deny = read_word_list(os.path.join(here, "deny_suggest_%s.txt" % lang))
        common = common_words(os.path.join(here, "..", "..", COMMON_WORDS), COMMON_TOP)
        clash = sorted(set(curated) & deny)
        if clash:
            sys.exit("curated_suggest_%s.txt names words of the deny list: %s" % (lang, ", ".join(clash)))
        derived = derive_suggestions(order, cat_of, [n for _, n in order], deny, common)
        english_derived = {v[0] for v in derived.values()}
        merged = dict(derived)
        merged.update(curated)
        sug = [
            "# Kaon emoji suggestions (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
            "# From tools/emoji/curated_suggest_%s.txt (CC0) and the names and keywords of names_%s.txt (Unicode License v3, see NOTICE.txt)." % (lang, lang),
            LEXICON_NOTE,
            "set %d %s" % (len(order), digest),
        ]
        lexicon = common_words(os.path.join(here, "..", "..", COMMON_WORDS), 60000)
        starts = prefix_starts(merged, lexicon)
        wait_lex = word_frequencies(os.path.join(here, "..", "..", COMMON_WORDS), WAIT_TOP)
        waits = waiting_words(merged, wait_lex)
        for w in sorted(merged):
            sug.append(w + "\t" + " ".join(str(i) for i in merged[w]) + (" p%d" % starts[w] if w in starts else "") + (" w" if w in waits else ""))
        print("%s: %d suggestion words (%d curated, %d derived only)" % (lang, len(merged), len(curated), len(set(derived) - set(curated))))
        files["suggest_%s.txt" % lang] = "\n".join(sug) + "\n"

        chat, allowed = parse_chat(os.path.join(here, "curated_chat_%s.txt" % lang), order, deny)
        if chat:
            lines_chat = [
                "# Kaon chat words and phrases that suggest an emoji (%s), generated by tools/emoji/build_emoji.py. Do not edit by hand." % lang,
                "# From tools/emoji/curated_chat_%s.txt (CC0). Words are folded and joined by one space; \"t\" marks a topic, \"w\" a word that waits for its space, \"p<n>\" the letters of a phrase's last word from which it is offered, \"x\" a phrase that offers nothing." % lang,
                LEXICON_NOTE,
                "set %d %s" % (len(order), digest),
            ]
            chat_waits = waiting_words([k for k in chat if " " not in k], wait_lex)
            chat_starts = phrase_starts([k for k in chat if chat[k][0]], lexicon)
            for key in sorted(chat):
                idx, topic = chat[key]
                if not idx:
                    lines_chat.append(key + "\tx")
                    continue
                lines_chat.append(key + "\t" + " ".join(str(i) for i in idx) + (" p%d" % chat_starts[key] if key in chat_starts else "")
                                  + (" t" if topic else "") + (" w" if key in chat_waits else ""))
            print("%s: %d chat entries (%d phrases, %d topics, %d looked at past the deny list: %s)" % (
                lang, len(chat), sum(1 for k in chat if " " in k), sum(1 for v in chat.values() if v[1]), len(allowed),
                ", ".join(sorted(allowed))))
            files["chat_%s.txt" % lang] = "\n".join(lines_chat) + "\n"
    english = {"digest": digest, "lines": english_lines}
    for lang, (locale, ann_sha, derived_sha) in sorted(NAME_LANGS.items()):
        files["names_%s.txt" % lang] = other_names(lang, locale, ann_sha, derived_sha, order, english, cache)
    for lang in sorted(SUGGEST_LANGS):
        if not os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), "curated_chat_%s.txt" % lang)):
            sys.exit("tools/emoji/curated_chat_%s.txt is missing" % lang)
        files.update(build_language(lang, order, digest, english_derived, cache))
    return files


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cache", default=os.path.join(tempfile.gettempdir(), "kaon-emoji-cache"))
    ap.add_argument("--check", action="store_true", help="compare with the committed files instead of writing")
    args = ap.parse_args()
    files = build(args.cache)
    bad = False
    for name, text in sorted(files.items()):
        path = os.path.join(OUT, name)
        data = text.encode("utf-8")
        if args.check:
            have = open(path, "rb").read() if os.path.exists(path) else None
            if have != data:
                print("DIFFERS: " + path)
                bad = True
        else:
            os.makedirs(OUT, exist_ok=True)
            with open(path, "wb") as f:
                f.write(data)
            print("wrote %s (%d bytes)" % (path, len(data)))
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
