#!/usr/bin/env python3
"""Back up and restore BIM BAM's private files locally using ADB."""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import shlex
import subprocess
import tarfile
import tempfile
import uuid

PACKAGE = "com.despertadorflash.beta427"
ROOTS = ("files", "shared_prefs", "no_backup", "databases")
ARCHIVE = "bim-bam-data.tar"
MANIFEST = "respaldo.json"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def tar_inventory(path):
    files = {}
    names = set()
    with tarfile.open(path, mode="r:") as archive:
        for member in archive:
            name = PurePosixPath(member.name)
            if (not name.parts or name.parts[0] not in ROOTS or ".." in name.parts
                    or str(name) in names or not (member.isfile() or member.isdir())
                    or (len(name.parts) == 1 and not member.isdir())):
                raise ValueError("El respaldo contiene una ruta duplicada, ajena o no admitida.")
            names.add(str(name))
            if member.isfile():
                with archive.extractfile(member) as stream:
                    files[str(name)] = hashlib.file_digest(stream, "sha256").hexdigest()
    if not files:
        raise ValueError("No se encontraron archivos personales para respaldar.")
    return files


class Phone:
    def __init__(self, serial=None):
        self.command = ["adb", "-s", serial] if serial else ["adb"]

    def adb(self, *args, **options):
        return subprocess.run([*self.command, *args], check=True, **options)

    def shell(self, *args, **options):
        return self.adb("shell", "-T", shlex.join(args), **options)

    def as_app(self, *args, **options):
        return self.shell("run-as", PACKAGE, *args, **options)

    def serial(self):
        return self.adb("get-serialno", capture_output=True, text=True).stdout.strip()

    def apk_paths(self):
        lines = self.shell("pm", "path", PACKAGE, capture_output=True, text=True).stdout.splitlines()
        paths = [line.removeprefix("package:") for line in lines if line.startswith("package:/")]
        if not paths or sum(PurePosixPath(path).name == "base.apk" for path in paths) != 1:
            raise ValueError("No se pudo identificar la instalación de BIM BAM en el teléfono.")
        return paths

    def dump_app_files(self, destination, directory="."):
        pack = ('set -e; cd "$1"; set --; '
                f'for dir in {shlex.join(ROOTS)}; do [ ! -d "$dir" ] || set -- "$@" "$dir"; done; '
                'test "$#" -gt 0; exec tar -cf - "$@"')
        with destination.open("wb") as output:
            self.as_app("sh", "-c", pack, "pack", directory, stdout=output)


def backup(phone, target):
    if target.exists():
        raise ValueError("Elegí un directorio nuevo. El respaldo existente se conserva.")
    paths = phone.apk_paths()
    phone.as_app("id", capture_output=True)
    phone.shell("am", "force-stop", PACKAGE)
    with tempfile.TemporaryDirectory(prefix=".bim-bam-", dir=target.parent) as staging:
        folder = Path(staging)
        phone.dump_app_files(folder / ARCHIVE)
        files = tar_inventory(folder / ARCHIVE)
        apks = {}
        for index, path in enumerate(paths):
            name = "anterior-base.apk" if PurePosixPath(path).name == "base.apk" else f"anterior-{index}.apk"
            phone.adb("pull", path, str(folder / name), capture_output=True)
            apks[name] = digest(folder / name)
        manifest = {
            "package": PACKAGE,
            "serial": phone.serial(),
            "data_sha256": digest(folder / ARCHIVE),
            "files": len(files),
            "apks": apks,
        }
        (folder / MANIFEST).write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
        verify(folder)
        folder.rename(target)
    print(f"Respaldo verificado en {target} · {len(files)} archivos. Conservá otra copia privada.")


def verify(folder):
    manifest = json.loads((folder / MANIFEST).read_text(encoding="utf-8"))
    if manifest["package"] != PACKAGE or manifest["data_sha256"] != digest(folder / ARCHIVE):
        raise ValueError("El respaldo no corresponde al paquete o cambió desde que se guardó.")
    apks = manifest["apks"]
    if "anterior-base.apk" not in apks or any(
        Path(name).name != name or not name.endswith(".apk") or digest(folder / name) != checksum
        for name, checksum in apks.items()
    ):
        raise ValueError("La copia del instalador anterior falta o cambió.")
    files = tar_inventory(folder / ARCHIVE)
    if len(files) != manifest["files"]:
        raise ValueError("El inventario del respaldo no coincide.")
    return manifest, files


def restore(phone, folder, installer):
    manifest, files = verify(folder)
    if phone.serial() != manifest["serial"]:
        raise ValueError("Este respaldo corresponde a otro teléfono.")
    base = next(path for path in phone.apk_paths() if PurePosixPath(path).name == "base.apk")
    phone.as_app("id", capture_output=True)
    with tempfile.TemporaryDirectory() as staging:
        local = Path(staging)
        phone.adb("pull", base, str(local / "instalada.apk"), capture_output=True)
        if digest(local / "instalada.apk") != digest(installer):
            raise ValueError("La APK instalada no coincide con la APK indicada.")
        phone.shell("am", "force-stop", PACKAGE)
        staged = ".bim-bam-" + uuid.uuid4().hex
        phone.as_app("mkdir", staged)
        try:
            with (folder / ARCHIVE).open("rb") as stream:
                phone.as_app("tar", "-xf", "-", "-C", staged, stdin=stream)
            phone.dump_app_files(local / ARCHIVE, staged)
            if tar_inventory(local / ARCHIVE) != files:
                raise ValueError("La copia temporal en el teléfono difiere del respaldo.")
            move = ('set -e; stage="$1"; shift; '
                    'for dir; do '
                    'if [ -e "$dir" ] || [ -L "$dir" ]; then '
                    'if [ ! -d "$dir" ] || [ -L "$dir" ] || [ -n "$(ls -A "$dir")" ]; then '
                    'echo "La instalación ya contiene datos. Se conservan intactos." >&2; exit 1; '
                    'fi; fi; done; '
                    'for dir; do [ ! -d "$dir" ] || rmdir "$dir"; '
                    '[ ! -d "$stage/$dir" ] || mv "$stage/$dir" "$dir"; done')
            phone.as_app("sh", "-c", move, "restore", staged, *ROOTS)
            phone.dump_app_files(local / ARCHIVE)
            if tar_inventory(local / ARCHIVE) != files:
                raise ValueError("La copia restaurada difiere del respaldo conservado.")
        finally:
            phone.as_app("rm", "-rf", staged)
    print(f"Restauración verificada · {len(files)} archivos iguales al original.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="Serie ADB del teléfono si hay más de uno conectado")
    commands = parser.add_subparsers(dest="command", required=True)
    for command in ("backup", "verify", "restore"):
        commands.add_parser(command).add_argument("folder", type=Path)
    commands.choices["restore"].add_argument("--apk", type=Path, required=True)
    args = parser.parse_args()
    try:
        if args.command == "backup":
            backup(Phone(args.serial), args.folder)
        elif args.command == "restore":
            restore(Phone(args.serial), args.folder, args.apk)
        else:
            _, files = verify(args.folder)
            print(f"Respaldo verificado · {len(files)} archivos y APK anterior.")
    except (OSError, ValueError, KeyError, tarfile.TarError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
