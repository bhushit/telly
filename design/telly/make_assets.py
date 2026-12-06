"""Builds Telly's app images from one chosen render in archive/.

    python3 -P -E design/telly/make_assets.py archive/gpt-3.png

Cuts the render out of its grey studio background (solid body, no shadow), then writes:
  design/telly/telly-master.png                 the cut-out, square, transparent
  app/src/main/res/drawable-nodpi/telly.webp    384 px, for Home's corner mark, Settings and the app icon
  app/src/main/res/drawable-nodpi/banner.webp   640 x 360 Android TV banner

Run from couch/. Needs Pillow, NumPy and SciPy.
"""

import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont
from scipy import ndimage

INK = (23, 46, 54)  # couch_ink, the icon and banner background
GLOW = (40, 180, 175)


def cut_out(path):
    """Cuts Telly out of the grey studio background. The body is solid and looks exactly as rendered; only a thin
    outer edge is blended, and the floor shadow and reflections are removed."""
    im = np.asarray(Image.open(path).convert("RGB")).astype(np.float64)
    h, w, _ = im.shape
    # The studio background is a smooth grey gradient: fit it from a border band with a 2D quadratic per channel.
    band = 24
    ys, xs = np.mgrid[0:h, 0:w]
    edge = (ys < band) | (ys >= h - band) | (xs < band) | (xs >= w - band)

    def terms(x, y):
        return np.stack([np.ones_like(x), x / w, y / h, (x / w) ** 2, (y / h) ** 2, x * y / (w * h)], 1)

    fit, everywhere = terms(xs[edge], ys[edge]), terms(xs.ravel(), ys.ravel())
    bg = np.zeros_like(im)
    for c in range(3):
        coef, *_ = np.linalg.lstsq(fit, im[..., c][edge], rcond=None)
        bg[..., c] = (everywhere @ coef).reshape(h, w)
    diff = np.abs(im - bg).max(axis=2)
    sat = (im.max(axis=2) - im.min(axis=2)) / np.maximum(im.max(axis=2), 1)
    darker = (im - bg).max(axis=2) < 0
    # Floor shadow and reflection: colourless and only a little off the floor's grey. Chrome is far brighter or darker.
    floor = (sat < 0.12) & (diff < 70)
    if bg.mean() > 245:
        # Rendered on pure white with no floor (the archive's *-white and *-straight edits): nothing to remove.
        floor = np.zeros_like(floor)
    shape = (diff > 14) & ~floor
    shape = ndimage.binary_opening(shape, iterations=1)
    shape = ndimage.binary_fill_holes(ndimage.binary_closing(shape, iterations=3))
    # Keep Telly (the large pieces: body, antenna, feet), not specks.
    labels, n = ndimage.label(shape)
    sizes = ndimage.sum(shape, labels, range(1, n + 1))
    shape = np.isin(labels, [i + 1 for i, s in enumerate(sizes) if s > 150])
    # A one-pixel soft edge so the outline is anti-aliased on any background.
    alpha = ndimage.gaussian_filter(shape.astype(float), 0.8)
    alpha = np.where(ndimage.binary_erosion(shape, iterations=1), 1.0, alpha)
    out = Image.fromarray(np.dstack([im, alpha * 255]).astype(np.uint8), "RGBA")
    # Trim to the object, then make it square with a little room.
    ys, xs = np.where(np.asarray(out)[..., 3] > 20)
    obj = out.crop((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1))
    side = int(max(obj.size) * 1.08)
    square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    square.alpha_composite(obj, ((side - obj.width) // 2, (side - obj.height) // 2))
    return square


def banner(telly):
    b = Image.new("RGBA", (640, 360), INK + (255,))
    glow = Image.new("L", b.size, 0)
    ImageDraw.Draw(glow).ellipse((60, 50, 330, 320), fill=70)
    b = Image.composite(Image.new("RGBA", b.size, GLOW + (255,)), b, glow.filter(ImageFilter.GaussianBlur(50)))
    b.alpha_composite(telly.resize((250, 250), Image.LANCZOS), (70, 52))
    font = ImageFont.truetype("app/src/main/res/font/inter_display_bold.ttf", 118)
    ImageDraw.Draw(b).text((340, 178), "Telly", font=font, fill=(245, 245, 247, 255), anchor="lm")
    return b.convert("RGB")


if __name__ == "__main__":
    source = sys.argv[1] if len(sys.argv) > 1 else "archive/front-3-straight.png"
    telly = cut_out("design/telly/" + source if not source.startswith("design/") else source)
    telly.save("design/telly/telly-master.png")
    telly.resize((384, 384), Image.LANCZOS).save("app/src/main/res/drawable-nodpi/telly.webp", "WEBP",
                                                 quality=92, method=6)
    banner(telly).save("app/src/main/res/drawable-nodpi/banner.webp", "WEBP", quality=92)
    print("Telly from", source, "->", telly.size)
