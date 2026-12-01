#!/usr/bin/env python3
"""Generate the self-contained Kaggle notebook without creating a remote run."""
import argparse
import json
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("notebook", type=Path)
args = parser.parse_args()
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
notebook = {"cells": [{"cell_type": "code", "id": "train-yamnet-head", "execution_count": None,
                       "metadata": {}, "outputs": [], "source": cell.splitlines(keepends=True)}],
            "metadata": {"kernelspec": {"display_name": "Python 3", "language": "python", "name": "python3"}},
            "nbformat": 4, "nbformat_minor": 5}
args.notebook.write_text(json.dumps(notebook, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
