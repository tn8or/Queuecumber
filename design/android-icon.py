# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

# Makes the Android adaptive icon from the iPhone icon (icon.svg) as vector
# drawables: the dark green background, the slice as foreground, and a
# one-colour version for themed icons (Android 13 and later).
# Run: python3 design/android-icon.py android/app/src/main/res
import math, os, sys

res = sys.argv[1]
BG = "#1B4332"
# icon.svg draws in a 200-unit box; the adaptive icon is 108 dp, of which
# the middle 66 dp always shows. The dashed ring (r 78) fits inside it.
K = 33 / 80
def p(v): return round(54 + (v - 100) * K, 3)
def s(v): return round(v * K, 3)

def circle(cx, cy, r):
    x, y, r = p(cx), p(cy), s(r)
    return f"M{x - r},{y} a{r},{r} 0 1,0 {2 * r},0 a{r},{r} 0 1,0 {-2 * r},0 Z"

def ellipse(cx, cy, rx, ry):
    x, y, rx, ry = p(cx), p(cy), s(rx), s(ry)
    return f"M{x - rx},{y} a{rx},{ry} 0 1,0 {2 * rx},0 a{rx},{ry} 0 1,0 {-2 * rx},0 Z"

def ring_dashes(r=78, dash=18, gap=12):
    # The dashed ring as arcs, since vector drawables have no dash pattern.
    paths, n = [], int(2 * math.pi * r / (dash + gap))
    for i in range(n):
        a0, a1 = i * (dash + gap) / r, (i * (dash + gap) + dash) / r
        x0, y0 = p(100 + r * math.cos(a0)), p(100 + r * math.sin(a0))
        x1, y1 = p(100 + r * math.cos(a1)), p(100 + r * math.sin(a1))
        paths.append(f"M{x0},{y0} A{s(r)},{s(r)} 0 0,1 {x1},{y1}")
    return " ".join(paths)

seeds = " ".join(
    [ellipse(100, 64, 5, 11), ellipse(100, 136, 5, 11), ellipse(64, 100, 11, 5), ellipse(136, 100, 11, 5)]
    + [circle(x, y, 6) for x, y in [(76, 76), (124, 124), (124, 76), (76, 124)]]
)
play = f"M{p(95)},{p(90)} L{p(112)},{p(100)} L{p(95)},{p(110)} Z"

HEADER = """<?xml version="1.0" encoding="utf-8"?>
<!-- This Source Code Form is subject to the terms of the Mozilla Public
   - License, v. 2.0. If a copy of the MPL was not distributed with this
   - file, You can obtain one at https://mozilla.org/MPL/2.0/. -->
<!-- Made by design/android-icon.py from design/icon.svg; edit those instead. -->
"""

def vector(body):
    return HEADER + f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
{body}</vector>
"""

def path(data, fill=None, stroke=None, width=None, alpha=None):
    attrs = [f'android:pathData="{data}"']
    if fill: attrs.append(f'android:fillColor="{fill}"')
    if stroke:
        attrs += [f'android:strokeColor="{stroke}"', f'android:strokeWidth="{s(width)}"', 'android:strokeLineCap="butt"']
    if alpha: attrs.append(f'android:strokeAlpha="{alpha}"')
    return "    <path\n        " + "\n        ".join(attrs) + " />\n"

foreground = vector(
    path(ring_dashes(), stroke="#40916C", width=4, alpha="0.6")
    + path(circle(100, 100, 64), fill="#2D6A4F", stroke="#74C69D", width=4)
    + path(circle(100, 100, 54), fill="#D8F3DC")
    + path(seeds, fill="#95D5B2")
    + path(circle(100, 100, 22), fill=BG)
    + path(play, fill="#D8F3DC")
)
# Themed icons: one colour, with the holes cut out (even-odd fill).
mono = vector(
    path(ring_dashes(), stroke="#FFFFFF", width=4)
    + "    <path\n        android:fillType=\"evenOdd\"\n        android:fillColor=\"#FFFFFF\"\n"
    + f"        android:pathData=\"{circle(100, 100, 66)} {circle(100, 100, 54)} {seeds} {circle(100, 100, 22)} {play}\" />\n"
)
background = vector(f'    <path\n        android:fillColor="{BG}"\n        android:pathData="M0,0h108v108h-108z" />\n')
adaptive = HEADER + """<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
"""

os.makedirs(f"{res}/mipmap-anydpi", exist_ok=True)
for name, text in [
    ("drawable/ic_launcher_foreground.xml", foreground),
    ("drawable/ic_launcher_monochrome.xml", mono),
    ("drawable/ic_launcher_background.xml", background),
    ("mipmap-anydpi/ic_launcher.xml", adaptive),
]:
    with open(f"{res}/{name}", "w") as f:
        f.write(text)
