"""Preserve the original Shield Cannon art while stripping visible additive mattes."""

import json
from pathlib import Path
from zipfile import ZipFile

import numpy as np
from PIL import Image
from io import BytesIO


SOURCE = Path(__file__).resolve().parents[1]
ROOT = SOURCE.parents[2]
BASELINE = ROOT / "work/shield_cannon_fx_20261206/SSJJRPG-1.1.53-shield-cannon-fx-gunpack.zip"
BODY = "assets/ssjj_shield/textures/effects/body/"
PROFILES = "assets/ssjj_shield/effects/body/"
# The filled electricity textures are surface overlays. Keep the bright filaments
# without carrying the underlying plate of uniform blue, gray, or white into TaCZ.
FILAMENT_TEXTURES = ("21d13705", "335cd16c", "bfcb00fa", "4fe4ad2b", "09e5a985")


def smoothstep(value):
    value = np.clip(value, 0, 1)
    return value * value * (3 - 2 * value)


def clean_cell(cell, filament):
    rgb = cell[:, :, :3] / 255
    alpha = cell[:, :, 3].astype(float) / 255
    if filament:
        luminance = rgb @ np.array([.2126, .7152, .0722])
        source_light = luminance * alpha
        visible = source_light[source_light > .01]
        floor, peak = np.quantile(visible, [.42, .995])
        alpha *= smoothstep((source_light - floor) / max(peak - floor, .04))

    height, width = alpha.shape
    light = rgb.max(axis=2) * alpha
    edges = np.concatenate((light[0], light[-1], light[:, 0], light[:, -1]))
    # Keep fully transparent edges byte-for-byte. Only feather tiles that would
    # otherwise show a visible straight edge under the additive gun pass.
    if edges.max() > .016:
        x = np.minimum(np.arange(width), np.arange(width)[::-1])
        y = np.minimum(np.arange(height), np.arange(height)[::-1])
        fx = smoothstep(x / max(2., width * .07))
        fy = smoothstep(y / max(2., height * .07))
        alpha *= fy[:, None] * fx[None, :]
    cell[:, :, 3] = np.rint(alpha * 255).astype(np.uint8)


def main():
    with ZipFile(BASELINE) as base:
        grids = {}
        for name in base.namelist():
            if not name.startswith(PROFILES) or not name.endswith(".json"):
                continue
            for emitter in json.loads(base.read(name))["emitters"]:
                texture = emitter["texture"].split(":", 1)[1]
                uv = emitter["particles"][0]["frames"][0][14:16]
                grid = tuple(round(1 / axis) for axis in uv)
                assert grids.setdefault(texture, grid) == grid, texture

        sheets = {}
        changed = []
        for texture, (columns, rows) in grids.items():
            name = "assets/ssjj_shield/" + texture
            assert name.startswith(BODY)
            with Image.open(BytesIO(base.read(name))) as image:
                original = np.array(image.convert("RGBA"))
            pixels = original.copy()
            height, width = pixels.shape[:2]
            if columns * rows > 1:
                sheets[texture] = {"columns": columns, "rows": rows, "width": width, "height": height}
            filament = Path(name).name.startswith(FILAMENT_TEXTURES)
            for y in range(rows):
                for x in range(columns):
                    cell = pixels[round(y * height / rows):round((y + 1) * height / rows),
                                  round(x * width / columns):round((x + 1) * width / columns)]
                    clean_cell(cell, filament)
            if not np.array_equal(original, pixels):
                out = SOURCE / "pack" / name
                out.parent.mkdir(parents=True, exist_ok=True)
                Image.fromarray(pixels).save(out)
                changed.append(Path(name).name[:8])
        manifest = SOURCE / "pack/assets/ssjj_shield/effects/body-atlases.json"
        manifest.parent.mkdir(parents=True, exist_ok=True)
        manifest.write_text(json.dumps(sheets, indent=2) + "\n", "utf-8")
        assert len(grids) == 30 and len(changed) > 0
        print(f"Shield Cannon body mattes corrected: {len(changed)} textures, {len(sheets)} frame grids.")


if __name__ == "__main__":
    main()
