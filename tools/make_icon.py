#!/usr/bin/env python3
"""Generate launcher icons: warm notebook, house roof, check list."""
import os
from PIL import Image, ImageDraw

SIZES = {"mipmap-mdpi": 48, "mipmap-hdpi": 72, "mipmap-xhdpi": 96,
         "mipmap-xxhdpi": 144, "mipmap-xxxhdpi": 192}
ROOT = os.path.join(os.path.dirname(__file__), "..", "app", "res")


def draw(size):
    scale = 4
    s = size * scale
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.22), fill=(194, 65, 12, 255))
    # Notebook page
    d.rounded_rectangle([s * 0.22, s * 0.16, s * 0.78, s * 0.86], radius=int(s * 0.06), fill=(255, 251, 245, 255))
    # Roof
    d.line([(s * 0.30, s * 0.42), (s * 0.50, s * 0.25), (s * 0.70, s * 0.42)],
           fill=(194, 65, 12, 255), width=max(3, int(s * 0.055)))
    d.rectangle([s * 0.37, s * 0.42, s * 0.63, s * 0.62], outline=(63, 42, 29, 255), width=max(3, int(s * 0.035)))
    d.rectangle([s * 0.46, s * 0.50, s * 0.54, s * 0.62], fill=(251, 191, 36, 255))
    # Checklist lines
    for y in (0.70, 0.78):
        d.line([(s * 0.34, s * y), (s * 0.39, s * (y + 0.035)), (s * 0.45, s * (y - 0.035))],
               fill=(21, 128, 61, 255), width=max(3, int(s * 0.032)))
        d.line([(s * 0.50, s * y), (s * 0.68, s * y)], fill=(122, 106, 94, 255), width=max(3, int(s * 0.028)))
    return img.resize((size, size), Image.LANCZOS)


for folder, size in SIZES.items():
    out_dir = os.path.join(ROOT, folder)
    os.makedirs(out_dir, exist_ok=True)
    draw(size).save(os.path.join(out_dir, "ic_launcher.png"))
    print(folder, size)
os.makedirs(os.path.join(os.path.dirname(__file__), "..", "docs"), exist_ok=True)
draw(512).save(os.path.join(os.path.dirname(__file__), "..", "docs", "icon.png"))
print("docs/icon.png")
