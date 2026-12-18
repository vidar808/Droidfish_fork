"""What a client may make the server and its engines do: limits on engine
resources, go commands that mean what they say, a time limit for searches,
notices about commands that were dropped or changed, PING, and the ports and
port mappings the server cleans up after itself."""
import asyncio
import os
import sys
import time
from unittest.mock import AsyncMock, MagicMock, patch

import pytest

import chess
from test_chess import (ANNOUNCEMENT, _Client, _integration_config, _minimal_config,
                        _start_test_server, server_env)  # noqa: F401 (fixture)

# A UCI engine that declares Threads, Hash and text options, and writes every
# line it receives to the file named by $FAKE_ENGINE_LOG.
LOGGING_ENGINE = '''
import os, sys, threading
log = open(os.environ["FAKE_ENGINE_LOG"], "a", buffering=1)
def late_bestmove():
    print("bestmove e2e4", flush=True)
for line in sys.stdin:
    c = line.strip()
    log.write(c + "\\n")
    if c == "uci":
        print("id name Logger")
        print("option name Threads type spin default 1 min 1 max 1024")
        print("option name Hash type spin default 16 min 1 max 33554432")
        print("option name SyzygyPath type string default <empty>")
        print("option name UCI_Opponent type string default")
        print("option name Skill Level type spin default 20 min 0 max 20")
        print("uciok", flush=True)
    elif c == "isready":
        print("readyok", flush=True)
    elif c.startswith("go"):
        print("info depth 1 score cp 20 pv e2e4", flush=True)
        if "infinite" not in c:
            print("bestmove e2e4", flush=True)
    elif c == "stop":
        threading.Timer(0.1, late_bestmove).start()
    elif c == "quit":
        break
'''

OPTIONS = {o.name.casefold(): o for o in (
    chess.EngineOption("Threads", "spin", (), 1, 1024),
    chess.EngineOption("Hash", "spin", (), 1, 33554432),
    chess.EngineOption("Skill Level", "spin", (), 0, 20),
    chess.EngineOption("Contempt", "spin", (), -100, 100),
    chess.EngineOption("Loose", "spin", ()),
    chess.EngineOption("SyzygyPath", "string", ()),
    chess.EngineOption("UCI_Opponent", "string", ()))}


@pytest.fixture
def logging_engine(tmp_path, monkeypatch):
    path = tmp_path / "logging_engine"
    path.write_text(f"#!{sys.executable}\n" + LOGGING_ENGINE)
    path.chmod(0o755)
    log = tmp_path / "engine.log"
    log.write_text("")
    monkeypatch.setenv("FAKE_ENGINE_LOG", str(log))
    return str(path), log


async def _engine_received(log, predicate, timeout=5.0):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if any(predicate(line) for line in log.read_text().splitlines()):
            return True
        await asyncio.sleep(0.05)
    return False


def _limited_config(**overrides):
    cfg = _integration_config(max_threads=4, max_hash_mb=256)
    cfg.update(overrides)
    return cfg


def _check(command, cfg=None, engine_customs=None, global_customs=None):
    cfg = cfg if cfg is not None else _limited_config()
    return chess.check_client_command(command, OPTIONS, engine_customs or {},
                                      global_customs or {}, cfg)


# --- defaults ---------------------------------------------------------------------

def test_missing_keys_get_the_values_setup_writes(tmp_path):
    """A hand-written config without these keys must not open the router or
    look up and hand out the public address."""
    defaults = chess.OPTIONAL_CONFIG_DEFAULTS
    assert defaults["enable_upnp"] is False and defaults["advertise_wan_ip"] is False
    assert defaults["max_threads"] == 0 and defaults["max_hash_mb"] == 1024
    assert defaults["max_search_seconds"] == 0


