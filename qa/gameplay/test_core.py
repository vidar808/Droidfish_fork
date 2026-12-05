"""Fast actual-source chess checks that need no emulator or native engine."""
from pathlib import Path
import re
import shutil
import subprocess

import pytest

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "droidfish/DroidFishApp/src/main/java"
PKG = JAVA / "org/petero/droidfish/gamelogic"
CLASSES = ["MoveGen", "Position", "TextIO", "Move", "Piece", "UndoInfo",
           "ChessParseError", "TimeControl", "TimeControlData"]
START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"


@pytest.fixture(scope="module")
def probe(tmp_path_factory):
    if not shutil.which("javac") or not shutil.which("java"):
        pytest.skip("JDK java and javac required")
    temp = tmp_path_factory.mktemp("java-core")
    names = sorted(set(re.findall(r"R\.string\.(\w+)", (PKG / "TextIO.java").read_text())))
    (temp / "R.java").write_text("package org.petero.droidfish; public class R {public static class string {" +
        "".join(f"public static final int {name}={i};" for i, name in enumerate(names)) + "}}")
    (temp / "Pair.java").write_text("package android.util; public class Pair<F,S> {"
        "public final F first; public final S second; public Pair(F f,S s){first=f;second=s;}}")
    cmd = ["javac", "-J-Xmx192m", "-J-XX:ActiveProcessorCount=1", "-d", str(temp),
           str(temp / "R.java"), str(temp / "Pair.java"), str(Path(__file__).with_name("CoreProbe.java"))]
    subprocess.run(cmd + [str(PKG / (name + ".java")) for name in CLASSES],
                   check=True, capture_output=True, text=True, timeout=30)

    def run(*args):
        p = subprocess.run(["java", "-Xmx192m", "-XX:ActiveProcessorCount=1", "-cp", str(temp),
                            "org.petero.droidfish.gamelogic.CoreProbe", *map(str, args)],
                           check=True, capture_output=True, text=True, timeout=10)
        return p.stdout.strip().splitlines()
    return run


@pytest.mark.parametrize("fen,depth,nodes", [
    (START, 4, 197281),
    ("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 3, 97862),
    ("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 3, 2812),
])
def test_standard_perft_and_make_unmake(probe, fen, depth, nodes):
    assert probe("perft", fen, depth) == [str(nodes)]


@pytest.mark.parametrize("fen,moves", [
    ("4k3/P7/8/8/8/8/8/4K3 w - - 0 1", {"a7a8q", "a7a8r", "a7a8b", "a7a8n"}),
    ("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", {"e5d6"}),
    ("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", {"e1g1", "e1c1"}),
])
def test_special_legal_moves(probe, fen, moves):
    assert moves <= set(probe("moves", fen))


@pytest.mark.parametrize("fen,check", [
    ("7k/6Q1/6K1/8/8/8/8/8 b - - 0 1", "true"),
    ("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1", "false"),
])
def test_mate_and_stalemate_have_no_moves(probe, fen, check):
    assert probe("moves", fen) == ["check=" + check]


@pytest.mark.parametrize("period,increment,remaining", [(0, 0, 10000), (0, 10000, 20000), (60, 0, 310000)])
def test_sudden_death_increment_and_explicit_period(probe, period, increment, remaining):
    assert probe("clock", period, increment) == [str(remaining)]
