# Python port of WritingResult.clean and WritingResult.plausible (writing/src/main), for the evaluation: keep it in step.
import re
SPECIAL = re.compile(r"<\|[a-z_]{1,24}\|>")
FENCE = re.compile(r"^```[a-zA-Z]*\s*\n?|\n?```\s*$")
TAG = re.compile(r"</?text>", re.I)
PREAMBLE = re.compile(
    r"^(?:(?:sure|okay|ok|certainly|of course|absolutely)\b[^\n]{0,40}?[.!:]\s*\n?\s*)?"
    r"(?:(?:here(?:'s| is| are)|below is)\b[^\n:]{0,30}\b(?:text|version|sentence|message|rewrite|correction|draft|"
    r"paragraph|result|one)s?\b[^\n:]{0,70}:\s*|"
    r"(?:corrected|rewritten|revised|proofread|edited|improved|friendlier|formal|shorter|clearer|concise|updated|new)"
    r"(?: version| text| sentence| message)?\s*:\s*)", re.I)
ONLY_ACK = re.compile(r"^(?:sure|okay|ok|certainly|of course|absolutely)[.!]?\s*(?:\n|$)", re.I)
ACK_WORD = re.compile(r"^(?:sure|okay|ok|certainly|of course|absolutely)\b", re.I)
AFTERWORD = re.compile(
    r"\n\s*\n\s*(?:\(?note\b|explanation\b|changes\b|corrections\b|i (?:have |'ve )?(?:changed|made|corrected|fixed|"
    r"rewrote|replaced|removed|added|kept)|the (?:original |)(?:text|sentence|message) (?:is|was|has)|"
    r"this (?:version|rewrite)|let me know)", re.I)
QUOTES = [('"', '"'), ("“", "”"), ("'", "'"), ("‘", "’"), ("«", "»")]

def unquote(s, o):
    for a, b in QUOTES:
        if len(s) >= 2 and s.startswith(a) and s.endswith(b) and not (o.startswith(a) and o.endswith(b)):
            inner = s[len(a):len(s) - len(b)]
            if b not in inner: return inner.strip()
    return s

ROLE_END = re.compile(r"</?(?:assistant|user|system)>", re.I)
ALREADY = re.compile(r"\b(?:(?:is|was|looks|seems) (?:already )?(?:correct|fine|right|perfect)|already correct|no (?:changes?|corrections?) (?:are |is )?(?:needed|necessary|required))\b", re.I)
def says_unchanged(s, o): return bool(ALREADY.search(s)) and not ALREADY.search(o)

def clean(raw, original):
    s = SPECIAL.sub("", raw.replace("\r\n", "\n"))
    m = ROLE_END.search(s)
    if m: s = s[:m.start()]
    s = s.rstrip("\ufffd").strip()
    s = FENCE.sub("", s).strip()
    s = TAG.sub("", s).strip()
    m = AFTERWORD.search(s)
    if m: s = s[:m.start()].strip()
    o = original.strip()
    m0 = PREAMBLE.match(o)
    if not m0:
        m = PREAMBLE.match(s)
        if m: s = s[m.end():].strip()
    if not ONLY_ACK.match(o) and not ACK_WORD.search(o):
        m = ONLY_ACK.match(s)
        if m: s = s[m.end():].strip()
    s = TAG.sub("", s).strip()
    s = unquote(s, o)
    return s if s.strip() else None

# port of WritingResult.plausible
import collections
WORDP = re.compile(r"[\w'’]+")
REPEATS = re.compile(r"(\S{1,12})(?:\s?\1){4,}")
ENGLISH = set("the and is are you to of a i in it that for on be this with at have not can will we my your me because was do am i'm can't it's".split())
def _words(s): return [w.replace("’", "'") for w in WORDP.findall(s.lower()) if not w.startswith("_")]
def _eng(w): return sum(x in ENGLISH for x in w) / len(w)
def _pairs(s): return collections.Counter(s[i:i + 2] for i in range(len(s) - 1))
NOT_THE_TEXT = [
    re.compile(r"\bas (?:a|an|the|your) (?:writing |helpful |ai )?assistant\b|\bI'?m sorry for any confusion\b|\bplease provide the text\b|\bI (?:don't|do not) have the ability\b|\bI'?m (?:here|ready) to (?:help|assist) you\b", re.I),
    re.compile(r"\[(?:your|recipient'?s?|name|company|date)\b[^\]\n]{0,30}\]", re.I),
    re.compile(r"</?(?:p|strong|em|b|i|br|span|div|h[1-6])(?:\s[^>]*)?>", re.I),
]

# WritingDiff.lost: links, email addresses, numbers, emoji, names (a capitalised word inside a sentence)
KEPT = re.compile(r"https?://\S+|[\w.+-]+@[\w-]+(?:\.[\w-]+)+|\+?\d[\d ,.:/-]*\d|\d|[\U0001F300-\U0001FAFF\u2600-\u27BF]|"
                  r"(?:(?<=[^\W_] )|(?<=[,;] ))(?P<name>[^\W\d_](?:[^\W\d_]|['’-])+)")
def lost(original, s):
    have = s.replace("\u00a0", " "); out = []
    for m in KEPT.finditer(original.replace("\u00a0", " ")):
        v = m.group(0)
        if m.group("name") and not (v[0].isupper() and all(c.isalpha() and (c.isupper() or c.islower()) or c in "'’-" for c in v[1:])): continue
        v = v.rstrip(".,:/-")
        if v and v not in have and not (v[0].isalpha() and v.lower() in have.lower()) and v not in out: out.append(v)
    return out[:3]

def plausible(style, original, s):
    a, b = _words(original), _words(s)
    if not b: return False
    if len(s) > len(original) * 3 + 60: return False
    if style == "shorter":
        if len(s) > len(original) + len(original) // 5 + 10: return False
        if lost(original, s): return False
    if REPEATS.search(s) and not REPEATS.search(original): return False
    for r in NOT_THE_TEXT:
        if r.search(s) and not r.search(original): return False
    if len(a) >= 3 and _eng(a) < 0.12 and _eng(b) >= 0.25: return False
    if style == "proofread" and len(a) >= 3:
        x, y = _pairs(" ".join(a)), _pairs(" ".join(b))
        both = sum(min(n, y.get(k, 0)) for k, n in x.items()); al = sum(x.values())
        if both * 2 < al or both * 4 < al + sum(y.values()): return False
    return True
