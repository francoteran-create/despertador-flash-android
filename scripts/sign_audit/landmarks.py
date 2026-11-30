#!/usr/bin/env python3
"""Host smoke test of the shipped landmark model with still fixtures replayed in VIDEO mode."""
import argparse
from collections import Counter
import hashlib
from pathlib import Path
from resource import RUSAGE_SELF, getrusage
from statistics import median
from time import perf_counter

from PIL import Image
import mediapipe as mp
import numpy as np
from mediapipe.tasks.python.core import base_options
from mediapipe.tasks.python.vision import holistic_landmarker as holistic
from mediapipe.tasks.python.vision.core.vision_task_running_mode import VisionTaskRunningMode


def check(model, image_path):
    image = Image.open(image_path).convert("RGB")
    image.thumbnail((640, 480))
    frame = mp.Image(image_format=mp.ImageFormat.SRGB, data=np.array(image))
    opts = holistic.HolisticLandmarkerOptions(
        base_options=base_options.BaseOptions(model_asset_path=str(model)),
        running_mode=VisionTaskRunningMode.VIDEO,
        min_pose_detection_confidence=.55,
        min_pose_landmarks_confidence=.55,
        min_hand_landmarks_confidence=.58,
        output_face_blendshapes=True,
    )
    durations, points = [], Counter()
    frames_with_human_anchor = 0
    last_face = -1000
    with holistic.HolisticLandmarker.create_from_options(opts) as detector:
        for i in range(24):
            begin = perf_counter()
            result = detector.detect_for_video(frame, 90 * i)
            durations.append(1000 * (perf_counter() - begin))
            face = len(result.face_landmarks)
            if face >= 468:
                last_face = 90 * i
            if 90 * i - last_face <= 450 and (result.left_hand_landmarks or result.right_hand_landmarks):
                frames_with_human_anchor += 1
            points[(len(result.pose_landmarks), len(result.left_hand_landmarks),
                    len(result.right_hand_landmarks), face, len(result.face_blendshapes or []))] += 1
    print(f"{image_path.name}\t{image.size}\t{dict(points)}\t"
          f"human anchor and hand {frames_with_human_anchor}/24\tfirst {durations[0]:.1f} ms\tmedian {median(durations[1:]):.1f} ms")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("fixtures", type=Path, nargs="+")
    args = parser.parse_args()
    print(f"model sha256: {hashlib.sha256(args.model.read_bytes()).hexdigest()}")
    print("points order: pose, left hand, right hand, face landmarks, facial scores")
    for fixture in args.fixtures:
        check(args.model, fixture)
    print(f"peak host RSS: {getrusage(RUSAGE_SELF).ru_maxrss / 1024:.1f} MiB (Linux)")
