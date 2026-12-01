import ast
from collections import Counter, defaultdict
from hashlib import sha256
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from types import SimpleNamespace
from contextlib import redirect_stdout
from unittest.mock import patch
from zipfile import ZipFile

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import kaggle_notebook as kg
from train_ctc import COLUMNS, Entry, decode, edit, evaluate, min_ctc_frames, select_rows, split_people, vectorize, window


class CoordinatesTests(unittest.TestCase):
    def test_holdouts_disjoint_and_smoke_limits_shards(self):
        rows = [Entry(person * 10 + i, str(person), f"shard-{person}-{i % 2}", "aa")
                for person in range(20) for i in range(8)]
        splits = split_people(rows)
        self.assertEqual(splits, split_people(reversed(rows)))
        self.assertEqual(set(splits.values()), {"train", "val", "test"})
        selected = select_rows(rows, splits, 3)
        self.assertLessEqual(len({item.shard for item in selected}), 9)
        self.assertTrue(all(value <= 3 for value in Counter(item.participant for item in selected).values()))
        self.assertEqual({splits[item.participant] for item in selected}, {"train", "val", "test"})

    def test_geometry_preserves_handedness_gaps_and_padding(self):
        raw = np.full((22, len(COLUMNS)), np.nan, np.float32)
        raw[:, 126:] = [.25, .50, .75, .50]
        base = np.asarray([[.33 + .01 * j, .45, .01 * j] for j in range(21)]).ravel()
        raw[2:18, :63] = base
        raw[7, :63] = np.nan
        sample = vectorize(raw)
        self.assertEqual(sample[:, 62].sum(), 15)
        self.assertEqual(sample[:, 125].sum(), 0)
        self.assertEqual(sample[7, 62], 0)
        self.assertAlmostEqual(sample[2, 0], -.34, places=4)
        tensor, length = window(sample, 24, 1)
        self.assertEqual(length, 16)
        self.assertEqual(tensor.shape, (24, 126))
        self.assertFalse(tensor[length:].any())
        self.assertIsNone(window(np.zeros_like(sample), 24, 2))

    def test_ctc_handles_repeats_blanks_substitution_and_rejection(self):
        logits = np.full((7, 3), -5.0, np.float32)
        logits[range(7), [0, 0, 2, 0, 1, 1, 2]] = 5.0
        text, score = decode(logits, 7, ["a", "b"])
        self.assertEqual(text, "aab")
        self.assertGreater(score, .99)
        self.assertEqual(min_ctc_frames("aab"), 4)
        substitutions = defaultdict(Counter)
        self.assertEqual(edit("ab", "aa", substitutions), 1)
        self.assertEqual(substitutions["b"]["substitutions"], 1)
        stats = evaluate([("ab", "ab", .8), ("ab", "aa", .4)], threshold=.6, detail=True)
        self.assertEqual((stats["accepted"], stats["rejected"], stats["exact"]), (1, 1, 1))
        self.assertEqual(stats["cer"], .25)


class ArtifactsTests(unittest.TestCase):
    def test_generated_notebook_is_self_contained_and_privacy_is_explicit(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp)
            kg.build_folder(path, "smoke", "owner/private-notebook", {"is_private": "true", "title": "Private"})
            config = json.loads((path / "kernel-metadata.json").read_text())
            self.assertTrue(config["is_private"])
            self.assertFalse(config["enable_internet"])
            self.assertEqual(config["competition_sources"], ["asl-fingerspelling"])
            code = "".join(json.loads((path / kg.NOTEBOOK_FILE).read_text())["cells"][1]["source"])
            parsed = ast.parse(code)
            self.assertIn(kg.SOURCE.read_text(), [node.value for node in ast.walk(parsed) if isinstance(node, ast.Constant)])
            self.assertFalse("KAGGLE_API_TOKEN" in code)

    def test_public_notebook_refuses_update(self):
        args = SimpleNamespace(notebook="owner/private", profile="smoke")
        with tempfile.TemporaryDirectory() as temp:
            def fake_pull(_args, *command):
                pulled = Path(command[command.index("-p") + 1])
                (pulled / "kernel-metadata.json").write_text(json.dumps({"id": "owner/private", "is_private": False}))
            target = Path(temp) / "target"
            with patch.object(kg, "kaggle", side_effect=fake_pull) as cli:
                with self.assertRaises(ValueError):
                    kg.prepare_remote(args, target)
                self.assertEqual(cli.call_count, 1)
            self.assertFalse(target.exists())

    def test_run_pins_version_for_polling_and_collection(self):
        args = SimpleNamespace(notebook="owner/slug", save_only=False, run_timeout=600,
                               wait=False, collect=Path("/unused"))
        response = SimpleNamespace(stdout="Kernel version 7 successfully pushed. Please check progress at Kaggle")
        with patch.object(kg, "prepare_remote", side_effect=lambda _args, target: target), \
                patch.object(kg, "kaggle", return_value=response), \
                patch.object(kg, "monitor", side_effect=lambda current: self.assertEqual("owner/slug/7", current.notebook)), \
                patch.object(kg, "download", side_effect=lambda current: self.assertEqual("owner/slug/7", current.notebook)), \
                redirect_stdout(io.StringIO()):
            kg.run_private(args)

    def test_candidate_zip_verifies_hash_and_keeps_smoke_separate(self):
        body = b"\x00\x00\x00\x00TFL3synthetic-fixture"
        card = {"schema": 1, "kind": "asl-fingerspelling-ctc", "locale": "ase", "profile": "smoke",
                "alphabet": ["a", "b"], "blank_index": 2, "sha256": sha256(body).hexdigest(),
                "bytes": len(body), "input": {"shape": [1, 24, 126]}, "output": {"shape": [1, 24, 3]}}
        evidence = {"profile": "smoke", "partition_unit": "participant",
                    "litert_test": {"clips": 2, "cer": .5}, "android_live_validation": "pending"}
        with tempfile.TemporaryDirectory() as temp:
            output = Path(temp) / "candidate.zip"
            with ZipFile(output, "w") as z:
                z.writestr("model.tflite", body)
                z.writestr("manifest.json", json.dumps(card))
                z.writestr("metrics.json", json.dumps(evidence))
                z.writestr("NOTICE.txt", "Kaggle")
            with redirect_stdout(io.StringIO()):
                kg.verify(output, "smoke")
            with self.assertRaises(ValueError):
                kg.verify(output, "full")


if __name__ == "__main__":
    unittest.main()
