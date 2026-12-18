"""First-run setup: the up, doctor, pair and down commands, the safety of
their defaults, pairing data and the installers."""
import asyncio
import base64
import hashlib
import io
import json
import os
import re
import socket
import stat
import subprocess
import sys
import tarfile
import time
import zipfile
from pathlib import Path

import pytest

import chess
import server_setup

ROOT = Path(__file__).resolve().parents[1]
CHESS = ROOT / "chess.py"
EXAMPLES = ["example_config.json", "deploy/linux/example_config.json",
            "deploy/windows/example_config.json"]
FAKE_ENGINE = f"#!{sys.executable}\n" + '''
import sys
for line in sys.stdin:
    word = line.split()[0] if line.split() else ""
    if word == "uci": print("id name Fake 1\\nuciok", flush=True)
    elif word == "isready": print("readyok", flush=True)
    elif word == "go": print("bestmove e2e4", flush=True)
    elif word == "quit": break
'''
relay_tls = pytest.mark.skipif(sys.version_info < (3, 11),
                               reason="TLS over the relay needs Python 3.11")
posix_only = pytest.mark.skipif(os.name != "posix", reason="needs POSIX")


def run_cli(cwd, *args, script=CHESS, **kwargs):
    return subprocess.run([sys.executable, str(script), *args], cwd=cwd, text=True,
                          capture_output=True, stdin=subprocess.DEVNULL, timeout=90, **kwargs)


def mode(path):
    return stat.S_IMODE(os.stat(path).st_mode)


def configured(connect="lan", **changes):
    """A complete configuration without a certificate on disk."""
    cfg = chess.new_config()
    cfg.update(enable_tls=True, tls_cert_path="/c.crt", tls_key_path="/c.key")
    chess.set_connect_mode(cfg, connect, relay_host="relay.example.org")
    cfg.update(enable_tls=False, tls_cert_path="", tls_key_path="", **changes)
    return cfg


def write_engine(path, text=FAKE_ENGINE):
    path.write_text(text)
    path.chmod(0o755)
    return path


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


@pytest.fixture
def registry(monkeypatch):
    monkeypatch.setattr(chess, "ALL_ENGINES", {})


# --- who can connect ----------------------------------------------------------

@pytest.mark.parametrize("connect", [
    pytest.param(m, marks=relay_tls if m == "relay" else ()) for m in chess.CONNECT_MODES])
def test_every_mode_is_encrypted_and_has_its_own_token(tmp_path, monkeypatch, connect):
    monkeypatch.chdir(tmp_path)
    cfg, other = chess.new_config(), chess.new_config()
    for c in (cfg, other):
        assert chess.set_connect_mode(c, connect, relay_host="relay.example.org") == []
    assert chess.current_connect_mode(cfg) == connect
    assert cfg["enable_tls"] and chess.tls_is_usable(cfg)
    assert len(cfg["auth_token"]) >= 32 and cfg["auth_token"] != other["auth_token"]
    assert chess.access_problems(cfg) == []
    assert chess.validate_config(cfg) == []


def test_lan_mode_opens_nothing_to_the_internet():
    cfg = configured("lan")
    assert not cfg["enable_upnp"] and not cfg["advertise_wan_ip"] and not cfg["relay_server_url"]
    assert cfg["enable_trusted_sources"] and not cfg["enable_auto_trust"]
    assert chess.is_trusted("192.168.1.5", cfg) and not chess.is_trusted("8.8.8.8", cfg)


def test_tailscale_mode_refuses_the_local_network():
    cfg = configured("tailscale")
    assert cfg["enable_tailscale"] and not cfg["enable_mdns"]
    assert chess.is_trusted("127.0.0.1", cfg) and not chess.is_trusted("192.168.1.5", cfg)
    # ... and changing back works
    chess.set_connect_mode(cfg, "lan")
    assert chess.is_trusted("192.168.1.5", cfg) and cfg["enable_mdns"]


@relay_tls
def test_changing_the_mode_keeps_the_token_and_closes_the_old_route():
    cfg = configured("open")
    token = cfg["auth_token"]
    assert cfg["enable_upnp"] and not cfg["enable_trusted_sources"]
    cfg["trusted_sources"] = ["8.8.8.8"]
    warnings = chess.set_connect_mode(cfg, "lan")
    assert cfg["auth_token"] == token and "8.8.8.8" in warnings[-1]
    assert not cfg["enable_upnp"] and not chess.is_trusted("8.8.8.8", cfg)
    chess.set_connect_mode(cfg, "relay", relay_host="relay.example.org")
    assert cfg["relay_server_url"] == "relay.example.org" and len(cfg["server_secret"]) >= 32
    chess.set_connect_mode(cfg, "lan")
    assert not cfg["relay_server_url"]


