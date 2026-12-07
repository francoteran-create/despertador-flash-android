"""Import the approved square artwork and generate Android's small launcher raster."""
import argparse
import hashlib
import json
from pathlib import Path

from PIL import Image, ImageOps

ROOT = Path(__file__).resolve().parents[1]


def digest(data):
    return hashlib.sha256(data).hexdigest()


def import_logo(source):
    with Image.open(source) as file:
        image = ImageOps.exif_transpose(file)
        image = image.convert("RGBA" if "A" in image.getbands() or "transparency" in image.info else "RGB")
        if image.width != image.height or image.width < 512:
            raise ValueError("Se necesita el arte cuadrado original, de al menos 512 × 512.")
        profile = file.info.get("icc_profile")
    neon = ROOT / "app/src/main/assets/neon"
    logo = neon / "interfaz/logo_bim_bam.webp"
    launcher = ROOT / "app/src/main/res/mipmap-xxxhdpi/bim_bam_icon.webp"
    logo.parent.mkdir(parents=True, exist_ok=True)
    launcher.parent.mkdir(parents=True, exist_ok=True)
    options = {"lossless": True, "method": 6, "exact": True}
    if profile:
        options["icc_profile"] = profile
    image.save(logo, **options)
    with Image.open(logo) as encoded:
        pixels = image.tobytes()
        if encoded.size != image.size or encoded.convert(image.mode).tobytes() != pixels:
            raise ValueError("La optimización cambió los píxeles del logo aprobado.")
    image.resize((192, 192), Image.Resampling.LANCZOS).save(launcher, **options)
    evidence = {
        "source_sha256": digest(source.read_bytes()),
        "pixels_sha256": digest(pixels),
        "width": image.width,
        "height": image.height,
        "asset_sha256": digest(logo.read_bytes()),
        "launcher_sha256": digest(launcher.read_bytes()),
    }
    (ROOT / "config/branding-assets.json").write_text(json.dumps(evidence, indent=2) + "\n")
    config = ROOT / "config/branding.properties"
    sizes = {"logoWidth": image.width, "logoHeight": image.height}
    config.write_text("\n".join(
        f"{key}={sizes[key]}" if key in sizes else line
        for line in config.read_text().splitlines()
        for key in (line.partition("=")[0],)
    ) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    args = parser.parse_args()
    import_logo(args.source)
