# Public Opening Book Sources

## PGN Opening Databases

| Source | Description | License | URL |
|--------|------------|---------|-----|
| Lichess Chess Openings | Aggregated ECO opening names + move lines | CC0 data (see checked-in COPYING.txt) | https://github.com/lichess-org/chess-openings |
| Lichess broadcasts, January 2025 | Offline explorer statistics; completed standard games with both recorded ratings >=2000 | CC BY-SA 4.0; attribution and changes in app assets/opening-explorer-NOTICE.txt | https://database.lichess.org/broadcast/lichess_db_broadcast_2025-01.pgn.zst |
| Lichess Open Database | 7.6B+ rated games, monthly PGN dumps | CC0 (game data) | https://database.lichess.org/ |
| SCID eco.pgn | Standard ECO classification file (~2000 lines) | GPL | https://github.com/benini/scid |
| SCID vs. PC | Active SCID fork with updated ECO data | GPL | https://scidvspc.sourceforge.net/ |
| PGN Mentor | 1M+ GM games sorted by ECO opening | Free download (verify terms) | https://www.pgnmentor.com/files.html |

## Pre-Built Polyglot Books (.bin)

| Source | Contents | License | URL |
|--------|----------|---------|-----|
| Donna Opening Books | gm2001.bin, komodo.bin, rodent.bin | Free/Open | https://github.com/michaeldv/donna_opening_books |
| Free Opening Books | Curated Polyglot collection | Free | https://github.com/gmcheems-org/free-opening-books |
| Stockfish Books | Official test/development books | GPL-compatible | https://github.com/official-stockfish/books |

## Gambit-Specific Sources

| Source | Description | Notes |
|--------|------------|-------|
| PGN Mentor — by opening | Individual opening PGN files | Filter for gambit ECO codes |
| Lichess Explorer API | Query specific gambit positions | https://lichess.org/api#tag/Opening-Explorer |
| ECO codes for gambits | C30-C39 (King's Gambit), C51-C52 (Evans), D31-D32 (QGA), A57-A59 (Benko) | Standard classification |

## Book-Building Tools

| Tool | Description | License | URL |
|------|------------|---------|-----|
| pgn-extract | PGN cleaning, filtering, dedup | GPL-3.0 | https://github.com/kentdjb/pgn-extract |
| Polyglot Book Gen | Builds .bin from PGN with UCI analysis | Open | https://github.com/jjoshua2/Polyglot-Book-Gen |
| cbuild | PGN filtering + Polyglot builder | Open | https://github.com/lichapibot/cbuild |
| python-chess | Python library with Polyglot read/write | GPL-3.0 | https://python-chess.readthedocs.io/ |
| chess-visualization | Position-graph design reference, reviewed at a0a38b9dbce13e1fb5d7cd0a70f6f9b8066d7882; no upstream runtime code/assets bundled | Declares MIT; its data/artwork have separate notices | https://github.com/joshuadam/chess-visualization |

## ECO Gambit Code Reference

### White Gambits
- **C30-C39**: King's Gambit (all variations)
- **C51-C52**: Evans Gambit
- **C44**: Scotch Gambit, Göring Gambit
- **C21-C22**: Danish Gambit, Center Game
- **B21**: Smith-Morra Gambit (anti-Sicilian)
- **D08**: Albin Counter-Gambit (from Black side)
- **A52**: Budapest Gambit (Black)

### Black Gambits
- **A57-A59**: Benko Gambit
- **D08**: Albin Counter-Gambit
- **A52**: Budapest Gambit
- **C40**: Latvian Gambit
- **B21**: Sicilian Smith-Morra (declined/accepted from Black view)
- **C63**: Jaenisch (Schliemann) Gambit in Ruy Lopez

### Mutual/Complex Gambits
- **D31-D32**: QGA lines
- **C67**: Marshall Attack (Ruy Lopez)
- **B20**: Wing Gambit (Sicilian)
