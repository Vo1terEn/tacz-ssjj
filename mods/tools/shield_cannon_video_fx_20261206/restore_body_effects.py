"""Restore Shield Cannon's original source particle geometry, axes and looping trails."""
from hashlib import sha256
from pathlib import Path
import importlib.util
import json
import shutil

import numpy as np
from PIL import Image
from scipy.spatial.transform import Rotation

SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
PACK = SOURCE / "pack/assets/ssjj_shield"
spec = importlib.util.spec_from_file_location("original", SOURCE.parent / "shield_cannon_fx_20261206/scripts/build_body_effects.py")
original = importlib.util.module_from_spec(spec)
spec.loader.exec_module(original)
ATLAS = {}
SOURCES = {}


def motion(source, rng):
    shape = source["shape"]
    kind = shape["shapeType"]
    point = np.zeros(3)
    direction = np.zeros(3)
    # RandomOnBorn controls rerandomization on subsequent lives. The first
    # birth always samples its configured shape, including Starship's shell
    # of 35 fixed-seed orbiting crystals (RandomOnBorn=0).
    if kind == 0:
        low, high = original.vector(shape["_rectFrom"]), original.vector(shape["_rectTo"])
        point = rng.uniform(np.minimum(low, high), np.maximum(low, high))
        direction = point - (low + high) * .5
    elif kind == 1:
        # These source cones are oriented along Y. Non-volume emitters spawn
        # on the nozzle disk.
        angle = rng.uniform(0, np.pi * 2)
        radial = np.array([np.cos(angle), 0., np.sin(angle)])
        inner = shape["_radiusSmall"]
        outer = max(inner, shape["_radius"], shape["_radiusBig"])
        radius = outer if shape["_shell"] else np.sqrt(rng.uniform(inner * inner, outer * outer))
        point = radial * radius
        if shape["_volum"]:
            point[1] = rng.uniform(0, shape["_length"])
        direction = radial * shape["sinAngle"] + np.array([0., shape["cosAngle"], 0.])
    elif kind == 2:
        point[1] = shape["_height"]
        direction[1] = 1.
    elif kind == 3:
        radius = max(shape["_radius"], shape["_radiusBig"])
        if radius > 0:
            direction = original.unit(rng.normal(size=3))
            point = direction * radius * (1 if shape["_shell"] else np.cbrt(rng.random()))
    if not source["directionByShape"]:
        direction = original.vector(source["direction"]["value"])
    return point, original.unit(direction)


