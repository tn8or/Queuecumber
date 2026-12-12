# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Usage: python3 design/screenshot-art.py Queuecumber/Resources/Screenshots
# The silent 47-minute episode next to it was made with:
#   ffmpeg -f lavfi -i anullsrc=r=8000:cl=mono -t 2820 -c:a aac -b:a 8k screenshot-episode.m4a
# Each series is drawn in its own style, text-free, so the library looks
# like the work of many different makers.
import math, random, sys
from PIL import Image, ImageDraw, ImageFilter

OUT = sys.argv[1]
S = 1200  # drawn at 2x, saved at 600 for smooth edges
rng = random.Random(7)

def new(bg):
    im = Image.new("RGB", (S, S), bg)
    return im, ImageDraw.Draw(im, "RGBA")

def gradient(top, bottom):
    im = Image.new("RGB", (S, S))
    d = ImageDraw.Draw(im)
    for y in range(S):
        t = y / (S - 1)
        d.line((0, y, S, y), fill=tuple(int(a + (b - a) * t) for a, b in zip(top, bottom)))
    return im, ImageDraw.Draw(im, "RGBA")

def hexrgb(h): return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))

arts = {}

# 1 commute: city skyline at dusk, gradient sky
im, d = gradient(hexrgb("#ff9a62"), hexrgb("#5a2a6e"))
x = 0
while x < S:
    w = rng.randint(90, 170); h = rng.randint(300, 720)
    d.rectangle((x, S - h, x + w, S), fill=(40, 22, 60))
    for wy in range(S - h + 40, S - 40, 70):
        for wx in range(x + 20, x + w - 30, 45):
            if rng.random() < 0.45: d.rectangle((wx, wy, wx + 18, wy + 28), fill=(255, 214, 120))
    x += w + rng.randint(8, 30)
arts["art-commute"] = im

# 2 saltmarsh: layered sea waves, flat paper-cut look
im, d = new("#f4ead8")
d.ellipse((760, 160, 1000, 400), fill="#e9883b")
for i, c in enumerate(["#9cc7c9", "#5f9ea8", "#2f6f80", "#1d4756"]):
    base = 520 + i * 150
    pts = [(0, S)] + [(x, base + 50 * math.sin(x / 140 + i * 1.3)) for x in range(0, S + 20, 20)] + [(S, S)]
    d.polygon(pts, fill=c)
arts["art-saltmarsh"] = im

