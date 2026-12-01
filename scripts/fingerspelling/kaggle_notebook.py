#!/usr/bin/env python3
"""Build and run the private AURORA Kaggle Notebook with the official CLI."""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from time import monotonic, sleep
from zipfile import ZipFile

SOURCE = Path(__file__).with_name("train_ctc.py")
NOTEBOOK_FILE = "aurora-fingerspelling.ipynb"
MODEL_FILE = "AURORA_ASL_FINGERSPELLING.zip"
COMPETITION = "asl-fingerspelling"
ID = re.compile(r"[a-z0-9][a-z0-9_-]*/[a-z0-9][a-z0-9_-]*(?:/[1-9][0-9]*)?")


def notebook(profile):
    code = SOURCE.read_text(encoding="utf-8")
    entry = (
        "from pathlib import Path\n"
        "import subprocess, sys\n"
        "\n"
        f"PROFILE = {profile!r}\n"
        'runner = Path("/kaggle/temp/aurora_fingerspelling/train_ctc.py")\n'
        "runner.parent.mkdir(parents=True, exist_ok=True)\n"
        f"runner.write_text({code!r}, encoding='utf-8')\n"
        "subprocess.run([sys.executable, str(runner), '--profile', PROFILE], check=True)\n"
    )
    return {
        "cells": [
            {"cell_type": "markdown", "id": "aurora-notebook",
             "metadata": {}, "source": [
                "# AURORA · Deletreo ASL\n",
                "Usa los Parquet ya montados por Kaggle. El perfil smoke valida el proceso y el perfil full entrena "
                "con todas las secuencias utilizables de train.csv. La salida es un modelo candidato y métricas agregadas.\n",
                "La validación en Android queda pendiente.",
             ]},
            {"cell_type": "code", "id": "aurora-train", "metadata": {},
             "execution_count": None, "outputs": [], "source": entry.splitlines(keepends=True)},
        ],
        "metadata": {"kernelspec": {"display_name": "Python 3", "language": "python", "name": "python3"}},
        "nbformat": 4, "nbformat_minor": 5,
    }


def build_folder(directory, profile, identity=None, metadata=None):
    directory.mkdir(parents=True, exist_ok=True)
    payload = notebook(profile)
    (directory / NOTEBOOK_FILE).write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if identity is None or metadata is None:
        return
    metadata_keys = {"id", "id_no", "title", "dataset_sources", "competition_sources", "kernel_sources", "model_sources"}
    config = {key: data for key, data in metadata.items() if key in metadata_keys}
    config.update(id=identity, code_file=NOTEBOOK_FILE, language="python", kernel_type="notebook",
                  is_private=True, enable_gpu=True, enable_tpu=False, enable_internet=False)
    config["competition_sources"] = sorted({*(config.get("competition_sources") or []), COMPETITION})
    (directory / "kernel-metadata.json").write_text(json.dumps(config, indent=2) + "\n", encoding="utf-8")


def valid_metadata(metadata, identity):
    actual_identity = metadata.get("id")
    private = metadata.get("is_private")
    return actual_identity == identity and (private is True or isinstance(private, str) and private.lower() == "true")


def kaggle(args, *command):
    with tempfile.TemporaryDirectory(prefix="aurora-kaggle-config-") as transient:
        env = os.environ.copy()
        if env.get("KAGGLE_API_TOKEN"):
            env.setdefault("KAGGLE_CONFIG_DIR", transient)
        return subprocess.run([args.kaggle, *command], env=env, check=True, text=True,
                              capture_output=True, timeout=180)


def prepare_remote(args, target):
    with tempfile.TemporaryDirectory(prefix="aurora-kaggle-") as temporary:
        directory = Path(temporary)
        kaggle(args, "kernels", "pull", args.notebook, "-p", str(directory), "-m")
        metadata = json.loads((directory / "kernel-metadata.json").read_text())
        if not valid_metadata(metadata, args.notebook):
            raise ValueError("Se necesita metadata con el ID exacto y visibilidad privada para continuar")
        if metadata.get("kernel_type") not in (None, "notebook") or metadata.get("language") not in (None, "python"):
            raise ValueError("El destino debe ser un Notebook Python")
        build_folder(target, args.profile, args.notebook, metadata)
    return target


def run_private(args):
    with tempfile.TemporaryDirectory(prefix="aurora-kaggle-private-") as temp:
        prepared = prepare_remote(args, Path(temp))
        command = ["kernels", "push", "-p", str(prepared)]
        if args.save_only:
            command.append("--no-run")
        else:
            command += ["--accelerator", "NvidiaTeslaT4", "--timeout", str(args.run_timeout)]
        response = kaggle(args, *command)
        version = re.search(r"^Kernel version (\d+) successfully (?:pushed|saved without running)\.", response.stdout, re.MULTILINE)
        if version is None:
            raise RuntimeError("Kaggle no confirmó el número de versión privada. Revisá el Notebook antes de reintentar.")
        args.notebook += "/" + version[1]
        if "not valid competition sources" in response.stdout:
            raise RuntimeError(f"Verificá la fuente de datos en la versión {version[1]} del Notebook privado.")
        state = "guardada" if args.save_only else "enviada para ejecutar"
        print(f"Versión privada {version[1]} {state}.", flush=True)
    if args.wait or args.collect is not None:
        monitor(args)
    if args.collect is not None:
        args.path = args.collect
        download(args)


