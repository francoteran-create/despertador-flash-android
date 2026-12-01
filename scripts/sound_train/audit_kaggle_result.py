#!/usr/bin/env python3
"""Verify the previous audio training ZIP mounted in a separate Kaggle CPU session."""
from pathlib import Path
from statistics import mean
from time import perf_counter_ns
import hashlib
import json
import zipfile

import numpy as np
import tensorflow as tf

archives = list(Path('/kaggle/input').rglob('AURORA_YAMNET_TRANSFER.zip'))
assert len(archives) == 1
with zipfile.ZipFile(archives[0]) as archive:
    required = {"manifest.json", "metrics.json", "model.tflite"}
    names = set(archive.namelist())
    assert required <= names <= required | {"ATTRIBUTION.txt"} and len(names) == len(archive.namelist())
    assert archive.testzip() is None
    manifest = json.loads(archive.read('manifest.json'))
    report = json.loads(archive.read('metrics.json'))
    weights = archive.read('model.tflite')
assert report['profile'] == manifest['profile'] == 'full'
assert manifest['bytes'] == len(weights) and manifest['sha256'] == hashlib.sha256(weights).hexdigest()
runtime = tf.lite.Interpreter(model_content=weights, num_threads=1)
runtime.allocate_tensors()
inp, = runtime.get_input_details()
out, = runtime.get_output_details()
assert inp['shape'].tolist() == manifest['input'] and out['shape'].tolist() == manifest['output']
rng = np.random.default_rng(446)
durations = []
for index in range(129):
    runtime.set_tensor(inp['index'], rng.uniform(0, 1, size=inp['shape']).astype(np.float32))
    start = perf_counter_ns()
    runtime.invoke()
    elapsed = (perf_counter_ns() - start) / 1_000_000
    assert np.isfinite(runtime.get_tensor(out['index'])).all()
    if index:
        durations.append(elapsed)
print('AURORA_AUDIT_MANIFEST ' + json.dumps({
    'bytes': len(weights), 'sha256': manifest['sha256'], 'epochs': len(report['loss']['loss']),
    'profile': report['profile'], 'clips': report['clip_counts'], 'thresholds': manifest['thresholds'],
    'head_cpu_median_ms': float(np.median(durations)), 'head_cpu_p95_ms': float(np.percentile(durations, 95)),
}), flush=True)
for key in ('yamnet', 'specialized'):
    info = report[key]
    print('AURORA_AUDIT_METRICS ' + json.dumps({
        'engine': key,
        'macro_f1': mean(item['f1'] for item in info['all'].values()),
        'recall_by_condition': {name: {'clips': stats['clips'], 'recall': mean(
            item['recall'] for item in stats['metrics'].values() if item['tp'] + item['fn'])}
            for name, stats in info['by_condition'].items() if name != 'hard_negative'},
        'hard_negative_hours': info['hard_negative_hours'],
        'hard_negative_proposals_per_hour': info['hard_negative_tag_proposals_per_hour'],
        'all_present_detected': info['all_present_detected'],
        'polyphonic_clips': info['polyphonic_clips'],
        'all': info['all'],
    }), flush=True)
