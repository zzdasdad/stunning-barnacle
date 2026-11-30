"""Procedural textures for the roulette table: top-view prints, material tiles, chips."""
import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from spec import *

SS = 4  # supersampling of the top-view paintings

GOLD = np.array([214, 174, 84], np.float32)
GOLD_DARK = np.array([146, 108, 42], np.float32)
CREAM = (246, 238, 218, 255)
FELT = np.array([16, 98, 56], np.float32)
WOOD = np.array([70, 41, 24], np.float32)
WOOD_LIGHT = np.array([118, 74, 42], np.float32)
LEATHER = np.array([118, 22, 36], np.float32)
POCKET = {'red': np.array([180, 26, 36], np.float32),
          'black': np.array([27, 27, 32], np.float32),
          'green': np.array([24, 134, 64], np.float32)}

# Labels printed on the outside-bet ring of the felt.
LABELS = {'low': '1–18', 'even': 'ЧЁТ', 'red': 'КРАСНОЕ', 'black': 'ЧЁРНОЕ', 'odd': 'НЕЧЁТ',
          'high': '19–36', 'dozen1': '1–12', 'dozen2': '13–24', 'dozen3': '25–36'}

FONT_CANDIDATES = [
    os.environ.get('ROULETTE_FONT', ''),
    '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',
    '/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf',
    '/Library/Fonts/DejaVuSans-Bold.ttf',
    'C:/Windows/Fonts/arialbd.ttf',
]


def font(cap_px):
    """Bold font whose capital letters are cap_px tall."""
    for path in FONT_CANDIDATES:
        if path and os.path.exists(path):
            return ImageFont.truetype(path, max(4, int(round(cap_px / 0.729))))
    raise SystemExit('No bold TrueType font found, set ROULETTE_FONT=/path/to/font.ttf')


