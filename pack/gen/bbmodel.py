"""Minimal Blockbench (.bbmodel, format 5.0) writer: cubes, groups, embedded textures, keyframes."""
import base64
import io
import json
import math
import uuid

_NAMESPACE = uuid.uuid5(uuid.NAMESPACE_URL, 'https://applecube.fun/appleroulette')
FACES = ('north', 'east', 'south', 'west', 'up', 'down')


def uid(*parts):
    """Stable UUID so that regenerating the model does not churn the file."""
    return str(uuid.uuid5(_NAMESPACE, '/'.join(str(p) for p in parts)))


def _r(value, digits=4):
    value = round(float(value), digits)
    return 0.0 if value == 0 else value


class Model:
    def __init__(self, name):
        self.name = name
        self.textures = []
        self.elements = []
        self.groups = {}        # uuid -> group json
        self.children = {}      # uuid -> outliner children
        self.roots = []
        self.animations = []

    # --- textures ---------------------------------------------------------
    def texture(self, name, image):
        buffer = io.BytesIO()
        image.save(buffer, 'PNG', optimize=True)
        self.textures.append({
            'name': name + '.png', 'path': '', 'folder': '', 'namespace': '', 'id': str(len(self.textures)),
            'group': '', 'width': image.width, 'height': image.height,
            'uv_width': image.width, 'uv_height': image.height, 'particle': False, 'use_as_default': False,
            'layers_enabled': False, 'sync_to_project': '', 'render_mode': 'default', 'render_sides': 'auto',
            'pbr_channel': 'color', 'frame_time': 1, 'frame_order_type': 'loop', 'frame_order': '',
            'frame_interpolate': False, 'visible': True, 'internal': True, 'saved': False,
            'uuid': uid('texture', name),
            'source': 'data:image/png;base64,' + base64.b64encode(buffer.getvalue()).decode('ascii'),
        })
        return len(self.textures) - 1

    # --- outliner ---------------------------------------------------------
    def group(self, name, origin, parent=None):
        gid = uid('group', name)
        self.groups[gid] = {
            'name': name, 'uuid': gid, 'export': True, 'locked': False,
            'origin': [_r(v) for v in origin], 'rotation': [0.0, 0.0, 0.0], 'color': 0, 'children': [],
            'reset': False, 'shade': True, 'mirror_uv': False, 'selected': False, 'visibility': True,
            'autouv': 0, 'isOpen': True,
        }
        node = {'uuid': gid, 'isOpen': True, 'children': []}
        self.children[gid] = node['children']
        (self.children[parent] if parent else self.roots).append(node)
        return gid

    def cube(self, group, name, lo, hi, faces, turn=0.0, pivot=(0.0, 0.0, 0.0)):
        """faces: face name -> (texture index, (u1, v1, u2, v2)); turn: degrees around y."""
        eid = uid('cube', self.groups[group]['name'], name)
        element = {
            'name': name, 'box_uv': False, 'render_order': 'default', 'locked': False,
            'allow_mirror_modeling': True, 'from': [_r(v) for v in lo], 'to': [_r(v) for v in hi],
            'autouv': 0, 'color': 0, 'origin': [_r(v) for v in pivot],
        }
        if turn:
            element['rotation'] = [0.0, _r(turn), 0.0]
        element['faces'] = {}
        for face in FACES:
            if face in faces:
                texture, uv = faces[face]
                element['faces'][face] = {'uv': [_r(v, 3) for v in uv], 'texture': texture}
            else:
                element['faces'][face] = {'uv': [0, 0, 0, 0], 'texture': None}
        element['type'] = 'cube'
        element['uuid'] = eid
        self.elements.append(element)
        self.children[group].append(eid)
        return eid

    # --- solids of revolution ------------------------------------------------
    def prism(self, group, name, radius, y0, y1, sides, side, top=None, bottom=None):
        """Regular polygon column built from boxes through the axis; only the caps are textured."""
        apothem = radius * math.cos(math.pi / sides)
        half = radius * math.sin(math.pi / sides)
        for k in range(sides // 2):
            quarter, turn = _split(k * 360.0 / sides)
            if quarter % 2 == 0:
                lo, hi, caps = (-apothem, y0, -half), (apothem, y1, half), ('east', 'west')
            else:
                lo, hi, caps = (-half, y0, -apothem), (half, y1, apothem), ('north', 'south')
            faces = {cap: side for cap in caps}
            if top:
                faces['up'] = top
            if bottom:
                faces['down'] = bottom
            self.cube(group, f'{name}_{k}', lo, hi, faces, turn, (0.0, y0, 0.0))

    def ring(self, group, name, r_in, r_out, y0, y1, sides, outer, inner, top=None, bottom=None):
        """Polygonal wall: one box per side, textured outside and inside."""
        x_in, x_out = r_in, r_out * math.cos(math.pi / sides)
        half = r_out * math.sin(math.pi / sides)
        for k in range(sides):
            quarter, turn = _split(k * 360.0 / sides)
            if quarter == 0:
                lo, hi, out, inn = (x_in, y0, -half), (x_out, y1, half), 'east', 'west'
            elif quarter == 1:
                lo, hi, out, inn = (-half, y0, -x_out), (half, y1, -x_in), 'north', 'south'
            elif quarter == 2:
                lo, hi, out, inn = (-x_out, y0, -half), (-x_in, y1, half), 'west', 'east'
            else:
                lo, hi, out, inn = (-half, y0, x_in), (half, y1, x_out), 'south', 'north'
            faces = {out: outer, inn: inner}
            if top:
                faces['up'] = top
            if bottom:
                faces['down'] = bottom
            self.cube(group, f'{name}_{k}', lo, hi, faces, turn, (0.0, y0, 0.0))

    def plane(self, group, name, units, y, texture, uv=None):
        """Horizontal print (cutout texture) covering units x units around the axis."""
        size = self.textures[texture]['width']
        half = units / 2.0
        self.cube(group, name, (-half, y, -half), (half, y, half), {'up': (texture, uv or (0, 0, size, size))})

    # --- animations -----------------------------------------------------------
    def animation(self, name, length, loop, channels):
        """channels: list of (group uuid, channel, [(time, (x, y, z)), ...])."""
        animators = {}
        for group, channel, frames in channels:
            entry = animators.setdefault(group, {
                'name': self.groups[group]['name'], 'type': 'bone', 'rotation_global': False,
                'quaternion_interpolation': False, 'keyframes': [],
            })
            for time, (x, y, z) in frames:
                entry['keyframes'].append({
                    'channel': channel,
                    'data_points': [{'x': _fmt(x), 'y': _fmt(y), 'z': _fmt(z)}],
                    'uuid': uid('key', name, entry['name'], channel, f'{time:.2f}'),
                    'time': round(time, 2), 'color': -1, 'interpolation': 'linear',
                })
        self.animations.append({
            'uuid': uid('animation', name), 'name': name, 'loop': loop, 'override': True,
            'length': round(length, 2), 'snapping': 20, 'selected': False, 'anim_time_update': '',
            'blend_weight': '', 'start_delay': '', 'loop_delay': '', 'animators': animators,
        })

    # --- output -------------------------------------------------------------
    def to_json(self, resolution):
        return json.dumps({
            'meta': {'format_version': '5.0', 'model_format': 'free', 'box_uv': False},
            'name': self.name, 'model_identifier': '', 'visible_box': [4, 2, 0],
            'variable_placeholders': '', 'variable_placeholder_buttons': [], 'timeline_setups': [],
            'unhandled_root_fields': {},
            'resolution': {'width': resolution, 'height': resolution},
            'elements': self.elements, 'groups': list(self.groups.values()), 'outliner': self.roots,
            'textures': self.textures, 'animations': self.animations,
        }, ensure_ascii=False, separators=(',', ':'))


def _split(theta):
    """Angle -> (quarter turns, remainder in -45..45): keeps cube rotations small."""
    quarter = int(math.floor(theta / 90.0 + 0.5 - 1e-9))
    return quarter % 4, theta - 90.0 * quarter


def _fmt(value):
    text = f'{float(value):.3f}'.rstrip('0').rstrip('.')
    return '0' if text in ('-0', '') else text
