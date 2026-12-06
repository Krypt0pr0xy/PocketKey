#!/usr/bin/env python3
"""Setzt die gerenderten Handy-Bildschirme (desktop/build/docs-shots) zu docs/screens.png und docs/themes.png zusammen (Stil wie PocketActions)."""
from PIL import Image, ImageDraw
import sys
src = "desktop/build/docs-shots/"

def phone(name, w):
    im = Image.open(src + name + ".png").convert("RGBA")
    h = round(im.height * w / im.width)
    im = im.resize((w, h), Image.LANCZOS)
    r = round(w * 0.08)
    m = Image.new("L", im.size, 0); d = ImageDraw.Draw(m)
    d.rounded_rectangle([0, 0, w - 1, h - 1 + r], radius=r, fill=255)   # nur oben rund
    im.putalpha(m)
    return im

def grid(names, cols, w, gap):
    ims = [phone(n, w) for n in names]
    rows = (len(ims) + cols - 1) // cols
    h = ims[0].height
    out = Image.new("RGBA", (cols * w + (cols + 1) * gap, rows * h + (rows + 1) * gap), (0, 0, 0, 0))
    for i, im in enumerate(ims):
        out.paste(im, (gap + (i % cols) * (w + gap), gap + (i // cols) * (h + gap)), im)
    return out

grid(["1-list", "2-detail", "3-generator", "4-sync", "5-settings"], 5, 300, 24).save("docs/screens.png", optimize=True)
grid([f"theme-{s}-light" for s in range(4)] + [f"theme-{s}-dark" for s in range(4)], 4, 260, 24).save("docs/themes.png", optimize=True)
print("ok")
