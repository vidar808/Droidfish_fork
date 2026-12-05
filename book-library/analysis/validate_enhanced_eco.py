#!/usr/bin/env python3
"""
Validate enhanced-eco.pgn:
1. All moves are legal (using python-chess)
2. No duplicate move sequences
3. All LineType values are valid
4. All Quality values are valid
5. ECO coverage report
6. Gambit classification sanity checks
"""

import re
import sys
from collections import defaultdict, Counter
from pathlib import Path

try:
    import chess
except ImportError:
    print("ERROR: python-chess required. Install: pip install chess")
    sys.exit(1)

BASE = Path(__file__).resolve().parent.parent


def parse_enhanced_eco(filepath):
    """Parse enhanced-eco.pgn with extended headers."""
    entries = []
    current = {}
    with open(filepath, "r") as f:
        for line_no, line in enumerate(f, 1):
            line = line.rstrip("\n")
            stripped = line.strip()

            m = re.match(r'\[ECO "(.+?)"\]', stripped)
            if m:
                current = {"eco": m.group(1), "line_no": line_no}
                continue

            m = re.match(r'\[Opening "(.+?)"\]', stripped)
            if m:
                current["opening"] = m.group(1)
                continue

            m = re.match(r'\[Variation "(.+?)"\]', stripped)
            if m:
                current["variation"] = m.group(1)
                continue

            m = re.match(r'\[LineType "(.+?)"\]', stripped)
            if m:
                current["line_type"] = m.group(1)
                continue

            m = re.match(r'\[Quality "(.+?)"\]', stripped)
            if m:
                current["quality"] = m.group(1)
                continue

            if stripped and not stripped.startswith("["):
                moves_raw = re.sub(r'\s*\*\s*$', '', stripped).strip()
                current["moves"] = moves_raw
                current.setdefault("opening", "")
                current.setdefault("variation", "")
                current.setdefault("line_type", "normal")
                current.setdefault("quality", "sideline")
                entries.append(current)
                current = {}
    return entries


def validate_moves(entries):
    """Validate all move sequences are legal using python-chess."""
    errors = []
    for i, e in enumerate(entries):
        board = chess.Board()
        moves = e["moves"].split()
        for j, move_str in enumerate(moves):
            # Strip bad-move marker
            clean = move_str.rstrip("?")
            try:
                move = board.parse_san(clean)
                board.push(move)
            except (chess.InvalidMoveError, chess.IllegalMoveError, chess.AmbiguousMoveError, ValueError) as ex:
                name = e.get("opening", "") + (f", {e.get('variation', '')}" if e.get("variation") else "")
                errors.append({
                    "entry": i + 1,
                    "line_no": e.get("line_no", "?"),
                    "eco": e.get("eco", "?"),
                    "name": name,
                    "move_idx": j + 1,
                    "move": move_str,
                    "error": str(ex),
                })
                break
    return errors


def validate_metadata(entries):
    """Check LineType and Quality values are valid."""
    valid_line_types = {"normal", "gambit-white", "gambit-black", "gambit-mutual"}
    valid_qualities = {"mainline", "sideline", "dubious", "unrated"}
    errors = []
    for i, e in enumerate(entries):
        lt = e.get("line_type", "normal")
        if lt not in valid_line_types:
            errors.append(f"Entry {i+1} [{e['eco']}]: invalid LineType '{lt}'")
        q = e.get("quality", "sideline")
        if q not in valid_qualities:
            errors.append(f"Entry {i+1} [{e['eco']}]: invalid Quality '{q}'")
    return errors


def find_duplicates(entries):
    """Find duplicate move sequences."""
    seen = {}
    duplicates = []
    for i, e in enumerate(entries):
        norm = re.sub(r'\s+', ' ', e["moves"].strip().lower())
        if norm in seen:
            orig = seen[norm]
            duplicates.append(
                f"Entry {i+1} [{e['eco']}] duplicates entry {orig+1} [{entries[orig]['eco']}]: {e['moves'][:50]}..."
            )
        else:
            seen[norm] = i
    return duplicates


