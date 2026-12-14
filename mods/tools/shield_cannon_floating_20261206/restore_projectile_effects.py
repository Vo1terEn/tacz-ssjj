"""Convert the original moving energy projectile prefabs, including source meshes and curves."""

import importlib.util
from hashlib import sha256
from pathlib import Path
from shutil import copyfile
import sys
import numpy as np
from PIL import Image
from scipy.spatial.transform import Rotation

STAGE = Path(__file__).resolve().parents[1]
SOURCE = STAGE.parents[2] / "能量防卫者/特效待确认_全量目录"
DEST = STAGE / "jar/assets/ssjj_shield"
DIRECTORY = "textures/entity/projectile"
GUNS = ("shield_cannon", "shield_cannon1", "shield_cannon2")
CARDS = {
    "base": (14, 37, 60),
    "gamer": (95, 116, 137),
    "rock": (160, 176, 192),
    "ship": (214, 230, 246),
}
# The effect wrappers orient the source X-axis along the movement direction.
# Map Unity centimeters and the original forward X-axis to the game's forward Z-axis.
AXIS = np.array([[0., 0., 1.], [0., 1., 0.], [1., 0., 0.]])
SPEED_PER_SECOND = 26.
sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location("source_particle", STAGE.parent / "shield_cannon_fx_20261206/scripts/build_body_effects.py")
source_particle = importlib.util.module_from_spec(spec)
spec.loader.exec_module(source_particle)
motion_spec = importlib.util.spec_from_file_location("source_motion", STAGE.parent / "shield_cannon_video_fx_20261206/scripts/restore_body_effects.py")
source_motion = importlib.util.module_from_spec(motion_spec)
motion_spec.loader.exec_module(source_motion)


def save_texture(image):
    path = SOURCE / image["image"]
    digest = sha256(path.read_bytes()).hexdigest()
    relative = f"{DIRECTORY}/{digest[:20]}.png"
    output = DEST / relative
    output.parent.mkdir(parents=True, exist_ok=True)
    copyfile(path, output)
    assert sha256(output.read_bytes()).hexdigest() == digest
    return f"ssjj_shield:{relative}", digest


def emitter_pose(transform, origin):
    rotation = Rotation.from_quat(source_particle.vector(transform["m_LocalRotation"], "xyzw"))
    scale = source_particle.vector(transform["m_LocalScale"])
    offset = AXIS @ (source_particle.vector(transform["m_LocalPosition"]) - origin)
    return AXIS @ rotation.as_matrix(), scale, offset


