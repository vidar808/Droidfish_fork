"""Deployment contracts that can run without a Docker daemon or installed service."""
import configparser
import ipaddress
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys

import pytest

ROOT = Path(__file__).resolve().parents[2]
SERVER = ROOT / "chess-uci-server"
LINUX = SERVER / "deploy/linux"


def test_docker_context_contains_every_local_copy_input():
    compose = (LINUX / "docker-compose.yml").read_text()
    match = re.search(r"^\s*context:\s*([^#\n]+)", compose, re.M)
    assert match, "Compose build context missing"
    context = (LINUX / match[1].strip()).resolve()
    text = (LINUX / "Dockerfile").read_text().replace("\\\n", " ")
    inputs = []
    for line in text.splitlines():
        if not line.startswith("COPY "):
            continue
        parts = [p for p in shlex.split(line)[1:] if not p.startswith("--")]
        for name in parts[:-1]:
            path = (context / name).resolve()
            assert path.is_file(), f"Docker COPY input missing: {name} in {context}"
            assert path.is_relative_to(context), f"COPY symlink escapes context: {name}"
            inputs.append(name)
    assert {"chess.py", "relay_server.py", "requirements.txt"} <= set(inputs)


def test_image_config_generation_registers_the_installed_engine(tmp_path):
    text = (LINUX / "Dockerfile").read_text().replace("\\\n", " ")
    command = next(line for line in text.splitlines() if line.startswith("RUN python -c "))
    args = shlex.split(command)
    script = args[args.index("-c") + 1]
    (tmp_path / "example_config.json").write_bytes((SERVER / "example_config.json").read_bytes())
    subprocess.run([sys.executable, "-c", script], cwd=tmp_path, check=True,
                   capture_output=True, timeout=10)
    config = json.loads((tmp_path / "config.json").read_text())
    assert config["default_engine"] in config["engines"]
    entry = config["engines"][config["default_engine"]]
    assert entry["path"] == "/usr/games/stockfish"
    assert entry["port"] == 9998
    assert "USER chess" in text


def test_deployed_sources_match_canonical_server():
    for name in ("chess.py", "server_setup.py", "relay_server.py", "requirements.txt"):
        assert (LINUX / name).read_bytes() == (SERVER / name).read_bytes(), name
    # Windows checkouts and ZIP downloads turn symlinks into text files, so
    # deploy/windows has launchers that run the canonical files.
    for name in ("chess.py", "relay_server.py"):
        launcher = SERVER / "deploy/windows" / name
        assert not launcher.is_symlink(), name
        assert f'os.path.join(ROOT, "{name}")' in launcher.read_text(), name


def test_example_configs_are_safe_and_identical():
    """Users copy these files, so they must not expose the server."""
    def load(path):
        config = json.loads(path.read_text())
        config.pop("_comment")
        return config
    root = load(SERVER / "example_config.json")
    assert load(LINUX / "example_config.json") == root
    assert load(SERVER / "deploy/windows/example_config.json") == root
    assert root["enable_upnp"] is False
    assert root["enable_auto_trust"] is False
    assert root["enable_trusted_sources"] is True
    private = [ipaddress.ip_network(s) for s in root["trusted_subnets"]]
    assert private and all(net.is_private for net in private)


def run_linux_installer(tmp_path, *options, existing_config=None):
    """Run the real install.sh with a stub system Stockfish. It does not start
    the server here; chess-uci-server/tests/test_setup.py covers that."""
    install = tmp_path / "server"
    shutil.copytree(LINUX, install)  # follows the chess.py symlink
    if existing_config is not None:
        (install / "config.json").write_text(json.dumps(existing_config))
    stubs = tmp_path / "stubs"
    stubs.mkdir()
    for name in ("sudo", "ufw", "stockfish"):
        (stubs / name).write_text("#!/bin/sh\nexit 0\n")
        (stubs / name).chmod(0o755)
    result = subprocess.run(
        ["bash", str(install / "install.sh"), "--yes", "--no-start", *options],
        stdin=subprocess.DEVNULL, text=True, capture_output=True, timeout=300,
        env=dict(os.environ, PATH=f"{stubs}:{os.environ['PATH']}"))
    assert result.returncode == 0, result.stdout + result.stderr
    return json.loads((install / "config.json").read_text())


