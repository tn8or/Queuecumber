#!/usr/bin/env python3
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

"""Puts each App Store screenshot in a device outline on a coloured
background, with a short caption above it. App Store screenshots keep the
size of the original (the size App Store Connect takes); Google Play takes
only 9:16 and 16:9, so there the background is widened to that shape.

    python3 ci/frame-screenshots.py IN_DIR OUT_DIR

IN_DIR holds the Screenshots workflow's PNGs, named
<device>-<language>-<NN-screen>.png (iphone-63-en-01-up-next.png), or
the Android screenshot workflow's (phone-android-en-01-up-next.png).
Captions and colours are below, one per screen; a screenshot with no
caption is left out, so a new screen fails loudly instead of shipping
without one. Needs Pillow and the Inter font (Debian/Ubuntu: fonts-inter).
"""

import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

FONT = os.environ.get("CAPTION_FONT", "/usr/share/fonts/opentype/inter/Inter-Bold.otf")

# Background gradients, top to bottom, taken from the made-up series'
# artwork (design/screenshot-art.py) so the set looks like the app.
SUNSET = ("#ff9a62", "#963c78")
SEA = ("#2f6f80", "#1d4756")
SKY = ("#5c96e6", "#463ca0")
CUCUMBER = ("#60aa46", "#1e5a32")
CORAL = ("#f06e5a", "#a0283c")
PLUM = ("#9a5ad2", "#3a2a78")
AMBER = ("#f0b43c", "#c0602a")
TEAL = ("#3cb4aa", "#1e6478")

# (caption in English, caption in Danish, background) for each screen.
SCREENS = {
    "iphone": {
        "01-up-next": ("Up Next picks your next episode", "Næste vælger dit næste afsnit", SUNSET),
        "02-topics": ("Learns the topics you like", "Lærer de emner, du kan lide", SKY),
        "03-now-playing": ("Picks up where you left off", "Fortsætter, hvor du slap", SEA),
        "04-latest": ("Everything new in one list", "Alt nyt samlet ét sted", CORAL),
        "05-library": ("Your series, ready offline", "Dine serier, klar offline", CUCUMBER),
        "06-series": ("Downloads follow your queue", "Downloads følger din kø", PLUM),
        "07-search": ("Bring your series from Apple Podcasts", "Tag dine serier med fra Apple Podcasts", AMBER),
        "08-settings": ("All on your device. No tracking.", "Alt sker på din enhed. Ingen sporing.", TEAL),
    },
    "tv": {
        "01-up-next": ("Up Next on the big screen", "Næste på den store skærm", SUNSET),
        "02-now-playing": ("Picks up where you left off", "Fortsætter, hvor du slap", SEA),
        "03-latest": ("Everything new in one list", "Alt nyt samlet ét sted", CORAL),
        "04-library": ("All your series", "Alle dine serier", CUCUMBER),
    },
}
SCREENS["ipad"] = SCREENS["iphone"]
# Google Play (android-screenshots.yml): phone-android-en-01-up-next.png and
# tablet-android-…, framed like iPhone and iPad. Android has no Apple
# Podcasts import, so its search screen says what it does there.
SCREENS["phone"] = dict(SCREENS["iphone"], **{
    "07-search": ("Find any podcast and follow it", "Find enhver podcast og følg den", AMBER),
})
SCREENS["tablet"] = SCREENS["phone"]
# Which outline each device gets.
STYLE = {"phone": "iphone", "tablet": "ipad"}
# The shape of the finished picture, where the store asks for one.
SHAPE = {"phone": (9, 16), "tablet": (16, 9)}


def hexrgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def gradient(size, top, bottom):
    w, h = size
    column = Image.new("RGB", (1, h))
    t, b = hexrgb(top), hexrgb(bottom)
    column.putdata([tuple(round(a + (c - a) * y / (h - 1)) for a, c in zip(t, b)) for y in range(h)])
    return column.resize((w, h))


def wrap(draw, text, font, width):
    """Lines that fit in width, broken at spaces."""
    lines, line = [], ""
    for word in text.split():
        trial = f"{line} {word}".strip()
        if line and draw.textlength(trial, font=font) > width:
            lines.append(line)
            line = word
        else:
            line = trial
    return lines + [line]


