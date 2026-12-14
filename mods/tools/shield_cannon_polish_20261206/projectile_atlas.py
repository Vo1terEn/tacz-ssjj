"""Build the additive projectile atlas from original Shield Cannon normal-shot textures."""

import csv
from hashlib import sha256
import json
from pathlib import Path
from xml.etree import ElementTree

from PIL import Image

SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
ART = ROOT / "能量防卫者"
ATLAS = "assets/ssjj_shield/textures/entity/shield_energy_ball.png"
STYLES = (
    ("base", "本体", "shield_cannon", "4799def00b", "SHIELD_CANNON_TUOWEI", "dandao", (
        ("glow_2.mat", 4858876236294462523, 128), ("particle4_5.mat", 2709424785665698763, 128),
        ("tuowei2_6.mat", -5487862761999914222, 128))),
    ("gamer", "皮肤/gamer", "skin_shield_cannon_gamer", "59a89181f2", "SHIELD_CANNON_TUOWEI_GAMER", "dandao", (
        ("huanrao_1.mat", -3509491961179559896, 128), ("particle_3.mat", 4075261695034017032, 256),
        ("particle_duplicate_2_7.mat", -6938203814753906012, 256))),
    ("rock", "皮肤/rock", "skin_shield_cannon_rock", "a327809133", "SHIELD_CANNON_TUOWEI_NEW", "leiqiu", (
        ("lizi04_1.mat", 4666281472609166566, 64), ("shandianwu_5.mat", 9048772890907314255, 128),
        ("shandianline_2.mat", 8178913382229846964, 128))),
    ("ship", "皮肤/ship", "skin_shield_cannon_ship", "5ac913dacd", "SHIELD_CANNON_TUOWEI_SKIN_SHIP", "leiqiu_skin_ship", (
        ("xiaoshi_2.mat", -4240030402225377496, 256), ("shandianwu_4.mat", 9006998858211779371, 256),
        ("lizi04_9.mat", 4596393372817040519, 128))),
)


def make_atlas():
    atlas = Image.new("RGBA", (1024, 1024))
    records = {}
    for row, (style, folder, gun, bundle, move_entity, prefab, layers) in enumerate(STYLES):
        asset_folder = ART / folder
        original = asset_folder / "导出素材" / gun / bundle
        xml = original / "配置与原生动画"
        movement = {node.get("effectName") for path in xml.glob("particleEffectConfig__*.xml")
                    for node in ElementTree.parse(path).getroot().findall("moveEntityEffect")
                    if node.get("moveEntityName") == move_entity}
        urls = {node.get("url") for path in xml.glob("effectConfig__*.xml")
                for node in ElementTree.parse(path).getroot().findall("EffectParticle")
                if node.get("name") in movement}
        assert urls == {f"/{prefab}.uf3d"}, (style, urls)
        with (asset_folder / "特效索引.csv").open(encoding="utf-8-sig") as index_file:
            entries = list(csv.DictReader(index_file))

        record = {"move_entity": move_entity, "prefab": prefab, "layers": []}
        scope = f"/effect/{prefab}/"
        for column, (material, path_id, size) in enumerate(layers):
            texture, = (original / "贴图_PNG").glob(f"*__{path_id}.png")
            assert any(int(entry["PathID"]) == path_id and scope + "textures/" in entry["原始路径"]
                       for entry in entries), texture
            materials = {asset_folder / entry["导出路径"] for entry in entries
                         if entry["原始路径"].endswith(scope + "materials/" + material)}
            mapped = [tex["m_Texture"]["m_PathID"] for material_file in materials
                      for name, tex in json.loads(material_file.read_text(encoding="utf-8-sig"))
                      ["m_SavedProperties"]["m_TexEnvs"] if name == "_MainTex"]
            assert path_id in mapped, (style, material, path_id)
            with Image.open(texture) as image:
                assert image.size == (size, size), texture
                atlas.paste(image.convert("RGBA"), (column * 256, row * 256))
            record["layers"].append({"material": material, "source": texture.relative_to(ROOT).as_posix(),
                                     "source_sha256": sha256(texture.read_bytes()).hexdigest(),
                                     "atlas_region": [column * 256, row * 256, size, size]})
        records[style] = record
    return atlas, records


if __name__ == "__main__":
    output = SOURCE / "jar" / ATLAS
    output.parent.mkdir(parents=True, exist_ok=True)
    atlas, records = make_atlas()
    atlas.save(output)
    (SOURCE / "projectile-material-sources.json").write_text(json.dumps(records, indent=2, ensure_ascii=False) + "\n",
                                                           encoding="utf-8")
