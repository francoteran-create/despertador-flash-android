"""Generate a reproducible offline CPU comparison from one licensed portrait."""
import argparse
import json
import resource
import statistics
import subprocess
import sys
import time
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont, ImageOps
from ai_edge_litert.interpreter import Interpreter

SIZE = 384


def resized(photo, size):
    return ImageOps.fit(photo.convert("RGB"), (size, size), method=Image.Resampling.LANCZOS, centering=(.5, .40))


def network(path, threads):
    interpreter = Interpreter(model_path=str(path), num_threads=threads)
    interpreter.allocate_tensors()
    return interpreter


def invoke(model, *inputs):
    for detail, value in zip(model.get_input_details(), inputs, strict=True):
        model.set_tensor(detail["index"], value)
    model.invoke()
    return model.get_tensor(model.get_output_details()[0]["index"])


def tensor(image, size):
    return np.asarray(resized(image, size), dtype=np.float32)[None, ...] / 255


def rgb(array):
    return Image.fromarray(np.uint8(np.clip(array, 0, 1) * 255 + .5))


def neon_style(size=SIZE):
    """Original drawn palette. It can also be replaced by a licensed style reference."""
    canvas = Image.new("RGB", (size, size), "#0b1026")
    draw = ImageDraw.Draw(canvas)
    palette = ["#162447", "#22397c", "#752f96", "#24aaf2", "#32f7ea", "#f63dba", "#ffd0ed"]
    for i, color in enumerate(palette):
        inset = size * (.03 + i * .058)
        draw.rounded_rectangle((inset, inset, size - inset, size - inset), radius=size * .18,
                               outline=color, width=max(3, size // 52))
        x = size * (.10 + i * .12)
        draw.line([(x - size * .13, size), (x + size * .24, 0)], fill=color, width=size // 44)
    draw.ellipse((size * .25, size * .25, size * .75, size * .75), fill="#7648ac", outline="#f833a2", width=9)
    draw.polygon([(size*.51, size*.28), (size*.67, size*.49), (size*.51, size*.70),
                  (size*.35, size*.49)], fill="#24aee4")
    return canvas


def composite(photo, model):
    mask = invoke(model, tensor(photo, 256))[0, :, :, 0]
    # Smooth the mask edge and retain measured photo luminance for facial detail.
    alpha = Image.fromarray(np.uint8(np.clip((mask - .30) / .45, 0, 1) * 255))
    alpha = alpha.resize((SIZE, SIZE), Image.Resampling.BICUBIC).filter(ImageFilter.GaussianBlur(.65))
    portrait = ImageEnhance.Contrast(ImageEnhance.Color(resized(photo, SIZE)).enhance(.74).filter(
        ImageFilter.SMOOTH_MORE)).enhance(1.16)
    portrait = ImageOps.posterize(portrait, 5)
    shadow = ImageOps.colorize(ImageOps.grayscale(portrait), "#10152e", "#ffd8ef", "#8347a7")
    portrait = Image.blend(portrait, shadow, .30)
    glow = alpha.filter(ImageFilter.MaxFilter(13)).filter(ImageFilter.GaussianBlur(7))
    rim = alpha.filter(ImageFilter.MaxFilter(5))
    background = Image.blend(neon_style(), Image.new("RGB", portrait.size, "#0b1026"), .52)
    background = Image.composite(Image.new("RGB", portrait.size, "#624be5"), background, glow)
    background = Image.composite(Image.new("RGB", portrait.size, "#37e0e7"), background, rim)
    return Image.composite(portrait, background, alpha)


def benchmark(args):
    photo = Image.open(args.photo)
    start = time.perf_counter()
    if args.method == "mediapipe":
        segmenter = network(args.models / "selfie_segmenter.tflite", args.threads)
        infer = lambda: composite(photo, segmenter)
    else:
        predict = network(args.models / f"{args.method}_prediction.tflite", args.threads)
        transfer = network(args.models / f"{args.method}_transfer.tflite", args.threads)
        style = invoke(predict, tensor(neon_style(), 256))
        infer = lambda: rgb(invoke(transfer, tensor(photo, SIZE), style)[0])
    result = infer()
    cold_ms = 1000 * (time.perf_counter() - start)
    times = []
    for _ in range(args.trials):
        start = time.perf_counter()
        result = infer()
        times.append(1000 * (time.perf_counter() - start))
    output = args.output / f"{args.method}.webp"
    result.save(output, quality=90, method=6)
    print(json.dumps({
        "cold_ms": round(cold_ms, 2), "median_ms": round(statistics.median(times), 2),
        "peak_rss_kib": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
        "webp_bytes": output.stat().st_size,
    }))


def montage(args):
    items = [("Foto de referencia", resized(Image.open(args.photo), SIZE))]
    labels = {"mediapipe": "MediaPipe + recorte", "int8": "Magenta INT8", "fp16": "Magenta FP16"}
    metrics = {}
    for method, label in labels.items():
        call = [sys.executable, __file__, str(args.photo), str(args.models), str(args.output), "--method", method,
                "--trials", str(args.trials), "--threads", str(args.threads)]
        metrics[method] = json.loads(subprocess.check_output(call, text=True))
        items.append((label, Image.open(args.output / f"{method}.webp")))
    (args.output / "metrics.json").write_text(json.dumps(metrics, indent=2) + "\n")
    grid = Image.new("RGB", (2 * (SIZE + 16) + 16, 2 * (SIZE + 51) + 16), "#101527")
    draw = ImageDraw.Draw(grid)
    for i, (label, image) in enumerate(items):
        x = 16 + i % 2 * (SIZE + 16)
        y = 16 + i // 2 * (SIZE + 51)
        grid.paste(image, (x, y))
        draw.text((x + 1, y + SIZE + 7), label, fill="#c9f7ff", font=ImageFont.load_default(size=19))
    grid.save(args.output / "comparativa.webp", quality=91, method=6)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("photo", type=Path)
    parser.add_argument("models", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--method", choices=("mediapipe", "int8", "fp16"))
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--trials", type=int, default=9)
    options = parser.parse_args()
    options.output.mkdir(parents=True, exist_ok=True)
    if options.method:
        benchmark(options)
    else:
        montage(options)
