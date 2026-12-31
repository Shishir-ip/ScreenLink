"""Generate App Store-style marketing screenshots for ScreenLink.

Premium store-listing style: dark gradient card, bold headline, light subtext,
device framed with bezel + soft shadow. Rendered at 2x and downscaled for
smooth edges and text. Output: assets/screenshots/01..06.png (1242x2688).
"""
import os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHOTS = os.path.join(os.path.dirname(ROOT), "shots")
OUT = os.path.join(ROOT, "assets", "screenshots")
os.makedirs(OUT, exist_ok=True)

W, H = 1242, 2688
S = 2  # supersample
FONTS = r"C:\Windows\Fonts"
BOLD = os.path.join(FONTS, "segoeuib.ttf")
LIGHT = os.path.join(FONTS, "segoeuil.ttf")
REG = os.path.join(FONTS, "segoeui.ttf")


def font(path, size):
    return ImageFont.truetype(path, size * S)


def wrap(draw, text, fnt, max_w):
    words, lines, cur = text.split(), [], ""
    for w in words:
        t = (cur + " " + w).strip()
        if draw.textlength(t, font=fnt) <= max_w:
            cur = t
        else:
            if cur:
                lines.append(cur)
            cur = w
    if cur:
        lines.append(cur)
    return lines


def rounded_mask(size, radius):
    m = Image.new("L", size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size[0] - 1, size[1] - 1], radius, fill=255)
    return m


def gradient_bg():
    top, bot = (11, 11, 14), (24, 24, 30)
    g = Image.new("RGB", (1, H * S))
    for y in range(H * S):
        t = y / (H * S - 1)
        g.putpixel((0, y), tuple(int(top[i] + (bot[i] - top[i]) * t) for i in range(3)))
    return g.resize((W * S, H * S))


def glow(canvas, cx, cy, size, alpha):
    r = size // 2
    small = Image.new("L", (256, 256), 0)
    px = small.load()
    for y in range(256):
        for x in range(256):
            d = ((x - 128) ** 2 + (y - 128) ** 2) ** 0.5 / 128
            px[x, y] = int(max(0.0, 1.0 - d) ** 2 * alpha)
    small = small.resize((size, size))
    layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    white = Image.new("RGBA", (size, size), (255, 255, 255, 255))
    layer.paste(white, (cx - r, cy - r), small)
    return Image.alpha_composite(canvas.convert("RGBA"), layer)


def device(canvas, shot_path, screen_w, top_y, bezel=22, radius=64, cx=None):
    """Draw a framed device with gradient bezel, rim light and soft shadow."""
    shot = Image.open(shot_path).convert("RGB")
    sw = screen_w * S
    sh = int(sw * shot.height / shot.width)
    shot = shot.resize((sw, sh), Image.LANCZOS)
    bw, bh = sw + bezel * 2 * S, sh + bezel * 2 * S
    x = ((W * S - bw) // 2) if cx is None else int(cx * S - bw // 2)
    y = top_y * S
    r = radius * S

    # soft shadow
    sh_layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh_layer).rounded_rectangle(
        [x + 6 * S, y + 26 * S, x + bw + 6 * S, y + bh + 26 * S], r + 10 * S, fill=(0, 0, 0, 160))
    sh_layer = sh_layer.filter(ImageFilter.GaussianBlur(28 * S))
    canvas = Image.alpha_composite(canvas.convert("RGBA"), sh_layer)

    # gradient bezel (lighter top -> darker bottom, like real hardware)
    bez = Image.new("RGBA", (bw, bh), (0, 0, 0, 0))
    grad = Image.new("RGB", (1, bh))
    for yy in range(bh):
        t = yy / max(1, bh - 1)
        grad.putpixel((0, yy), (int(46 - 18 * t), int(46 - 18 * t), int(52 - 20 * t)))
    grad = grad.resize((bw, bh))
    bez.paste(grad, (0, 0), rounded_mask((bw, bh), r))
    canvas.alpha_composite(bez, (x, y))

    d = ImageDraw.Draw(canvas)
    # rim light
    d.rounded_rectangle([x, y, x + bw, y + bh], r, outline=(122, 122, 132, 255), width=2 * S)
    # screen
    inner_r = max(8, r - bezel * S)
    mask = rounded_mask((sw, sh), inner_r)
    canvas.paste(shot, (x + bezel * S, y + bezel * S), mask)
    d.rounded_rectangle([x + bezel * S, y + bezel * S, x + bezel * S + sw - 1, y + bezel * S + sh - 1],
                        inner_r, outline=(255, 255, 255, 30), width=1 * S)
    return canvas


