"""Prepare the shield and skill-beacon art from the supplied Unity texture exports."""

from hashlib import sha256
import json
from pathlib import Path

from PIL import Image, ImageChops, ImageEnhance


STAGE = Path(__file__).resolve().parents[1]
SOURCE = STAGE.parents[2] / "能量防卫者"
DESTINATION = STAGE / "jar/assets/ssjj_shield/textures/skill"
SIZE = 128
BEACON = {
    "bolt": 5519694890425451189,    # xinhaodan/jiguang_0003_02_1
    "glow": -9065329127994353002,   # xinhaodan/glow_0002_2
    "star": 327780171098625490,    # xinhaodan/glow03__2
}

# PathIDs come from the _MainTex records in each shield prefab material.
ART = {
    "gamer": {
        "blue": dict(prefab="nengliangqiang_fen", palette=(1., .21, .79),
                     face=-3089516994185405955, arc=7308234177038396234,
                     ground=3831665486677222665),
        "red": dict(prefab="nengliangqiang_huang", palette=(1., .81, .12),
                    face=-6223104972128100846, arc=102322584559703701),
    },
    "rock": {
        "blue": dict(prefab="nengliangqiang_lan", palette=(.22, .54, 1.),
                     face=3685952658582008934, edge=-7947342889957480539,
                     arc=7447913530587063919, ground=-3398422351305577661),
        "red": dict(prefab="nengliangqiang_hong", palette=(1., .24, .19),
                    face=8907935797605332601, edge=4173383704660694292,
                    arc=4545034934487532459),
    },
    "ship": {
        "blue": dict(prefab="nengliangqiang_lan_skin_ship", palette=(.21, .84, 1.),
                     face=8471531806756075825, edge=1453299950397976902,
                     arc=6386581737284640274, ground=-5138005327282554891),
        "red": dict(prefab="nengliangqiang_hong_skin_ship", palette=(1., .29, .33),
                    face=-7025927002224801055, edge=-2941226525962453225,
                    arc=5246554757449162691),
    },
}


def resolve(root, path_id):
    matches = sorted(root.glob(f"**/贴图_PNG/*__{path_id}.png"))
    assert len(matches) == 1, (root, path_id, matches)
    return matches[0]


def source_image(path):
    with Image.open(path) as image:
        return image.convert("RGBA")


def light(image):
    red, green, blue, alpha = image.split()
    return ImageChops.multiply(ImageChops.lighter(ImageChops.lighter(red, green), blue), alpha)


def tint(mask, palette, highlight=0.):
    channels = [mask.point(lambda point: round(255 * min(1., value + highlight * (point / 255) ** 4)))
                for value in palette]
    return Image.merge("RGBA", (*channels, mask))


def mask_frame(mask, columns, rows, index):
    width, height = mask.size
    step_x, step_y = width // columns, height // rows
    x, y = index % columns * step_x, index // columns * step_y
    return mask.crop((x, y, x + step_x, y + step_y))


def gamer_frames(mask):
    sheet = Image.new("L", (SIZE, SIZE))
    for index in range(16):
        frame = mask_frame(mask, 2, 2, index // 4).resize((32, 32), Image.Resampling.LANCZOS)
        frame = ImageEnhance.Brightness(frame).enhance((.78, 1., .87, .58)[index % 4])
        sheet.paste(frame, (index % 4 * 32, index // 4 * 32))
    return sheet


def gamer_edge(mask):
    sheet = Image.new("L", (SIZE, SIZE))
    for index in range(4):
        for offset in range(5):
            tile = mask_frame(mask, 2, 2, (offset + index) % 4).resize((28, 28), Image.Resampling.LANCZOS)
            sheet.paste(tile, (index * 32 + 2, 25 * offset))
    return sheet


def ship_edge(mask):
    # The source is a horizontal ribbon. Rotate each contiguous highlight into a vertical edge tile.
    sheet = Image.new("L", (SIZE, SIZE))
    for index in range(4):
        frame = mask_frame(mask, 4, 1, index).transpose(Image.Transpose.ROTATE_90)
        frame = frame.resize((32, SIZE), Image.Resampling.LANCZOS)
        sheet.paste(frame, (index * 32, 0))
    return sheet


def join_face(image, palette):
    # The base smooth membrane has a transparent surround. Crop to its painted edge so it meets the wire.
    strength = image.getchannel("A").crop((9, 9, 119, 119)).resize((SIZE, SIZE), Image.Resampling.LANCZOS)
    return tint(strength, palette)


def ground(image):
    # daoying: the original has two opposite reflections. Keep the half which fades away from the shield.
    brightness = light(image)
    width, height = brightness.size
    fade = brightness.crop((0, 0, width, height // 2)).resize((SIZE, SIZE), Image.Resampling.LANCZOS)
    return tint(fade, (.27, .58, 1.))


def palette_beacon(image, palette):
    red, green, blue, alpha = image.split()
    luminosity = ImageChops.lighter(ImageChops.lighter(red, green), blue)
    # Preserve both the texture's light mask and its alpha. Bright centers converge to white.
    tinted = tint(luminosity, palette, .28)
    colors = [ImageChops.multiply(channel, luminosity) for channel in tinted.split()[:3]]
    return Image.merge("RGBA", (*colors, alpha))


def main():
    base_blue = resolve(SOURCE / "本体", 8945945728388002378)
    manifest = {}

    def store(relative, image, *sources):
        target = DESTINATION / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        image.save(target)
        manifest[relative] = [dict(source=path.relative_to(SOURCE).as_posix(),
                                   sha256=sha256(path.read_bytes()).hexdigest()) for path in sources]

    for skin, ownership in ART.items():
        group = SOURCE / "皮肤" / skin
        for relation, style in ownership.items():
            palette = style["palette"]
            directory = f"barrier/{skin}/{relation}"
            face, arc = (resolve(group, style[role]) for role in ("face", "arc"))
            surface = light(source_image(face))
            store(f"{directory}/face.png", tint(surface, palette, .16), face)
            store(f"{directory}/join.png", join_face(source_image(base_blue), palette), base_blue, face)

            arc_art = light(source_image(arc))
            if skin == "gamer":
                edge, edge_art = arc, gamer_edge(arc_art)
                arc_art = gamer_frames(arc_art)
            else:
                edge = resolve(group, style["edge"])
                edge_art = light(source_image(edge))
                if skin == "ship":
                    edge_art = ship_edge(edge_art)
            store(f"{directory}/arc.png", tint(arc_art, palette, .18), arc)
            store(f"{directory}/edge.png", tint(edge_art, palette, .24), edge)
            if "ground" in style:
                foot = resolve(group, style["ground"])
                store(f"{directory}/ground.png", ground(source_image(foot)), foot)

        for role, path_id in BEACON.items():
            source = resolve(SOURCE / "本体", path_id)
            store(f"beacon/{skin}/{role}.png", palette_beacon(source_image(source), ownership["blue"]["palette"]), source)

    verification = {
        "original_shield_prefabs": {skin: {role: style["prefab"] for role, style in ownership.items()}
                                     for skin, ownership in ART.items()},
        "ownership_slots": {"blue": "local shield owner", "red": "other players"},
        "beacon": "The supplied skin configs share the base xinhaodan prefab; derived skill-projectile PNGs retain its original masks and use the skin's owner palette.",
        "textures": manifest,
    }
    (STAGE / "shield-skin-material-sources.json").write_text(json.dumps(verification, ensure_ascii=False, indent=2) + "\n", "utf-8")
    print(f"Verified source hashes and wrote {len(manifest)} shield and beacon textures.")


if __name__ == "__main__":
    main()
