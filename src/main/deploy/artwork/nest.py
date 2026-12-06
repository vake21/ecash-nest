#!/usr/bin/env python3
"""Swamp Wallet logo: a bird's nest woven from twigs, holding eCash coins, in eCash gold.

Usage (needs Pillow):
    python3 nest.py [out.png]      draw the logo (default swamp-wallet-1024.png)
    python3 nest.py --install      also write every app icon made from it: the window, Welcome and wallet
                                   icons, the macOS .icns (needs iconutil, so run it on a Mac), the
                                   Windows .ico, the Linux icon and the single-colour menu-bar icons

Drawn at 2048 px and reduced, so edges stay smooth. The random seed is fixed, so the
twigs come out the same each time.
"""
import math
import random
import sys
from PIL import Image, ImageDraw, ImageFilter

S = 2048                      # drawing size; the output is 1024
GOLD = (232, 168, 74)         # eCash gold
GOLD_DARK = (176, 118, 40)
GOLD_DEEP = (122, 78, 24)
GOLD_LIGHT = (247, 206, 132)
TILE = (16, 31, 24)           # the app's dark green
TILE_EDGE = (28, 52, 40)


def mix(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def twig(d, cx, cy, rx, ry, a0, a1, width, colour):
    """One twig: part of an ellipse, drawn as short segments with rounded joints."""
    steps = max(4, int(abs(a1 - a0) / 3))
    pts = [(cx + rx * math.cos(math.radians(a0 + (a1 - a0) * i / steps)),
            cy + ry * math.sin(math.radians(a0 + (a1 - a0) * i / steps))) for i in range(steps + 1)]
    d.line(pts, fill=colour, width=width, joint="curve")
    for x, y in (pts[0], pts[-1]):
        d.ellipse((x - width / 2, y - width / 2, x + width / 2, y + width / 2), fill=colour)


def coin(d, cx, cy, r):
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=GOLD_DEEP)                      # edge
    r1 = r * 0.93
    d.ellipse((cx - r1, cy - r1, cx + r1, cy + r1), fill=GOLD)
    # ticks around the rim
    for i in range(36):
        a = math.radians(i * 10)
        x0, y0 = cx + r * 0.80 * math.cos(a), cy + r * 0.80 * math.sin(a)
        x1, y1 = cx + r * 0.90 * math.cos(a), cy + r * 0.90 * math.sin(a)
        d.line((x0, y0, x1, y1), fill=GOLD_DARK, width=max(2, int(r * 0.035)))
    r2 = r * 0.70
    d.ellipse((cx - r2, cy - r2, cx + r2, cy + r2), outline=GOLD_DARK, width=max(3, int(r * 0.05)))
    # a soft highlight on the upper left
    r3 = r * 0.55
    d.arc((cx - r3, cy - r3, cx + r3, cy + r3), 200, 260, fill=GOLD_LIGHT, width=max(3, int(r * 0.06)))


def flat_coin(img, cx, cy, r, tilt, ratio=0.42):
    """A coin lying flat, seen from above at an angle: an oval face over a darker edge, turned by tilt degrees."""
    size = int(r * 2.6)
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    c = size / 2
    ry = r * ratio
    edge = r * 0.16
    d.ellipse((c - r, c - ry + edge, c + r, c + ry + edge), fill=GOLD_DEEP)            # underside of the edge
    d.rectangle((c - r, c, c + r, c + edge), fill=GOLD_DEEP)
    d.ellipse((c - r, c - ry, c + r, c + ry), fill=GOLD_DARK)                          # rim of the face
    d.ellipse((c - r * 0.93, c - ry * 0.93, c + r * 0.93, c + ry * 0.93), fill=GOLD)
    for k in range(36):                                                                 # ticks around the rim
        a = math.radians(k * 10)
        d.line((c + r * 0.80 * math.cos(a), c + ry * 0.80 * math.sin(a), c + r * 0.90 * math.cos(a), c + ry * 0.90 * math.sin(a)),
               fill=GOLD_DARK, width=max(2, int(r * 0.03)))
    d.ellipse((c - r * 0.68, c - ry * 0.68, c + r * 0.68, c + ry * 0.68), outline=GOLD_DARK, width=max(3, int(r * 0.045)))
    d.arc((c - r * 0.52, c - ry * 0.52, c + r * 0.52, c + ry * 0.52), 195, 255, fill=GOLD_LIGHT, width=max(3, int(r * 0.05)))
    layer = layer.rotate(tilt, resample=Image.BICUBIC)
    img.alpha_composite(layer, (int(cx - c), int(cy - c)))