@pytest.mark.parametrize("connect", ["open", "relay"])
def test_internet_modes_need_encryption(monkeypatch, connect):
    def fail(cert_dir):
        raise RuntimeError("no openssl")
    monkeypatch.setattr(chess, "generate_tls_certs", fail)
    cfg = chess.new_config()
    before = dict(cfg)
    with pytest.raises(RuntimeError):
        chess.set_connect_mode(cfg, connect, relay_host="relay.example.org")
    assert cfg == before
    assert "without TLS" in chess.set_connect_mode(cfg, "lan")[0]


@relay_tls
def test_no_relay_is_preset():
    with pytest.raises(ValueError, match="your relay server"):
        chess.set_connect_mode(configured(), "relay")
    for path in ROOT.rglob("*"):
        if path.suffix in (".py", ".sh", ".bat", ".md", ".json") and "tests" not in path.parts \
                and ".venv" not in path.parts:
            assert "spacetosurf" not in path.read_text(encoding="utf-8", errors="replace"), path


@pytest.mark.parametrize("name", EXAMPLES)
def test_example_configs_are_safe_to_copy(name):
    cfg = json.loads((ROOT / name).read_text())
    assert not cfg["enable_upnp"] and not cfg["enable_auto_trust"]
    assert not cfg["advertise_wan_ip"]
    assert cfg["enable_trusted_sources"]
    assert cfg["trusted_subnets"] == chess.PRIVATE_SUBNETS


def test_unsafe_settings_are_reported():
    old = {"enable_upnp": True, "auth_method": "none", "enable_tls": False}
    assert len(chess.access_problems(old)) == 2
    assert chess.access_problems({"enable_trusted_sources": True, "enable_auto_trust": True})
    assert not chess.access_problems({"enable_trusted_sources": True})
    assert chess.access_problems({"enable_trusted_sources": True, "trusted_subnets": ["0.0.0.0/0"]})
    old.update(auth_method="token", auth_token="x" * 32, enable_tls=True)
    assert chess.access_problems(old) == []


# --- up, doctor, pair and down --------------------------------------------------

class Server:
    """A directory with the real command line and a fake engine."""

    def __init__(self, path, port):
        self.path, self.port = path, port
        (path / "engines").mkdir()
        write_engine(path / "engines" / "Fake")

    def configure(self, **changes):
        cfg = chess.new_config()
        cfg.update(base_port=self.port, host="127.0.0.1", enable_tailscale=False,
                   advertise_host="127.0.0.1", **changes)
        (self.path / "config.json").write_text(json.dumps(cfg))

    @property
    def config(self):
        return json.loads((self.path / "config.json").read_text())

    def __call__(self, *args):
        return run_cli(self.path, *args)

    def json(self, *args):
        p = self(*args, "--json")
        result = json.loads(p.stdout)       # Nothing else may be on stdout
        assert p.returncode == (0 if result["ok"] else 1), p.stderr
        return result, {c["name"]: c for c in result.get("checks", [])}


@pytest.fixture
def server(tmp_path):
    cli = Server(tmp_path, free_port())
    yield cli
    cli("--stop-if-running")


@posix_only
def test_up_sets_up_starts_tests_and_pairs(server):
    server.configure()
    result, checks = server.json("up", "--yes", "--connect", "lan")
    assert result["ok"] and result["running"] and result["port"] == server.port
    assert result["engines"] == ["Fake"] and checks["Network"]["route"]["works"]
    assert mode(server.path / "config.json") == mode(result["connection_file"]) == 0o600
    paired = json.loads(Path(result["connection_file"]).read_text())
    assert paired["security"]["tls"] and paired["security"]["token"] == server.config["auth_token"]

    # A second time nothing is restarted, changed or asked
    again, _ = server.json("up")
    assert again["ok"] and again["pid"] == result["pid"]

    # New settings take effect
    named, _ = server.json("up", "--advertise", "localhost")
    assert named["ok"] and named["pid"] != result["pid"]
    assert "localhost" in Path(named["connection_file"]).read_text()
    moved, checks = server.json("up", "--connect", "tailscale")
    assert moved["pid"] != result["pid"] and moved["connect"] == "tailscale"
    assert not moved["ok"] and "connection_file" in moved   # There is no Tailscale here

    assert server("down").returncode == 0
    assert "not running" in server("down").stdout
    result, checks = server.json("doctor")
    assert not result["ok"] and "up" in checks["Server"]["fix"]
    assert server("pair").returncode == 1


