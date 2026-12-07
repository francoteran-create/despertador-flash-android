"""Audit compressed APK contributions and write a comparison with the local 4.57 baseline."""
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


def comparison(apk):
    baseline = json.loads((ROOT / "docs/apk-baseline-4.57.json").read_text())
    current = inventory(apk)
    before, after = baseline["apk_bytes"], current["apk_bytes"]
    lines = [
        "# AURORA 4.58 SLIM · Comparativa de APK ARM64",
        "",
        f"APK local 4.57 de referencia: {before:,} bytes. APK 4.58: {after:,} bytes.",
        f"Diferencia: {after - before:+,} bytes ({(after / before - 1) * 100:+.2f} %).",
        "",
        f"SHA-256 4.57: `{baseline['sha256']}`",
        f"SHA-256 4.58: `{current['sha256']}`",
        "",
        "Cada categoría suma el tamaño comprimido de sus entradas ZIP. El archivo completo incluye alineación, firma y metadatos adicionales.",
        "",
        "| Categoría | 4.57 (bytes) | 4.58 (bytes) | Diferencia |",
        "| --- | ---: | ---: | ---: |",
    ]
    for key, old in baseline["groups"].items():
        new = current["groups"][key]
        lines.append(f"| {key} | {old:,} | {new:,} | {new - old:+,} |")
    lines.extend(["", (ROOT / "docs/optimizacion-4.58.md").read_text().strip(), ""])
    return "\n".join(lines)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--inventory", action="store_true")
    args = parser.parse_args()
    print(json.dumps(inventory(args.apk), indent=2, ensure_ascii=False) if args.inventory else comparison(args.apk))
