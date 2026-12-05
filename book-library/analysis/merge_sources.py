#!/usr/bin/env python3
"""
Merge DroidFish eco.pgn with Lichess Chess Openings to produce enhanced-eco.pgn.

Strategy:
1. Parse DroidFish eco.pgn as the base (preserves existing format)
2. Parse Lichess openings TSV files
3. Add missing Lichess lines that aren't already in DroidFish
4. Tag all gambit entries with [LineType "gambit-white|gambit-black|gambit-mutual"]
5. Tag quality: mainline for common openings, sideline for rare ones
6. Balance category coverage
7. Output enhanced-eco.pgn in DroidFish format
"""

import re
import os
import sys
from collections import defaultdict
from pathlib import Path

BASE = Path(__file__).resolve().parent.parent

# ---------------------------------------------------------------------------
# Gambit color classification
# ---------------------------------------------------------------------------

# These patterns indicate who is sacrificing material.
# "White gambit" = White offers a pawn/piece sacrifice
# "Black gambit" = Black offers a pawn/piece sacrifice (counter-gambits)
# Some gambits are mutual or ambiguous

BLACK_GAMBIT_PATTERNS = [
    # Counter-gambits (Black sacrifices)
    r"counter.?gambit",
    r"countergambit",
    # Specific Black gambits
    r"benko gambit",
    r"budapest gambit",
    r"budapest defence",
    r"albin.+counter",
    r"englund gambit",
    r"latvian gambit",
    r"schliemann",
    r"jaenisch",
    r"marshall attack",
    r"marshall gambit",
    r"blumenfeld",
    r"from.?gambit",
    r"from.s gambit",
    r"stafford gambit",
    r"elephant gambit",
    r"philidor.+counter",
    r"falkbeer",
    r"greco.+counter",
    r"calabrese counter",
    r"romford counter",
    r"poisoned pawn",
    r"o'sullivan gambit",  # Black gambit in Alekhine
    r"spielmann gambit",   # Various Black responses
    r"gent gambit",
    # Sicilian counter-gambits
    r"sicilian.+counter",
    r"wing gambit.+counter",
]

WHITE_GAMBIT_PATTERNS = [
    # King's Gambit family
    r"king.s gambit",
    r"^kga\b",
    r"^kgd\b",
    # Specific White gambits
    r"evans gambit",
    r"scotch gambit",
    r"g.ring gambit",
    r"goring gambit",
    r"danish gambit",
    r"smith.?morra",
    r"morra gambit",
    r"wing gambit",
    r"blackmar.?diemer",
    r"max lange",
    r"halloween gambit",
    r"vienna gambit",
    r"urusov gambit",
    r"ponziani gambit",
    r"salvio gambit",
    r"muzio gambit",
    r"allgaier gambit",
    r"kieseritzky gambit",
    r"bishop.s gambit",
    r"cunningham gambit",
    r"hanstein gambit",
    r"philidor gambit",
    r"lopez gambit",
    r"macdonnell.+gambit",
    r"lewis gambit",
    r"greco gambit",
    r"four pawns.? gambit",
    r"spike.+gambit",
    r"rasa.?studier",
    r"hector gambit",
    r"mieses gambit",
    r"hennig gambit",
    r"ulysses gambit",
    r"gedult gambit",
    r"spike lee gambit",
    r"alessi gambit",
    r"scandinavian gambit",  # White's 2.e4 sacrifice lines
    r"icelandic gambit",
    r"halasz gambit",
    r"centre game",
    r"center game",
    r"diemer.?duhm",
    r"hubsch gambit",
    r"staunton gambit",
    # QGA = White sacrifices the c4 pawn
    r"queen.s gambit accepted",
    r"qga\b",
]

MUTUAL_GAMBIT_PATTERNS = [
    r"two knights",  # Both sides sacrifice in sharp lines
]