class TopView:
    """A square painting of the table seen from above, north (-z) at the top."""

    def __init__(self, units, ppu, seed):
        # Every texture ends up in the client's atlas, whose mipmaps need sizes divisible by 16:
        # the canvas grows to the next such size and the model plane grows with it (see `units`).
        self.ppu = ppu
        self.size = int(math.ceil(units * ppu / 16.0 - 1e-9)) * 16
        self.units = self.size / ppu
        self.n = self.size * SS
        self.s = self.n / self.units                 # work pixels per model unit
        axis = (np.arange(self.n) + 0.5) / self.s - self.units / 2
        self.x, self.z = np.meshgrid(axis, axis)
        self.r = np.hypot(self.x, self.z)
        self.cw = np.degrees(np.arctan2(self.x, -self.z)) % 360
        self.rgb = np.zeros((self.n, self.n, 3), np.float32)
        self.alpha = np.zeros((self.n, self.n), bool)
        self.text = Image.new('RGBA', (self.n, self.n), (0, 0, 0, 0))
        self.rng = np.random.default_rng(seed)

    def ring(self, r0, r1):
        return (self.r >= r0) & (self.r < r1)

    def fill(self, mask, colour):
        colour = np.asarray(colour, np.float32)
        self.rgb[mask] = colour[mask] if colour.ndim == 3 else colour
        self.alpha |= mask

    def noise(self, cell_units):
        """Smooth value noise in -1..1 with features about cell_units wide."""
        cells = max(2, int(self.units / cell_units))
        small = self.rng.uniform(0, 255, (cells, cells)).astype(np.uint8)
        big = Image.fromarray(small).resize((self.n, self.n), Image.BICUBIC)
        return np.asarray(big, np.float32) / 127.5 - 1

    def sector(self, step, offset=0.0):
        """Index of the sector a pixel is in and its position (-0.5..0.5) across it."""
        a = (self.cw + step / 2 - offset) % 360
        return np.floor(a / step).astype(int), (a % step) / step - 0.5

    def stamp(self, text, cap_units, radius, cw_deg, fill=CREAM, squeeze=1.0):
        """Text centred on a point, its top pointing at the rim."""
        f = font(cap_units * self.s)
        cap = f.getbbox('H')[3] - f.getbbox('H')[1]
        box = int(f.getlength(text) + cap * 3)
        tmp = Image.new('RGBA', (box, box), (0, 0, 0, 0))
        ImageDraw.Draw(tmp).text((box / 2, box / 2 + cap / 2), text, font=f, fill=fill, anchor='ms')
        if squeeze != 1.0:
            narrow = tmp.resize((max(1, int(box * squeeze)), box), Image.LANCZOS)
            tmp = Image.new('RGBA', (box, box), (0, 0, 0, 0))
            tmp.alpha_composite(narrow, ((box - narrow.width) // 2, 0))
        tmp = tmp.rotate(-cw_deg, resample=Image.BICUBIC)
        x, z = cw_point(radius, cw_deg)
        left = int(round(self.n / 2 + x * self.s - box / 2))
        top = int(round(self.n / 2 + z * self.s - box / 2))
        layer = Image.new('RGBA', (self.n, self.n), (0, 0, 0, 0))
        layer.paste(tmp, (left, top))
        self.text = Image.alpha_composite(self.text, layer)

    def arc_text(self, text, cap_units, radius, cw_deg, fill=CREAM, squeeze=1.0, gap=0.08):
        """Text bent along a circle, centred on cw_deg."""
        f = font(cap_units * self.s)
        widths = [f.getlength(ch) * squeeze / self.s + gap for ch in text]
        angle = cw_deg - math.degrees(sum(widths) / 2 / radius)
        for ch, width in zip(text, widths):
            self.stamp(ch, cap_units, radius, angle + math.degrees(width / 2 / radius), fill, squeeze)
            angle += math.degrees(width / radius)

    def image(self):
        """Downsampled RGBA image with a hard (cutout) alpha edge."""
        rgb = Image.fromarray(np.clip(self.rgb, 0, 255).astype(np.uint8)).convert('RGBA')
        rgb = np.asarray(Image.alpha_composite(rgb, self.text), np.float32)[..., :3]
        a = self.alpha.astype(np.float32)
        box = (self.size, SS, self.size, SS)
        weight = a.reshape(box).mean(axis=(1, 3))
        colour = (rgb * a[..., None]).reshape(box + (3,)).mean(axis=(1, 3))
        colour /= np.maximum(weight, 1e-6)[..., None]
        out = np.dstack([colour, np.where(weight >= 0.5, 255, 0)])
        image = Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), 'RGBA')
        image.info['units'] = self.units             # side of the square this print covers on the model
        return image


def metal(view, base, phase=35.0):
    """Brushed-metal look: brightness changes with the angle around the axis."""
    sheen = 0.80 + 0.30 * np.cos(np.radians(2 * (view.cw - phase))) ** 2
    return base * sheen[..., None]


def wheel_texture():
    """The rotating wheel head: numbers outside, pockets under them, wooden cone inside."""
    v = TopView(2 * WHEEL_R, 16, seed=7)
    idx, frac = v.sector(STEP)
    colours = np.array([POCKET[colour_of(n)] for n in WHEEL])[idx % len(WHEEL)]

    rays = 0.05 * np.sin(np.radians(v.cw * 24)) + 0.05 * v.noise(0.5)
    cone = WOOD_LIGHT * (1.22 - 0.5 * (v.r / CONE_R) + rays)[..., None]
    v.fill(v.r < CONE_R, cone)

    span = (v.r - W_POCKET_R0) / (W_POCKET_R1 - W_POCKET_R0)
    v.fill(v.ring(W_POCKET_R0, W_POCKET_R1), colours * (0.42 + 0.26 * span)[..., None])
    v.fill(v.ring(W_NUM_R0, W_NUM_R1), colours)

    edge = (0.5 - np.abs(frac)) * np.radians(STEP) * v.r        # distance to the pocket border
    v.fill((edge < 0.10) & v.ring(W_POCKET_R0, W_POCKET_R1), metal(v, np.array([228, 226, 218], np.float32)))
    v.fill((edge < 0.05) & v.ring(W_NUM_R0, W_NUM_R1), metal(v, GOLD))
    v.fill(v.ring(CONE_R - 0.28, CONE_R + 0.10), metal(v, GOLD))
    v.fill(v.ring(W_NUM_R0 - 0.09, W_NUM_R0 + 0.09), metal(v, GOLD))
    v.fill(v.ring(W_NUM_R1, WHEEL_R), metal(v, GOLD))
    v.fill(v.ring(WHEEL_R - 0.1, WHEEL_R), metal(v, GOLD_DARK))
    v.alpha &= v.r < WHEEL_R

    for i, n in enumerate(WHEEL):
        v.stamp(str(n), 1.42, (W_NUM_R0 + W_NUM_R1) / 2, i * STEP, squeeze=0.56)
    return v.image()


