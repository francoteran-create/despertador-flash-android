#!/usr/bin/env python3
"""Run an already selected LiteRT model on unrelated PopSign test signs."""
import argparse
import json
import os
from pathlib import Path

os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
import numpy as np

from train import evaluate, run_lite


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("package", type=Path)
    parser.add_argument("coordinates", type=Path)
    args = parser.parse_args()
    manifest = json.loads((args.package / "manifest.json").read_text())
    with np.load(args.coordinates, allow_pickle=False) as data:
        coords = data["x"]
        participants = len(set(data["participants"]))
    scores, latency = run_lite((args.package / "model.tflite").read_bytes(), coords)
    other = manifest["labels"].index("other")
    result = evaluate(scores, np.full(len(scores), other), other, manifest["threshold"], manifest["margin"])
    print(json.dumps({"participants": participants, "result": result, "latency": latency}, indent=2))


if __name__ == "__main__":
    main()
