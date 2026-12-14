"""Import the Shield Cannon's battle body prefabs into the shared particle format."""

from base64 import b64decode
from functools import lru_cache
import gzip
import json
from pathlib import Path
from shutil import copyfile

import numpy as np
from scipy.spatial.transform import Rotation


INCREMENT = Path(__file__).resolve().parents[1]
SOURCE = INCREMENT.parents[2] / "能量防卫者/特效待确认_全量目录"
PACK = INCREMENT / "pack/assets/ssjj_shield"
GUNS = ("shield_cannon", "shield_cannon1", "shield_cannon2")
CARDS = {"": (15, 38, 61), "gamer": (97, 118, 139),
         "rock": (161, 177, 193), "ship": (215, 231, 247)}
REFLECT_X = np.diag([-1., 1., 1.])
FORMATS = {0: "<f4", 1: "<f2", 2: "u1", 3: "i1", 4: "<u2", 5: "<i2",
           6: "u1", 7: "i1", 8: "<u2", 9: "<i2", 10: "<u4", 11: "<i4"}


def read(path):
    return json.loads(path.read_text("utf-8"))


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False) + "\n", "utf-8")


def pointer(data):
    return data["m_PathID"]


def vector(data, axes="xyz"):
    return np.array([data[axis] for axis in axes], dtype=float)


def unit(value):
    norm = np.linalg.norm(value)
    return value / norm if norm > 1e-10 else np.zeros_like(value)


def color(value):
    return np.array([(value >> shift) & 255 for shift in (16, 8, 0)]) / 255


def interpolate(phase, times, values, default=1):
    return float(np.interp(phase, times, values)) if len(times) else default


def source_scalar(curve, phase, rng):
    mode = curve["oneDType"]
    if mode == 0:
        return curve["_value"]
    if mode == 1:
        anchors = curve["_anchors"]
        return curve["_maxCurveAnchorValue"] * interpolate(phase, [a["_time"] for a in anchors],
                                                            [a["_value"] for a in anchors], 0)
    if mode == 2:
        return rng.uniform(*sorted((curve["_min"], curve["_max"])))
    raise ValueError(f"Unsupported scalar mode {mode}")


@lru_cache(maxsize=None)
def bundle_objects(bundle):
    with gzip.open(SOURCE / "原始结构" / f"{bundle}.json.gz", "rt", encoding="utf-8") as stream:
        return {row["id"]: row["data"] for row in json.load(stream)["objects"] if row["type"] == "Mesh"}


def mesh_geometry(asset):
    mesh = bundle_objects(asset["bundle"])[asset["id"]]
    vertices = mesh["m_VertexData"]
    channels = vertices["m_Channels"]
    count = vertices["m_VertexCount"]
    stream = vertices["m_DataSize"]
    assert stream["encoding"] == "base64"
    raw = b64decode(stream["data"])
    strides = {}
    for entry in channels:
        width = entry["dimension"] & 15
        if width:
            stream = entry["stream"]
            size = np.dtype(FORMATS[entry["format"]]).itemsize
            strides[stream] = max(strides.get(stream, 0), entry["offset"] + width * size)
    starts = {}
    offset = 0
    for stream, stride in sorted(strides.items()):
        starts[stream] = offset = (offset + 15) // 16 * 16
        offset += count * stride

    def floats(channel):
        entry = channels[channel]
        stream = entry["stream"]
        fmt = np.dtype(FORMATS[entry["format"]])
        return np.ndarray((count, entry["dimension"] & 15), fmt, raw,
                          starts[stream] + entry["offset"], (strides[stream], fmt.itemsize)).astype(float)

    points = floats(0) @ REFLECT_X * .01
    uv = floats(4) * (1, -1) + (0, 1)
    index_format = np.dtype("<u2" if mesh["m_IndexFormat"] == 0 else "<u4")
    raw_indices = mesh["m_IndexBuffer"]
    raw_indices = b64decode(raw_indices["data"]) if isinstance(raw_indices, dict) else bytes(raw_indices)
    faces = []
    for part in mesh["m_SubMeshes"]:
        assert part["topology"] == 0
        indices = np.frombuffer(raw_indices, index_format, part["indexCount"], part["firstByte"]).astype(int)
        faces.extend((indices.reshape(-1, 3)[:, [0, 2, 1]] + part["baseVertex"]).tolist())
    assert np.min(faces) >= 0 and np.max(faces) < count
    return {"positions": points.round(7).tolist(), "uv": uv.round(7).tolist(), "triangles": faces}