def classify_gambit_color(name):
    """Classify who sacrifices in a gambit line. Returns 'gambit-white', 'gambit-black', 'gambit-mutual', or 'normal'."""
    lower = name.lower()
    if "gambit" not in lower and "marshall attack" not in lower and "poisoned pawn" not in lower:
        return "normal"

    # Check Black first (counter-gambits take priority)
    for pattern in BLACK_GAMBIT_PATTERNS:
        if re.search(pattern, lower):
            return "gambit-black"

    for pattern in WHITE_GAMBIT_PATTERNS:
        if re.search(pattern, lower):
            return "gambit-white"

    for pattern in MUTUAL_GAMBIT_PATTERNS:
        if re.search(pattern, lower):
            return "gambit-mutual"

    # Default: if "gambit" is in the name but we can't classify, try heuristics
    # Most gambits without "counter" in the name are White gambits
    if "gambit" in lower:
        return "gambit-white"

    return "normal"


def classify_quality(name, eco, depth):
    """Classify line quality. Returns 'mainline', 'sideline', or 'dubious'."""
    lower = name.lower()

    # Well-known dubious openings
    dubious_patterns = [
        r"fool.s mate", r"scholar.s mate", r"halloween",
        r"fried fox", r"creepy crawly",
    ]
    for p in dubious_patterns:
        if re.search(p, lower):
            return "dubious"

    # Very short lines are typically just classification markers
    if depth <= 2:
        return "sideline"

    # Main theoretical openings with deep lines
    if depth >= 8:
        return "mainline"

    return "sideline"


# ---------------------------------------------------------------------------
# Parsers
# ---------------------------------------------------------------------------

def parse_droidfish_eco(filepath):
    """Parse DroidFish eco.pgn. Returns list of entry dicts."""
    entries = []
    eco = opening = variation = ""
    with open(filepath, "r") as f:
        for line in f:
            line = line.rstrip("\n")
            stripped = line.strip()
            m = re.match(r'\[ECO "(.+?)"\]', stripped)
            if m:
                eco = m.group(1)
                continue
            m = re.match(r'\[Opening "(.+?)"\]', stripped)
            if m:
                opening = m.group(1)
                continue
            m = re.match(r'\[Variation "(.+?)"\]', stripped)
            if m:
                variation = m.group(1)
                continue
            if stripped and not stripped.startswith("["):
                moves_raw = stripped
                moves_str = re.sub(r'\s*(1-0|0-1|1/2-1/2|\*)\s*$', '', moves_raw).strip()
                full_name = opening + (f", {variation}" if variation else "")
                entries.append({
                    "eco": eco,
                    "opening": opening,
                    "variation": variation,
                    "moves": moves_str,
                    "name": full_name,
                    "source": "droidfish",
                })
                variation = ""
    return entries


def parse_lichess_openings(directory):
    """Parse Lichess TSV files. Returns list of entry dicts."""
    entries = []
    for letter in "abcde":
        filepath = os.path.join(directory, f"{letter}.tsv")
        if not os.path.exists(filepath):
            continue
        with open(filepath, "r") as f:
            f.readline()  # skip header
            for line in f:
                parts = line.strip().split("\t")
                if len(parts) < 3:
                    continue
                eco, name, pgn = parts[0], parts[1], parts[2]
                # Convert "1. e4 e5 2. Nf3 Nc6" → "e4 e5 Nf3 Nc6"
                moves_str = re.sub(r'\d+\.\s*', '', pgn).strip()
                # Normalize multiple spaces
                moves_str = re.sub(r'\s+', ' ', moves_str)

                # Split name into opening and variation
                # Lichess uses "Opening: Variation" or "Opening: Variation, Sub-variation"
                if ": " in name:
                    parts2 = name.split(": ", 1)
                    opening = parts2[0]
                    variation = parts2[1]
                else:
                    opening = name
                    variation = ""

                entries.append({
                    "eco": eco,
                    "opening": opening,
                    "variation": variation,
                    "moves": moves_str,
                    "name": name,
                    "source": "lichess",
                })
    return entries


# ---------------------------------------------------------------------------
# Merge logic
# ---------------------------------------------------------------------------

def normalize_moves(moves_str):
    """Normalize a move string for deduplication. Strip bad-move markers and extra spaces."""
    s = moves_str.strip()
    s = re.sub(r'\?', '', s)
    s = re.sub(r'\s+', ' ', s)
    # Normalize castling
    s = s.replace("O-O-O", "0-0-0").replace("O-O", "0-0")
    return s.lower()