def test_installer_default_is_private_and_encrypted(tmp_path):
    config = run_linux_installer(tmp_path)
    assert config["auth_method"] == "token" and len(config["auth_token"]) >= 32
    assert config["enable_trusted_sources"] is True
    assert config["enable_upnp"] is False
    assert config["enable_tls"] is True
    assert Path(config["tls_key_path"]).stat().st_mode & 0o077 == 0


@pytest.mark.parametrize("options", [
    ["--connect", "lan"],
    ["--connect", "relay", "--relay-host", "relay.example.org"],
    ["--connect", "tailscale"],
])
def test_installer_closes_an_old_open_config(tmp_path, options):
    """Configs of older versions asked the router for a port and trusted everyone."""
    old = json.loads((SERVER / "example_config.json").read_text())
    old.update(enable_upnp=True, enable_auto_trust=True, enable_trusted_sources=False,
               trusted_sources=[], trusted_subnets=[], auth_method="token",
               auth_token="kept-token")
    config = run_linux_installer(tmp_path, *options, existing_config=old)
    assert config["enable_upnp"] is False
    assert config["enable_auto_trust"] is False
    assert config["enable_trusted_sources"] is True
    assert config["auth_token"] == "kept-token"


def test_installer_closes_an_open_config_without_a_token_unasked(tmp_path):
    old = json.loads((SERVER / "example_config.json").read_text())
    old.update(enable_auto_trust=True, enable_trusted_sources=False, auth_token="")
    config = run_linux_installer(tmp_path, existing_config=old)
    assert config["enable_auto_trust"] is False and config["enable_trusted_sources"] is True
    assert config["auth_token"]


def test_installer_internet_option_requires_tls_and_token(tmp_path):
    config = run_linux_installer(tmp_path, "--connect", "open")
    assert config["enable_tls"] is True
    assert Path(config["tls_cert_path"]).is_file()
    assert config["auth_method"] == "token" and config["auth_token"]
    assert config["enable_trusted_sources"] is False
    assert config["enable_upnp"] is True


def test_both_installers_run_the_same_setup():
    """One implementation decides about access, encryption and tokens."""
    assert '/chess.py" up ' in (LINUX / "install.sh").read_text()
    assert 'chess.py" up %*' in (SERVER / "deploy/windows/install.bat").read_text()


def test_relay_service_is_unprivileged_and_matches_the_deploy_script():
    unit = (SERVER / "deploy/relay/chess-relay.service").read_text()
    script = (SERVER / "deploy/relay/deploy-relay.sh").read_text()
    assert "DynamicUser=yes" in unit
    generated = script.split("<<EOF\n", 1)[1].split("\nEOF\n", 1)[0] + "\n"
    for variable, value in (("$RELAY_DIR", "/opt/chess-relay"), ("$RELAY_PORT", "19000")):
        generated = generated.replace(variable, value)
    assert generated == unit
    assert "systemctl restart chess-relay" in script


def test_service_start_stop_and_working_directory_agree():
    unit = configparser.ConfigParser(interpolation=None)
    unit.read(LINUX / "chess-uci-server.service")
    start, stop = shlex.split(unit["Service"]["ExecStart"]), shlex.split(unit["Service"]["ExecStop"])
    assert start == stop[:-1] and stop[-1] == "--stop"
    assert Path(start[1]).parent == Path(unit["Service"]["WorkingDirectory"])
    assert unit["Service"]["User"] not in ("root", "0")
    assert unit["Service"]["Restart"] == "on-failure"
