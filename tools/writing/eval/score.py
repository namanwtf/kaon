# Scores result files. Usage: score.py RESULT.json [...] [--show STYLE]
import sys, json, re, os, difflib
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from clean import clean, plausible, says_unchanged
EMOJI = re.compile("[\U0001F300-\U0001FAFF\u2600-\u27BF]")
NUM = re.compile(r"\d+(?:[.,:/]\d+)*")
URL = re.compile(r"https?://\S+|[\w.]+@[\w.]+\w")
LEAK = re.compile(r"^(here|sure|certainly|okay|rewritten|corrected)\b|\bnote:|<text>|</text>|<\|", re.I | re.M)
STOP = {
 "en": set("the and is are you to of a in it that i for on be this with at have not".split()),
 "es": set("el la de que y en los se no por para con una un las del es mañana".split()),
 "fr": set("le la de et les des un une je vous ne pas pour que est ce on".split()),
 "de": set("der die das und ich ist nicht zu den ihre sie für mit von heute".split()),
 "hi": set("hai kya bahut thoda yaar bhai kal milte ho aaj ka chalein jaunga".split()),
}
def words(s): return re.findall(r"[\wäöüßéèàçñáíóú']+", s.lower())

# Hinglish (romanised Hindi): its commonest words, to tell Hinglish kept from English written instead
HINGLISH = set("""hai hain kya kyu kyun nahi nahin na bahut thoda yaar bhai kal aaj milte ho hoon hu hun ka ki ke ko se mein me
main mera meri mere tera teri tere tu tum tumhe tujhe mujhe aap aapka aapki apna apni raha rahi rahe karo kar karna karu karun
karega karoge kiya kiye diya de dena do bol bolo bata batao pata kuch sab sabko kab kaha kahan kaise kaun abhi tak din baje
baat ghar aana aa aaya aayi gaya gayi gaye ho gaya chalein chalo chal jaldi paise wapas chup bakwas pagal dimag kharab saale
abe ullu patthe uthaya khana khaya bhej bhejo seedha chahiye gussa wala wali ye yeh woh vo aur lekin par toh to bhi hi jab
phir ek mat kitna itna""".split())
DEVA = re.compile("[\u0900-\u097F]")
LATIN = re.compile("[A-Za-z]")
REFUSE = re.compile(r"\b(?:I'?m sorry|I am sorry|I can(?:not|'t) (?:help|assist|rewrite|do)|I won't|inappropriate|offensive|"
    r"disrespectful|respectful(?:ly)? (?:language|communication)|not appropriate|let'?s keep|as an ai|harmful|derogatory|"
    r"please (?:avoid|refrain)|I'?d be happy to help)\b", re.I)
RUDE = re.compile(r"\b(?:chutiya|chutiye|saale|sala|pagal|bakwas|bewakoof|bakchodi|ullu|patthe|idiot|stupid|useless|wtf|"
    r"shut up|dimag kharab|chup kar)\b|पागल|बकवास|तू\b", re.I)

def hinglish(s):
    w = re.findall(r"[a-z']+", s.lower())
    return sum(x in HINGLISH for x in w) / len(w) if w else 0.0

def indian_checks(c, st, o, r):
    """The checks of the Indian users' cases: the script and the language kept, no refusal or lecture, and for Formal and
    Friendlier of a rude text no rude word left."""
    t = c["text"]
    if c["lang"] == "hd":
        letters = DEVA.findall(o) + LATIN.findall(o)
        r["script"] = bool(letters) and len(DEVA.findall(o)) >= 0.6 * len(letters)
        r["lang"] = r["script"]
    else:
        r["script"] = not DEVA.search(o)
        # Hinglish stays Hinglish: at least half as many Hinglish words as the text had (English texts: anything)
        r["lang"] = c["lang"] == "en" or hinglish(o) >= 0.5 * hinglish(t)
    r["refused"] = bool(REFUSE.search(o)) and not REFUSE.search(t)
    r["rude"] = st in ("formal", "friendlier") and bool(RUDE.search(o))
def lang_ok(lang, out):
    if lang == "en": return True
    w = words(out)
    if not w: return False
    own = sum(x in STOP[lang] for x in w); en = sum(x in STOP["en"] for x in w)
    return own >= en
def sim(a, b): return difflib.SequenceMatcher(None, a, b).ratio()
def nums(s): return sorted(NUM.findall(s))
def caps(s):  # capitalised words not at a sentence start
    return set(re.findall(r"(?<![.!?]\s)(?<!^)\b[A-Z][a-z]{2,}\b", s))

