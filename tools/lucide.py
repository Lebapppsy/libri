#!/usr/bin/env python3
"""Turns Lucide's SVG icons into Android vector drawables, unchanged in shape.

    python3 tools/lucide.py design/icons/lucide app/src/main/res/drawable

Every `name.svg` in the first folder becomes `ic_name.xml` in the second (dashes become underscores).
The icon keeps Lucide's 24 x 24 box, its 2 px stroke and its round ends and joins. It is drawn in
black; the app tints it with the palette's ink when it draws it.

A few icons are also wanted painted solid (the play key, a star that is on, a bookmark that is set,
the dark half of the day-and-night ball). For those this also writes `ic_name_filled.xml`: the same
shapes, filled. Which ones, and which of their shapes, is the FILLED table below.

To add an icon: take the SVG from Lucide (lucide.dev, package `lucide-static`, folder `icons/`),
put it in `design/icons/lucide/`, run this, and add a line to `Icons.kt`. Do not redraw icons.
Lucide's license (ISC) asks for its notice to travel with the icons: it is in
`app/src/main/assets/licenses/lucide.txt` and the About screen shows it.
"""
import os
import re
import sys

# name -> the shapes to fill in the extra "_filled" drawable: 'all', or the numbers of the shapes (first is 0)
FILLED = {'play': 'all', 'pause': 'all', 'star': 'all', 'bookmark': 'all', 'contrast': [1]}

ARGS = {'m': 2, 'l': 2, 'h': 1, 'v': 1, 'c': 6, 's': 4, 'q': 4, 't': 2, 'a': 7, 'z': 0}
NUMBER = re.compile(r'[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?')


def tidy(d):
    """The same path, written with one space between every number, so no reader can split it wrongly.
    An arc's two flags are single digits that may be glued to the next number ("a1 1 0 011 1")."""
    out, i, n = [], 0, len(d)
    while i < n:
        ch = d[i]
        if ch.isspace() or ch == ',':
            i += 1
            continue
        if ch.lower() not in ARGS:
            raise ValueError('not a path command: %r in %r' % (ch, d))
        cmd, want = ch, ARGS[ch.lower()]
        i += 1
        out.append(cmd)
        if want == 0:
            continue
        got = 0
        while True:
            while i < n and (d[i].isspace() or d[i] == ','):
                i += 1
            if i >= n or d[i].lower() in ARGS:
                break
            if cmd.lower() == 'a' and got % 7 in (3, 4):
                if d[i] not in '01':
                    raise ValueError('bad arc flag in %r' % d)
                out.append(d[i])
                i += 1
            else:
                m = NUMBER.match(d, i)
                if not m:
                    raise ValueError('bad number at %d in %r' % (i, d))
                out.append(m.group(0))
                i = m.end()
            got += 1
        if got == 0 or got % want:
            raise ValueError('wrong count of numbers after %s in %r' % (cmd, d))
    return ' '.join(out)


def num(x):
    return ('%.4f' % x).rstrip('0').rstrip('.')


def shape_path(tag, a):
    """One SVG shape as path data."""
    f = lambda k, default=0.0: float(a.get(k, default))
    if tag == 'path':
        return tidy(a['d'])
    if tag == 'line':
        return 'M %s %s L %s %s' % (num(f('x1')), num(f('y1')), num(f('x2')), num(f('y2')))
    if tag in ('circle', 'ellipse'):
        rx = f('r') if tag == 'circle' else f('rx')
        ry = f('r') if tag == 'circle' else f('ry')
        cx, cy = f('cx'), f('cy')
        return 'M %s %s a %s %s 0 1 0 %s 0 a %s %s 0 1 0 %s 0 z' % (num(cx - rx), num(cy), num(rx), num(ry), num(2 * rx), num(rx), num(ry), num(-2 * rx))
    if tag == 'rect':
        x, y, w, h = f('x'), f('y'), f('width'), f('height')
        rx = f('rx', a.get('ry', 0))
        ry = f('ry', a.get('rx', 0))
        rx, ry = min(rx, w / 2), min(ry, h / 2)
        if rx == 0 or ry == 0:
            return 'M %s %s h %s v %s h %s z' % (num(x), num(y), num(w), num(h), num(-w))
        return ('M %s %s h %s a %s %s 0 0 1 %s %s v %s a %s %s 0 0 1 %s %s h %s a %s %s 0 0 1 %s %s v %s a %s %s 0 0 1 %s %s z' % (
            num(x + rx), num(y), num(w - 2 * rx), num(rx), num(ry), num(rx), num(ry), num(h - 2 * ry), num(rx), num(ry), num(-rx), num(ry),
            num(-(w - 2 * rx)), num(rx), num(ry), num(-rx), num(-ry), num(-(h - 2 * ry)), num(rx), num(ry), num(rx), num(-ry)))
    if tag in ('polyline', 'polygon'):
        pts = NUMBER.findall(a['points'])
        if len(pts) < 4 or len(pts) % 2:
            raise ValueError('bad points')
        d = 'M %s %s' % (pts[0], pts[1]) + ''.join(' L %s %s' % (pts[i], pts[i + 1]) for i in range(2, len(pts), 2))
        return d + (' z' if tag == 'polygon' else '')
    raise ValueError('a shape this script does not know: ' + tag)


def convert(svg, fill=None):
    """The vector drawable for one Lucide SVG. `fill`: None, 'all', or the numbers of the shapes to paint solid."""
    head = re.search(r'<svg\b[^>]*>', svg).group(0)
    if 'viewBox="0 0 24 24"' not in head:
        raise ValueError('not on the 24 x 24 box')
    width = re.search(r'stroke-width="([\d.]+)"', head)
    paths = []
    for tag, attrs in re.findall(r'<(?!/|!|svg\b)([a-z]+)\b([^>]*?)/?>', svg):
        a = dict(re.findall(r'([a-zA-Z0-9:-]+)="([^"]*)"', attrs))
        if a.get('fill', 'none') not in ('none', 'currentColor'):
            raise ValueError('a fill this script does not know: ' + a['fill'])
        solid = fill == 'all' or (isinstance(fill, list) and len(paths) in fill)
        paths.append((shape_path(tag, a), solid or a.get('fill') == 'currentColor'))
    if not paths:
        raise ValueError('no shapes')
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
             '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">']
    for d, filled in paths:
        lines.append('    <path android:pathData="%s"' % d)
        if filled:
            lines.append('        android:fillColor="#FF000000"')
        lines.append('        android:strokeColor="#FF000000" android:strokeWidth="%s"' % (width.group(1) if width else '2'))
        lines.append('        android:strokeLineCap="round" android:strokeLineJoin="round" />')
    lines.append('</vector>')
    return '\n'.join(lines) + '\n'


def main(src, out):
    os.makedirs(out, exist_ok=True)
    done = 0
    for name in sorted(os.listdir(src)):
        if not name.endswith('.svg'):
            continue
        with open(os.path.join(src, name), encoding='utf-8') as f:
            svg = f.read()
        stem = 'ic_' + name[:-4].replace('-', '_')
        with open(os.path.join(out, stem + '.xml'), 'w', encoding='utf-8') as f:
            f.write(convert(svg))
        done += 1
        if name[:-4] in FILLED:
            with open(os.path.join(out, stem + '_filled.xml'), 'w', encoding='utf-8') as f:
                f.write(convert(svg, FILLED[name[:-4]]))
            done += 1
    print('%d icons' % done)


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