def card(idx, shot, headline, sub, tablet=False):
    c = gradient_bg().convert("RGBA")
    # glow behind device area
    c = glow(c, W * S // 2, int(H * S * 0.72), 1700 * S, 22)
    d = ImageDraw.Draw(c)

    # brand wordmark
    logo = Image.open(os.path.join(ROOT, "assets", "logo.png")).convert("RGBA")
    lh = 58 * S
    logo = logo.resize((int(lh * logo.width / logo.height), lh), Image.LANCZOS)
    f_brand = font(REG, 40)
    brand = "ScreenLink"
    bw_ = d.textlength(brand, font=f_brand)
    total = logo.width + 18 * S + bw_
    bx = (W * S - total) // 2
    by = 118 * S
    c.paste(logo, (int(bx), int(by)), logo)
    d.text((bx + logo.width + 18 * S, by + (lh - 40 * S) / 2 - 4 * S), brand,
           font=f_brand, fill=(235, 235, 240, 255))

    # headline
    f_head = font(BOLD, 92)
    lines = headline.split("\n")
    hy = 300 * S
    for ln in lines:
        tw = d.textlength(ln, font=f_head)
        d.text(((W * S - tw) / 2, hy), ln, font=f_head, fill=(250, 250, 252, 255))
        hy += 112 * S

    # subtext
    f_sub = font(REG, 48)
    for ln in wrap(d, sub, f_sub, 1060 * S):
        tw = d.textlength(ln, font=f_sub)
        d.text(((W * S - tw) / 2, hy + 18 * S), ln, font=f_sub, fill=(182, 182, 192, 255))
        hy += 64 * S

    # device
    if tablet:
        # ecosystem composition: phone behind-left, tablet in front-right
        c = device(c, os.path.join(SHOTS, "m_home_light.png"), 430, 980, cx=300)
        c = device(c, os.path.join(SHOTS, shot), 1030, 1380, bezel=26, radius=48, cx=700)
    else:
        c = device(c, os.path.join(SHOTS, shot), 830, 760)

    c = c.convert("RGB").resize((W, H), Image.LANCZOS)
    p = os.path.join(OUT, f"{idx:02d}.png")
    c.save(p, optimize=True)
    print("saved", p)


CARDS = [
    ("m_home_light.png", "Your screen.\nOn any screen.",
     "Mirror any Android to any Android. No cables, no root."),
    ("m_home_dark.png", "Liquid Glass.\nDay and night.",
     "A premium iOS-style interface with real refraction, in light, dark and auto themes."),
    ("m_cast_send_dark.png", "Smooth. Sharp.\nOr game mode.",
     "Quality presets, adaptive bitrate and 60 fps low-latency streaming over Wi-Fi."),
    ("m_cast_recv_dark.png", "Pair in seconds.",
     "Nearby discovery, Wi-Fi Direct or hotspot QR. Every session secured with a PIN."),
    ("m_settings_dark.png", "Every detail,\nunder control.",
     "Remote touch, audio forwarding, rotation sync, clipboard sync and encrypted streams."),
    ("tablet_now.png", "Phones and tablets.\nOne app.",
     "Adaptive layouts and smart aspect-ratio fill make every screen look right."),
]

if __name__ == "__main__":
    for i, (shot, head, sub) in enumerate(CARDS, 1):
        card(i, shot, head, sub, tablet=(i == 6))
    print("done")