#!/usr/bin/env python3
"""Verify packaged model/book bytes and engine ABI inventory; write a build receipt."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def digest(stream):
    return hashlib.file_digest(stream, "sha256").hexdigest()


def inspect(apk):
    result = dict(source_checkout_commit=subprocess.check_output(
        ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip(), apk=apk.name, entries={})
    with apk.open("rb") as stream:
        result["apk_sha256"] = digest(stream)
    with zipfile.ZipFile(apk) as archive:
        for asset in ("nn-1a298aa575a0.nnue", "opening-explorer.db"):
            name = "assets/" + asset
            with archive.open(name) as stream:
                packaged = digest(stream)
            source = ROOT / "droidfish/DroidFishApp/src/main/assets" / asset
            with source.open("rb") as stream:
                assert packaged == digest(stream), f"packaged asset differs from source: {name}"
            size = archive.getinfo(name).file_size
            if asset.endswith(".nnue"):
                assert size == 98511183, "Stockfish 19 network is missing or a pointer/placeholder"
            else:
                with archive.open(name) as stream:
                    assert stream.read(16) == b"SQLite format 3\0", "opening database is not SQLite"
            result["entries"][name] = dict(size=size, sha256=packaged)
        architectures = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40),
                         "x86": (1, 3), "x86_64": (2, 62)}
        for abi, (elf_class, machine) in architectures.items():
            engines = ("stockfish", "rodent4", "patricia")
            if abi != "x86_64":
                engines += ("stockfish_nosimd",)
            for engine in engines:
                name = f"lib/{abi}/lib{engine}.so"
                with archive.open(name) as stream:
                    header = stream.read(64)
                    assert len(header) == 64 and header[:4] == b"\x7fELF", f"not an ELF engine: {name}"
                    assert header[4] == elf_class and header[5] == 1, f"wrong ELF class/byte order: {name}"
                    assert int.from_bytes(header[18:20], "little") == machine, f"wrong ELF machine: {name}"
                    assert archive.getinfo(name).file_size >= 65536, f"engine is a stub: {name}"
                with archive.open(name) as stream:
                    result["entries"][name] = dict(size=archive.getinfo(name).file_size, sha256=digest(stream))
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    receipt = inspect(args.apk)
    args.output.write_text(json.dumps(receipt, indent=2) + "\n")
    print(f"Verified model, book and 15 engine/ABI entries: {receipt['apk_sha256']}")