def emitter_pose(transform):
    # Source EffectConfig places the prefab in weapon_particle_effect with ZXY (-90,0,180).
    # That joint and WeaponAnchor share the same local position and rotation in all three guns.
    align = Rotation.from_euler("zxy", [180, -90, 0], degrees=True).as_matrix()
    local = Rotation.from_quat(vector(transform["m_LocalRotation"], "xyzw")).as_matrix()
    convert = REFLECT_X @ align @ local
    scale = vector(transform["m_LocalScale"])
    offset = REFLECT_X @ align @ vector(transform["m_LocalPosition"])
    return convert, scale, offset


def start_motion(source, rng):
    shape = source["shape"]
    kind = shape["shapeType"]
    point = np.zeros(3)
    direction = np.zeros(3)
    if source["RandomOnBorn"] and kind == 0:
        low, high = vector(shape["_rectFrom"]), vector(shape["_rectTo"])
        point = rng.uniform(np.minimum(low, high), np.maximum(low, high))
        direction = point - (low + high) * .5
    elif source["RandomOnBorn"] and kind == 1:
        radius = max(shape["_radius"], shape["_radiusBig"]) * np.sqrt(rng.random())
        turn = rng.uniform(0, np.pi * 2)
        point = np.array([radius * np.cos(turn), radius * np.sin(turn), rng.uniform(0, shape["_length"])])
        direction = np.array([0., 0., 1.])
    elif source["RandomOnBorn"] and kind == 2:
        direction = unit(rng.normal(size=3))
        point = direction * shape["_radius"] * np.cbrt(rng.random())
    if not source["directionByShape"]:
        direction = vector(source["direction"]["value"])
    return point, unit(direction)


