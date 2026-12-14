"""Build the Shield energy-cell catalog and art from the preceding local gunpack."""

import importlib.util
import json
from pathlib import Path
import sys
from types import ModuleType
from zipfile import ZipFile

import numpy as np
from PIL import Image


SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
WORK = ROOT / 'work/shield_cannon_fx_20261206'
BASE = ROOT / 'work/shield_cannon_20261206/SSJJRPG-1.1.53-shield-cannon-gunpack.zip'
PACK = SOURCE / 'pack'
NAMESPACE = 'ssjj_shield'
AMMO = 'shield_energy_cell'
ID = f'{NAMESPACE}:{AMMO}'
ASSETS = PACK / 'assets' / NAMESPACE
DATA = PACK / 'data' / NAMESPACE
GUNS = ('shield_cannon', 'shield_cannon1', 'shield_cannon2')


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf8')


def write_catalog(baseline):
    for gun in GUNS:
        entry = f'data/{NAMESPACE}/data/guns/{gun}_data.json'
        data = json.loads(baseline.read(entry))
        data['ammo'] = ID
        data['fire_mode'] = ['auto']
        data['allow_attachment_types'] = ['scope']
        data['bullet'].update({'pierce': 3, 'speed': 60, 'gravity': 0, 'life': 2.0})
        write_json(PACK / entry, data)

    index = {
        'name': f'ammo.{NAMESPACE}.{AMMO}.name',
        'tooltip': f'ammo.{NAMESPACE}.{AMMO}.desc',
        'display': f'{ID}_display',
        'stack_size': 64,
        'sort': 114,
    }
    write_json(DATA / f'index/ammo/{AMMO}.json', index)

    recipe = json.loads(baseline.read('data/ssjj_hyper/recipes/ammo/energy_cell.json'))
    recipe['result']['id'] = ID
    write_json(DATA / f'recipes/ammo/{AMMO}.json', recipe)

    display = {
        'model': f'{NAMESPACE}:ammo/{AMMO}_geo',
        'texture': f'{NAMESPACE}:ammo/uv/{AMMO}',
        'slot': f'{NAMESPACE}:ammo/slot/{AMMO}',
        'transform': {'scale': {'thirdperson': [0.65] * 3, 'ground': [0.65] * 3, 'fixed': [1.0] * 3}},
    }
    write_json(ASSETS / f'display/ammo/{AMMO}_display.json', display)


def renderer():
    # Load the same standalone rasterizer used for the previous pistol inventory art.
    path = ROOT / '交付/source/hyper_refine_20261115/scripts/render_icons.py'
    shim = ModuleType('prepare')
    shim.ROOT, shim.W = ROOT, WORK
    shim.read = shim.save = shim.sha = None
    original = sys.modules.get('prepare')
    sys.modules['prepare'] = shim
    try:
        spec = importlib.util.spec_from_file_location('shield_energy_cell_rasterizer', path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module
    finally:
        if original is None:
            del sys.modules['prepare']
        else:
            sys.modules['prepare'] = original


def projected(module, model, texture, forward, kind):
    up = np.array([0.0, 0.0, 1.0])
    right = np.cross(up, forward)
    basis = np.array([right, up, forward])
    module.basis = lambda _: (basis, -right)
    image, _ = module.render(model, texture, kind)
    return image


def disk_faces(front_uv, back_uv, side_uv):
    side_face = {'uv': side_uv, 'uv_size': [32, 12]}
    return dict.fromkeys(('east', 'west', 'up', 'down'), side_face) | {
        'north': front_uv,
        'south': back_uv,
    }


def geometry():
    # Horizontal native cubes approximate the rounded shell. Each exposed face samples
    # the corresponding front or rear region of the original canister projection.
    cubes = []
    widths = (24, 41, 53, 59, 62, 62, 59, 53, 41, 24)
    for row, width in enumerate(widths):
        left = 0.5 * (64 - width)
        front_uv = {'uv': [left, row * 6.4], 'uv_size': [width, 6.4]}
        back_uv = {'uv': [64 + left, row * 6.4], 'uv_size': [width, 6.4]}
        cubes.append({
            'origin': [-width / 16, 4 - 0.8 * (row + 1), -2],
            'size': [width / 8, 0.8, 4],
            'uv': disk_faces(front_uv, back_uv, [0, 88]),
        })
    description = {
        'identifier': f'geometry.{AMMO}',
        'texture_width': 128,
        'texture_height': 128,
        'visible_bounds_width': 2,
        'visible_bounds_height': 2,
        'visible_bounds_offset': [0, 0, 0],
    }
    model = {'description': description, 'bones': [{'name': 'root', 'pivot': [0, 0, 0], 'cubes': cubes}]}
    return {'format_version': '1.12.0', 'minecraft:geometry': [model]}


def write_art(baseline):
    mesh = json.loads(baseline.read('assets/ssjj_shield/source_mesh_shield_cannon.json'))
    canister = next(part for part in mesh['parts'] if part['bone'] == 'Dummy01')
    model = tuple(np.asarray(canister[key]) for key in ('positions', 'normals', 'uv', 'triangles'))
    texture = WORK / 'base-original-weapon-atlas.png'
    texture.parent.mkdir(parents=True, exist_ok=True)
    texture.write_bytes(baseline.read('assets/ssjj_shield/textures/gun/uv/shield_cannon.png'))
    module = renderer()

    front = np.array([1.0, 0.0, 0.0])
    side = np.array([0.0, 1.0, 0.0])
    image = projected(module, model, texture, .8660254037844386 * front + .5 * side, 'slot')
    icon = ASSETS / f'textures/ammo/slot/{AMMO}.png'
    icon.parent.mkdir(parents=True, exist_ok=True)
    image.save(icon)

    atlas = Image.new('RGBA', (128, 128))
    for x, facing in ((0, front), (64, -front)):
        face = projected(module, model, texture, facing, 'hud')
        face = face.crop(face.getbbox()).resize((64, 64), Image.Resampling.LANCZOS)
        atlas.alpha_composite(face, (x, 0))
    ribs = projected(module, model, texture, side, 'hud')
    ribs = ribs.crop(ribs.getbbox())
    ribs = ribs.crop((ribs.width // 2, ribs.height // 3, ribs.width * 5 // 6, ribs.height * 2 // 3))
    atlas.alpha_composite(ribs.resize((32, 12), Image.Resampling.LANCZOS), (0, 88))
    atlas_file = ASSETS / f'textures/ammo/uv/{AMMO}.png'
    atlas_file.parent.mkdir(parents=True, exist_ok=True)
    atlas.save(atlas_file)
    write_json(ASSETS / f'geo_models/ammo/{AMMO}_geo.json', geometry())


def main():
    with ZipFile(BASE) as baseline:
        write_catalog(baseline)
        write_art(baseline)


if __name__ == '__main__':
    main()
