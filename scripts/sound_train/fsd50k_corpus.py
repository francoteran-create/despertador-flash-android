#!/usr/bin/env python3
"""Select licensed FSD50K recordings and derive split-local acoustic stress cases."""
import argparse
from collections import Counter
import csv
import hashlib
import json
from pathlib import Path
import random
import re

from yamnet_transfer import EXTENDED_LABELS, LABELS

LICENSE = {
    "/publicdomain/zero/1.0/": "CC0-1.0",
    "/licenses/by/3.0/": "CC-BY-3.0",
    "/licenses/by/4.0/": "CC-BY-4.0",
}
HARD_NEGATIVES = {"Speech", "Engine", "Rain", "Traffic_noise_and_roadway_noise", "Cough",
                  "Slam", "Sliding_door", "Tick-tock", "Dishes_and_pots_and_pans", "Telephone"}
META_FIELDS = ["path", "group", "split", "labels", "license", "attribution", "sha256", "condition", "seconds"]


def license_id(url):
    from urllib.parse import urlsplit
    address = urlsplit(url)
    return LICENSE.get(address.path) if address.hostname in {"creativecommons.org", "www.creativecommons.org"} else None


def label_clip(annotations, info, extended=False):
    context = " ".join([info.get("title", ""), " ".join(info.get("tags") or ())]).lower()
    baby = bool(re.search(r"\b(baby|infant|newborn)\b", context))
    result = set()
    for tag, label in (
        ("Alarm", "alarm"), ("Doorbell", "doorbell"), ("Bark", "dog_bark"),
        ("Vehicle_horn_and_car_horn_and_honking", "car_horn"),
    ):
        if tag in annotations:
            result.add(label)
    if "Knock" in annotations and ("Door" in annotations or re.search(r"\bdoor\b", context)):
        result.add("door_knock")
    if "Crying_and_sobbing" in annotations and baby:
        result.add("baby_cry")
    if extended:
        if "Siren" in annotations:
            result.add("siren")
        if "Speech" in annotations:
            result.add("voice")
    return result


def locate(root, name, parent):
    matches = sorted(item for item in root.rglob(name) if item.parent.name == parent)
    if not matches:
        raise FileNotFoundError(f"No se encontró {parent}/{name} montado")
    return matches[0]


def candidates(root, extended=False):
    rows = []
    for original in ("dev", "eval"):
        metadata = json.loads(locate(root, f"{original}_clips_info_FSD50K.json", "FSD50K.metadata").read_text())
        source = locate(root, f"{original}.csv", "FSD50K.ground_truth")
        with source.open() as stream:
            for record in csv.DictReader(stream):
                sample = record["fname"]
                info = metadata.get(sample, {})
                license = license_id(info.get("license", ""))
                author = info.get("uploader", "").strip()
                if not license or not author or not sample.isdigit():
                    continue
                annotations = set(record["labels"].split(","))
                labels = label_clip(annotations, info, extended)
                if not labels and not (annotations & HARD_NEGATIVES):
                    continue
                rows.append((original, sample, author, license, labels))
    evaluation_authors = {author.casefold() for part, _, author, _, _ in rows if part == "eval"}
    test = [row for row in rows if row[0] == "eval"]
    development = [row for row in rows if row[0] == "dev" and row[2].casefold() not in evaluation_authors]
    # Keep a single deterministic group split with support for rare classes.
    for seed in range(446, 546):
        groups = {author.casefold() for _, _, author, _, _ in development
                  if hashlib.sha256(f"{seed}:{author.casefold()}".encode()).digest()[0] < 64}
        validation = [row for row in development if row[2].casefold() in groups]
        train = [row for row in development if row[2].casefold() not in groups]
        supports = [Counter(label for *_, labels in part for label in labels) for part in (train, validation, test)]
        if all(counts[label] >= 8 for counts in supports for label in (EXTENDED_LABELS if extended else LABELS)):
            return {"train": train, "validation": validation, "test": test}
    raise ValueError("No se encontró una partición por autor con soporte suficiente")



