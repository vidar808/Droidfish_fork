# The bundled opening book

What the book that comes with the app contains, how gambits are marked, and how the book is built. To use books in the app, read [Openings](../guide/openings.md) in the user guide.

## Current default: one bundled book, user books first

The SQLite opening book is now the single bundled gameplay default. It contains
all 4,107 curated lines plus the selected game statistics described below. The
old Internal Book menu entry, `InternalBook.java`, `assets/book.bin`, and Gradle
`buildBook` task have been removed. The ECO source and classification database
remain available for opening names; the historical binary tooling/source is
retained for provenance and is not packaged or run during app builds.

Computer play and hints use the same priority:

1. The explicitly selected user book, when it supplies positive-weight legal
   moves. Its choices are used exclusively; bundled weights are not mixed in.
2. The bundled SQLite book when the selected user book has no usable moves.
3. Normal engine search when neither book has a move.

**No Book** suppresses every fallback. User books can be imported PGNs/prepared
explorer `.db` files, or existing Polyglot `.bin`, CTG and ABK books. After a local
import, select **Use for play** on Imported, or choose **My Imported Book** from
Select opening book. Completed imports invalidate the gameplay cache after
atomic publication. **Used for play** shows the active source in the explorer;
selecting the bundled source restores the default. Importing for study alone
does not silently replace a user's selected gameplay book.

New installations default to `local:`. Existing empty/`internal:` preferences
migrate to `local:`; explicit custom paths, Imported, ECO and No Book choices are
preserved. Optional online gameplay is an explicitly selected **Online Lichess
Book**, available after enabling it and supplying a token. Merely enabling that
setting cannot override a selected user book or the offline default.

The early internal-book format and the first two-option implementation below
are retained as historical records. This section governs current selection,
fallback and packaging behavior.

## Overview

The DroidFish internal opening book has been significantly enhanced with broader coverage,
gambit-specific metadata, and color-coded display support. The book now covers 4,107 opening
lines (up from 2,014) with 1,153 gambit-tagged entries that display in distinct colors.

## What Changed

### Expanded Coverage

| Metric | Before | After | Change |
|--------|--------|-------|--------|
| Total opening lines | 2,014 | 4,107 | +104% |
| Category A (Flank) | 338 | 871 | +158% |
| Category B (Semi-open) | 350 | 822 | +135% |
| Category C (Open) | 804 | 1,327 | +65% |
| Category D (Closed) | 324 | 686 | +112% |
| Category E (Indian) | 198 | 401 | +103% |
| book.bin size | 45 KB | 181 KB | +299% |
| eco.dat size | 96 KB | 214 KB | +123% |
| All 500 ECO codes | Yes | Yes | — |

Sources merged: DroidFish original eco.pgn + Lichess Chess Openings dataset (3,687 lines,
AGPL-3.0 / CC0 data). All moves validated as legal with python-chess.

### Gambit Classification

Every opening line is now classified with a `LineType`:

