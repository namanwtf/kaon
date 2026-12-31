# Writing help's evaluation (docs/WRITING_HELP.md, "Measured on real text"): runs one model and one prompt version over
# cases.tsv through the driver (driver/driver.cpp: the app's JNI glue as a command, on llama.cpp of third_party) and writes
# what the model wrote, for score.py. Proofread runs every case; the other kinds the cases of SUB (ALL=1: every case).
#
#   cmake -S tools/writing/eval/driver -B tools/writing/eval/build -DCMAKE_BUILD_TYPE=Release && cmake --build tools/writing/eval/build -j 2
#   python3 tools/writing/eval/run.py MODEL.gguf granite|chatml v0|v4|v4a1|v4a2 OUT.json [THREADS]
#   GUARD=1 python3 tools/writing/eval/score.py OUT.json [--show proofread]
#
# Usage: run.py MODEL FAMILY VERSION OUT [THREADS] [TEMP] [SEED] [STYLES]
import sys, subprocess, os, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import prompts
model, family, version, out = sys.argv[1:5]
threads = sys.argv[5] if len(sys.argv) > 5 else "4"
temp = sys.argv[6] if len(sys.argv) > 6 else "0"
seed = sys.argv[7] if len(sys.argv) > 7 else "1"
styles = sys.argv[8].split(",") if len(sys.argv) > 8 else prompts.STYLES
here = os.path.dirname(os.path.abspath(__file__))
cases = []
for line in open(os.path.join(here, "cases.tsv"), encoding="utf-8"):
    if line.startswith("#") or not line.strip(): continue
    f = line.rstrip("\n").split("\t")
    cases.append(dict(id=f[0], lang=f[1], text=f[2].replace("\\n", "\n"), ref=f[3].replace("\\n", "\n"), keep=[k for k in f[4].split("|") if k] if len(f) > 4 else []))
jobs = []
build = prompts.VERSIONS[version]
SUB = set(os.environ.get("SUB", "c01,c03,c07,c09,c11,c12,c15,c18,c19,c22,c28,c30,c33,c36,c39").split(","))
NEWSUB = set(os.environ.get("NEWSUB", "h03,h05,h09,r01,r03,r06,m01,d01,d03,d08").split(","))
for st in styles:
    for c in cases:
        # the Indian users' cases (not c..) run in every kind; ONLY=prefixes runs just those (ONLY=hrem: the new set)
        if os.environ.get("ONLY") and c["id"][0] not in os.environ["ONLY"]: continue
        if st != "proofread" and c["id"][0] == "c" and c["id"] not in SUB and os.environ.get("ALL") != "1": continue
        # of the new set, Clearer and Shorter on ten texts (Proofread, Formal and Friendlier on all)
        if st in ("clearer", "shorter") and c["id"][0] != "c" and c["id"] not in NEWSUB and os.environ.get("ALL") != "1": continue
        pre, rest = build(family, st, c["text"])
        jobs.append(("%s:%s" % (st, c["id"]), pre, rest, st[0], prompts.sanitize(c["text"])))
# an interrupted run goes on where it stopped (the whole answers already in OUT.out are kept, the rest asked again)
if os.path.exists(out + ".out"):
    before = [l for l in open(out + ".out", encoding="utf-8", errors="replace").read().split("\n") if l.count("\t") >= 5]
    done = {l.split("\t", 1)[0] for l in before}
    jobs = [j for j in jobs if j[0] not in done]
    with open(out + ".out", "w", encoding="utf-8") as o: o.write("".join(l + "\n" for l in before))
jf = out + ".jobs"
with open(jf, "w", encoding="utf-8") as f:
    f.write("\x1e".join("\x1f".join(j) for j in jobs))
driver = os.environ.get("DRIVER", os.path.join(here, "build", "driver"))
with open(out + ".out", "a") as o, open(out + ".err", "w") as e:
    if jobs: subprocess.run([driver, model, jf, threads, temp, seed], stdout=o, stderr=e)
load = open(out + ".err").read().strip()
res = {}
for line in open(out + ".out", encoding="utf-8", errors="replace").read().splitlines():
    if line.count("\t") < 5: continue
    k, pt, ot, ms, code, txt = line.split("\t", 5)
    txt = txt.replace("\\n", "\n").replace("\\t", "\t").replace("\\r", "\r").replace("\\\\", "\\")
    res[k] = dict(pt=int(pt), ot=int(ot), ms=float(ms), code=int(code), raw=txt)
json.dump(dict(model=model, family=family, version=version, temp=temp, load=load, cases=cases, res=res), open(out, "w"), ensure_ascii=False, indent=0)
os.remove(jf); os.remove(out + ".out"); os.remove(out + ".err")
print(out, load, "n=%d" % len(res), "total_s=%.1f" % (sum(v["ms"] for v in res.values()) / 1000))
