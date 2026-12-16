from PIL import Image, ImageDraw
import sys
out = sys.argv[1]
for size, name in ((16, "ddic.png"), (32, "ddic@2x.png")):
    s = size / 16.0
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    # three stacked "bricks" (dictionary objects) with a plus
    cols = [(31, 78, 120, 255), (46, 117, 182, 255), (91, 155, 213, 255)]
    for i, c in enumerate(cols):
        y = (2 + i * 4.5) * s
        d.rounded_rectangle([1 * s, y, 11 * s, y + 3.5 * s], radius=1 * s, fill=c)
    d.rectangle([12 * s, 6 * s, 13.5 * s, 14 * s], fill=(56, 142, 60, 255))
    d.rectangle([9 * s, 9.25 * s, 16 * s - 1, 10.75 * s], fill=(56, 142, 60, 255))
    im.save(f"{out}/{name}")
