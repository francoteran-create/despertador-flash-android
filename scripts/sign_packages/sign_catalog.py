#!/usr/bin/env python3
"""Sign a release catalog with an existing ECDSA private key kept outside Git."""
import argparse
import base64
import json
from pathlib import Path
import subprocess
from urllib.parse import urlsplit


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("catalog", type=Path)
    parser.add_argument("--url", required=True)
    parser.add_argument("--private-key", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    url = urlsplit(args.url)
    if url.scheme != "https" or not url.hostname or url.username or url.fragment or url.port not in (None, 443):
        parser.error("Se necesita una URL HTTPS de catálogo")
    payload = args.catalog.read_bytes()
    catalog = json.loads(payload)
    if catalog.get("schema") != 1 or not isinstance(catalog.get("packages"), list):
        parser.error("Catálogo inválido")
    key = str(args.private_key)
    signature = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key], input=payload,
                               check=True, capture_output=True).stdout
    public = subprocess.run(["openssl", "pkey", "-in", key, "-pubout", "-outform", "DER"],
                            check=True, capture_output=True).stdout
    encode = lambda data: base64.b64encode(data).decode("ascii")
    envelope = json.dumps({"payload": encode(payload), "signature": encode(signature)}) + "\n"
    if len(envelope.encode()) > 128 * 1024:
        parser.error("El catálogo supera el límite de descarga")
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "catalog.json").write_text(envelope, encoding="utf-8")
    (args.output / "trust.json").write_text(json.dumps({"url": args.url, "publicKey": encode(public)}) + "\n",
                                          encoding="utf-8")


if __name__ == "__main__":
    main()
