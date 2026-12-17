"""Run the actual CLI, with an idle event loop and real OS signals/PID files."""
import json
import os
from pathlib import Path
import signal
import shutil
import socket
import subprocess
import sys
import time

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / "chess.py"


def launch(tmp_path, own_pid=False, existing_pid=None, wrapper=False, args=()):
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    pid_path = tmp_path / "server.pid"
    config = dict(host="127.0.0.1", base_port=port, enable_single_port=True,
                  enable_mdns=False, enable_upnp=False, enable_tailscale=False,
                  enable_tls=False, enable_trusted_sources=False, relay_server_url="",
                  max_connections=2, trusted_sources=["127.0.0.1"], trusted_subnets=[],
                  engines={"Fixture": {"path": "/bin/true", "port": port}},
                  default_engine="Fixture", engine_directory="missing-engines",
                  pid_file=str(pid_path), base_log_dir=str(tmp_path),
                  connection_file_path=str(tmp_path / "connection.chessuci"),
                  watchdog_timer_interval=300)
    (tmp_path / "config.json").write_text(json.dumps(config))
    if existing_pid is not None:
        pid_path.write_text(str(existing_pid))
    code = "import os, pathlib, runpy; "
    if own_pid:
        code += f"pathlib.Path({str(pid_path)!r}).write_text(str(os.getpid())); "
    code += f"runpy.run_path({str(SCRIPT)!r}, run_name='__main__')"
    command = [sys.executable, "-c", code]
    if wrapper:
        shutil.copyfile(SCRIPT, tmp_path / "chess.py")
        shutil.copyfile(SCRIPT.parent / "deploy/linux/start-server.sh",
                        tmp_path / "start-server.sh")
        command = ["bash", "start-server.sh"]
    command += args
    log_path = tmp_path / "console.log"
    with log_path.open("wb") as log:
        process = subprocess.Popen(command, cwd=tmp_path,
                                   stdout=log, stderr=subprocess.STDOUT)
    return process, port, pid_path, log_path


@pytest.mark.skipif(os.name != "posix", reason="Real Unix SIGTERM acceptance")
@pytest.mark.parametrize("own_pid", [False, True])
def test_idle_sigterm_exits_and_cleans_pid_file(tmp_path, own_pid):
    process, port, pid_path, log = launch(tmp_path, own_pid=own_pid)
    try:
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            assert process.poll() is None, log.read_text()
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=.2):
                    break
            except OSError:
                time.sleep(.05)
        else:
            pytest.fail("server never listened: " + log.read_text())
        # Leave the event loop idle: no client I/O should be needed to wake SIGTERM.
        time.sleep(.3)
        process.send_signal(signal.SIGTERM)
        try:
            code = process.wait(timeout=4)
        except subprocess.TimeoutExpired:
            pytest.fail("idle SIGTERM failed to wake graceful shutdown: " + log.read_text())
        assert code == 0, log.read_text()
        assert not pid_path.exists(), log.read_text()
        assert "Server shutdown completed" in log.read_text()
    finally:
        if process.poll() is None:
            process.kill()
        process.wait(timeout=5)


def test_other_live_pid_is_refused_without_removing_its_file(tmp_path):
    process, _, pid_path, log = launch(tmp_path, existing_pid=os.getpid())
    try:
        assert process.wait(timeout=15) == 1, log.read_text()
        assert pid_path.read_text() == str(os.getpid())
        assert "Server already running" in log.read_text()
    finally:
        if process.poll() is None:
            process.kill()
        process.wait(timeout=5)


@pytest.mark.skipif(os.name != "posix", reason="Real Unix --stop acceptance")
@pytest.mark.parametrize("stop_command, duplicate_args", [
    ("--stop", []),
    ("--stop-if-running", ["--background"]),
])
def test_stop_cli_signals_verified_daemon(tmp_path, stop_command, duplicate_args):
    process, port, pid_path, log = launch(tmp_path, wrapper=True)
    try:
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            assert process.poll() is None, log.read_text()
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=.2):
                    break
            except OSError:
                time.sleep(.05)
        else:
            pytest.fail("server never listened: " + log.read_text())
        original = pid_path.read_bytes()
        duplicate = subprocess.run(["bash", "start-server.sh", *duplicate_args], cwd=tmp_path,
                                   capture_output=True, timeout=10)
        assert duplicate.returncode == 1
        assert pid_path.read_bytes() == original
        result = subprocess.run([sys.executable, str(SCRIPT), stop_command],
                                cwd=tmp_path, capture_output=True, text=True, timeout=12)
        assert result.returncode == 0, result.stdout + result.stderr
        assert process.wait(timeout=4) == 0, log.read_text()
        assert not pid_path.exists()
    finally:
        if process.poll() is None:
            process.kill()
        process.wait(timeout=5)


def test_stop_if_running_succeeds_when_absent_and_refuses_live_legacy_pid(tmp_path):
    command = [sys.executable, str(SCRIPT), "--stop-if-running"]
    assert subprocess.run(command, cwd=tmp_path, timeout=5).returncode == 0

    path = tmp_path / "chess-uci-server.pid"
    path.write_text(str(os.getpid()))
    assert subprocess.run(command, cwd=tmp_path, timeout=5).returncode == 1
    assert path.read_text() == str(os.getpid())


@pytest.mark.parametrize("args", [["--pair-only"], ["--pair", "--pair-only"]])
def test_pair_only_writes_pairing_info_and_exits_without_serving(tmp_path, args):
    process, port, pid_path, log = launch(tmp_path, args=args)
    try:
        try:
            code = process.wait(timeout=20)
        except subprocess.TimeoutExpired:
            pytest.fail("--pair-only kept running: " + log.read_text())
        text = log.read_text()
        assert code == 0, text
        assert "Connect the app to this server" in text
        assert (tmp_path / "connection.chessuci").exists(), text
        assert "Listening on" not in text
        assert not pid_path.exists()
    finally:
        if process.poll() is None:
            process.kill()
        process.wait(timeout=5)


@pytest.mark.skipif(os.name != "posix", reason="Linux start script")
def test_background_pair_shows_pairing_info_then_starts_server(tmp_path):
    stop = [sys.executable, str(SCRIPT), "--stop-if-running"]
    process, port, pid_path, log = launch(tmp_path, wrapper=True,
                                          args=["--background", "--pair"])
    try:
        try:
            code = process.wait(timeout=30)
        except subprocess.TimeoutExpired:
            pytest.fail("start script never returned: " + log.read_text())
        assert code == 0, log.read_text()
        assert "Connect the app to this server" in log.read_text()
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=.2):
                    break
            except OSError:
                time.sleep(.05)
        else:
            pytest.fail("server never listened: " + (tmp_path / "server.log").read_text())
    finally:
        # Kill a stuck script first, or it would go on to start another server.
        if process.poll() is None:
            process.kill()
        process.wait(timeout=5)
        stopped = subprocess.run(stop, cwd=tmp_path, capture_output=True, timeout=12)
    assert stopped.returncode == 0, stopped.stdout + stopped.stderr
    assert not pid_path.exists()
