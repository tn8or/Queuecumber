# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

# Makes the Apple TV icon layers and Top Shelf images from the iPhone icon
# (icon.svg), into QueuecumberTV/Assets.xcassets/AppIcon.brandassets.
# Run: python3 design/tv-icon.py QueuecumberTV
import json, os, sys
from PIL import Image, ImageDraw
root = sys.argv[1]
BG="#1B4332"
def emblem(size, ring=True):
    # The iPhone icon's slice (design/icon.svg), drawn in a 200-unit box, scaled.
    S=4; W=size*S; k=W/200
    im=Image.new("RGBA",(W,W),(0,0,0,0)); d=ImageDraw.Draw(im)
    def circ(cx,cy,r,fill=None,outline=None,width=0):
        d.ellipse([(cx-r)*k,(cy-r)*k,(cx+r)*k,(cy+r)*k],fill=fill,outline=outline,width=int(width*k))
    def ell(cx,cy,rx,ry,fill): d.ellipse([(cx-rx)*k,(cy-ry)*k,(cx+rx)*k,(cy+ry)*k],fill=fill)
    if ring:
        import math
        # dashed ring r=78, dash 18 gap 12
        r=78; circum=2*math.pi*r; n=int(circum/30)
        for i in range(n):
            a0=i*30/r; a1=(i*30+18)/r
            d.arc([(100-r)*k,(100-r)*k,(100+r)*k,(100+r)*k],math.degrees(a0),math.degrees(a1),fill=(64,145,108,153),width=int(4*k))
    circ(100,100,64,fill="#2D6A4F",outline="#74C69D",width=4)
    circ(100,100,54,fill="#D8F3DC")
    for cx,cy,rx,ry in [(100,64,5,11),(100,136,5,11),(64,100,11,5),(136,100,11,5)]: ell(cx,cy,rx,ry,"#95D5B2")
    for cx,cy in [(76,76),(124,124),(124,76),(76,124)]: circ(cx,cy,6,fill="#95D5B2")
    circ(100,100,22,fill=BG)
    d.polygon([(95*k,90*k),(112*k,100*k),(95*k,110*k)],fill="#D8F3DC")
    return im.resize((size,size),Image.LANCZOS)

def layer_images(w,h):
    back=Image.new("RGBA",(w,h),BG)
    front=Image.new("RGBA",(w,h),(0,0,0,0))
    e=emblem(int(h*0.78)); front.alpha_composite(e,((w-e.width)//2,(h-e.height)//2))
    return front, back

def topshelf(w,h):
    im=Image.new("RGBA",(w,h),BG)
    small=int(h*0.32)
    faint=emblem(small,ring=False); faint.putalpha(faint.getchannel("A").point(lambda a:a*0.18))
    step=int(small*1.4)
    for row,y in enumerate(range(-small//2,h,step)):
        for x in range(-small+(row%2)*step//2,w,step):
            if abs(x+small/2-w/2) < h*0.6: continue  # keep clear of the big slice
            im.alpha_composite(faint,(x,y))
    big=emblem(int(h*0.8)); im.alpha_composite(big,((w-big.width)//2,(h-big.height)//2))
    return im.convert("RGB")

info={"author":"xcode","version":1}
def wjson(p,o):
    os.makedirs(os.path.dirname(p),exist_ok=True); open(p,"w").write(json.dumps(o,indent=2)+"\n")
cat=os.path.join(root,"Assets.xcassets"); wjson(os.path.join(cat,"Contents.json"),{"info":info})
brand=os.path.join(cat,"AppIcon.brandassets")
wjson(os.path.join(brand,"Contents.json"),{"assets":[
 {"filename":"App Icon - App Store.imagestack","idiom":"tv","role":"primary-app-icon","size":"1280x768"},
 {"filename":"App Icon.imagestack","idiom":"tv","role":"primary-app-icon","size":"400x240"},
 {"filename":"Top Shelf Image Wide.imageset","idiom":"tv","role":"top-shelf-image-wide","size":"2320x720"},
 {"filename":"Top Shelf Image.imageset","idiom":"tv","role":"top-shelf-image","size":"1920x720"}],"info":info})
def stack(name,w,h,scales):
    sp=os.path.join(brand,name+".imagestack")
    wjson(os.path.join(sp,"Contents.json"),{"info":info,"layers":[{"filename":"Front.imagestacklayer"},{"filename":"Back.imagestacklayer"}]})
    for layer in ["Front","Back"]:
        lp=os.path.join(sp,layer+".imagestacklayer"); wjson(os.path.join(lp,"Contents.json"),{"info":info})
        imgs=[]
        for s in scales:
            f,b=layer_images(w*s,h*s); im=f if layer=="Front" else b
            fn=f"{layer.lower()}@{s}x.png"; os.makedirs(os.path.join(lp,"Content.imageset"),exist_ok=True)
            im.save(os.path.join(lp,"Content.imageset",fn)); imgs.append({"filename":fn,"idiom":"tv","scale":f"{s}x"})
        wjson(os.path.join(lp,"Content.imageset","Contents.json"),{"images":imgs,"info":info})
stack("App Icon",400,240,[1,2]); stack("App Icon - App Store",1280,768,[1])
def shelf(name,w,h):
    p=os.path.join(brand,name+".imageset"); imgs=[]
    for s in [1,2]:
        fn=f"top-shelf@{s}x.png"; os.makedirs(p,exist_ok=True); topshelf(w*s,h*s).save(os.path.join(p,fn)); imgs.append({"filename":fn,"idiom":"tv","scale":f"{s}x"})
    wjson(os.path.join(p,"Contents.json"),{"images":imgs,"info":info})
shelf("Top Shelf Image",1920,720); shelf("Top Shelf Image Wide",2320,720)
