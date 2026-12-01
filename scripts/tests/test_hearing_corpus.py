import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "sound_train"))
from fsd50k_corpus import label_clip, license_id


class HearingCorpusTests(unittest.TestCase):
    def test_only_commercial_licenses_from_metadata_are_accepted(self):
        self.assertEqual(license_id("http://creativecommons.org/publicdomain/zero/1.0/"), "CC0-1.0")
        self.assertEqual(license_id("https://creativecommons.org/licenses/by/3.0/"), "CC-BY-3.0")
        self.assertIsNone(license_id("https://creativecommons.org/licenses/by-nc/3.0/"))
        self.assertIsNone(license_id("https://creativecommons.org/licenses/sampling+/1.0/"))
        self.assertIsNone(license_id("https://other.example/licenses/by/3.0/"))

    def test_baby_cry_and_door_knock_require_more_specific_evidence(self):
        generic = {"Crying_and_sobbing", "Knock"}
        self.assertEqual(label_clip(generic, {"title": "crying and tapping on wood"}), set())
        self.assertEqual(label_clip(generic, {"title": "Baby cries, knocking at a door"}), {"baby_cry", "door_knock"})

    def test_simultaneous_annotations_are_kept(self):
        labels = label_clip({"Alarm", "Doorbell", "Bark", "Speech"}, {})
        self.assertEqual(labels, {"alarm", "doorbell", "dog_bark"})


if __name__ == "__main__":
    unittest.main()