def felt_texture():
    """The cloth: number ring in wheel order, outside bets inside it."""
    v = TopView(43.0, 12, seed=3)
    cloth = FELT * (1.03 + 0.045 * v.noise(0.12) + 0.05 * v.noise(4.0) - 0.10 * (v.r / 21.5) ** 2)[..., None]
    v.fill(v.r < 21.4, cloth)

    idx, frac = v.sector(STEP)
    colours = np.array([POCKET[colour_of(n)] for n in WHEEL])[idx % len(WHEEL)]
    grain = (1.0 + 0.05 * v.noise(0.12))[..., None]
    v.fill(v.ring(NUM_R0, NUM_R1), colours * 0.94 * grain)
    edge = (0.5 - np.abs(frac)) * np.radians(STEP) * v.r
    v.fill((edge < 0.07) & v.ring(NUM_R0, NUM_R1), GOLD)

    sidx, sfrac = v.sector(OUTSIDE_STEP)
    out = v.ring(OUT_R0, OUT_R1)
    v.fill(out, cloth * 0.80)
    v.fill(out & (sidx == OUTSIDE.index('red')), POCKET['red'] * 0.94 * grain)
    v.fill(out & (sidx == OUTSIDE.index('black')), POCKET['black'] * grain)
    sedge = (0.5 - np.abs(sfrac)) * np.radians(OUTSIDE_STEP) * v.r
    v.fill((sedge < 0.07) & out, GOLD)

    for radius in (OUT_R0, OUT_R1, NUM_R0, NUM_R1):
        v.fill(v.ring(radius - 0.08, radius + 0.08), GOLD)
    v.fill(v.ring(OUT_R1 + 0.08, NUM_R0 - 0.08), cloth * 0.9)
    v.fill(v.ring(13.95, 14.07), GOLD * 0.9)
    v.fill(v.ring(20.78, 20.88), GOLD * 0.9)
    v.alpha &= v.r < 21.4

    for i, n in enumerate(WHEEL):
        v.stamp(str(n), 1.9, NUM_CHIP_R, i * STEP, squeeze=0.78)
    for j, key in enumerate(OUTSIDE):
        v.arc_text(LABELS[key], 1.08, OUT_CHIP_R, j * OUTSIDE_STEP, squeeze=0.9)
    return v.image()


def rim_texture():
    """Padded leather rail seen from above."""
    v = TopView(2 * RIM_OUT + 0.2, 12, seed=11)
    k = np.clip((v.r - RIM_IN) / (RIM_OUT - RIM_IN), 0, 1)
    cushion = 0.66 + 0.48 * np.sin(np.pi * k) ** 0.7 + 0.05 * v.noise(0.25)
    v.fill(v.ring(RIM_IN - 0.2, RIM_OUT), LEATHER * cushion[..., None])
    dash = (v.cw % 2.4) < 1.5
    for radius in (RIM_IN + 0.5, RIM_OUT - 0.55):
        v.fill(v.ring(radius - 0.06, radius + 0.06) & dash, np.array([226, 208, 170], np.float32))
    mid = (RIM_IN + RIM_OUT) / 2
    for i in range(16):
        x, z = cw_point(mid, i * 22.5 + 11.25)
        d = np.hypot(v.x - x, v.z - z)
        glint = np.clip(1.25 - 1.1 * np.hypot(v.x - x + 0.1, v.z - z + 0.1) / 0.34, 0.55, 1.3)
        v.fill(d < 0.34, GOLD * glint[..., None])
    v.fill(v.ring(RIM_OUT - 0.16, RIM_OUT), GOLD_DARK)
    return v.image()


