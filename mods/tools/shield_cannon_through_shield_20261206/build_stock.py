"""Generate the Energy Defender stock and native refit resource overlay."""

import argparse
import io
import json
from pathlib import Path
from zipfile import ZipFile

from PIL import Image, ImageChops, ImageDraw


SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
BASE = ROOT / "work/shield_cannon_floating_20261206/SSJJRPG-1.1.53-shield-cannon-floating-gunpack.zip"
NS = "ssjj_shield"
ASSETS = f"assets/{NS}"
DATA = f"data/{NS}"
KEY = "shield_stock"


def write_json(relative, value):
    path = SOURCE / "pack" / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def build_icon(base):
    # The original top-view inventory render points up-left. Clip behind the
    # central rails, keeping the rear fins, housings and rear gold coils.
    source = Image.open(io.BytesIO(base.read(f"{ASSETS}/textures/gun/slot/shield_cannon.png"))).convert("RGBA")
    assert source.size == (256, 256)
    mask = Image.new("L", source.size)
    ImageDraw.Draw(mask).polygon([(256, 256), (256, 14), (66, 256)], fill=255)
    source.putalpha(ImageChops.multiply(source.getchannel("A"), mask))
    piece = source.crop(source.getbbox())
    factor = 228 / max(piece.size)
    piece = piece.resize((round(piece.width * factor), round(piece.height * factor)), Image.Resampling.LANCZOS)
    icon = Image.new("RGBA", (256, 256))
    icon.alpha_composite(piece, ((256 - piece.width) // 2, (256 - piece.height) // 2))
    path = SOURCE / "pack" / ASSETS / "textures/attachment/slot" / f"{KEY}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    icon.save(path)


def build(base):
    locale = f"attachment.{NS}.{KEY}"
    icon = f"{NS}:attachment/slot/{KEY}"
    write_json(f"{DATA}/index/attachments/{KEY}.json", {
        "name": f"{locale}.name",
        "tooltip": f"{locale}.desc",
        "display": f"{NS}:{KEY}_display",
        "data": f"{NS}:{KEY}_data",
        "type": "stock",
        "sort": 166,
    })
    write_json(f"{DATA}/data/attachments/{KEY}_data.json", {"weight": 0})
    write_json(f"{ASSETS}/display/attachments/{KEY}_display.json", {
        "model": f"{NS}:attachment/shield_attachment_empty_geo",
        "texture": icon,
        "slot": icon,
        "show_muzzle": True,
        "show_mount": False,
    })
    recipe = json.loads(base.read(f"{DATA}/recipes/attachment/shield_muzzle.json"))
    recipe["result"].update(id=f"{NS}:{KEY}", group="ssjj_workbench:stock")
    write_json(f"{DATA}/recipes/attachment/{KEY}.json", recipe)
    build_icon(base)

    translations = {
        "zh_cn": (
            "能量防卫者专属枪托",
            "能量防卫者全阶段专用。护盾持续60秒；玩家与目标的连线每穿过一面自身释放的二阶护盾，自身造成的所有伤害提高50%；来袭攻击每穿过一面自身释放的强化护盾，所受伤害降低40%。",
        ),
        "en_us": (
            "Energy Defender Exclusive Stock",
            "For all Energy Defender tiers. Shields last 60 seconds. All damage dealt gains 50% per own tier II shield between the player and target. Incoming damage is reduced by 40% per own enhanced shield between the player and attacker.",
        ),
    }
    for language, (name, description) in translations.items():
        path = f"{ASSETS}/lang/{language}.json"
        localized = json.loads(base.read(path))
        localized.update({f"{locale}.name": name, f"{locale}.desc": description})
        localized[f"gun.{NS}.shield_cannon2.desc"] = (
            "自身与目标的连线每穿过一面自身释放的二阶护盾，造成的所有伤害提高30%，可叠加。"
            if language == "zh_cn" else
            "All damage dealt gains 30% per own tier II shield between the player and target. Bonuses stack."
        )
        write_json(path, localized)

    for tier in ("", "1", "2"):
        gun = f"shield_cannon{tier}"
        path = f"{DATA}/data/guns/{gun}_data.json"
        gun_data = json.loads(base.read(path))
        gun_data["allow_attachment_types"].append("stock")
        write_json(path, gun_data)
        path = f"{DATA}/tacz_tags/attachments/allow_attachments/{gun}.json"
        allowed = json.loads(base.read(path))
        allowed.append(f"{NS}:{KEY}")
        write_json(path, allowed)
        for skin in ("", "_gamer", "_rock", "_ship"):
            path = f"{ASSETS}/geo_models/gun/{gun}{skin}_geo.json"
            model = json.loads(base.read(path))
            bones = model["minecraft:geometry"][0]["bones"]
            refit = next(bone for bone in bones if bone["name"] == "refit_view")
            bones.append(dict(refit, name="refit_stock_view"))
            write_json(path, model)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", type=Path, default=BASE)
    args = parser.parse_args()
    with ZipFile(args.baseline) as base:
        build(base)


if __name__ == "__main__":
    main()
