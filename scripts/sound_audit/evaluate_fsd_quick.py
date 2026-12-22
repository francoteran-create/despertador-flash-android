"""Run the six quick checks on licensed FSD50K eval files. No training or app assets."""
import argparse
from collections import defaultdict, Counter
import csv
import hashlib
import json
from pathlib import Path
import sys
import subprocess
import tempfile
import wave

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "sound_train"))
from fsd50k_corpus import license_id


def select(root):
    info = json.loads((root / "FSD50K.metadata/eval_clips_info_FSD50K.json").read_text())
    rows = defaultdict(list)
    with (root / "FSD50K.ground_truth/eval.csv").open() as table:
        for sample in csv.DictReader(table):
            key = sample["fname"]
            meta = info.get(key, {})
            if not key.isdigit() or not meta.get("uploader") or not license_id(meta.get("license", "")):
                continue
            tags = set(sample["labels"].split(","))
            targets = [name for name, group in [
                ("BELL", {"Doorbell"}), ("IMPACT", {"Knock"}),
                ("CLAP", {"Clapping", "Applause"}), ("BARK", {"Bark"}),
                ("CRY", {"Crying_and_sobbing"}), ("PHONE", {"Telephone"}),
            ] if group & tags]
            if not targets and tags & {"Speech", "Rain", "Engine", "Music", "Water", "Wind"}:
                targets = ["NONE"]
            if len(targets) == 1:
                rows[targets[0]].append((key, meta["uploader"].casefold()))
    for name, candidates in sorted(rows.items()):
        counts = Counter()
        for key, author in sorted(candidates, key=lambda item: int(item[0])):
            path = root / "FSD50K.eval_audio" / (key + ".wav")
            if counts[author] >= 2:
                continue
            with wave.open(str(path), "rb") as wav:
                if wav.getsampwidth() != 2 or not 0 < wav.getnframes() <= 8 * wav.getframerate():
                    continue
            yield name, path
            counts[author] += 1
            if sum(counts.values()) >= (80 if name == "NONE" else 30):
                break


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("corpus", type=Path)
    cli.add_argument("model", type=Path)
    args = cli.parse_args()
    selected = list(select(args.corpus.resolve()))
    if not selected:
        raise RuntimeError("No eligible files")
    with tempfile.TemporaryDirectory() as tmp:
        manifest = Path(tmp) / "eval.tsv"
        manifest.write_text("path\texpected\n" + "".join(f"{p}\t{target}\n" for target,p in selected))
        digest = hashlib.sha256("\n".join(f"{t} {p.name}" for t,p in selected).encode()).hexdigest()
        print("Selection:", digest, Counter(t for t,_ in selected), flush=True)
        result = subprocess.run([sys.executable, str(Path(__file__).with_name("replay_quick.py")),
                                 str(args.model), str(manifest)], check=True, text=True, stdout=subprocess.PIPE)
        hits, totals = Counter(), Counter()
        extras = defaultdict(Counter)
        for row, (target, path) in zip(csv.DictReader(result.stdout.splitlines(), delimiter="\t"),
                                       selected, strict=True):
            if row["expected"] != target:
                raise ValueError("Mismatched results")
            totals[target] += 1
            hits[target] += int(row["hit"])
            extras[target].update(filter(bool, row["extras"].split(",")))
        for target in ("BELL", "IMPACT", "CLAP", "BARK", "CRY", "PHONE", "NONE"):
            print(f"{target} {hits[target]}/{totals[target]} extras={dict(extras[target])}")


if __name__ == "__main__":
    main()