def draw():
    rnd = random.Random(7)
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((0, 0, S - 1, S - 1), radius=int(S * 0.215), fill=TILE)
    d.rounded_rectangle((24, 24, S - 25, S - 25), radius=int(S * 0.205), outline=TILE_EDGE, width=10)

    cx, cy = S / 2, S * 0.49          # centre of the nest's rim
    rx, ry = S * 0.40, S * 0.15
    depth = S * 0.17                  # how far the bowl hangs below the rim

    def strand(t, a0, span, front):
        """A twig at height t (0 = rim, 1 = bottom of the bowl); the bowl narrows as it goes down."""
        k = 1 - 0.42 * max(t, 0) ** 1.6
        colour = mix(GOLD_DEEP, GOLD_LIGHT, rnd.random() ** (0.6 if front else 1.4))
        twig(d, cx + rnd.uniform(-20, 20), cy + t * depth, rx * k * rnd.uniform(0.97, 1.04), ry * k * rnd.uniform(0.9, 1.1),
             a0, a0 + span, int(rnd.uniform(16, 28)), colour)

    # back of the nest: the far side of the rim, behind the coins
    for _ in range(80):
        span = rnd.uniform(40, 100)
        strand(rnd.uniform(-0.22, 0.06), rnd.uniform(175, 365 - span), span, False)

    # the inside of the nest, a hollow lined with darker twigs, for the coins to rest on
    hollow = mix(GOLD_DEEP, (40, 26, 10), 0.55)
    d.ellipse((cx - rx * 0.95, cy - ry * 0.9, cx + rx * 0.95, cy + ry * 0.95), fill=hollow)
    for _ in range(60):
        k = rnd.uniform(0.35, 0.92)
        a0 = rnd.uniform(0, 360)
        twig(d, cx + rnd.uniform(-20, 20), cy + rnd.uniform(-10, 25), rx * k, ry * k, a0, a0 + rnd.uniform(40, 110),
             int(rnd.uniform(10, 18)), mix(hollow, GOLD_DARK, rnd.uniform(0.2, 0.75)))

    # coins lying in the nest, in a loose pile: drawn back to front
    r = S * 0.12
    for dx, dy, tilt in ((-0.17, -0.02, 8), (0.16, -0.025, -6), (0.0, -0.04, 3),
                         (-0.09, 0.02, -10), (0.10, 0.025, 7), (-0.02, -0.02, -4), (0.03, -0.06, 9)):
        flat_coin(img, cx + dx * S, cy + dy * S, r, tilt)
    d = ImageDraw.Draw(img)

    # front of the nest: the bowl
    for _ in range(95):
        span = rnd.uniform(50, 120)
        strand(rnd.uniform(0.05, 1.0), rnd.uniform(-10, 190 - span), span, True)

    # sticks criss-crossing the bowl, kept inside its outline
    sticks = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sticks)
    for _ in range(90):
        t = rnd.uniform(0.0, 1.0)
        k = 1 - 0.42 * t ** 1.6
        x = cx + rnd.uniform(-0.95, 0.95) * rx * k
        y = cy + t * depth + rnd.uniform(0.2, 1.0) * ry * k
        angle = math.radians(rnd.choice([-1, 1]) * rnd.uniform(12, 38))
        length = rnd.uniform(90, 220)
        dx, dy = math.cos(angle) * length / 2, math.sin(angle) * length / 2
        sd.line((x - dx, y - dy, x + dx, y + dy), fill=mix(GOLD_DEEP, GOLD_LIGHT, rnd.random() ** 0.7) + (255,),
                width=int(rnd.uniform(12, 20)))
    bowl = Image.new("L", (S, S), 0)
    bd = ImageDraw.Draw(bowl)
    for i in range(41):
        t = i / 40
        k = 1 - 0.42 * t ** 1.6
        bd.ellipse((cx - rx * k, cy + t * depth - ry * k, cx + rx * k, cy + t * depth + ry * k), fill=255)
    bd.rectangle((0, 0, S, cy), fill=0)
    sticks.putalpha(Image.composite(sticks.getchannel("A"), bowl, bowl))
    img.alpha_composite(sticks)

    # the near rim, thick and rough, over the coins' lower edges
    for _ in range(60):
        span = rnd.uniform(40, 120)
        strand(rnd.uniform(-0.12, 0.14), rnd.uniform(-20, 200 - span), span, True)

    # a few loose twigs poking out at the sides
    for side in (-1, 1):
        for _ in range(4):
            x0 = cx + side * rx * rnd.uniform(0.85, 0.98)
            y0 = cy + rnd.uniform(-0.2, 0.6) * ry
            x1 = x0 + side * rnd.uniform(70, 150)
            y1 = y0 + rnd.uniform(-90, 30)
            d.line((x0, y0, x1, y1), fill=mix(GOLD_DARK, GOLD, rnd.random()), width=int(rnd.uniform(10, 16)))

    # keep everything inside the tile
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, S - 1, S - 1), radius=int(S * 0.215), fill=255)
    img.putalpha(Image.composite(img.getchannel("A"), mask, mask))
    return img.resize((1024, 1024), Image.LANCZOS)


