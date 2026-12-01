#!/usr/bin/env python3
"""Build a small, participant-labelled coordinate set from official PopSign tar streams."""
import argparse
from pathlib import Path
import hashlib
import re
import subprocess
import tarfile
import tempfile
from urllib.request import Request, urlopen

import mediapipe as mp
import numpy as np

from features import encode, sample

SIDE = 384
FPS = 9
PARTICIPANT = re.compile(r"^(?:gtsignstudy)?4a\.(\d+)-", re.IGNORECASE)


def xyz(points):
    return np.asarray([(point.x, point.y, point.z) for point in points], dtype=np.float32)


def features(detector, video, clock):
    matrix = subprocess.run([
        "ffmpeg", "-nostdin", "-v", "error", "-threads", "1", "-filter_threads", "1", "-i", str(video),
        "-vf", f"fps={FPS},scale={SIDE}:{SIDE}:force_original_aspect_ratio=decrease,pad={SIDE}:{SIDE}:(ow-iw)/2:(oh-ih)/2",
        "-frames:v", "36", "-an", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1",
    ], capture_output=True, check=True, timeout=35).stdout
    frames = np.frombuffer(matrix, dtype=np.uint8).reshape((-1, SIDE, SIDE, 3))
    rows = []
    anchor = -10000
    times = [1000 * index // FPS for index in range(len(frames))]
    for rgb, offset in zip(frames, times):
        observed = detector.detect_for_video(mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb), clock + offset)
        pose = observed.pose_landmarks
        if len(observed.face_landmarks) >= 468:
            anchor = offset
        if len(pose) >= 13 and min((pose[11].visibility or 0), (pose[12].visibility or 0)) >= .5 and offset-anchor <= 450:
            rows.append(encode(xyz(pose), xyz(observed.left_hand_landmarks), xyz(observed.right_hand_landmarks)))
        else:
            rows.append(np.zeros(126, np.float32))
    window = sample(rows, times)
    if window is None or ((window[:, 62] + window[:, 125]) > 0).sum() < 6:
        return None
    return window


def run(args):
    vision = mp.tasks.vision
    options = vision.HolisticLandmarkerOptions(
        base_options=mp.tasks.BaseOptions(model_asset_path=str(args.landmarker)),
        running_mode=vision.RunningMode.VIDEO,
        min_pose_detection_confidence=.55,
        min_pose_landmarks_confidence=.55,
        min_hand_landmarks_confidence=.58,
        output_face_blendshapes=False,
    )
    ranges = {"train": args.train_mib, "val": args.eval_mib, "test": args.eval_mib}
    count = 0
    inputs, groups, labels, splits = [], [], [], []
    with vision.HolisticLandmarker.create_from_options(options) as detector, tempfile.TemporaryDirectory() as temp:
        video = Path(temp) / "sample.mp4"
        for entry in args.signs:
            sign, separator, label = entry.partition(":")
            if not separator:
                label = sign
            for split in args.splits:
                mib = ranges[split]
                request = Request(f"https://signdata.cc.gatech.edu/data/popsign_v1_0/game/{split}/{sign}.tar",
                                  headers={"Range": f"bytes=0-{(mib << 20)-1}"})
                saved, seen, full = 0, {}, False
                try:
                    with urlopen(request, timeout=45) as response, tarfile.open(fileobj=response, mode="r|") as archive:
                        for member in archive:
                            match = PARTICIPANT.match(Path(member.name).name)
                            if not member.isfile() or not member.name.endswith(".mp4") or not match:
                                continue
                            signer = hashlib.sha256(("popsign-v1-" + match[1]).encode()).hexdigest()[:20]
                            if seen.get(signer, 0) >= args.per_participant:
                                continue
                            if member.size > 24 * 1024 * 1024:
                                continue
                            with archive.extractfile(member) as source:
                                video.write_bytes(source.read())
                            count += 1
                            try:
                                window = features(detector, video, count * 10000)
                            except (subprocess.SubprocessError, ValueError):
                                continue
                            if window is None:
                                continue
                            inputs.append(window); labels.append(label); splits.append(split); groups.append(signer)
                            saved += 1
                            seen[signer] = seen.get(signer, 0) + 1
                            if saved >= args.max_clips:
                                break
                        else:
                            full = True
                except tarfile.ReadError:
                    if not saved:
                        raise
                print(f"{split:5} {sign:14} {saved:3} clips / {len(seen):2} participants; full range decoded: {full}", flush=True)
    if not inputs:
        raise SystemExit("No usable landmarks")
    np.savez_compressed(args.output, x=np.stack(inputs), labels=labels, participants=groups, splits=splits)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("landmarker", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("signs", nargs="+", help="Archive name or archive:output_label")
    parser.add_argument("--splits", nargs="+", choices=["train", "val", "test"], default=["train", "val", "test"])
    parser.add_argument("--train-mib", type=int, default=128)
    parser.add_argument("--eval-mib", type=int, default=64)
    parser.add_argument("--max-clips", type=int, default=30)
    parser.add_argument("--per-participant", type=int, default=5)
    run(parser.parse_args())
