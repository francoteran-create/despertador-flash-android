"""Audit compressed APK contributions and compare with the previous local beta."""
from collections import defaultdict
from pathlib import Path
from zipfile import ZipFile
import argparse
import csv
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
    baseline = json.loads((ROOT / "docs/apk-baseline-4.63.json").read_text())
    current = inventory(apk)
    before, after = baseline["apk_bytes"], current["apk_bytes"]
    lines = [
        "# BIM BAM 4.63 · Comparativa de APK ARM64",
        "",
        f"APK privada 4.62 (106) de referencia: {before:,} bytes. APK 4.63: {after:,} bytes.",
        f"Diferencia: {after - before:+,} bytes ({(after / before - 1) * 100:+.2f} %).",
        "",
        f"SHA-256 4.62 (106): `{baseline['sha256']}`",
        f"SHA-256 4.63: `{current['sha256']}`",
        "",
        "Cada categoría suma el tamaño comprimido de sus entradas ZIP. El archivo completo incluye alineación, firma y metadatos adicionales.",
        "",
        "| Categoría | 4.62 (106) | 4.63 | Diferencia |",
        "| --- | ---: | ---: | ---: |",
    ]
    for key, old in baseline["groups"].items():
        new = current["groups"][key]
        lines.append(f"| {key} | {old:,} | {new:,} | {new - old:+,} |")
    if private:
        notes = ("La referencia y la entrega incluyen el MP3 privado original y las bibliotecas ARM64 comprimidas.")
    else:
        notes = (ROOT / "docs/optimizacion-4.63.md").read_text().strip()
    lines.extend(["", notes, ""])
    return "\n".join(lines)


def write_entry_comparison(path, previous, current):
    with ZipFile(previous) as old_apk, ZipFile(current) as new_apk:
        old = {entry.filename: entry for entry in old_apk.infolist()}
        new = {entry.filename: entry for entry in new_apk.infolist()}

    with path.open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream)
        writer.writerow([
            "entrada", "bytes_106", "bytes_108", "delta_bytes",
            "bytes_sin_compresion_106", "bytes_sin_compresion_108",
        ])
        for name in sorted(old.keys() | new.keys()):
            before = old.get(name)
            after = new.get(name)
            old_size = before.compress_size if before else 0
            new_size = after.compress_size if after else 0
            writer.writerow([
                name, old_size, new_size, new_size - old_size,
                before.file_size if before else 0, after.file_size if after else 0,
            ])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--inventory", action="store_true")
    args = parser.parse_args()
    print(json.dumps(inventory(args.apk), indent=2, ensure_ascii=False) if args.inventory else comparison(args.apk))
