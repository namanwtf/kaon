"""Builds the launcher icons of Kaon and Kaon Voice from the Kaon mark (tools/readme/kaon-mark.svg).

Writes, for each app, the adaptive icon's layers as vector drawables (background, foreground, monochrome) and an SVG of the
whole icon (tools/icon/<app>.svg) that tools/render.js turns into the store icon. Usage: python3 -I tools/icon/make_icon.py
The mark is drawn on a 100 x 100 canvas; the icon's layers are 108 dp, and the mark is scaled into the 66 dp circle that
every launcher shows whatever its mask.
"""
import os, re

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
SCALE = 0.8  # mark units to dp: the orbit's ends (41 units from the centre) land inside the 33 dp safe radius
INK = '#FF0D0E12'


def orbit_halves():
    """The two halves of the mark's orbit (back, behind the key; front, over it) as path data."""
    svg = open(os.path.join(ROOT, 'tools', 'readme', 'kaon-mark.svg')).read()
    paths = re.findall(r'<path d="(M[0-9., L]+)" fill="none" stroke="url\(#orb\)"', svg)
    assert len(paths) == 2, 'the mark should have two orbit halves'
    return paths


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
G_ORB = ('linear', dict(x1=8, y1=0, x2=92, y2=0), [(0, '#26FFFFFF'), (.5, '#8CFFFFFF'), (1, '#E6FFFFFF')])
G_GLOW = ('radial', dict(cx=74.87, cy=31.21, r=7), [(0, '#8CFFFFFF'), (1, '#00FFFFFF')])
# the background, in dp on the 108 canvas: the mark's dark disc, its light a little above the middle
G_BG = ('radial', dict(cx=54, cy=38, r=76), [(0, '#FF202128'), (.6, '#FF0C0C0F'), (1, '#FF040405')])


def foreground(app):
    back, front = orbit_halves()
    return [
        dict(d=back, stroke=G_ORB, width=1.5),
        dict(d=rrect(31, 33.1, 38, 39, 10), fill='#73000000'),  # the key's shadow
        dict(d=rrect(31, 31, 38, 39, 10), fill=G_CAP),
        dict(d=rrect(33.6, 32.6, 32.8, 31.6, 8), fill=G_FACE),
        *LEGENDS[app],
        dict(d=front, stroke=G_ORB, width=1.5),
        dict(d=circle(74.87, 31.21, 7), fill=G_GLOW),
        dict(d=circle(74.87, 31.21, 3.3), fill='#FFFFFFFF'),
        dict(d=circle(19.61, 70.56, 2.3), fill='#BFFFFFFF'),
    ]


def outside_key(d, margin=3.2):
    """[d] (a polyline) without the stretches that cross the key, so that in one colour the orbit passes behind it."""
    pts = [tuple(map(float, q.split(','))) for q in re.findall(r'[0-9.]+,[0-9.]+', d)]
    inside = lambda x, y: 32.5 - margin < x < 67.5 + margin and 32.5 - margin < y < 68.5 + margin
    runs, run = [], []
    for x, y in pts:
        if inside(x, y):
            if len(run) > 1: runs.append(run)
            run = []
        else:
            run.append((x, y))
    if len(run) > 1: runs.append(run)
    return ' '.join('M' + ' L'.join(f'{x},{y}' for x, y in r) for r in runs)


def monochrome(app):
    """One colour for themed icons: the key's outline, its legend, the orbit (behind the key) and the particle."""
    back, front = orbit_halves()
    white = '#FFFFFFFF'
    legend = [dict(l, **({'stroke': white} if 'stroke' in l else {'fill': white})) for l in LEGENDS[app]]
    return [
        dict(d=outside_key(back), stroke=white, width=2.2),
        dict(d=outside_key(front), stroke=white, width=2.2),
        dict(d=rrect(32.5, 32.5, 35, 36, 9), stroke=white, width=3),
        *legend,
        dict(d=circle(74.87, 31.21, 4), fill=white),
        dict(d=circle(19.61, 70.56, 2.6), fill=white),
    ]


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
    if group:  # mark units into the 108 dp canvas, centred
        t = 54 - 50  # the pivot (50, 50) moves to the canvas centre
        body = (f'    <group android:pivotX="50" android:pivotY="50" android:scaleX="{SCALE}" android:scaleY="{SCALE}" '
                f'android:translateX="{t}" android:translateY="{t}">\n{body}\n    </group>')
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
    t = 54 - 50 * SCALE
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="108" height="108" viewBox="0 0 108 108"><defs>{"".join(defs)}</defs>'
            f'{bg}<g transform="translate({t} {t}) scale({SCALE})">{fg}</g></svg>\n')


def write(path, text):
    with open(os.path.join(ROOT, path), 'w') as f:
        f.write(text)


for app, module, name in [('kaon', 'app', 'Kaon'), ('voice', 'voice', 'Kaon Voice')]:
    res = f'{module}/src/main/res'
    write(f'{res}/drawable/ic_launcher_background.xml', vector(f'{name} launcher background: the dark disc of the Kaon mark.', BACKGROUND, group=False))
    write(f'{res}/drawable/ic_launcher_foreground.xml', vector(f'{name} launcher foreground: the Kaon key and its orbit.', foreground(app)))
    write(f'{res}/drawable/ic_launcher_monochrome.xml', vector(f'{name} themed icon: the key, its legend and the orbit in one colour.', monochrome(app)))
    write(f'tools/icon/{app}.svg', svg(app))