def balanced(draw, text, font, width):
    """Wrapped lines of even length: 'Up Next picks / your next episode',
    not 'Up Next picks your next / episode'."""
    lines = wrap(draw, text, font, width)
    if len(lines) < 2:
        return lines
    best = found = int(width)
    lo = 1
    while lo <= best:  # the narrowest width that keeps the same line count
        mid = (lo + best) // 2
        if len(wrap(draw, text, font, mid)) <= len(lines):
            best = mid - 1
            found = mid
        else:
            lo = mid + 1
    return wrap(draw, text, font, found)


def canvas(shot_size, device):
    """The smallest picture of the store's shape that the screenshot fits in."""
    if device not in SHAPE:
        return shot_size
    w, h = SHAPE[device]
    times = max(-(-shot_size[0] // w), -(-shot_size[1] // h))
    return w * times, h * times


def frame(shot, caption, colours, device):
    W, H = canvas(shot.size, device)
    device = STYLE.get(device, device)
    shot_w, shot_h = shot.size
    out = gradient((W, H), *colours).convert("RGBA")
    draw = ImageDraw.Draw(out)
    landscape = W > H

    # Caption: big, white, centred, at most two lines.
    size = round(min(W, H) * (0.075 if landscape else 0.08 if device == "iphone" else 0.06))
    font = ImageFont.truetype(FONT, size)
    lines = balanced(draw, caption, font, W * (0.7 if landscape else 0.86))
    line_height = round(size * 1.18)
    top = round(H * (0.06 if landscape else 0.055))
    for i, line in enumerate(lines):
        draw.text((W / 2, top + i * line_height), line, font=font, fill="white", anchor="ma")
    caption_bottom = top + len(lines) * line_height

    # The whole screen, in a dark outline, scaled into what's left.
    gap = round(H * 0.04)
    bezel_share = {"iphone": 0.03, "ipad": 0.022, "tv": 0.012}[device]
    corner_share = {"iphone": 0.13, "ipad": 0.035, "tv": 0.0}[device]
    y = caption_bottom + gap
    room_w, room_h = W * 0.9, H - y - gap
    scale = min(room_w / (shot_w * (1 + 2 * bezel_share)), room_h / (shot_h + 2 * shot_w * bezel_share))
    sw, sh = round(shot_w * scale), round(shot_h * scale)
    bezel = round(sw * bezel_share)
    screen = shot.convert("RGB").resize((sw, sh), Image.LANCZOS)
    radius = round(sw * corner_share)
    fw, fh = sw + 2 * bezel, sh + 2 * bezel
    x = (W - fw) // 2

    shadow = Image.new("L", out.size, 0)
    ImageDraw.Draw(shadow).rounded_rectangle(
        (x, y + bezel, x + fw, y + fh + bezel), radius + bezel, fill=110)
    shadow = shadow.resize((W // 8, H // 8)).filter(ImageFilter.GaussianBlur(4)).resize(out.size)
    out.paste((0, 0, 0), (0, 0), shadow)

    draw = ImageDraw.Draw(out)
    draw.rounded_rectangle((x, y, x + fw, y + fh), radius + bezel, fill=(18, 18, 20))
    mask = Image.new("L", (sw, sh), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, sw, sh), radius, fill=255)
    out.paste(screen, (x + bezel, y + bezel), mask)
    return out.convert("RGB")


def main(src, dst):
    os.makedirs(dst, exist_ok=True)
    missing = []
    count = 0
    for name in sorted(os.listdir(src)):
        if not name.endswith(".png"):
            continue
        device, size_or_lang, rest = name[:-4].split("-", 2)
        if device == "tv":
            language, screen = size_or_lang, rest
        else:  # iphone-63-en-01-up-next, ipad-13-da-…, phone-android-en-…
            language, screen = rest.split("-", 1)
        entry = SCREENS.get(device, {}).get(screen)
        if not entry:
            missing.append(name)
            continue
        english, danish, colours = entry
        caption = danish if language == "da" else english
        with Image.open(os.path.join(src, name)) as shot:
            framed = frame(shot, caption, colours, device)
            assert framed.size == canvas(shot.size, device)
            framed.save(os.path.join(dst, name))
        count += 1
        print(f"{name}: {caption}")
    if missing:
        sys.exit(f"No caption for: {', '.join(missing)} (add them to SCREENS in {sys.argv[0]})")
    if not count:
        sys.exit(f"No screenshots in {src}")


if __name__ == "__main__":
    main(*sys.argv[1:3])
