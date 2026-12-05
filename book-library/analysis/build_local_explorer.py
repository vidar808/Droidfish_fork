#!/usr/bin/env python3
"""Build the offline Android explorer. Requires python-chess (and zstandard for .zst).

Positions and directed moves count each completed game once. Curated ECO lines
are an independent overlay, never observations of game results. No network I/O.
"""
import argparse
import contextlib
import hashlib
import io
import json
from pathlib import Path
import sqlite3

import chess
import chess.pgn

APPLICATION_ID = 0x44464F42
SCHEMA_VERSION = 1
LINE_TYPES = {"normal": 0, "gambit-white": 1, "gambit-black": 2, "gambit-mutual": 3}
QUALITIES = {"unrated": 0, "mainline": 1, "sideline": 2, "dubious": 3}
# When several curated lines share a move, the most favourable tag wins, so a
# dubious line cannot taint the moves it shares with sound lines (1.e4, ...).
QUALITY_PREFERENCE = {1: 3, 2: 2, 0: 1, 3: 0}  # mainline > sideline > unrated > dubious
SCHEMA = """
PRAGMA application_id = 1145458498;
PRAGMA user_version = 1;
CREATE TABLE metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE positions (
 id INTEGER PRIMARY KEY, fen TEXT NOT NULL UNIQUE, opening TEXT NOT NULL,
 games INTEGER NOT NULL, white INTEGER NOT NULL, draws INTEGER NOT NULL, black INTEGER NOT NULL);
CREATE TABLE moves (
 position_id INTEGER NOT NULL REFERENCES positions(id),
 uci TEXT NOT NULL, san TEXT NOT NULL, next_id INTEGER NOT NULL REFERENCES positions(id),
 games INTEGER NOT NULL, white INTEGER NOT NULL, draws INTEGER NOT NULL, black INTEGER NOT NULL,
 line_count INTEGER NOT NULL, line_type INTEGER NOT NULL, quality INTEGER NOT NULL,
 PRIMARY KEY(position_id, uci));
"""


def position_key(board):
    return " ".join(board.fen(en_passant="legal").split()[:4])


@contextlib.contextmanager
def open_pgn(path):
    if path.suffix == ".zst":
        import zstandard
        with path.open("rb") as raw:
            with zstandard.ZstdDecompressor().stream_reader(raw) as stream:
                with io.TextIOWrapper(stream, encoding="utf-8-sig", errors="replace") as text:
                    yield text
    else:
        with path.open(encoding="utf-8-sig", errors="replace") as text:
            yield text


def games_from(path):
    with open_pgn(path) as src:
        while (game := chess.pgn.read_game(src)) is not None:
            yield game


def standard(game):
    return (game.headers.get("Variant", "Standard").lower() in ("standard", "chess")
            and game.board() == chess.Board() and not game.errors)