def bowl_top_texture():
    """Brass lip of the wheel bowl."""
    v = TopView(2 * BOWL_OUT + 0.4, 12, seed=13)
    v.fill(v.ring(BOWL_IN - 0.15, BOWL_OUT), metal(v, GOLD))
    v.fill(v.ring(BOWL_IN - 0.15, BOWL_IN + 0.05), metal(v, GOLD_DARK))
    v.fill(v.ring(BOWL_OUT - 0.14, BOWL_OUT), metal(v, GOLD_DARK))
    return v.image()


def bowl_floor_texture():
    """Ball track between the wheel head and the bowl wall, with the brass deflectors."""
    v = TopView(2 * BOWL_IN + 0.4, 12, seed=17)
    k = np.clip((v.r - WHEEL_R) / (BOWL_IN - WHEEL_R), 0, 1)
    rings = 0.05 * np.sin(v.r * 11 + 2 * v.noise(1.5)) + 0.04 * v.noise(0.3)
    v.fill(v.r < BOWL_IN + 0.1, WOOD_LIGHT * (0.50 + 0.62 * k + rings)[..., None])
    v.fill(v.ring(WHEEL_R + 0.05, WHEEL_R + 0.2), metal(v, GOLD_DARK))
    for i in range(8):
        x, z = cw_point(WHEEL_R + 0.78, i * 45 + 22.5)
        a = math.radians(i * 45 + 22.5)
        along = (v.x - x) * math.cos(a) + (v.z - z) * math.sin(a)       # tangential
        across = (v.x - x) * math.sin(a) - (v.z - z) * math.cos(a)      # radial
        size = (0.62, 0.26) if i % 2 == 0 else (0.26, 0.42)
        v.fill(np.abs(along) / size[0] + np.abs(across) / size[1] < 1, metal(v, GOLD))
    return v.image()


def disc_texture(radius, wood=False):
    """Top of a turret step: brushed brass, optionally with a wooden inlay."""
    v = TopView(2 * radius, 16, seed=int(radius * 100))
    k = v.r / radius
    v.fill(v.r < radius, metal(v, GOLD, 20.0) * (1.1 - 0.22 * k ** 2)[..., None])
    if wood:
        rays = 0.05 * np.sin(np.radians(v.cw * 16)) + 0.04 * v.noise(0.4)
        v.fill(v.r < radius * 0.8, WOOD_LIGHT * (1.15 - 0.3 * k + rays)[..., None])
        v.fill(v.ring(radius * 0.78, radius * 0.84), metal(v, GOLD_DARK, 20.0))
    else:
        v.fill(v.ring(radius * 0.52, radius * 0.6), metal(v, GOLD_DARK, 20.0))
    v.fill(v.ring(radius * 0.92, radius), metal(v, GOLD_DARK, 20.0))
    return v.image()


def pack_sprites(sprites, size=192):
    """Atlas of cutout images plus name -> (u1, v1, u2, v2)."""
    atlas = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    rects, x, y, row = {}, 0, 0, 0
    for name, image in sprites.items():
        if x + image.width + 1 > size:
            x, y, row = 0, y + row, 0
        atlas.paste(image, (x, y))
        rects[name] = (x, y, x + image.width, y + image.height)
        x, row = x + image.width + 1, max(row, image.height + 1)
    if y + row > size + 1:
        raise ValueError('sprite atlas is too small')
    return atlas, rects


