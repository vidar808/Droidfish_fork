"""Actual container acceptance; a missing daemon is a recorded skip."""
import asyncio
import json
from pathlib import Path
import shutil
import subprocess
import time
import uuid

import pytest

from qa.remote.stack import Client

ROOT = Path(__file__).resolve().parents[2]


def docker(*args, timeout=30):
    return subprocess.run(["docker", *args], capture_output=True, text=True, timeout=timeout)


@pytest.mark.asyncio
async def test_fresh_container_real_engine_search(tmp_path):
    if not shutil.which("docker"):
        pytest.skip("Docker executable unavailable")
    try:
        available = docker("info", "--format", "{{.ServerVersion}}", timeout=8)
    except (subprocess.TimeoutExpired, OSError):
        pytest.skip("Docker daemon unavailable")
    if available.returncode:
        pytest.skip("Docker daemon unavailable: " + available.stderr.strip()[:200])
    name = "droidfish-qa-" + uuid.uuid4().hex[:12]
    tag = name + ":test"
    config = json.loads((ROOT / "chess-uci-server/example_config.json").read_text())
    config.update(host="0.0.0.0", enable_upnp=False, enable_mdns=False,
                  enable_single_port=True, enable_tls=False, auth_method="none",
                  relay_server_url="", enable_trusted_sources=False, base_port=9998,
                  default_engine="Stockfish", engines={"Stockfish": {"path": "/usr/games/stockfish", "port": 9998}},
                  custom_variables={"Hash": "16", "Threads": "1"})
    path = tmp_path / "config.json"
    path.write_text(json.dumps(config))
    client = None
    try:
        built = docker("build", "-f", str(ROOT / "chess-uci-server/deploy/linux/Dockerfile"), "-t", tag,
                       str(ROOT / "chess-uci-server"), timeout=360)
        assert built.returncode == 0, built.stdout[-2000:] + built.stderr[-4000:]
        started = docker("run", "-d", "--name", name, "--cpus=1", "--memory=512m",
                         "-p", "127.0.0.1::9998", "-v", str(path) + ":/app/config.json:ro", tag)
        assert started.returncode == 0, started.stderr
        port = int(docker("port", name, "9998/tcp").stdout.strip().rsplit(":", 1)[1])
        deadline = time.monotonic() + 40
        while time.monotonic() < deadline:
            try:
                r, w = await asyncio.open_connection("127.0.0.1", port)
                client = Client(r, w)
                break
            except OSError:
                await asyncio.sleep(.1)
        assert client is not None, docker("logs", name).stdout
        await client.send("uci")
        await client.expect("uciok")
        await client.ready()
        move = await client.move(depth=2)
        assert len(move) in (4, 5)
    finally:
        if client:
            await client.close()
        docker("rm", "-f", "-v", name)
        docker("image", "rm", tag)
