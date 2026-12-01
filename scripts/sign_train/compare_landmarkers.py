#!/usr/bin/env python3
"""Compare host landmark latency on the same stills; repeat images to measure warm tracking."""
import argparse
import json
from pathlib import Path
from resource import RUSAGE_SELF, getrusage
from time import perf_counter

from PIL import Image, ImageOps
import mediapipe as mp
import numpy as np


def main(args):
    vision = mp.tasks.vision
    base = mp.tasks.BaseOptions(model_asset_path=str(args.model))
    if args.detector == "holistic":
        detector = vision.HolisticLandmarker.create_from_options(vision.HolisticLandmarkerOptions(
            base_options=base, running_mode=vision.RunningMode.VIDEO, output_face_blendshapes=True))
    else:
        detector = vision.HandLandmarker.create_from_options(vision.HandLandmarkerOptions(
            base_options=base, running_mode=vision.RunningMode.VIDEO, num_hands=2))
    reports = []
    with detector:
        for index, fixture in enumerate(args.images):
            image = ImageOps.pad(Image.open(fixture).convert("RGB"), (640, 480))
            picture = mp.Image(image_format=mp.ImageFormat.SRGB, data=np.asarray(image))
            latencies = []
            hands = 0
            for i in range(24):
                start = perf_counter()
                result = detector.detect_for_video(picture, index * 5000 + i * 100)
                latencies.append((perf_counter() - start) * 1000)
                hands += int(bool(result.left_hand_landmarks or result.right_hand_landmarks)
                             if args.detector == "holistic" else bool(result.hand_landmarks))
            reports.append({"fixture": fixture.name, "hand_frames": hands, "frames": len(latencies),
                            "median_ms": float(np.median(latencies[1:]))})
    print(json.dumps({"detector": args.detector, "bytes": args.model.stat().st_size,
                      "host_peak_rss_mib": getrusage(RUSAGE_SELF).ru_maxrss / 1024, "reports": reports}, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("detector", choices=["holistic", "hands"])
    parser.add_argument("model", type=Path)
    parser.add_argument("images", nargs="+", type=Path)
    main(parser.parse_args())
