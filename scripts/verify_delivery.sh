#!/usr/bin/env bash
set -euo pipefail
shopt -s nullglob
apks=(app/build/outputs/apk/debug/*.apk)
[[ ${#apks[@]} -eq 1 && ${apks[0]} == *arm64-v8a* ]]
apk=${apks[0]}
tools="${ANDROID_HOME:?Definí ANDROID_HOME}/build-tools/35.0.0"
badging=$("$tools/aapt" dump badging "$apk")
grep -F "package: name='com.despertadorflash.beta427'" <<< "$badging"
brand=$(sed -n 's/^commercialName=//p' config/branding.properties)
grep -F "application-label:'${brand}'" <<< "$badging"
grep -F "versionCode='101' versionName='4.60-bim-bam-beta'" <<< "$badging"
resources=$("$tools/aapt" dump --values resources "$apk")
grep -F 'mipmap/bim_bam_icon' <<< "$resources"
grep -F 'raw/bim_bam_opening' <<< "$resources"
grep -F 'VIBRÁ CONMIGO' <<< "$resources"
grep -F 'VIBE WITH ME' <<< "$resources"
if grep -Fq 'drawable/aurora_launch_mark' <<< "$resources"; then exit 1; fi
grep -Fx "native-code: 'arm64-v8a'" <<< "$badging"
grep -Fx "sdkVersion:'24'" <<< "$badging"
manifest=$("$tools/aapt" dump xmltree "$apk" AndroidManifest.xml)
grep -F "com.despertadorflash.beta427.photos" <<< "$manifest"
if grep -Fq "AvatarPilotActivity" <<< "$manifest"; then exit 1; fi
permissions=$("$tools/aapt" dump permissions "$apk")
for permission in INTERNET RECORD_AUDIO VIBRATE CAMERA MODIFY_AUDIO_SETTINGS; do
  grep -F "android.permission.$permission" <<< "$permissions"
done
"$tools/apksigner" verify --verbose "$apk"
entries=$(unzip -Z1 "$apk")
grep -Fx "assets/yamnet.tflite" <<< "$entries"
grep -Fx "assets/sign/holistic_landmarker.task" <<< "$entries"
grep -Fx "assets/sign/hand_model_prefix.bin" <<< "$entries"
grep -Fx "assets/sign/packages/ase/model.tflite" <<< "$entries"
python3 - "$apk" <<'PYVERIFY'
import hashlib
import io
import json
import sys
from zipfile import ZIP_STORED, ZipFile
with ZipFile(sys.argv[1]) as package:
    tracks = [entry for entry in package.infolist() if entry.filename.endswith(".mp3")]
    assert len(tracks) == 1 and tracks[0].compress_type == ZIP_STORED
    audio = package.read(tracks[0])
    assert len(audio) == 2_897_128
    assert hashlib.sha256(audio).hexdigest() == "e4f11df975906375bc8f31ce9ccaa8b1e264c2ec7f824cac55acc947858d4b53"
    print(f"Audio de apertura original verificado: {len(audio)} bytes")
    prefix = "assets/sign/packages/asl-alphabet/"
    manifest = json.loads(package.read(prefix + "manifest.json"))
    model = package.read(prefix + "model.tflite")
    assert manifest["language"] == "ase" and len(manifest["letters"]) == 24
    assert len(model) == manifest["bytes"] and hashlib.sha256(model).hexdigest() == manifest["sha256"]
    assert b"CC BY 4.0" in package.read(prefix + "NOTICE.txt")
    print(f"Alfabeto ASL LiteRT verificado: {len(model)} bytes")
    gesture = package.read("assets/gestures/gesture_recognizer.task")
    assert hashlib.sha256(gesture).hexdigest() == "97952348cf6a6a4915c2ea1496b4b37ebabc50cbbf80571435643c455f2b0482"
    assert package.read("assets/gestures/NOTICE.txt")
    with ZipFile(io.BytesIO(gesture)) as task:
        head = task.read("hand_gesture_recognizer.task")
    with ZipFile(io.BytesIO(head)) as classifier:
        weights = classifier.read("canned_gesture_classifier.tflite")
    with ZipFile(io.BytesIO(weights)) as metadata:
        names = metadata.read("labels.txt").decode().splitlines()
    assert names == ["None", "Closed_Fist", "Open_Palm", "Pointing_Up", "Thumb_Down", "Thumb_Up", "Victory", "ILoveYou"]
    print(f"Gesture Recognizer verificado: {len(gesture)} bytes y 7 gestos")
PYVERIFY
grep -Fx "lib/arm64-v8a/libtensorflowlite_jni.so" <<< "$entries"
sha256sum "$apk"
