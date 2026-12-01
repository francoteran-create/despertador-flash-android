#!/usr/bin/env python3
"""Train ASL fingerspelling from the Kaggle competition's already-mounted landmarks."""
import argparse
from collections import Counter, defaultdict
import csv
from dataclasses import dataclass
from datetime import datetime, timezone
from hashlib import sha256
import json
import os
from pathlib import Path
from resource import RUSAGE_SELF, getrusage
import shutil
from statistics import mean
import tempfile
from time import perf_counter
from zipfile import ZIP_DEFLATED, ZipFile

os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
os.environ.setdefault("TF_NUM_INTEROP_THREADS", "2")
os.environ.setdefault("TF_NUM_INTRAOP_THREADS", "4")

import numpy as np

SEED = 4441
WIDTH = 126
HANDS = ("left_hand", "right_hand")
HAND_COLUMNS = tuple(f"{axis}_{hand}_{joint}" for hand in HANDS for joint in range(21) for axis in "xyz")
SHOULDERS = tuple(f"{axis}_pose_{joint}" for joint in (11, 12) for axis in "xy")
COLUMNS = (*HAND_COLUMNS, *SHOULDERS)
MASKS = [62, 125]
SOURCE = "https://www.kaggle.com/competitions/asl-fingerspelling/data"
PRODUCTS = ("model.tflite", "manifest.json", "metrics.json", "NOTICE.txt")


@dataclass(frozen=True)
class Entry:
    sequence: int
    participant: str
    shard: str
    phrase: str


def read_input(root):
    index = json.loads((root / "character_to_prediction_index.json").read_text())
    alphabet = sorted(index, key=index.__getitem__)
    if sorted(index.values()) != list(range(len(alphabet))) or not all(len(c) == 1 for c in alphabet):
        raise ValueError("Mapa de caracteres inválido")
    with (root / "train.csv").open(newline="", encoding="utf-8-sig") as stream:
        rows = [Entry(int(row["sequence_id"]), row["participant_id"], row["path"], row["phrase"])
                for row in csv.DictReader(stream)]
    if len({row.sequence for row in rows}) != len(rows):
        raise ValueError("Identificadores de secuencia repetidos")
    if not rows or any(not row.participant for row in rows):
        raise ValueError("Faltan participantes en train.csv")
    return alphabet, rows


def split_people(rows):
    people = sorted({row.participant for row in rows},
                    key=lambda person: sha256(f"aurora-{SEED}:{person}".encode()).digest())
    if len(people) < 6:
        raise ValueError("Se necesitan al menos seis participantes para tres particiones")
    holdout = max(2, round(len(people) * .15))
    return {person: "test" if index < holdout else "val" if index < 2 * holdout else "train"
            for index, person in enumerate(people)}


def select_rows(rows, cohort, limit):
    if limit is None:
        return rows
    by_person = defaultdict(list)
    for row in rows:
        by_person[row.participant].append(row)
    result = []
    for split in ("train", "val", "test"):
        people = [person for person in cohort if cohort[person] == split][:3]
        for participant in people:
            entries = by_person[participant]
            # A small smoke run reads at most one shard per selected participant.
            most_common, _ = Counter(row.shard for row in entries).most_common(1)[0]
            prioritized = [row for row in entries if row.shard == most_common]
            result.extend(sorted(prioritized, key=lambda item: sha256(
                f"{SEED}:{split}:{item.sequence}".encode()).digest())[:limit])
    return result


def vectorize(raw):
    """The same 62 geometric features per hand as AURORA ASL plus two presence masks."""
    count = len(raw)
    shoulders = raw[:, 126:].reshape(count, 2, 2)
    torso = shoulders.mean(axis=1)
    breadth = np.linalg.norm(shoulders[:, 0] - shoulders[:, 1], axis=1)
    anchored = np.isfinite(shoulders).all(axis=(1, 2)) & (breadth >= .055)
    torso = np.where(anchored[:, None], torso, .5)
    breadth = np.where(anchored, breadth, .5)
    out = np.zeros((count, WIDTH), np.float32)
    for slot in (0, 1):
        hand = raw[:, slot * 63:(slot + 1) * 63].reshape(count, 21, 3)
        wrist = hand[:, 0]
        scale = np.linalg.norm(hand[:, 9, :2] - wrist[:, :2], axis=1)
        valid = np.isfinite(hand).all(axis=(1, 2)) & (scale >= .018)
        valid &= ((0 <= wrist[:, :2]) & (wrist[:, :2] <= 1)).all(axis=1)
        start = slot * 63
        out[valid, start:start + 2] = (wrist[valid, :2] - torso[valid]) / breadth[valid, None]
        delta = (hand[valid, 1:] - wrist[valid, None]) / scale[valid, None, None]
        delta[:, :, 2] *= .5
        out[valid, start + 2:start + 62] = delta.reshape(-1, 60)
        out[valid, start + 62] = 1
    np.clip(out, -3, 3, out=out)
    return out