@pytest.mark.parametrize("key, value", [
    ("max_threads", -1), ("max_hash_mb", "big"), ("max_search_seconds", True),
    ("max_search_seconds", float("inf")),
])
def test_bad_limit_values_are_config_errors(key, value):
    cfg = dict(chess.OPTIONAL_CONFIG_DEFAULTS, **_minimal_config())
    assert not [e for e in chess.validate_config(dict(cfg)) if key in e]
    cfg[key] = value
    assert [e for e in chess.validate_config(cfg) if key in e]


# --- ports the server names to the firewall ----------------------------------------

def test_listening_ports_with_one_port_for_all(monkeypatch):
    monkeypatch.setattr(chess, "ALL_ENGINES", {"A": {"path": "x", "port": 9000}})
    cfg = dict(_minimal_config(), enable_single_port=True, base_port=9998, engines={})
    assert chess.listening_ports(cfg) == [9998]


def test_listening_ports_include_engines_found_in_the_folder(monkeypatch):
    monkeypatch.setattr(chess, "ALL_ENGINES", {"A": {"path": "x", "port": 9001},
                                               "Found": {"path": "y", "port": 9002}})
    cfg = dict(_minimal_config(), enable_single_port=False)
    assert chess.listening_ports(cfg) == [9001, 9002]


@pytest.mark.asyncio
async def test_address_is_blocked_on_the_port_in_use(monkeypatch):
    """The rule named the ports of config["engines"], which is empty when the
    engines come from engine_directory: the block then covered no port."""
    monkeypatch.setattr(chess, "ALL_ENGINES", {})
    monkeypatch.setattr(chess, "connection_attempts", {})
    monkeypatch.setattr(chess, "subnet_connection_attempts", {})
    cfg = dict(chess.OPTIONAL_CONFIG_DEFAULTS, **_minimal_config())
    cfg.update(engines={}, enable_single_port=True, base_port=9998,
               max_connection_attempts=0, enable_firewall_ip_blocking=True,
               Log_untrusted_connection_attempts=False)
    firewall = MagicMock()
    firewall.block_ip = AsyncMock()
    firewall.block_subnet = AsyncMock()
    await chess.check_connection_attempts("203.0.113.5", cfg, firewall)
    firewall.block_ip.assert_awaited_once_with("203.0.113.5", "9998")


@pytest.mark.asyncio
async def test_upnp_mappings_are_removed():
    upnp = MagicMock()
    upnp.discover.return_value = 1
    module = MagicMock()
    module.UPnP.return_value = upnp
    with patch.dict("sys.modules", {"miniupnpc": module}):
        await chess.remove_upnp_mappings({"_server": ("198.51.100.7", 19998),
                                          "none": (None, None)})
    upnp.deleteportmapping.assert_called_once_with(19998, "TCP")


@pytest.mark.asyncio
async def test_no_mapping_means_no_search_for_a_router():
    module = MagicMock()
    with patch.dict("sys.modules", {"miniupnpc": module}):
        await chess.remove_upnp_mappings({"none": (None, None)})
        await chess.remove_upnp_mappings({})
    module.UPnP.assert_not_called()


# --- engine resources ----------------------------------------------------------------

def test_threads_and_hash_are_limited():
    line, reason = _check("setoption name Threads value 512")
    assert line == "setoption name Threads value 4"
    assert reason == "Threads is limited to 4 on this server"
    line, reason = _check("setoption name hash value 65536")
    assert line == "setoption name Hash value 256" and "limited to 256" in reason
    assert _check("setoption name Hash value 128") == ("setoption name Hash value 128", None)
    assert _check("setoption name Threads value 4") == ("setoption name Threads value 4", None)
    line, reason = _check("setoption name Threads value lots")
    assert line is None and reason == "Threads needs a whole number"


def test_threads_are_limited_to_the_cpus_by_default(monkeypatch):
    monkeypatch.setattr(os, "cpu_count", lambda: 6)
    cfg = _limited_config(max_threads=0)
    assert _check("setoption name Threads value 64", cfg)[0] == "setoption name Threads value 6"
    monkeypatch.setattr(os, "cpu_count", lambda: None)
    assert _check("setoption name Threads value 64", cfg)[0] == "setoption name Threads value 1"


