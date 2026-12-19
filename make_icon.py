"""Creates the Android app icon. If you upload your own logo.png to the repo root, it is used instead."""
import os
from math import cos, sin, radians
from PIL import Image, ImageDraw, ImageOps

RES = os.environ.get("RES", "android/app/src/main/res")
C1, C2 = "#6366f1", "#8b5cf6"
LOGO = "logo.png" if os.path.exists("logo.png") else None
BG = C1

def glyph(size, scale=1.0):
    S = size * 2
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    u = S * scale
    cx, oy = S / 2, S / 2 + 0.12 * u
    w = 0.05 * u
    for r in (0.14, 0.25, 0.36):
        R = r * u
        Rb = R + w / 2
        d.arc([cx - Rb, oy - Rb, cx + Rb, oy + Rb], 225, 315, fill="white", width=int(w))
        for a in (225, 315):
            px, py = cx + R * cos(radians(a)), oy + R * sin(radians(a))
            d.ellipse([px - w / 2, py - w / 2, px + w / 2, py + w / 2], fill="white")
    d.polygon([(cx - .11 * u, oy + .03 * u), (cx, oy - .07 * u), (cx + .11 * u, oy + .03 * u)], fill="white")
    d.rectangle([cx - .075 * u, oy + .03 * u, cx + .075 * u, oy + .14 * u], fill="white")
    d.rectangle([cx - .02 * u, oy + .09 * u, cx + .02 * u, oy + .14 * u], fill=(0, 0, 0, 0))
    return img.resize((size, size), Image.LANCZOS)

def fit_logo(size, frac):
    lg = Image.open(LOGO).convert("RGBA")
    box = int(size * frac)
    lg.thumbnail((box, box), Image.LANCZOS)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(lg, ((size - lg.width) // 2, (size - lg.height) // 2), lg)
    return out

if LOGO:
    c = Image.open(LOGO).convert("RGBA").getpixel((0, 0))
    BG = "#%02x%02x%02x" % c[:3] if c[3] > 128 else "#0b1020"

def background(size):
    if LOGO:
        return Image.new("RGBA", (size, size), BG)
    g = Image.linear_gradient("L").resize((size, size))
    return ImageOps.colorize(g, C1, C2).convert("RGBA")

def foreground(size):
    return fit_logo(size, 0.60) if LOGO else glyph(size, 1.0)

def legacy(size, round_=False):
    bg = background(size)
    fg = fit_logo(size, 0.80) if LOGO else glyph(size, 1.45)
    bg.alpha_composite(fg)
    mask = Image.new("L", (size * 4, size * 4), 0)
    m = ImageDraw.Draw(mask)
    if round_:
        m.ellipse([0, 0, size * 4 - 1, size * 4 - 1], fill=255)
    else:
        m.rounded_rectangle([0, 0, size * 4 - 1, size * 4 - 1], radius=int(size * 4 * .22), fill=255)
    bg.putalpha(mask.resize((size, size), Image.LANCZOS))
    return bg

for dens, fgs, lgs in (("mdpi", 108, 48), ("hdpi", 162, 72), ("xhdpi", 216, 96), ("xxhdpi", 324, 144), ("xxxhdpi", 432, 192)):
    d = os.path.join(RES, "mipmap-" + dens)
    os.makedirs(d, exist_ok=True)
    foreground(fgs).save(os.path.join(d, "ic_launcher_foreground.png"))
    legacy(lgs).save(os.path.join(d, "ic_launcher.png"))
    legacy(lgs, True).save(os.path.join(d, "ic_launcher_round.png"))

os.makedirs(os.path.join(RES, "values"), exist_ok=True)
open(os.path.join(RES, "values", "ic_launcher_background.xml"), "w").write(
    '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">%s</color>\n</resources>\n' % BG)

adaptive = ('<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@color/ic_launcher_background"/>\n'
            '    <foreground android:drawable="@mipmap/ic_launcher_foreground"/>\n</adaptive-icon>\n')
v26 = os.path.join(RES, "mipmap-anydpi-v26")
os.makedirs(v26, exist_ok=True)
for n in ("ic_launcher.xml", "ic_launcher_round.xml"):
    open(os.path.join(v26, n), "w").write(adaptive)
print("Icons written" + (" from logo.png" if LOGO else ""))
