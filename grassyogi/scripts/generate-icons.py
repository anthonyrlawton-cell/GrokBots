#!/usr/bin/env python3
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
OUT_DIRS = [ROOT / "icons", ROOT / "public" / "icons"]


def draw_icon(size: int) -> Image.Image:
    img = Image.new("RGBA", (size, size), (20, 83, 45, 255))
    draw = ImageDraw.Draw(img)
    margin = int(size * 0.18)
    blade = [
        (size * 0.50, size * 0.84),
        (size * 0.50, size * 0.55),
        (size * 0.22, size * 0.22),
        (size * 0.42, size * 0.40),
        (size * 0.50, size * 0.62),
        (size * 0.54, size * 0.40),
        (size * 0.82, size * 0.20),
        (size * 0.62, size * 0.52),
        (size * 0.50, size * 0.84),
    ]
    draw.polygon(blade, fill=(134, 239, 172, 255))
    draw.rounded_rectangle((2, 2, size - 3, size - 3), radius=int(size * 0.18), outline=(20, 83, 45, 255), width=max(2, size // 64))
    _ = margin
    return img


def main() -> None:
    svg = (ROOT / "icons" / "icon.svg").read_text(encoding="utf-8")
    for folder in OUT_DIRS:
        folder.mkdir(parents=True, exist_ok=True)
        (folder / "icon.svg").write_text(svg, encoding="utf-8")
        for size in (192, 512):
            draw_icon(size).save(folder / f"icon-{size}.png", format="PNG")
    print("Wrote GrassYogi icons")


if __name__ == "__main__":
    main()