def test_hash_limit_can_be_switched_off():
    cfg = _limited_config(max_hash_mb=0)
    assert _check("setoption name Hash value 65536", cfg) == \
        ("setoption name Hash value 65536", None)
    # The engine's own range still applies
    assert _check("setoption name Hash value 99999999", cfg)[0] is None


def test_without_a_config_nothing_is_limited():
    assert chess.filter_client_command("setoption name Threads value 512", OPTIONS, {}, {}) == \
        "setoption name Threads value 512"


def test_owner_value_is_not_limited_but_a_released_option_is():
    assert _check("setoption name Hash value 1", engine_customs={"Hash": 4096}) == \
        ("setoption name Hash value 4096", "Hash is set by the owner of this server")
    assert _check("setoption name Hash value 4096", global_customs={"Hash": "4096"}) == \
        ("setoption name Hash value 4096", None)
    line, reason = _check("setoption name Hash value 4096", engine_customs={"Hash": "override"})
    assert line == "setoption name Hash value 256" and reason


@pytest.mark.parametrize("command, reason", [
    ("setoption name Skill Level value 21", "Skill Level must be from 0 to 20"),
    ("setoption name Skill Level value -1", "Skill Level must be from 0 to 20"),
    ("setoption name Contempt value -101", "Contempt must be from -100 to 100"),
    ("setoption name Hash value 0", "Hash must be from 1 to 33554432"),
    ("setoption name Threads value 0", "Threads must be from 1 to 1024"),
])
def test_value_outside_the_engines_range_is_not_sent(command, reason):
    assert _check(command) == (None, reason)


@pytest.mark.parametrize("command", [
    "setoption name Skill Level value 0", "setoption name Skill Level value 20",
    "setoption name Contempt value -100", "setoption name Loose value 123456789",
])
def test_value_inside_the_range_passes(command):
    assert _check(command) == (command, None)


def test_text_options_are_for_the_owner():
    line, reason = _check("setoption name SyzygyPath value /data/tb")
    assert line is None and "text option" in reason and "/data/tb" not in reason
    assert _check("setoption name UCI_Opponent value none 1500 human x")[1] is None
    assert _check("setoption name SyzygyPath value /data/tb",
                  engine_customs={"SyzygyPath": "override"}) == \
        ("setoption name SyzygyPath value /data/tb", None)


@pytest.mark.parametrize("command", [
    "go", "go infinite", "go ponder wtime 1000 btime -5 winc 0 binc 0 movestogo 30",
    "go depth 20", "go nodes 1000000", "go mate 3", "go movetime 500",
    "go searchmoves e2e4 g8f6 e7e8q wtime 100",
])
def test_uci_go_is_forwarded(command):
    assert _check(command) == (command, None)


@pytest.mark.parametrize("command, reason", [
    ("go perft 6", "go has no argument 'perft'"),
    ("go depth", "go depth needs a whole number"),
    ("go depth deep", "go depth needs a whole number"),
    ("go movetime 2000ms", "go movetime needs a whole number"),
    ("go movetime 1e9", "go movetime needs a whole number"),
    ("go infinite bench", "go has no argument 'bench'"),
    ("go searchmoves", "go searchmoves needs moves"),
    ("go searchmoves depth 3", "go searchmoves needs moves"),
])
def test_go_that_would_become_another_search_is_refused(command, reason):
    """Master used to leave out what it could not read: "go movetime 2000ms"
    reached the engine as "go", a search without any limit."""
    assert _check(command) == (None, reason)


def test_refused_commands_have_a_reason_without_the_clients_values():
    for command in ("export_net /tmp/x.nnue", "position fen /tmp/x", "setoption name",
                    "setoption name Nope value /tmp/x", "go \u00e9"):
        line, reason = _check(command)
        assert line is None and reason and "/tmp/x" not in reason
    assert _check("export_net /tmp/x.nnue")[1] == \
        "'export_net' is not a command a client may send"