def prepare(root, output, limit, allow_subset=False, extended=False, low_volume=False):
    import math
    import numpy as np
    from scipy.io import wavfile
    from scipy.signal import resample_poly

    output.mkdir(parents=True, exist_ok=True)
    audio_directories = {}
    for original in ("dev", "eval"):
        options = sorted(path for path in root.rglob(f"FSD50K.{original}_audio") if path.is_dir())
        if not options:
            raise FileNotFoundError(f"No se montó el audio FSD50K {original}")
        audio_directories[original] = options[0]
    rng = random.Random(446)
    records, fingerprints = [], set()
    duration = {}

    def add(name, waveform, split, group, labels, license, attribution, condition):
        pcm = np.rint(np.clip(waveform, -1, 32767 / 32768) * 32768).astype(np.int16)
        stamp = hashlib.sha256(pcm.tobytes()).digest()
        if stamp in fingerprints or len(pcm) < 3200 or not np.any(pcm):
            return False
        fingerprints.add(stamp)
        target = output / f"{name}.wav"
        wavfile.write(target, 16000, pcm)
        seconds = len(pcm) / 16000
        duration[split] = duration.get(split, 0.0) + seconds
        records.append(dict(path=target.name, group=group, split=split, labels="|".join(sorted(labels)),
                            license=license, attribution=attribution, sha256=hashlib.sha256(target.read_bytes()).hexdigest(),
                            condition=condition, seconds=seconds))
        return True

    for split, pool in candidates(root, extended).items():
        rng.shuffle(pool)
        positives, negatives, counts = [], [], Counter()
        for part, sample, author, license, labels in pool:
            tags = labels or {"negative"}
            if all(counts[tag] >= (limit * 2 if tag == "negative" else limit) for tag in tags):
                continue
            path = audio_directories[part] / f"{sample}.wav"
            if allow_subset and not path.is_file():
                continue
            rate, raw = wavfile.read(path)
            if raw.dtype != np.int16 or rate <= 0 or not len(raw):
                continue
            wave = raw[:rate * 30].astype(np.float32) / 32768
            if wave.ndim == 2:
                wave = wave.mean(axis=1)
            factor = math.gcd(16000, rate)
            wave = resample_poly(wave, 16000 // factor, rate // factor).astype(np.float32)
            attribution = f"Freesound {sample} by {author} ({license}), https://freesound.org/s/{sample}/"
            if add(sample, wave, split, author.casefold(), labels, license, attribution,
                   "recorded" if labels else "hard_negative"):
                counts.update(tags)
                (positives if labels else negatives).append((wave, labels, license, attribution))
        if not negatives or len(positives) < 2:
            raise ValueError(f"Faltan grabaciones útiles en {split}")

        def fit(wave, size):
            return wave[:size] if len(wave) >= size else np.pad(wave, (0, size - len(wave)))

        def rms(wave):
            return max(float(np.sqrt(np.mean(wave**2))), .00001)

        def combine(first, second, db):
            size = max(len(first), len(second))
            first, second = fit(first, size), fit(second, size)
            second = second * (rms(first) / rms(second) * 10 ** (-db / 20))
            mixed = first + second
            return mixed / max(1, float(np.abs(mixed).max()) / .98)

        for index, (wave, labels, license, attribution) in enumerate(positives[:limit * 2]):
            group = f"aurora-mix-{split}"
            gain = (-12, -24)[index % 2]
            add(f"{split}-quiet-{index}", wave * 10 ** (gain / 20), split, group,
                labels, license, attribution, f"gain_{gain}dB")
            other = next((item for item in positives[index + 1:] + positives[:index]
                          if item[1].isdisjoint(labels)), None)
            if other is None:
                continue
            noise = negatives[index % len(negatives)]
            db = (0, 5, 10)[index % 3]
            mixed = combine(combine(wave, other[0], 0), noise[0], db)
            add(f"{split}-mix-{index}", mixed, split, group, labels | other[1], "CC-BY-4.0",
                "FSD50K curated dataset CC BY 4.0; " + "; ".join((attribution, other[3], noise[3])),
                f"mixed_{db}dB_SNR")
        # Keep validation and test identical when testing the low-volume training intervention.
        if low_volume and split == "train":
            for index, (wave, labels, license, attribution) in enumerate(positives):
                gain = (-24, -30)[index % 2]
                add(f"train-extra-quiet-{index}", wave * 10 ** (gain / 20), split,
                    "aurora-mix-train", labels, license, attribution, f"train_gain_{gain}dB")
        print(json.dumps({"split": split, "originals": dict(counts), "seconds_with_variants": duration[split]}), flush=True)
    manifest = output / "manifest.csv"
    with manifest.open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=META_FIELDS)
        writer.writeheader()
        writer.writerows(records)
    return manifest


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, default=Path("/kaggle/input"))
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--limit", type=int, default=90)
    parser.add_argument("--allow-subset", action="store_true", help="Use a partial local download for a smoke test")
    parser.add_argument("--extended", action="store_true")
    parser.add_argument("--low-volume", action="store_true", help="Add quieter positives to training only")
    args = parser.parse_args()
    prepare(args.input, args.output, args.limit, args.allow_subset, args.extended, args.low_volume)
