#!/usr/bin/env python3
"""Train temporal classifiers and compare their TensorFlow and LiteRT outputs by participant."""
import argparse
from collections import Counter
import json
import os
from pathlib import Path
from time import perf_counter

os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
os.environ.setdefault("TF_NUM_INTEROP_THREADS", "1")
os.environ.setdefault("TF_NUM_INTRAOP_THREADS", "2")
os.environ.setdefault("OMP_NUM_THREADS", "2")

import numpy as np
import tensorflow as tf
from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2
from features import FEATURES, STEPS


def build(kind, n):
    x = tf.keras.Input((STEPS, FEATURES), dtype="float32")
    features = tf.keras.layers.Dense(32, activation="relu")(x)
    if kind == "tcn":
        features = tf.keras.layers.Conv1D(32, 5, padding="same", activation="relu")(features)
        features = tf.keras.layers.Conv1D(32, 3, dilation_rate=2, padding="same", activation="relu")(features)
        features = tf.keras.layers.Concatenate()([
            tf.keras.layers.GlobalAveragePooling1D()(features), tf.keras.layers.GlobalMaxPooling1D()(features)
        ])
    else:
        layer = tf.keras.layers.GRU if kind == "gru" else tf.keras.layers.LSTM
        features = layer(24, unroll=True)(features)
    output = tf.keras.layers.Dense(n, activation="softmax")(features)
    model = tf.keras.Model(x, output)
    model.compile(optimizer=tf.keras.optimizers.Adam(.002), loss="sparse_categorical_crossentropy")
    return model


def choose(scores, targets, other):
    best = None
    for confidence in (.55, .65, .75, .85, .92):
        for margin in (.12, .20, .28):
            stats = evaluate(scores, targets, other, confidence, margin)
            # Conservative preference for correct emissions over substitutions of visible signs.
            rank = (stats["correct"] - 2 * stats["wrong"], -stats["wrong"], confidence, margin)
            if best is None or rank > best[0]:
                best = (rank, confidence, margin)
    return best


def classify(scores, other, confidence, margin):
    order = np.argsort(scores, axis=1)[:, ::-1]
    rows = np.arange(len(scores))
    top, second = order[:, 0], order[:, 1]
    valid = (top != other) & (scores[rows, top] >= confidence) & (scores[rows, top] - scores[rows, second] >= margin)
    return np.where(valid, top, -1)


def evaluate(scores, targets, other, confidence, margin):
    predictions = classify(scores, other, confidence, margin)
    positive = targets != other
    return {
        "clips": len(targets),
        "correct": int(np.sum(positive & (predictions == targets))),
        "wrong": int(np.sum((predictions >= 0) & (predictions != targets))),
        "rejected": int(np.sum(positive & (predictions < 0))),
        "unknown_rejected": int(np.sum(~positive & (predictions < 0))),
        "unknown_total": int(np.sum(~positive)),
        "confusion": [
            np.bincount((predictions[targets == idx] + 1), minlength=scores.shape[1] + 1).tolist()
            for idx in range(scores.shape[1])
        ],
    }


def convert(model, fp16):
    signature = tf.function(lambda x: model(x, training=False)).get_concrete_function(
        tf.TensorSpec([1, STEPS, FEATURES], tf.float32, name="landmarks")
    )
    frozen = convert_variables_to_constants_v2(signature)
    converter = tf.lite.TFLiteConverter.from_concrete_functions([frozen])
    if fp16:
        converter.optimizations = [tf.lite.Optimize.DEFAULT]
        converter.target_spec.supported_types = [tf.float16]
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    return converter.convert()


def run_lite(model, windows):
    try:
        from ai_edge_litert.interpreter import Interpreter
    except ImportError:
        Interpreter = tf.lite.Interpreter
    interpreter = Interpreter(model_content=model, num_threads=1)
    interpreter.allocate_tensors()
    inp, = interpreter.get_input_details()
    out, = interpreter.get_output_details()
    results, latencies = [], []
    for window in windows:
        start = perf_counter()
        interpreter.set_tensor(inp["index"], window[None])
        interpreter.invoke()
        results.append(interpreter.get_tensor(out["index"])[0])
        latencies.append((perf_counter() - start) * 1000)
    return np.asarray(results), {"median_ms": float(np.median(latencies)), "p95_ms": float(np.percentile(latencies, 95))}