def test_offered_maximum_is_lowered():
    cfg = _limited_config()
    assert chess.limit_option_declaration(
        "option name Threads type spin default 1 min 1 max 1024", cfg) == \
        "option name Threads type spin default 1 min 1 max 4"
    assert chess.limit_option_declaration(
        "option name Hash type spin default 1024 min 1 max 33554432", cfg) == \
        "option name Hash type spin default 256 min 1 max 256"
    for line in ("option name Skill Level type spin default 20 min 0 max 20",
                 "option name Threads type string default 1024 max 1024",
                 "option name Hash type spin default 16 min 1 max 64",
                 "id name Hash max 4096", "uciok"):
        assert chess.limit_option_declaration(line, cfg) == line


# --- over real sockets ----------------------------------------------------------------

@pytest.mark.asyncio
async def test_engine_gets_limited_values_and_the_client_is_told(logging_engine, server_env):
    engine, log = logging_engine
    server, port = await _start_test_server(engine, _limited_config())
    try:
        c = await _Client.connect(port)
        lines = await c.handshake()
        assert "option name Threads type spin default 1 min 1 max 4" in lines
        assert "option name Hash type spin default 16 min 1 max 256" in lines
        # An app asks again when it starts the engine: the same limits
        await c.send("uci")
        again = await c.read_until(lambda l: l == "uciok")
        assert [l for l in again if l.startswith("option name")] == \
            [l for l in lines if l.startswith("option name")]
        await c.send("setoption name Threads value 999")
        notice = await c.read_until(lambda l: l.startswith("info string server:"))
        assert notice[-1] == "info string server: Threads is limited to 4 on this server"
        await c.send("setoption name SyzygyPath value /etc")
        notice = await c.read_until(lambda l: l.startswith("info string server:"))
        assert notice[-1].startswith("info string server: not forwarded: SyzygyPath is a text")
        await c.send("go perft 7")
        await c.read_until(lambda l: "not forwarded: go has no argument" in l)
        await c.send("isready")
        await c.read_until(lambda l: l == "readyok")
        received = log.read_text().splitlines()
        assert "setoption name Threads value 4" in received
        assert not [l for l in received if "SyzygyPath" in l or l.startswith("go")]
        await c.close()
    finally:
        server.close()
        await server_env.shutdown_all()


@pytest.mark.asyncio
async def test_notices_are_limited_per_connection(logging_engine, server_env):
    engine, log = logging_engine
    server, port = await _start_test_server(engine, _limited_config())
    try:
        c = await _Client.connect(port)
        await c.handshake()
        for _ in range(chess.MAX_NOTICES + 30):
            await c.send("bench")
        await c.send("isready")
        lines = await c.read_until(lambda l: l == "readyok")
        assert len([l for l in lines if l.startswith("info string server:")]) == chess.MAX_NOTICES
        await c.close()
    finally:
        server.close()
        await server_env.shutdown_all()


@pytest.mark.asyncio
async def test_ping_is_answered_by_the_server(logging_engine, server_env):
    engine, log = logging_engine
    server, port = await _start_test_server(engine, _limited_config())
    try:
        c = await _Client.connect(port)
        await c.handshake()
        await c.send("PING")
        await c.read_until(lambda l: l == "PONG")
        await c.send("isready")
        await c.read_until(lambda l: l == "readyok")
        assert "PING" not in log.read_text().splitlines()
        await c.close()
    finally:
        server.close()
        await server_env.shutdown_all()


def test_no_answer_is_queued_for_a_client_that_does_not_read():
    writer = MagicMock()
    writer.transport.get_write_buffer_size.return_value = chess.NOTICE_BUFFER_LIMIT + 1
    assert chess.send_to_client(writer, "PONG") is False
    assert chess.notify_client(writer, "text") is False
    writer.write.assert_not_called()
    writer.transport.get_write_buffer_size.return_value = 0
    assert chess.notify_client(writer, "text") is True
    writer.write.assert_called_once_with(b"info string server: text\n")


