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


PAGE_16K = 16384


def load_alignment(data):
    """Smallest p_align of the PT_LOAD segments of an ELF file (32- or 64-bit)."""
    assert data[:4] == b"\x7fELF", "not an ELF file"
    is64 = data[4] == 2
    u = lambda off, size: int.from_bytes(data[off:off + size], "little")
    if is64:
        phoff, phentsize, phnum, align_at, align_size = u(0x20, 8), u(0x36, 2), u(0x38, 2), 48, 8
    else:
        phoff, phentsize, phnum, align_at, align_size = u(0x1C, 4), u(0x2A, 2), u(0x2C, 2), 28, 4
    aligns = [u(phoff + i * phentsize + align_at, align_size)
              for i in range(phnum) if u(phoff + i * phentsize, 4) == 1]  # PT_LOAD
    assert aligns, "ELF file has no loadable segments"
    return min(aligns)


def page_alignment(archive):
    """Per-library LOAD alignment. 16 KB page devices need >= 16 KB on 64-bit ABIs."""
    report = {}
    for info in archive.infolist():
        if info.filename.startswith("lib/") and info.filename.endswith(".so"):
            with archive.open(info) as stream:
                report[info.filename] = load_alignment(stream.read())
    return report


def inspect(apk, require_16k=False):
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
                # InternalStockFish reads it in place; a compressed copy would be
                # extracted to app storage instead (98 MB more on the device).
                assert archive.getinfo(name).compress_type == zipfile.ZIP_STORED, \
                    "Stockfish network must be stored uncompressed (androidResources.noCompress)"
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
        alignment = page_alignment(archive)
    result["load_alignment"] = alignment
    short = sorted(name for name, align in alignment.items()
                   if name.split("/")[1] in ("arm64-v8a", "x86_64") and align < PAGE_16K)
    result["page_16k_compatible"] = not short
    if require_16k:
        assert not short, "64-bit libraries not 16 KB aligned: " + ", ".join(short)
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--require-16k", action="store_true",
                        help="fail unless every 64-bit library has 16 KB LOAD alignment")
    args = parser.parse_args()
    receipt = inspect(args.apk, args.require_16k)
    args.output.write_text(json.dumps(receipt, indent=2) + "\n")
    print(f"Verified model, book and 15 engine/ABI entries: {receipt['apk_sha256']}")
    print("16 KB page alignment (64-bit ABIs): " +
          ("compatible" if receipt["page_16k_compatible"] else "NOT compatible"))
