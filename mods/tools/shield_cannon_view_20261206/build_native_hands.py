"""Retarget the installed Shield Cannon arm animations to TaCZ's vanilla player arms."""

import argparse
import importlib.util
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np


INCREMENT = Path(__file__).resolve().parents[1]
DELIVERY = INCREMENT.parents[1]
BASELINE = DELIVERY.parent / "work" / "shield_cannon_fx_20261206" / "SSJJRPG-1.1.53-shield-cannon-fx-gunpack.zip"
PREFIX = "assets/ssjj_shield"
NATIVE_HANDS = {"L": "lefthand", "R": "righthand"}
SKINS = ("", "_gamer", "_rock", "_ship")
# TaCZ renders the avatar's arms with a local half-turn about Z.
# These are the native hand-cap centers, measured in the Hyper Revolver calibration.
CAP = {"L": np.array([-.375, -.75, 0.]), "R": np.array([.375, -.75, 0.])}
WIDTH_SCALE = .47
LENGTH_SCALE = .433


def visual_helpers():
    source = DELIVERY / "source" / "shield_cannon_20261206" / "scripts" / "visuals" / "build_visuals.py"
    spec = importlib.util.spec_from_file_location("original_shield_visuals", source)
    helper = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(helper)
    return helper


def unit(vector):
    return vector / np.linalg.norm(vector)


def read(zip_file, name):
    return json.loads(zip_file.read(f"{PREFIX}/{name}"))


def native_pose(helper, rig, clip, time, origin):
    names = ["Forearm", "Hand", "Finger1", "Finger2", "Finger3", "Finger4"]
    tracks = [f"Bip01_{side}_{name}" for side in NATIVE_HANDS for name in names]
    arms = helper.native(rig.pose(clip, time, tracks, rig), origin)
    poses = {}
    for side, bone in NATIVE_HANDS.items():
        elbow, wrist, *knuckles = (arms[f"Bip01_{side}_{name}"][1] for name in names)
        tip = (wrist + np.mean(knuckles, axis=0)) / 2
        along = tip - elbow
        y = -unit(along)
        hand_axis = arms[f"Bip01_{side}_Hand"][0][:, 2]
        x = unit(hand_axis - y * np.dot(hand_axis, y))
        z = unit(np.cross(x, y))
        rotation = np.column_stack((np.cross(y, z), y, z))
        length = np.linalg.norm(along) / (abs(CAP[side][1]) * LENGTH_SCALE)
        scaled_cap = CAP[side] * [WIDTH_SCALE, LENGTH_SCALE * length, WIDTH_SCALE]
        pivot = tip - rotation @ scaled_cap
        assert np.allclose(pivot + rotation @ scaled_cap, tip)
        poses[bone] = (rotation, pivot, length)
    return poses


def animation_stamps(track):
    # The first movement sample already present in each original arm track
    # uses the same time base as the unchanged gun and muzzle channels.
    position = track["position"]
    assert isinstance(position, dict)
    return np.array([float(time) for time in position])


def write_variant_geometry(helper, pack, gun, old_bones, rest):
    native_geometry = []
    for name, (rotation, pivot, _) in rest.items():
        native_geometry.extend([
            {"name": name, "parent": "root", "pivot": (pivot * helper.BEDROCK_POSITION).tolist(),
             "rotation": helper.angles([rotation])[0].tolist()},
            {"name": f"{name}_pos", "parent": name, "pivot": (pivot * helper.BEDROCK_POSITION).tolist()},
        ])
    for suffix in SKINS:
        relative = f"geo_models/gun/{gun}{suffix}_geo.json"
        geometry = read(pack, relative)
        model = geometry["minecraft:geometry"][0]
        model["bones"] = [bone for bone in model["bones"] if bone["name"] not in old_bones]
        model["bones"].extend(native_geometry)
        helper.write_json(INCREMENT / "pack" / PREFIX / relative, geometry)


def write_animations(helper, pack, gun, rig, origin, old_bones, rest):
    relative = f"animations/{gun}.animation.json"
    original = read(pack, relative)
    for name, animation in original["animations"].items():
        channels = animation["bones"]
        source_clip = helper.POSE_NAMES.get(name)
        if source_clip is not None and name != "static_idle":
            stamps = animation_stamps(channels["WeaponAnchor"])
            clip, loop = source_clip
            frames = [native_pose(helper, rig, clip, float(time), origin) for time in stamps]
            blending = name == "shoot" or name in helper.MOVEMENT_NAMES
            for bone, (rotation, pivot, idle_length) in rest.items():
                movement = [(frame[bone][1] - pivot) * helper.BEDROCK_POSITION for frame in frames]
                rotations = helper.angles([rotation.T @ frame[bone][0] for frame in frames])
                scales = [[1, frame[bone][2] / (idle_length if blending else 1), 1] for frame in frames]
                if loop:
                    movement[-1] = movement[0]
                    scales[-1] = scales[0]
                    rotations[-1] = rotations[0] + 360 * np.round((rotations[-2] - rotations[0]) / 360)
                channels[bone] = {"position": helper.keys(stamps, movement), "rotation": helper.keys(stamps, rotations),
                                  "scale": helper.keys(stamps, scales)}
        else:
            for bone, (_, _, length) in rest.items():
                position = {"0.0": [0, 0, 0], "0.25": [0, 10, 0]} if name == "put_away" else [0, 0, 0]
                scale = length if name in ("static_idle", "put_away") else 1
                channels[bone] = {"position": position, "rotation": [0, 0, 0], "scale": [1, scale, 1]}
        for bone in old_bones:
            channels.pop(bone, None)
    helper.write_json(INCREMENT / "pack" / PREFIX / relative, original)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", type=Path, default=BASELINE)
    args = parser.parse_args()
    helper = visual_helpers()
    with ZipFile(args.baseline) as pack:
        for gun in helper.GUNS:
            source = helper.SOURCE / "骨骼动画" / gun
            hands = helper.Rig(helper.Glb(source / "可导入模型_GLB" / "view" / "hand_man.glb"),
                               source / "解析动画_JSON" / "hand_man.animations.json")
            origin = hands.pose("TORSO_STAND", 0, ["WeaponAnchor"], hands)["WeaponAnchor"][:3, 3] * helper.SOURCE_UNITS_TO_BLOCKS
            rest = native_pose(helper, hands, "TORSO_STAND", 0, origin)
            old_bones = set(read(pack, f"source_arms_{gun}.json")["bones"]) | {"shield_view_arms"}
            write_variant_geometry(helper, pack, gun, old_bones, rest)
            write_animations(helper, pack, gun, hands, origin, old_bones, rest)
            print(f"{gun}: vanilla arm anchors and clips updated across four appearances")


if __name__ == "__main__":
    main()