def particle(source, i, count, convert, scale, offset, texture, tint, mode, rng):
    fraction = i / max(count - 1, 1)
    lifetime = source_scalar(source["lifeTime"], fraction, rng)
    birth = source_scalar(source["startTime"], fraction, rng)
    point, direction = start_motion(source, rng)
    speed = source_scalar(source["velocity"], fraction, rng)
    start_angle = source_scalar(source["rot"], fraction, rng)
    spin = source_scalar(source["rotvelocity"], fraction, rng)
    size = np.array([source_scalar(source[f"size{axis}"], fraction, rng) for axis in "XYZ"])
    if source["uniformScale_"]:
        size[:] = size[0]
    custom_color = source["color"]
    base_color = color(custom_color["_value"])
    if custom_color["colorType"] == 2:
        base_color = (1 - (t := rng.random())) * color(custom_color["_color0"]) + t * color(custom_color["_color1"])
    base_alpha = source_scalar(source["alpha"], fraction, rng)
    frames = []
    for progress in np.linspace(0, 1, 25):
        age = lifetime * progress
        center = (convert @ ((point + direction * speed * age) * scale) + offset) * .01
        size_at_frame = size.copy()
        if source["hasSizeEffector"]:
            axes = "XXX" if source["uniformScale_"] else "XYZ"
            size_at_frame *= [interpolate(progress, source["_keyFrameLifeTime"], source[f"_size{axis}"]) for axis in axes]
        size_at_frame *= scale
        angle = start_angle + spin * age
        if mode == "mesh":
            axis = np.eye(3)[source["RotateAxis"]]
            rotation = Rotation.from_matrix(convert @ REFLECT_X) * Rotation.from_rotvec(-REFLECT_X @ axis * np.deg2rad(angle))
        else:
            size_at_frame = np.array([size_at_frame[2] * .01, size_at_frame[1] * .01, 1.])
            rotation = Rotation.from_euler("z", angle, degrees=True)
        rgb, opacity = base_color, base_alpha
        if source["hasGradientColorEffector"]:
            if not source["JustAlpha"] and source["_colors"]:
                colors = np.stack([color(value) for value in source["_colors"]])
                rgb = [interpolate(progress, np.array(source["_colorRatios"]) / 255, rows) for rows in colors.T]
            opacity *= interpolate(progress, np.array(source["_alphaRatios"]) / 255, source["_alphas"])
        uv_scale = vector(texture["m_Scale"], "xy")
        uv_offset = vector(texture["m_Offset"], "xy")
        if source["hasSpriteSheetEffector"]:
            rows, columns = max(source["rows"], 1), max(source["columns"], 1)
            frame = min(int(progress * rows * columns), rows * columns - 1)
            uv_scale /= (columns, rows)
            uv_offset += ((frame % columns) / columns, (frame // columns) / rows)
        if source["hasUVEffector"]:
            times = source["_uvkeyFrameLifeTime"]
            uv_offset += (interpolate(progress, times, source["_u"], 0), -interpolate(progress, times, source["_v"], 0))
        frames.append(np.r_[center, size_at_frame, rotation.as_quat(),
                            np.clip(np.r_[rgb, opacity] * tint, 0, 1), uv_scale, uv_offset].round(7).tolist())
    assert lifetime > 0 and birth >= 0 and np.isfinite(frames).all()
    return {"birth": birth, "life": lifetime, "frames": frames}


def convert_profile(gun, profile, number):
    document = read(SOURCE / f"详情/E{number:03}.json")
    objects = {row["id"]: row for row in document["objects"]}
    transforms = {pointer(row["data"]["m_GameObject"]): row["data"]
                  for row in document["objects"] if row["type"] == "Transform"}
    textures = {row["id"]: info for info in document["card"]["textures"] for row in info["sources"]}
    root = document["card"]["occurrences"][0]["id"]
    setup, = (row["data"] for row in document["objects"] if "ssjjpaList" in row.get("data", {})
              and pointer(row["data"]["m_GameObject"]) == root)
    emitters = []
    for component in setup["ssjjpaList"]:
        entry = objects[pointer(component)]
        source = entry["data"]
        node = pointer(source["m_GameObject"])
        if not (source["m_Enabled"] and objects[node]["data"]["m_IsActive"]):
            continue
        convert, scale, offset = emitter_pose(transforms[node])
        material = objects[pointer(source["mater"])]["data"]["m_SavedProperties"]
        texture = dict(material["m_TexEnvs"])["_MainTex"]
        image = textures[pointer(texture["m_Texture"])]
        name = f'{image["sha256"][:20]}.png'
        dest = PACK / "textures/effects/body" / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        copyfile(SOURCE / image["image"], dest)
        colors = dict(material["m_Colors"])
        tint = 2 * vector(colors["_TintColor"], "rgba") * vector(colors["_DyeingColor"], "rgba")
        mesh = objects.get(pointer(source["mesh"]))
        geometry = mesh_geometry(mesh) if source["billboardType"] == 4 and mesh and mesh["type"] == "Mesh" else None
        mode = "mesh" if geometry else "billboard"
        count = source["ParticleNumber"]
        if count < 1:
            continue
        rng = np.random.default_rng(0x20261206 ^ (entry["id"] & 0xffffffff))
        particles = [particle(source, i, count, convert, scale, offset, texture, tint, mode, rng) for i in range(count)]
        duration = max(row["birth"] + row["life"] for row in particles)
        emitter = {"name": objects[node]["name"], "texture": f"ssjj_shield:textures/effects/body/{name}",
                   "mode": mode, "render": "additive" if dict(material["m_Floats"]).get("_BlendDst", 1) == 1 else "alpha",
                   "duration": duration, "particles": particles}
        if geometry:
            emitter["geometry"] = geometry
        elif source["billboardType"] == 1:
            emitter["billboard_axis"] = unit(convert[:, 1]).round(7).tolist()
        emitters.append(emitter)
    assert emitters
    write(PACK / f"effects/body/{profile}.json", {"schema": 1, "gun": f"ssjj_shield:{gun}",
                                                  "bone": "WeaponAnchor", "emitters": emitters})
    print(profile, f"E{number:03}", len(emitters), "emitters", sum(len(e["particles"]) for e in emitters), "particles")


if __name__ == "__main__":
    for skin, cards in CARDS.items():
        for gun, card in zip(GUNS, cards):
            convert_profile(gun, f"{gun}_{skin}" if skin else gun, card)
