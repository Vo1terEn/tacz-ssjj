"""Convert original shield prefab meshes, particles and textures to the shared runtime format."""

from hashlib import sha256
import importlib.util
from pathlib import Path
from shutil import copyfile
import sys

import numpy as np
from PIL import Image
from scipy.spatial.transform import Rotation


STAGE = Path(__file__).resolve().parents[1]
SOURCE = STAGE.parents[2] / "能量防卫者/特效待确认_全量目录"
DEST = STAGE / "jar/assets/ssjj_shield"
DIRECTORY = "textures/skill/source_barrier"
CARDS = {"base": (58, 59), "gamer": (133, 132), "ship": (243, 242), "rock": (189, 188)}
AXIS = np.array([[0., 0., 1.], [0., 1., 0.], [1., 0., 0.]])
sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location("body", STAGE.parent / "shield_cannon_fx_20261206/scripts/build_body_effects.py")
body = importlib.util.module_from_spec(spec)
spec.loader.exec_module(body)

QUAD = {
    # Unity's built-in unit Quad (PathID 10210) is in the source XY plane.
    # The shared mesh representation reflects X and uses centimetres.
    "positions": [[.005, -.005, 0], [-.005, -.005, 0], [-.005, .005, 0], [.005, .005, 0]],
    "uv": [[0, 1], [1, 1], [1, 0], [0, 0]],
    "triangles": [[0, 2, 1], [0, 3, 2]],
}


def save_texture(image):
    name = image["sha256"][:20] + ".png"
    dest = DEST / DIRECTORY / name
    dest.parent.mkdir(parents=True, exist_ok=True)
    path = SOURCE / image["image"]
    copyfile(path, dest)
    assert sha256(path.read_bytes()).hexdigest() == sha256(dest.read_bytes()).hexdigest()
    return f"ssjj_shield:{DIRECTORY}/{name}"


def emitter_pose(transform, skin):
    rotation = Rotation.from_quat(body.vector(transform["m_LocalRotation"], "xyzw")).as_matrix()
    scale = body.vector(transform["m_LocalScale"])
    offset = AXIS @ body.vector(transform["m_LocalPosition"])
    # The source's shield plane is YZ. Remove its small offset from the scene's collision plane.
    offset[2] += 7.6 if skin == "base" else 0. if skin == "rock" else 14.7
    return AXIS @ rotation, scale, offset


