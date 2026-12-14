"""Pack the original normal-shot skins for the energy sphere renderer."""

from hashlib import sha256
import json
from pathlib import Path

from PIL import Image, ImageChops

SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
ART = ROOT / "能量防卫者"
OUTPUT = SOURCE / "jar/assets/ssjj_shield/textures/entity/shield_energy_ball.png"

# Source paths follow particleEffectConfig, effectConfig, prefab instance and _MainTex.
STYLES = (
    ("base", "本体/导出素材/shield_cannon/4799def00b", "SHIELD_CANNON_TUOWEI", "dandao",
     "glow03__2__4858876236294462523.png", "glow_0022_6__-5487862761999914222.png", (128, 128),
     "glow_2.mat", "tuowei2_6.mat"),
    ("gamer", "皮肤/gamer/导出素材/skin_shield_cannon_gamer/59a89181f2", "SHIELD_CANNON_TUOWEI_GAMER", "dandao",
     "glow_03_1__-3509491961179559896.png", "32167562_7__-6938203814753906012.png", (128, 256),
     "huanrao_1.mat", "particle_duplicate_2_7.mat"),
    ("rock", "皮肤/rock/导出素材/skin_shield_cannon_rock/a327809133", "SHIELD_CANNON_TUOWEI_NEW", "leiqiu",
     "glow11_0_1__4666281472609166566.png", "5(2)_2__8178913382229846964.png", (64, 128),
     "lizi04_1.mat", "shandianline_2.mat"),
    ("ship", "皮肤/ship/导出素材/skin_shield_cannon_ship/5ac913dacd", "SHIELD_CANNON_TUOWEI_SKIN_SHIP", "leiqiu_skin_ship",
     "glow03_2__-4240030402225377496.png", "fx_light_056a_9__4596393372817040519.png", (256, 128),
     "xiaoshi_2.mat", "lizi04_9.mat"),
)


def generate():
    atlas = Image.new("RGBA", (512, 1024))
    records = {}
    for row, style in enumerate(STYLES):
        key, source, move, prefab, glow, animation, sizes, glow_material, animation_material = style
        entries = []
        for x, file, size, material in zip((0, 256), (glow, animation), sizes, (glow_material, animation_material)):
            path = ART / source / "贴图_PNG" / file
            with Image.open(path) as original:
                if original.size != (size, size):
                    raise ValueError(f"Unexpected texture size {original.size} for {path}")
                image = original.convert("RGBA")
                sprite = key == "gamer" and x > 0
                if sprite:
                    # The original additive sprite has black RGB on opaque pixels.
                    # Preserve RGB and convert black to transparency for the stock emissive layer.
                    red, green, blue, alpha = image.split()
                    image.putalpha(ImageChops.multiply(alpha, ImageChops.lighter(red, ImageChops.lighter(green, blue))))
                atlas.paste(image, (x, row * 256))
                entries.append({"material": material, "source": path.relative_to(ROOT).as_posix(),
                                "source_sha256": sha256(path.read_bytes()).hexdigest(),
                                "atlas_rect": [x, row * 256, size, size], "brightness_alpha": sprite})
        records[key] = {"move_entity": move, "prefab": prefab, "layers": entries}
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    atlas.save(OUTPUT)
    (SOURCE / "projectile-material-sources.json").write_text(json.dumps(records, indent=2, ensure_ascii=False) + "\n",
                                                           encoding="utf-8")


if __name__ == "__main__":
    generate()
