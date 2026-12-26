"""Builds the launcher icons of Kaon and Kaon Voice: the Kaon key (as in tools/readme/kaon-mark.svg) on a dark disc.

Writes, for each app, the adaptive icon's layers as vector drawables (background, foreground, monochrome) and an SVG of the
whole icon (tools/icon/<app>.svg) that tools/render.js turns into the store icon. Usage: python3 -I tools/icon/make_icon.py
The key is drawn in mark units (a 100 x 100 canvas, the key at 31..69 x 31..70); the icon's layers are 108 dp, and the key
is scaled to about 44 dp, well inside the 66 dp circle that every launcher shows whatever its mask.
"""
import os, re

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
SCALE = 1.16  # mark units to dp: the key, 38 units wide, becomes 44 dp
PIVOT = (50, 50.5)  # the key's centre in mark units, put at the canvas centre
INK = '#FF0D0E12'


def n(v):
    """A number as path data wants it: no float noise, no trailing zeros."""
    return f'{round(v, 3):g}'


def rrect(x, y, w, h, r):
    return (f'M{n(x + r)},{n(y)} h{n(w - 2 * r)} a{n(r)},{n(r)} 0 0 1 {n(r)},{n(r)} v{n(h - 2 * r)} a{n(r)},{n(r)} 0 0 1 {n(-r)},{n(r)} '
            f'h{n(-(w - 2 * r))} a{n(r)},{n(r)} 0 0 1 {n(-r)},{n(-r)} v{n(-(h - 2 * r))} a{n(r)},{n(r)} 0 0 1 {n(r)},{n(-r)} z')


def circle(cx, cy, r):
    return f'M{n(cx - r)},{n(cy)} a{n(r)},{n(r)} 0 1,0 {n(2 * r)},0 a{n(r)},{n(r)} 0 1,0 {n(-2 * r)},0 z'


# legends, in mark units, drawn in INK on the key's face (33.6..66.4 x 32.6..64.2)
LEGENDS = {
    'kaon': [
        dict(d='M43.2,39.6 L43.2,57.4', stroke=INK, width=3.6),
        dict(d='M43.2,48.5 Q50,47 57.4,39.8', stroke=INK, width=3.6),
        dict(d='M43.2,48.5 Q50,50 57.4,57.2', stroke=INK, width=3.6),
        dict(d=circle(43.2, 48.5, 3.1), fill=INK),
    ],
    'voice': [
        dict(d=rrect(46.3, 37.6, 7.4, 13.4, 3.7), fill=INK),
        dict(d='M42.6,46.8 Q42.6,55.4 50,55.4 Q57.4,55.4 57.4,46.8', stroke=INK, width=2.8),
        dict(d='M50,55.4 L50,59.2 M45.8,59.2 L54.2,59.2', stroke=INK, width=2.8),
    ],
}

# gradients: (kind, coords, stops); stops are (offset, #AARRGGBB)
G_CAP = ('linear', dict(x1=0, y1=30, x2=0, y2=72), [(0, '#FFFFFFFF'), (.55, '#FFD9DBE1'), (1, '#FF8E939E')])
G_FACE = ('linear', dict(x1=0, y1=32, x2=0, y2=64), [(0, '#FFFFFFFF'), (1, '#FFECEEF2')])
# the background, in dp on the 108 canvas: the mark's dark disc, its light a little above the middle
G_BG = ('radial', dict(cx=54, cy=40, r=74), [(0, '#FF2A2B33'), (.55, '#FF101014'), (1, '#FF050506')])


def legend(app, ink):
    return [dict(l, **{k: ink for k in ('fill', 'stroke') if k in l}) for l in LEGENDS[app]]


def foreground(app):
    return [
        dict(d=rrect(31, 33.4, 38, 39, 10), fill='#80000000'),  # the key's shadow on the disc
        dict(d=rrect(31, 31, 38, 39, 10), fill=G_CAP),
        dict(d=rrect(33.6, 32.6, 32.8, 31.6, 8), fill=G_FACE),
        *legend(app, INK),
    ]


def monochrome(app):
    """One colour for themed icons: the key's outline and its legend."""
    white = '#FFFFFFFF'
    return [dict(d=rrect(32.2, 32.2, 35.6, 36.6, 9), stroke=white, width=2.6), *legend(app, white)]


def argb_to_css(c):
    a, rgb = int(c[1:3], 16) / 255, c[3:]
    return f'#{rgb}', round(a, 3)


# ---- vector drawables ----

