#!/usr/bin/env python3
"""Ikon MIXJOS v4 - logo teks: "MIX" putih di atas "JOS" hijau, latar gelap (warna app).
Font: tools/fonts/Poppins-Bold.ttf (SIL OFL, boleh dibundel).
Jalankan: python3 tools/make_icon.py  (butuh Pillow + numpy)"""
import os
import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "app", "src", "main", "res")
FONT = os.path.join(HERE, "fonts", "Poppins-Bold.ttf")
SS, N = 3, 432
BG_TOP, BG_BOT = (0x22, 0x22, 0x26), (0x08, 0x08, 0x0A)
GREEN = (0x3D, 0xDC, 0x84)
TEXT_W = 0.49          # lebar teks terhadap kanvas adaptive (aman dari potongan launcher)
W = N * SS

def fit_font(text, target):
    s = 100
    f = ImageFont.truetype(FONT, s)
    return ImageFont.truetype(FONT, max(8, int(s * target / f.getlength(text))))

def text_masks():
    """Dua mask (MIX, JOS) berukuran kanvas, blok teks di tengah optik."""
    f = fit_font("MIX", W * TEXT_W)
    bb = f.getbbox("X"); cap = bb[3] - bb[1]
    gap = cap * 0.30; total = 2 * cap + gap; y0 = (W - total) / 2
    out = []
    for i, t in enumerate(("MIX", "JOS")):
        m = Image.new("L", (W, W), 0)
        ImageDraw.Draw(m).text((W / 2, y0 + i * (cap + gap) + cap), t, font=f, fill=255, anchor="ms")
        out.append(m)
    return out

def background():
    t = (np.arange(W, dtype=np.float32) / (W - 1))[:, None]
    rgb = np.array(BG_TOP, np.float32) * (1 - t) + np.array(BG_BOT, np.float32) * t
    return Image.fromarray(np.repeat(rgb[:, None, :], W, 1).astype(np.uint8), "RGB").convert("RGBA")

def layer(mask, color):
    o = Image.new("RGBA", (W, W), (0, 0, 0, 0)); o.paste(Image.new("RGBA", (W, W), color + (255,)), (0, 0), mask); return o

def foreground(mix, jos):
    o = layer(mix, (255, 255, 255)); o.alpha_composite(layer(jos, GREEN)); return o

def mono(mix, jos):
    m = Image.new("L", (W, W), 0); m.paste(255, (0, 0), mix); m.paste(255, (0, 0), jos)
    return layer(m, (255, 255, 255))

def down(i, s): return i.resize((s, s), Image.LANCZOS)

def shape(size, kind):
    s = size * 4; m = Image.new("L", (s, s), 0); d = ImageDraw.Draw(m)
    if kind == "circle": d.ellipse([0, 0, s - 1, s - 1], fill=255)
    else: d.rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.28), fill=255)
    return m.resize((size, size), Image.LANCZOS)

def composed(bg, fg, size, kind, zoom=1.0):
    full = bg.copy(); full.alpha_composite(fg); big = down(full, size * 4)
    if zoom != 1.0:
        c = int(big.size[0] / zoom); o = (big.size[0] - c) // 2
        big = big.crop((o, o, o + c, o + c)).resize((size * 4, size * 4), Image.LANCZOS)
    big = big.resize((size, size), Image.LANCZOS); big.putalpha(shape(size, kind)); return big

def main():
    mix, jos = text_masks(); bg, fg, mo = background(), foreground(mix, jos), mono(mix, jos)
    legacy = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    layer_px = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
    LZ = 1.45   # ikon pra-Android 8: teks diperbesar karena tanpa zona aman launcher
    for k in legacy:
        d = os.path.join(RES, f"mipmap-{k}"); os.makedirs(d, exist_ok=True)
        composed(bg, fg, legacy[k], "squircle", LZ).save(os.path.join(d, "ic_launcher.png"))
        composed(bg, fg, legacy[k], "circle", LZ).save(os.path.join(d, "ic_launcher_round.png"))
        down(fg, layer_px[k]).save(os.path.join(d, "ic_launcher_foreground.png"))
        down(bg.convert("RGB"), layer_px[k]).save(os.path.join(d, "ic_launcher_background.png"))
        down(mo, layer_px[k]).save(os.path.join(d, "ic_launcher_monochrome.png"))
    # ikon penuh 512 (Play Store): teks diperbesar seperti ikon lama
    full = bg.copy(); full.alpha_composite(fg)
    c = int(W / LZ); o = (W - c) // 2
    full.crop((o, o, o + c, o + c)).resize((512, 512), Image.LANCZOS).convert("RGB").save(os.path.join(HERE, "icon_512.png"))
    # preview
    sheet = Image.new("RGBA", (1300, 600), (236, 238, 242, 255))
    sheet.alpha_composite(composed(bg, fg, 380, "circle"), (30, 30))
    sheet.alpha_composite(composed(bg, fg, 380, "squircle"), (440, 30))
    for i, (s, kd) in enumerate(((120, "circle"), (96, "squircle"), (64, "circle"), (48, "squircle"))):
        sheet.alpha_composite(composed(bg, fg, s, kd), (880 + (i % 2) * 190, 40 + (i // 2) * 170))
    sheet.alpha_composite(Image.new("RGBA", (1300, 130), (16, 20, 24, 255)), (0, 470))
    for i, kd in enumerate(("circle", "squircle", "circle", "squircle")):
        sheet.alpha_composite(composed(bg, fg, 72, kd), (60 + i * 110, 500))
    for i, (bgc, fgc) in enumerate((((186, 224, 255), (20, 48, 84)), ((255, 214, 220), (96, 20, 36)), ((216, 240, 200), (30, 70, 20)))):
        disc = Image.new("RGBA", (96, 96), (0, 0, 0, 0)); ImageDraw.Draw(disc).ellipse([0, 0, 95, 95], fill=bgc + (255,))
        g = Image.new("RGBA", (96, 96), fgc + (255,)); g.putalpha(down(mo, 96).split()[3]); disc.alpha_composite(g)
        sheet.alpha_composite(disc, (520 + i * 120, 500))
    sheet.save(os.path.join(HERE, "icon_preview.png"))
main()