class Graph:
    def __init__(self):
        self.positions = {}
        self.edges = {}
        self.curated = set()
        self.games = 0
        self.skipped = 0
        self.lines = 0

    def position(self, board):
        key = position_key(board)
        self.positions.setdefault(key, [0, 0, 0, 0, ""])
        return key

    def edge(self, key, move, board):
        uci, san = move.uci(), board.san(move)
        board.push(move)
        target = self.position(board)
        # target, SAN, games, W, D, B, lines, gambit votes, quality (None: no curated line)
        return self.edges.setdefault((key, uci), [target, san, 0, 0, 0, 0, 0, [0]*4, None])

    def add_game(self, game, plies, min_rating=0):
        result = {"1-0": 1, "1/2-1/2": 2, "0-1": 3}.get(game.headers.get("Result"))
        try:
            eligible = min(int(game.headers.get("WhiteElo", 0)),
                           int(game.headers.get("BlackElo", 0))) >= min_rating
        except ValueError:
            eligible = False
        if not result or not standard(game) or not eligible:
            self.skipped += 1
            return
        moves = list(game.mainline_moves())[:plies]
        if not moves:
            self.skipped += 1
            return
        board = game.board()
        seen_positions, seen_edges = set(), set()
        key = self.position(board)
        for move in moves:
            if key not in seen_positions:
                self.positions[key][0] += 1
                self.positions[key][result] += 1
                seen_positions.add(key)
            edge_key = (key, move.uci())
            edge = self.edge(key, move, board)
            if edge_key not in seen_edges:
                edge[2] += 1
                edge[2 + result] += 1
                seen_edges.add(edge_key)
            key = edge[0]
        if key not in seen_positions:
            self.positions[key][0] += 1
            self.positions[key][result] += 1
        self.games += 1

    def add_line(self, game):
        if not standard(game):
            raise ValueError("Invalid curated opening: " + str(game.headers))
        board = game.board()
        key = self.position(board)
        kind = LINE_TYPES[game.headers.get("LineType", "normal")]
        quality = QUALITIES[game.headers.get("Quality", "unrated")]
        for move in game.mainline_moves():
            self.curated.add(key)
            edge = self.edge(key, move, board)
            edge[6] += 1
            edge[7][kind] += 1
            if edge[8] is None or QUALITY_PREFERENCE[quality] > QUALITY_PREFERENCE[edge[8]]:
                edge[8] = quality
            key = edge[0]
        self.curated.add(key)
        name = game.headers.get("Opening", "")
        variation = game.headers.get("Variation", "")
        if variation:
            name += ": " + variation
        eco = game.headers.get("ECO", "")
        self.positions[key][4] = (eco + ": " if eco else "") + name
        self.lines += 1

    def write(self, path, metadata, max_positions):
        # Keep ALL curated positions, plus a bounded number of popular observed
        # positions. Walks start at the root; no severed paths from a popularity cut.
        root = position_key(chess.Board())
        keep = {root} | self.curated
        ranked = sorted(self.positions, key=lambda k: (-self.positions[k][0], k))
        keep.update(k for k in ranked[:max_positions] if self.positions[k][0])
        # Preserve an observed route to each selected node (BFS parent chain).
        adjacency = {}
        for (key, _), edge in self.edges.items():
            adjacency.setdefault(key, []).append(edge[0])
        parents, queue = {root: None}, [root]
        for key in queue:
            for target in adjacency.get(key, []):
                if target not in parents:
                    parents[target] = key
                    queue.append(target)
        for key in list(keep):
            parent = parents.get(key)
            while parent is not None and parent not in keep:
                keep.add(parent)
                parent = parents[parent]
        ids = {key: i + 1 for i, key in enumerate(sorted(keep))}
        temporary = path.with_suffix(path.suffix + ".tmp")
        temporary.unlink(missing_ok=True)
        path.parent.mkdir(parents=True, exist_ok=True)
        try:
            with sqlite3.connect(temporary) as db:
                db.executescript(SCHEMA)
                assert db.execute("PRAGMA application_id").fetchone()[0] == APPLICATION_ID
                for key in sorted(keep):
                    games, white, draws, black, opening = self.positions[key]
                    db.execute("INSERT INTO positions VALUES (?,?,?,?,?,?,?)",
                               (ids[key], key, opening, games, white, draws, black))
                for (key, uci), edge in sorted(self.edges.items()):
                    target, san, games, white, draws, black, lines, votes, quality = edge
                    if key not in keep or target not in keep:
                        continue
                    # Use the same majority rule as the existing internal book.
                    kind = max(range(1, 4), key=lambda k: votes[k])
                    if sum(votes[1:]) <= votes[0]:
                        kind = 0
                    db.execute("INSERT INTO moves VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                               (ids[key], uci, san, ids[target], games, white, draws,
                                black, lines, kind, quality or 0))
                metadata.update(schema=SCHEMA_VERSION, games=self.games, skipped=self.skipped,
                                curated_lines=self.lines, positions=len(ids),
                                moves=db.execute("SELECT COUNT(*) FROM moves").fetchone()[0])
                for key, value in sorted(metadata.items()):
                    db.execute("INSERT INTO metadata VALUES (?,?)", (key, str(value)))
                db.commit()
                assert db.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
                assert not db.execute("PRAGMA foreign_key_check").fetchall()
                db.execute("VACUUM")
            temporary.replace(path)
        finally:
            temporary.unlink(missing_ok=True)
        return metadata


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pgn", type=Path, nargs="+")
    parser.add_argument("--curated", type=Path, default=Path("book-library/enhanced-eco.pgn"))
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--plies", type=int, default=40)
    parser.add_argument("--max-positions", type=int, default=5000)
    parser.add_argument("--min-rating", type=int, default=2000)
    parser.add_argument("--source", required=True)
    parser.add_argument("--source-url", required=True)
    parser.add_argument("--license", required=True)
    args = parser.parse_args()
    if not 1 <= args.plies <= 200 or args.max_positions < 1:
        parser.error("plies must be 1..200 and max-positions positive")
    graph = Graph()
    inputs = []
    for path in args.pgn:
        inputs.append({"file": path.name, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()})
        for game in games_from(path):
            graph.add_game(game, args.plies, args.min_rating)
    for game in games_from(args.curated):
        graph.add_line(game)
    if not graph.games:
        parser.error("No eligible completed games")
    meta = graph.write(args.output, {
        "source": args.source, "source_url": args.source_url, "license": args.license,
        "plies": args.plies, "min_rating": args.min_rating,
        "inputs": json.dumps(inputs, sort_keys=True),
        "curated_sha256": hashlib.sha256(args.curated.read_bytes()).hexdigest(),
        "counting": "Each PGN game once per position and directed move; mainlines only",
    }, args.max_positions)
    manifest = dict(meta, sha256=hashlib.sha256(args.output.read_bytes()).hexdigest(),
                    bytes=args.output.stat().st_size)
    args.output.with_suffix(".json").write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n")
    print(json.dumps(manifest, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
