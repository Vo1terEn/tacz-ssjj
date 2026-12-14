"""Import the three supplied Shield Cannon textures as cosmetic scope variants."""

import argparse
import csv
import importlib.util
import json
from pathlib import Path
from zipfile import ZipFile

from PIL import Image


INCREMENT = Path(__file__).resolve().parents[1]
DELIVERY = INCREMENT.parents[1]
ROOT = DELIVERY.parent
NAMESPACE = "ssjj_shield"
ASSETS = INCREMENT / "pack" / "assets" / NAMESPACE
DATA = INCREMENT / "pack" / "data" / NAMESPACE
SKINS = {"gamer": ("电玩", "Gamer"), "rock": ("摇滚", "Rock"), "ship": ("战舰", "Ship")}
BASELINE = ROOT / "work" / "shield_cannon_20261206" / "SSJJRPG-1.1.53-shield-cannon-gunpack.zip"


def load_visual_helpers():
    script = DELIVERY / "source" / "shield_cannon_20261206" / "scripts" / "visuals" / "build_visuals.py"
    spec = importlib.util.spec_from_file_location("shield_visual_helpers", script)
    helper = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(helper)
    return helper


def save(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, separators=(",", ":")) + "\n", "utf-8")


def baseline_asset(pack, path):
    return json.loads(pack.read(f"assets/{NAMESPACE}/{path}"))


def skin_atlas(source, skin):
    original_id = f"skin_shield_cannon_{skin}"
    original_path = f"assets/res/assets/weaponskin/{original_id}/{original_id}.png"
    with (source / "资源索引.csv").open(encoding="utf-8-sig") as stream:
        texture, = (
            source / row["导出文件路径"]
            for row in csv.DictReader(stream)
            if row["类型"] == "Texture2D" and row["原始资源路径"] == original_path
        )
    out = ASSETS / "textures" / "gun" / "uv" / f"skin_{skin}.png"
    out.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(texture) as image:
        assert image.size == (1024, 1024), texture
        image.convert("RGB").save(out)
    return out


def load_rig(helper, source):
    model_dir = source / "可导入模型_GLB" / "view"
    clips_dir = source / "解析动画_JSON"
    gun = helper.Glb(model_dir / "gun.glb")
    hand = helper.Glb(model_dir / "hand_man.glb")
    return gun, hand, helper.Rig(gun, clips_dir / "gun.animations.json"), helper.Rig(hand, clips_dir / "hand_man.animations.json")


def inventory_geometry(helper, source, pack, gun):
    gun_glb, hand_glb, rig, hands = load_rig(helper, source)
    parts = gun_glb.body_parts()
    assert parts == baseline_asset(pack, f"source_mesh_{gun}.json")["parts"]
    assert hand_glb.arm_mesh() == baseline_asset(pack, f"source_arms_{gun}.json")
    pose = rig.pose("TORSO_STAND", 0, [part["bone"] for part in parts], hands)
    origin = pose["WeaponAnchor"][:3, 3] * helper.SOURCE_UNITS_TO_BLOCKS
    return helper.assembled_mesh(parts, helper.native(pose, origin))


def write_gun_variant(pack, gun, skin):
    key = f"{gun}_{skin}"
    geo = baseline_asset(pack, f"geo_models/gun/{gun}_geo.json")
    geo["minecraft:geometry"][0]["description"]["identifier"] = f"geometry.{key}"
    save(ASSETS / "geo_models" / "gun" / f"{key}_geo.json", geo)
    display = baseline_asset(pack, f"display/guns/{gun}_display.json")
    display.update(
        model=f"{NAMESPACE}:gun/{key}_geo", texture=f"{NAMESPACE}:gun/uv/skin_{skin}",
        slot=f"{NAMESPACE}:gun/slot/{key}", hud=f"{NAMESPACE}:gun/hud/{key}",
    )
    save(ASSETS / "display" / "guns" / f"{key}_display.json", display)