@posix_only
def test_secrets_are_not_printed(server):
    server.configure()
    p = server("up", "--yes", "--connect", "lan")
    assert p.returncode == 0, p.stdout
    assert server.config["auth_token"] not in p.stdout + p.stderr


@posix_only
def test_up_closes_an_unsafe_configuration(server):
    server.configure(auth_method="none", enable_trusted_sources=False, enable_auto_trust=True)
    result, _ = server.json("up", "--yes")
    assert result["connect"] == "lan" and result["ok"]
    cfg = server.config
    assert cfg["auth_token"] and cfg["enable_tls"] and not cfg["enable_auto_trust"]


@posix_only
def test_doctor_explains_what_is_wrong(server):
    server.configure()
    server("up", "--yes", "--connect", "lan")
    cfg = server.config

    # The running server has another token than the file
    (server.path / "config.json").write_text(json.dumps(dict(cfg, auth_token="0" * 32)))
    result, checks = server.json("doctor")
    assert not result["ok"] and "refused the token" in checks["Server"]["message"]

    # A broken engine next to a good one is only a warning
    (server.path / "config.json").write_text(json.dumps(cfg))
    write_engine(server.path / "engines" / "Broken", "#!/bin/sh\necho missing library\nexit 1\n")
    p = server("doctor")
    assert p.returncode == 0 and "Broken stopped without playing a move" in p.stdout

    # An engine added later is served after "up"
    write_engine(server.path / "engines" / "Added")
    assert "does not offer Added yet" in server("doctor").stdout
    (server.path / "engines" / "Broken").unlink()
    result, _ = server.json("up")
    assert result["ok"] and "Added" not in json.dumps(result["checks"][-1])
    assert "does not offer" not in server("doctor").stdout

    server("down")
    for engine in (server.path / "engines").iterdir():
        write_engine(engine, "#!/bin/sh\nexit 1\n")
    result, checks = server.json("doctor")
    assert checks["Engine"]["status"] == "fail"


@posix_only
def test_failed_start_shows_the_reason(server):
    server.configure(auth_token="x" * 32, enable_trusted_sources=True,
                     trusted_sources=["127.0.0.1"], pid_file="missing/server.pid")
    result, _ = server.json("up")
    assert not result["ok"] and "stopped while starting" in result["error"]
    assert "missing" in result["error"]


def test_doctor_before_setup_names_the_next_step(tmp_path):
    (tmp_path / "chess.py").symlink_to(CHESS)
    p = run_cli(tmp_path, "doctor", script=tmp_path / "chess.py")
    assert p.returncode == 1 and f"{tmp_path / 'chess.py'} up" in p.stdout


@posix_only
def test_commands_work_from_any_directory(tmp_path, server):
    server.configure()
    (server.path / "chess.py").symlink_to(CHESS)
    script = server.path / "chess.py"
    p = run_cli("/", "up", "--yes", "--connect", "lan", script=script)
    assert p.returncode == 0, p.stdout + p.stderr
    assert f"{script} down" in p.stdout
    assert run_cli("/", "down", script=script).returncode == 0


