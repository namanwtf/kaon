import json, sys, os
sys.path.insert(0, os.path.dirname(__file__))
from clean import clean, plausible
cases = {}
for line in open(os.path.join(os.path.dirname(__file__), 'cases.tsv'), encoding='utf-8'):
    if line.startswith('#') or not line.strip(): continue
    f = line.rstrip('\n').split('\t'); cases[f[0]] = f[2].replace('\\n', '\n')
runs = [(p, json.load(open(p))['res']) for p in sys.argv[2:]]
style = sys.argv[1]
for k in sorted(runs[0][1]):
    if not k.startswith(style + ':'): continue
    t = cases[k.split(':')[1]]
    print('##', k, '|', t.replace('\n', '⏎')[:150])
    for p, r in runs:
        o = clean(r[k]['raw'], t) if k in r else None
        if o is not None and o.strip() != t and not plausible(style, t, o): o = '[held] ' + o
        print('  %-10s %s' % (os.path.basename(p)[:10], (o or '<none>').replace('\n', '⏎')[:170]))
