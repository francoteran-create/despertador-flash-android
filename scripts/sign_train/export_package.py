#!/usr/bin/env python3
"""Copy the locally trained, validation-selected model into its optional Android asset package."""
import argparse
from hashlib import sha256
import json
from pathlib import Path

NOTICE = """AURORA 4.44 — paquete experimental ASL de señas aisladas
Pesos: entrenados por AURORA. No se incluyen imágenes, videos ni coordenadas de participantes.
Entrenamiento derivado de PopSign ASL v1.0, Georgia Institute of Technology y Deaf Professional Arts Network.
Fuente: https://signdata.cc.gatech.edu/view/datasets/popsign_v1_0/
Referencia: So, Sridhar, Deshpande, et al., PopSign ASL v1.0, NeurIPS 2023.
Licencia de origen y atribución de los pesos derivados: CC BY 4.0.
https://creativecommons.org/licenses/by/4.0/
Transformaciones: extracción de coordenadas, selección de secuencias, entrenamiento, conversión LiteRT y cuantización si corresponde.
Uso: vocabulario de señas aisladas. No identifica personas.
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("experiment", type=Path)
    parser.add_argument("package", type=Path)
    args = parser.parse_args()
    report = json.loads((args.experiment / "report.json").read_text())
    winner = report["chosen_by_validation"]
    architecture, dtype = winner.split("-")
    record = report["architectures"][architecture]
    weight = (args.experiment / (winner + ".tflite")).read_bytes()
    assert len(weight) == record[dtype]["bytes"] and len(weight) < 2_000_000
    manifest = {
        "schema": 1, "language": "ase", "task": "isolated-signs",
        "labels": report["labels"], "threshold": record["confidence"], "margin": record["margin"],
        "architecture": winner, "sha256": sha256(weight).hexdigest(), "license": "CC-BY-4.0",
    }
    args.package.mkdir(parents=True, exist_ok=True)
    (args.package / "model.tflite").write_bytes(weight)
    (args.package / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    (args.package / "NOTICE.txt").write_text(NOTICE)
    print(json.dumps(manifest))


if __name__ == "__main__":
    main()
