#!/usr/bin/env python3
"""Train a six-class multilabel audio head on a mounted YAMNet SavedModel."""
import argparse
import csv
import hashlib
import json
import re
import zipfile
from pathlib import Path
from time import perf_counter_ns

LABELS = ("alarm", "doorbell", "door_knock", "car_horn", "dog_bark", "baby_cry")
EXTENDED_LABELS = LABELS + ("siren", "voice")
LICENSES = {"CC0-1.0", "CC-BY-3.0", "CC-BY-4.0", "AURORA-CONSENT"}
SPLITS = ("train", "validation", "test")


def load_manifest(manifest, vocabulary=LABELS):
    root = manifest.resolve().parent
    groups = {}
    paths, digests = set(), set()
    rows = {split: [] for split in SPLITS}
    with manifest.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        required = {"path", "group", "split", "labels", "license", "attribution", "sha256"}
        if not required.issubset(reader.fieldnames or ()):
            raise ValueError("Faltan columnas obligatorias del corpus")
        for row in reader:
            path = (root / row["path"]).resolve()
            split, group = row["split"], row["group"].strip()
            labels = {tag.strip() for tag in row["labels"].split("|") if tag.strip()}
            digest = row["sha256"]
            if (split not in rows or not group or row["license"] not in LICENSES or not row["attribution"].strip()
                    or not labels.issubset(vocabulary) or not path.is_relative_to(root) or path.suffix.lower() != ".wav"
                    or path in paths or digest in digests or not re.fullmatch("[a-f0-9]{64}", digest)):
                raise ValueError("Entrada inválida en el manifiesto del corpus")
            if groups.setdefault(group, split) != split:
                raise ValueError("Una fuente de grabación aparece en más de una partición")
            paths.add(path)
            digests.add(digest)
            rows[split].append((path, labels, digest))
    for partition in rows.values():
        for tag in vocabulary:
            if not any(tag in labels for _, labels, _ in partition) or all(tag in labels for _, labels, _ in partition):
                raise ValueError(f"Cada partición debe tener positivos y negativos para {tag}")
    return rows


