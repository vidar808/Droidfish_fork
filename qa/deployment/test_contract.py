"""Deployment contracts that can run without a Docker daemon or installed service."""
import configparser
import json
from pathlib import Path
import re
import shlex
import subprocess
import sys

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
    for name in ("chess.py", "relay_server.py", "requirements.txt"):
        assert (LINUX / name).read_bytes() == (SERVER / name).read_bytes(), name
    assert (SERVER / "deploy/windows/chess.py").read_bytes() == (SERVER / "chess.py").read_bytes()


def test_service_start_stop_and_working_directory_agree():
    unit = configparser.ConfigParser(interpolation=None)
    unit.read(LINUX / "chess-uci-server.service")
    start, stop = shlex.split(unit["Service"]["ExecStart"]), shlex.split(unit["Service"]["ExecStop"])
    assert start == stop[:-1] and stop[-1] == "--stop"
    assert Path(start[1]).parent == Path(unit["Service"]["WorkingDirectory"])
    assert unit["Service"]["User"] not in ("root", "0")
    assert unit["Service"]["Restart"] == "on-failure"
