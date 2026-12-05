#!/usr/bin/env python3
"""Engine-vs-engine matches for strength calibration.

Each pairing plays opening pairs (both colours from the same position) drawn
from the app's bundled opening book, so results reflect the engines and not the
openings. Reports W/D/L for the first engine, the Elo difference with a 95%
confidence interval, and writes every game to a PGN file.

  python3 research/strength/match.py --engines research/strength/engines.json \\
      --pair "rodent@1600" "stockfish@1600" --games 60 --tc 10+0.1 --concurrency 8

An engine spec is NAME@ELO (UCI_LimitStrength + UCI_Elo), NAME@skill=N (Patricia
Skill_Level), or NAME (full strength). NAME refers to engines.json, whose
entries give the binary, fixed UCI options and optional environment variables
("@repo/..." values are paths in this repository).
"""
import argparse
import concurrent.futures as cf
import json
import math
from pathlib import Path
import os
import random
import sqlite3
import sys
import time

import chess
import chess.engine
import chess.pgn

HERE = Path(__file__).resolve().parent
BOOK = HERE.parents[1] / "droidfish/DroidFishApp/src/main/assets/opening-explorer.db"


def opening_positions(count, plies, seed):
    """Distinct positions reached by popular book moves (at least 20 games each)."""
    db = sqlite3.connect(BOOK)
    rng = random.Random(seed)
    found, attempts = {}, 0
    while len(found) < count and attempts < count * 50:
        attempts += 1
        board = chess.Board()
        moves = []
        for _ in range(plies):
            key = " ".join(board.fen().split()[:4])   # en passant only when legal, as the book
            rows = db.execute("SELECT m.uci, m.games FROM moves m JOIN positions p ON p.id = m.position_id "
                              "WHERE p.fen = ? AND m.games >= 20", (key,)).fetchall()
            if not rows:
                break
            total = sum(g for _, g in rows)
            pick = rng.uniform(0, total)
            for uci, games in rows:
                pick -= games
                if pick <= 0:
                    break
            move = chess.Move.from_uci(uci)
            if move not in board.legal_moves:
                break
            board.push(move)
            moves.append(uci)
        if len(moves) == plies:
            found.setdefault(board.fen(), moves)
    return list(found.values())


def parse_spec(spec, engines):
    name, _, setting = spec.partition("@")
    if name not in engines:
        sys.exit(f"unknown engine {name}; known: {', '.join(engines)}")
    base = engines[name]
    options = dict(base.get("options", {}))
    if setting.startswith("skill="):
        options["Skill_Level"] = int(setting[6:])
    elif setting:
        options["UCI_LimitStrength"] = True
        options["UCI_Elo"] = int(setting)
    elif "UCI_LimitStrength" in base.get("uci_options", []):
        options["UCI_LimitStrength"] = False
    path = base["path"]
    if not Path(path).is_absolute():
        path = str((HERE / path).resolve())
    env = {k: resolve(v) for k, v in base.get("env", {}).items()}
    return dict(label=spec, path=path, options=options, env=env)


def resolve(value):
    if isinstance(value, str) and value.startswith("@repo/"):
        return str(HERE.parents[1] / value[6:])
    return value


