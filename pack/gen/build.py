#!/usr/bin/env python3
"""Builds every generated AppleRoulette asset (run: python3 pack/gen/build.py).

  src/main/resources/bettermodel/appleroulette_table.bbmodel   table model, one spin animation per pocket
  src/main/resources/itemsadder/**                             ItemsAdder content pack (chips, table item)
  src/main/resources/layout.json                               numbers the plugin shares with the model

Needs Pillow and numpy (pack/gen/requirements.txt). Output is deterministic.
"""
import json
import math
import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from PIL import Image  # noqa: E402

import textures as tex  # noqa: E402
from bbmodel import FACES, Model  # noqa: E402
from spec import *  # noqa: E402,F403

ROOT = Path(__file__).resolve().parents[2]
RESOURCES = ROOT / 'src' / 'main' / 'resources'

HOPS = [(0.03, 0.30, 1.5), (0.34, 0.56, 0.85), (0.60, 0.76, 0.45), (0.80, 0.92, 0.2)]  # (from, to, height) in the drop
MENU_SHIFT_LEFT, MENU_GLYPH, MENU_SHIFT_BACK = '\ue000', '\ue001', '\ue002'              # chars of the appleroulette:menu font
TURRET = [('hub', 2.9, 0.5, 16), ('hub2', 1.7, 0.6, 16), ('spindle', 0.7, 2.0, 8),
          ('cap', 1.2, 0.5, 8), ('knob', 0.7, 0.55, 8)]                                 # (name, radius, height, sides)