def particle(source, index, count, axis, scale, offset, texture, tint, mesh, rng):
    sample = source_particle.source_scalar
    interpolate = source_particle.interpolate
    fraction = index / max(count - 1, 1)
    lifetime = sample(source["lifeTime"], fraction, rng)
    birth = sample(source["startTime"], fraction, rng)
    point, direction = source_motion.motion(source, rng)
    speed = sample(source["velocity"], fraction, rng)
    start_angle = sample(source["rot"], fraction, rng)
    spin = sample(source["rotvelocity"], fraction, rng)
    size = np.array([sample(source[f"size{coordinate}"], fraction, rng) for coordinate in "XYZ"])
    if source["uniformScale_"]:
        size[:] = size[0]
    source_color = source["color"]
    color = source_particle.color(source_color["_value"])
    if source_color["colorType"] in (2, 3):
        t = rng.random()
        color = (1 - t) * source_particle.color(source_color["_color0"]) + t * source_particle.color(source_color["_color1"])
    alpha = sample(source["alpha"], fraction, rng)
    frames = []
    sprite_start = rng.integers(max(1, source["columns"] * source["rows"])) if source["randomFrame"] else 0
    for phase in np.linspace(0, 1, 65):
        age = lifetime * phase
        distance = speed * age
        if source["hasAccelerateEffector"]:
            distance += source["_accelerate"] * age * age / 2.
        center = (axis @ ((point + direction * distance) * scale) + offset) * .01
        # Source world particles remain at their emitted position while the carrier moves.
        if source["isWorldParticle"]:
            center[2] -= SPEED_PER_SECOND * age
        dimensions = size.copy()
        if source["hasSizeEffector"]:
            axes = "XXX" if source["uniformScale_"] else "XYZ"
            dimensions *= [interpolate(phase, source["_keyFrameLifeTime"], source[f"_size{coordinate}"]) for coordinate in axes]
        dimensions *= scale
        angle = start_angle + spin * age
        if mesh:
            spin_axis = np.eye(3)[source["RotateAxis"]]
            reflect = source_particle.REFLECT_X
            rotation = Rotation.from_matrix(axis @ reflect) * Rotation.from_rotvec(-reflect @ spin_axis * np.deg2rad(angle))
        else:
            dimensions = np.array([dimensions[0] * .01, dimensions[1] * .01, 1.])
            rotation = Rotation.from_euler("z", angle, degrees=True)
        rgb = color
        opacity = alpha
        if source["hasGradientColorEffector"]:
            if not source["JustAlpha"] and source["_colors"]:
                gradient = np.stack([source_particle.color(value) for value in source["_colors"]])
                rgb = [interpolate(phase, np.array(source["_colorRatios"]) / 255, values) for values in gradient.T]
            opacity *= interpolate(phase, np.array(source["_alphaRatios"]) / 255, source["_alphas"])
        uv_scale = source_particle.vector(texture["m_Scale"], "xy")
        uv_offset = source_particle.vector(texture["m_Offset"], "xy")
        if source["hasSpriteSheetEffector"]:
            rows, cols = max(source["rows"], 1), max(source["columns"], 1)
            frame = (min(int(phase * rows * cols), rows * cols - 1) + sprite_start) % (rows * cols)
            uv_scale /= (cols, rows)
            uv_offset += ((frame % cols) / cols, (frame // cols) / rows)
        if source["hasUVEffector"]:
            times = source["_uvkeyFrameLifeTime"]
            uv_offset += (interpolate(phase, times, source["_u"], 0), -interpolate(phase, times, source["_v"], 0))
        frames.append(np.r_[center, dimensions, rotation.as_quat(),
                             np.clip(np.r_[rgb, opacity] * tint, 0, 1), uv_scale, uv_offset].round(7).tolist())
    assert lifetime > 0 and birth >= 0 and np.isfinite(frames).all()
    return {"birth": birth, "life": lifetime, "frames": frames}


def convert(gun, skin, number, atlas):
    document = source_particle.read(SOURCE / f"详情/E{number:03}.json")
    pointer = source_particle.pointer
    objects = {entry["id"]: entry for entry in document["objects"]}
    transforms = {pointer(entry["data"]["m_GameObject"]): entry["data"]
                  for entry in objects.values() if entry["type"] == "Transform"}
    textures = {source["id"]: row for row in document["card"]["textures"] for source in row["sources"]}
    setups = [entry["data"] for entry in objects.values() if "ssjjpaList" in entry.get("data", {})]
    setup, = setups
    children = [objects[pointer(component)] for component in setup["ssjjpaList"]]
    # Native collision and the visible glow should share the same origin.
    # In dandao the central light is offset from the wrapper's anchor.
    center_name = {"base": "glow", "gamer": "huanrao", "rock": "xiaoshi", "ship": "xiaoshi"}[skin]
    center = next(transform for object_id, transform in transforms.items() if objects[object_id]["name"] == center_name)
    origin = source_particle.vector(center["m_LocalPosition"])
    emitters, loops, provenance = [], {}, []
    for entry in children:
        source = entry["data"]
        node = objects[pointer(source["m_GameObject"])]
        name = node["name"]
        if not source["m_Enabled"] or not node["data"]["m_IsActive"]:
            continue
        material = objects[pointer(source["mater"])]
        saved = material["data"]["m_SavedProperties"]
        texture = dict(saved["m_TexEnvs"])["_MainTex"]
        image = textures[pointer(texture["m_Texture"])]
        target, digest = save_texture(image)
        if source["hasSpriteSheetEffector"]:
            with Image.open(SOURCE / image["image"]) as data:
                grid = dict(columns=max(source["columns"], 1), rows=max(source["rows"], 1), width=data.width, height=data.height)
            assert atlas.setdefault(target, grid) == grid
        convert_axis, scale, offset = emitter_pose(transforms[node["id"]], origin)
        colors = dict(saved["m_Colors"])
        tint = 2 * source_particle.vector(colors["_TintColor"], "rgba") * source_particle.vector(colors["_DyeingColor"], "rgba")
        mesh = objects.get(pointer(source["mesh"]))
        geometry = source_particle.mesh_geometry(mesh) if source["billboardType"] == 4 and mesh and mesh["type"] == "Mesh" else None
        count = source["ParticleNumber"]
        if count < 1:
            continue
        rng = np.random.default_rng(0x20261206 ^ (entry["id"] & 0xffffffff))
        particles = [particle(source, i, count, convert_axis, scale, offset, texture, tint, geometry is not None, rng)
                     for i in range(count)]
        emitter = dict(name=name, texture=target, mode="mesh" if geometry else "billboard",
                       render="additive" if dict(saved["m_Floats"]).get("_BlendDst", 1) == 1 else "alpha",
                       duration=max(p["birth"] + p["life"] for p in particles), particles=particles)
        if geometry:
            emitter["geometry"] = geometry
        elif source["billboardType"] == 1:
            emitter["billboard_axis"] = source_particle.unit(convert_axis[:, 1]).round(7).tolist()
        emitters.append(emitter)
        if source["loop"]:
            loops[name] = {"delay": source["nextTime"], "prewarm": source["prewarm"] if not source["isWorldParticle"] else 0}
        provenance.append(dict(emitter=name, particle_id=entry["id"], mesh_id=pointer(source["mesh"]),
                               material_id=material["id"], texture_id=pointer(texture["m_Texture"]),
                               texture=image["image"], sha256=digest, output=target, count=count))
    assert len(emitters) == len(children)
    key = f"{gun}_{skin}"
    source_particle.write(DEST / f"effects/projectile/{key}.json",
                          {"schema": 1, "gun": f"ssjj_shield:{gun}", "bone": "shield_projectile", "emitters": emitters})
    print(f"{key}: E{number:03}, {len(emitters)} emitters, {sum(len(e['particles']) for e in emitters)} particles", flush=True)
    return {"card": f"E{number:03}", "prefab": document["card"]["name"], "origin_cm": origin.tolist(),
            "loops": loops, "sources": provenance}


def main():
    atlas = {}
    profiles = {f"{gun}_{skin}": convert(gun, skin, number, atlas)
                for skin, cards in CARDS.items() for gun, number in zip(GUNS, cards)}
    source_particle.write(DEST / "effects/projectile-art.json",
                          {"atlases": atlas, "loops": {key: profile["loops"] for key, profile in profiles.items()}})
    source_particle.write(STAGE / "projectile-material-sources.json", profiles)


if __name__ == "__main__":
    main()
