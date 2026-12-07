"""Split the pinned Hand Landmarker around the identical weights in Gesture Recognizer."""
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile

LANDMARKS = "hand_landmarks_detector.tflite"
GESTURE_LANDMARK_OFFSET = 2_340_044
LANDMARK_BYTES = 5_478_949


def shared_weights(gesture):
    with ZipFile(BytesIO(gesture)) as container:
        hands = container.read("hand_landmarker.task")
    with ZipFile(BytesIO(hands)) as container:
        weights = container.read(LANDMARKS)
    end = GESTURE_LANDMARK_OFFSET + LANDMARK_BYTES
    if gesture[GESTURE_LANDMARK_OFFSET:end] != weights:
        raise ValueError("La ubicación de los pesos de Gesture Recognizer cambió.")
    return weights


def main():
    assets = Path("app/src/main/assets")
    hand = assets / "sign/hand_landmarker.task"
    if not hand.is_file():
        raise SystemExit("Prepará primero el modelo original Hand Landmarker.")
    task = hand.read_bytes()
    weights = shared_weights((assets / "gestures/gesture_recognizer.task").read_bytes())
    start = task.find(weights)
    if start < 0 or task.find(weights, start + 1) >= 0:
        raise ValueError("El bloque de pesos compartidos debe aparecer exactamente una vez.")
    (assets / "sign/hand_model_prefix.bin").write_bytes(task[:start])
    (assets / "sign/hand_model_suffix.bin").write_bytes(task[start + len(weights):])
    hand.unlink()


if __name__ == "__main__":
    main()