@pytest.mark.asyncio
async def test_search_is_stopped_when_the_client_leaves(logging_engine, server_env):
    """An engine kept for the next connection must not go on searching.
    (Without kept engines the engine is terminated.)"""
    engine, log = logging_engine
    cfg = _limited_config(session_keepalive_timeout=30)
    server, port = await _start_test_server(engine, cfg)
    try:
        c = await _Client.connect(port)
        await c.handshake()
        await c.send("go infinite")
        await c.read_until(lambda l: l.startswith("info depth"))
        await c.close()
        assert await _engine_received(log, lambda l: l == "stop")
        # The next client gets a clean engine, not the old best move
        c = await _Client.connect(port)
        await c.handshake()
        await c.send("isready")
        lines = await c.read_until(lambda l: l == "readyok")
        assert not [l for l in lines if l.startswith("bestmove")]
        await c.close()
    finally:
        server.close()
        await server_env.shutdown_all()


@pytest.mark.asyncio
async def test_max_search_seconds_stops_a_search(logging_engine, server_env):
    engine, log = logging_engine
    server, port = await _start_test_server(engine, _limited_config(max_search_seconds=1))
    try:
        c = await _Client.connect(port)
        await c.handshake()
        await c.send("go infinite")
        lines = await c.read_until(lambda l: l.startswith("bestmove"), timeout=5)
        assert ("info string server: search stopped after 1 seconds, the limit of this "
                "server") in lines
        await c.close()
    finally:
        server.close()
        await server_env.shutdown_all()


@pytest.mark.asyncio
async def test_a_finished_search_is_not_stopped_later(logging_engine, server_env):
    engine, log = logging_engine
    server, port = await _start_test_server(engine, _limited_config(max_search_seconds=1))
    try:
        c = await _Client.connect(port)
        await c.handshake()
        await c.send("go depth 1")
        await c.read_until(lambda l: l.startswith("bestmove"))
        await asyncio.sleep(1.3)
        await c.send("isready")
        lines = await c.read_until(lambda l: l == "readyok")
        assert not [l for l in lines if "search stopped" in l]
        assert "stop" not in log.read_text().splitlines()
        await c.close()
    finally:
        server.close()
        await server_env.shutdown_all()


# --- what the server announces -----------------------------------------------------

async def _start_multiplex(cfg):
    server = await asyncio.start_server(
        lambda r, w: chess.multiplex_handler(r, w, cfg, chess.NoopFirewall()),
        "127.0.0.1", 0)
    return server, server.sockets[0].getsockname()[1]


@pytest.mark.asyncio
async def test_login_and_engine_list_announce_what_the_server_can_do(
        logging_engine, server_env, monkeypatch):
    engine, _ = logging_engine
    monkeypatch.setattr(chess, "ALL_ENGINES", {"Logger": {"path": engine, "port": 1}})
    cfg = dict(chess.OPTIONAL_CONFIG_DEFAULTS, **_limited_config(auth_token="t" * 32))
    server, port = await _start_multiplex(cfg)
    try:
        c = await _Client.connect(port)
        greeting = await c.read_until(lambda l: True)
        assert greeting[0] == "AUTH_REQUIRED token " + ANNOUNCEMENT.decode()
        await c.send("AUTH " + "t" * 32)
        await c.read_until(lambda l: l == "AUTH_OK")
        await c.send("ENGINE_LIST")
        lines = await c.read_until(lambda l: l == "ENGINES_END")
        assert lines[-3:] == ["ENGINE Logger", "SERVER " + ANNOUNCEMENT.decode(),
                              "ENGINES_END"]
        await c.send("SELECT_ENGINE Logger")
        await c.read_until(lambda l: l == "ENGINE_SELECTED")
        await c.handshake()
        await c.send("PING")
        await c.read_until(lambda l: l == "PONG")
        await c.close()
    finally:
        server.close()
        await server_env.shutdown_all()


def test_announcement():
    assert chess.protocol_announcement().encode() == ANNOUNCEMENT
