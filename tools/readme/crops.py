"""Crops the real emulator screenshots used by the README pictures.
Usage: python3 -I crops.py <shots dir, as in the screenshots-out branch> <out dir>"""
import sys, os
from PIL import Image
src, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
KEYS = (0, 1000, 1080, 2400)        # phone: the last chat bubbles, the field, the bar and the keyboard
SETTINGS = (0, 150, 1080, 1550)     # phone: a settings page under its status bar
CROPS = {
    'flick-words': ('phone/02-flick-words-light.png', KEYS),
    'flick': ('phone/03-long-flick-light.png', KEYS),
    'flick-typed': ('phone/04-long-flick-typed-light.png', KEYS),
    'emoji-bar': ('phone/05-emoji-bar-light.png', KEYS),
    'emoji-panel': ('phone/06-emoji-panel-light.png', KEYS),
    'voice': ('phone/08-voice-listening-light.png', KEYS),
    'hindi': ('phone/09-hindi-translit-light.png', KEYS),
    'hinglish': ('phone/10-hinglish-light.png', KEYS),
    'theme': ('phone/11-theme-dawn-light.png', KEYS),
    'clipboard': ('phone/12-clipboard-light.png', KEYS),
    'swipe-trail': ('phone/13-swipe-trail-light.png', KEYS),
    'swipe-typed': ('phone/14-swipe-typed-light.png', KEYS),
    'learned': ('phone/55-learned-words-light.png', SETTINGS),
    'appearance': ('phone/47-appearance-light.png', SETTINGS),
    'split': ('tablet/15-split-landscape-light.png', (0, 380, 2560, 1600)),
    # the hero: the flick with the field above it, and the emoji bar alone
    'hero-flick': ('phone/03-long-flick-light.png', (0, 1420, 1080, 2280)),
    'hero-emoji': ('phone/05-emoji-bar-light.png', (0, 1420, 1080, 1720)),
}
for name, (f, box) in CROPS.items():
    p = os.path.join(src, f)
    if not os.path.exists(p):
        print('missing', f); continue
    Image.open(p).convert('RGB').crop(box).save(os.path.join(out, name + '.png'))