def particle(source, index, count, convert, scale, offset, texture, tint, mesh, axial, name, rng):
    fraction = index / max(count - 1, 1)
    lifetime = original.source_scalar(source["lifeTime"], fraction, rng)
    birth = original.source_scalar(source["startTime"], fraction, rng)
    point, direction = motion(source, rng)
    speed = original.source_scalar(source["velocity"], fraction, rng)
    start_angle = original.source_scalar(source["rot"], fraction, rng)
    spin = original.source_scalar(source["rotvelocity"], fraction, rng)
    size = np.array([original.source_scalar(source[f"size{axis}"], fraction, rng) for axis in "XYZ"])
    if source["uniformScale_"]:
        size[:] = size[0]
    source_color = source["color"]
    base_color = original.color(source_color["_value"])
    # Type 3 uses the two endpoints, just as type 2 does. In particular the
    # original Starship floating crystal particles must not become black.
    if source_color["colorType"] in (2, 3):
        mix = rng.random()
        base_color = original.color(source_color["_color0"]) * (1 - mix) + original.color(source_color["_color1"]) * mix
    base_alpha = original.source_scalar(source["alpha"], fraction, rng)
    frames = []
    for progress in np.linspace(0, 1, 65):
        age = lifetime * progress
        center = (convert @ ((point + direction * speed * age) * scale) + offset) * .01
        frame_size = size.copy()
        if source["hasSizeEffector"]:
            axes = "XXX" if source["uniformScale_"] else "XYZ"
            frame_size *= [original.interpolate(progress, source["_keyFrameLifeTime"], source[f"_size{axis}"]) for axis in axes]
        frame_size *= scale
        angle = start_angle + spin * age
        if mesh:
            axis = np.eye(3)[source["RotateAxis"]]
            rotation = Rotation.from_matrix(convert @ original.REFLECT_X) * Rotation.from_rotvec(-original.REFLECT_X @ axis * np.deg2rad(angle))
            if name == "tuowei":
                # Measured from the original source-mesh gold rear nozzle:
                # the embedded emitter is at -.102 m, the exposed circular
                # nozzle is -.11969 m. Keep the bright end outside that face.
                center[:] = [-.1205, 0., .0246] + convert[:, 1] * .0005
                frame_size[1] = min(frame_size[1], 35.)
        else:
            frame_size = np.array([frame_size[0] * .01, frame_size[1] * .01, 1.])
            # The source Y-axis rotation spins about the trail axis. Applying
            # that angle as an in-plane Z rotation in Minecraft swings the
            # tail sideways/upward, away from the back of the weapon.
            rotation = Rotation.from_euler("z", 0 if axial else angle, degrees=True)
            if name.startswith("glow_w"):
                center += convert[:, 1] * frame_size[1] * .12
            elif name == "shandian":
                # The original ship electric particles emerge on the
                # cylinder and outer side covers. Prevent the flat source
                # sprites from being buried inside the opaque TaCZ mesh.
                if index % 3 != 2:
                    center[2] = max(center[2], .063 + .003 * np.sin(progress * np.pi))
                else:
                    side = -1 if (index // 3) % 2 else 1
                    center[1] = side * max(abs(center[1]), .079)
            elif name in ("shandian_duplicate_2", "shandian_duplicate_3"):
                center[2] += .012
        rgb, opacity = base_color, base_alpha
        if source["hasGradientColorEffector"]:
            if not source["JustAlpha"] and source["_colors"]:
                colors = np.stack([original.color(value) for value in source["_colors"]])
                rgb = [original.interpolate(progress, np.array(source["_colorRatios"]) / 255, row) for row in colors.T]
            opacity *= original.interpolate(progress, np.array(source["_alphaRatios"]) / 255, source["_alphas"])
        uv_scale = original.vector(texture["m_Scale"], "xy")
        uv_offset = original.vector(texture["m_Offset"], "xy")
        if source["hasSpriteSheetEffector"]:
            rows, columns = max(source["rows"], 1), max(source["columns"], 1)
            frame = min(int(progress * rows * columns), rows * columns - 1)
            uv_scale /= (columns, rows)
            uv_offset += ((frame % columns) / columns, (frame // columns) / rows)
        if source["hasUVEffector"]:
            times = source["_uvkeyFrameLifeTime"]
            uv_offset += (original.interpolate(progress, times, source["_u"], 0),
                          -original.interpolate(progress, times, source["_v"], 0))
        # The additive source multiplies color/alpha by its material tint.
        rgba = np.clip(np.r_[rgb, opacity] * tint, 0, 1)
        frames.append(np.r_[center, frame_size, rotation.as_quat(), rgba, uv_scale, uv_offset].round(7).tolist())
    assert lifetime > 0 and birth >= 0 and np.isfinite(frames).all()
    return {"birth": birth, "life": lifetime, "frames": frames}


def tail_geometry():
    """Two crossed source-sprite quads with the visible original atlas area.

    Each source tile's lower half is completely transparent. Its luminous
    tip ends at v=.45, so copying the full tile and using its center as the
    anchor buries the useful part behind the camera or inside the nozzle.
    """
    return {
        "positions": [
            [-.005, 0, 0], [.005, 0, 0], [.005, .006, 0], [-.005, .006, 0],
            [0, 0, -.005], [0, 0, .005], [0, .006, .005], [0, .006, -.005],
        ],
        "uv": [[0, .45], [1, .45], [1, 0], [0, 0]] * 2,
        "triangles": [[0, 1, 2], [0, 2, 3], [4, 5, 6], [4, 6, 7]],
    }


def profile(gun, key, number):
    document = original.read(original.SOURCE / f"详情/E{number:03}.json")
    objects = {item["id"]: item for item in document["objects"]}
    pointer = original.pointer
    transforms = {pointer(row["data"]["m_GameObject"]): row["data"] for row in document["objects"] if row["type"] == "Transform"}
    textures = {row["id"]: info for info in document["card"]["textures"] for row in info["sources"]}
    root = document["card"]["occurrences"][0]["id"]
    setup, = (item["data"] for item in document["objects"] if "ssjjpaList" in item.get("data", {})
              and pointer(item["data"]["m_GameObject"]) == root)
    emitters = []
    for component in setup["ssjjpaList"]:
        entry = objects[pointer(component)]
        source = entry["data"]
        node = pointer(source["m_GameObject"])
        name = objects[node]["name"]
        if not (source["m_Enabled"] and objects[node]["data"]["m_IsActive"]):
            continue
        convert, scale, offset = original.emitter_pose(transforms[node])
        material = objects[pointer(source["mater"])]["data"]["m_SavedProperties"]
        texture = dict(material["m_TexEnvs"])["_MainTex"]
        image = textures[pointer(texture["m_Texture"])]
        texture_name = f'{image["sha256"][:20]}.png'
        relative = f"textures/effects/body/{texture_name}"
        out = PACK / relative
        out.parent.mkdir(parents=True, exist_ok=True)
        # Preserve the original source texture and alpha instead of dimming it
        # by an extra matte/luminance cutoff. Every image is from the provided
        # source asset archive and is verified against its source digest.
        shutil.copyfile(original.SOURCE / image["image"], out)
        SOURCES[relative] = {
            "source": str((original.SOURCE / image["image"]).relative_to(ROOT).as_posix()),
            "asset_hash": image["sha256"],
            "png_sha256": sha256(out.read_bytes()).hexdigest(),
        }
        if source["hasSpriteSheetEffector"]:
            with Image.open(out) as im:
                layout = {"columns": max(source["columns"], 1), "rows": max(source["rows"], 1), "width": im.width, "height": im.height}
                assert ATLAS.setdefault(relative, layout) == layout
        colors = dict(material["m_Colors"])
        tint = 2 * original.vector(colors["_TintColor"], "rgba") * original.vector(colors["_DyeingColor"], "rgba")
        mesh = objects.get(pointer(source["mesh"]))
        # Type 1 also has explicit source meshes for Base and Rock electrical
        # bridges. The original 1.23 m source quad scaled by its tiny particle
        # size produces ~0.02 m arcs; a 1 cm fallback sprite erased them.
        geometry = original.mesh_geometry(mesh) if mesh and mesh["type"] == "Mesh" and source["billboardType"] in (1, 4) else None
        if name == "tuowei":
            geometry = tail_geometry()
        mode = "mesh" if geometry else "billboard"
        count = source["ParticleNumber"]
        if count < 1:
            continue
        axial = geometry is None and (source["billboardType"] == 1 or name.startswith("glow_w"))
        rng = np.random.default_rng(0x20261206 ^ (entry["id"] & 0xffffffff))
        particles = [particle(source, i, count, convert, scale, offset, texture, tint, geometry is not None, axial, name, rng)
                     for i in range(count)]
        duration = max(row["birth"] + row["life"] for row in particles)
        # The short tail lifetime is repeated by the original looping emitter.
        # Stagger the ten source sprites over a single long-running interval
        # to preserve the continuous purple tip in all idle video frames.
        if name == "tuowei":
            duration = max(row["life"] for row in particles) * 2
            for i, row in enumerate(particles):
                row["birth"] = i * duration / count
        if name == "shandian" and key.endswith("_ship"):
            duration = max(row["life"] for row in particles) * 1.4
            for i, row in enumerate(particles):
                row["birth"] = i * duration / count
        emitter = {"name": name, "texture": f"ssjj_shield:{relative}", "mode": mode,
                   "render": "additive" if dict(material["m_Floats"]).get("_BlendDst", 1) == 1 else "alpha",
                   "duration": duration, "particles": particles}
        if geometry:
            emitter["geometry"] = geometry
        elif axial:
            emitter["billboard_axis"] = original.unit(convert[:, 1]).round(7).tolist()
        emitters.append(emitter)
    assert emitters
    original.write(PACK / f"effects/body/{key}.json", {"schema": 1, "gun": f"ssjj_shield:{gun}", "bone": "WeaponAnchor", "emitters": emitters})
    print(key, f"E{number:03}", len(emitters), "emitters", sum(len(e["particles"]) for e in emitters), "particles")


def main():
    for skin, cards in original.CARDS.items():
        for gun, card in zip(original.GUNS, cards):
            profile(gun, f"{gun}_{skin}" if skin else gun, card)
    original.write(PACK / "effects/body-atlases.json", ATLAS)
    original.write(SOURCE / "body-material-sources.json", SOURCES)


if __name__ == "__main__":
    main()
