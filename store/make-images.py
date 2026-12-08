#!/usr/bin/env python3
"""Makes the Google Play pictures in store/images from the emulator screenshots.

    python3 store/make-images.py <folder with the emulator screenshots>

The folder is emulator36/ of the build-output branch (the Android 16 walkthrough), e.g.
    git fetch origin build-output
    mkdir -p /tmp/shots && for f in 02_land_digital ...; do
      git show origin/build-output:emulator36/$f.png > /tmp/shots/$f.png; done

Google Play's rules for these pictures:
  icon            512 x 512 PNG, at most 1 MB; Google rounds the corners itself
  feature graphic 1024 x 500, no transparency
  screenshots     no transparency, each side 320-3840 px, long side at most twice the short
                  side. The emulator's 2400 x 1080 screen is longer than that, so each one is
                  centred at 16:9 (2400 x 1350) on the colour of the screen's own edge.
Needs Pillow.
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "images")
FONT = os.path.join(HERE, "..", "app", "src", "main", "assets", "fonts", "space_grotesk.ttf")

ACCENT = (0xF2, 0xB5, 0x44)
WHITE = (0xF2, 0xF2, 0xF2)
GREY = (0xB8, 0xB8, 0xB8)
DIM = (0x9A, 0x9A, 0x9A)

# Upload order, with what each one shows.
SCREENSHOTS = [
    "02_land_digital",                  # sideways: clock, next events, messages
    "05_land_analog_pomodoro_running",  # sideways: analog clock, second city, focus timer
    "12_port_digital",                  # upright
    "14_port_analog_pomodoro",          # upright: analog clock and focus timer
    "03_land_digital_pomodoro",         # sideways: digital clock and focus timer
    "01_setup",                         # the setup list
]


def font(size, weight):
    f = ImageFont.truetype(FONT, size)
    f.set_variation_by_axes([weight])
    return f


def draw_mark(img, cx, cy, unit):
    """Draws the launcher artwork (res/drawable/ic_launcher_fg.xml) centred on cx, cy.

    unit is the size in pixels of one unit of the drawable's 108-unit canvas, after the
    drawable's own 0.667 scale.
    """
    d = ImageDraw.Draw(img)

    def p(x, y):
        return cx + (x - 54) * unit, cy + (y - 54) * unit

    def line(x1, y1, x2, y2, width, colour):
        w = width * unit
        a, b = p(x1, y1), p(x2, y2)
        d.line([a, b], fill=colour, width=round(w))
        for x, y in (a, b):
            d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=colour)

    # Rounded frame: path from (22,34) to (86,74), corner radius 8, stroke 5 centred on the path.
    sw = 5 * unit
    x0, y0 = p(22, 34)
    x1, y1 = p(86, 74)
    d.rounded_rectangle([x0 - sw / 2, y0 - sw / 2, x1 + sw / 2, y1 + sw / 2],
                        radius=8 * unit + sw / 2, outline=ACCENT, width=round(sw))
    line(31, 54, 46, 54, 7, (255, 255, 255))
    line(57, 47, 76, 47, 4, GREY)
    line(57, 61, 76, 61, 4, GREY)


def make_icon():
    big = 2048
    img = Image.new("RGBA", (big, big), (0, 0, 0, 255))
    # The launcher shows the middle 72 of the 108 units; the artwork is scaled by 0.667.
    draw_mark(img, big / 2, big / 2, big / 72 * 0.667)
    img.resize((512, 512), Image.LANCZOS).save(os.path.join(OUT, "icon-512.png"))


def make_feature(shots):
    s = 4
    w, h = 1024 * s, 500 * s
    img = Image.new("RGB", (w, h), (0, 0, 0))
    d = ImageDraw.Draw(img)

    # Left: the mark, the name and one line on what it does.
    draw_mark(img, 120 * s, 150 * s, 2.0 * s)
    d.text((56 * s, 205 * s), "Dockby", font=font(84 * s, 700), fill=WHITE)
    tag = font(28 * s, 400)
    d.text((58 * s, 318 * s), "Your phone as a clock", font=tag, fill=GREY)
    d.text((58 * s, 354 * s), "while it charges", font=tag, fill=GREY)

    # Right: the sideways charging screen in a phone outline.
    shot = Image.open(os.path.join(shots, "02_land_digital.png")).convert("RGB")
    sw, sh = 540 * s, round(540 * s * shot.height / shot.width)
    bezel = 12 * s
    fx1 = w - 40 * s
    fx0 = fx1 - sw - 2 * bezel
    fy0 = (h - sh) // 2 - bezel
    fy1 = fy0 + sh + 2 * bezel
    d.rounded_rectangle([fx0, fy0, fx1, fy1], radius=40 * s, fill=(0x14, 0x14, 0x14),
                        outline=(0x3A, 0x3A, 0x3A), width=3 * s)
    screen = shot.resize((sw, sh), Image.LANCZOS)
    mask = Image.new("L", (sw, sh), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, sw - 1, sh - 1], radius=28 * s, fill=255)
    img.paste(screen, (fx0 + bezel, fy0 + bezel), mask)

    img.resize((1024, 500), Image.LANCZOS).save(os.path.join(OUT, "feature-graphic.png"))


def make_screenshots(shots):
    folder = os.path.join(OUT, "screenshots")
    os.makedirs(folder, exist_ok=True)
    for old in os.listdir(folder):
        os.remove(os.path.join(folder, old))
    for i, name in enumerate(SCREENSHOTS, 1):
        shot = Image.open(os.path.join(shots, name + ".png")).convert("RGB")
        long_side, short_side = max(shot.size), min(shot.size)
        short_side = max(short_side, round(long_side * 9 / 16))
        size = (long_side, short_side) if shot.width > shot.height else (short_side, long_side)
        # Fill with the screen's own edge colour so the added strips do not show.
        edge = shot.getpixel((2, shot.height // 2)) if shot.width < shot.height else shot.getpixel((shot.width // 2, 2))
        canvas = Image.new("RGB", size, edge)
        canvas.paste(shot, ((size[0] - shot.width) // 2, (size[1] - shot.height) // 2))
        canvas.save(os.path.join(folder, f"{i}-{name.split('_', 1)[1]}.png"))


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        return 1
    shots = sys.argv[1]
    os.makedirs(OUT, exist_ok=True)
    make_icon()
    make_feature(shots)
    make_screenshots(shots)
    for root, _, files in os.walk(OUT):
        for f in sorted(files):
            path = os.path.join(root, f)
            im = Image.open(path)
            print(f"{os.path.relpath(path, HERE)}: {im.size[0]}x{im.size[1]} {im.mode}, "
                  f"{os.path.getsize(path) // 1024} KB")
    return 0


if __name__ == "__main__":
    sys.exit(main())
