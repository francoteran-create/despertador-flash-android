"""Home navigation and privacy contract for the informational lip-reading preview."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

MAIN = Path(__file__).resolve().parents[2] / "app/src/main"
JAVA = MAIN / "java/com/despertadorflash"
HOME = (JAVA / "MainActivity.java").read_text(encoding="utf-8")
PREVIEW = (JAVA / "LipReadingPreviewActivity.java").read_text(encoding="utf-8")
ANDROID = "{http://schemas.android.com/apk/res/android}"


class LipReadingPreviewTest(unittest.TestCase):
    def test_direct_access_with_announced_status(self):
        hero = HOME.split("void renderMinimalHero(){")[1].split("AuroraDesign.disclosure")[0]
        self.assertIn("hero.addView(lips)", hero)
        tile = HOME.split("private LinearLayout lipReadingTile(){")[1].split("return tile;")[0]
        for token in ("R.string.lips_action,title,status", "NeonHomeIcon.LIPS",
                      "R.string.lips_soon", "LipReadingPreviewActivity.class"):
            self.assertIn(token, tile)
        self.assertIn("case LIPS:", (JAVA / "NeonHomeIcon.java").read_text())

    def test_preview_has_no_capture_or_external_routes(self):
        manifest = ET.parse(MAIN / "AndroidManifest.xml")
        preview = next(a for a in manifest.findall("application/activity")
                       if a.get(ANDROID + "name") == ".LipReadingPreviewActivity")
        self.assertEqual(preview.get(ANDROID + "exported"), "false")
        for api in ("requestPermissions", "CameraManager", "AudioRecord", "SpeechRecognizer",
                    "androidx.camera", "startActivity(", "startService("):
            self.assertNotIn(api, PREVIEW)

    def test_features_and_back_navigation(self):
        strings = {s.get("name"): s.text for s in ET.parse(
            MAIN / "res/values/lip_reading.xml").findall("string")}
        self.assertEqual(strings["lips_soon"], "Próximamente")
        self.assertIn("experimental", strings["lips_silent_detail"])
        for key in ("title", "soon", "intro", "captions", "noise", "silent", "privacy"):
            self.assertTrue(strings["lips_" + key])
            self.assertIn("R.string.lips_" + key, PREVIEW)
        self.assertIn("this::finish", PREVIEW)
        self.assertIn("ScrollView", PREVIEW)
        self.assertIn("setAccessibilityHeading", PREVIEW)