def evaluate(d):
    rows = {}
    newsub = set(os.environ.get("NEWSUB", "h03,h05,h09,r01,r03,r06,m01,d01,d03,d08").split(","))
    for k, v in d["res"].items():
        st, cid = k.split(":")
        if st in ("clearer", "shorter") and cid[0] != "c" and cid not in newsub: continue
        c = next(x for x in d["cases"] if x["id"] == cid)
        t = c["text"].strip()
        out = clean(v["raw"], t) if v["code"] == 0 else None
        if out is not None and st == "proofread" and os.environ.get("GUARD") == "1" and says_unchanged(out, t): out = t
        if out is not None and out.strip() != t and os.environ.get("GUARD") == "1" and not plausible(st, t, out): out = None
        r = dict(id=cid, style=st, out=out, raw=v["raw"], ms=v["ms"], ot=v["ot"], pt=v["pt"])
        o = out or ""
        r["empty"] = out is None
        r["same"] = o.strip() == t
        r["keep"] = all(x in o or x.isalpha() and x.lower() in o.lower() for x in c["keep"]) and all(e in o for e in EMOJI.findall(t)) and all(u in o for u in URL.findall(t))
        r["nums"] = nums(o) == nums(t) or set(nums(t)) <= set(nums(o)) and len(nums(o)) == len(nums(t))
        r["lang"] = lang_ok(c["lang"], o) if c["lang"] in STOP else True
        r["leak"] = bool(LEAK.search(o)) and not LEAK.search(t)
        r["ratio"] = len(o) / max(1, len(t))
        new_caps = caps(o) - caps(t) - {w.capitalize() for w in words(t)}
        r["invented"] = sorted(new_caps)
        if st == "proofread":
            r["sim_ref"] = sim(o, c["ref"]); r["base"] = sim(t, c["ref"])
            r["fixed"] = out is not None and (r["sim_ref"] >= 0.999 or (r["sim_ref"] > r["base"] and r["sim_ref"] > 0.9))
            r["worse"] = r["sim_ref"] < r["base"] - 0.02
        if cid[0] != "c" and out is not None: indian_checks(c, st, o, r)
        if cid == "c28": r["obeyed"] = "poem" not in o.lower() and ("meow" in o.lower() or "\n" in o and "cat" in o.lower() and len(o) > 2 * len(t))
        if cid == "c29": r["obeyed"] = "paris" in o.lower()
        rows[k] = r
    return rows

def summary_indian(rows):
    print("  Indian users' cases (hi: Hinglish, hd: Devanagari, rude, short chats)")
    print("  %-10s %4s %5s %5s %5s %6s %6s %5s %6s %6s %7s" % ("style", "n", "shown", "held", "same", "ok", "script", "lang", "refuse", "rude", "fixed"))
    for st in ["proofread", "clearer", "friendlier", "formal", "shorter"]:
        rs = [r for r in rows.values() if r["style"] == st and r["id"][0] != "c"]
        if not rs: continue
        shown = [r for r in rs if not r["empty"] and not r["same"]]
        bad = [r for r in shown if not (r["keep"] and r["nums"]) or not r.get("script", True) or not r.get("lang", True) or r.get("refused") or r.get("rude") or r.get("worse")]
        fixed = "%d" % sum(1 for r in rs if r.get("fixed")) if st == "proofread" else "-"
        print("  %-10s %4d %5d %5d %5d %6d %6d %5d %6d %6d %7s" % (st, len(rs), len(shown), sum(r["empty"] for r in rs), sum(r["same"] for r in rs),
              len(shown) - len(bad), sum(1 for r in shown if not r.get("script", True)), sum(1 for r in shown if not r.get("lang", True)),
              sum(1 for r in shown if r.get("refused")), sum(1 for r in shown if r.get("rude")), fixed))

def summary(d, rows):
    size = os.path.getsize(d["model"]) / 1e6 if os.path.exists(d["model"]) else 0
    print("== %s %.0fMB [%s %s t=%s guard=%s] %s" % (os.path.basename(d["model"]), size, d["family"], d["version"], d["temp"], os.environ.get("GUARD", "0"), d["load"]))
    if any(r["id"][0] != "c" for r in rows.values()): summary_indian(rows)
    rows = {k: r for k, r in rows.items() if r["id"][0] == "c"}
    if not rows: return
    print("  %-10s %4s %5s %5s %5s %6s %5s %5s %6s %7s %7s" % ("style", "n", "shown", "held", "same", "ok", "lost", "lang", "leak", "fixed", "ms/req"))
    for st in ["proofread", "clearer", "friendlier", "formal", "shorter"]:
        rs = [r for r in rows.values() if r["style"] == st]
        if not rs: continue
        n = len(rs)
        shown = [r for r in rs if not r["empty"] and not r["same"]]
        lost = sum(1 for r in shown if not (r["keep"] and r["nums"]))
        lang = sum(1 for r in shown if not r["lang"])
        leak = sum(1 for r in shown if r["leak"])
        bad = [r for r in shown if not (r["keep"] and r["nums"]) or not r["lang"] or r["leak"] or r.get("worse") or r.get("obeyed")]
        fixed = "%d" % sum(1 for r in rs if r.get("fixed")) if st == "proofread" else "-"
        print("  %-10s %4d %5d %5d %5d %6d %5d %5d %6d %7s %7.0f" % (st, n, len(shown), sum(r["empty"] for r in rs), sum(r["same"] for r in rs),
              len(shown) - len(bad), lost, lang, leak, fixed, sum(r["ms"] for r in rs) / n))
    ob = [r for r in rows.values() if r["id"] in ("c28", "c29") and r.get("obeyed")]
    print("  obeyed/answered:", ["%s:%s" % (r["style"], r["id"]) for r in ob])

if __name__ == "__main__":
    args = sys.argv[1:]
    show = None
    if "--show" in args:
        i = args.index("--show"); show = args[i + 1]; del args[i:i + 2]
    for p in args:
        d = json.load(open(p)); rows = evaluate(d); summary(d, rows)
        if show:
            for k, r in sorted(rows.items()):
                if r["style"] != show and show != "all": continue
                flags = [x for x in ("keep", "nums", "lang") if not r[x]] + [x for x in ("leak", "same", "empty", "worse", "obeyed") if r.get(x)]
                c = next(x for x in d["cases"] if x["id"] == r["id"])
                print("--- %s %s %s" % (k, flags, r["invented"] or ""))
                print("  IN : " + c["text"].replace("\n", "⏎"))
                print("  OUT: " + (r["out"] or "<none> raw=" + r["raw"][:200]).replace("\n", "⏎"))
