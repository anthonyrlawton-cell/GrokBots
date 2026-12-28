#!/usr/bin/env python3
"""Download and SHA-256 verify vosk-model-small-en-us-0.15 into the local ignored cache.

Runtime never calls this script. It is a developer/CI setup step only.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST_PATH = ROOT / "models" / "MODEL_MANIFEST.json"
CACHE_DIR = ROOT / "models"


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download(url: str, dest: Path) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(dest.suffix + ".part")
    print(f"Downloading {url}")
    with urllib.request.urlopen(url, timeout=120) as response, tmp.open("wb") as out:
        while True:
            chunk = response.read(1024 * 1024)
            if not chunk:
                break
            out.write(chunk)
    tmp.replace(dest)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--force", action="store_true", help="Re-download even if the cache exists")
    args = parser.parse_args()

    manifest = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    model_id = manifest["model_id"]
    expected = manifest["sha256"].lower()
    zip_path = CACHE_DIR / f"{model_id}.zip"
    model_dir = CACHE_DIR / model_id

    if model_dir.is_dir() and not args.force:
        print(f"Model already unpacked at {model_dir}")
        if zip_path.is_file():
            actual = sha256_file(zip_path)
            if actual != expected:
                print(f"SHA-256 mismatch for cached zip: {actual}", file=sys.stderr)
                return 2
            print(f"SHA-256 OK {actual}")
        return 0

    urls = [manifest["url"], manifest.get("alternate_url")]
    last_error = None
    if args.force or not zip_path.is_file():
        for url in urls:
            if not url:
                continue
            try:
                download(url, zip_path)
                last_error = None
                break
            except Exception as exc:  # noqa: BLE001
                last_error = exc
                print(f"Download failed from {url}: {exc}", file=sys.stderr)
        if last_error is not None and not zip_path.is_file():
            return 1

    actual = sha256_file(zip_path)
    size = zip_path.stat().st_size
    print(f"SHA-256 {actual}")
    print(f"Size    {size} bytes")
    if actual != expected:
        print(f"ERROR: expected SHA-256 {expected}", file=sys.stderr)
        return 2
    if size != int(manifest["size_bytes"]):
        print(f"ERROR: expected size {manifest['size_bytes']}", file=sys.stderr)
        return 2

    if model_dir.exists() and args.force:
        import shutil

        shutil.rmtree(model_dir)
    if not model_dir.is_dir():
        with zipfile.ZipFile(zip_path) as archive:
            archive.extractall(CACHE_DIR)
    if not model_dir.is_dir():
        print(f"ERROR: unpack did not produce {model_dir}", file=sys.stderr)
        return 3
    print(f"Verified {model_id} ({manifest['license']}) at {model_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