def foot_texture():
    v = TopView(2 * FOOT_R + 0.2, 8, seed=19)
    rings = 0.06 * np.sin(v.r * 7 + 2 * v.noise(2.0)) + 0.04 * v.noise(0.3)
    v.fill(v.r < FOOT_R, WOOD * (1.15 - 0.25 * (v.r / FOOT_R) + rings)[..., None])
    v.fill(v.ring(FOOT_R - 1.5, FOOT_R - 0.9), metal(v, GOLD))
    v.fill(v.ring(COLUMN_R + 0.2, COLUMN_R + 0.7), metal(v, GOLD_DARK))
    return v.image()


# --- material tiles for the side faces -----------------------------------

def _tile(w, h, base, seed, grain=0.10, vertical=True, light=None):
    rng = np.random.default_rng(seed)
    lines = rng.normal(0, grain, w if vertical else h)
    lines = np.convolve(lines, [0.25, 0.5, 0.25], mode='same')
    shade = np.ones((h, w), np.float32) + (lines[None, :] if vertical else lines[:, None])
    shade += rng.normal(0, grain / 4, (h, w))
    if light is not None:
        shade *= np.interp(np.linspace(0, 1, h), np.linspace(0, 1, len(light)), light)[:, None]
    return np.clip(np.asarray(base, np.float32)[None, None, :] * shade[..., None], 0, 255)


def _band(tile, y0, y1, colour, light=(0.8, 1.2, 0.85)):
    h = y1 - y0
    shade = np.interp(np.linspace(0, 1, h), np.linspace(0, 1, len(light)), light)
    tile[y0:y1] = np.clip(np.asarray(colour, np.float32)[None, None, :] * shade[:, None, None], 0, 255)


def material_tiles():
    """name -> RGB array (h, w, 3); one tile is stretched over one side face."""
    brass_light = (0.72, 1.18, 0.95, 0.78)
    slab = _tile(32, 16, WOOD_LIGHT * 0.86, 21, light=(1.05, 1.0, 0.82))
    _band(slab, 11, 13, GOLD)
    bowl_out = _tile(32, 20, WOOD_LIGHT * 0.9, 23, light=(1.0, 1.0, 0.8))
    _band(bowl_out, 0, 3, GOLD)
    column = _tile(8, 48, WOOD * 1.05, 25, light=(0.9, 1.0, 1.0, 0.85))
    _band(column, 3, 6, GOLD)
    _band(column, 40, 43, GOLD)
    return {
        'slab': slab,
        'bowl_out': bowl_out,
        'bowl_in': _tile(32, 16, WOOD_LIGHT * 1.05, 27, grain=0.05, vertical=False, light=(0.7, 1.0, 1.15)),
        'column': column,
        'foot': _tile(32, 8, WOOD * 0.95, 29, light=(1.1, 0.9)),
        'apron': _tile(32, 8, WOOD * 0.85, 31, light=(0.8, 1.0)),
        'rim_out': _tile(32, 12, LEATHER * 0.92, 33, grain=0.04, vertical=False, light=(1.15, 0.95, 0.7)),
        'rim_in': _tile(32, 12, LEATHER * 0.78, 35, grain=0.04, vertical=False, light=(1.1, 0.85)),
        'brass': _tile(16, 16, GOLD, 37, grain=0.03, light=brass_light),
        'wood_flat': _tile(8, 8, WOOD * 0.8, 41, grain=0.0),
        'dark': _tile(8, 8, WOOD * 0.45, 43, grain=0.0),
        'ivory': _tile(8, 8, (244, 240, 228), 45, grain=0.0),
        'ivory_shade': _tile(8, 8, (214, 208, 192), 47, grain=0.0),
    }


def pack_tiles(tiles, size=128):
    """Atlas image plus name -> (u1, v1, u2, v2), each tile inset by a pixel-wide gutter."""
    atlas = np.zeros((size, size, 4), np.uint8)
    rects, x, y, row = {}, 0, 0, 0
    for name, tile in tiles.items():
        h, w = tile.shape[:2]
        if x + w + 2 > size:
            x, y, row = 0, y + row, 0
        padded = np.pad(tile, ((1, 1), (1, 1), (0, 0)), mode='edge')
        atlas[y:y + h + 2, x:x + w + 2, :3] = padded
        atlas[y:y + h + 2, x:x + w + 2, 3] = 255
        rects[name] = (x + 1, y + 1, x + 1 + w, y + 1 + h)
        x, row = x + w + 2, max(row, h + 2)
    if y + row > size:
        raise ValueError('material atlas is too small')
    return Image.fromarray(atlas, 'RGBA'), rects


