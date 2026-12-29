"""sheet.py <test> <out.jpg> <columns> [prefix...]: a test's pictures side by side."""
import glob
import os
import sys

from PIL import Image, ImageDraw

test, out, columns, *prefixes = sys.argv[1:]
folder = f"{os.environ.get('KEPT', '/tmp/tryouts')}/{test}"
files = [f for f in sorted(glob.glob(f"{folder}/*.jpg")) if not prefixes or os.path.basename(f).startswith(tuple(prefixes))]
pictures = [(os.path.basename(f), Image.open(f).convert("RGB")) for f in files]
rows = [pictures[i:i + int(columns)] for i in range(0, len(pictures), int(columns))]
width = max(sum(p.width + 8 for _, p in row) for row in rows)
height = sum(max(p.height for _, p in row) + 16 for row in rows)
sheet, y = Image.new("RGB", (width, height), "white"), 0
draw = ImageDraw.Draw(sheet)
for row in rows:
    x = 0
    for name, picture in row:
        sheet.paste(picture, (x, y + 14))
        draw.text((x, y + 1), name, fill="red")
        x += picture.width + 8
    y += max(p.height for _, p in row) + 16
sheet.save(out, quality=85)