| LineType | Count | Color | Description |
|----------|-------|-------|-------------|
| `normal` | 2,954 | Default text | Standard openings |
| `gambit-white` | 943 | Warm golden | White sacrifices material (King's Gambit, Evans, Smith-Morra, etc.) |
| `gambit-black` | 203 | Cool steel blue | Black sacrifices material (Benko, Budapest, Marshall, counter-gambits) |
| `gambit-mutual` | 7 | Copper | Both sides sacrifice (complex tactical lines) |

Each line also carries a `Quality` tag:
- `mainline` (2,613) — well-established theoretical lines
- `sideline` (1,487) — less common alternatives
- `dubious` (7) — known weak openings (Fool's Mate, etc.)

### Gambit Arrow Colors

Book move arrows on the chess board now display in distinct colors for gambit lines:
- **White gambit arrows**: warm golden tone (lighter) — e.g. King's Gambit, Evans, Smith-Morra
- **Black gambit arrows**: cool steel blue tone (darker) — e.g. Benko, Budapest, Marshall Attack
- **Mutual gambit arrows**: copper/muted red tone — complex tactical lines
- **Normal book arrows**: unchanged (standard arrow colors by position)

The book notation text at the bottom remains in the default font color. When a gambit
move is played, the ECO opening name automatically updates to show the gambit name
(e.g. "King's Gambit Accepted" or "Benko Gambit"), since all gambit lines are included
in the expanded ECO database (eco.dat).

Colors are theme-aware — each of the 7 color themes has tuned gambit arrow colors.

## Technical Details

### Binary Format v2

The book binary format was extended from 2-byte to 4-byte entries, with a magic header
for backward compatibility:

```
Header: "DFB2" (4 bytes) — identifies v2 format

Per move entry (4 bytes):
  Bytes 0-1: Move encoding (unchanged)
    Bits 0-5:   from square
    Bits 6-11:  to square
    Bits 12-14: promotion type
    Bit 15:     bad move flag

  Bytes 2-3: Metadata (new)
    Bits 0-1:   LineType (0=normal, 1=gambit-white, 2=gambit-black, 3=gambit-mutual)
    Bits 2-3:   Quality  (0=unrated, 1=mainline, 2=sideline, 3=dubious)
    Bits 4-15:  Reserved

Terminator: 0x00000000 (4 zero bytes)
```

InternalBook.java auto-detects v1 (legacy 2-byte) vs v2 (4-byte) format by checking
for the `DFB2` magic header, so old book.bin files continue to work.

### eco.pgn Extended Headers

The PGN source file now supports two new optional headers per entry:

```pgn
[ECO "C33"]
[Opening "King's Gambit Accepted"]
[Variation "Bishop's Gambit"]
[LineType "gambit-white"]
[Quality "mainline"]

e4 e5 f4 exf4 Bc4 *
```

These are processed during the Gradle `buildBook` task, converted to `# META` comment
lines in the intermediate book.txt, and encoded into the 2-byte metadata field by Book.java.

EcoBuilder.java ignores these headers (it only reads ECO, Opening, Variation), so eco.dat
generation is unaffected.

### Files Modified

| File | Purpose |
|------|---------|
| `buildSrc/src/main/java/chess/eco.pgn` | Expanded from 2,014 to 4,107 entries with LineType/Quality headers |
| `buildSrc/src/main/java/chess/Book.java` | 4-byte entries, DFB2 magic header, META line parsing |
| `DroidFishApp/build.gradle` | buildBook task preserves LineType/Quality as META comments |
| `DroidFishApp/.../book/InternalBook.java` | Auto-detects v1/v2 format, parses metadata, stores in BookEntry |
| `DroidFishApp/.../book/DroidBook.java` | BookEntry gains lineType/quality; getAllBookMoves() emits color tags |
| `DroidFishApp/.../ColorTheme.java` | 3 new color constants (GAMBIT_WHITE, GAMBIT_BLACK, GAMBIT_MUTUAL) per theme |
| `DroidFishApp/.../DroidFish.java` | styledText() extended for color tags; gambit arrow types passed to board |
| `DroidFishApp/.../GUIInterface.java` | ThinkingInfo gains bookMoveTypes field |
| `DroidFishApp/.../DroidChessController.java` | Threads bookMoveTypes through SearchListener → ThinkingInfo |
| `DroidFishApp/.../SearchListener.java` | notifyBookInfo() gains bookMoveTypes parameter |
| `DroidFishApp/.../view/ChessBoard.java` | Gambit-colored arrow paints; setMoveHints() accepts hint types |
| `DroidFishApp/src/main/assets/book.bin` | Rebuilt: 181 KB v2 format |
| `DroidFishApp/src/main/assets/eco.dat` | Rebuilt: 214 KB with expanded ECO tree |

### Gambit Classification Logic

Gambit color is determined by opening name pattern matching:
- **Black gambits**: Counter-gambits, Benko, Budapest, Albin, Englund, Latvian, Schliemann,
  Marshall Attack, Blumenfeld, Falkbeer, Stafford, Elephant Gambit, etc.
- **White gambits**: King's Gambit family, Evans, Scotch, Danish, Smith-Morra, Wing,
  Blackmar-Diemer, Vienna, Urusov, Max Lange, Halloween, QGA, etc.
- **Mutual**: Complex lines where both sides sacrifice (e.g., Two Knights Defense sharp lines)

## Research & Build Tools

The `book-library/` directory contains all research materials and tooling:

```
book-library/
��── enhanced-eco.pgn              # Master enhanced PGN (source of truth)
├── README.md                     # Project overview
├── sources.md                    # Public source catalog with licenses
├── gambit-catalog.md             # Complete gambit inventory by color
├── tools.md                      # Build workflow and tool reference
├── pgn/eco/
│   ├── lichess-openings/         # Lichess Chess Openings dataset
│   ├── scid.eco                  # SCID ECO reference database
│   └── original-eco.pgn          # Backup of original DroidFish eco.pgn
└── analysis/
    ├── analyze_coverage.py       # Coverage statistics across sources
    ├── merge_sources.py          # Merge + gambit classification tool
    ├── validate_enhanced_eco.py  # Legal move + metadata validation
    ├── test_book_build.py        # End-to-end build pipeline test
    └── coverage_report.txt       # Comparative coverage report
```

### Adding New Lines

To add opening lines to the book:

1. Edit `book-library/enhanced-eco.pgn` (the master source)
2. Add entries with proper ECO/Opening/Variation/LineType/Quality headers
3. Run `python3 book-library/analysis/validate_enhanced_eco.py` to verify
4. Copy to `droidfish/buildSrc/src/main/java/chess/eco.pgn`
5. Rebuild with `./gradlew assembleDebug`

### Adjusting Gambit Colors

Edit the theme arrays in `ColorTheme.java`. The last 3 values in each theme array are:
`gambitWhite`, `gambitBlack`, `gambitMutual` (ARGB hex strings).

## Offline Opening Explorer

The dedicated Opening Explorer now opens on **Local**, without a Lichess token
or network request. Its native board, legal-move handling, navigation and move
table are retained. Optional Masters/Lichess/Player tabs require explicit
selection and the existing token settings. Lichess has not been removed: broad
online coverage remains available while local coverage is evaluated.

The bundled `opening-explorer.db` contains 11,546 positions and 12,523 directed
moves. It retains every position/move in the 4,107 curated opening lines, plus
selected frequent positions and connecting paths from 5,506 completed standard
games in the January 2025 Lichess broadcasts where both players have a recorded
rating of at least 2000. Observed openings are followed for up to 40 half-moves
(20 full moves); curated lines retain their full original depth. The source
archive has 22,851 records; 17,345 were excluded by the stated filters or invalid
game parsing. This starter is a selected historical sample, not the full Lichess
database or a guarantee of current opening theory.

Positions are keyed by piece placement, side to move, castling rights and a
legally usable en-passant square. Move counters are excluded. Each PGN record
counts once per position and once per directed move, even under repetitions.
Move results are counted directly from the games taking that move; a transposed
destination's pooled results are never substituted for an incoming move's WDL.
Percentages use games reaching the current position as their denominator;
outgoing totals can differ at terminal positions, pruning boundaries or repeated
positions with several continuations in the same game.

Curated line counts and gambit/quality metadata remain separate from observed
games. **Line** indicates a continuation without observed results; its WDL bar
remains empty. Gambit move labels/arrows retain the existing theme colors.
Source text can be tapped to see bundled attribution and coverage notes. The
manifest records exact source and database SHA-256 hashes. Game statistics are
CC BY-SA 4.0, with source attribution, changes and full license text shipped in
assets; existing curated source/data notices continue to apply.

**Import** accepts a PGN file, a prepared DroidFish explorer `.db` file, or a
Polyglot `.bin` / Arena `.abk` book through Android's document picker. The
**Imported** tab queries the private PGN/.db book separately from the starter.
PGN import streams one bounded record at a time and validates every main line:

- Finished games (`1-0`, `0-1`, `1/2-1/2`) add results along their main line.
- Unfinished lines (`*`) and RAV variations are repertoire moves (`line_count`).
  For play, a move with no results is weighted by how many imported records use
  it, so a repertoire is played as prepared.
- Moves annotated `?`, `??`, `?!`, `$2`, `$4` or `$6` are tagged dubious (unless
  another record has them without such a mark). They stay browsable but are
  never chosen for play.
- An illegal move inside a variation drops that variation; an illegal main-line
  move, unbalanced parentheses or a non-standard start skip the record.

Polyglot/ABK files are size-checked, copied to app-private `files/user-books/`
(no all-files storage permission needed, 512 MB limit) and selected for play;
**Select opening book** lists them and offers **Import book file…**. CTG books
consist of three files and still go in `DroidFish/book`. Limits for PGN are 128 MB input, 50,000 accepted games, 250,000 positions,
1 MB per game, and 40 opening half-moves. Compile larger collections into a
prepared book on a computer. Prepared books use the same 128 MB file limit and
are checked for schema/version, integrity, references, nonnegative consistent
results and legal moves/destinations. Failed or cancelled imports retain the
previous book. Closing or rotating the explorer cancels an active import;
completed imports persist across app restarts.

**Bundled Opening Book (offline)** is now the default for computer play and
board hints. Selected user books take priority, as described above. Queries run off the UI
thread. Computer play awaits a cold selected book in a background thread before
choosing a move, with a five-second bound and cancellation when the turn changes.
The bundled book supplies fallback for a missing/unavailable user book or a
timeout; hints can use that fallback immediately while loading. With no bundled
move available, normal engine search takes over. Curated-only dubious moves are
excluded from computer selection. Imported books now support actual gameplay,
as do existing Polyglot/CTG/ABK books. Explicit No Book disables book use entirely.
**Use only the selected book** (setting `bookUserOnly`) turns off the bundled
fallback for a selected user book: when it has no move, the engine searches.

Curated quality tags: when several curated lines share a move, the most
favourable tag wins (mainline > sideline > unrated > dubious), so a dubious
line cannot taint shared moves such as 1.e4. Only moves played in no game and
tagged dubious are excluded from computer selection.

The database is 2,453,504 bytes uncompressed. The debug APK contains 791,229
compressed bytes (about 0.79 MB) for the database, manifest and both notice/license
files together. Runtime readers keep a
128-position cache and query the indexed SQLite file, rather than loading an
entire graph into memory. Android keeps a private database copy in addition to
the packaged asset. No extra engine, Node.js runtime, JavaScript viewer or web
server is bundled. A graph visualization is a subsequent UI enhancement.

### Rebuild a starter or larger book

Install `python-chess` and `zstandard` in a development environment. Download the
source archive separately and verify it against
`https://database.lichess.org/broadcast/sha256sums.txt`. The bundled input's hash is
`301bb574c3aca71d51a070ef7c43954434c10601e90869a262adf21c38801423`.
From the repository root:

```sh
python3 book-library/analysis/build_local_explorer.py \
  /path/to/lichess_db_broadcast_2025-01.pgn.zst \
  --output droidfish/DroidFishApp/src/main/assets/opening-explorer.db \
  --source 'Lichess broadcasts, January 2025' \
  --source-url 'https://database.lichess.org/#broadcasts' \
  --license 'CC BY-SA 4.0'

python3 -m unittest discover -s book-library/analysis -p test_local_explorer.py -v
```

For an external book, choose an output path outside app assets and increase
`--max-positions`/`--plies` as needed; `--min-rating 0` includes unranked records.
Preserve the actual input's attribution/license. The JSON manifest is generated
alongside the book; do not edit the database or manifest independently. The
bundled build is intentionally generated separately from ordinary Gradle builds,
which work without downloading game data or installing Python dependencies.

### Implementation verification, 2026-12-05 UTC

The debug APK builds with the checkout's existing native engine binaries; no
fresh native engine build or physical-device qualification is claimed. The JVM
suite passes 83 tests, the compiler regressions pass five, and 19 targeted
Android 34 emulator checks pass with airplane mode enabled and no active default
network. The Android checks cover token-free loading, real results and gambit
metadata, independent transposition move results, PGN/prepared-book import,
rejection of a damaged move graph, failed/interrupted import preservation,
offline computer-book selection, and position/move-path restoration after
recreation, first-visit computer book loading without blocking the UI, and
cancellation of a pending computer move. The unified-default checks additionally
verify imported/Polyglot priority without mixing weights, bundled gap fallback,
No Book, replacement-cache invalidation, legacy selection migration, actual cold
imported-book computer play, the Use for play flow, and absence of the removed
binary from app assets. All 4,107 curated source lines were separately replayed against the
generated database and retained. The initial stronger recreation check exposed
a missing move-path refresh; the correction and passing rerun are included.

A real main-activity pause/resume check also verifies persisted legacy migration
and that a book chosen in the explorer becomes the actual gameplay source on
return. That check covers a previously missing preference-refresh bridge. A
changed book selection cancels/restarts pending search so an older source cannot
complete a stale move. Earlier default-switch records remain in
`verification-before-default-switch.json` and its companion logs.

The initial seven Android checks did not exercise actual computer play on a
cold local cache. A subsequent caller review found that the computer could use
the internal fallback before the selected SQLite book loaded. The correction
extends the existing background book-request/resume mechanism to local data;
two deterministic regressions hold the database worker to verify both waiting
and cancellation. The initial verification receipt/log are retained as
`verification-initial.json` and `android-tests-initial.txt`; the current receipt
and rebuilt APK include the correction. No engine-match strength gain is claimed.

The former `book.bin` contained 8,036 distinct position/move choices. The SQLite
starter contains 12,523, including 4,487 observed choices outside the curated
set (55.8% more choices). The internal book derives weights from the square root
of curated-line occurrence counts; the new book uses observed game frequency,
with weight 1 for unobserved eligible curated continuations. Both apply the
existing Book randomization control. At its default setting, the starting-position
weights give e4 about 28.89% in the internal book and 49.14% in the new book;
f4 receives about 3.24% versus 0.18%. These are calculated selection probabilities,
not measured game outcomes. WDL is displayed for study and is not currently used
to optimize the computer's book choices. The internal book was the default in
that earlier two-option implementation; it has since been removed in favor of
the unified bundled default described at the top of this document.

The [verification receipt](../../qa/artifacts/offline-explorer/verification.json)
records source hashes observed after the tests, APK checksum, exact packaged
asset sizes and test boundaries. [Emulator screenshot](../../qa/artifacts/offline-explorer/screen.png).
The graph visualization and physical-device acceptance remain subsequent work;
the delivered capability is the native offline explorer and import path.