def smooth(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


# --- spin maths ---------------------------------------------------------------

def wheel_cw(t):
    """Clockwise travel of the wheel head, degrees; ends on a whole number of turns."""
    return 360.0 * WHEEL_TURNS * (1 - (1 - t / SPIN_LENGTH) ** WHEEL_EASE)


def wheel_rate(t):
    return 360.0 * WHEEL_TURNS * WHEEL_EASE / SPIN_LENGTH * (1 - t / SPIN_LENGTH) ** (WHEEL_EASE - 1)


class Spin:
    """Ball and wheel motion that ends with the ball in the pocket of `number`.

    The ball runs counter-clockwise on the track while the wheel turns clockwise. Its lap count is
    stretched by up to one lap so that, after sliding over the wheel, it stops exactly on the pocket.
    """

    def __init__(self, number):
        self.number = number
        self.start = -BALL_START_CW
        self.drop = SPIN_T2 - SPIN_T1
        target = -WHEEL.index(number) * STEP                      # ccw angle of the pocket on the wheel
        k1 = (2 - BALL_EASE) / SPIN_T1 * self.drop / DROP_EASE    # slide grows with the speed at the drop
        k0 = wheel_rate(SPIN_T1) * self.drop / DROP_EASE
        lap = (target - self.start - wheel_cw(SPIN_T1) - k0) / (1 + k1)
        laps = math.ceil((BALL_MIN_TRAVEL - lap) * (1 + k1) / 360.0)
        self.travel = lap + laps * 360.0 / (1 + k1)               # degrees on the track
        self.slide = k1 * self.travel + k0                        # degrees over the wheel while dropping
        self.final = self.start + self.travel + wheel_cw(SPIN_T1) + self.slide
        assert abs((self.final - target + 180) % 360 - 180) < 1e-6

    def ball_ccw(self, t):
        if t <= SPIN_T1:
            s = t / SPIN_T1
            return self.start + self.travel * (BALL_EASE * s - (BALL_EASE - 1) * s * s)
        if t < SPIN_T2:
            u = (t - SPIN_T1) / self.drop
            return self.final - self.slide * (1 - u) ** DROP_EASE - wheel_cw(t)
        return self.final - wheel_cw(t)

    def radius(self, t):
        inner = BALL_TRACK_R - 0.35
        if t <= SPIN_T1:
            return BALL_TRACK_R - (BALL_TRACK_R - inner) * smooth((t / SPIN_T1 - 0.8) / 0.2)
        u = (t - SPIN_T1) / self.drop
        return BALL_POCKET_R + (inner - BALL_POCKET_R) * (1 - smooth(u / 0.5))

    def lift(self, t):
        """Height of the ball above its resting height in a pocket."""
        lift = (BALL_TRACK_Y - BALL_POCKET_Y) * smooth((self.radius(t) - (WHEEL_R - 0.6)) / 1.2)
        u = (t - SPIN_T1) / self.drop
        for u0, u1, height in HOPS:
            if u0 < u < u1:
                x = (u - u0) / (u1 - u0)
                lift += 4 * height * x * (1 - x)
        return lift

    def times(self):
        steps = [i * 0.1 for i in range(int(round(SPIN_T1 * 10)) + 1)]
        steps += [SPIN_T1 + i * 0.05 for i in range(int(round(self.drop * 20)) + 1)]
        steps += [SPIN_T2 + i * 0.1 for i in range(int(round((SPIN_LENGTH - SPIN_T2) * 10)) + 1)]
        return sorted({round(t, 2) for t in steps} | {SPIN_LENGTH})

    def clicks(self):
        """Moments the ball passes a quarter of the track: drives the ticking sound."""
        out, last, t = [], math.floor(self.ball_ccw(0.0) / 90.0), 0.0
        while t < SPIN_T1:
            t += 0.01
            quarter = math.floor(self.ball_ccw(t) / 90.0)
            if quarter != last:
                out.append(round(t, 2))
                last = quarter
        return out


# --- model ----------------------------------------------------------------------

def build_model():
    model = Model(MODEL_NAME)
    prints = {
        'felt': tex.felt_texture(), 'rim': tex.rim_texture(), 'bowl_top': tex.bowl_top_texture(),
        'bowl_floor': tex.bowl_floor_texture(), 'foot': tex.foot_texture(), 'wheel': tex.wheel_texture(),
    }
    atlas, rects = tex.pack_tiles(tex.material_tiles())
    materials = model.texture('materials', atlas)
    tile = {name: (materials, rect) for name, rect in rects.items()}
    sheet = {name: model.texture(name, image) for name, image in prints.items()}
    discs = {name: tex.disc_texture(radius, wood=name == 'hub') for name, radius, _, _ in TURRET}
    turret_atlas, turret_uv = tex.pack_sprites(discs)
    turret = model.texture('turret', turret_atlas)

    def span(name):
        return prints[name].info['units']

    # Static part: one bone, one display entity.
    table = model.group('table', (0, 8, 0))
    model.prism(table, 'foot', FOOT_R, 0, FOOT_Y1, 32, tile['foot'], bottom=tile['dark'])
    model.plane(table, 'foot_top', span('foot'), FOOT_Y1 + 0.01, sheet['foot'])
    model.prism(table, 'column', COLUMN_R, FOOT_Y1, COLUMN_Y1, 16, tile['column'])
    model.prism(table, 'collar', COLUMN_R + 2.6, COLUMN_Y1 - 1.3, COLUMN_Y1, 16, tile['apron'], bottom=tile['dark'])
    model.prism(table, 'apron', APRON_R, COLUMN_Y1, APRON_Y1, 32, tile['apron'], bottom=tile['dark'])
    model.prism(table, 'slab', SLAB_R, APRON_Y1, TOP_Y, 32, tile['slab'], top=tile['wood_flat'], bottom=tile['dark'])
    model.plane(table, 'felt', span('felt'), TOP_Y + 0.02, sheet['felt'])
    model.ring(table, 'rim', RIM_IN, RIM_OUT, TOP_Y, RIM_Y1, 32, tile['rim_out'], tile['rim_in'], bottom=tile['dark'])
    model.plane(table, 'rim_top', span('rim'), RIM_Y1, sheet['rim'])
    model.ring(table, 'bowl', BOWL_IN, BOWL_OUT, TOP_Y, BOWL_Y1, 32, tile['bowl_out'], tile['bowl_in'])
    model.plane(table, 'bowl_top', span('bowl_top'), BOWL_Y1, sheet['bowl_top'])
    model.plane(table, 'bowl_floor', span('bowl_floor'), BOWL_FLOOR_Y, sheet['bowl_floor'])

    # Moving part: turntable (idle rotation) > wheel head, and > ball orbit > ball.
    axis = (0, WHEEL_Y, 0)
    turntable = model.group('turntable', axis)
    wheel = model.group('wheel', axis, turntable)
    model.prism(wheel, 'edge', WHEEL_R, BOWL_FLOOR_Y + 0.02, WHEEL_Y, 32, tile['brass'])
    model.plane(wheel, 'head', span('wheel'), WHEEL_Y, sheet['wheel'])
    y = WHEEL_Y
    for name, radius, height, sides in TURRET:
        model.prism(wheel, name, radius, y, y + height, sides, tile['brass'])
        model.plane(wheel, f'{name}_top', discs[name].info['units'], y + height, turret, turret_uv[name])
        y += height
    arm_y, reach, thick = WHEEL_Y + 2.1, 3.7, 0.22
    box = dict.fromkeys(FACES, tile['brass'])
    model.cube(wheel, 'arm_x', (-reach, arm_y, -thick), (reach, arm_y + 2 * thick, thick), box)
    model.cube(wheel, 'arm_z', (-thick, arm_y, -reach), (thick, arm_y + 2 * thick + 0.02, reach), box)
    for i, (dx, dz) in enumerate(((1, 0), (-1, 0), (0, 1), (0, -1))):
        cx, cz, k = dx * reach, dz * reach, 0.45
        model.cube(wheel, f'grip_{i}', (cx - k, arm_y - 0.22, cz - k), (cx + k, arm_y + 2 * thick + 0.24, cz + k), box)

    orbit = model.group('ball_orbit', axis, turntable)
    ball = model.group('ball', axis, orbit)
    ivory = dict.fromkeys(('north', 'east', 'south', 'west', 'up'), tile['ivory'])
    ivory['down'] = tile['ivory_shade']
    half, slim = BALL / 2, BALL * 0.36
    bz = -BALL_POCKET_R                                           # at rest the ball sits in pocket 0, north of the axis
    for i, (hx, hy, hz) in enumerate(((half, slim, slim), (slim, half, slim), (slim, slim, half))):
        model.cube(ball, f'ball_{i}', (-hx, BALL_POCKET_Y - hy, bz - hz), (hx, BALL_POCKET_Y + hy, bz + hz), ivory)

    # Animations. Format 5.0 keyframes: +y turns counter-clockwise seen from above.
    model.animation('turn', TURN_LENGTH, 'loop', [
        (turntable, 'rotation', [(0.0, (0, 0, 0)), (TURN_LENGTH, (0, -360, 0))]),
    ])
    clicks = {}
    for number in range(len(WHEEL)):
        spin = Spin(number)
        times = spin.times()
        model.animation(f'spin_{number}', SPIN_LENGTH, 'hold', [
            (wheel, 'rotation', [(t, (0, -wheel_cw(t), 0)) for t in times]),
            (orbit, 'rotation', [(t, (0, spin.ball_ccw(t), 0)) for t in times]),
            (ball, 'position', [(t, (0, spin.lift(t), -(spin.radius(t) - BALL_POCKET_R))) for t in times]),
        ])
        clicks[str(number)] = spin.clicks()
    return model, prints, clicks


# --- ItemsAdder content -----------------------------------------------------------

ITEM_NAMES = {
    'table': 'Стол рулетки', 'chip_white': 'Белая фишка', 'chip_red': 'Красная фишка',
    'chip_blue': 'Синяя фишка', 'chip_green': 'Зелёная фишка', 'chip_black': 'Чёрная фишка',
    'chip_purple': 'Фиолетовая фишка', 'chip_gold': 'Золотая фишка', 'chip_sapphire': 'Сапфировая фишка',
    'blank': ' ',
}

README = """appleroulette — ресурсы плагина AppleRoulette для ItemsAdder
==============================================================
Фишки и предмет «Стол рулетки». Саму 3D-модель стола (с анимациями вращения) плагин отдаёт BetterModel
напрямую из своего jar; ItemsAdder подхватывает её из plugins/BetterModel/build при /iazip.

ВАЖНО
- Папку создаёт и обновляет сам плагин AppleRoulette (при запуске, если ресурсы в jar изменились).
  Ручные правки будут перезаписаны: правьте генератор pack/gen в исходниках плагина.
- Предметы: appleroulette:table, appleroulette:chip_<white|red|blue|green|black|purple|gold|sapphire>,
  appleroulette:blank (невидимый предмет для слотов меню).
- Фон меню ставок — шрифт appleroulette:menu (assets/appleroulette/font/menu.json + textures/font/menu.png).
- После обновления плагин сам выполняет /iazip (config.yml плагина: resource-pack.auto-iazip).
"""


def build_itemsadder(prints):
    out = RESOURCES / 'itemsadder'
    if out.exists():
        shutil.rmtree(out)
    item_dir = out / 'resourcepack' / 'assets' / NAMESPACE / 'textures' / 'item'
    item_dir.mkdir(parents=True)
    (out / 'configs').mkdir()

    icon = tex.table_icon([prints[name] for name in ('rim', 'felt', 'bowl_floor', 'bowl_top', 'wheel')])
    icon.save(item_dir / 'table.png', optimize=True)
    for name, colour in tex.CHIPS.items():
        tex.chip_texture(colour).save(item_dir / f'chip_{name}.png', optimize=True)
    # An invisible item: it carries the tooltip of a menu slot whose picture is painted on the background.
    Image.new('RGBA', (16, 16), (0, 0, 0, 0)).save(item_dir / 'blank.png', optimize=True)

    # Bet menu background: a font glyph the size of a chest screen. The space glyphs pull it left over
    # the window edge and bring the cursor back to where the title text starts.
    assets = out / 'resourcepack' / 'assets' / NAMESPACE
    (assets / 'textures' / 'font').mkdir(parents=True)
    (assets / 'font').mkdir()
    menu = tex.menu_texture()
    menu.save(assets / 'textures' / 'font' / 'menu.png', optimize=True)
    font = {'providers': [
        {'type': 'space', 'advances': {MENU_SHIFT_LEFT: -8, MENU_SHIFT_BACK: -(menu.width + 1 - 8)}},
        {'type': 'bitmap', 'file': f'{NAMESPACE}:font/menu.png', 'ascent': 13, 'height': menu.height,
         'chars': [MENU_GLYPH]},
    ]}
    (assets / 'font' / 'menu.json').write_text(json.dumps(font, indent=2) + '\n', encoding='utf-8')

    lines = ['# Создано генератором pack/gen/build.py плагина AppleRoulette. Файл перезаписывается при обновлении плагина.',
             'info:', f'  namespace: {NAMESPACE}', 'items:']
    for item, title in ITEM_NAMES.items():
        lines += [f'  {item}:', f'    display_name: "{title}"', '    resource:', '      material: PAPER',
                  '      generate: true', '      textures:', f'        - item/{item}.png']
    (out / 'configs' / f'{NAMESPACE}.yml').write_text('\n'.join(lines) + '\n', encoding='utf-8')
    (out / 'README.txt').write_text(README, encoding='utf-8')

    files = sorted(p.relative_to(out).as_posix() for p in out.rglob('*') if p.is_file())
    (out / 'index.txt').write_text('\n'.join(files) + '\n', encoding='utf-8')


def build_layout(clicks):
    cells = {}
    for i, number in enumerate(WHEEL):
        x, z = cw_point(NUM_CHIP_R, i * STEP)
        cells[f'n{number}'] = [round(x, 3), round(z, 3)]
    for j, key in enumerate(OUTSIDE):
        x, z = cw_point(OUT_CHIP_R, j * OUTSIDE_STEP)
        cells[key] = [round(x, 3), round(z, 3)]
    layout = {
        'model': MODEL_NAME,
        'wheel': WHEEL,
        'red': sorted(RED),
        'top_y': TOP_Y,
        'height': round(WHEEL_Y + 4.25, 2),
        'radius': RIM_OUT,
        'spin': {'prefix': 'spin_', 'length': SPIN_LENGTH, 'settle': SPIN_T2,
                 'bounces': [round(SPIN_T1 + u1 * (SPIN_T2 - SPIN_T1), 2) for _, u1, _ in HOPS],
                 'clicks': clicks},
        'turn': {'name': 'turn', 'length': TURN_LENGTH},
        'cells': cells,
    }
    (RESOURCES / 'layout.json').write_text(json.dumps(layout, separators=(',', ':')) + '\n', encoding='utf-8')


def main():
    model, prints, clicks = build_model()
    target = RESOURCES / 'bettermodel'
    target.mkdir(parents=True, exist_ok=True)
    data = model.to_json(128)
    (target / f'{MODEL_NAME}.bbmodel').write_text(data, encoding='utf-8')
    build_itemsadder(prints)
    build_layout(clicks)
    print(f'{MODEL_NAME}.bbmodel: {len(data) / 1024:.0f} KiB, {len(model.elements)} cubes, '
          f'{len(model.groups)} bones, {len(model.animations)} animations, {len(model.textures)} textures')
    if '--preview' in sys.argv:
        preview = ROOT / 'build' / 'preview'
        preview.mkdir(parents=True, exist_ok=True)
        for name, image in prints.items():
            image.save(preview / f'{name}.png')
        print(f'previews: {preview}')


if __name__ == '__main__':
    main()