def vd_color(attr, value):
    if isinstance(value, str):
        return f' android:{attr}="{value}"', ''
    kind, k, stops = value
    if kind == 'linear':
        g = (f'android:type="linear" android:startX="{k["x1"]}" android:startY="{k["y1"]}" '
             f'android:endX="{k["x2"]}" android:endY="{k["y2"]}"')
    else:
        g = f'android:type="radial" android:centerX="{k["cx"]}" android:centerY="{k["cy"]}" android:gradientRadius="{k["r"]}"'
    items = ''.join(f'\n                <item android:offset="{o}" android:color="{c}" />' for o, c in stops)
    return '', (f'\n            <aapt:attr name="android:{attr}">\n                <gradient {g}>{items}\n'
                f'                </gradient>\n            </aapt:attr>')


def vd_path(e, indent='        '):
    attrs, inner = f' android:pathData="{e["d"]}"', ''
    if 'fill' in e:
        a, i = vd_color('fillColor', e['fill']); attrs += a; inner += i
    if 'stroke' in e:
        a, i = vd_color('strokeColor', e['stroke']); attrs += a; inner += i
        attrs += f' android:strokeWidth="{e["width"]}" android:strokeLineCap="round" android:strokeLineJoin="round"'
    return f'{indent}<path{attrs}>{inner}\n{indent}</path>' if inner else f'{indent}<path{attrs} />'


def vector(comment, elements, group=True):
    body = '\n'.join(vd_path(e, '        ' if group else '    ') for e in elements)
    if group:  # mark units into the 108 dp canvas, the key's centre on the canvas centre
        body = (f'    <group android:pivotX="{PIVOT[0]}" android:pivotY="{PIVOT[1]}" android:scaleX="{SCALE}" android:scaleY="{SCALE}" '
                f'android:translateX="{n(54 - PIVOT[0])}" android:translateY="{n(54 - PIVOT[1])}">\n{body}\n    </group>')
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- {comment} Made by tools/icon/make_icon.py: change that, not this. -->\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    xmlns:aapt="http://schemas.android.com/aapt"\n'
            f'    android:width="108dp"\n    android:height="108dp"\n'
            f'    android:viewportWidth="108"\n    android:viewportHeight="108">\n{body}\n</vector>\n')


BACKGROUND = [dict(d='M0,0h108v108h-108z', fill='#FF040405'), dict(d='M0,0h108v108h-108z', fill=G_BG)]


# ---- SVG of the whole icon ----

def svg_paint(value, defs, name):
    if isinstance(value, str):
        c, a = argb_to_css(value)
        return c, a
    kind, k, stops = value
    gid = f'g{len(defs)}'
    st = ''.join(f'<stop offset="{o}" stop-color="{argb_to_css(c)[0]}" stop-opacity="{argb_to_css(c)[1]}"/>' for o, c in stops)
    if kind == 'linear':
        defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{k["x1"]}" y1="{k["y1"]}" x2="{k["x2"]}" y2="{k["y2"]}">{st}</linearGradient>')
    else:
        defs.append(f'<radialGradient id="{gid}" gradientUnits="userSpaceOnUse" cx="{k["cx"]}" cy="{k["cy"]}" r="{k["r"]}">{st}</radialGradient>')
    return f'url(#{gid})', 1


def svg_els(elements, defs):
    out = []
    for e in elements:
        a = f'd="{e["d"]}"'
        if 'fill' in e:
            c, o = svg_paint(e['fill'], defs, 'f'); a += f' fill="{c}" fill-opacity="{o}"'
        else:
            a += ' fill="none"'
        if 'stroke' in e:
            c, o = svg_paint(e['stroke'], defs, 's')
            a += f' stroke="{c}" stroke-opacity="{o}" stroke-width="{e["width"]}" stroke-linecap="round" stroke-linejoin="round"'
        out.append(f'<path {a}/>')
    return ''.join(out)


def svg(app):
    defs = []
    bg = svg_els(BACKGROUND, defs)
    fg = svg_els(foreground(app), defs)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="108" height="108" viewBox="0 0 108 108"><defs>{"".join(defs)}</defs>'
            f'{bg}<g transform="translate(54 54) scale({SCALE}) translate({-PIVOT[0]} {-PIVOT[1]})">{fg}</g></svg>\n')


def write(path, text):
    with open(os.path.join(ROOT, path), 'w') as f:
        f.write(text)


for app, module, name in [('kaon', 'app', 'Kaon'), ('voice', 'voice', 'Kaon Voice')]:
    res = f'{module}/src/main/res'
    write(f'{res}/drawable/ic_launcher_background.xml', vector(f'{name} launcher background: the dark disc of the Kaon mark.', BACKGROUND, group=False))
    write(f'{res}/drawable/ic_launcher_foreground.xml', vector(f'{name} launcher foreground: the Kaon key.', foreground(app)))
    write(f'{res}/drawable/ic_launcher_monochrome.xml', vector(f'{name} themed icon: the key and its legend in one colour.', monochrome(app)))
    write(f'tools/icon/{app}.svg', svg(app))
