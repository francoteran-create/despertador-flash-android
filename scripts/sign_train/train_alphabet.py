"""Train AURORA's 24 static ASL letters from licensed HandLandmarker photo captures.

The NPZ is a private intermediate with x[N,21,3], aspect[N], side[N], label[N],
source[N] and group[N]. The detector's failed rows use NaN. No raw samples ship.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path

os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
os.environ.setdefault("TF_NUM_INTRAOP_THREADS", "2")
os.environ.setdefault("TF_NUM_INTEROP_THREADS", "1")
os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")

import numpy as np

LETTERS = "ABCDEFGHIKLMNOPQRSTUVWXY"
OTHER = len(LETTERS)


def normalize(raw, aspect, side):
    points = raw.astype(np.float32, copy=True)
    points -= points[:, :1, :]
    points[:, :, 0] *= np.asarray(aspect)[:, None]
    points[:, :, 2] *= np.asarray(aspect)[:, None] * .5
    scale = np.maximum(np.linalg.norm(points[:, 9, :2], axis=1), .012)
    points /= scale[:, None, None]
    points[:, :, 0] *= np.where(side == "Left", -1, 1)[:, None]
    return np.clip(points, -4, 4).reshape(-1, 63)


def augment(x, rng):
    hand = x.reshape(-1, 21, 3).copy()
    xy = hand[:, :, :2].copy()
    angles = rng.uniform(-.19, .19, size=(len(x), 1))
    hand[:, :, 0] = (xy[:, :, 0] * np.cos(angles) - xy[:, :, 1] * np.sin(angles))
    hand[:, :, 1] = (xy[:, :, 0] * np.sin(angles) + xy[:, :, 1] * np.cos(angles))
    hand *= rng.uniform(.89, 1.12, size=(len(x), 1, 3))
    hand[:, 1:, :] += rng.normal(0, .025, size=hand[:, 1:, :].shape)
    return hand.reshape(-1, 63).astype(np.float32)


def decide(logits, threshold, margin):
    probabilities = np.exp(logits - logits.max(axis=1, keepdims=True))
    probabilities /= probabilities.sum(axis=1, keepdims=True)
    choices = probabilities.argsort(axis=1)[:, -2:]
    low, high = choices[:, 0], choices[:, 1]
    confidence = probabilities[np.arange(len(logits)), high]
    gap = confidence - probabilities[np.arange(len(logits)), low]
    return np.where((confidence >= threshold) & (gap >= margin), high, OTHER)


def measure(data, mask, predicted, truth, detected):
    static = mask & (truth < OTHER)
    negatives = mask & np.isin(data["label"], list("456789"))
    c = static & (data["label"] == "C")
    jz = mask & np.isin(data["label"], ["J", "Z"])
    correct = predicted == truth
    return {
        "static": int(static.sum()),
        "detected": int((static & detected).sum()),
        "correct": int((static & correct).sum()),
        "wrong": int((static & ~correct & (predicted < OTHER)).sum()),
        "rejected": int((static & (predicted == OTHER)).sum()),
        "C": [int((c & correct).sum()), int(c.sum())],
        "negative": [int((negatives & (predicted < OTHER)).sum()), int(negatives.sum())],
        "JZ_photos": [int((jz & (predicted < OTHER)).sum()), int(jz.sum())],
        "letters": {letter: [int((static & correct & (data["label"] == letter)).sum()),
                             int((static & (data["label"] == letter)).sum())] for letter in LETTERS},
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("features", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--test", type=Path, help="Private NPZ with additional independent captures")
    args = parser.parse_args()

    import tensorflow as tf
    from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2
    from ai_edge_litert.interpreter import Interpreter

    tf.keras.utils.set_random_seed(455)
    rng = np.random.default_rng(455)
    with np.load(args.features) as original:
        data = {key: original[key] for key in original.files}
    if args.test:
        with np.load(args.test) as extra:
            data = {key: np.concatenate((value, extra[key])) for key, value in data.items()}
    labels = data["label"]
    source = data["source"]
    group = data["group"]
    detected = np.isfinite(data["x"]).all(axis=(1, 2))
    x = normalize(np.nan_to_num(data["x"]), data["aspect"], data["side"])
    truth = np.array([LETTERS.index(label) if label in LETTERS else OTHER for label in labels])
    usable = np.isin(labels, list(LETTERS + "456789"))
    train = detected & usable & (((source == "signalpha") & (group == "first")) |
                                 ((source == "ayuraj") & (group != "hand5")))
    validation = detected & usable & (((source == "signalpha") & (group == "last")) |
                                      ((source == "ayuraj") & (group == "hand5")))
    assert train.any() and validation.any()
    assert set(truth[train]) == set(range(OTHER + 1))
    xx, yy = x[train], truth[train]
    inputs = np.concatenate([xx] + [augment(xx, rng) for _ in range(4)])
    targets = np.tile(yy, 5)
    model = tf.keras.Sequential([
        tf.keras.Input((63,)), tf.keras.layers.Dense(128, activation="relu"),
        tf.keras.layers.Dropout(.12), tf.keras.layers.Dense(96, activation="relu"),
        tf.keras.layers.Dropout(.10), tf.keras.layers.Dense(OTHER + 1),
    ])
    model.compile(optimizer=tf.keras.optimizers.Adam(.0015),
                  loss=tf.keras.losses.SparseCategoricalCrossentropy(from_logits=True),
                  metrics=["accuracy"])
    model.fit(inputs, targets, batch_size=128, epochs=42, verbose=0,
              validation_data=(x[validation], truth[validation]),
              callbacks=[tf.keras.callbacks.EarlyStopping(
                  monitor="val_loss", patience=7, restore_best_weights=True)])

    @tf.function(input_signature=[tf.TensorSpec((1, 63), tf.float32)])
    def infer(sample):
        return model(sample, training=False)

    frozen = convert_variables_to_constants_v2(infer.get_concrete_function())
    converter = tf.lite.TFLiteConverter.from_concrete_functions([frozen])
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    blob = converter.convert()
    runtime = Interpreter(model_content=blob, num_threads=1)
    runtime.allocate_tensors()
    inp, = runtime.get_input_details()
    out, = runtime.get_output_details()
    logits = np.zeros((len(x), OTHER + 1), dtype=np.float32)
    for index in np.flatnonzero(detected):
        runtime.set_tensor(inp["index"], x[index:index + 1])
        runtime.invoke()
        logits[index] = runtime.get_tensor(out["index"])[0]

    def objective(threshold, margin):
        predicted = decide(logits[validation], threshold, margin)
        real = truth[validation]
        accepted = predicted < OTHER
        correct = (predicted == real) & accepted
        incorrect = (predicted != real) & accepted
        return float(correct.sum() - 2 * incorrect.sum())

    threshold, margin = max(((t, m) for t in (.60, .66, .72, .78, .84, .90)
                             for m in (.16, .22, .28, .34)), key=lambda pair: objective(*pair))
    predicted = decide(logits, threshold, margin)
    predicted[~detected] = OTHER
    sha = hashlib.sha256(blob).hexdigest()
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "model.tflite").write_bytes(blob)
    manifest = {"schema": 1, "language": "ase", "letters": LETTERS, "bytes": len(blob),
                "sha256": sha, "confidence": threshold, "margin": margin}
    (args.output / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    metrics = {"manifest": manifest, "train": int(train.sum()), "validation": int(validation.sum()),
               "test": {name: measure(data, source == name, predicted, truth, detected)
                        for name in ("danrasband", "modern", "distinct", "small") if (source == name).any()},
               "val": measure(data, validation, predicted, truth, detected)}
    (args.output / "metrics.json").write_text(json.dumps(metrics, indent=2) + "\n")
    print(json.dumps(metrics, ensure_ascii=False))


if __name__ == "__main__":
    main()
