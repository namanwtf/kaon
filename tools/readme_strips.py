"""Builds the README hero and the paired screenshot strips in docs/images from the single screenshots.

Run after refreshing docs/images from the screenshots-out branch: python3 tools/readme_strips.py (needs Pillow)."""
import sys
from PIL import Image, ImageDraw
import os
SRC=os.path.join(os.path.dirname(os.path.abspath(__file__)),'..','docs','images')+os.sep
def tile(name, crop=True, w=480):
    im=Image.open(SRC+name+'.webp').convert('RGBA')
    if crop: im=im.crop((0,596,720,1600))
    h=round(im.height*w/im.width); im=im.resize((w,h),Image.LANCZOS)
    r=26; m=Image.new('L',im.size,0); ImageDraw.Draw(m).rounded_rectangle((0,0,w-1,h-1),r,fill=255)
    out=Image.new('RGBA',im.size,(0,0,0,0)); out.paste(im,(0,0),m)
    ImageDraw.Draw(out).rounded_rectangle((0,0,w-1,h-1),r,outline=(140,150,160,140),width=2)
    return out
def strip(names, out, crop=True, gap=40):
    ts=[tile(n,crop) for n in names]
    W=sum(t.width for t in ts)+gap*(len(ts)-1); H=max(t.height for t in ts)
    c=Image.new('RGBA',(W,H),(0,0,0,0)); x=0
    for t in ts: c.paste(t,(x,0),t); x+=t.width+gap
    c.save(SRC+out+'.webp','WEBP',quality=88,method=6)
strip(['long-flick','emoji-bar','voice','keyboard-dark'],'hero')
strip(['keyboard-light','symbols'],'strip-typing')
strip(['long-flick','long-flick-typed'],'strip-gestures')
strip(['emoji-bar','emoji-panel'],'strip-emoji')
strip(['settings-home','settings-search'],'strip-settings',crop=False)
strip(['voice'],'strip-voice')
strip(['emoji-bar'],'strip-emoji-bar')
strip(['emoji-panel'],'strip-emoji-panel')
