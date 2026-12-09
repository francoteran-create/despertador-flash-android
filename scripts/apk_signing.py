"""Verify the pinned BIM BAM certificate and Android 10 update metadata."""
import argparse
import os
from pathlib import Path
import re
import subprocess
from zipfile import ZIP_DEFLATED, ZipFile

SIGNER_PIN = Path(__file__).resolve().parents[1] / "config/bim-bam-signer.sha256"


def approved_certificate():
    expected = SIGNER_PIN.read_text(encoding="ascii").strip()
    if not re.fullmatch(r"[0-9a-f]{64}", expected):
        raise ValueError("La huella de firma aprobada no es un SHA-256 válido.")
    return expected


def tool(name):
    return Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0" / name


def certificate(apk):
    output = subprocess.check_output(
        [tool("apksigner"), "verify", "--min-sdk-version", "29", "--max-sdk-version", "29",
         "--print-certs", apk], text=True
    )
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$", output, re.MULTILINE)
    if len(signers) != 1:
        raise ValueError("Se requiere un único certificado de firma verificable en Android 10.")
    return signers[0]


def verify_expected_signer(apk):
    expected = approved_certificate()
    actual = certificate(apk)
    if actual != expected:
        raise ValueError(f"La APK tiene el certificado {actual}. Se esperaba {expected}.")
    return actual


def package_metadata(apk):
    output = subprocess.check_output([tool("aapt"), "dump", "badging", apk], text=True)
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", output, re.MULTILINE)
    sdk = re.search(r"^sdkVersion:'(\d+)'$", output, re.MULTILINE)
    if not package or not sdk:
        raise ValueError("No se pudo leer el paquete, código de versión o SDK mínimo.")
    return package[1], int(package[2]), int(sdk[1])


def verify_native_packaging(archive, manifest):
    native_libraries = [
        entry for entry in archive.infolist()
        if re.fullmatch(r"lib/[^/]+/[^/]+[.]so", entry.filename)
    ]
    abis = {entry.filename.split("/")[1] for entry in native_libraries}
    if abis != {"arm64-v8a"}:
        raise ValueError("La APK privada debe contener únicamente bibliotecas ARM64.")
    extraction_enabled = re.search(
        r"^\s*A: android:extractNativeLibs\([^)]*\)=\(type 0x12\)0xffffffff$",
        manifest, re.MULTILINE
    )
    if not extraction_enabled or any(entry.compress_type != ZIP_DEFLATED for entry in native_libraries):
        raise ValueError("La APK privada requiere bibliotecas comprimidas y extracción al instalar.")


def verify_clean_install_package(apk):
    signer = verify_expected_signer(apk)
    package, version, min_sdk = package_metadata(apk)
    if package != "com.despertadorflash.beta427" or min_sdk > 29:
        raise ValueError("El paquete o el SDK mínimo impide la entrega para Android 10.")
    manifest = subprocess.check_output(
        [tool("aapt"), "dump", "xmltree", apk, "AndroidManifest.xml"], text=True
    )
    split_or_test_only = (
        r"^\s*(?:E: uses-split\b|A: (?:split=|"
        r"android:(?:isSplitRequired|testOnly)\([^)]*\)=\(type 0x12\)0xffffffff))"
    )
    if re.search(split_or_test_only, manifest, re.MULTILINE):
        raise ValueError("La entrega limpia requiere una APK completa sin restricciones de prueba.")
    with ZipFile(apk) as archive:
        verify_native_packaging(archive, manifest)
        bad_entry = archive.testzip()
    if bad_entry is not None:
        raise ValueError(f"La APK contiene una entrada ZIP dañada: {bad_entry}.")
    subprocess.run([tool("zipalign"), "-c", "-P", "4", "4", apk], check=True)
    return signer, package, version


def verify_update(apk, previous):
    signer, package, version = verify_clean_install_package(apk)
    if certificate(previous) != signer:
        raise ValueError("El certificado de la APK anterior difiere del de la actualización.")
    old_package, old_version, _ = package_metadata(previous)
    if old_package != package or version <= old_version:
        raise ValueError("El paquete, código de versión o SDK mínimo impiden la actualización en Android 10.")
    return signer, package, old_version, version


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--previous", type=Path)
    args = parser.parse_args()
    try:
        if args.previous:
            signer, package, old_version, version = verify_update(args.apk, args.previous)
            print(f"{package}, versión {old_version} → {version}. Certificado SHA-256 {signer}")
        else:
            print(f"Certificado SHA-256 {verify_expected_signer(args.apk)}")
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"{error}\n")