# --- ItemsAdder item art ---------------------------------------------------

CHIPS = {'white': (236, 234, 226), 'red': (192, 30, 44), 'blue': (40, 86, 196), 'green': (26, 142, 74),
         'black': (38, 38, 46), 'purple': (126, 58, 184), 'gold': (224, 172, 48), 'sapphire': (26, 181, 219)}


def chip_texture(colour, px=32):
    v = TopView(2.0, px / 2.0, seed=sum(colour))
    base = np.array(colour, np.float32)
    lit = (1.08 - 0.16 * (v.x + v.z))[..., None]            # light from the top left
    v.fill(v.r < 0.94, base * 0.55)
    v.fill(v.r < 0.88, base * lit)
    _, frac = v.sector(60.0)
    v.fill(v.ring(0.64, 0.88) & (np.abs(frac) < 0.2), np.array([244, 240, 228], np.float32) * lit)
    v.fill(v.ring(0.56, 0.64), np.array([244, 240, 228], np.float32) * lit)
    v.fill(v.r < 0.56, base * 0.86 * lit)
    v.fill(v.ring(0.24, 0.31), np.array([244, 240, 228], np.float32) * lit)
    return v.image()


# --- bet menu background (a font glyph drawn behind a six-row chest) -------------------

DIGITS_5X7 = {
    '0': '01110 10001 10011 10101 11001 10001 01110', '1': '00100 01100 00100 00100 00100 00100 01110',
    '2': '01110 10001 00001 00010 00100 01000 11111', '3': '11110 00001 00001 01110 00001 00001 11110',
    '4': '00010 00110 01010 10010 11111 00010 00010', '5': '11111 10000 11110 00001 00001 10001 01110',
    '6': '00110 01000 10000 11110 10001 10001 01110', '7': '11111 00001 00010 00100 01000 01000 01000',
    '8': '01110 10001 10001 01110 10001 10001 01110', '9': '01110 10001 10001 01111 00001 00010 01100',
}
MINI_3X5 = {
    '0': '111 101 101 101 111', '1': '010 110 010 010 111', '2': '111 001 111 100 111', '3': '111 001 111 001 111',
    '4': '101 101 111 001 001', '5': '111 100 111 001 111', '6': '111 100 111 101 111', '7': '111 001 001 010 010',
    '8': '111 101 111 101 111', '9': '111 101 111 001 111', '-': '000 000 111 000 000',
    'Ч': '101 101 011 001 001', 'Е': '111 100 110 100 111', 'Т': '111 010 010 010 010', 'Н': '101 101 111 101 101',
}
MENU_LABELS = {'low': ('1-', '18'), 'even': ('ЧЕТ',), 'odd': ('НЕЧ',), 'high': ('19-', '36'),
               'dozen1': ('1-', '12'), 'dozen2': ('13-', '24'), 'dozen3': ('25-', '36')}


def _glyphs(draw, font, text, x, y, colour):
    """Draws pixel-font text with its top-left corner at (x, y); returns the width used."""
    start = x
    for ch in text:
        rows = font[ch].split()
        for dy, row in enumerate(rows):
            for dx, bit in enumerate(row):
                if bit == '1':
                    draw.point((x + dx, y + dy), fill=colour)
        x += len(rows[0]) + 1
    return x - start - 1


def _width(font, text):
    return sum(len(font[ch].split()[0]) + 1 for ch in text) - 1


