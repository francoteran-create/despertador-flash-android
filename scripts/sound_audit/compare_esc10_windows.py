#!/usr/bin/env python3
"""Compare four audio engines with the same ESC-10 folds, inputs and alert protocol.

Use --esc-zip on the original ESC-50 archive. Only ESC-10 CC BY 3.0 files
whose Freesound IDs are absent from the two FSD50K metadata files are read.
Pin the EfficientAT repository to the supplied revision before running it.
"""
import argparse
import csv
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
from time import perf_counter
from zipfile import ZipFile

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from sklearn.metrics import average_precision_score

from independent_esc10 import CHECKPOINTS, EFFICIENT_SHA256, FSD_INFO, REVISION, TARGETS

YAMNET_SHA256 = "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"
EXTRACTOR_SHA256 = "76710d8b202dd07dc5f023bb2f040ebd3e288d7bf641bd97d403800ee58a10a1"
RATE = 16000
WINDOW = 15600
HOPS = (15600, 7680)
MODES = ("original", "quiet_noise", "brief")


def verify(data, expected):
    actual = hashlib.sha256(data).hexdigest()
    if expected != actual:
        raise ValueError(f"Hash mismatch: expected {expected}, found {actual}")
    return data


def tflite(path_or_bytes):
    from ai_edge_litert.interpreter import Interpreter
    engine = Interpreter(model_content=path_or_bytes, num_threads=1)
    engine.allocate_tensors()
    input_tensor, = engine.get_input_details()
    output_tensor, = engine.get_output_details()

    def predict(values):
        engine.set_tensor(input_tensor["index"], values)
        engine.invoke()
        return engine.get_tensor(output_tensor["index"])[0]

    return predict


def yamnet(path):
    data = verify(path.read_bytes(), YAMNET_SHA256)
    with ZipFile(io.BytesIO(data)) as archive:
        labels = archive.read("yamnet_label_list.txt").decode().splitlines()
    indices = [labels.index(label) for label in ("Bark", "Baby cry, infant cry")]
    predict = tflite(data)
    return lambda samples: predict(samples)[indices]


def specialized(archive, extractor_path, version):
    with ZipFile(archive) as package:
        manifest = json.loads(package.read("manifest.json"))
        weights = verify(package.read("model.tflite"), CHECKPOINTS[version])
    if manifest["sha256"] != CHECKPOINTS[version]:
        raise ValueError("Model manifest points to different weights")
    indices = [manifest["labels"].index(tag) for tag in ("dog_bark", "baby_cry")]
    extract = tflite(verify(extractor_path.read_bytes(), EXTRACTOR_SHA256))
    classify = tflite(weights)
    return lambda samples: classify(extract(samples)[None])[indices]


def efficient(repository, checkpoint):
    import torch
    revision = subprocess.check_output(["git", "-C", str(repository), "rev-parse", "HEAD"], text=True).strip()
    if revision != REVISION:
        raise ValueError(f"EfficientAT checkout must be pinned to {REVISION}")
    verify(checkpoint.read_bytes(), EFFICIENT_SHA256)
    sys.path.insert(0, str(repository))
    previous = Path.cwd()
    try:
        os.chdir(repository)
        from models.mn.model import get_model
        from models.preprocess import AugmentMelSTFT
    finally:
        os.chdir(previous)
    torch.set_num_threads(1)
    model = get_model(width_mult=.4).eval()
    model.load_state_dict(torch.load(checkpoint, map_location="cpu", weights_only=True))
    mel = AugmentMelSTFT(n_mels=128, sr=32000, win_length=800, hopsize=320).eval()
    with (repository / "metadata/class_labels_indices.csv").open() as stream:
        classes = {row["mid"]: int(row["index"]) for row in csv.DictReader(stream)}
    indices = [classes["/m/05tny_"], classes["/t/dd00002"]]

    def predict(samples):
        samples = resample_poly(samples, 2, 1)
        with torch.inference_mode():
            logits, _ = model(mel(torch.from_numpy(samples[None])).unsqueeze(0))
        return torch.sigmoid(logits[0, indices]).numpy()

    return predict


def cases(zip_path, metadata):
    excluded = set()
    for name in FSD_INFO:
        excluded.update(json.loads((metadata / name).read_text()).keys())
    with ZipFile(zip_path) as archive:
        manifest, = (name for name in archive.namelist() if name.endswith("/meta/esc50.csv"))
        root = manifest.removesuffix("meta/esc50.csv")
        rows = sorted(csv.DictReader(io.StringIO(archive.read(manifest).decode())), key=lambda row: row["filename"])
        selected = []
        for row in rows:
            if row["esc10"].lower() != "true" or row["src_file"] in excluded:
                continue
            rate, samples = wavfile.read(io.BytesIO(archive.read(root + "audio/" + row["filename"])))
            if rate != 44100 or samples.dtype != np.int16 or samples.ndim != 1:
                raise ValueError(f"Unexpected ESC-10 audio in {row['filename']}")
            wave = resample_poly(samples.astype(np.float32) / 32768, 160, 441)
            selected.append((row["filename"], int(row["fold"]), row["category"], wave))
    return selected