def merge_entries(droidfish, lichess):
    """Merge DroidFish and Lichess entries, avoiding duplicates."""
    # Build set of existing move sequences for dedup
    existing_moves = set()
    for e in droidfish:
        existing_moves.add(normalize_moves(e["moves"]))

    merged = list(droidfish)  # Start with all DroidFish entries
    added = 0
    skipped_dup = 0

    for e in lichess:
        norm = normalize_moves(e["moves"])
        if norm in existing_moves:
            skipped_dup += 1
            continue
        if len(norm.split()) < 1:
            continue
        existing_moves.add(norm)
        merged.append(e)
        added += 1

    print(f"Merge: {len(droidfish)} DroidFish + {added} new Lichess = {len(merged)} total ({skipped_dup} duplicates skipped)")
    return merged


def add_metadata(entries):
    """Add LineType and Quality metadata to all entries."""
    for e in entries:
        e["line_type"] = classify_gambit_color(e["name"])
        depth = len(e["moves"].split())
        e["quality"] = classify_quality(e["name"], e["eco"], depth)
    return entries


def category_balance_report(entries):
    """Print category balance."""
    cats = defaultdict(lambda: {"total": 0, "gambits": 0})
    for e in entries:
        cat = e["eco"][0]
        cats[cat]["total"] += 1
        if e.get("line_type", "normal") != "normal":
            cats[cat]["gambits"] += 1

    print(f"\n  Category Balance:")
    print(f"  {'Cat':<5} {'Total':>6} {'Gambits':>8}")
    print(f"  {'-'*25}")
    for cat in "ABCDE":
        c = cats[cat]
        print(f"  {cat:<5} {c['total']:>6} {c['gambits']:>8}")
    print(f"  {'Total':<5} {sum(c['total'] for c in cats.values()):>6} {sum(c['gambits'] for c in cats.values()):>8}")


def write_enhanced_eco(entries, output_path):
    """Write entries in DroidFish eco.pgn format with extended headers."""
    gambit_count = 0
    with open(output_path, "w") as f:
        for e in entries:
            f.write(f'[ECO "{e["eco"]}"]\n')
            f.write(f'[Opening "{e["opening"]}"]\n')
            if e.get("variation"):
                f.write(f'[Variation "{e["variation"]}"]\n')

            line_type = e.get("line_type", "normal")
            quality = e.get("quality", "sideline")

            if line_type != "normal":
                f.write(f'[LineType "{line_type}"]\n')
                gambit_count += 1
            if quality != "sideline":
                f.write(f'[Quality "{quality}"]\n')

            f.write(f'\n{e["moves"]} *\n\n')

    print(f"\nWrote {len(entries)} entries to {output_path}")
    print(f"  Gambit-tagged lines: {gambit_count}")
    line_types = defaultdict(int)
    for e in entries:
        line_types[e.get("line_type", "normal")] += 1
    for lt, count in sorted(line_types.items()):
        print(f"    {lt}: {count}")


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def main():
    droidfish_eco = BASE.parent / "droidfish" / "buildSrc" / "src" / "main" / "java" / "chess" / "eco.pgn"
    lichess_dir = BASE / "pgn" / "eco" / "lichess-openings"
    output_path = BASE / "enhanced-eco.pgn"

    print("=== Enhanced ECO Merge Tool ===\n")

    print("Parsing DroidFish eco.pgn...")
    df = parse_droidfish_eco(droidfish_eco)
    print(f"  {len(df)} entries")

    print("Parsing Lichess Chess Openings...")
    li = parse_lichess_openings(lichess_dir)
    print(f"  {len(li)} entries")

    print("\nMerging...")
    merged = merge_entries(df, li)

    print("\nClassifying gambit types and quality...")
    merged = add_metadata(merged)

    category_balance_report(merged)

    # Write output
    write_enhanced_eco(merged, output_path)

    # Summary stats
    print(f"\n=== Final Statistics ===")
    sources = defaultdict(int)
    for e in merged:
        sources[e.get("source", "unknown")] += 1
    for src, count in sorted(sources.items()):
        print(f"  Source {src}: {count} entries")

    gambit_colors = defaultdict(int)
    for e in merged:
        lt = e.get("line_type", "normal")
        if lt != "normal":
            gambit_colors[lt] += 1
    if gambit_colors:
        print(f"\n  Gambit color breakdown:")
        for gc, count in sorted(gambit_colors.items()):
            print(f"    {gc}: {count}")


if __name__ == "__main__":
    main()
