#!/usr/bin/env python3
"""
Coverage analysis for DroidFish opening book enhancement project.

Parses three sources:
  1. Current DroidFish eco.pgn (PGN with ECO/Opening/Variation headers)
  2. Lichess Chess Openings (TSV: eco, name, pgn)
  3. SCID scid.eco (compact: ECO_code "Name" moves *)

Produces a comparative coverage report.
"""

import re
import os
import sys
from collections import defaultdict, Counter
from pathlib import Path

BASE = Path(__file__).resolve().parent.parent

# ---------------------------------------------------------------------------
# Parsers
# ---------------------------------------------------------------------------

def parse_droidfish_eco(filepath):
    """Parse DroidFish eco.pgn. Returns list of dicts with eco, opening, variation, moves, depth."""
    entries = []
    eco = opening = variation = ""
    with open(filepath, "r") as f:
        for line in f:
            line = line.strip()
            m = re.match(r'\[ECO "(.+?)"\]', line)
            if m:
                eco = m.group(1)
                continue
            m = re.match(r'\[Opening "(.+?)"\]', line)
            if m:
                opening = m.group(1)
                continue
            m = re.match(r'\[Variation "(.+?)"\]', line)
            if m:
                variation = m.group(1)
                continue
            if line and not line.startswith("[") and not line == "":
                # Move line
                moves_raw = line.rstrip()
                # Remove result markers
                moves_raw = re.sub(r'\s*(1-0|0-1|1/2-1/2|\*)\s*$', '', moves_raw)
                moves = moves_raw.split()
                depth = len(moves)  # half-moves
                is_gambit = "gambit" in opening.lower() or "gambit" in variation.lower()
                entries.append({
                    "eco": eco,
                    "opening": opening,
                    "variation": variation,
                    "moves": moves,
                    "depth": depth,
                    "is_gambit": is_gambit,
                    "name": f"{opening}" + (f", {variation}" if variation else ""),
                })
                # Reset variation for next entry
                variation = ""
    return entries


def parse_lichess_openings(directory):
    """Parse Lichess TSV files (a.tsv through e.tsv). Returns list of dicts."""
    entries = []
    for letter in "abcde":
        filepath = os.path.join(directory, f"{letter}.tsv")
        if not os.path.exists(filepath):
            continue
        with open(filepath, "r") as f:
            header = f.readline()  # skip header
            for line in f:
                parts = line.strip().split("\t")
                if len(parts) < 3:
                    continue
                eco, name, pgn = parts[0], parts[1], parts[2]
                # PGN has move numbers like "1. e4 e5 2. Nf3"
                # Strip move numbers to count actual moves
                moves_clean = re.sub(r'\d+\.+\s*', '', pgn).split()
                depth = len(moves_clean)
                is_gambit = "gambit" in name.lower()
                entries.append({
                    "eco": eco,
                    "name": name,
                    "depth": depth,
                    "is_gambit": is_gambit,
                })
    return entries


def parse_scid_eco(filepath):
    """Parse SCID scid.eco format. Returns list of dicts."""
    entries = []
    with open(filepath, "r") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            # Format: A00a "Opening Name" 1.e4 e5 2.Nf3 *
            m = re.match(r'^([A-E]\d{2}[a-z]?\d?)\s+"(.+?)"\s+(.+)$', line)
            if not m:
                continue
            eco_full = m.group(1)
            name = m.group(2)
            moves_raw = m.group(3)
            # Strip result marker
            moves_raw = re.sub(r'\s*\*\s*$', '', moves_raw)
            # Strip move numbers
            moves_clean = re.sub(r'\d+\.+\s*', '', moves_raw).split()
            depth = len(moves_clean)
            eco = eco_full[:3]  # Base ECO code (e.g. A00)
            is_gambit = "gambit" in name.lower()
            entries.append({
                "eco": eco,
                "eco_full": eco_full,
                "name": name,
                "depth": depth,
                "is_gambit": is_gambit,
            })
    return entries


