"""Compare local Spanish ASR on paired digital variations of labeled speech."""
import argparse
import csv
import json
import re
import resource
import statistics
import subprocess
import time
from pathlib import Path

import numpy as np
import sherpa_onnx

RATE = 16000
TEST_TAIL = np.zeros(RATE, dtype=np.float32)


def read_pcm(path):
    return np.frombuffer(
        subprocess.check_output(
            ["ffmpeg", "-nostdin", "-v", "error", "-i", str(path), "-ac", "1", "-ar", str(RATE),
             "-f", "f32le", "-"],
        ),
        dtype=np.float32,
    )


def words(text):
    return re.findall(r"[^\W_]+", text.casefold(), flags=re.UNICODE)


def edits(reference, output):
    """Return substitutions, deletions and insertions from an optimal word alignment."""
    previous = [(0, 0, i) for i in range(len(output) + 1)]
    for i, target in enumerate(reference, 1):
        row = [(0, i, 0)]
        for j, hypothesis in enumerate(output, 1):
            if target == hypothesis:
                row.append(previous[j - 1])
                continue
            sw, dw, iw = previous[j - 1]
            sr, dr, ir = previous[j]
            sh, dh, ih = row[-1]
            row.append(min(((sw + 1, dw, iw), (sr, dr + 1, ir), (sh, dh, ih + 1)), key=sum))
        previous = row
    return previous[-1]


def estimate_f0(pcm):
    values = []
    for index in range(0, len(pcm) - 640, 320):
        frame = pcm[index:index + 640]
        if np.mean(frame ** 2) < .00012:
            continue
        frame = frame - np.mean(frame)
        correlation = np.correlate(frame, frame, "full")[639:]
        peaks = np.flatnonzero((correlation[34:212] > correlation[33:211]) &
                               (correlation[34:212] > correlation[35:213])) + 34
        viable = peaks[correlation[peaks] > correlation[0] * .58]
        if len(viable):
            values.append(RATE / viable[0])
    return round(statistics.median(values), 1) if values else None


def conditions(pcm, rng):
    rms = float(np.sqrt(np.mean(pcm ** 2)))
    noise = rng.normal(size=pcm.size).astype(np.float32)
    scaled_noise = noise * (rms * 10 ** (-8 / 20) / np.sqrt(np.mean(noise ** 2)))
    return {
        "clean": pcm,
        "attenuated_18db": pcm * 10 ** (-18 / 20),
        "noise_8db_snr": np.clip(pcm + scaled_noise, -1, 1),
    }


def load_engine(engine, assets):
    if engine == "kroko":
        folder = assets / "sherpa-onnx-streaming-zipformer-es-kroko-2025-08-06"
        weights = [folder / f"{name}.onnx" for name in ("encoder", "decoder", "joiner")]
        service = sherpa_onnx.OnlineRecognizer.from_transducer(
            tokens=str(folder / "tokens.txt"), encoder=str(weights[0]), decoder=str(weights[1]),
            joiner=str(weights[2]), num_threads=2, enable_endpoint_detection=True,
            rule2_min_trailing_silence=.85, model_type="zipformer2",
        )
    else:
        folder = assets / "sherpa-onnx-whisper-tiny"
        weights = [folder / "tiny-encoder.int8.onnx", folder / "tiny-decoder.int8.onnx"]
        service = sherpa_onnx.OfflineRecognizer.from_whisper(
            encoder=str(weights[0]), decoder=str(weights[1]), tokens=str(folder / "tiny-tokens.txt"),
            language="es", task="transcribe", num_threads=2,
        )
    return service, sum(file.stat().st_size for file in weights)


def decode(service, engine, pcm):
    stream = service.create_stream()
    if engine == "whisper":
        stream.accept_waveform(RATE, pcm)
        service.decode_stream(stream)
        return stream.result.text.strip(), None
    finished = []
    first = None
    source = np.concatenate((pcm, TEST_TAIL))
    for index in range(0, len(source), 1600):
        stream.accept_waveform(RATE, source[index:index + 1600])
        while service.is_ready(stream):
            service.decode_stream(stream)
        output = service.get_result(stream).strip()
        if output and first is None:
            first = round(min(index + 1600, len(source)) * 1000 / RATE)
        if service.is_endpoint(stream):
            if output:
                finished.append(output)
            service.reset(stream)
    stream.input_finished()
    while service.is_ready(stream):
        service.decode_stream(stream)
    output = service.get_result(stream).strip()
    if output:
        finished.append(output)
    return " ".join(finished), first


def run(args):
    start = time.perf_counter()
    service, bytes_in_models = load_engine(args.engine, args.assets)
    initialize_ms = round((time.perf_counter() - start) * 1000, 2)
    rng = np.random.default_rng(461)
    trials = []

    def evaluate(label, profile, condition, reference, pcm):
        started = time.perf_counter()
        cpu_start = time.process_time()
        recognized, first = decode(service, args.engine, pcm)
        elapsed_ms = round((time.perf_counter() - started) * 1000, 2)
        cpu_ms = round((time.process_time() - cpu_start) * 1000, 2)
        target = words(reference)
        subs, deletions, inserts = edits(target, words(recognized))
        trials.append({
            "clip": label, "profile": profile, "condition": condition, "reference_words": len(target),
            "substitutions": subs, "deletions": deletions, "insertions": inserts,
            "first_partial_signal_ms": first, "input_ms": round(len(pcm) * 1000 / RATE, 2),
            "wall_ms": elapsed_ms, "cpu_ms": cpu_ms,
        })

    with args.manifest.open(encoding="utf-8") as file:
        clips = list(csv.DictReader(file, delimiter="\t"))
    profiles = {}
    signals = {}
    for clip in clips:
        pcm = read_pcm(args.manifest.parent / clip["file"])
        signals[clip["id"]] = pcm
        profiles.setdefault(clip["profile"], []).append(estimate_f0(pcm))
        for key, samples in conditions(pcm, rng).items():
            evaluate(clip["id"], clip["profile"], key, clip["reference"], samples)
    speakers = sorted(profiles)
    if len(speakers) == 2:
        gap = np.zeros(5600, dtype=np.float32)
        pairs = [[clip for clip in clips if clip["profile"] == speaker][:2] for speaker in speakers]
        turns = [clip for pair in zip(*pairs) for clip in pair]
        joint = np.concatenate([part for clip in turns for part in (signals[clip["id"]], gap)][:-1])
        evaluate("alternating_readers", "dos_lectores", "gap_350ms",
                 " ".join(clip["reference"] for clip in turns), joint)
    groups = {}
    for trial in trials:
        groups.setdefault((trial["profile"], trial["condition"]), []).append(trial)
    summaries = []
    for (profile, condition), group in sorted(groups.items()):
        total = {name: sum(t[name] for t in group) for name in
                 ("reference_words", "substitutions", "deletions", "insertions")}
        summaries.append({
            "profile": profile, "condition": condition, "clips": len(group), **total,
            "wer": round((total["substitutions"] + total["deletions"] + total["insertions"]) /
                         total["reference_words"], 4),
            "median_rtf": round(statistics.median(t["wall_ms"] / t["input_ms"] for t in group), 4),
        })
    print(json.dumps({"engine": args.engine, "model_bytes": bytes_in_models, "init_ms": initialize_ms,
                      "peak_rss_kib": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
                      "median_f0_hz_by_clip": profiles, "summaries": summaries, "trials": trials}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("engine", choices=("kroko", "whisper"))
    parser.add_argument("assets", type=Path)
    parser.add_argument("manifest", type=Path)
    run(parser.parse_args())
