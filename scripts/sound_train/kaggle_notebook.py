#!/usr/bin/env python3
"""Generate the self-contained Kaggle notebook without creating a remote run."""
import argparse
import json
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("notebook", type=Path)
parser.add_argument("--fsd50k", action="store_true", help="Prepare FSD50K directly from Kaggle mounts")
parser.add_argument("--extended", action="store_true")
parser.add_argument("--low-volume", action="store_true")
args = parser.parse_args()
if args.low_volume and not (args.fsd50k and args.extended):
    parser.error("--low-volume requiere --fsd50k y --extended")
extra = ["--extended"] if args.extended else []
corpus_flags = extra + (["--low-volume"] if args.low_volume else [])
source = Path(__file__).with_name("yamnet_transfer.py").read_text(encoding="utf-8")
cell = f"""from pathlib import Path
import subprocess
import sys

MANIFEST = '/kaggle/input/aurora-audio-corpus/manifest.csv'
YAMNET = '/kaggle/input/yamnet-embeddings/saved_model'
YAMNET_REVISION = ''  # Identificador de la revisión montada, con procedencia verificada.
PROFILE = 'smoke'
if not YAMNET_REVISION.strip():
    raise ValueError('Completá la revisión del extractor YAMNet.')
runner = Path('/kaggle/temp/aurora_yamnet_transfer.py')
runner.parent.mkdir(parents=True, exist_ok=True)
runner.write_text({source!r}, encoding='utf-8')
subprocess.run([sys.executable, str(runner), '--manifest', MANIFEST, '--yamnet', YAMNET,
                '--yamnet-revision', YAMNET_REVISION, '--profile', PROFILE], check=True)
"""
if args.fsd50k:
    preparation = Path(__file__).with_name("fsd50k_corpus.py").read_text(encoding="utf-8")
    cell = f"""from pathlib import Path
import os
import subprocess
import sys

root = Path('/kaggle/input')
work = Path('/kaggle/temp/aurora_hearing')
work.mkdir(parents=True, exist_ok=True)
(work / 'yamnet_transfer.py').write_text({source!r}, encoding='utf-8')
(work / 'fsd50k_corpus.py').write_text({preparation!r}, encoding='utf-8')
extractors = [item.parent for item in root.rglob('saved_model.pb')
              if (item.parent / 'assets/yamnet_class_map.csv').is_file()]
if len(extractors) != 1:
    raise RuntimeError('Se esperaba un único YAMNet SavedModel montado')
os.environ.setdefault('TF_NUM_INTEROP_THREADS', '2')
os.environ.setdefault('TF_NUM_INTRAOP_THREADS', '4')
subprocess.run([sys.executable, str(work / 'fsd50k_corpus.py'), '--input', str(root),
                '--output', str(work / 'corpus'), *{corpus_flags!r}], check=True)
subprocess.run([sys.executable, str(work / 'yamnet_transfer.py'), '--manifest',
                str(work / 'corpus/manifest.csv'), '--yamnet', str(extractors[0]),
                '--yamnet-revision', 'google/yamnet/tensorflow2/yamnet/1', '--profile', 'full', *{extra!r}], check=True)
"""
notebook = {"cells": [{"cell_type": "code", "id": "train-yamnet-head", "execution_count": None,
                       "metadata": {}, "outputs": [], "source": cell.splitlines(keepends=True)}],
            "metadata": {"kernelspec": {"display_name": "Python 3", "language": "python", "name": "python3"}},
            "nbformat": 4, "nbformat_minor": 5}
args.notebook.write_text(json.dumps(notebook, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