def write_scope(skin, sort, zh, en):
    key = f"{skin}_scope"
    icon = f"{NAMESPACE}:attachment/slot/{key}"
    display = {
        "model": f"{NAMESPACE}:attachment/{key}_geo", "texture": icon, "slot": icon,
        "scope": False, "zoom": [1.0], "views": [1], "show_mount": False,
    }
    save(ASSETS / "display" / "attachments" / f"{key}_display.json", display)
    save(ASSETS / "geo_models" / "attachment" / f"{key}_geo.json", {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": f"geometry.shield_cosmetic_{key}", "texture_width": 256, "texture_height": 256,
                "visible_bounds_width": 1, "visible_bounds_height": 1, "visible_bounds_offset": [0, 0, 0],
            },
            "bones": [{"name": "root", "pivot": [0, 0, 0]}] + [
                {"name": name, "parent": "root", "pivot": [0, 0, 0]} for name in ("scope_view", "item_extract")
            ],
        }],
    })
    language = f"attachment.{NAMESPACE}.{key}"
    save(DATA / "index" / "attachments" / f"{key}.json", {
        "name": language + ".name", "tooltip": language + ".desc",
        "display": f"{NAMESPACE}:{key}_display", "data": f"{NAMESPACE}:{key}_data",
        "type": "scope", "sort": sort,
    })
    save(DATA / "data" / "attachments" / f"{key}_data.json", {})
    save(DATA / "recipes" / "attachment" / f"{key}.json", {
        "type": "tacz:gun_smith_table_crafting",
        "materials": [{"item": {"item": "eye_judgment_arsenal:shield_cannon_fragment"}, "count": 120}],
        "result": {"type": "attachment", "id": f"{NAMESPACE}:{key}", "count": 1, "group": "ssjj_workbench:scope"},
    })
    name_cn, name_en = SKINS[skin]
    zh.update({
        language + ".name": f"能量防卫者·{name_cn}皮肤瞄具",
        language + ".desc": "能量防卫者三级通用的专属外观配件，不改变武器属性。",
    })
    en.update({
        language + ".name": f"Energy Defender {name_en} Skin Optic",
        language + ".desc": "Cosmetic optic for all Energy Defender tiers. Weapon stats stay the same.",
    })


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", type=Path, default=BASELINE)
    args = parser.parse_args()
    helper = load_visual_helpers()
    render_icon = helper.load_inventory_renderer()
    zh, en = {}, {}
    with ZipFile(args.baseline) as pack:
        for sort, skin in enumerate(SKINS, start=190):
            source = helper.SOURCE.parent / "皮肤" / skin
            texture = skin_atlas(source, skin)
            write_scope(skin, sort, zh, en)
            for index, gun in enumerate(helper.GUNS):
                key = f"{gun}_{skin}"
                original = source / "骨骼动画" / f"skin_shield_cannon_{skin}" / gun
                geometry = inventory_geometry(helper, original, pack, gun)
                write_gun_variant(pack, gun, skin)
                for kind in ("slot", "hud"):
                    image, details = render_icon(geometry, texture, kind)
                    assert details["visible_pixels"] > 1000, key
                    output = ASSETS / "textures" / "gun" / kind / f"{key}.png"
                    output.parent.mkdir(parents=True, exist_ok=True)
                    image.save(output)
                    if index == 0 and kind == "slot":
                        icon = ASSETS / "textures" / "attachment" / "slot" / f"{skin}_scope.png"
                        icon.parent.mkdir(parents=True, exist_ok=True)
                        icon.write_bytes(output.read_bytes())
                print(f"{key}: shared grade rig and animation, source skin atlas, slot and HUD rendered")
    for gun in helper.GUNS:
        save(DATA / "tacz_tags" / "attachments" / "allow_attachments" / f"{gun}.json",
             [f"{NAMESPACE}:{skin}_scope" for skin in SKINS])
    save(INCREMENT / "locales" / "skins_zh_cn.json", zh)
    save(INCREMENT / "locales" / "skins_en_us.json", en)


if __name__ == "__main__":
    main()
