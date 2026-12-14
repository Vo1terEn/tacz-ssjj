"""Join the scrolling edges of the Shield Cannon's original body-effect textures."""

from collections import defaultdict
import importlib.util
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image


SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
ORIGINAL = ROOT / "work/shield_cannon_fx_20261206/SSJJRPG-1.1.53-shield-cannon-fx-gunpack.zip"
BASELINE = ROOT / "work/shield_cannon_view_20261206/SSJJRPG-1.1.53-shield-cannon-fx-view-gunpack.zip"
ASSETS = "assets/ssjj_shield/"

spec = importlib.util.spec_from_file_location("body_texture_tools",
    SOURCE.parent / "shield_cannon_view_20261206/scripts/clean_body_effects.py")
tools = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tools)


def load_image(pack, path):
    with Image.open(BytesIO(pack.read(path))) as image:
        return np.asarray(image.convert("RGBA"), dtype=float) / 255


def join_axis(data, axis):
    edge = np.moveaxis(data, axis, 0)
    blend_width = max(3, round(len(edge) * .09))
    for i in range(blend_width):
        left, right = edge[i].copy(), edge[-i - 1].copy()
        weight = .5 * (1 - tools.smoothstep(i / (blend_width - 1)))
        edge[i] = left * (1 - weight) + right * weight
        edge[-i - 1] = right * (1 - weight) + left * weight


def repair(raw, wrap_u, wrap_v, filament):
    color = raw[:, :, :3]
    alpha = raw[:, :, 3].copy()
    if filament:
        energy = (color @ np.array([.2126, .7152, .0722])) * alpha
        floor, peak = np.quantile(energy[energy > .01], [.42, .995])
        alpha *= tools.smoothstep((energy - floor) / max(peak - floor, .04))

    height, width = alpha.shape
    if not wrap_u:
        edge = np.minimum(np.arange(width), np.arange(width)[::-1])
        alpha *= tools.smoothstep(edge / max(2., width * .07))[None, :]
    if not wrap_v:
        edge = np.minimum(np.arange(height), np.arange(height)[::-1])
        alpha *= tools.smoothstep(edge / max(2., height * .07))[:, None]

    emission = np.dstack((color * alpha[:, :, None], alpha))
    if wrap_u:
        join_axis(emission, 1)
    if wrap_v:
        join_axis(emission, 0)
    opacity = emission[:, :, 3:4]
    rgb = np.divide(emission[:, :, :3], opacity, out=np.zeros_like(color), where=opacity > 1e-8)
    return np.rint(np.clip(np.concatenate((rgb, opacity), axis=2), 0, 1) * 255).astype(np.uint8)


def scrolling_textures(pack):
    atlases = json.loads(pack.read(ASSETS + "effects/body-atlases.json"))
    directions = defaultdict(lambda: np.zeros(2, bool))
    for path in pack.namelist():
        if not (path.startswith(ASSETS + "effects/body/") and path.endswith(".json")):
            continue
        for emitter in json.loads(pack.read(path))["emitters"]:
            name = emitter["texture"].split(":", 1)[1]
            if name in atlases:
                continue
            offsets = np.array([frame[16:18] for part in emitter["particles"] for frame in part["frames"]])
            directions[name] |= np.ptp(offsets, axis=0) > .5
    return {name: tuple(axes) for name, axes in directions.items() if axes.any()}


def main():
    repaired = []
    with ZipFile(ORIGINAL) as original, ZipFile(BASELINE) as baseline:
        for name, (wrap_u, wrap_v) in sorted(scrolling_textures(baseline).items()):
            path = ASSETS + name
            old = load_image(baseline, path)
            raw = load_image(original, path)
            image = repair(raw, wrap_u, wrap_v, Path(name).name.startswith(tools.FILAMENT_TEXTURES))
            if wrap_u:
                assert np.array_equal(image[:, 0], image[:, -1]), name
            if wrap_v:
                assert np.array_equal(image[0], image[-1]), name
            old_emission = old[:, :, :3] * old[:, :, 3:4]
            mean_alpha = image[:, :, 3].mean() / 255
            assert .001 < mean_alpha < .97, (name, mean_alpha)
            repaired.append((name, int(wrap_u), int(wrap_v), float(np.max(old_emission))))
            out = SOURCE / "pack" / path
            out.parent.mkdir(parents=True, exist_ok=True)
            Image.fromarray(image).save(out)
    assert len(repaired) >= 5
    print(f"Joined scrolling texture edges for {len(repaired)} Shield Cannon body layers.")


if __name__ == "__main__":
    main()
