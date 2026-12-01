#!/usr/bin/env python3
"""Measure the current APK's LiteRT scores and Java policy on held-out corpus clips."""
import argparse
import csv
import json
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory

SOUNDS = {
    "alarm": {"POSIBLE ALARMA O PITIDO", "POSIBLE ALARMA DE INCENDIO"},
    "doorbell": {"POSIBLE TIMBRE DE PUERTA"},
    "door_knock": {"POSIBLES GOLPES EN UNA PUERTA"},
    "car_horn": {"POSIBLE BOCINA"},
    "dog_bark": {"POSIBLE PERRO LADRANDO"},
    "baby_cry": {"POSIBLE LLANTO"},
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("manifest", type=Path)
    args = parser.parse_args()
    with args.manifest.open(encoding="utf-8-sig") as stream:
        cases = {row["path"]: row for row in csv.DictReader(stream) if row["split"] == "test"}
    if not cases:
        parser.error("Se necesita una partición de prueba etiquetada")

    with TemporaryDirectory() as temp:
        input_path = Path(temp) / "files.tsv"
        with input_path.open("w") as stream:
            writer = csv.writer(stream, delimiter="\t")
            writer.writerow(["path", "expected"])
            for name in cases:
                writer.writerow([(args.manifest.parent / name).resolve(), cases[name]["labels"]])
        replay = subprocess.run([sys.executable, str(Path(__file__).with_name("replay.py")),
                                 str(args.model), str(input_path)], check=True, capture_output=True, text=True)
    observations = {}
    median = None
    for row in replay.stdout.splitlines():
        match = re.search(r"Mediana de inferencia en host por ventana: ([0-9.]+) ms", row)
        if match:
            median = float(match[1])
            continue
        columns = row.split("\t")
        if len(columns) != 8 or columns[2] != "15600":
            continue
        name, _, _, _, _, _, _, production = columns
        labels = {event.split("@", 1)[0] for event in production.split("|")}
        observations[Path(name).name] = {key for key, values in SOUNDS.items() if labels & values}
    if observations.keys() != cases.keys():
        raise ValueError("La repetición no cubrió todos los clips")
    counts = {label: dict(tp=0, fp=0, fn=0, tn=0) for label in SOUNDS}
    hard_negative_seconds = 0.0
    rejected_tags = 0
    simultaneous, all_detected = 0, 0
    for name, row in cases.items():
        expected = set(row["labels"].split("|")) - {""}
        actual = observations[name]
        for label in SOUNDS:
            key = ("tp" if label in expected else "fp") if label in actual else ("fn" if label in expected else "tn")
            counts[label][key] += 1
        if row.get("condition") == "hard_negative":
            hard_negative_seconds += float(row["seconds"])
            rejected_tags += len(actual)
        if len(expected) > 1:
            simultaneous += 1
            all_detected += int(expected.issubset(actual))
    for record in counts.values():
        tp, fp, fn = record["tp"], record["fp"], record["fn"]
        record["precision"] = tp / max(1, tp + fp)
        record["recall"] = tp / max(1, tp + fn)
    print(json.dumps({"clips": len(cases), "policy": "replay of current Android Java gates, one event per tag and clip",
                      "by_class": counts, "all_detected_on_simultaneous": [all_detected, simultaneous],
                      "hard_negative_seconds": hard_negative_seconds,
                      "tagged_negative_alerts": rejected_tags,
                      "tagged_negative_alerts_per_hour": 3600 * rejected_tags / hard_negative_seconds
                      if hard_negative_seconds else None,
                      "host_inference_ms_median_both_hops": median}, indent=2))


if __name__ == "__main__":
    main()
