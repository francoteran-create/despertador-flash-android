import contextlib
import io
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
from tempfile import TemporaryDirectory
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import migrate_bim_bam as migration


class LocalPhone(migration.Phone):
    """Run the app-side commands in a disposable filesystem."""

    def __init__(self, root, installer):
        self.root = root
        self.installer = installer
        root.mkdir()

    def as_app(self, *args, **options):
        if not options.get("capture_output"):
            options.setdefault("stderr", subprocess.PIPE)
        return subprocess.run(args, cwd=self.root, check=True, **options)

    def shell(self, *args, **options):
        assert args == ("am", "force-stop", migration.PACKAGE)

    def serial(self):
        return "local-fixture"

    def apk_paths(self):
        return ["/data/app/bim-bam/base.apk"]

    def adb(self, command, source, destination, **options):
        assert command == "pull"
        shutil.copyfile(self.installer, destination)


class BimBamMigrationTest(unittest.TestCase):
    def test_backup_and_restore_preserve_preferences_and_private_files(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            old_apk = root / "old.apk"
            new_apk = root / "new.apk"
            old_apk.write_bytes(b"previous installer")
            new_apk.write_bytes(b"new installer")
            old = LocalPhone(root / "old-app", old_apk)
            data = {
                "shared_prefs/aurora.xml": b"<map/>",
                "files/aurora_sense/registro.txt": "Buen día".encode(),
                "no_backup/diccionario.bin": bytes(range(256)),
            }
            for name, payload in data.items():
                file = old.root / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_bytes(payload)
            backup = root / "respaldo"
            with contextlib.redirect_stdout(io.StringIO()):
                migration.backup(old, backup)
            new = LocalPhone(root / "new-app", new_apk)
            with self.assertRaisesRegex(ValueError, "no coincide"):
                migration.restore(new, backup, old_apk)
            with contextlib.redirect_stdout(io.StringIO()):
                migration.restore(new, backup, new_apk)
            self.assertEqual((backup / "anterior-base.apk").read_bytes(), old_apk.read_bytes())
            for name, payload in data.items():
                self.assertEqual((new.root / name).read_bytes(), payload)
            extra = new.root / "files/dato_nuevo.txt"
            extra.write_text("dato nuevo")
            with self.assertRaises(subprocess.CalledProcessError):
                migration.restore(new, backup, new_apk)
            self.assertEqual(extra.read_text(), "dato nuevo")
            (backup / migration.ARCHIVE).write_bytes(b"corrupted")
            with self.assertRaisesRegex(ValueError, "cambió"):
                migration.verify(backup)

    def test_archive_rejects_paths_outside_app_data(self):
        with TemporaryDirectory() as directory:
            archive = Path(directory) / migration.ARCHIVE
            with tarfile.open(archive, mode="w") as output:
                entry = tarfile.TarInfo("files/../otro")
                entry.size = 1
                output.addfile(entry, io.BytesIO(b"x"))
            with self.assertRaisesRegex(ValueError, "ruta"):
                migration.tar_inventory(archive)
