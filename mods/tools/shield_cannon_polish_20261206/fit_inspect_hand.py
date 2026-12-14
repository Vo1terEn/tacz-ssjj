"""Keep the original inspect action and bring its support hand into the Minecraft view."""

import argparse
import importlib.util
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from scipy.spatial.transform import Rotation, Slerp


INCREMENT = Path(__file__).resolve().parents[1]
DELIVERY = INCREMENT.parents[1]
BASELINE = DELIVERY.parent / "work/shield_cannon_view_20261206/SSJJRPG-1.1.53-shield-cannon-fx-view-gunpack.zip"
ASSETS = "assets/ssjj_shield"
BONE = "lefthand"


def hand_conversion():
    source = DELIVERY / "source/shield_cannon_view_20261206/scripts/build_native_hands.py"
    spec = importlib.util.spec_from_file_location("shield_native_arms", source)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def smooth(value):
    value = np.clip(value, 0., 1.)
    return value * value * (3 - 2 * value)


def action_weight(time):
    # The source left hand begins its upward motion around 1.75 s and
    # withdraws after it passes under the gun in the second half of the clip.
    return smooth((time - 1.72) / .57) * smooth((3.86 - time) / .64)


def support_pose(conversion, visuals, gun, arms, origin, time):
    clip = "TORSO_SHOWGUN"
    original_rotation, original_pivot, length = conversion.native_pose(visuals, arms, clip, time, origin)[BONE]
    weight = action_weight(time)
    if weight == 0:
        return original_rotation, original_pivot, length
    source = visuals.native(gun.pose(clip, time, ["WeaponAnchor", "Dummy01"], arms), origin)
    # Bring the palm to the near side of the body while the forearm enters
    # from below and to the left of the inspection view.
    point = (source["WeaponAnchor"][1] + source["Dummy01"][1]) * .5 + np.array([-.052, .018, .012])
    cap = conversion.CAP["L"] * [conversion.WIDTH_SCALE, conversion.LENGTH_SCALE * length, conversion.WIDTH_SCALE]
    original_tip = original_pivot + original_rotation @ cap
    grip = original_tip + (point - original_tip) * weight
    y = conversion.unit(np.array([-.16, -.23, .15]))
    x = original_rotation[:, 0] - y * np.dot(original_rotation[:, 0], y)
    z = conversion.unit(np.cross(conversion.unit(x), y))
    support_rotation = np.column_stack((np.cross(y, z), y, z))
    endpoints = Rotation.from_matrix([original_rotation, support_rotation])
    rotation = Slerp([0., 1.], endpoints)(weight).as_matrix()
    return rotation, grip - rotation @ cap, length


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", type=Path, default=BASELINE)
    args = parser.parse_args()
    arms_tool = hand_conversion()
    visuals = arms_tool.visual_helpers()
    with ZipFile(args.baseline) as base:
        for gun_id in visuals.GUNS:
            source = visuals.SOURCE / "骨骼动画" / gun_id
            models = source / "可导入模型_GLB" / "view"
            animations = source / "解析动画_JSON"
            gun = visuals.Rig(visuals.Glb(models / "gun.glb"), animations / "gun.animations.json")
            hands = visuals.Rig(visuals.Glb(models / "hand_man.glb"), animations / "hand_man.animations.json")
            origin = hands.pose("TORSO_STAND", 0, ["WeaponAnchor"], hands)["WeaponAnchor"][:3, 3] * visuals.SOURCE_UNITS_TO_BLOCKS
            rest_rotation, rest_pivot, _ = arms_tool.native_pose(visuals, hands, "TORSO_STAND", 0, origin)[BONE]
            entry = f"{ASSETS}/animations/{gun_id}.animation.json"
            data = json.loads(base.read(entry))
            for name in ("inspect", "inspect_empty"):
                channel = data["animations"][name]["bones"][BONE]
                stamps = [float(time) for time in channel["position"]]
                poses = [support_pose(arms_tool, visuals, gun, hands, origin, time) for time in stamps]
                positions = [(pivot - rest_pivot) * visuals.BEDROCK_POSITION for _, pivot, _ in poses]
                rotations = visuals.angles([rest_rotation.T @ rotation for rotation, _, _ in poses])
                channel["position"] = visuals.keys(stamps, positions)
                channel["rotation"] = visuals.keys(stamps, rotations)
            visuals.write_json(INCREMENT / "pack" / entry, data)
            print(f"{gun_id}: inspect hand raised during the original 4.67 s gesture")


if __name__ == "__main__":
    main()
