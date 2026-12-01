#!/usr/bin/env python3
"""Audit a LiteRT artifact offline. Accuracy requires compatible labeled inputs."""
import argparse
import hashlib
import json
from pathlib import Path
from time import perf_counter_ns


def main():
    import numpy as np
    from ai_edge_litert.interpreter import Interpreter

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("--frames", type=int, default=1, help="Frame count for dynamic inputs")
    parser.add_argument("--labeled", type=Path, help="NPZ with inputs and integer labels in official class order")
    args = parser.parse_args()
    if args.frames < 1:
        parser.error("--frames debe ser positivo")
    model = args.model.read_bytes()
    runtime = Interpreter(model_content=model, num_threads=1)
    inp, = runtime.get_input_details()
    if inp["shape_signature"][0] == -1:
        runtime.resize_tensor_input(inp["index"], [args.frames, *inp["shape"][1:]], strict=True)
    runtime.allocate_tensors()
    inp, = runtime.get_input_details()
    out, = runtime.get_output_details()
    shape = tuple(inp["shape"])
    if args.labeled:
        with np.load(args.labeled, allow_pickle=False) as data:
            inputs, labels = data["inputs"], data["labels"]
        if inputs.shape[1:] != shape or inputs.ndim != len(shape) + 1 or labels.shape != (len(inputs),):
            parser.error("Dimensiones de datos etiquetados incompatibles")
        if not len(inputs) or labels.dtype.kind not in "iu" or labels.min() < 0 or labels.max() >= out["shape"][-1]:
            parser.error("Etiquetas fuera del vocabulario")
    else:
        inputs = np.random.default_rng(445).uniform(0, 1, (32, *shape)).astype(inp["dtype"])
        labels = None

    def infer(sample):
        runtime.set_tensor(inp["index"], sample)
        runtime.invoke()
        scores = runtime.get_tensor(out["index"]).reshape(-1)
        if not np.isfinite(scores).all():
            raise ValueError("Salida LiteRT no finita")
        return int(scores.argmax())

    infer(inputs[0].astype(inp["dtype"]))
    durations, predictions = [], []
    for sample in inputs:
        start = perf_counter_ns()
        predictions.append(infer(sample.astype(inp["dtype"])))
        durations.append((perf_counter_ns() - start) / 1_000_000)
    report = {"bytes": len(model), "sha256": hashlib.sha256(model).hexdigest(),
              "input": list(map(int, shape)), "output": out["shape"].tolist(),
              "samples": len(inputs), "data": "labeled" if labels is not None else "synthetic",
              "median_host_ms": float(np.median(durations)), "p95_host_ms": float(np.percentile(durations, 95))}
    if labels is not None:
        correct = labels == predictions
        report["top1"] = float(correct.mean())
        report["top1_by_class"] = {int(label): {"samples": int((labels == label).sum()),
                                                "top1": float(correct[labels == label].mean())}
                                   for label in np.unique(labels)}
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
