"""Audit compressed APK contributions and compare with the previous local beta."""
from collections import defaultdict
from pathlib import Path
from zipfile import ZipFile
import argparse
import hashlib
import json

ROOT = Path(__file__).resolve().parents[1]


def inventory(path):
    groups = defaultdict(int)
    with ZipFile(path) as apk:
        for entry in apk.infolist():
            name = entry.filename
            if name.startswith("lib/"):
                group = "Bibliotecas nativas"
            elif name.endswith(".dex"):
                group = "DEX"
            elif name.startswith(("assets/sign/", "assets/gestures/")):
                group = "Modelos y paquetes visuales"
            elif name.startswith("assets/neon/"):
                group = "Arte y marca"
            elif name.startswith("assets/"):
                group = "Otros assets"
            elif name.startswith("res/") or name == "resources.arsc":
                group = "Recursos de Android"
            else:
                group = "Otros"
            groups[group] += entry.compress_size
    with path.open("rb") as stream:
        sha256 = hashlib.file_digest(stream, "sha256").hexdigest()
    return {
        "apk_bytes": path.stat().st_size,
        "sha256": sha256,
        "groups": dict(sorted(groups.items())),
    }


def comparison(apk, private=False):
    baseline = json.loads((ROOT / "docs/apk-baseline-4.61.json").read_text())
    current = inventory(apk)
    before, after = baseline["apk_bytes"], current["apk_bytes"]
    lines = [
        "# BIM BAM 4.62 · Comparativa de APK ARM64",
        "",
        f"APK local 4.61 de referencia: {before:,} bytes. APK 4.62: {after:,} bytes.",
        f"Diferencia: {after - before:+,} bytes ({(after / before - 1) * 100:+.2f} %).",
        "",
        f"SHA-256 4.61: `{baseline['sha256']}`",
        f"SHA-256 4.62: `{current['sha256']}`",
        "",
        "Cada categoría suma el tamaño comprimido de sus entradas ZIP. El archivo completo incluye alineación, firma y metadatos adicionales.",
        "",
        "| Categoría | 4.61 (bytes) | 4.62 (bytes) | Diferencia |",
        "| --- | ---: | ---: | ---: |",
    ]
    for key, old in baseline["groups"].items():
        new = current["groups"][key]
        lines.append(f"| {key} | {old:,} | {new:,} | {new - old:+,} |")
    if private:
        notes = ("La referencia es la APK pública ARM64 de 4.61. Esta medición incluye "
                 "el MP3 en la APK privada de 4.62 y los metadatos de su empaquetado.")
    else:
        notes = (ROOT / "docs/optimizacion-4.62.md").read_text().strip()
    lines.extend(["", notes, ""])
    return "\n".join(lines)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--inventory", action="store_true")
    args = parser.parse_args()
    print(json.dumps(inventory(args.apk), indent=2, ensure_ascii=False) if args.inventory else comparison(args.apk))
