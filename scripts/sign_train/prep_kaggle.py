#!/usr/bin/env python3
"""Convert original Kaggle ASL Signs Parquet into bounded coordinate tensors.

Requires an independently authorized download. Does not log participant IDs.
"""
import argparse
import csv
import hashlib
from collections import defaultdict
from pathlib import Path

import numpy as np
import pyarrow.parquet as pq

from features import encode, sample


def convert(path):
    order = ["frame", "type", "landmark_index", "x", "y", "z"]
    frames = defaultdict(lambda: [np.full((33, 3), np.nan), np.full((21, 3), np.nan), np.full((21, 3), np.nan)])
    slots = {"pose": 0, "left_hand": 1, "right_hand": 2}
    batch = pq.read_table(path, columns=order).to_pydict()
    for frame, kind, index, x, y, z in zip(*(batch[key] for key in order)):
        position = slots.get(kind)
        if position is not None:
            frames[frame][position][index] = [x, y, z]
    times = sorted(frames)
    compact = [encode(*frames[frame]) for frame in times]
    window = sample(compact, [1000 * frame // 30 for frame in times])
    if window is not None and ((window[:, 62] + window[:, 125]) > 0).sum() >= 6:
        return window
    return None


def main(args):
    with (args.dataset / "train.csv").open() as source:
        records = list(csv.DictReader(source))
    participant_ids = sorted({row["participant_id"] for row in records},
                             key=lambda key: hashlib.sha256(("aurora-ase-3483:" + key).encode()).hexdigest())
    third = max(2, len(participant_ids) // 6)
    groups = {participant: "test" if i < third else "val" if i < 2 * third else "train"
              for i, participant in enumerate(participant_ids)}
    rows, names, people, splits = [], [], [], []
    selected = set(args.signs) if args.signs else {row["sign"] for row in records} - set(args.negative)
    if not args.negative or len(selected) > 250 or selected.intersection(args.negative):
        raise ValueError("Select at most 250 distinct signs and at least one disjoint negative class")
    for row in records:
        label = row["sign"]
        if label not in selected and label not in args.negative:
            continue
        path = args.dataset / row["path"]
        if not path.is_file():
            continue
        window = convert(path)
        if window is None:
            continue
        group = row["participant_id"]
        rows.append(window)
        names.append(label if label in selected else "other")
        people.append(hashlib.sha256(("aurora-ase-3483:" + group).encode()).hexdigest()[:24])
        splits.append(groups[group])
    if not rows:
        raise SystemExit("No verified local training files matched the requested classes")
    np.savez_compressed(args.output, x=np.stack(rows), labels=names, participants=people, splits=splits)
    print(f"{len(rows)} clips / {len(set(people))} participants")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dataset", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--signs", nargs="+")
    parser.add_argument("--negative", nargs="+", required=True)
    main(parser.parse_args())
