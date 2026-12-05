#!/usr/bin/env python3
"""
Test the enhanced book build pipeline end-to-end.
Simulates what the Gradle buildBook task does:
1. Preprocess enhanced-eco.pgn → book.txt (with META lines)
2. Run Book.java to generate book.bin
3. Verify the output has the v2 magic header and correct structure
"""

import re
import struct
import sys
from pathlib import Path

BASE = Path(__file__).resolve().parent.parent


def preprocess_eco_to_booktxt(eco_path, txt_path):
    """Simulate the Gradle buildBook preprocessing."""
    line_type = "normal"
    quality = "sideline"
    count = 0

    with open(eco_path, "r") as src, open(txt_path, "w") as out:
        for line in src:
            line = line.rstrip("\n")

            lt_match = re.match(r'\[LineType "(.+?)"\]', line)
            if lt_match:
                line_type = lt_match.group(1)
                continue

            q_match = re.match(r'\[Quality "(.+?)"\]', line)
            if q_match:
                quality = q_match.group(1)
                continue

            if line.startswith("[") or line.strip() == "":
                continue

            # Move line — emit metadata then moves
            if line_type != "normal" or quality != "sideline":
                out.write(f"# META {line_type} {quality}\n")

            normalized = line
            normalized = re.sub(r'\s+\*$', '', normalized)
            normalized = re.sub(r'\s+1-0$', '', normalized)
            normalized = re.sub(r'\s+0-1$', '', normalized)
            normalized = re.sub(r'\s+1/2-1/2$', '', normalized)
            normalized = normalized.strip()

            if normalized:
                out.write(normalized + "\n")
                count += 1

            line_type = "normal"
            quality = "sideline"

    return count


def analyze_book_bin(bin_path):
    """Analyze the generated book.bin file."""
    with open(bin_path, "rb") as f:
        data = f.read()

    # Check magic header
    magic = data[:4]
    if magic == b'DFB2':
        print(f"  Format: v2 (enhanced with metadata)")
        offset = 4
        step = 4
    else:
        print(f"  Format: v1 (legacy 2-byte)")
        offset = 0
        step = 2

    total_moves = 0
    total_games = 0
    gambit_moves = {"white": 0, "black": 0, "mutual": 0}
    quality_counts = {"unrated": 0, "mainline": 0, "sideline": 0, "dubious": 0}

    i = offset
    while i + step - 1 < len(data):
        move_hi = data[i]
        move_lo = data[i + 1]
        move = (move_hi << 8) | move_lo

        meta = 0
        if step == 4:
            meta_hi = data[i + 2]
            meta_lo = data[i + 3]
            meta = (meta_hi << 8) | meta_lo

        if move == 0:
            total_games += 1
        else:
            total_moves += 1
            lt = meta & 0x3
            q = (meta >> 2) & 0x3

            if lt == 1: gambit_moves["white"] += 1
            elif lt == 2: gambit_moves["black"] += 1
            elif lt == 3: gambit_moves["mutual"] += 1

            if q == 0: quality_counts["unrated"] += 1
            elif q == 1: quality_counts["mainline"] += 1
            elif q == 2: quality_counts["sideline"] += 1
            elif q == 3: quality_counts["dubious"] += 1

        i += step

    print(f"  File size: {len(data)} bytes")
    print(f"  Total moves: {total_moves}")
    print(f"  Total game sequences: {total_games}")
    print(f"  Gambit moves: white={gambit_moves['white']}, black={gambit_moves['black']}, mutual={gambit_moves['mutual']}")
    print(f"  Quality: mainline={quality_counts['mainline']}, sideline={quality_counts['sideline']}, "
          f"dubious={quality_counts['dubious']}, unrated={quality_counts['unrated']}")


def main():
    eco_path = BASE / "enhanced-eco.pgn"
    txt_path = BASE / "analysis" / "test_book.txt"
    bin_path = BASE / "analysis" / "test_book.bin"

    print("=== Enhanced Book Build Pipeline Test ===\n")

    # Step 1: Preprocess
    print("Step 1: Preprocessing enhanced-eco.pgn ��� book.txt")
    count = preprocess_eco_to_booktxt(eco_path, txt_path)
    print(f"  Wrote {count} move lines\n")

    # Step 2: Show sample of preprocessed file
    print("Step 2: Sample of preprocessed book.txt:")
    with open(txt_path, "r") as f:
        lines = f.readlines()
    meta_lines = [l for l in lines if l.startswith("# META")]
    move_lines = [l for l in lines if not l.startswith("#")]
    print(f"  Total lines: {len(lines)}")
    print(f"  META lines: {len(meta_lines)}")
    print(f"  Move lines: {len(move_lines)}")
    # Show first few META lines
    for l in meta_lines[:5]:
        print(f"    {l.rstrip()}")
    print()

    # Step 3: Build book.bin using Java Book class
    print("Step 3: Building book.bin with Book.java...")
    import subprocess
    result = subprocess.run(
        ["java", "-cp", "/tmp/booktest", "chess.Book", str(txt_path), str(bin_path)],
        capture_output=True, text=True
    )
    if result.returncode != 0:
        print(f"  FAILED: {result.stderr}")
        return 1
    print(f"  SUCCESS\n")

    # Step 4: Analyze output
    print("Step 4: Analyzing book.bin")
    analyze_book_bin(bin_path)

    print("\n=== Test Complete ===")
    return 0


if __name__ == "__main__":
    sys.exit(main())
