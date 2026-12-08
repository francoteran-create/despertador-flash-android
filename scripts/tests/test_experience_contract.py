"""Regression checks for safe speech rearming and gesture cancellation."""
from pathlib import Path
import unittest

JAVA = Path(__file__).resolve().parents[2] / "app/src/main/java/com/despertadorflash"


class ExperienceContractTest(unittest.TestCase):
    def test_final_result_rearms_without_tearing_down_provider(self):
        source = (JAVA / "SenseActivity.java").read_text()
        final = source.split("public void onResults(Bundle data){", 1)[1].split("public void onPartialResults", 1)[0]
        self.assertIn("speechInFlight=false;", final)
        self.assertIn("scheduleSpeechRetry(speechRetries.phraseDelay());", final)
        self.assertNotIn("releaseSpeech();", final)
        self.assertIn("historyCheckpoint.cancel(false)", source)
        self.assertIn("scheduleWithFixedDelay(sessionHistory::checkpoint,900,900", source)

    def test_navigation_can_only_cancel_and_never_restore_the_torch(self):
        for filename in ("HomeGestureControl.kt", "GestureControlActivity.kt"):
            source = (JAVA / filename).read_text()
            self.assertNotIn("GestureTorch.restore", source)
        control = (JAVA / "GestureControlActivity.kt").read_text()
        self.assertIn("private fun leaveControl() {\n        stopManually()", control)
        self.assertIn("generation != run || !hasWindowFocus()", control)