def play_game(white, black, opening, limit, index):
    board = chess.Board()
    for uci in opening:
        board.push_uci(uci)
    engines = {}
    try:
        for color, spec in ((chess.WHITE, white), (chess.BLACK, black)):
            env = dict(os.environ, **spec["env"]) if spec.get("env") else None
            e = chess.engine.SimpleEngine.popen_uci(spec["path"], timeout=30, env=env)
            e.configure({k: resolve(v) for k, v in spec["options"].items()
                         if k in e.options and not e.options[k].is_managed()})
            engines[color] = e
        clocks = {chess.WHITE: limit["base"], chess.BLACK: limit["base"]}
        result, reason = None, ""
        while not board.is_game_over(claim_draw=True):
            mover = board.turn
            lim = chess.engine.Limit(white_clock=clocks[chess.WHITE], black_clock=clocks[chess.BLACK],
                                     white_inc=limit["inc"], black_inc=limit["inc"])
            start = time.monotonic()
            played = engines[mover].play(board, lim)
            clocks[mover] -= time.monotonic() - start
            if clocks[mover] < 0:
                result, reason = ("0-1" if mover == chess.WHITE else "1-0"), "time forfeit"
                break
            clocks[mover] += limit["inc"]
            if played.move is None:
                result, reason = ("0-1" if mover == chess.WHITE else "1-0"), "no move"
                break
            board.push(played.move)
            if board.fullmove_number > 300:
                result, reason = "1/2-1/2", "move limit"
                break
        if result is None:
            result = board.result(claim_draw=True)
            outcome = board.outcome(claim_draw=True)
            reason = outcome.termination.name.lower() if outcome else ""
    finally:
        for e in engines.values():
            try:
                e.quit()
            except Exception:
                pass
    game = chess.pgn.Game.from_board(board)
    game.headers.update(Event="DroidFish strength calibration", Round=str(index), White=white["label"],
                        Black=black["label"], Result=result, Termination=reason,
                        TimeControl=f"{limit['base']:g}+{limit['inc']:g}")
    return index, result, str(game)


def elo(wins, draws, losses):
    """Elo difference for the first engine with a 95% interval (trinomial normal approximation)."""
    n = wins + draws + losses
    if n == 0:
        return 0.0, 0.0, 0.0
    score = (wins + 0.5 * draws) / n
    var = (wins * (1 - score) ** 2 + draws * (0.5 - score) ** 2 + losses * score ** 2) / n
    margin = 1.96 * math.sqrt(var / n)
    to_elo = lambda s: -400 * math.log10(1 / min(max(s, 1e-6), 1 - 1e-6) - 1)
    return to_elo(score), to_elo(score - margin), to_elo(score + margin)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--engines", default=str(HERE / "engines.json"))
    parser.add_argument("--pair", nargs=2, required=True, metavar=("A", "B"))
    parser.add_argument("--games", type=int, default=40, help="total games (rounded up to even)")
    parser.add_argument("--tc", default="10+0.1", help="seconds+increment per side")
    parser.add_argument("--plies", type=int, default=8, help="book plies before the engines play")
    parser.add_argument("--concurrency", type=int, default=4)
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--pgn", type=Path)
    parser.add_argument("--json", type=Path, help="append a result record (JSON lines)")
    args = parser.parse_args()
    engines = json.loads(Path(args.engines).read_text())
    a, b = (parse_spec(s, engines) for s in args.pair)
    base, _, inc = args.tc.partition("+")
    limit = dict(base=float(base), inc=float(inc or 0))
    openings = opening_positions((args.games + 1) // 2, args.plies, args.seed)
    if not openings:
        sys.exit("no opening positions found in the bundled book")
    jobs = []
    for i, opening in enumerate(openings):
        jobs.append((a, b, opening, limit, 2 * i + 1))
        jobs.append((b, a, opening, limit, 2 * i + 2))
    wins = draws = losses = 0
    games = []
    with cf.ProcessPoolExecutor(args.concurrency) as pool:
        for index, result, pgn in pool.map(play_game, *zip(*jobs)):
            a_white = index % 2 == 1
            if result == "1/2-1/2":
                draws += 1
            elif (result == "1-0") == a_white:
                wins += 1
            else:
                losses += 1
            games.append((index, pgn))
    diff, low, high = elo(wins, draws, losses)
    n = wins + draws + losses
    print(f"{a['label']} vs {b['label']}: +{wins} ={draws} -{losses} ({n} games, {args.tc}) "
          f"score {(wins + draws / 2) / n:.3f}  Elo {diff:+.0f} [{low:+.0f}, {high:+.0f}]")
    if args.pgn:
        args.pgn.write_text("\n\n".join(p for _, p in sorted(games)) + "\n")
    if args.json:
        with args.json.open("a") as out:
            out.write(json.dumps(dict(a=a["label"], b=b["label"], tc=args.tc, wins=wins, draws=draws,
                                      losses=losses, elo=round(diff, 1), low=round(low, 1),
                                      high=round(high, 1), openings_seed=args.seed)) + "\n")


if __name__ == "__main__":
    main()