def menu_texture():
    """
    176x222 background of the bet menu: numbers 1-36 in four rows of nine, the outside bets in the
    fifth, zero and the control slots in the sixth, then the player's inventory. Slot (column, row)
    has its 16x16 item area at (8 + 18 * column, 18 + 18 * row), exactly as in a vanilla chest.
    """
    cream, gold, dark_gold = (248, 240, 220, 255), (214, 174, 84, 255), (120, 88, 34, 255)
    panel, edge, well, well_lip = (58, 12, 20, 255), (24, 5, 9, 255), (30, 6, 11, 255), (92, 26, 36, 255)
    felt, felt_dark = (16, 98, 56, 255), (10, 66, 38, 255)
    colours = {'red': (180, 26, 36, 255), 'black': (27, 27, 32, 255), 'green': (24, 134, 64, 255)}
    shade = {'red': (128, 16, 24, 255), 'black': (10, 10, 13, 255), 'green': (14, 92, 44, 255)}

    image = Image.new('RGBA', (176, 222), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((0, 0, 175, 221), radius=4, fill=edge)
    draw.rounded_rectangle((1, 1, 174, 220), radius=3, fill=gold)
    draw.rounded_rectangle((2, 2, 173, 219), radius=3, fill=panel)
    draw.line((6, 14, 169, 14), fill=dark_gold)

    def cell(column, row, colour, lip):
        x, y = 7 + 18 * column, 17 + 18 * row
        draw.rectangle((x, y, x + 17, y + 17), fill=lip)
        draw.rectangle((x + 1, y + 1, x + 16, y + 16), fill=colour)
        return x + 1, y + 1

    # Felt under the betting rows, then one cell per bet.
    draw.rectangle((5, 15, 170, 108), fill=felt_dark)
    draw.rectangle((6, 16, 169, 107), fill=felt)
    for number in range(1, 37):
        key = colour_of(number)
        x, y = cell((number - 1) % 9, (number - 1) // 9, colours[key], shade[key])
        text = str(number)
        _glyphs(draw, DIGITS_5X7, text, x + (16 - _width(DIGITS_5X7, text)) // 2, y + 5, cream)
    for column, key in enumerate(OUTSIDE):
        if key in ('red', 'black'):
            x, y = cell(column, 4, colours[key], shade[key])
            draw.polygon(((x + 8, y + 3), (x + 12, y + 8), (x + 8, y + 13), (x + 4, y + 8)), outline=cream)
            continue
        x, y = cell(column, 4, felt_dark, gold)
        lines = MENU_LABELS[key]
        top = y + (16 - (6 * len(lines) - 1)) // 2
        for i, line in enumerate(lines):
            _glyphs(draw, MINI_3X5, line, x + (16 - _width(MINI_3X5, line)) // 2, top + 6 * i, cream)
    x, y = cell(0, 5, colours['green'], shade['green'])
    _glyphs(draw, DIGITS_5X7, '0', x + 5, y + 5, cream)

    # Plain wells: the control slots and the player's inventory.
    for column in range(1, 9):
        cell(column, 5, well, well_lip)
    draw.line((6, 127, 169, 127), fill=dark_gold)
    for row in range(3):
        for column in range(9):
            x, y = 7 + 18 * column, 139 + 18 * row
            draw.rectangle((x, y, x + 17, y + 17), fill=well_lip)
            draw.rectangle((x + 1, y + 1, x + 16, y + 16), fill=well)
    for column in range(9):
        x, y = 7 + 18 * column, 197
        draw.rectangle((x, y, x + 17, y + 17), fill=well_lip)
        draw.rectangle((x + 1, y + 1, x + 16, y + 16), fill=well)
    return image


def table_icon(layers, px=64):
    """Inventory icon: the table from above, composed from the real prints (largest first)."""
    span = max(image.info['units'] for image in layers)
    icon = Image.new('RGBA', (px * 4, px * 4), (0, 0, 0, 0))
    for image in layers:
        side = int(round(px * 4 * image.info['units'] / span))
        scaled = image.resize((side, side), Image.LANCZOS)
        icon.alpha_composite(scaled, ((px * 4 - side) // 2, (px * 4 - side) // 2))
    small = icon.resize((px, px), Image.LANCZOS)
    alpha = small.getchannel('A').point(lambda a: 255 if a >= 128 else 0)
    small.putalpha(alpha)
    return small
