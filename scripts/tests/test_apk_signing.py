import os
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import apk_signing


class ApkSigningTest(unittest.TestCase):
    def test_environment_cannot_override_the_approved_certificate(self):
        other = "0" * 64
        with (
            patch.dict(os.environ, {"BIM_BAM_SIGNER_SHA256": other}),
            patch.object(apk_signing, "certificate", return_value=other),
            self.assertRaisesRegex(ValueError, "Se esperaba"),
        ):
            apk_signing.verify_expected_signer(Path("wrong.apk"))

    def test_pinned_certificate_is_accepted(self):
        approved = apk_signing.approved_certificate()
        with patch.object(apk_signing, "certificate", return_value=approved):
            self.assertEqual(apk_signing.verify_expected_signer(Path("approved.apk")), approved)
