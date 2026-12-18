# Book Library — Enhanced Opening Book Research

This directory contains research materials, source data, tools, and references
for the enhanced DroidFish opening book project.

## Directory Structure

```
book-library/
├── README.md              # This file
├── sources.md             # Catalog of public PGN/book sources with license info
├── gambit-catalog.md      # Comprehensive gambit line inventory
├── tools.md               # Book-building tools and workflows
├── pgn/                   # Raw PGN source files (downloaded/curated)
│   ├── eco/               # ECO-classified opening lines
│   └── gambits/           # Gambit-specific collections
├── books/                 # Pre-built Polyglot .bin files for reference
└── analysis/              # Coverage analysis, gap reports, statistics
```

## Project Goal

Build an enhanced chess opening book that:
1. Covers most standard openings for both White and Black
2. Includes deep gambit lines with color-specific metadata
3. Balances coverage across all ECO categories (A00–E99)
4. Supports gambit color-coding in the DroidFish UI
5. Remains compact enough for Android (current SQLite book: 2.45 MB raw,
   approximately 0.79 MB for packaged book assets)

## License

All source data must be GPL-3.0 compatible. See `sources.md` for per-source
license details.

## Offline explorer

The explorer and computer play now share one SQLite database in the Android
app's assets (`opening-explorer.db`), which replaces the old internal binary.
It retains all 4,107 curated lines and combines them with game statistics from
5,506 eligible January 2025 Lichess broadcast records. Curated continuations are
not counted as games. The SQLite file is 2,453,504 bytes before APK compression.
The legacy `book.bin` and its runtime reader/build task have been removed;
curated source data and historical build/validation tools remain for provenance.

`analysis/build_local_explorer.py` builds prepared explorer books from local PGN
or `.pgn.zst` inputs; it never queries an online opening service. The generated
JSON manifest records source hashes, filtering, coverage and the database hash.
`analysis/test_local_explorer.py` checks transpositions, per-game counting and
retention of rare curated lines. See [the integration and rebuild instructions](../docs/reference/opening-book.md#offline-opening-explorer).

The app can import completed standard-start PGN games or a prepared explorer
`.db` through the system document picker. Imports are stored privately and
replace the previous imported book only after a successful build and validation.
Larger source collections can be compiled on a computer and imported as a book.
Select **Use for play** to make an imported book take priority over the bundled
book. Existing user Polyglot/CTG/ABK selections also take priority. Gaps fall back
to bundled moves, then normal engine search; explicit No Book suppresses both.
