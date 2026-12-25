"""Builds a README section picture (dark and light) from real screenshots.
python3 -I plate.py <name> <label1>=<png1> [<label2>=<png2> ...]   (pngs are paths; a png wider than tall is shown wide)"""
import sys, json, subprocess, os
here=os.path.dirname(os.path.abspath(__file__))
out_dir=os.environ.get('OUT', os.path.join(here,'out')); os.makedirs(out_dir, exist_ok=True)
name=sys.argv[1]; items=[a.split('=',1) for a in sys.argv[2:]]
from PIL import Image
def wide(p):
    w,h=Image.open(p).size; return w>h
cols=''.join(f'<div class="col{" wide" if wide(p) else ""}"><div class="lab">{l}</div><div class="card"><img src="file://{os.path.abspath(p)}"></div></div>' for l,p in items)
tpl=open(os.path.join(here,'plate.html')).read().replace('__COLS__',cols).replace('__N__',str(len(items)))
open(os.path.join(here,'_plate.html'),'w').write(tpl)
for mode in ('dark','light'):
    subprocess.run(['node',os.path.join(here,'shoot.js'),os.path.join(here,'_plate.html'),os.path.join(out_dir,f'plate-{name}-{mode}.png'),mode,'2000','1000','auto'],check=True)