# 3 engine: neon line art on near-black
im, d = new("#0e1424")
for r in range(80, 560, 60):
    d.ellipse((600 - r, 600 - r, 600 + r, 600 + r), outline=(80, 200, 255, 200 - r // 4), width=10)
d.line((150, 600, 1050, 600), fill="#ffd166", width=14)
d.ellipse((560, 560, 640, 640), fill="#ffd166")
arts["art-engine"] = im

# 4 ledger: bold bar chart, flat
im, d = new("#e85d4a")
for i, h in enumerate((260, 520, 380, 660, 460)):
    d.rounded_rectangle((180 + i * 180, 960 - h, 300 + i * 180, 960), 24, fill="#fff4e6")
d.line((150, 1000, 1050, 1000), fill="#fff4e6", width=16)
arts["art-ledger"] = im

# 5 clay: concentric pot glazes, earthy
im, d = new("#efe6d8")
d.ellipse((240, 240, 960, 960), fill="#c4572b")
d.ellipse((400, 400, 800, 800), fill="#efe6d8")
d.ellipse((520, 520, 680, 680), fill="#2d2a26")
arts["art-clay"] = im

# 6 fieldnotes: topographic contour lines
im, d = new("#2f4b3a")
for k in range(14):
    r = 80 + k * 45
    pts = [(600 + (r + 30 * math.sin(a * 3 + k)) * math.cos(a), 640 + (r * 0.8 + 25 * math.cos(a * 2 + k)) * math.sin(a)) for a in [t / 60 * 2 * math.pi for t in range(61)]]
    d.line(pts, fill="#d9e8c4", width=6)
arts["art-fieldnotes"] = im

# 7 halftime: football pitch from above
im, d = new("#2e8b57")
for i in range(0, S, 150): d.rectangle((i, 0, i + 75, S), fill="#33985f")
d.rectangle((120, 120, 1080, 1080), outline="white", width=14)
d.line((600, 120, 600, 1080), fill="white", width=14)
d.ellipse((450, 450, 750, 750), outline="white", width=14)
d.ellipse((585, 585, 615, 615), fill="white")
arts["art-halftime"] = im

# 8 starlight: planet with rings on star field
im, d = gradient(hexrgb("#0b0b2b"), hexrgb("#2b1650"))
for _ in range(220):
    x, y, r = rng.randint(0, S), rng.randint(0, S), rng.choice((2, 3, 4, 6))
    d.ellipse((x - r, y - r, x + r, y + r), fill=(255, 255, 255, rng.randint(120, 255)))
d.ellipse((380, 380, 820, 820), fill="#f2a65a")
d.ellipse((380, 380, 820, 820), outline="#ffd29a", width=8)
d.ellipse((200, 540, 1000, 660), outline="#ffe6c2", width=18)
arts["art-starlight"] = im

# 9 kitchen: overlapping translucent circles, warm
im, d = new("#fbf3e4")
for (x, y, r, c) in [(450, 480, 300, (231, 111, 81, 190)), (760, 520, 280, (244, 162, 97, 190)), (600, 780, 280, (42, 157, 143, 170))]:
    d.ellipse((x - r, y - r, x + r, y + r), fill=c)
arts["art-kitchen"] = im

# 10 yesterday: halftone dots, vintage newspaper
im, d = new("#f1e7d0")
for y in range(0, S, 40):
    for x in range(0, S, 40):
        dist = math.hypot(x - 600, y - 600) / 850
        r = max(0, 17 * (1 - dist))
        d.ellipse((x - r, y - r, x + r, y + r), fill="#7a1f1f")
arts["art-yesterday"] = im

# 11 mind: soft blurred gradient blobs
im, d = new("#c9d6ff")
for (x, y, r, c) in [(400, 400, 360, "#ff9ad5"), (820, 520, 380, "#8ec5ff"), (560, 880, 340, "#b8f2c5")]:
    d.ellipse((x - r, y - r, x + r, y + r), fill=c)
im = im.filter(ImageFilter.GaussianBlur(120))
arts["art-mind"] = im

# 12 books: stacked book spines
im, d = new("#1f3a5f")
y = 1040
for c, w in [("#f4d35e", 700), ("#ee964b", 640), ("#f95738", 760), ("#faf0ca", 600), ("#0d3b66", 680), ("#f4d35e", 560)]:
    h = 120; x = 600 - w // 2 + rng.randint(-40, 40)
    d.rounded_rectangle((x, y - h, x + w, y), 14, fill=c)
    y -= h + 14
arts["art-books"] = im

# 13 vinyl: record with label
im, d = new("#f7c8d0")
d.ellipse((150, 150, 1050, 1050), fill="#151515")
for r in range(200, 440, 26):
    d.ellipse((600 - r, 600 - r, 600 + r, 600 + r), outline="#2c2c2c", width=4)
d.ellipse((440, 440, 760, 760), fill="#e63946")
d.ellipse((585, 585, 615, 615), fill="#f7c8d0")
arts["art-vinyl"] = im

# 14 run: diagonal speed stripes, sporty
im, d = new("#ffde59")
for i in range(-4, 10):
    x = i * 160
    d.polygon([(x, S), (x + 80, S), (x + 80 + 700, 0), (x + 700, 0)], fill="#ff5757" if i % 2 else "#ffde59")
d.ellipse((760, 160, 1000, 400), fill="#1b1b1b")
arts["art-run"] = im

# 15 sky: kids' style rainbow and cloud
im, d = new("#8fd3ff")
for i, c in enumerate(["#ff595e", "#ffca3a", "#8ac926", "#1982c4", "#6a4c93"]):
    r = 520 - i * 70
    d.pieslice((600 - r, 820 - r, 600 + r, 820 + r), 180, 360, fill=c)
d.pieslice((600 - 170, 820 - 170, 600 + 170, 820 + 170), 180, 360, fill="#8fd3ff")
for (x, y, r) in [(260, 860, 120), (380, 820, 150), (520, 880, 110), (900, 860, 120), (780, 830, 140)]:
    d.ellipse((x - r, y - r, x + r, y + r), fill="white")
arts["art-sky"] = im

# 16 garden: leaves pattern, botanical
im, d = new("#eef4e6")
for k in range(9):
    a = k / 9 * 2 * math.pi
    cx, cy = 600 + 300 * math.cos(a), 600 + 300 * math.sin(a)
    leaf = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ld = ImageDraw.Draw(leaf)
    ld.ellipse((cx - 70, cy - 180, cx + 70, cy + 180), fill=(46, 125, 50, 220) if k % 2 else (129, 199, 132, 230))
    leaf = leaf.rotate(-math.degrees(a) + 90, center=(cx, cy))
    im.paste(leaf, (0, 0), leaf)
d = ImageDraw.Draw(im)
d.ellipse((500, 500, 700, 700), fill="#f9a825")
arts["art-garden"] = im

for name, im in arts.items():
    im.convert("RGB").resize((600, 600), Image.LANCZOS).save(f"{OUT}/{name}.png", optimize=True)
print(len(arts))
