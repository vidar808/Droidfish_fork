# Book-Building Tools & Workflow

## Tool Chain

### 1. pgn-extract (GPL-3.0)
- **Repo**: https://github.com/kentdjb/pgn-extract
- **Purpose**: Clean, filter, deduplicate, and transform PGN files
- **Key features**:
  - Filter by ECO code, player, date range
  - Extract unique games, remove duplicates
  - Output in various formats (PGN, EPD, UCI move lists)
  - Handles millions of games efficiently

### 2. python-chess (GPL-3.0)
- **Repo**: https://github.com/niklasf/python-chess
- **Purpose**: Read/write Polyglot books, parse PGN, validate moves
- **Key features**:
  - `chess.polyglot` module for .bin file I/O
  - Full PGN parser with annotation support
  - Board representation with legal move generation
  - Can build custom Polyglot books programmatically

### 3. Polyglot (GPL)
- **Purpose**: Original tool for creating .bin opening books
- **Commands**:
  ```
  polyglot make-book -pgn input.pgn -bin output.bin -min-game 1
  polyglot merge-book -in1 book1.bin -in2 book2.bin -out merged.bin
  polyglot dump-book -bin book.bin  # inspect contents
  ```

### 4. Existing DroidFish Build Pipeline
- **Location**: `droidfish/buildSrc/src/main/java/chess/`
- **Flow**: `eco.pgn` → Gradle preprocessing → `Book.java` → `book.bin`
- **Modification target**: Extend Book.java for 4-byte entries with metadata

## Proposed Build Workflow

```
Phase 1: Source Data Collection
  ┌──────────────┐    ┌──────────────┐    ┌──────────────┐
  │ Lichess Chess │    │  SCID ECO    │    │  PGN Mentor  │
  │  Openings     │    │  Database    │    │  GM Games    │
  └──────┬───────┘    └──────┬───────┘    └──────┬───────┘
         │                    │                    │
         └────────────┬───────┘────────────────────┘
                      ▼
Phase 2: Curation & Annotation
  ┌──────────────────────────────────┐
  │  pgn-extract (clean/filter/dedup)│
  │  + Manual gambit tagging         │
  │  + Depth extension for key lines │
  └──────────────┬───────────────────┘
                 ▼
Phase 3: Enhanced eco.pgn
  ┌──────────────────────────────────┐
  │  enhanced-eco.pgn                │
  │  - [ECO], [Opening], [Variation] │
  │  - [LineType "gambit-white"]     │
  │  - [Quality "mainline"]          │
  │  - Deeper move sequences         │
  └──────────────┬───────────────────┘
                 ▼
Phase 4: Book Generation
  ┌──────────────────────────────────┐
  │  Extended Book.java              │
  │  - 4-byte entries (move + meta)  │
  │  - Gambit color flags            │
  │  - Line quality rating           │
  │  → enhanced-book.bin             │
  └──────────────┬───────────────────┘
                 ▼
Phase 5: Runtime Integration
  ┌──────────────────────────────────┐
  │  Extended InternalBook.java      │
  │  - Parse metadata from 4-byte    │
  │  - Expose gambit/color info      │
  │  - UI color-coding support       │
  └──────────────────────────────────┘
```

## python-chess Quick Reference

```python
import chess
import chess.pgn
import chess.polyglot

# Read a Polyglot book
with chess.polyglot.open_reader("book.bin") as reader:
    board = chess.Board()
    for entry in reader.find_all(board):
        print(f"{entry.move} weight={entry.weight} learn={entry.learn}")

# Build a Polyglot book from scratch
entries = []
board = chess.Board()
# Add entry: (key, move, weight, learn)
entries.append(chess.polyglot.Entry(
    key=chess.polyglot.zobrist_hash(board),
    move=board.parse_san("e4"),
    weight=100,
    learn=0
))
# Write sorted entries to file

# Parse PGN with annotations
with open("games.pgn") as f:
    game = chess.pgn.read_game(f)
    eco = game.headers.get("ECO", "")
    opening = game.headers.get("Opening", "")
    for move in game.mainline_moves():
        board.push(move)
```