def window(features, steps, stride):
    active = np.flatnonzero(features[:, MASKS].any(axis=1))
    if len(active) < 8:
        return None
    # Trim only the empty ends. Keep internal hand gaps and preserve the entire motion.
    values = features[active[0]:active[-1] + 1]
    target_steps = min(steps, max(1, (len(values) + stride - 1) // stride))
    indices = np.linspace(0, len(values) - 1, target_steps).round().astype(int)
    padded = np.zeros((steps, WIDTH), dtype="<f2")
    padded[:target_steps] = values[indices]
    return padded, target_steps


def min_ctc_frames(text):
    return len(text) + sum(a == b for a, b in zip(text, text[1:]))


def shard_sequences(path, selected):
    import pyarrow.parquet as pq

    parquet = pq.ParquetFile(path)
    fields = set(parquet.schema_arrow.names)
    identity = "sequence_id" if "sequence_id" in fields else "__index_level_0__"
    if identity not in fields or "frame" not in fields or not set(HAND_COLUMNS).issubset(fields):
        raise ValueError(f"Esquema Parquet incompatible en {path.name}")
    columns = [name for name in COLUMNS if name in fields]
    table = parquet.read(columns=[identity, "frame", *columns], use_threads=True)
    seq = table[identity].to_numpy(zero_copy_only=False)
    frames = table["frame"].to_numpy(zero_copy_only=False)
    order = np.lexsort((frames, seq))
    ordered = seq[order]
    boundaries = np.r_[0, np.flatnonzero(ordered[:-1] != ordered[1:]) + 1, len(seq)]
    lookup = {}
    for name in columns:
        lookup[name] = table[name].to_numpy(zero_copy_only=False)
    for start, end in zip(boundaries, boundaries[1:]):
        if start == end or int(ordered[start]) not in selected:
            continue
        rows = order[start:end]
        values = np.full((len(rows), len(COLUMNS)), np.nan, dtype=np.float32)
        for index, name in enumerate(COLUMNS):
            if name in lookup:
                values[:, index] = lookup[name][rows]
        yield int(ordered[start]), values


def prepare(tf, root, rows, cohort, alphabet, args, records):
    ids = {char: index for index, char in enumerate(alphabet)}
    by_shard = defaultdict(dict)
    for row in rows:
        by_shard[row.shard][row.sequence] = row
    files = defaultdict(list)
    included = Counter()
    excluded = Counter()
    people = defaultdict(set)
    covered = defaultdict(set)
    for shard_number, (shard, selected) in enumerate(sorted(by_shard.items())):
        path = (root / shard).resolve()
        if not path.is_relative_to(root) or not path.is_file():
            raise FileNotFoundError(f"No está montado un shard esperado en {path.name}")
        writers = {}
        seen = set()
        try:
            for sequence, values in shard_sequences(path, selected):
                seen.add(sequence)
                row = selected[sequence]
                split = cohort[row.participant]
                if not row.phrase or len(row.phrase) > args.max_chars or any(c not in ids for c in row.phrase):
                    excluded[f"{split}_label"] += 1
                    continue
                encoded = window(vectorize(values), args.steps, args.stride)
                if encoded is None or encoded[1] < min_ctc_frames(row.phrase):
                    excluded[f"{split}_ctc_too_short"] += 1
                    continue
                sample, length = encoded
                if split not in writers:
                    record = records / f"{split}-{shard_number:03d}.tfrecord.gz"
                    writers[split] = tf.io.TFRecordWriter(str(record), options="GZIP")
                    files[split].append(str(record))
                features = tf.train.Features(feature={
                    "x": tf.train.Feature(bytes_list=tf.train.BytesList(value=[sample.tobytes()])),
                    "frames": tf.train.Feature(int64_list=tf.train.Int64List(value=[length])),
                    "labels": tf.train.Feature(int64_list=tf.train.Int64List(value=[ids[c] for c in row.phrase])),
                })
                writers[split].write(tf.train.Example(features=features).SerializeToString())
                included[split] += 1
                people[split].add(row.participant)
                covered[split].update(row.phrase)
        finally:
            for writer in writers.values():
                writer.close()
        if set(selected) - seen:
            raise ValueError(f"{path.name}: faltan {len(set(selected) - seen)} secuencias del índice")
        if shard_number % 8 == 0:
            print(f"Conversión Parquet {shard_number + 1}/{len(by_shard)} · {sum(included.values())} secuencias utilizables",
                  flush=True)
    for split in ("train", "val", "test"):
        if included[split] == 0 or len(people[split]) < 2:
            raise ValueError(f"Partición insuficiente: {split}")
    if args.profile == "full" and set(alphabet) - covered["train"]:
        raise ValueError("Faltan caracteres del alfabeto en entrenamiento")
    return files, {"included": dict(included), "excluded": dict(excluded),
                   "participants": {key: len(value) for key, value in people.items()},
                   "alphabet_seen_in_train": len(covered["train"])}


def make_dataset(tf, files, args, training):
    descriptor = {"x": tf.io.FixedLenFeature([], tf.string), "frames": tf.io.FixedLenFeature([], tf.int64),
                  "labels": tf.io.VarLenFeature(tf.int64)}

    def parse(record):
        row = tf.io.parse_single_example(record, descriptor)
        x = tf.reshape(tf.io.decode_raw(row["x"], tf.float16, little_endian=True), [args.steps, WIDTH])
        label = tf.cast(tf.sparse.to_dense(row["labels"]), tf.int32)
        count = tf.size(label)
        label = tf.pad(label, [[0, args.max_chars - count]])
        return tf.cast(x, tf.float32), tf.cast(row["frames"], tf.int32), tf.ensure_shape(label, [args.max_chars]), count

    dataset = tf.data.TFRecordDataset(files, compression_type="GZIP", num_parallel_reads=3)
    if training:
        dataset = dataset.shuffle(1024, seed=SEED)
    options = tf.data.Options()
    options.threading.private_threadpool_size = 4
    return dataset.with_options(options).map(parse, num_parallel_calls=3).batch(args.batch).prefetch(2)


def build(tf, steps, classes, units):
    layers = tf.keras.layers
    points = tf.keras.Input((steps, WIDTH), name="landmarks", dtype=tf.float32)
    hidden = layers.Dense(units, activation="relu")(points)
    for dilation in (1, 2, 4, 8, 16):
        branch = layers.Conv1D(units, 3, padding="same", dilation_rate=dilation, activation="relu")(hidden)
        branch = layers.SpatialDropout1D(.12)(branch)
        hidden = layers.ReLU()(layers.Add()([hidden, branch]))
    return tf.keras.Model(points, layers.Dense(classes, name="logits")(hidden))


def decode(logits, count, alphabet):
    data = np.asarray(logits[:count], dtype=np.float32)
    if not len(data) or not np.isfinite(data).all():
        return "", 0.0
    blank = len(alphabet)
    path = data.argmax(axis=1)
    probs = np.exp(data - data.max(axis=1, keepdims=True))
    probs /= probs.sum(axis=1, keepdims=True)
    letters, confidence = [], []
    last = -1
    for i, token in enumerate(path):
        if token != last and token != blank:
            letters.append(alphabet[token])
            confidence.append(float(probs[i, token]))
        elif token == last and token != blank:
            confidence[-1] = max(confidence[-1], float(probs[i, token]))
        last = token
    return "".join(letters), mean(confidence) if confidence else 0.0


def edit(reference, prediction, letters=None):
    m, n = len(reference), len(prediction)
    dp = [[0] * (n + 1) for _ in range(m + 1)]
    for i in range(m + 1):
        dp[i][0] = i
    for j in range(n + 1):
        dp[0][j] = j
    for i in range(1, m + 1):
        for j in range(1, n + 1):
            dp[i][j] = min(dp[i - 1][j] + 1, dp[i][j - 1] + 1,
                           dp[i - 1][j - 1] + (reference[i - 1] != prediction[j - 1]))
    if letters is not None:
        i, j = m, n
        while i or j:
            if i and j and dp[i][j] == dp[i - 1][j - 1] + (reference[i - 1] != prediction[j - 1]):
                letters[reference[i - 1]]["correct" if reference[i - 1] == prediction[j - 1] else "substitutions"] += 1
                i, j = i - 1, j - 1
            elif i and dp[i][j] == dp[i - 1][j] + 1:
                letters[reference[i - 1]]["deletions"] += 1
                i -= 1
            else:
                letters[prediction[j - 1]]["insertions"] += 1
                j -= 1
    return dp[m][n]


def evaluate(pairs, threshold=0.0, detail=False):
    letters = defaultdict(Counter)
    errors = exact = characters = accepted = accepted_exact = accepted_errors = accepted_characters = 0
    for target, decoded, confidence in pairs:
        distance = edit(target, decoded, letters if detail else None)
        errors += distance
        characters += len(target)
        exact += distance == 0
        if decoded and confidence >= threshold:
            accepted += 1
            accepted_exact += distance == 0
            accepted_errors += distance
            accepted_characters += len(target)
    return {
        "clips": len(pairs), "characters": characters, "cer": errors / max(characters, 1),
        "exact": exact, "accepted": accepted, "rejected": len(pairs) - accepted,
        "accepted_exact": accepted_exact,
        "accepted_cer": accepted_errors / accepted_characters if accepted_characters else None,
        **({"per_character": {char: dict(count) for char, count in sorted(letters.items())}} if detail else {}),
    }


def predictions(dataset, predict, alphabet, limit=None):
    pairs = []
    for x, frames, labels, sizes in dataset:
        logits = predict(x)
        for output, count, label, size in zip(logits, frames.numpy(), labels.numpy(), sizes.numpy()):
            decoded, confidence = decode(output, count, alphabet)
            pairs.append(("".join(alphabet[token] for token in label[:size]), decoded, confidence))
            if limit and len(pairs) >= limit:
                return pairs
    return pairs


def train(tf, model, training, valid, args, alphabet, checkpoint):
    optimizer = tf.keras.optimizers.Adam(3e-4, clipnorm=5.0)
    blank = len(alphabet)

    @tf.function(reduce_retracing=True)
    def update(batch):
        x, frame_counts, labels, chars = batch
        with tf.GradientTape() as tape:
            logits = model(x, training=True)
            losses = tf.nn.ctc_loss(labels, logits, chars, frame_counts, logits_time_major=False, blank_index=blank)
            loss = tf.reduce_mean(losses)
            tf.debugging.assert_all_finite(loss, "CTC inválida")
        optimizer.apply_gradients(zip(tape.gradient(loss, model.trainable_variables), model.trainable_variables))
        return loss

    history = []
    best = float("inf")
    stalls = 0
    for epoch in range(1, args.epochs + 1):
        losses = [float(update(batch)) for batch in training]
        validation = evaluate(predictions(valid, lambda x: model(x, training=False).numpy(), alphabet,
                                          limit=args.epoch_eval_limit))
        row = {"epoch": epoch, "loss": mean(losses), "validation_cer": validation["cer"],
               "validation_clips": validation["clips"]}
        history.append(row)
        print(json.dumps(row), flush=True)
        if validation["cer"] < best:
            best = validation["cer"]
            stalls = 0
            model.save_weights(checkpoint)
        else:
            stalls += 1
            if stalls >= args.patience:
                break
    model.load_weights(checkpoint)
    return history


def convert(tf, model, steps, fp16):
    from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2
    signature = tf.function(lambda x: model(x, training=False)).get_concrete_function(
        tf.TensorSpec([1, steps, WIDTH], tf.float32, name="landmarks"))
    frozen = convert_variables_to_constants_v2(signature)
    exporter = tf.lite.TFLiteConverter.from_concrete_functions([frozen])
    exporter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    if fp16:
        exporter.optimizations = [tf.lite.Optimize.DEFAULT]
        exporter.target_spec.supported_types = [tf.float16]
    return exporter.convert()


class LitePredictor:
    def __init__(self, tf, weights):
        try:
            from ai_edge_litert.interpreter import Interpreter
        except ImportError:
            Interpreter = getattr(tf.lite, "Interpreter", None)
        if Interpreter is None:
            raise RuntimeError("La imagen necesita ai-edge-litert o un TensorFlow con intérprete TFLite")
        interpreter = Interpreter(model_content=weights, num_threads=1)
        interpreter.allocate_tensors()
        self.interpreter = interpreter
        self.input, = interpreter.get_input_details()
        self.output, = interpreter.get_output_details()
        self.times = []

    def __call__(self, batch):
        outputs = []
        for item in np.asarray(batch):
            start = perf_counter()
            self.interpreter.set_tensor(self.input["index"], item[None])
            self.interpreter.invoke()
            outputs.append(self.interpreter.get_tensor(self.output["index"])[0])
            self.times.append((perf_counter() - start) * 1000)
        return np.asarray(outputs)


def quality_threshold(pairs):
    return max((.0, .45, .55, .65, .75, .85, .92), key=lambda threshold: (
        sum(1 if predicted == target else -2 for target, predicted, score in pairs
            if predicted and score >= threshold),
        threshold,
    ))


def train_and_pack(tf, args, alphabet, files, evidence, working):
    sets = {split: make_dataset(tf, paths, args, split == "train") for split, paths in files.items()}
    model = build(tf, args.steps, len(alphabet) + 1, args.units)
    history = train(tf, model, sets["train"], sets["val"], args, alphabet, working / "best.weights.h5")
    weights = {name: convert(tf, model, args.steps, name == "fp16") for name in ("fp32", "fp16")}
    validation = {}
    for name, content in weights.items():
        predictor = LitePredictor(tf, content)
        pairs = predictions(sets["val"], predictor, alphabet, limit=args.lite_eval_limit)
        validation[name] = {"bytes": len(content), **evaluate(pairs)}
    chosen = "fp16" if validation["fp16"]["cer"] <= validation["fp32"]["cer"] + .01 else "fp32"
    lite = LitePredictor(tf, weights[chosen])
    val_pairs = predictions(sets["val"], lite, alphabet, limit=args.lite_eval_limit)
    threshold = quality_threshold(val_pairs)
    lite.times.clear()
    test_pairs = predictions(sets["test"], lite, alphabet, limit=args.lite_eval_limit)
    latency = {"median_ms": float(np.median(lite.times)), "p95_ms": float(np.percentile(lite.times, 95))}
    tensorflow_test = predictions(sets["test"], lambda x: model(x, training=False).numpy(), alphabet)
    empty_out = lite(np.zeros((1, args.steps, WIDTH), np.float32))[0]
    empty_string, empty_score = decode(empty_out, args.steps, alphabet)
    outcome = {
        **evidence, "profile": args.profile, "seed": SEED, "tensorflow": tf.__version__,
        "accelerator": "GPU" if tf.config.list_physical_devices("GPU") else "CPU",
        "epochs": history, "validation_quantization": validation,
        "validation_selected": evaluate(val_pairs, threshold),
        "tensorflow_test": evaluate(tensorflow_test, detail=True),
        "litert_test": evaluate(test_pairs, threshold, detail=True),
        "litert_host_latency": latency, "validation_accept_threshold": threshold,
        "zero_control": {"raw_empty": not empty_string, "score": empty_score, "blocked_by_hand_mask": True},
        "host_peak_rss_mib": getrusage(RUSAGE_SELF).ru_maxrss / 1024,
        "android_live_validation": "pending",
    }
    blob = weights[chosen]
    spec = {
        "schema": 1, "kind": "asl-fingerspelling-ctc", "locale": "ase",
        "profile": args.profile, "sha256": sha256(blob).hexdigest(), "bytes": len(blob),
        "precision": chosen, "alphabet": alphabet, "blank_index": len(alphabet),
        "input": {"shape": [1, args.steps, WIDTH], "dtype": "float32",
                  "layout": "left[62 geometric + present], right[62 geometric + present]",
                  "shoulder_fallback": {"torso_xy": [.5, .5], "width": .5},
                  "frame_stride": args.stride, "padding": "right-zero",
                  "hand_presence_indices": MASKS, "min_visible_source_frames": 8,
                  "window": "trim empty ends; sample full remaining span, preserving internal gaps"},
        "output": {"shape": [1, args.steps, len(alphabet) + 1], "dtype": "float32", "kind": "logits",
                   "decoder": "greedy CTC over valid input frames; collapse repeats before dropping blank",
                   "confidence": "mean of peak token scores along greedy path", "accept_threshold": threshold},
        "dataset": SOURCE, "data_license": "CC-BY-4.0",
        "integration": "experimental; verify camera preprocessing and held-out Android performance before distribution",
    }
    notice = ("Source: Google - American Sign Language Fingerspelling Recognition (Kaggle, 2023).\n"
              f"{SOURCE}\nData attribution: CC BY 4.0, https://creativecommons.org/licenses/by/4.0/\n"
              "Changes: projected and normalized landmarks, split by participant, trained TCN-CTC, exported LiteRT.\n"
              "No source landmarks, phrases or participant identifiers are included in this package.\n")
    path = args.output / "AURORA_ASL_FINGERSPELLING.zip"
    args.output.mkdir(parents=True, exist_ok=True)
    with ZipFile(path.with_suffix(".tmp"), "w", ZIP_DEFLATED) as archive:
        archive.writestr(PRODUCTS[0], blob)
        archive.writestr(PRODUCTS[1], json.dumps(spec, indent=2))
        archive.writestr(PRODUCTS[2], json.dumps(outcome, indent=2))
        archive.writestr(PRODUCTS[3], notice)
    path.with_suffix(".tmp").replace(path)
    print(json.dumps({"artifact": str(path), "model_bytes": len(blob), "sha256": spec["sha256"],
                      "litert_test": evaluate(test_pairs, threshold)}, ensure_ascii=False), flush=True)


def dataset_root(path):
    if path is not None:
        return path.resolve()
    roots = sorted({file.parent.resolve() for file in Path("/kaggle/input").rglob("train.csv")
                    if (file.parent / "character_to_prediction_index.json").is_file()
                    and (file.parent / "train_landmarks").is_dir()})
    if len(roots) != 1:
        raise RuntimeError("Se necesita exactamente un dataset oficial montado; indicá --input si hay varios")
    return roots[0]


def parser():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--profile", choices=("smoke", "full"), default="smoke")
    cli.add_argument("--input", type=Path)
    cli.add_argument("--output", type=Path, default=Path("/kaggle/working"))
    cli.add_argument("--scratch", type=Path, default=Path("/kaggle/temp"))
    cli.add_argument("--epochs", type=int)
    cli.add_argument("--steps", type=int, default=128)
    cli.add_argument("--stride", type=int, default=2)
    cli.add_argument("--max-chars", type=int, default=64)
    cli.add_argument("--units", type=int, default=96)
    cli.add_argument("--batch", type=int, default=64)
    cli.add_argument("--smoke-per-person", type=int, default=8)
    cli.add_argument("--patience", type=int, default=4)
    cli.add_argument("--epoch-eval-limit", type=int, default=512)
    cli.add_argument("--lite-eval-limit", type=int, default=2048)
    return cli


def main():
    args = parser().parse_args()
    args.epochs = args.epochs or (2 if args.profile == "smoke" else 24)
    if min(args.steps, args.stride, args.units, args.batch, args.max_chars, args.epochs,
           args.smoke_per_person, args.patience, args.epoch_eval_limit, args.lite_eval_limit) < 1:
        raise ValueError("Los parámetros numéricos deben ser positivos")
    root = dataset_root(args.input)
    alphabet, rows = read_input(root)
    cohort = split_people(rows)
    selected = select_rows(rows, cohort, args.smoke_per_person if args.profile == "smoke" else None)
    print(f"Índice montado: {len(rows)} secuencias, {len(cohort)} participantes. Seleccionadas: {len(selected)}.", flush=True)
    args.scratch.mkdir(parents=True, exist_ok=True)
    if args.profile == "full" and shutil.disk_usage(args.scratch).free < 4 * 1024**3:
        raise RuntimeError("El entrenamiento completo necesita al menos 4 GiB libres para TFRecords temporales")
    import tensorflow as tf
    tf.keras.utils.set_random_seed(SEED)
    for gpu in tf.config.list_physical_devices("GPU"):
        tf.config.experimental.set_memory_growth(gpu, True)
    print("TensorFlow", tf.__version__, "· GPU", bool(tf.config.list_physical_devices("GPU")), flush=True)
    with tempfile.TemporaryDirectory(prefix="aurora-ctc-", dir=args.scratch) as directory:
        working = Path(directory)
        files, counts = prepare(tf, root, selected, cohort, alphabet, args, working)
        evidence = {"dataset_sequences": len(rows), "dataset_participants": len(cohort),
                    "started_utc": datetime.now(timezone.utc).isoformat(), "preparation": counts,
                    "supplemental_used": False, "partition_unit": "participant",
                    "preprocessing_source_sha256": sha256(Path(__file__).read_bytes()).hexdigest()}
        train_and_pack(tf, args, alphabet, files, evidence, working)


if __name__ == "__main__":
    main()