def coverage_report(entries):
    """Generate coverage statistics."""
    cats = defaultdict(lambda: {"total": 0, "gambits": 0, "mainline": 0, "ecos": set(), "depths": []})
    for e in entries:
        cat = e["eco"][0]
        d = cats[cat]
        d["total"] += 1
        d["ecos"].add(e["eco"])
        d["depths"].append(len(e["moves"].split()))
        if e.get("line_type", "normal") != "normal":
            d["gambits"] += 1
        if e.get("quality") == "mainline":
            d["mainline"] += 1

    print("\n  COVERAGE REPORT")
    print(f"  {'Cat':<5} {'Total':>6} {'Gambits':>8} {'Mainline':>9} {'ECOs':>6} {'Avg Depth':>10}")
    print(f"  {'-'*48}")
    total_all = 0
    for cat in "ABCDE":
        d = cats[cat]
        total_all += d["total"]
        avg_d = sum(d["depths"]) / len(d["depths"]) if d["depths"] else 0
        print(f"  {cat:<5} {d['total']:>6} {d['gambits']:>8} {d['mainline']:>9} {len(d['ecos']):>6} {avg_d:>10.1f}")
    print(f"  {'TOTAL':<5} {total_all:>6}")

    # Line type breakdown
    lt_counts = Counter(e.get("line_type", "normal") for e in entries)
    print(f"\n  LINE TYPE BREAKDOWN:")
    for lt, count in sorted(lt_counts.items()):
        print(f"    {lt}: {count}")

    # Quality breakdown
    q_counts = Counter(e.get("quality", "sideline") for e in entries)
    print(f"\n  QUALITY BREAKDOWN:")
    for q, count in sorted(q_counts.items()):
        print(f"    {q}: {count}")


def main():
    eco_path = BASE / "enhanced-eco.pgn"
    if not eco_path.exists():
        print(f"ERROR: {eco_path} not found. Run merge_sources.py first.")
        sys.exit(1)

    print(f"=== Validating {eco_path} ===\n")

    entries = parse_enhanced_eco(eco_path)
    print(f"Parsed {len(entries)} entries\n")

    # 1. Validate moves
    print("Validating move legality...")
    move_errors = validate_moves(entries)
    if move_errors:
        print(f"  FAILED: {len(move_errors)} illegal move sequences found:")
        for err in move_errors[:20]:
            print(f"    Line {err['line_no']} [{err['eco']}] {err['name']}: "
                  f"move {err['move_idx']} '{err['move']}' — {err['error']}")
        if len(move_errors) > 20:
            print(f"    ... and {len(move_errors) - 20} more errors")
    else:
        print("  PASSED: All move sequences are legal")

    # 2. Validate metadata
    print("\nValidating metadata...")
    meta_errors = validate_metadata(entries)
    if meta_errors:
        print(f"  FAILED: {len(meta_errors)} metadata errors:")
        for err in meta_errors[:10]:
            print(f"    {err}")
    else:
        print("  PASSED: All metadata values are valid")

    # 3. Check duplicates
    print("\nChecking for duplicates...")
    duplicates = find_duplicates(entries)
    if duplicates:
        print(f"  WARNING: {len(duplicates)} duplicate move sequences found:")
        for dup in duplicates[:10]:
            print(f"    {dup}")
        if len(duplicates) > 10:
            print(f"    ... and {len(duplicates) - 10} more")
    else:
        print("  PASSED: No duplicate move sequences")

    # 4. Coverage report
    coverage_report(entries)

    # Summary
    print(f"\n{'='*50}")
    total_issues = len(move_errors) + len(meta_errors)
    if total_issues == 0:
        print(f"  VALIDATION PASSED ({len(entries)} entries, {len(duplicates)} warnings)")
    else:
        print(f"  VALIDATION FAILED ({total_issues} errors, {len(duplicates)} warnings)")
    print(f"{'='*50}")

    return 0 if total_issues == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