# ---------------------------------------------------------------------------
# Analysis
# ---------------------------------------------------------------------------

def category_stats(entries, label):
    """Compute per-category statistics."""
    cats = defaultdict(list)
    for e in entries:
        cat = e["eco"][0] if e["eco"] else "?"
        cats[cat].append(e)

    print(f"\n{'='*70}")
    print(f"  {label}")
    print(f"  Total entries: {len(entries)}")
    print(f"{'='*70}")

    eco_codes = set()
    gambit_count = 0
    for e in entries:
        eco_codes.add(e["eco"])
        if e.get("is_gambit"):
            gambit_count += 1

    print(f"  Unique ECO codes: {len(eco_codes)}")
    print(f"  Gambit lines: {gambit_count}")
    print()

    print(f"  {'Cat':<5} {'Lines':>6} {'Gambits':>8} {'Avg Depth':>10} {'Min':>5} {'Max':>5} {'ECO Codes':>10}")
    print(f"  {'-'*50}")

    for cat in "ABCDE":
        ents = cats.get(cat, [])
        if not ents:
            print(f"  {cat:<5} {'0':>6}")
            continue
        depths = [e["depth"] for e in ents]
        gambits = sum(1 for e in ents if e.get("is_gambit"))
        eco_set = set(e["eco"] for e in ents)
        avg_d = sum(depths) / len(depths)
        print(f"  {cat:<5} {len(ents):>6} {gambits:>8} {avg_d:>10.1f} {min(depths):>5} {max(depths):>5} {len(eco_set):>10}")

    print()
    return cats


def gambit_report(entries, label):
    """Report gambit-specific details."""
    gambits = [e for e in entries if e.get("is_gambit")]
    if not gambits:
        return

    print(f"\n  Gambit Lines in {label} ({len(gambits)} total):")
    print(f"  {'-'*60}")

    # Group by ECO category
    by_cat = defaultdict(list)
    for g in gambits:
        by_cat[g["eco"][0]].append(g)

    for cat in "ABCDE":
        cat_gambits = by_cat.get(cat, [])
        if cat_gambits:
            print(f"    {cat}: {len(cat_gambits)} lines")
            # Show unique gambit names
            names = sorted(set(g["name"] for g in cat_gambits))
            for n in names[:10]:
                print(f"       - {n}")
            if len(names) > 10:
                print(f"       ... and {len(names) - 10} more")
    print()


def gap_analysis(droidfish, lichess, scid):
    """Identify ECO codes present in Lichess/SCID but missing from DroidFish."""
    df_ecos = set(e["eco"] for e in droidfish)
    li_ecos = set(e["eco"] for e in lichess)
    sc_ecos = set(e["eco"] for e in scid)

    all_ecos = sorted(li_ecos | sc_ecos)
    missing = sorted(e for e in all_ecos if e not in df_ecos)

    print(f"\n{'='*70}")
    print(f"  GAP ANALYSIS: ECO Codes Missing from DroidFish")
    print(f"{'='*70}")
    print(f"  DroidFish ECO codes: {len(df_ecos)}")
    print(f"  Lichess ECO codes:   {len(li_ecos)}")
    print(f"  SCID ECO codes:      {len(sc_ecos)}")
    print(f"  Missing from DroidFish: {len(missing)}")
    print()

    if missing:
        by_cat = defaultdict(list)
        for eco in missing:
            by_cat[eco[0]].append(eco)
        for cat in "ABCDE":
            codes = by_cat.get(cat, [])
            if codes:
                print(f"  {cat}: {', '.join(codes)}")
    print()

    # Gambit gaps
    df_gambit_names = set()
    for e in droidfish:
        if e.get("is_gambit"):
            df_gambit_names.add(e["name"].lower())

    li_gambit_names = set()
    for e in lichess:
        if e.get("is_gambit"):
            li_gambit_names.add(e["name"].lower())

    missing_gambits = []
    for e in lichess:
        if e.get("is_gambit") and e["name"].lower() not in df_gambit_names:
            missing_gambits.append(e)

    if missing_gambits:
        unique_names = sorted(set(e["name"] for e in missing_gambits))
        print(f"  Gambit lines in Lichess but NOT in DroidFish ({len(unique_names)} unique names):")
        for n in unique_names[:30]:
            eco = next(e["eco"] for e in missing_gambits if e["name"] == n)
            print(f"    [{eco}] {n}")
        if len(unique_names) > 30:
            print(f"    ... and {len(unique_names) - 30} more")
    print()