@posix_only
@relay_tls
def test_relay_route_is_tested_through_the_real_relay(server):
    relay_port = free_port()
    relay = subprocess.Popen([sys.executable, str(ROOT / "relay_server.py"),
                              "--port", str(relay_port)],
                             stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        for _ in range(100):
            try:
                socket.create_connection(("127.0.0.1", relay_port), 1).close()
                break
            except OSError:
                time.sleep(0.05)
        server.configure()
        _, checks = server.json("up", "--yes", "--connect", "relay",
                                "--relay-host", "127.0.0.1", "--relay-port", str(relay_port))
        assert checks["Relay"]["route"]["works"], checks["Relay"]
    finally:
        relay.kill()
        relay.wait()
    _, checks = server.json("doctor")
    assert checks["Relay"]["status"] == "fail" and "relay_server.py" in checks["Relay"]["fix"]


@posix_only
def test_engines_are_added_and_removed(server, tmp_path_factory):
    server.configure()
    outside = write_engine(tmp_path_factory.mktemp("other") / "program")
    assert "not set up" not in server("add-engine", str(outside)).stdout
    assert server.json("add-engine", str(outside))[0]["error"].count("Fake 1")   # Name is taken
    added, _ = server.json("add-engine", str(outside), "--name", "My; Engine\n")
    assert added["name"] == "My Engine"         # One line, and no special characters
    result, _ = server.json("up", "--yes", "--connect", "lan")
    assert result["ok"] and result["engines"] == ["Fake", "Fake 1", "My Engine"]

    broken = write_engine(outside.with_name("broken"), "#!/bin/sh\nexit 1\n")
    assert "not a working UCI engine" in server.json("add-engine", str(broken))[0]["error"]

    removed, _ = server.json("remove-engine", "My Engine")
    assert removed["ok"] and outside.exists()
    assert "Delete its file" in server.json("remove-engine", "Fake")[0]["error"]
    assert "no engine called" in server.json("remove-engine", "Nothing")[0]["error"]
    result, _ = server.json("up")
    assert result["engines"] == ["Fake", "Fake 1"]


@posix_only
def test_pairing_code_is_in_the_json_only_on_request(server):
    server.configure()
    server("up", "--yes", "--connect", "lan")
    token = server.config["auth_token"]
    p = server("pair", "--json")
    assert token not in p.stdout + p.stderr and "code" not in json.loads(p.stdout)
    result, _ = server.json("pair", "--code")
    assert json.loads(result["code"])["token"] == token


def test_fixes_are_offered_as_actions(server):
    server.configure(enable_trusted_sources=False, auth_method="none")
    _, checks = server.json("doctor")
    assert checks["Server"]["action"] == {"label": "Start", "commands": [["up"]]}
    assert checks["Access"]["action"]["commands"] == [["up", "--connect", "lan"]]


def test_windows_firewall_fix_opens_only_the_port(monkeypatch):
    monkeypatch.setattr(server_setup, "python_program", lambda: "C:/Users/O'Neil/python.exe")
    monkeypatch.setattr(sys, "base_prefix", sys.prefix)
    command = server_setup._windows_firewall_command(9998)
    script = base64.b64decode(command[-1].split("'")[-2]).decode("utf-16-le")
    assert "-Verb RunAs" in command[-1]
    assert "C:/Users/O''Neil/python.exe" in script and "-LocalPort 9998" in script
    assert "'Block'" in script and "Remove-NetFirewallRule" in script


def test_server_runs_in_python_exe_also_when_started_without_console(monkeypatch):
    monkeypatch.setattr(sys, "executable", os.path.join("x", "pythonw.exe"))
    assert server_setup.python_program() == os.path.join("x", "python.exe")


def test_files_in_use_are_tried_again_on_windows(monkeypatch):
    failures = [PermissionError(), PermissionError()]

    def action(result):
        if failures:
            raise failures.pop()
        return result
    monkeypatch.setattr(chess.time, "sleep", lambda seconds: None)
    monkeypatch.setattr(chess.os, "name", "nt")
    assert chess.while_in_use(action, "done") == "done"
    monkeypatch.setattr(chess.os, "name", "posix")
    failures.append(PermissionError())
    with pytest.raises(PermissionError):
        chess.while_in_use(action, "done")


def test_invalid_config_is_reported_as_json(server):
    server.configure(max_connections="many")
    result, _ = server.json("doctor")
    assert "max_connections" in result["error"]
    (server.path / "config.json").write_text("{")
    result, _ = server.json("up", "--yes")
    assert "Invalid JSON" in result["error"]


def test_relay_mode_without_a_host_is_refused(tmp_path, server):
    server.configure()
    before = server.config
    result, _ = server.json("up", "--yes", "--connect", "relay")
    assert not result["ok"] and "--relay-host" in result["error"] and server.config == before


def test_mistyped_options_are_errors(tmp_path):
    for arguments in (["--pair-onyl"], ["up", "--conect", "lan"], ["dctor"], ["doctor", "--yes"]):
        assert run_cli(tmp_path, *arguments).returncode == 2, arguments


def test_server_without_config_names_the_command_to_run(tmp_path):
    p = run_cli(tmp_path)
    assert p.returncode == 1 and "chess.py up" in p.stdout


# --- checks of the environment ---------------------------------------------------

@pytest.mark.parametrize("state, connect, status, fix", [
    ("missing", "lan", "info", "tailscale"), ("missing", "tailscale", "fail", "tailscale"),
    ("Stopped", "lan", "warn", "up"), ("NeedsLogin", "tailscale", "fail", "up"),
])
def test_tailscale_help_fits_its_state(monkeypatch, state, connect, status, fix):
    monkeypatch.setattr(server_setup, "tailscale_state", lambda: state)
    monkeypatch.setattr(chess, "private_network_kind", lambda: "")
    monkeypatch.setattr(chess, "find_tailscale_cli", lambda: "/usr/bin/tailscale")
    check = server_setup.check_tailscale(configured(connect), 9998, ["E"])
    assert check.status == status and fix in check.fix


def test_wsl_address_is_not_offered_to_phones(monkeypatch):
    monkeypatch.setattr(chess, "private_network_kind", lambda: "WSL")
    monkeypatch.setattr(chess, "get_local_ip", lambda: "172.23.1.2")
    cfg = configured()
    assert chess.pairing_host(cfg, "100.64.0.9") == "100.64.0.9"
    assert chess.pairing_host(dict(cfg, advertise_host="10.0.0.5"), "100.64.0.9") == "10.0.0.5"
    monkeypatch.setattr(chess, "tailscale_advertised_host", lambda cfg: None)
    check = server_setup.check_lan(cfg, 9998, ["E"])
    assert check.status == "warn" and not check.route and "Windows" in check.fix


def test_container_is_not_told_to_install_tailscale_inside(monkeypatch):
    monkeypatch.setattr(chess, "private_network_kind", lambda: "container")
    monkeypatch.setattr(server_setup, "tailscale_state", lambda: "missing")
    check = server_setup.check_tailscale(configured(), 9998, ["E"])
    assert check.status == "info" and "ADVERTISE_HOST" in check.fix


def test_probe_describes_an_unreachable_server():
    with pytest.raises(server_setup.ProbeError) as error:
        server_setup.probe_server("127.0.0.1", free_port(), configured(), ["E"])
    assert error.value.kind == "refused"


def test_fixes_run_only_with_consent(monkeypatch):
    ran = []
    monkeypatch.setattr(server_setup.subprocess, "run", lambda command, **_: ran.append(command))
    checks = [server_setup.Check("Firewall", "warn", "closed", "open it", {"program": ["open"]})]
    assert not server_setup.offer_fixes(checks, server_setup.Console(False)) and not ran
    monkeypatch.setattr("builtins.input", lambda prompt: "n")
    assert not server_setup.offer_fixes(checks, server_setup.Console(True)) and not ran
    monkeypatch.setattr("builtins.input", lambda prompt: "")
    assert server_setup.offer_fixes(checks, server_setup.Console(True)) and ran == [["open"]]


# --- clients the server saw --------------------------------------------------------

class FakeWriter:
    def __init__(self, peer, own="192.168.1.10"):
        self.info = {"peername": (peer, 5), "sockname": (own, 9998)}

    def get_extra_info(self, name):
        return self.info[name]


def test_refused_and_connected_clients_are_reported(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(chess, "client_events", [])
    monkeypatch.setattr(chess, "_client_events_saved", 0.0)
    cfg = {"pid_file": "server.pid"}
    chess.record_client(FakeWriter("192.168.1.10"), cfg, "connected", "E")    # doctor itself
    assert server_setup.load_clients(cfg) == []
    for _ in range(50):
        chess.record_client(FakeWriter("192.168.1.20"), cfg, "wrong or missing token")
    events = server_setup.load_clients(cfg)
    assert len(events) == 1 and "scan the QR code again" in server_setup.describe_client(events[0])
    chess.record_client(FakeWriter("1.2.3.4"), dict(cfg, _via_relay=True), "connected", "E")
    assert server_setup.load_clients(cfg)[-1]["ip"] == "relay"
    for i in range(50):
        chess.record_client(FakeWriter(f"192.168.1.{i + 100}"), cfg, "address not allowed")
    chess.record_client(FakeWriter("192.168.1.30"), cfg, "connected", "E")
    events = server_setup.load_clients(cfg)
    assert len(events) == chess.MAX_CLIENT_EVENTS and events[-1]["ip"] == "192.168.1.30"


# --- engines -----------------------------------------------------------------------

def test_system_stockfish_is_used_when_nothing_else_is_configured(registry, monkeypatch, tmp_path):
    monkeypatch.setattr(chess, "find_system_engine", lambda: "/usr/games/stockfish")
    (tmp_path / "README.md").write_text("engines go here")       # as shipped
    cfg = {"engines": {}, "engine_directory": str(tmp_path), "base_port": 9998}
    engines = chess.build_engine_registry(cfg)
    assert engines["Stockfish"]["path"] == "/usr/games/stockfish"
    assert cfg["default_engine"] == "Stockfish"


def test_own_engines_win_over_the_system_one(registry, monkeypatch):
    monkeypatch.setattr(chess, "find_system_engine", lambda: "/usr/games/stockfish")
    cfg = {"engines": {"Mine": {"path": "/x", "port": 1}}, "engine_directory": ""}
    assert list(chess.build_engine_registry(cfg)) == ["Mine"]


def test_server_refuses_to_start_without_engines(registry, monkeypatch, tmp_path, capsys):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(chess, "find_system_engine", lambda: None)
    cfg = configured(enable_server_log=False)
    chess.validate_config(cfg)
    monkeypatch.setattr(chess, "config", cfg)
    assert asyncio.run(chess.main()) == 1
    assert "No chess engine found" in capsys.readouterr().out
    assert not (tmp_path / "chess-uci-server.pid").exists()


@posix_only
def test_engine_that_never_answers_is_given_up(tmp_path):
    engine = write_engine(tmp_path / "Silent", "#!/bin/sh\nexec sleep 60\n")
    assert server_setup.probe_engine(str(engine), timeout=1) == \
        (False, "did not answer within 1 seconds")


def stockfish_release(monkeypatch, kind, digest=None):
    """Serve a fake official release. Returns the program in it."""
    program = FAKE_ENGINE.encode()
    files = {"stockfish/README.md": b"read me", "stockfish/../../evil": b"x",
             "stockfish/stockfish-linux": program}
    data = io.BytesIO()
    if kind == "zip":
        with zipfile.ZipFile(data, "w") as package:
            for name, content in files.items():
                package.writestr(name, content)
    else:
        with tarfile.open(fileobj=data, mode="w:gz") as package:
            for name, content in files.items():
                entry = tarfile.TarInfo(name)
                entry.size = len(content)
                package.addfile(entry, io.BytesIO(content))
    name = "stockfish.zip" if kind == "zip" else "stockfish.tar.gz"
    digest = digest or hashlib.sha256(data.getvalue()).hexdigest()
    release = {"assets": [{"name": name, "digest": f"sha256:{digest}",
                           "browser_download_url": "https://example.org/file"}]}
    monkeypatch.setattr(server_setup, "stockfish_asset_name", lambda: name)
    monkeypatch.setattr(server_setup.urllib.request, "urlopen", lambda request, timeout: io.BytesIO(
        data.getvalue() if request.full_url.endswith("/file") else json.dumps(release).encode()))
    return program


@posix_only
@pytest.mark.parametrize("kind", ["zip", "tar"])
def test_missing_engine_is_downloaded(registry, monkeypatch, tmp_path, kind):
    monkeypatch.setattr(chess, "find_system_engine", lambda: None)
    program = stockfish_release(monkeypatch, kind)
    directory = tmp_path / "install" / "engines"
    server_setup.ensure_engine({"engines": {}, "engine_directory": str(directory)},
                               server_setup.Console(False))
    assert [p.name for p in directory.iterdir()] == ["Stockfish"]
    assert (directory / "Stockfish").read_bytes() == program
    assert list(chess.ALL_ENGINES) == ["Stockfish"]
    assert sorted(p.name for p in tmp_path.iterdir()) == ["install"]


def test_damaged_download_is_not_installed(monkeypatch, tmp_path):
    stockfish_release(monkeypatch, "tar", digest="0" * 64)
    with pytest.raises(server_setup.SetupError, match="checksum"):
        server_setup.download_stockfish(str(tmp_path / "engines"))
    assert list((tmp_path / "engines").iterdir()) == []


# --- certificates, secrets and pairing data --------------------------------------------

def test_certificate_without_openssl(tmp_path, monkeypatch):
    pytest.importorskip("cryptography")
    monkeypatch.setattr(chess, "find_openssl", lambda: None)
    cert, key, fingerprint = chess.generate_tls_certs(str(tmp_path))
    assert chess.create_ssl_context(
        {"enable_tls": True, "tls_cert_path": cert, "tls_key_path": key})
    assert len(fingerprint.split(":")) == 32
    if os.name == "posix":
        assert mode(key) == 0o600


@posix_only
def test_old_world_readable_config_is_tightened(tmp_path):
    path = tmp_path / "config.json"
    path.write_text("{}")
    path.chmod(0o644)
    chess.protect_secrets(str(path), {"auth_token": ""})
    assert mode(path) == 0o644
    chess.protect_secrets(str(path), {"auth_token": "secret"})
    assert mode(path) == 0o640


@pytest.fixture
def pairing_env(monkeypatch, tmp_path):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(chess, "ALL_ENGINES", {"Stockfish": {"path": "/x", "port": 9998}})
    monkeypatch.setattr(chess, "get_local_ip", lambda: "192.168.1.10")
    monkeypatch.setattr(chess, "private_network_kind", lambda: "")
    monkeypatch.setattr(chess, "tailscale_advertised_host", lambda cfg: None)


def pairing_data(cfg):
    """The QR payload and the endpoints in the connection file."""
    assert chess.validate_config(cfg) == []
    payload = chess.generate_pairing_qr(cfg)
    data = json.loads(Path(chess.generate_connection_file(cfg)).read_text())
    return payload, data["engines"][0]


def test_lan_pairing_has_no_wan_address(pairing_env, monkeypatch):
    def lookup():
        raise AssertionError("LAN mode must not look up the public address")
    monkeypatch.setattr(chess, "get_wan_ip", lookup)
    payload, engine = pairing_data(configured())
    assert payload["host"] == "192.168.1.10" and "external_host" not in payload
    assert set(engine["endpoints"]) == {"lan"}


def test_tailscale_only_pairing_names_no_other_address(pairing_env, monkeypatch):
    monkeypatch.setattr(chess, "tailscale_advertised_host", lambda cfg: "100.64.0.9")
    payload, engine = pairing_data(configured("tailscale"))
    assert payload["host"] == "100.64.0.9" and "tailscale_host" not in payload
    assert engine["endpoints"] == {"lan": {"host": "100.64.0.9", "port": 9998}}


def test_pairing_names_the_advertised_mdns_service(pairing_env, monkeypatch):
    zeroconf = pytest.importorskip("zeroconf")
    registered = []

    class FakeZeroconf:
        def register_service(self, info):
            registered.append(info.name)
    monkeypatch.setattr(zeroconf, "Zeroconf", FakeZeroconf)
    cfg = configured()
    payload, engine = pairing_data(cfg)
    chess.start_mdns_advertisement_single(cfg, 9998)
    name = payload["engines"][0]["mdns_name"]
    assert registered == [f"{name}._chess-uci._tcp.local."]
    assert engine["mdns_name"] == name


def test_mdns_name_fits_a_dns_label(monkeypatch):
    monkeypatch.setattr(chess.socket, "gethostname", lambda: "å" * 60 + ".example")
    assert len(chess.mdns_single_port_name().encode()) <= 63


@relay_tls
def test_qr_code_fits_a_standard_terminal(pairing_env, capsys):
    pytest.importorskip("qrcode")
    cfg = configured("relay")
    cfg["auth_token"] = "0" * 64
    chess.validate_config(cfg)
    chess.generate_pairing_qr(cfg, relay_sessions={"_server_multiplex": "0" * 24})
    assert max(map(len, capsys.readouterr().out.splitlines())) <= 80


def test_qr_code_does_not_crash_on_a_legacy_code_page(tmp_path):
    write_engine(tmp_path / "engine")
    cfg = configured(engine_directory=".", host="127.0.0.1", enable_tailscale=False)
    chess.write_config(cfg, str(tmp_path / "config.json"))
    p = run_cli(tmp_path, "--pair-only", env=dict(os.environ, PYTHONIOENCODING="cp1252"))
    assert p.returncode == 0, p.stderr
    assert "cannot be shown here" in p.stdout


# --- installers --------------------------------------------------------------------------

def test_windows_launchers_are_real_files(tmp_path):
    for name in ("chess.py", "relay_server.py", "requirements.txt"):
        assert not (ROOT / "deploy/windows" / name).is_symlink(), name
    launcher = ROOT / "deploy/windows/chess.py"
    p = run_cli(tmp_path, "--help", script=launcher)
    assert p.returncode == 0 and "doctor" in p.stdout
    p = run_cli(tmp_path, "--help", script=ROOT / "deploy/windows/relay_server.py")
    assert p.returncode == 0 and "--max-sessions" in p.stdout
    # Messages name the launcher, not the file it runs
    p = run_cli(tmp_path, script=launcher)
    assert f"{launcher} up" in p.stdout


def test_windows_scripts_have_crlf_line_ends():
    for path in (ROOT / "deploy/windows").glob("*.bat"):
        data = path.read_bytes()
        assert data.count(b"\n") == data.count(b"\r\n"), path.name     # goto and call need this


@pytest.mark.skipif(not sys.platform.startswith("linux"), reason="Linux installer")
def test_linux_installer_rejects_unknown_options():
    p = subprocess.run(["bash", str(ROOT / "deploy/linux/install.sh"), "--conect", "lan"],
                       capture_output=True, text=True, timeout=20)
    assert p.returncode == 2 and "Usage" in p.stdout


# ---------------------------------------------------------------------------
# Pairing by code, against a running server
# ---------------------------------------------------------------------------


def pair_as_the_app(port, code):
    """What the app does with a code: returns the text of the QR code, or the
    answer of the server that ended the pairing."""
    import ssl
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE     # The exchange checks the certificate
    with socket.create_connection(("127.0.0.1", port), timeout=20) as plain, \
            context.wrap_socket(plain) as tls:
        fingerprint = hashlib.sha256(tls.getpeercert(binary_form=True)).hexdigest()
        lines = tls.makefile("rw", newline="\n")

        def ask(line):
            lines.write(line + "\n")
            lines.flush()
            return lines.readline().split()

        assert lines.readline().startswith("AUTH_REQUIRED")
        secret, exponent = chess.pairing_secret(code), 987654321987654321
        message = chess.pairing_message(secret, exponent, chess.PAIRING_M)
        reply = ask(f"PAIR {message:x}")
        if reply[0] != "PAIR_REPLY":
            return reply[0]
        shared = chess.pairing_shared(secret, exponent, int(reply[1], 16), chess.PAIRING_N)
        server_proof, proof = chess.pairing_proofs(secret, message, int(reply[1], 16), shared,
                                                   fingerprint)
        if reply[2] != server_proof:
            return "wrong code"
        reply = ask(f"PAIR_CONFIRM {proof}")
        return bytes.fromhex(reply[1]).decode() if reply[0] == "PAIR_OK" else reply[0]


@posix_only
def test_pairing_by_code_with_a_running_server(server):
    server.configure()
    server("up", "--yes", "--connect", "lan")
    assert pair_as_the_app(server.port, "123456") == "PAIR_CLOSED"   # No code is shown

    # A program that wants only the QR code opens nothing
    result, _ = server.json("pair", "--code")
    assert "short_code" not in result
    assert pair_as_the_app(server.port, "123456") == "PAIR_CLOSED"

    result, _ = server.json("pair", "--short-code")
    code = result["short_code"]
    assert len(code) == 6 and result["short_code_seconds"] == 600 and result["addresses"]
    wrong = "000000" if code != "000000" else "111111"
    assert pair_as_the_app(server.port, wrong) == "wrong code"
    paired = json.loads(pair_as_the_app(server.port, code))
    assert paired["token"] == server.config["auth_token"] and paired["tls"]
    assert pair_as_the_app(server.port, code) == "PAIR_CLOSED"       # It worked once

    # The code is in its own file only, and gone from there once it is used
    files = {f.name: f.read_text(errors="replace") for f in server.path.rglob("*")
             if f.is_file() and f.suffix in (".log", ".json", ".txt")}
    found = [name for name, text in files.items() if re.search(rf"(?<![\d.]){code}(?!\d)", text)]
    assert not found and not [name for name in files if "pairing" in name]
    assert "Pairing: wrong code, 4 tries left" in "".join(files.values())

    shown = server("pair").stdout
    assert "Enter Code" in shown and "works once, for 10 minutes" in shown


def test_pairing_by_code_is_reported_like_a_connection(tmp_path, monkeypatch):
    cfg = {"pid_file": str(tmp_path / "server.pid")}
    events = [{"ip": "192.168.1.7", "result": "wrong pairing code", "engine": "", "time": time.time() - 5},
              {"ip": "192.168.1.7", "result": "paired with the code", "engine": "", "time": time.time()}]
    chess.write_private_json(events[:1], chess.client_events_path(cfg))
    check = server_setup.check_clients(cfg)
    assert check.status == server_setup.WARN and "check the code in the app" in check.message
    chess.write_private_json(events, chess.client_events_path(cfg))
    check = server_setup.check_clients(cfg)
    assert check.status == server_setup.OK and "192.168.1.7 paired with the code" in check.message