def silhouette(colour, size):
    """The menu-bar icon: the nest and coins as one flat colour, simple enough for 16 px."""
    n = 512
    img = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(img)
    cx, cy, rx, ry, depth = n / 2, n * 0.50, n * 0.47, n * 0.15, n * 0.24
    for i in range(41):                                   # the bowl
        t = i / 40
        k = 1 - 0.42 * t ** 1.6
        d.ellipse((cx - rx * k, cy + t * depth - ry * k, cx + rx * k, cy + t * depth + ry * k), fill=255)
    gap = n * 0.035                                       # a line between the rim and the bowl
    d.arc((cx - rx * 0.93, cy + n * 0.03 - ry * 0.93, cx + rx * 0.93, cy + n * 0.03 + ry * 0.93), 15, 165, fill=0, width=int(gap))
    d.ellipse((cx - rx * 0.80, cy - ry * 0.75, cx + rx * 0.80, cy + ry * 0.55), fill=0)   # the hollow
    cr, cry = n * 0.17, n * 0.07                          # coins in the hollow, each with a gap round it
    for x, y in ((-0.17, 0.0), (0.17, 0.0), (0.0, -0.06)):
        x, y = cx + x * n, cy + y * n
        d.ellipse((x - cr - gap, y - cry - gap, x + cr + gap, y + cry + gap), fill=0)
        d.ellipse((x - cr, y - cry, x + cr, y + cry), fill=255)
    out = Image.new("RGBA", (n, n), colour + (0,))
    out.putalpha(img)
    return out.resize((size, size), Image.LANCZOS)


def padded(logo, size, margin):
    """The logo at size px with a transparent margin, as the old icons had."""
    inner = size - 2 * margin
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.alpha_composite(logo.resize((inner, inner), Image.LANCZOS), (margin, margin))
    return out


def install():
    import os
    import shutil
    import subprocess
    import tempfile

    here = os.path.dirname(os.path.abspath(__file__))
    deploy = os.path.dirname(here)
    images = os.path.join(deploy, "..", "resources", "image")
    logo = draw()
    logo.save(os.path.join(here, "swamp-wallet-1024.png"))
    logo.resize((512, 512), Image.LANCZOS).save(os.path.join(here, "swamp-wallet.png"))          # the Dock icon when run from source

    padded(logo, 256, 7).save(os.path.join(images, "sparrow-icon.png"))                          # window icon
    padded(logo, 512, 14).save(os.path.join(images, "sparrow-icon@2x.png"))                      # Welcome screen
    for name, size in (("sparrow.png", 50), ("sparrow@2x.png", 100), ("sparrow@3x.png", 200)):   # default wallet icon
        logo.resize((size, size), Image.LANCZOS).save(os.path.join(images, name))
    for tone, colour in (("white", (255, 255, 255)), ("black", (0, 0, 0))):                     # menu bar
        for suffix, size in (("", 16), ("@2x", 32), ("@3x", 64)):
            silhouette(colour, size).save(os.path.join(images, f"sparrow-{tone}-small{suffix}.png"))

    padded(logo, 256, 7).save(os.path.join(deploy, "package", "linux", "Sparrow.png"))
    padded(logo, 256, 7).save(os.path.join(deploy, "package", "windows", "sparrow.ico"), sizes=[(16, 16), (32, 32), (48, 48), (64, 64), (256, 256)])
    iconset = os.path.join(tempfile.mkdtemp(), "sparrow.iconset")
    os.makedirs(iconset)
    for size in (16, 32, 128, 256, 512):
        for scale in (1, 2):
            px = size * scale
            name = f"icon_{size}x{size}{'@2x' if scale == 2 else ''}.png"
            padded(logo, px, round(px * 38 / 1024)).save(os.path.join(iconset, name))
    subprocess.run(["iconutil", "-c", "icns", "-o", os.path.join(deploy, "package", "macos", "sparrow.icns"), iconset], check=True)
    shutil.rmtree(os.path.dirname(iconset))


if __name__ == "__main__":
    if sys.argv[1:] == ["--install"]:
        install()
    else:
        draw().save(sys.argv[1] if len(sys.argv) > 1 else "swamp-wallet-1024.png")
