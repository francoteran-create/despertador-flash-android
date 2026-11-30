#!/usr/bin/env python3
"""Keep MediaPipe's models and JNI while disabling Tasks telemetry in the APK."""
from hashlib import file_digest
from io import BytesIO
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import sys

EXPECTED_SHA256 = "7ed8d0d473af0ad62914401226199f595683001a6930f0f46a0d32af70eeb048"
LOGGER = "com/google/mediapipe/tasks/core/logging/"
removed = {LOGGER + name + ".class" for name in
           ("TasksStatsLoggerFactory", "TasksStatsProtoLogger", "RemoteLoggingClient")}


def main():
    upstream, output, javac, android_jar = map(Path, sys.argv[1:])
    with upstream.open("rb") as native:
        if file_digest(native, "sha256").hexdigest() != EXPECTED_SHA256:
            raise RuntimeError("Revisar la versión de MediaPipe antes de adaptar la telemetría")
    output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=output.parent) as temp, ZipFile(upstream) as aar:
        tmp = Path(temp)
        original = aar.read("classes.jar")
        classpath = tmp / "classes.jar"
        classpath.write_bytes(original)
        run([str(javac), "--release", "8", "-classpath", f"{classpath}:{android_jar}",
             "-d", str(tmp), str(Path(__file__).with_name("TasksStatsLoggerFactory.java"))], check=True)
        compiled = LOGGER + "TasksStatsLoggerFactory.class"
        new_classes = BytesIO()
        with ZipFile(BytesIO(original)) as source, ZipFile(new_classes, "w") as target:
            if not removed.issubset(source.namelist()):
                raise RuntimeError("Las clases de telemetría cambiaron")
            for entry in source.infolist():
                if entry.filename not in removed:
                    target.writestr(entry, source.read(entry))
            target.write(tmp / compiled, compiled)
        updated = tmp / "offline.aar"
        with ZipFile(updated, "w") as target:
            for entry in aar.infolist():
                target.writestr(entry, new_classes.getvalue() if entry.filename == "classes.jar" else aar.read(entry))
        updated.replace(output)


if __name__ == "__main__":
    main()
