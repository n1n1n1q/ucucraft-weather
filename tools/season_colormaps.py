"""Draw the season colour maps from the vanilla client's grass, foliage and dry foliage maps.

    python3 tools/season_colormaps.py ~/Library/Application\\ Support/minecraft/versions/26.4/26.4.jar

Writes src/main/resources/seasons/<season>/<map>.png: the colour pack for Sodium and other modded clients, and the looks tools/season_shader.py fits the season shader to. Needs numpy and Pillow.

A colour map is indexed by biome temperature (x: hot on the left, cold on the right) and rainfall
(y). Each season repaints the temperate part of the map and fades out toward the hot edge, so
jungles and deserts keep their colours all year while forests and plains change: fresh and light
in spring, deep in summer, orange and red in autumn, dull and bare in winter. Biomes with a fixed
colour (swamps, badlands, cherry groves) and the fixed spruce and birch leaves do not use the maps.
"""
import io
import sys
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image

OUT = Path(__file__).resolve().parent.parent / 'src/main/resources/seasons'
MAPS = ('grass', 'foliage', 'dry_foliage')


def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


# Per season and map: the colour it moves toward in dry and in wet places, and how far.
PAINT = {
    'spring': {'grass': ('#93d652', '#78cb4c', .35), 'foliage': ('#86d84e', '#6cc94a', .3)},
    'summer': {'grass': ('#5fa030', '#4c9a2e', .15), 'foliage': ('#44922a', '#2f8a2a', .18)},
    'autumn': {'grass': ('#c4a85c', '#a89c54', .5), 'foliage': ('#e3a032', '#b8402a', .8), 'dry_foliage': ('#c87030', '#b05a2a', .5)},
    'winter': {'grass': ('#8e8c64', '#7d8466', .5), 'foliage': ('#7d6c56', '#6c6052', .62), 'dry_foliage': ('#62523f', '#5a4c3e', .45)},
}


def colour(hex_):
    return np.array([int(hex_[i:i + 2], 16) for i in (1, 3, 5)], float) / 255


def luma(c):
    return c[..., 0] * .299 + c[..., 1] * .587 + c[..., 2] * .114


def season(name, kind, img):
    """img: H x W x 4 floats 0..1. Returns the repainted map."""
    if kind not in PAINT[name]:
        return img
    dry, wet, amount = PAINT[name][kind]
    h, w = img.shape[:2]
    temp = 1 - np.arange(w)[None, :].repeat(h, 0) / (w - 1)      # 1 hot … 0 cold
    rain = 1 - np.arange(h)[:, None].repeat(w, 1) / (h - 1)
    # Temperate and cold land changes; the hottest edge keeps its colours all year.
    band = 1 - smoothstep(0.8, 0.97, temp)
    if name == 'autumn':
        band = band * smoothstep(0.02, 0.25, temp)                 # the far north is already bare
    target = colour(dry)[None, None, :] * (1 - rain[..., None]) + colour(wet)[None, None, :] * rain[..., None]
    # Keep most of the original brightness so shading across the map survives.
    scale = np.sqrt((luma(img[..., :3]) + 1e-3) / (luma(target) + 1e-3))[..., None]
    target = np.clip(target * scale, 0, 1)
    k = (amount * band)[..., None]
    out = img.copy()
    out[..., :3] = img[..., :3] * (1 - k) + target * k
    return out


def main(jar):
    with zipfile.ZipFile(jar) as z:
        source = {m: np.asarray(Image.open(io.BytesIO(z.read(f'assets/minecraft/textures/colormap/{m}.png'))).convert('RGBA'), float) / 255 for m in MAPS}
    for name in ('spring', 'summer', 'autumn', 'winter'):
        folder = OUT / name
        folder.mkdir(parents=True, exist_ok=True)
        for kind, img in source.items():
            out = season(name, kind, img)
            Image.fromarray((np.clip(out, 0, 1) * 255).round().astype(np.uint8), 'RGBA').save(folder / f'{kind}.png', optimize=True)
    print('wrote', OUT)


if __name__ == '__main__':
    main(sys.argv[1])
