#!/usr/bin/env python3
"""
Builds Android launcher icons from assets/prachir.png:
- Fallback legacy mipmaps in android_icons/mipmap-{mdpi..xxxhdpi}/ic_launcher(.png/_round.png)
- Adaptive icon foreground (drawable-nodpi/ic_launcher_foreground.webp, 432x432)
- In-app Compose bitmap drawable (drawable-nodpi/ic_prachir_logo.webp, 192x192)
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

here = Path(__file__).resolve().parent
src_path = here / "assets" / "prachir.png"
out = here / "android_icons"
nodpi_dir = here / "source" / "android" / "res" / "drawable-nodpi"

# (folder, pixel size)
DENSITIES = [
    ("mdpi", 48),
    ("hdpi", 72),
    ("xhdpi", 96),
    ("xxhdpi", 144),
    ("xxxhdpi", 192),
]

FILL_RATIO = 0.96


def load_trimmed(path: Path) -> Image.Image:
    im = Image.open(path).convert("RGBA")
    bbox = im.getbbox()
    return im.crop(bbox) if bbox else im


def square_canvas(art: Image.Image, size: int, fill_ratio: float = FILL_RATIO) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    scale = (size * fill_ratio) / max(art.size)
    w, h = max(1, round(art.size[0] * scale)), max(1, round(art.size[1] * scale))
    resized = art.resize((w, h), Image.LANCZOS)
    canvas.paste(resized, ((size - w) // 2, (size - h) // 2), resized)
    return canvas


def round_mask(im: Image.Image) -> Image.Image:
    size = im.size[0]
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    inset = max(1, round(size * 0.03))
    draw.ellipse((inset, inset, size - inset, size - inset), fill=255)
    out_im = im.copy()
    existing_alpha = out_im.getchannel("A")
    combined = Image.composite(existing_alpha, Image.new("L", (size, size), 0), mask)
    out_im.putalpha(combined)
    return out_im


def build_adaptive_foreground(art: Image.Image, size: int = 432) -> Image.Image:
    """
    Centers Prachir shield artwork inside Android's 108dp adaptive icon safe zone (scale ~0.82)
    with softly feathered outer edges so it blends seamlessly with ic_launcher_background.xml.
    """
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    scale = (size * 0.82) / max(art.size)
    w, h = max(1, round(art.size[0] * scale)), max(1, round(art.size[1] * scale))
    resized = art.resize((w, h), Image.LANCZOS)

    # Feather the outer rounded-square border of the artwork so there is zero hard seam
    feather_mask = Image.new("L", (w, h), 0)
    draw = ImageDraw.Draw(feather_mask)
    pad = max(4, round(w * 0.06))
    radius = max(12, round(w * 0.20))
    draw.rounded_rectangle((pad, pad, w - pad, h - pad), radius=radius, fill=255)
    feather_mask = feather_mask.filter(ImageFilter.GaussianBlur(radius=max(3, round(w * 0.025))))

    r, g, b, orig_a = resized.split()
    blended_a = Image.composite(orig_a, Image.new("L", (w, h), 0), feather_mask)
    resized = Image.merge("RGBA", (r, g, b, blended_a))

    canvas.paste(resized, ((size - w) // 2, (size - h) // 2), resized)
    return canvas


def main():
    art = load_trimmed(src_path)

    for folder, px in DENSITIES:
        d = out / f"mipmap-{folder}"
        d.mkdir(parents=True, exist_ok=True)
        icon = square_canvas(art, px)
        icon.save(d / "ic_launcher.png", optimize=True)
        round_icon = round_mask(icon)
        round_icon.save(d / "ic_launcher_round.png", optimize=True)

    nodpi_dir.mkdir(parents=True, exist_ok=True)
    fg = build_adaptive_foreground(art, 432)
    fg.save(nodpi_dir / "ic_launcher_foreground.webp", "WEBP", quality=92, method=6)

    logo = square_canvas(art, 192, fill_ratio=0.98)
    logo.save(nodpi_dir / "ic_prachir_logo.webp", "WEBP", quality=92, method=6)

    print(f"Generated adaptive + fallback icons in {out} and {nodpi_dir}")


if __name__ == "__main__":
    main()
