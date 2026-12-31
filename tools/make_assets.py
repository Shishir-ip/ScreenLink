#!/usr/bin/env python3
"""Generate ScreenLink repo logo + banner matching the app's monochrome liquid-glass identity."""
from PIL import Image, ImageDraw, ImageFont, ImageFilter
import os, math

OUT = os.path.join(os.path.dirname(__file__), "..", "assets")
os.makedirs(OUT, exist_ok=True)
FONT = "C:/Windows/Fonts/segoeui.ttf"
FONTB = "C:/Windows/Fonts/segoeuib.ttf"
FONTL = "C:/Windows/Fonts/segoeuil.ttf"
FONTSB = "C:/Windows/Fonts/segoeuib.ttf"

def font(path, size):
    return ImageFont.truetype(path, size)

def rounded_rect(draw, box, r, **kw):
    draw.rounded_rectangle(box, radius=r, **kw)

def draw_mark(img, cx, cy, scale, stroke="#FFFFFF", fill_front="#000000", dot="#FFFFFF"):
    """Draw the two-linked-screens mark centered at (cx,cy). scale = px per viewport unit."""
    d = ImageDraw.Draw(img)
    def R(x0,y0,x1,y1):
        # viewport coords relative to center (54,54) -> image coords
        return [cx+(x0-54)*scale, cy+(y0-54)*scale, cx+(x1-54)*scale, cy+(y1-54)*scale]
    sw = max(2, int(5*scale))
    # back screen (46,46)-(80,80) r8
    rounded_rect(d, R(46,46,80,80), int(8*scale), outline=stroke, width=sw)
    # front screen (28,28)-(62,62) r8, filled to occlude back
    rounded_rect(d, R(28,28,62,62), int(8*scale), outline=stroke, width=sw, fill=fill_front)
    # beam dot center (45,45) r3.5
    rr = 3.5*scale
    d.ellipse([cx+(45-54)*scale-rr, cy+(45-54)*scale-rr, cx+(45-54)*scale+rr, cy+(45-54)*scale+rr], fill=dot)

# ---------- LOGO (app-icon style, supersampled for crisp anti-aliased edges) ----------
S = 1024
SS = 4
B = S*SS
logo = Image.new("RGBA", (B,B), (0,0,0,0))
d = ImageDraw.Draw(logo)
rounded_rect(d, [0,0,B-1,B-1], 118*SS, fill="#000000")
# subtle top sheen
sheen = Image.new("RGBA",(B,B),(0,0,0,0))
sd = ImageDraw.Draw(sheen)
sd.rounded_rectangle([0,0,B-1,B-1],118*SS,fill="#FFFFFF")
mask = Image.new("L",(B,B),0)
md = ImageDraw.Draw(mask)
md.rounded_rectangle([0,0,B-1,B-1],118*SS,fill=255)
grad = Image.new("L",(B,B),0)
gd = ImageDraw.Draw(grad)
for y in range(B):
    v = int(20*max(0,(1-y/(B*0.6))))
    gd.line([(0,y),(B,y)],fill=v)
sheen.putalpha(Image.composite(grad, Image.new("L",(B,B),0), mask))
logo = Image.alpha_composite(logo, sheen)
draw_mark(logo, B/2, B/2, 5.6*SS)
logo = logo.resize((S,S), Image.LANCZOS)
logo.save(os.path.join(OUT,"logo.png"))
print("logo.png", logo.size)

# ---------- BANNER (GitHub social preview 1280x640) ----------
W,H = 1280,640
ban = Image.new("RGB",(W,H),"#050505")
d = ImageDraw.Draw(ban)
# vertical gradient background
for y in range(H):
    t = y/H
    c = int(8 + 14*(1-t))
    d.line([(0,y),(W,y)], fill=(c,c,c+2))
# soft glass orbs (monochrome)
def orb(cx,cy,r,alpha):
    o = Image.new("RGBA",(W,H),(0,0,0,0))
    od = ImageDraw.Draw(o)
    od.ellipse([cx-r,cy-r,cx+r,cy+r], fill=(255,255,255,alpha))
    o = o.filter(ImageFilter.GaussianBlur(60))
    return o
ban = ban.convert("RGBA")
ban = Image.alpha_composite(ban, orb(1080,120,260,16))
ban = Image.alpha_composite(ban, orb(180,560,300,12))
ban = Image.alpha_composite(ban, orb(640,320,420,8))
d = ImageDraw.Draw(ban)
# logo mark on left
draw_mark(ban, 200, 320, 4.6, stroke="#FFFFFF", fill_front="#0A0A0A")
# wordmark
f_title = font(FONTB, 96)
f_tag = font(FONTL, 38)
f_chip = font(FONTSB, 26)
d.text((360, 232), "ScreenLink", font=f_title, fill="#FFFFFF")
d.text((364, 348), "Your screen, on any screen.", font=f_tag, fill="#B9B9BE")
# feature chips
chips = ["Liquid Glass", "End-to-end encrypted", "Wi-Fi · Direct · Hotspot"]
x = 364
for c in chips:
    tw = d.textlength(c, font=f_chip)
    pad = 22
    rounded_rect(d, [x, 430, x+tw+pad*2, 478], 24, outline="#3A3A3E", width=2, fill="#141416")
    d.text((x+pad, 440), c, font=f_chip, fill="#E6E6EA")
    x += tw+pad*2+16
ban.convert("RGB").save(os.path.join(OUT,"banner.png"))
print("banner.png", ban.size)