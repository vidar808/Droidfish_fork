"""Check the actual bundled build input, not an unrelated research corpus."""
from pathlib import Path
import re

import pytest

chess = pytest.importorskip("chess", reason="python-chess required to independently validate SAN")
SOURCE = Path(__file__).resolve().parents[2] / "droidfish/buildSrc/src/main/java/chess/eco.pgn"


def entries():
    headers = {}
    for number, line in enumerate(SOURCE.read_text().splitlines(), 1):
        line = line.strip()
        if not line:
            continue
        tag = re.fullmatch(r'\[(\w+) "(.*)"\]', line)
        if tag:
            headers[tag[1]] = tag[2]
        elif not line.startswith("["):
            yield number, headers, line
            headers = {}


def test_bundled_opening_lines_are_legal_and_unique():
    seen = set()
    count = 0
    for number, headers, text in entries():
        board = chess.Board()
        for token in text.split():
            if token in ("*", "1-0", "0-1", "1/2-1/2") or re.fullmatch(r"\d+\.+", token):
                continue
            board.push_san(token.rstrip("?!"))
        key = tuple(move.uci() for move in board.move_stack)
        assert key, f"empty move line at {number}"
        assert key not in seen, f"duplicate move line at {number}"
        seen.add(key)
        count += 1
    assert count >= 500, "bundled corpus unexpectedly empty/small"


def test_opening_metadata_matches_reader_contract():
    for number, headers, _ in entries():
        assert re.fullmatch(r"[A-E]\d\d", headers.get("ECO", "")), f"ECO at {number}"
        assert headers.get("LineType", "normal") in {"normal", "gambit-white", "gambit-black", "gambit-mutual"}
        assert headers.get("Quality", "sideline") in {"unrated", "mainline", "sideline", "dubious"}
