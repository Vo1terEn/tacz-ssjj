"""Render the 12 Energy Defender inventory icons from their original atlases and top faces."""

import argparse
import importlib.util
import io
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image


INCREMENT = Path(__file__).resolve().parents[1]
DELIVERY = INCREMENT.parents[1]
BASELINE = DELIVERY.parent / "work/shield_cannon_view_20261206/SSJJRPG-1.1.53-shield-cannon-fx-view-gunpack.zip"
ASSETS = "assets/ssjj_shield"
SKINS = ("", "_gamer", "_rock", "_ship")
ELEVATION = 90


def fit_basis(forward):
    forward = forward / np.linalg.norm(forward)
    up = np.array([0., 1., 0.]) - forward * forward[1]
    up /= np.linalg.norm(up)
    side = np.cross(forward, up)
    angle = np.radians(ELEVATION)
    return np.vstack((-forward, np.cos(angle) * up - np.sin(angle) * side,
                      np.cos(angle) * side + np.sin(angle) * up)), forward


def load_visuals():
    path = DELIVERY / "source/shield_cannon_20261206/scripts/visuals/build_visuals.py"
    spec = importlib.util.spec_from_file_location("shield_original_visuals", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", type=Path, default=BASELINE)
    args = parser.parse_args()
    visuals = load_visuals()
    render_icon = visuals.load_inventory_renderer()
    with ZipFile(args.baseline) as base:
        for gun_id in visuals.GUNS:
            original = visuals.SOURCE / "骨骼动画" / gun_id
            models = original / "可导入模型_GLB" / "view"
            animations = original / "解析动画_JSON"
            gun = visuals.Rig(visuals.Glb(models / "gun.glb"), animations / "gun.animations.json")
            hands = visuals.Rig(visuals.Glb(models / "hand_man.glb"), animations / "hand_man.animations.json")
            parts = json.loads(base.read(f"{ASSETS}/source_mesh_{gun_id}.json"))["parts"]
            muzzle = "_weapon_particle_fire_effect"
            idle = gun.pose("TORSO_STAND", 0, [part["bone"] for part in parts] + [muzzle], hands)
            origin = idle["WeaponAnchor"][:3, 3] * visuals.SOURCE_UNITS_TO_BLOCKS
            rest = visuals.native(idle, origin)
            geometry = visuals.assembled_mesh(parts, rest)
            camera_basis = fit_basis(rest[muzzle][1] - rest["WeaponAnchor"][1])
            # The established icon rasterizer still supplies the lighting,
            # anti-aliasing, framing and diagonal roll. Only its camera changes.
            render_icon.__globals__["basis"] = lambda _positions: camera_basis
            for skin in SKINS:
                key = gun_id + skin
                texture = f"skin{skin}" if skin else gun_id
                raw_atlas = base.read(f"{ASSETS}/textures/gun/uv/{texture}.png")
                image, check = render_icon(geometry, io.BytesIO(raw_atlas), "slot")
                assert check["muzzle_screen_direction"][0] < 0 and check["muzzle_screen_direction"][1] < 0
                assert check["visible_pixels"] > 1000
                output = INCREMENT / "pack" / ASSETS / "textures" / "gun" / "slot" / f"{key}.png"
                output.parent.mkdir(parents=True, exist_ok=True)
                image.save(output)
                print(f"{key}: {ELEVATION} degree elevated inventory view")


if __name__ == "__main__":
    main()
