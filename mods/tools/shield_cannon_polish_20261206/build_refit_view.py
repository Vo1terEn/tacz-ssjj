"""Fit the same overhead preview to all Energy Defender displays."""

import json
import math
from pathlib import Path
from zipfile import ZipFile


SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
BASE = ROOT / "work/shield_cannon_view_20261206/SSJJRPG-1.1.53-shield-cannon-fx-view-gunpack.zip"
MODEL_DIR = "assets/ssjj_shield/geo_models/gun"


def main():
    elevation = math.radians(88)
    distance = .80
    with ZipFile(BASE) as pack:
        for tier in ("", "1", "2"):
            for skin in ("", "_gamer", "_rock", "_ship"):
                name = f"{MODEL_DIR}/shield_cannon{tier}{skin}_geo.json"
                model = json.loads(pack.read(name))
                bones = {bone["name"]: bone for bone in model["minecraft:geometry"][0]["bones"]}
                x, y, z = bones["ground"]["pivot"]
                # The ground anchor records the source mesh's bounds center. Bedrock Y runs down.
                bones["refit_view"]["pivot"] = [x, y - 16 * distance * math.sin(elevation),
                                                 z + 16 * distance * math.cos(elevation)]
                # Inverse view after TaCZ's Z180 flip exposes the top and points the muzzle left.
                bones["refit_view"]["rotation"] = [0, 88, 90]
                output = SOURCE / "pack" / name
                output.parent.mkdir(parents=True, exist_ok=True)
                output.write_text(json.dumps(model, ensure_ascii=False, separators=(",", ":")) + "\n", "utf-8")


if __name__ == "__main__":
    main()
