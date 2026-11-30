#!/usr/bin/env python3
"""Replay labelled WAVs through the shipped float YAMNet and the actual Java policies."""
import argparse
import csv
import math
from pathlib import Path
from statistics import median
import subprocess
from tempfile import TemporaryDirectory
from time import perf_counter
from zipfile import ZipFile

import numpy as np
from ai_edge_litert.interpreter import Interpreter
from scipy.io.wavfile import read
from scipy.signal import resample_poly

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "app/src/main/java/com/despertadorflash"
WINDOW, RATE = 15600, 16000


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("manifest", type=Path, help="TSV with path, expected (exact Spanish label); headers required")
    args = parser.parse_args()
    with args.manifest.open() as source:
        clips = list(csv.DictReader(source, delimiter="\t"))
    with ZipFile(args.model) as model:
        labels = model.read("yamnet_label_list.txt").decode().splitlines()
    runtime = Interpreter(model_path=str(args.model), num_threads=1)
    runtime.allocate_tensors()
    model_input = runtime.get_input_details()[0]
    model_output = runtime.get_output_details()[0]
    assert model_input["shape"].tolist() == [WINDOW]
    assert model_output["shape"].tolist() == [1, len(labels)] and len(labels) == 521
    requests, evidence, costs = [], [], []
    for clip in clips:
        rate, frames = read(args.manifest.parent / clip["path"])
        if frames.dtype != np.int16:
            raise ValueError("Use 16-bit PCM WAV")
        pcm = frames.astype(np.float32) / 32768
        if pcm.ndim == 2:
            pcm = pcm.mean(axis=1)
        divisor = math.gcd(rate, RATE)
        pcm = resample_poly(pcm, RATE // divisor, rate // divisor)
        peak = float(np.abs(pcm).max())
        rms = float(np.sqrt(np.mean(pcm**2)))
        for hop in (WINDOW, 7680):
            starts = list(range(0, max(len(pcm) - WINDOW, 0) + 1, hop))
            if starts[-1] + WINDOW < len(pcm):
                starts.append(starts[-1] + hop)
            for start in starts:
                audio = pcm[start:start + WINDOW]
                runtime.set_tensor(model_input["index"], np.pad(audio, (0, WINDOW - len(audio))))
                then = perf_counter()
                runtime.invoke()
                costs.append(perf_counter() - then)
                scores = runtime.get_tensor(model_output["index"])[0]
                time = (start + WINDOW) * 1000 // RATE
                pairs = (f"{name}\t{score:.8f}" for name, score in zip(labels, scores))
                requests.append(f"{time}\t" + "\t".join(pairs))
            requests.append("")
            evidence.append((clip, hop, len(starts), rms, peak))
    with TemporaryDirectory() as build:
        classes = [JAVA / (name + ".java") for name in
                   ("SoundEvidence", "SoundLabelsEs", "SoundEventGate", "SoundEventFamily")]
        subprocess.run(["javac", "-encoding", "UTF-8", "-d", build, *classes,
                        Path(__file__).with_name("Replay.java")], check=True)
        completed = subprocess.run(["java", "-cp", build, "com.despertadorflash.Replay"], text=True,
                                   input="\n".join(requests) + "\n", capture_output=True, check=True)
    print("archivo\tetiqueta\tsalto\tventanas\tRMS dBFS\tpico dBFS\t4.40\t4.41")
    for (clip, hop, count, rms, peak), found in zip(evidence, completed.stdout.splitlines(), strict=True):
        print(f"{clip['path']}\t{clip['expected']}\t{hop}\t{count}\t{dbfs(rms):.1f}\t{dbfs(peak):.1f}\t{found}")
    print(f"# Mediana de inferencia en host por ventana: {1000 * median(costs):.2f} ms; {len(costs)} inferencias")


def dbfs(amplitude):
    return 20 * math.log10(max(amplitude, 0.000001))


if __name__ == "__main__":
    main()
