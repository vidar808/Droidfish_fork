import io
from pathlib import Path
import sqlite3
import tempfile
import unittest
import chess
import chess.pgn
from build_local_explorer import Graph, position_key


def game(moves, result="1-0"):
    return chess.pgn.read_game(io.StringIO('[Result "' + result + '"]\n\n' + moves + ' ' + result))


class LocalExplorerTest(unittest.TestCase):
    def test_transpositions_keep_move_results_separate(self):
        graph = Graph()
        graph.add_game(game("1. Nf3 Nf6 2. Nc3 Nc6"), 40)
        graph.add_game(game("1. Nc3 Nc6 2. Nf3 Nf6", "0-1"), 40)
        board = chess.Board()
        for san in ["Nf3", "Nf6", "Nc3", "Nc6"]:
            board.push_san(san)
        key = position_key(board)
        self.assertEqual(graph.positions[key][:4], [2, 1, 0, 1])
        incoming = [edge for edge in graph.edges.values() if edge[0] == key]
        self.assertEqual(sorted(edge[2:6] for edge in incoming), [[1, 0, 0, 1], [1, 1, 0, 0]])

    def test_repetitions_count_a_game_once_per_position_and_move(self):
        graph = Graph()
        graph.add_game(game("1. Nf3 Nf6 2. Ng1 Ng8 3. Nf3 Nf6 4. Ng1 Ng8", "1/2-1/2"), 40)
        root = position_key(chess.Board())
        self.assertEqual(graph.positions[root][:4], [1, 0, 1, 0])
        self.assertEqual(graph.edges[(root, "g1f3")][2:6], [1, 0, 1, 0])

    def test_curated_lines_survive_popularity_cut_without_invented_games(self):
        graph = Graph()
        graph.add_game(game("1. d4 d5 2. c4 e6"), 40)
        curated = game("1. e4 e5 2. f4", "*")
        curated.headers.update(ECO="C30", Opening="King's Gambit", LineType="gambit-white", Quality="mainline")
        graph.add_line(curated)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "book.db"
            graph.write(path, {}, 1)
            with sqlite3.connect(path) as db:
                row = db.execute("SELECT m.games,m.white,m.draws,m.black,m.line_count,m.line_type "
                                 "FROM moves m WHERE m.uci='f2f4'").fetchone()
                self.assertEqual(row, (0, 0, 0, 0, 1, 1))
                self.assertFalse(db.execute("PRAGMA foreign_key_check").fetchall())
                self.assertEqual(db.execute("SELECT opening FROM positions WHERE opening!=''").fetchone()[0],
                                 "C30: King's Gambit")

    def test_dubious_line_does_not_taint_shared_moves(self):
        graph = Graph()
        sound = game("1. e4 e5 2. Nf3 Nc6 3. Bb5", "*")
        sound.headers["Quality"] = "mainline"
        joke = game("1. e4 f6 2. d4 Kf7", "*")
        joke.headers["Quality"] = "dubious"
        unrated = game("1. e4 f6 2. Nf3", "*")
        graph.add_line(sound)
        graph.add_line(joke)
        graph.add_line(unrated)
        board = chess.Board()
        root = position_key(board)
        self.assertEqual(graph.edges[(root, "e2e4")][8], 1)        # mainline wins over dubious
        board.push_san("e4")
        self.assertEqual(graph.edges[(position_key(board), "f7f6")][8], 0)  # unrated beats dubious
        board.push_san("f6")
        self.assertEqual(graph.edges[(position_key(board), "d2d4")][8], 3)  # only the dubious line
        graph.add_game(game("1. d4 d5"), 40)
        self.assertIsNone(graph.edges[(root, "d2d4")][8])           # games alone: no curated tag

    def test_unfinished_and_variant_games_do_not_become_statistics(self):
        graph = Graph()
        graph.add_game(game("1. e4 e5", "*"), 40)
        variant = game("1. e4 e5")
        variant.headers["Variant"] = "Chess960"
        graph.add_game(variant, 40)
        self.assertEqual(graph.games, 0)
        self.assertEqual(graph.skipped, 2)

    def test_pinned_en_passant_is_not_a_different_position(self):
        board = chess.Board("4k3/8/8/r4pPK/8/8/8/8 w - f6 0 1")
        self.assertTrue(position_key(board).endswith(" - -"))
        board.ep_square = None
        self.assertTrue(position_key(board).endswith(" - -"))


if __name__ == "__main__":
    unittest.main()