def monitor(args):
    until = monotonic() + args.wait_limit
    known = {"complete", "running", "queued", "error", "cancelled", "canceled"}
    while monotonic() < until:
        capture = kaggle(args, "kernels", "status", args.notebook)
        match = re.search(r'has status "([^"]+)"', capture.stdout)
        words = set(re.findall(r"[a-z]+", match[1].lower())) if match else set()
        state = words & known
        if "complete" in state:
            print("Kaggle informó que terminó la ejecución.")
            return
        if state & {"error", "cancelled", "canceled"}:
            raise RuntimeError(f"La ejecución en Kaggle terminó con estado {', '.join(sorted(state))}")
        if not state.intersection({"running", "queued"}):
            raise RuntimeError("La CLI devolvió un estado desconocido. Consultá kernels status.")
        print("Kaggle:", ", ".join(sorted(state)), flush=True)
        sleep(min(30, max(0, until - monotonic())))
    raise TimeoutError("La ejecución aún no terminó al alcanzar el límite de espera")


def verify(path, required_profile):
    expected = {"model.tflite", "manifest.json", "metrics.json", "NOTICE.txt"}
    with ZipFile(path) as archive:
        if len(archive.namelist()) != len(expected) or set(archive.namelist()) != expected or archive.testzip():
            raise ValueError("El ZIP contiene archivos inesperados o falló su verificación")
        model = archive.read("model.tflite")
        card = json.loads(archive.read("manifest.json"))
        results = json.loads(archive.read("metrics.json"))
        alphabet = card["alphabet"]
        source_input = card["input"]["shape"]
        source_output = card["output"]["shape"]
        if (card["schema"] != 1 or card["kind"] != "asl-fingerspelling-ctc" or card["locale"] != "ase"
                or card["profile"] != results["profile"] or required_profile and required_profile != card["profile"]
                or not 2 <= len(alphabet) <= 256 or len(set(alphabet)) != len(alphabet)
                or card["blank_index"] != len(alphabet) or not all(len(item) == 1 for item in alphabet)
                or model[4:8] != b"TFL3" or sha256(model).hexdigest() != card["sha256"] or len(model) != card["bytes"]
                or len(source_input) != 3 or source_input[0] != 1 or source_input[2] != 126
                or source_output != [1, source_input[1], len(alphabet) + 1]
                or results["partition_unit"] != "participant"
                or results["litert_test"]["clips"] < 1):
            raise ValueError("Modelo, manifiesto o métricas incompatibles con AURORA")
        print(json.dumps({"profile": card["profile"], "model_bytes": len(model), "sha256": card["sha256"],
                          "test_clips": results["litert_test"]["clips"], "cer": results["litert_test"]["cer"],
                          "validation_in_android": results["android_live_validation"]}, indent=2))


def download(args):
    args.path.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="aurora-output-", dir=args.path) as temporary:
        target = Path(temporary)
        kaggle(args, "kernels", "output", args.notebook, "-p", str(target),
               "--file-pattern", r"^AURORA_ASL_FINGERSPELLING\.zip$")
        candidate = target / MODEL_FILE
        verify(candidate, args.profile)
        candidate.replace(args.path / MODEL_FILE)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kaggle", default="kaggle")
    commands = parser.add_subparsers(dest="action", required=True)
    bundle = commands.add_parser("bundle", help="Generate .ipynb only, without contacting Kaggle")
    bundle.add_argument("path", type=Path)
    bundle.add_argument("--profile", choices=("smoke", "full"), default="smoke")
    prepare = commands.add_parser("prepare", help="Review metadata remotely and create a local private upload")
    prepare.add_argument("notebook")
    prepare.add_argument("path", type=Path)
    prepare.add_argument("--profile", choices=("smoke", "full"), default="smoke")
    run = commands.add_parser("run", help="Push a new private version and optionally wait")
    run.add_argument("notebook")
    run.add_argument("--profile", choices=("smoke", "full"), default="smoke")
    run.add_argument("--save-only", action="store_true")
    run.add_argument("--wait", action="store_true")
    run.add_argument("--collect", type=Path, help="Wait, retrieve, and verify the model ZIP")
    run.add_argument("--run-timeout", type=int, default=21600)
    run.add_argument("--wait-limit", type=int, default=24000)
    status = commands.add_parser("wait", help="Monitor the current execution")
    status.add_argument("notebook")
    status.add_argument("--wait-limit", type=int, default=24000)
    fetch = commands.add_parser("download", help="Retrieve only the model package and verify it")
    fetch.add_argument("notebook")
    fetch.add_argument("path", type=Path)
    fetch.add_argument("--profile", choices=("smoke", "full"), default="full")
    check = commands.add_parser("verify", help="Verify a local package without contacting Kaggle")
    check.add_argument("path", type=Path)
    check.add_argument("--profile", choices=("smoke", "full"), default="full")
    args = parser.parse_args()
    if hasattr(args, "notebook") and not ID.fullmatch(args.notebook):
        parser.error("Se requiere propietario/notebook")
    if args.action in ("run", "prepare") and args.notebook.count("/") != 1:
        parser.error("Indicá el Notebook sin número de versión para crear una nueva")
    if args.action == "run" and (args.wait or args.collect is not None) and args.save_only:
        parser.error("--wait y --collect no aplican con --save-only")
    try:
        match args.action:
            case "bundle":
                build_folder(args.path, args.profile)
            case "prepare":
                prepare_remote(args, args.path)
            case "run":
                run_private(args)
            case "wait":
                monitor(args)
            case "download":
                download(args)
            case "verify":
                verify(args.path, args.profile)
    except subprocess.CalledProcessError as error:
        # The authenticated client may add sensitive detail to exceptions. Only report its status.
        parser.exit(error.returncode or 1, "La CLI de Kaggle falló; revisá acceso y estado del Notebook.\n")
    except (ValueError, OSError, TimeoutError, RuntimeError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