def extract(model, rows, class_columns=None, vocabulary=LABELS):
    import io
    import math
    import numpy as np
    from scipy.io import wavfile
    from scipy.signal import resample_poly
    import tensorflow as tf

    features, targets, baseline = [], [], []
    for path, labels, digest in rows:
        with path.open("rb") as stream:
            audio = stream.read(32 * 1024 * 1024 + 1)
        if len(audio) > 32 * 1024 * 1024 or hashlib.sha256(audio).hexdigest() != digest:
            raise ValueError("Tamaño o SHA-256 incorrecto de un WAV")
        rate, signal = wavfile.read(io.BytesIO(audio))
        if signal.dtype != np.int16 or not 1 <= rate <= 192000 or not 0 < len(signal) <= rate * 30:
            raise ValueError("Se necesita PCM16 de hasta 30 segundos")
        waveform = signal.astype(np.float32) / 32768
        if waveform.ndim == 2:
            waveform = waveform.mean(axis=1)
        factor = math.gcd(rate, 16000)
        waveform = resample_poly(waveform, 16000 // factor, rate // factor)
        raw_scores, embeddings, _ = model(tf.convert_to_tensor(waveform, dtype=tf.float32))
        if class_columns is not None:
            raw = np.asarray(raw_scores)
            baseline.append([float(raw[:, columns].max()) for columns in class_columns])
        vectors = np.asarray(embeddings)
        if vectors.ndim != 2 or vectors.shape[1] != 1024 or not len(vectors) or not np.isfinite(vectors).all():
            raise ValueError("Salida de embeddings YAMNet incompatible")
        features.append(vectors)
        targets.append([float(tag in labels) for tag in vocabulary])
    return features, np.asarray(targets, dtype=np.float32), np.asarray(baseline)


def confusion(truth, prediction):
    import numpy as np

    truth, prediction = np.asarray(truth, dtype=bool), np.asarray(prediction, dtype=bool)
    tp = int((truth & prediction).sum())
    fp = int((~truth & prediction).sum())
    fn = int((truth & ~prediction).sum())
    return {"tp": tp, "fp": fp, "fn": fn, "tn": int((~truth & ~prediction).sum()),
            "precision": tp / max(1, tp + fp), "recall": tp / max(1, tp + fn),
            "f1": 2 * tp / max(1, 2 * tp + fp + fn)}


def calibrate(truth, predictions, beta=1.0):
    def objective(label, value):
        stats = confusion(truth[:, label], predictions[:, label] >= value)
        tp, fp, fn = stats["tp"], stats["fp"], stats["fn"]
        score = (1 + beta * beta) * tp / max(1, (1 + beta * beta) * tp + beta * beta * fn + fp)
        return score, value

    return [max((step / 20 for step in range(1, 20)), key=lambda value: objective(i, value))
            for i in range(truth.shape[1])]


def calibrate_with_negative_budget(truth, scores, hard_negative, budget):
    import numpy as np

    thresholds = []
    for i, allowance in enumerate(budget):
        candidates = sorted(set(np.linspace(0, 1, 101)) | {1.01})
        eligible = (value for value in candidates if (scores[hard_negative, i] >= value).sum() <= allowance)
        thresholds.append(float(max(eligible, key=lambda value: (
            confusion(truth[:, i], scores[:, i] >= value)["f1"], value))))
    return thresholds


def train(args):
    import numpy as np
    import tensorflow as tf

    tf.keras.utils.set_random_seed(445)
    vocabulary = EXTENDED_LABELS if args.extended else LABELS
    rows = load_manifest(args.manifest, vocabulary)
    model = tf.saved_model.load(str(args.yamnet))
    class_map = args.yamnet / "assets/yamnet_class_map.csv"
    class_columns = None
    if class_map.is_file():
        ontology_ids = (("/m/07pp_mv", "/m/046dlr"), ("/m/03wwcy",), ("/m/07r4wb8",),
                        ("/m/0912c9",), ("/m/05tny_",), ("/t/dd00002",))
        if args.extended:
            ontology_ids += (("/m/03kmc9",), ("/m/09x0r",))
        with class_map.open() as stream:
            indices = {row["mid"]: int(row["index"]) for row in csv.DictReader(stream)}
        class_columns = [[indices[mid] for mid in mids if mid in indices] for mids in ontology_ids]
        if any(not columns for columns in class_columns):
            raise ValueError("El mapa YAMNet no contiene las clases requeridas")
    clips = {split: extract(model, rows[split], class_columns, vocabulary) for split in SPLITS}
    if args.profile == "smoke":
        # Exercise one epoch while retaining class support in each supplied partition.
        epochs = 1
    else:
        epochs = 24
    head = tf.keras.Sequential([tf.keras.Input((1024,)), tf.keras.layers.Dense(64, activation="relu"),
                                tf.keras.layers.Dense(len(vocabulary), activation="sigmoid")])
    head.compile(optimizer="adam", loss="binary_crossentropy")
    train_vectors, train_truth, _ = clips["train"]
    val_vectors, val_truth, val_baseline = clips["validation"]

    def expand(vectors, truth):
        return np.concatenate(vectors), np.repeat(truth, [len(v) for v in vectors], axis=0)

    x, y = expand(train_vectors, train_truth)
    val_x, val_y = expand(val_vectors, val_truth)
    result = head.fit(x, y, validation_data=(val_x, val_y), epochs=epochs,
                      callbacks=[tf.keras.callbacks.EarlyStopping(patience=4, restore_best_weights=True)],
                      verbose=2)
    if not all(np.isfinite(values).all() for values in result.history.values()):
        raise ValueError("Pérdidas de entrenamiento no finitas")
    @tf.function(input_signature=[tf.TensorSpec([1, 1024], tf.float32, name="embedding")])
    def predict(x):
        return head(x, training=False)
    from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2

    frozen = convert_variables_to_constants_v2(predict.get_concrete_function())
    converter = tf.lite.TFLiteConverter.from_concrete_functions([frozen])
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.target_spec.supported_types = [tf.float16]
    weights = converter.convert()
    runtime = tf.lite.Interpreter(model_content=weights, num_threads=1)
    runtime.allocate_tensors()
    inp, = runtime.get_input_details()
    out, = runtime.get_output_details()

    def score(vectors, timings=None):
        outputs = []
        for clip in vectors:
            frames = []
            for frame in clip:
                runtime.set_tensor(inp["index"], frame[None].astype(np.float32))
                start = perf_counter_ns()
                runtime.invoke()
                if timings is not None:
                    timings.append((perf_counter_ns() - start) / 1_000_000)
                frames.append(runtime.get_tensor(out["index"])[0])
            outputs.append(np.max(frames, axis=0))
        scores = np.asarray(outputs)
        if not np.isfinite(scores).all():
            raise ValueError("Puntuaciones LiteRT no finitas")
        return scores

    val_scores = score(val_vectors)
    thresholds = calibrate(val_truth, val_scores)
    precision_thresholds = calibrate(val_truth, val_scores, beta=.5)
    test_vectors, test_truth, test_baseline = clips["test"]
    timings = []
    test_scores = score(test_vectors, timings)
    with args.manifest.open(encoding="utf-8-sig") as stream:
        manifest_rows = list(csv.DictReader(stream))
    testing = [row for row in manifest_rows if row["split"] == "test"]
    validation_hard = np.array([row.get("condition") == "hard_negative" for row in manifest_rows
                                if row["split"] == "validation"])
    if args.extended:
        if class_columns is None or not validation_hard.any():
            raise ValueError("La calibración extendida requiere YAMNet y negativos difíciles de validación")
        baseline_thresholds = calibrate(val_truth, val_baseline)
        budget = (val_baseline[validation_hard] >= baseline_thresholds).sum(axis=0)
        thresholds = calibrate_with_negative_budget(val_truth, val_scores, validation_hard, budget)
    conditions = np.asarray([row.get("condition", "unclassified") for row in testing])
    seconds = np.asarray([float(row.get("seconds") or 0) for row in testing])

    def summarize(prediction):
        def metrics(mask):
            actual, detected = test_truth[mask].astype(bool), prediction[mask]
            return {label: confusion(actual[:, i], detected[:, i]) for i, label in enumerate(vocabulary)}

        hard = conditions == "hard_negative"
        negatives_hours = float(seconds[hard].sum()) / 3600
        poly = test_truth.sum(axis=1) > 1
        return {"all": metrics(np.ones(len(test_truth), dtype=bool)),
                "by_condition": {str(name): {"clips": int((conditions == name).sum()),
                                             "metrics": metrics(conditions == name)} for name in np.unique(conditions)},
                "polyphonic_clips": int(poly.sum()),
                "all_present_detected": int((poly & np.all(~test_truth.astype(bool) | prediction, axis=1)).sum()),
                "hard_negative_hours": negatives_hours,
                "hard_negative_tag_proposals_per_hour":
                    float(prediction[hard].sum()) / negatives_hours if negatives_hours else None}

    report = {"profile": args.profile, "classes": list(vocabulary), "clip_counts": {
        split: len(rows[split]) for split in SPLITS},
        "specialized": summarize(test_scores >= thresholds),
        "specialized_precision_operating_point": {
            "thresholds": precision_thresholds, "test": summarize(test_scores >= precision_thresholds)},
        "head_invoke_ms": {"median": float(np.median(timings)), "p95": float(np.percentile(timings, 95)),
                           "calls": len(timings), "scope": "host; excludes YAMNet and audio capture"},
        "loss": result.history, "android_validation": "pending", "temporal_annotations": "clip-level",
        "baseline_scope": "raw YAMNet scores, not Android event gates",
        "calibration": "negative budget from YAMNet on validation" if args.extended else "F1 on validation"}
    if class_columns is not None:
        baseline_thresholds = calibrate(val_truth, val_baseline)
        report["baseline_thresholds"] = baseline_thresholds
        report["yamnet"] = summarize(test_baseline >= baseline_thresholds)
    descriptor = {"schema": 1, "kind": "yamnet-embedding-head", "profile": args.profile,
                  "labels": list(vocabulary), "thresholds": thresholds, "input": [1, 1024],
                  "output": [1, len(vocabulary)], "dtype": "float32", "weights": "fp16",
                  "bytes": len(weights), "sha256": hashlib.sha256(weights).hexdigest(),
                  "extractor": args.yamnet_revision,
                  "corpus_manifest_sha256": hashlib.sha256(args.manifest.read_bytes()).hexdigest()}
    args.output.mkdir(parents=True, exist_ok=True)
    dest = args.output / "AURORA_YAMNET_TRANSFER.zip"
    with args.manifest.open(encoding="utf-8-sig") as stream:
        attributions = sorted({row["attribution"] for row in csv.DictReader(stream)})
    with zipfile.ZipFile(dest.with_suffix(".tmp"), "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("model.tflite", weights)
        archive.writestr("manifest.json", json.dumps(descriptor, indent=2))
        archive.writestr("metrics.json", json.dumps(report, indent=2))
        archive.writestr("ATTRIBUTION.txt", "\n".join(attributions) + "\n")
    dest.with_suffix(".tmp").replace(dest)
    print(json.dumps({"artifact": dest.name, "bytes": len(weights), "metrics": report["specialized"]["all"]}))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--yamnet", type=Path, required=True)
    parser.add_argument("--yamnet-revision", required=True)
    parser.add_argument("--output", type=Path, default=Path("/kaggle/working"))
    parser.add_argument("--profile", choices=("smoke", "full"), default="smoke")
    parser.add_argument("--extended", action="store_true")
    train(parser.parse_args())


if __name__ == "__main__":
    main()
