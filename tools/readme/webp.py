"""Turns the big README pictures (hero, plates) into WebP: python3 -I webp.py <docs/images dir>"""
import sys, os, glob
from PIL import Image
d = sys.argv[1]
for p in glob.glob(os.path.join(d, 'hero-*.png')) + glob.glob(os.path.join(d, 'plate-*.png')):
    Image.open(p).save(p[:-4] + '.webp', 'WEBP', quality=90, method=6)
    os.remove(p)
