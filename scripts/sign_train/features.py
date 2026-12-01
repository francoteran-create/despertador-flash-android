"""Feature layout shared with SignTemporal on Android."""
import numpy as np

STEPS = 20
FEATURES = 126
SPAN = 1750


def encode(pose, left, right, aspect=1.0):
    row = np.zeros(FEATURES, dtype=np.float32)
    shoulder_a, shoulder_b = pose[11:13]
    width = np.hypot((shoulder_a[0] - shoulder_b[0]) * aspect, shoulder_a[1] - shoulder_b[1])
    if not np.isfinite(width) or width < .055:
        return row
    torso = (shoulder_a + shoulder_b) * .5
    for offset, hand in ((0, left), (63, right)):
        if hand.shape != (21, 3) or not np.isfinite(hand).all():
            continue
        wrist = hand[0]
        if not ((0 <= wrist[:2]) & (wrist[:2] <= 1)).all():
            continue
        difference = hand[9] - wrist
        scale = np.hypot(difference[0] * aspect, difference[1])
        if scale < .018:
            continue
        values = row[offset:offset + 62]
        values[:2] = (wrist[:2] - torso[:2]) * np.array([aspect, 1]) / width
        values[2:] = (((hand[1:] - wrist) * np.array([aspect, 1, aspect * .5])) / scale).ravel()
        np.clip(values, -3, 3, out=values)
        row[offset + 62] = 1
    return row


def sample(rows, times):
    """Nearest timestamps in a bounded centered window; preserves empty-hand frames."""
    if len(rows) < 6:
        return None
    times = np.asarray(times, dtype=np.int64)
    if times[-1] - times[0] < 450:
        return None
    center = (times[0] + times[-1]) / 2
    radius = min(SPAN / 2, (times[-1] - times[0]) / 2)
    targets = np.linspace(center - radius, center + radius, STEPS)
    return np.asarray(rows, dtype=np.float32)[np.abs(times[:, None] - targets).argmin(axis=0)]
