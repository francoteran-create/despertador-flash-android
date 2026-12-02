import csv
from pathlib import Path
import unittest


class AslSpanishVocabularyTest(unittest.TestCase):
    def test_all_output_indices_have_unique_gloss_and_spanish_text(self):
        path = Path(__file__).resolve().parents[2] / "app/src/main/assets/sign/reference/asl250_es.tsv"
        with path.open(encoding="utf-8") as stream:
            rows = list(csv.DictReader(stream, delimiter="\t"))
        self.assertEqual(list(range(250)), [int(row["index"]) for row in rows])
        self.assertEqual(250, len({row["asl_gloss"] for row in rows}))
        self.assertTrue(all(row["es_AR"].strip() for row in rows))
        self.assertEqual("Sí", next(row["es_AR"] for row in rows if row["asl_gloss"] == "yes"))
