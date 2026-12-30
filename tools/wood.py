"""Draws the wood of the bookshelf. The pictures are made from noise, so nobody else has rights to them.

Usage: python tools/wood.py [folder for a preview]

Each picture repeats without a visible edge in both directions. It needs numpy and Pillow.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image

WIDTH, HEIGHT = 720, 1440
BOARDS = 3
OUT = Path(__file__).parent.parent / "app/src/main/res/drawable-nodpi"


def noise(rng, across, along):
    """Smooth noise that repeats at the edges, with this many waves at most in each direction."""
    fx = np.fft.fftfreq(WIDTH) * WIDTH
    fy = np.fft.fftfreq(HEIGHT) * HEIGHT
    keep = np.exp(-((fx[None, :] / across) ** 2) - (fy[:, None] / along) ** 2)
    field = np.fft.ifft2(np.fft.fft2(rng.standard_normal((HEIGHT, WIDTH))) * keep).real
    return field / field.std()


def wood(seed, dark, light, contrast, seam):
    rng = np.random.default_rng(seed)
    x = np.arange(WIDTH)[None, :] / WIDTH
    board = (x * BOARDS).astype(int)
    # The grain runs up and down. A slow wave bends it, and it's different on every board.
    bend = noise(rng, 5, 3) * 0.35
    shift = np.array([0.0, 0.37, 0.71])[board] * 9
    rings = np.sin(2 * np.pi * (x * 21 + shift) + bend * 5) * 0.5
    rings += np.sin(2 * np.pi * (x * 54 + shift) + bend * 9) * 0.22
    fibres = noise(rng, 240, 7) * 0.30 + noise(rng, 110, 3) * 0.24
    cloud = noise(rng, 6, 4) * 0.22
    tone = np.array([-0.16, 0.20, 0.02])[board]
    value = 0.5 + contrast * (rings * 0.42 + fibres + cloud + tone)
    value = np.clip(value, 0, 1)[..., None]
    picture = np.array(dark) * (1 - value) + np.array(light) * value
    # The gap between two boards, with light on the edge next to it.
    place = (x * BOARDS) % 1 * WIDTH / BOARDS
    picture = picture * (1 - seam * np.exp(-(place / 1.6) ** 2))[..., None]
    picture = picture * (1 + 0.10 * np.exp(-((place - 5) / 2.0) ** 2))[..., None]
    return Image.fromarray(np.clip(picture, 0, 255).astype(np.uint8))


# Both are far from the middle, so one colour of text can be read on all of the grain.
PICTURES = {
    "wood_natural": wood(3, (186, 135, 84), (222, 178, 126), 0.55, 0.45),
    "wood_black": wood(8, (22, 19, 17), (52, 46, 41), 0.55, 0.65),
}

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name, picture in PICTURES.items():
        file = OUT / f"{name}.webp"
        picture.save(file, "WEBP", quality=72, method=6)
        grey = np.asarray(picture.convert("L"))
        print(name, file.stat().st_size // 1024, "KB, brightness", np.percentile(grey, [1, 50, 99]))
        if len(sys.argv) > 1:
            sheet = Image.new("RGB", (WIDTH * 3 // 2, HEIGHT))
            sheet.paste(picture, (0, 0))
            sheet.paste(picture, (WIDTH, 0))
            sheet.save(Path(sys.argv[1]) / f"{name}.png")
