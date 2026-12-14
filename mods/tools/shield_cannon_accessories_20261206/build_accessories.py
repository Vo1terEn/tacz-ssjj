"""Produce the two Energy Defender attachment overlays from the paired gunpack."""

import argparse
import io
import json
from pathlib import Path
from zipfile import ZipFile

from PIL import Image, ImageChops, ImageDraw


SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
BASE = ROOT / "work/shield_cannon_skill_20261206/SSJJRPG-1.1.53-shield-cannon-skill-gunpack.zip"
NS = "ssjj_shield"
ASSETS = f"assets/{NS}"
DATA = f"data/{NS}"
STONE = "ultimate_upgrade_stone"
MUZZLE = "shield_muzzle"


def save_json(relative, value):
    path = SOURCE / "pack" / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def attachment(base, key, slot_type, sort):
    translation = f"attachment.{NS}.{key}"
    save_json(f"{DATA}/index/attachments/{key}.json", {
        "name": f"{translation}.name",
        "tooltip": f"{translation}.desc",
        "display": f"{NS}:{key}_display",
        "data": f"{NS}:{key}_data",
        "type": slot_type,
        "sort": sort,
    })
    save_json(f"{DATA}/data/attachments/{key}_data.json", {"weight": 0})
    icon = f"{NS}:attachment/slot/{key}"
    save_json(f"{ASSETS}/display/attachments/{key}_display.json", {
        "model": f"{NS}:attachment/shield_attachment_empty_geo",
        "texture": icon,
        "slot": icon,
        "show_muzzle": True,
        "show_mount": False,
    })
    if key == STONE:
        recipe = json.loads(base.read(f"data/ssjj_dark/recipes/attachment/{STONE}.json"))
        recipe["result"]["id"] = f"{NS}:{key}"
    else:
        recipe = {
            "type": "tacz:gun_smith_table_crafting",
            "materials": [{"item": {"item": "eye_judgment_arsenal:shield_cannon_fragment"}, "count": 120}],
            "result": {"type": "attachment", "id": f"{NS}:{key}", "count": 1, "group": "ssjj_workbench:muzzle"},
        }
    save_json(f"{DATA}/recipes/attachment/{key}.json", recipe)


def build_icons(base):
    destination = SOURCE / "pack" / ASSETS / "textures/attachment/slot"
    destination.mkdir(parents=True, exist_ok=True)
    # All existing weapon ultimate stones share the exact same inventory art.
    image = base.read(f"assets/ssjj_dark/textures/attachment/slot/{STONE}.png")
    (destination / f"{STONE}.png").write_bytes(image)

    # The base-tier inventory art is a top-down render from the original weapon mesh.
    # Its front points up and left at 38 degrees. Slice across the trailing edge
    # of the front copper collar, retaining the nozzle and both front fins.
    source = Image.open(io.BytesIO(base.read(f"{ASSETS}/textures/gun/slot/shield_cannon.png"))).convert("RGBA")
    assert source.size == (256, 256)
    mask = Image.new("L", source.size)
    ImageDraw.Draw(mask).polygon([(0, 0), (192, 0), (0, 246)], fill=255)
    source.putalpha(ImageChops.multiply(source.getchannel("A"), mask))
    piece = source.crop(source.getbbox())
    factor = 228 / max(piece.size)
    piece = piece.resize((round(piece.width * factor), round(piece.height * factor)), Image.Resampling.LANCZOS)
    icon = Image.new("RGBA", (256, 256))
    icon.alpha_composite(piece, ((256 - piece.width) // 2, (256 - piece.height) // 2))
    icon.save(destination / f"{MUZZLE}.png")


def build_refit_views(base):
    # TaCZ opens a separate camera transform when an attachment slot is selected.
    # Reuse the normal refit view so these invisible accessories do not change it.
    for tier in ("", "1", "2"):
        for skin in ("", "_gamer", "_rock", "_ship"):
            path = f"{ASSETS}/geo_models/gun/shield_cannon{tier}{skin}_geo.json"
            model = json.loads(base.read(path))
            bones = model["minecraft:geometry"][0]["bones"]
            refit = next(bone for bone in bones if bone["name"] == "refit_view")
            bones.append(dict(refit, name="refit_muzzle_view"))
            if tier == "2":
                bones.append(dict(refit, name="refit_laser_view"))
            save_json(path, model)


def build(base):
    empty_geometry = json.loads(base.read("assets/ssjj_dark/geo_models/attachment/dark_ultimate_stone_empty_geo.json"))
    empty_geometry["minecraft:geometry"][0]["description"]["identifier"] = "geometry.shield_attachment_empty"
    save_json(f"{ASSETS}/geo_models/attachment/shield_attachment_empty_geo.json", empty_geometry)
    attachment(base, STONE, "laser", 196)
    attachment(base, MUZZLE, "muzzle", 164)
    build_icons(base)
    build_refit_views(base)

    for tier in ("", "1", "2"):
        gun = f"shield_cannon{tier}"
        data_path = f"{DATA}/data/guns/{gun}_data.json"
        allowed_path = f"{DATA}/tacz_tags/attachments/allow_attachments/{gun}.json"
        gun_data = json.loads(base.read(data_path))
        allowed = json.loads(base.read(allowed_path))
        gun_data["allow_attachment_types"].append("muzzle")
        allowed.append(f"{NS}:{MUZZLE}")
        if tier == "2":
            gun_data["allow_attachment_types"].append("laser")
            allowed.extend((f"{NS}:{STONE}", "ssjjrpg:creative_upgrade_stone"))
        save_json(data_path, gun_data)
        save_json(allowed_path, allowed)

    translations = {
        "zh_cn": {
            STONE: ("能量防卫者终极强化石", "能量防卫者贰专用。充能护盾始终保持满状态，右键发射信标不消耗充能存储数量。"),
            MUZZLE: ("能量防卫者专属枪口", "能量防卫者全阶段专用。命中目标回复子弹，备弹数量始终保持9999。"),
        },
        "en_us": {
            STONE: ("Energy Defender Ultimate Upgrade Stone", "Exclusive to Energy Defender II. Keeps shield charge fully stocked. Deploying a beacon consumes no stored charge."),
            MUZZLE: ("Energy Defender Exclusive Muzzle", "For all Energy Defender tiers. Restores ammunition on target hits and keeps reserve ammunition at 9999."),
        },
    }
    for language, items in translations.items():
        lang_path = f"{ASSETS}/lang/{language}.json"
        lang = json.loads(base.read(lang_path))
        for key, (name, desc) in items.items():
            lang[f"attachment.{NS}.{key}.name"] = name
            lang[f"attachment.{NS}.{key}.desc"] = desc
        save_json(lang_path, lang)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", type=Path, default=BASE)
    args = parser.parse_args()
    with ZipFile(args.baseline) as base:
        build(base)


if __name__ == "__main__":
    main()
