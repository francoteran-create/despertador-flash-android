from io import BytesIO
import os
from pathlib import Path
import sys
import unittest
from unittest.mock import patch
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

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


    def test_private_native_packaging_requires_extraction_and_deflate(self):
        manifest = "A: android:extractNativeLibs(0x010104ea)=(type 0x12)0xffffffff"
        cases = [
            ("arm64-v8a", ZIP_DEFLATED, manifest, None),
            ("arm64-v8a", ZIP_STORED, manifest, "bibliotecas comprimidas"),
            ("arm64-v8a", ZIP_DEFLATED, "", "extracción al instalar"),
            ("x86_64", ZIP_DEFLATED, manifest, "únicamente bibliotecas ARM64"),
        ]
        for abi, compression, manifest_dump, error in cases:
            with self.subTest(abi=abi, compression=compression, manifest=manifest_dump):
                with ZipFile(BytesIO(), "w") as archive:
                    archive.writestr(f"lib/{abi}/libtest.so", b"data", compress_type=compression)
                    if error:
                        with self.assertRaisesRegex(ValueError, error):
                            apk_signing.verify_native_packaging(archive, manifest_dump)
                    else:
                        apk_signing.verify_native_packaging(archive, manifest_dump)

    def test_direct_update_requires_a_higher_version_and_the_same_certificate(self):
        approved = apk_signing.approved_certificate()
        package = "com.despertadorflash.beta427"
        for old_version, previous_signer, error in (
            (106, approved, None),
            (107, approved, "código de versión"),
            (108, approved, "código de versión"),
            (106, "0" * 64, "certificado"),
        ):
            with self.subTest(version=old_version, signer=previous_signer), (
                patch.object(apk_signing, "verify_clean_install_package", return_value=(approved, package, 107))
            ), (
                patch.object(apk_signing, "certificate", return_value=previous_signer)
            ), (
                patch.object(apk_signing, "package_metadata", return_value=(package, old_version, 24))
            ):
                if error:
                    with self.assertRaisesRegex(ValueError, error):
                        apk_signing.verify_update(Path("next.apk"), Path("old.apk"))
                else:
                    self.assertEqual(
                        apk_signing.verify_update(Path("next.apk"), Path("old.apk")),
                        (approved, package, 106, 107),
                    )
