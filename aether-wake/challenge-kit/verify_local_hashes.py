#!/usr/bin/env python3
"""Verify SHA-256 of files that are already on disk.

This script never downloads anything. Pass local paths only.
"""
from __future__ import annotations

import argparse
import hashlib
import sys
from pathlib import Path

EXPECTED = {
    "vosk-model-small-en-us-0.15.zip": {
        "sha256": "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
        "size_bytes": 41205931,
    }
}


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", help="Local files to hash. Nothing is downloaded.")
    args = parser.parse_args()
    failed = 0
    for raw in args.paths:
        path = Path(raw)
        if not path.is_file():
            print(f"MISSING {path}")
            failed += 1
            continue
        digest = sha256_file(path)
        size = path.stat().st_size
        expected = EXPECTED.get(path.name)
        print(f"{path}")
        print(f"  size    {size}")
        print(f"  sha256  {digest}")
        if expected:
            if digest != expected["sha256"] or size != expected["size_bytes"]:
                print("  RESULT  MISMATCH")
                failed += 1
            else:
                print("  RESULT  OK")
        else:
            print("  RESULT  HASHED (no pinned digest for this filename)")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
