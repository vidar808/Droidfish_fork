"""Actual engine acceptance, not mock-UCI protocol validation."""
import asyncio
import ssl

import pytest

from qa.remote.stack import Stack, until

chess = pytest.importorskip("chess", reason="python-chess is required for independent move legality")


@pytest.fixture
async def stack(tmp_path):
    try:
        s = Stack(tmp_path)
    except FileNotFoundError as e:
        pytest.skip(str(e))
    try:
        await s.start()
        yield s
    finally:
        await s.close()


def legal(history, move):
    board = chess.Board()
    for played in history.split():
        board.push_uci(played)
    assert chess.Move.from_uci(move) in board.legal_moves


@pytest.mark.parametrize("route", ["tcp", "tls", "relay-tls"])
async def test_real_engine_search_on_each_route(stack, route):
    c = await stack.connect(tls=route == "tls", relay=route == "relay-tls")
    assert any(line.startswith("id name Stockfish") for line in c.lines)
    history = "e2e4 e7e5 g1f3"
    legal(history, await c.move(history))
    if route != "tcp":
        assert c.writer.get_extra_info("ssl_object") is not None


async def test_wrong_token_does_not_start_engine(stack):
    c = await stack.connect(tls=True, token="deliberately-invalid-qa-token")
    assert c.lines[-1] == "AUTH_FAIL"
    assert not stack.pids


async def test_untrusted_certificate_is_rejected(stack):
    with pytest.raises(ssl.SSLCertVerificationError):
        await asyncio.open_connection("127.0.0.1", stack.tls_port,
                                     ssl=ssl.create_default_context())
    assert not stack.pids


async def test_concurrent_clients_keep_independent_positions(stack):
    a, b = await asyncio.gather(stack.connect(tls=True), stack.connect(tls=True))
    assert len(stack.pids) == 2
    histories = ["e2e4 e7e5", "d2d4 d7d5 c2c4"]
    moves = await asyncio.gather(a.move(histories[0]), b.move(histories[1]))
    for history, move in zip(histories, moves):
        legal(history, move)


async def test_global_limit_refuses_fifth_held_client(stack):
    clients = [await stack.connect(tls=True) for _ in range(4)]
    assert len(stack.pids) == 4
    fifth = await stack.connect(tls=True, authenticate=False)
    await fifth.send("AUTH " + stack.token)
    assert await fifth.line() == "AUTH_OK"
    await fifth.send("ENGINE_LIST")
    await fifth.expect("ENGINES_END")
    await fifth.send("SELECT_ENGINE Stockfish")
    try:
        await fifth.expect("uciok")
    except (EOFError, ConnectionError):
        pass
    else:
        pytest.fail("fifth held client was admitted")
    assert len(stack.pids) == 4


async def test_warm_reattach_discards_previous_search(stack):
    first = await stack.connect(tls=True)
    await first.send("position startpos moves e2e4")
    await first.send("go infinite")
    await first.expect("info depth ")
    original = set(stack.pids)
    await first.close()
    await until(lambda: stack.server.active_engine_clients == 0)
    second = await stack.connect(tls=True)
    history = "d2d4 d7d5 c2c4"
    legal(history, await second.move(history))
    assert stack.pids == original, "warm session was replaced instead of reused"


async def test_shutdown_reaps_real_engine_after_client_eof(stack):
    c = await stack.connect(tls=True)
    legal("", await c.move())
    await c.close()
    await until(lambda: stack.server.active_engine_clients == 0)
    assert stack.server.session_manager._sessions
    await stack.server.session_manager.shutdown_all()
    await until(lambda: not stack.server.session_manager._sessions)


def test_invalid_existing_tls_files_fail_closed(tmp_path):
    # A separate synchronous test imports the real module without starting a stack.
    from qa.remote.stack import load_module, ROOT
    module = load_module(ROOT / "chess-uci-server/chess.py")
    cert = tmp_path / "invalid.pem"
    cert.write_text("not a certificate")
    with pytest.raises(Exception) as exc:
        module.create_ssl_context(dict(enable_tls=True, tls_cert_path=str(cert),
                                       tls_key_path=str(cert)))
    assert "TLS" in str(exc.value) or "certificate" in str(exc.value).lower()
