# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Usage: python3 design/screenshot-art.py Queuecumber/Resources/Screenshots
# The silent 47-minute episode next to it was made with:
#   ffmpeg -f lavfi -i anullsrc=r=8000:cl=mono -t 2820 -c:a aac -b:a 8k screenshot-episode.m4a
# Generates the made-up show artwork for App Store screenshots (no text, no real shows).
import sys
from PIL import Image, ImageDraw
out = sys.argv[1]
S = 600
def img(bg): 
    im = Image.new("RGB", (S, S), bg); return im, ImageDraw.Draw(im)
arts = {}
im, d = img("#1f6f50"); d.ellipse((90,90,510,510), fill="#9fd8b5"); d.rectangle((280,60,320,540), fill="#1f6f50"); arts["art-commute"]=im
im, d = img("#f2b134"); d.polygon([(300,90),(520,500),(80,500)], fill="#6b3e26"); d.ellipse((250,300,350,400), fill="#f2b134"); arts["art-saltmarsh"]=im
im, d = img("#22304a"); [d.ellipse((300-r,300-r,300+r,300+r), outline="#7fb7ff", width=18) for r in (60,130,200,270)]; arts["art-engine"]=im
im, d = img("#e85d4a"); [d.rectangle((90+i*90,420-h,150+i*90,480), fill="#fff4e6") for i,h in enumerate((120,260,180,320,220))]; arts["art-ledger"]=im
im, d = img("#efe6d8"); d.ellipse((120,120,480,480), fill="#c4572b"); d.ellipse((200,200,400,400), fill="#efe6d8"); d.ellipse((260,260,340,340), fill="#2d2a26"); arts["art-clay"]=im
im, d = img("#5b3f8c"); [d.line((0,y,S,y+120), fill="#c9b6ff", width=22) for y in range(-60,600,110)]; arts["art-fieldnotes"]=im
im, d = img("#0f8b8d"); d.pieslice((60,60,540,540), 200, 340, fill="#f7f3e3"); d.ellipse((260,260,340,340), fill="#f7f3e3"); arts["art-halftime"]=im
for name, im in arts.items(): im.save(f"{out}/{name}.png", optimize=True)
