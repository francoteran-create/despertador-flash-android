#!/usr/bin/env python3
"""Kaggle comparison on the commercially licensed ESC-10 subset, excluding all FSD50K ids."""
import argparse
import csv
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
from time import perf_counter
from zipfile import ZipFile

import numpy as np
from scipy.io.wavfile import read
from scipy.signal import resample_poly
from sklearn.metrics import average_precision_score

FSD_INFO = ("dev_clips_info_FSD50K.json", "eval_clips_info_FSD50K.json")
CHECKPOINTS = {
    2: "7621d8f57e5765486ca6c6441db2b4038b3f4cc2ef629577e0434876a4bfa2f6",
    3: "db44fbede76577fe2b49907d17828efe5347b440dd7e2d14c70608eeab322736",
}
CODE = "https://github.com/fschmid56/EfficientAT.git"
REVISION = "a425fdce92572e602a1d5634799bd9f1f2efa806"
EFFICIENT_SHA256 = "899a8c6217063f6941793102a2780b3dd788ab11fce468d9cf5f0577c453321c"
TARGETS = ("dog", "crying_baby")


def prepare(root):
    excluded = set()
    for name in FSD_INFO:
        path = next(root.rglob(name))
        excluded.update(json.loads(path.read_text()).keys())
    source = next(root.rglob("esc50.csv"))
    with source.open() as stream:
        rows = [row for row in csv.DictReader(stream)
                if row["esc10"].lower() == "true" and row["src_file"] not in excluded]
    paths = {path.name: path for path in source.parent.parent.rglob("*.wav")}
    cases = sorted((r["filename"], r["category"], r["src_file"], paths[r["filename"]]) for r in rows)
    return cases


def wave(path, sample_rate):
    from math import gcd

    rate, sound = read(path)
    assert sound.dtype == np.int16
    sound = sound.astype(np.float32) / 32768
    if sound.ndim == 2:
        sound = sound.mean(axis=1)
    factor = gcd(rate, sample_rate)
    return resample_poly(sound, sample_rate // factor, rate // factor)


def evaluate(cases, predict, label, threshold=None):
    truth = np.array([[category == tag for tag in TARGETS] for _, category, _, _ in cases], dtype=bool)
    durations = []
    scores = []
    for _, _, _, path in cases:
        start = perf_counter()
        scores.append(predict(path))
        durations.append((perf_counter() - start) * 1000)
    scores = np.asarray(scores)
    assert scores.shape == truth.shape and np.isfinite(scores).all()
    reported = {"engine": label, "clips": len(cases), "positives": truth.sum(axis=0).tolist(),
                "ids_sha256": hashlib.sha256("\n".join(c[0] for c in cases).encode()).hexdigest(),
                "ap": average_precision_score(truth, scores, average=None).tolist(),
                "median_cpu_ms_per_clip": float(np.median(durations))}
    if threshold is not None:
        accepted = scores >= threshold
        reported["tp"] = (accepted & truth).sum(axis=0).tolist()
        reported["fp"] = (accepted & ~truth).sum(axis=0).tolist()
    print("AURORA_ESC10 " + json.dumps(reported), flush=True)


def specialized(root, cases, version):
    import tensorflow as tf

    archive = next(root.rglob("AURORA_YAMNET_TRANSFER.zip"))
    with ZipFile(archive) as z:
        data = z.read("model.tflite")
        manifest = json.loads(z.read("manifest.json"))
    digest = hashlib.sha256(data).hexdigest()
    if digest != CHECKPOINTS[version] or digest != manifest["sha256"]:
        raise ValueError(f"Head V{version} was not mounted: received {digest}")
    indices = [manifest["labels"].index(tag) for tag in ("dog_bark", "baby_cry")]
    extractor_path = next(p.parent for p in root.rglob("saved_model.pb")
                          if (p.parent / "assets/yamnet_class_map.csv").is_file())
    extractor = tf.saved_model.load(str(extractor_path))
    head = tf.lite.Interpreter(model_content=data, num_threads=1)
    head.allocate_tensors()
    inp, = head.get_input_details()
    out, = head.get_output_details()

    def predict(path):
        sample = wave(path, 16000)
        _, features, _ = extractor(tf.constant(sample, dtype=tf.float32))
        values = []
        for frame in features.numpy():
            head.set_tensor(inp["index"], frame[None])
            head.invoke()
            values.append(head.get_tensor(out["index"])[0, indices])
        return np.max(values, axis=0)

    evaluate(cases, predict, f"aurora-v{version}", [manifest["thresholds"][i] for i in indices])


def efficient(cases):
    import torch

    repo = Path("/kaggle/temp/aurora-efficientat")
    repo.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["git", "init", "-q", str(repo)], check=True)
    subprocess.run(["git", "-C", str(repo), "fetch", "-q", "--depth", "1", CODE, REVISION], check=True)
    subprocess.run(["git", "-C", str(repo), "checkout", "-q", "--detach", "FETCH_HEAD"], check=True)
    sys.path.insert(0, str(repo))
    os.chdir(repo)
    from models.mn.model import get_model
    from models.preprocess import AugmentMelSTFT

    torch.set_num_threads(1)
    from urllib.request import urlretrieve
    checkpoint = repo / "mn04_as.pt"
    urlretrieve("https://github.com/fschmid56/EfficientAT/releases/download/v0.0.1/mn04_as_mAP_432.pt", checkpoint)
    if hashlib.sha256(checkpoint.read_bytes()).hexdigest() != EFFICIENT_SHA256:
        raise ValueError("Unexpected EfficientAT checkpoint")
    model = get_model(width_mult=.4).eval()
    state = torch.load(checkpoint, map_location="cpu", weights_only=True)
    model.load_state_dict(state)
    mel = AugmentMelSTFT(n_mels=128, sr=32000, win_length=800, hopsize=320).eval()
    with (repo / "metadata/class_labels_indices.csv").open() as stream:
        classes = {row["mid"]: int(row["index"]) for row in csv.DictReader(stream)}
    indices = [classes["/m/05tny_"], classes["/t/dd00002"]]

    def predict(path):
        sample = wave(path, 32000)
        with torch.inference_mode():
            logits, _ = model(mel(torch.from_numpy(sample[None])).unsqueeze(0))
        return torch.sigmoid(logits[0, indices]).numpy()

    print("AURORA_EFFICIENTAT " + EFFICIENT_SHA256, flush=True)
    evaluate(cases, predict, "efficientat-mn04-as")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", default=Path("/kaggle/input"), type=Path)
    parser.add_argument("--version", choices=(2, 3), type=int, required=True)
    parser.add_argument("--efficient", action="store_true")
    args = parser.parse_args()
    cases = prepare(args.input)
    assert all(any(row[1] == target for row in cases) for target in TARGETS)
    if args.efficient:
        efficient(cases)
    specialized(args.input, cases, args.version)
