"""Offline, untrained quick-check evaluation. TSV header: path, expected (BELL/IMPACT/CLAP/BARK/CRY/PHONE/NONE).
Use mono/stereo PCM16 WAV files up to eight seconds. Use NONE for negatives. No audio leaves this machine.
"""
import argparse
import base64
import csv
import hashlib
import math
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZipFile

import numpy as np
from scipy.io.wavfile import read
from scipy.signal import resample_poly

JAVA = Path(__file__).resolve().parents[2] / "app/src/main/java/com/despertadorflash"
MODEL = "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"
TARGETS = {"BELL", "IMPACT", "CLAP", "BARK", "CRY", "PHONE", "NONE"}


def audio(path):
    rate, pcm = read(path)
    if pcm.dtype != np.int16 or not 0 < len(pcm) <= 8 * rate or pcm.ndim > 2:
        raise ValueError("Expected up to 8 s of PCM16")
    pcm = pcm.astype(np.float32) / 32768
    if pcm.ndim == 2:
        if pcm.shape[1] != 2:
            raise ValueError("Expected mono or stereo")
        pcm = pcm.mean(axis=1)
    divisor = math.gcd(rate, 16000)
    signal = resample_poly(pcm, 16000 // divisor, rate // divisor)
    return np.pad(signal, (0, 144000 - len(signal))).astype("<f4")


def evaluate(classes, pcm, labels, predict):
    lines = [base64.b64encode(pcm.tobytes()).decode("ascii")]
    for start in range(0, len(pcm) - 15600 + 1, 7680):
        scores = predict(pcm[start:start + 15600])
        if len(scores) != 521 or not np.isfinite(scores).all():
            raise ValueError("Incomplete model output")
        row = [str(start // 16)]
        for name, value in zip(labels, scores, strict=True):
            row.extend((name, str(float(value))))
        lines.append("\t".join(row))
    result = subprocess.run(["java", "-cp", str(classes), "com.despertadorflash.QuickReplay"],
                            input="\n".join(lines) + "\n\n", text=True, encoding="utf-8",
                            capture_output=True, check=True)
    return set(filter(bool, result.stdout.strip().split(",")))


def main():
    from ai_edge_litert.interpreter import Interpreter
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("manifest", type=Path)
    args = parser.parse_args()
    if hashlib.sha256(args.model.read_bytes()).hexdigest() != MODEL:
        raise ValueError("Unexpected YAMNet version")
    with ZipFile(args.model) as model:
        labels = model.read("yamnet_label_list.txt").decode().splitlines()
    runtime = Interpreter(model_path=str(args.model), num_threads=1)
    runtime.allocate_tensors()

    def predict(frame):
        runtime.set_tensor(runtime.get_input_details()[0]["index"], frame)
        runtime.invoke()
        return runtime.get_tensor(runtime.get_output_details()[0]["index"]).ravel()

    sources = ["SoundAudioCapturePolicy", "SoundPeak", "SoundEvidence", "SoundLabelsEs",
               "SoundEventGate", "SoundEventFamily", "SoundCheck"]
    with tempfile.TemporaryDirectory() as classes, args.manifest.open(encoding="utf-8") as source:
        subprocess.run(["javac", "-encoding", "UTF-8", "-d", classes,
                        *(JAVA / (name + ".java") for name in sources),
                        Path(__file__).with_name("QuickReplay.java")], check=True)
        print("row\texpected\thit\textras")
        for index, row in enumerate(csv.DictReader(source, delimiter="\t"), 1):
            expected = row["expected"]
            if expected not in TARGETS:
                raise ValueError(f"Unknown target at row {index}")
            found = evaluate(classes, audio(args.manifest.parent / row["path"]), labels, predict)
            hit = not found if expected == "NONE" else expected in found
            print(index, expected, int(hit), ",".join(sorted(found - {expected})), sep="\t")


if __name__ == "__main__":
    main()