def convert(skin, relation, number, atlases):
    doc = body.read(SOURCE / f"详情/E{number:03}.json")
    objects = {row["id"]: row for row in doc["objects"]}
    transforms = {body.pointer(row["data"]["m_GameObject"]): row["data"]
                  for row in doc["objects"] if row["type"] == "Transform"}
    textures = {row["id"]: info for info in doc["card"]["textures"] for row in info["sources"]}
    setup, = (row["data"] for row in doc["objects"] if "ssjjpaList" in row.get("data", {}))
    profile = f"{skin}_{relation}"
    emitters = []
    sources = []
    loops = {}
    ground = None
    for component in setup["ssjjpaList"]:
        entry = objects[body.pointer(component)]
        source = entry["data"]
        node = body.pointer(source["m_GameObject"])
        name = objects[node]["name"]
        if not (source["m_Enabled"] and objects[node]["data"]["m_IsActive"]):
            continue
        material = objects[body.pointer(source["mater"])]["data"]["m_SavedProperties"]
        texture = dict(material["m_TexEnvs"])["_MainTex"]
        image = textures[body.pointer(texture["m_Texture"])]
        target = save_texture(image)
        transform = transforms[node]
        convert_axis, scale, offset = emitter_pose(transform, skin)
        record = {"emitter": name, "texture": image["image"], "sha256": sha256((SOURCE / image["image"]).read_bytes()).hexdigest(),
                  "particle_id": entry["id"], "mesh_id": body.pointer(source["mesh"]),
                  "count": source["ParticleNumber"], "loop": source["loop"], "nextTime": source["nextTime"]}
        sources.append(record)
        # Ground reflection follows the actual Minecraft block surfaces. Preserve the original
        # image and alpha curve without drawing the Unity plane through terrain.
        if abs(transform["m_LocalPosition"]["x"]) > 100 and transform["m_LocalPosition"]["y"] < 10:
            ground = target
            continue
        if source["hasSpriteSheetEffector"]:
            columns, rows = max(source["columns"], 1), max(source["rows"], 1)
            with Image.open(SOURCE / image["image"]) as art:
                atlas = dict(columns=columns, rows=rows, width=art.width, height=art.height)
            if target in atlases:
                assert atlases[target] == atlas
            atlases[target] = atlas
        colors = dict(material["m_Colors"])
        tint = 2 * body.vector(colors["_TintColor"], "rgba") * body.vector(colors["_DyeingColor"], "rgba")
        mesh = objects.get(body.pointer(source["mesh"]))
        geometry = None
        if source["billboardType"] in (1, 4) and mesh and mesh["type"] == "Mesh":
            geometry = body.mesh_geometry(mesh)
        elif source["billboardType"] == 4 and body.pointer(source["mesh"]) == 10210:
            geometry = QUAD
        mode = "mesh" if geometry else "billboard"
        count = source["ParticleNumber"]
        if count < 1:
            continue
        rng = np.random.default_rng(0x20261206 ^ (entry["id"] & 0xffffffff))
        particles = [body.particle(source, i, count, convert_axis, scale, offset, texture, tint, mode, rng)
                     for i in range(count)]
        billboard_axis = None
        if geometry and source["billboardType"] == 1:
            # Cylindrical billboards (Rock lightning) must rotate about the original
            # long axis toward the camera. Preserve the original mesh's dimensions
            # and shift its anchor from the end of the lightning to its centre.
            bounds = np.asarray(geometry["positions"])
            extent = np.ptp(bounds, axis=0)
            center_y = (bounds[:, 1].max() + bounds[:, 1].min()) / 2
            billboard_axis = body.unit(convert_axis[:, 1])
            for item in particles:
                for frame in item["frames"]:
                    center = np.asarray(frame[:3]) + billboard_axis * (center_y * frame[4])
                    frame[:3] = center.round(7).tolist()
                    # X is the narrow emitter/depth scale (.1). The camera-facing
                    # transverse width uses Z, like the original billboard branch.
                    frame[3:6] = [round(float(extent[0] * frame[5]), 7),
                                  round(float(extent[1] * frame[4]), 7), 1.]
                    frame[6:10] = [0., 0., 0., 1.]
            geometry = None
            mode = "billboard"
        # Original single-emitter loop starts about 0.01 seconds after deployment; omit that
        # gap on repeats so the perimeter never has a full frame with no light.
        if count == 1 and particles[0]["birth"] < .04:
            particles[0]["birth"] = 0.
        duration = max(row["birth"] + row["life"] for row in particles)
        if source["loop"]:
            loops[name] = source["nextTime"]
        emitter = dict(name=name, texture=target, mode=mode,
                       render="additive" if dict(material["m_Floats"]).get("_BlendDst", 1) == 1 else "alpha",
                       duration=duration, particles=particles)
        if geometry:
            emitter["geometry"] = geometry
        elif source["billboardType"] == 1:
            axis = billboard_axis if billboard_axis is not None else body.unit(convert_axis[:, 1])
            emitter["billboard_axis"] = axis.round(7).tolist()
        emitters.append(emitter)
    assert ground and emitters
    body.write(DEST / f"effects/barrier/{profile}.json",
               {"schema": 1, "gun": f"ssjj_shield:{profile}", "bone": "shield_barrier", "emitters": emitters})
    print(f"{profile}: {len(emitters)} emitters, {sum(len(e['particles']) for e in emitters)} particles, E{number:03}")
    return {"card": f"E{number:03}", "ground": ground, "loops": loops, "sources": sources}


def main():
    atlases = {}
    profiles = {f"{skin}_{relation}": convert(skin, relation, number, atlases)
                for skin, pair in CARDS.items() for relation, number in zip(("friendly", "foreign"), pair)}
    body.write(DEST / "effects/barrier-art.json", {
        "atlases": atlases, "grounds": {k: v["ground"] for k, v in profiles.items()},
        "loops": {k: v["loops"] for k, v in profiles.items()},
    })
    body.write(STAGE / "barrier-material-sources.json", profiles)


if __name__ == "__main__":
    main()
