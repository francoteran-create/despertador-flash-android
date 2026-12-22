"""Source contracts for the speech activity. JVM tests cover text decisions."""
import unittest
from pathlib import Path

JAVA = Path(__file__).resolve().parents[2] / "app/src/main/java/com/despertadorflash"
ACTIVITY = (JAVA / "SenseActivity.java").read_text(encoding="utf-8")
TRIAL = (JAVA / "SpeechCheckDialog.java").read_text(encoding="utf-8")


class TranscriptFlow(unittest.TestCase):
    def test_visible_phrase_and_translation_share_source(self):
        translate = ACTIVITY.split("private void translateLast(){")[1].split("private void translatePhrase")[0]
        self.assertIn("String phrase=transcript.latest()", translate)
        self.assertIn("task.phrase.equals(transcript.latest())", ACTIVITY)
        self.assertNotIn("phrase=lastTranscript", translate)

    def test_earlier_turn_cannot_override_current_text(self):
        for name in ("onResults(Bundle data)", "onPartialResults(Bundle data)", "onError(int error)"):
            callback = ACTIVITY.split("public void " + name + "{")[1]
            self.assertTrue(callback.lstrip().startswith("if(turn!=speechTurn)return;"))
        self.assertIn("final int turn=++speechTurn", ACTIVITY)

    def test_switch_closes_original_journal_before_clearing_it(self):
        switch = ACTIVITY.split("if(languageSelection==chosen)return;")[1].split("if(restart)toggle")[0]
        self.assertLess(switch.index("stopAll(true)"), switch.index("transcript.clear()"))
        self.assertLess(switch.index("stopAll(true)"), switch.index("languageSelection=chosen"))

    def test_explicit_single_microphone_and_no_journal_in_trial(self):
        self.assertLess(TRIAL.index("stopConversation.run()"), TRIAL.index("current.startListening(request)"))
        for prohibited in ("recordEvent(", "SenseHistory", "getSharedPreferences(", "translatePhrase(", "AudioRecord"):
            self.assertNotIn(prohibited, TRIAL)
        self.assertIn("if(speechCheck!=null)speechCheck.close()", ACTIVITY)
        self.assertIn("main.removeCallbacks(timeout)", TRIAL)
        self.assertIn("old.destroy()", TRIAL)
        self.assertIn("active == current", TRIAL)