def main(args):
    seed = 3483
    tf.keras.utils.set_random_seed(seed)
    rng = np.random.default_rng(seed)
    archive = [{key: data[key] for key in data.files} for data in (np.load(path, allow_pickle=False) for path in args.inputs)]
    combined = {key: np.concatenate([np.asarray(source[key]) for source in archive]) for key in ("x", "labels", "participants", "splits")}
    x = combined["x"].astype(np.float32)
    if x.shape[1:] != (STEPS, FEATURES) or not np.isfinite(x).all():
        raise ValueError(f"Unexpected landmark tensor {x.shape}")
    names = sorted(set(combined["labels"]))
    other = names.index("other")
    y = np.asarray([names.index(label) for label in combined["labels"]], dtype=np.int32)
    masks = {name: combined["splits"] == name for name in ("train", "val", "test")}
    groups = {name: set(combined["participants"][mask]) for name, mask in masks.items()}
    intersections = [(a, b) for a in groups for b in groups if a < b and groups[a] & groups[b]]
    if intersections:
        raise ValueError(f"Participants cross splits: {intersections}")
    for key, mask in masks.items():
        if len(groups[key]) < 2 or len(set(y[mask])) != len(names):
            raise ValueError(f"Split without adequate sample coverage: {key} / {Counter(y[mask])}")
    args.output.mkdir(parents=True, exist_ok=True)
    report = {
        "seed": seed, "tensorflow": tf.__version__, "labels": names,
        "cohorts": {key: {"participants": len(groups[key]), "clips": int(mask.sum()),
                          "by_label": {label: int(sum(y[mask] == idx)) for idx, label in enumerate(names)}}
                    for key, mask in masks.items()},
        "confusion_columns": ["rejected", *names], "architectures": {},
    }
    train = np.flatnonzero(masks["train"])
    candidates = []
    for kind in args.architectures:
        model = build(kind, len(names))
        for _ in range(args.epochs):
            stochastic = rng.permutation(train)
            for offset in range(0, len(stochastic), 16):
                idx = stochastic[offset:offset + 16]
                batch = x[idx].copy()
                active = np.repeat(batch[:, :, [62, 125]], 63, axis=-1)
                batch += rng.normal(0, .018, batch.shape).astype(batch.dtype) * active
                batch[:, :, [62, 125]] = x[idx, :, :][:, :, [62, 125]]
                model.train_on_batch(batch, y[idx])
        val_scores = model(x[masks["val"]], training=False).numpy()
        rank, confidence, margin = choose(val_scores, y[masks["val"]], other)
        model_results = {
            "parameters": model.count_params(), "confidence": confidence, "margin": margin,
            "validation": evaluate(val_scores, y[masks["val"]], other, confidence, margin),
            "keras_test": evaluate(model(x[masks["test"]], training=False).numpy(), y[masks["test"]], other, confidence, margin),
        }
        print(kind, model_results, flush=True)
        for dtype in ("fp32", "fp16"):
            converted = convert(model, dtype == "fp16")
            (args.output / f"{kind}-{dtype}.tflite").write_bytes(converted)
            val_lite, _ = run_lite(converted, x[masks["val"]])
            test_lite, timing = run_lite(converted, x[masks["test"]])
            val = evaluate(val_lite, y[masks["val"]], other, confidence, margin)
            model_results[dtype] = {"bytes": len(converted), "validation": val, "test": evaluate(
                test_lite, y[masks["test"]], other, confidence, margin), **timing}
            candidates.append(((val["correct"] - 2 * val["wrong"], -val["wrong"], -len(converted)), kind, dtype))
        report["architectures"][kind] = model_results
    _, kind, dtype = max(candidates)
    report["chosen_by_validation"] = f"{kind}-{dtype}"
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("inputs", nargs="+", type=Path)
    parser.add_argument("--epochs", type=int, default=48)
    parser.add_argument("--architectures", nargs="+", choices=["tcn", "gru", "lstm"], default=["tcn", "gru", "lstm"])
    main(parser.parse_args())