def variants(identifier, wave, category):
    rng = np.random.default_rng(int.from_bytes(hashlib.sha256(identifier.encode()).digest()[:8], "big"))
    quiet = wave * np.float32(10 ** (-12 / 20))
    noise = rng.normal(0, .005, quiet.size).astype(np.float32)
    # Cut a deterministic 160 ms segment around the highest moving RMS and
    # place it across the non-overlap window boundary in low ambient noise.
    width = 2560
    sums = np.r_[0, np.cumsum(np.square(wave, dtype=np.float64))]
    onset = int(np.argmax(sums[width:] - sums[:-width]))
    placement = WINDOW - width // 2
    brief = noise.copy()
    brief[placement:placement + width] += wave[onset:onset + width]
    return (("original", wave), ("quiet_noise", quiet + noise), ("brief", brief))


def measure(corpus, predict):
    traces = {mode: {hop: [] for hop in HOPS} for mode in MODES}
    calls = []
    for identifier, fold, category, wave in corpus:
        starts = {hop: list(range(0, len(wave), hop)) for hop in HOPS}
        for mode, samples in variants(identifier, wave, category):
            # Match window origin, coverage and zero padding across engines.
            results = {}
            padded = np.pad(samples, (0, WINDOW))
            for start in sorted(set().union(*starts.values())):
                began = perf_counter()
                score = predict(padded[start:start + WINDOW])
                calls.append(1000 * (perf_counter() - began))
                results[start] = score
            for hop in HOPS:
                traces[mode][hop].append((fold, category, np.asarray([results[start] for start in starts[hop]])))
    return traces, calls


def threshold(negatives, false_positive_budget=.05):
    descending = np.sort(negatives)[::-1]
    allowed = min(len(descending) - 1, int(len(descending) * false_positive_budget))
    return float(np.nextafter(float(descending[allowed]), np.inf))


def summarize(corpus, traces):
    records = []
    for hop in HOPS:
        baseline = traces["original"][hop]
        for index, target in enumerate(TARGETS):
            validation = [np.max(trace[:, index]) for fold, category, trace in baseline
                          if fold <= 2 and category != target]
            limit = threshold(validation)
            for mode in MODES:
                examples = [(category == target, trace[:, index]) for fold, category, trace in traces[mode][hop] if fold > 2]
                actual = np.array([truth for truth, _ in examples], dtype=bool)
                scores = np.array([np.max(trace) for _, trace in examples], dtype=np.float64)
                if not np.isfinite(scores).all():
                    raise ValueError("Non-finite scores")
                one = scores >= limit
                two = np.array([np.any((trace[:-1].astype(np.float64) >= limit) &
                                        (trace[1:].astype(np.float64) >= limit)) for _, trace in examples], dtype=bool)
                tp, fp = int((actual & one).sum()), int((~actual & one).sum())
                negatives = int((~actual).sum())
                seconds = sum(len(wave) / RATE for _, fold, category, wave in corpus if fold > 2 and category != target)
                records.append({"hop": hop, "target": target, "condition": mode,
                                "threshold": limit, "tp": tp, "positives": int(actual.sum()),
                                "fp": fp, "negatives": negatives, "fp_per_hour_of_cut_clips": fp * 3600 / seconds,
                                "precision": tp / (tp + fp) if tp + fp else None,
                                "sensitivity": tp / int(actual.sum()),
                                "average_precision": float(average_precision_score(actual, scores)),
                                "tp_two_windows": int((actual & two).sum()), "fp_two_windows": int((~actual & two).sum())})
    return records


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--esc-zip", required=True, type=Path)
    parser.add_argument("--metadata", required=True, type=Path)
    parser.add_argument("--yamnet", type=Path)
    parser.add_argument("--extractor", type=Path)
    parser.add_argument("--v2", type=Path)
    parser.add_argument("--v3", type=Path)
    parser.add_argument("--efficient-repo", type=Path)
    parser.add_argument("--efficient-weights", type=Path)
    args = parser.parse_args()
    if (args.v2 or args.v3) and not args.extractor:
        parser.error("--extractor is required when evaluating transfer heads")
    if bool(args.efficient_repo) != bool(args.efficient_weights):
        parser.error("--efficient-repo and --efficient-weights must appear together")
    engines = {}
    if args.yamnet:
        engines["yamnet"] = (yamnet(args.yamnet), [YAMNET_SHA256])
    for version, path in ((2, args.v2), (3, args.v3)):
        if path:
            engines[f"v{version}"] = (specialized(path, args.extractor, version),
                                       [EXTRACTOR_SHA256, CHECKPOINTS[version]])
    if args.efficient_repo:
        engines["efficientat"] = (efficient(args.efficient_repo.resolve(), args.efficient_weights.resolve()), [EFFICIENT_SHA256])
    if not engines:
        parser.error("Select at least one engine")
    corpus = cases(args.esc_zip, args.metadata)
    ids_sha = hashlib.sha256("\n".join(identifier for identifier, _, _, _ in corpus).encode()).hexdigest()
    for name, (predict, hashes) in engines.items():
        traces, durations = measure(corpus, predict)
        print(json.dumps({"engine": name, "sha256": hashes, "examples": len(corpus), "ids_sha256": ids_sha,
                          "calibration_folds": [1, 2], "test_folds": [3, 4, 5],
                          "median_ms_window": float(np.median(durations)),
                          "p95_ms_window": float(np.quantile(durations, .95)),
                          "records": summarize(corpus, traces)}, allow_nan=False), flush=True)


if __name__ == "__main__":
    main()
