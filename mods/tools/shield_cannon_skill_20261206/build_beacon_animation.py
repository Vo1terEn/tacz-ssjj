"""Retarget the supplied TORSO_SKILL motion to the two upgraded Shield Cannons."""

import importlib.util
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np


STAGE = Path(__file__).resolve().parents[1]
ROOT = STAGE.parents[2]
BASELINE = ROOT / "work/shield_cannon_polish_20261206/SSJJRPG-1.1.53-shield-cannon-polish-gunpack.zip"
ASSETS = "assets/ssjj_shield"
CLIP = "TORSO_SKILL"
TARGET = "shield_beacon_launch"


def helpers():
    source = STAGE.parent / "shield_cannon_view_20261206/scripts/build_native_hands.py"
    spec = importlib.util.spec_from_file_location("shared_shield_arm_conversion", source)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module, module.visual_helpers()


def append_clip(pack, arms_tool, visuals, gun_id):
    source = visuals.SOURCE / "骨骼动画" / gun_id
    model_dir = source / "可导入模型_GLB/view"
    clip_dir = source / "解析动画_JSON"
    gun = visuals.Rig(visuals.Glb(model_dir / "gun.glb"), clip_dir / "gun.animations.json")
    hands = visuals.Rig(visuals.Glb(model_dir / "hand_man.glb"), clip_dir / "hand_man.animations.json")
    origin = gun.pose("TORSO_STAND", 0, ["WeaponAnchor"], hands)["WeaponAnchor"][:3, 3] * visuals.SOURCE_UNITS_TO_BLOCKS
    relative = f"{ASSETS}/animations/{gun_id}.animation.json"
    animation = json.loads(pack.read(relative))
    arm_names = set(arms_tool.NATIVE_HANDS.values())
    body_names = [bone for bone in animation["animations"]["static_idle"]["bones"] if bone not in arm_names]
    duration = gun.clips[CLIP][0]
    stamps = np.linspace(0, duration, round(duration * 60) + 1)
    rest = visuals.native(gun.pose("TORSO_STAND", 0, body_names, hands), origin)
    frames = [visuals.native(gun.pose(CLIP, time, body_names, hands), origin) for time in stamps]
    channels = {}
    for bone, (rotation, pivot) in rest.items():
        movement = [(frame[bone][1] - pivot) * visuals.BEDROCK_POSITION for frame in frames]
        rotations = visuals.angles([rotation.T @ frame[bone][0] for frame in frames])
        channels[bone] = {"position": visuals.keys(stamps, movement), "rotation": visuals.keys(stamps, rotations)}

    arm_origin = hands.pose("TORSO_STAND", 0, ["WeaponAnchor"], hands)["WeaponAnchor"][:3, 3] * visuals.SOURCE_UNITS_TO_BLOCKS
    rest_arms = arms_tool.native_pose(visuals, hands, "TORSO_STAND", 0, arm_origin)
    arm_frames = [arms_tool.native_pose(visuals, hands, CLIP, time, arm_origin) for time in stamps]
    for bone, (rotation, pivot, _) in rest_arms.items():
        movement = [(frame[bone][1] - pivot) * visuals.BEDROCK_POSITION for frame in arm_frames]
        rotations = visuals.angles([rotation.T @ frame[bone][0] for frame in arm_frames])
        scale = [[1, frame[bone][2], 1] for frame in arm_frames]
        channels[bone] = {"position": visuals.keys(stamps, movement), "rotation": visuals.keys(stamps, rotations),
                          "scale": visuals.keys(stamps, scale)}

    animation["animations"][TARGET] = {"loop": False, "animation_length": duration, "bones": channels}
    visuals.write_json(STAGE / "pack" / relative, animation)
    print(f"{gun_id}: imported {len(stamps)} source skill poses and retargeted native arms")


def main():
    arms_tool, visuals = helpers()
    with ZipFile(BASELINE) as baseline:
        for gun in ("shield_cannon1", "shield_cannon2"):
            append_clip(baseline, arms_tool, visuals, gun)


if __name__ == "__main__":
    main()