def depth_comparison(droidfish, lichess, scid):
    """Compare depth distributions."""
    print(f"\n{'='*70}")
    print(f"  DEPTH DISTRIBUTION COMPARISON")
    print(f"{'='*70}")

    for label, entries in [("DroidFish", droidfish), ("Lichess", lichess), ("SCID", scid)]:
        depths = [e["depth"] for e in entries]
        if not depths:
            continue
        buckets = Counter()
        for d in depths:
            if d <= 4:
                buckets["1-4"] += 1
            elif d <= 8:
                buckets["5-8"] += 1
            elif d <= 12:
                buckets["9-12"] += 1
            elif d <= 16:
                buckets["13-16"] += 1
            elif d <= 20:
                buckets["17-20"] += 1
            else:
                buckets["21+"] += 1

        print(f"\n  {label} (n={len(entries)}, avg={sum(depths)/len(depths):.1f}, max={max(depths)}):")
        for bucket in ["1-4", "5-8", "9-12", "13-16", "17-20", "21+"]:
            count = buckets.get(bucket, 0)
            pct = count / len(entries) * 100
            bar = "#" * int(pct / 2)
            print(f"    {bucket:>5} half-moves: {count:>5} ({pct:>5.1f}%) {bar}")
    print()


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def main():
    droidfish_eco = BASE.parent / "droidfish" / "buildSrc" / "src" / "main" / "java" / "chess" / "eco.pgn"
    lichess_dir = BASE / "pgn" / "eco" / "lichess-openings"
    scid_eco = BASE / "pgn" / "eco" / "scid.eco"

    print("Parsing DroidFish eco.pgn...")
    df = parse_droidfish_eco(droidfish_eco)

    print("Parsing Lichess Chess Openings...")
    li = parse_lichess_openings(lichess_dir)

    print("Parsing SCID scid.eco...")
    sc = parse_scid_eco(scid_eco)

    # Per-source stats
    category_stats(df, "DROIDFISH eco.pgn (Current Internal Book)")
    gambit_report(df, "DroidFish")

    category_stats(li, "LICHESS Chess Openings")
    gambit_report(li, "Lichess")

    category_stats(sc, "SCID scid.eco")
    gambit_report(sc, "SCID")

    # Comparisons
    gap_analysis(df, li, sc)
    depth_comparison(df, li, sc)

    # Summary recommendation
    print(f"{'='*70}")
    print(f"  SUMMARY & RECOMMENDATIONS")
    print(f"{'='*70}")
    print(f"""
  Current DroidFish book: {len(df)} lines across {len(set(e['eco'] for e in df))} ECO codes
  Lichess openings:       {len(li)} lines across {len(set(e['eco'] for e in li))} ECO codes
  SCID database:          {len(sc)} lines across {len(set(e['eco'] for e in sc))} ECO codes

  Key findings:
  - DroidFish has strong C-category coverage but weak E-category
  - Lichess dataset provides good modern opening names and lines
  - SCID has the deepest sub-classification (extended ECO codes)
  - Gambit lines need significant expansion (see gap analysis above)

  Recommended merge strategy:
  1. Use DroidFish eco.pgn as base (retains existing format)
  2. Add missing ECO codes from Lichess openings
  3. Deepen lines using SCID data (sub-codes → deeper variations)
  4. Tag all gambit entries with [LineType] headers
  5. Target ~3,000 entries with balanced category coverage
""")


if __name__ == "__main__":
    main()
