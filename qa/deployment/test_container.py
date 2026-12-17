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


def require_docker():
    if not shutil.which("docker"):
        pytest.skip("Docker executable unavailable")
    try:
        available = docker("info", "--format", "{{.ServerVersion}}", timeout=8)
    except (subprocess.TimeoutExpired, OSError):
        pytest.skip("Docker daemon unavailable")
    if available.returncode:
        pytest.skip("Docker daemon unavailable: " + available.stderr.strip()[:200])


async def connect_when_ready(port, seconds):
    """Return a Client once the server completes the UCI handshake.

    Docker's port proxy accepts a connection before the server inside the
    container listens and then drops it, so a successful TCP connect is not
    readiness. Returns (client or None, last error)."""
    deadline = time.monotonic() + seconds
    last_error = None
    while time.monotonic() < deadline:
        candidate = None
        try:
            r, w = await asyncio.open_connection("127.0.0.1", port)
            candidate = Client(r, w)
            await candidate.send("uci")
            await candidate.expect("uciok")
            return candidate, None
        except (OSError, EOFError, asyncio.TimeoutError) as e:
            last_error = e
            if candidate:
                await candidate.close()
            await asyncio.sleep(.5)
    return None, last_error


@pytest.mark.asyncio
async def test_fresh_container_real_engine_search(tmp_path):
    require_docker()
    name = "droidfish-qa-" + uuid.uuid4().hex[:12]
    tag = name + ":test"
    config = json.loads((ROOT / "chess-uci-server/example_config.json").read_text())
    config.update(host="0.0.0.0", enable_upnp=False, enable_mdns=False, enable_tailscale=False,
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
        client, error = await connect_when_ready(port, 60)
        if client is None:
            logs = docker("logs", name)
            pytest.fail(f"server never completed the UCI handshake: {error!r}\n"
                        + logs.stdout[-3000:] + logs.stderr[-3000:])
        await client.ready()
        move = await client.move(depth=2)
        assert len(move) in (4, 5)
    finally:
        if client:
            await client.close()
        docker("rm", "-f", "-v", name)
        docker("image", "rm", tag)


@pytest.mark.asyncio
@pytest.mark.timeout(540)
async def test_compose_restart_and_recreation_preserve_config_and_data(tmp_path):
    """Exercise the documented Compose service with isolated ports, volume and config."""
    require_docker()
    version = docker("compose", "version")
    if version.returncode:
        pytest.skip("Docker Compose plugin unavailable")
    source = ROOT / "chess-uci-server/deploy/linux/docker-compose.yml"
    resolved = docker("compose", "-f", str(source), "config", "--format", "json")
    assert resolved.returncode == 0, resolved.stderr
    documented = json.loads(resolved.stdout)
    service = documented["services"]["chess-uci-server"]
    assert service["restart"] == "unless-stopped"
    assert any(v["target"] == "/app/data" and v["type"] == "volume" for v in service["volumes"])
    name = "droidfish-compose-qa-" + uuid.uuid4().hex[:12]
    config = json.loads((ROOT / "chess-uci-server/example_config.json").read_text())
    config.update(host="0.0.0.0", enable_upnp=False, enable_mdns=False, enable_tailscale=False,
                  enable_trusted_sources=False, enable_single_port=True, enable_tls=False,
                  auth_method="none", relay_server_url="", base_port=9998,
                  default_engine="Stockfish", engines={"Stockfish": {"path": "/usr/games/stockfish", "port": 9998}},
                  base_log_dir="/app/data", connection_file_path="/app/data/connection.chessuci",
                  custom_variables={"Hash": "16", "Threads": "1"})
    config_path = tmp_path / "config.json"
    config_path.write_text(json.dumps(config))
    service.pop("container_name", None)
    service["image"] = name + ":test"
    service["ports"] = [dict(target=9998, published="0", host_ip="127.0.0.1", protocol="tcp")]
    service["volumes"].append(dict(type="bind", source=str(config_path), target="/app/config.json", read_only=True))
    service.update(cpus=1, mem_limit="512m")
    manifest = tmp_path / "compose.json"
    manifest.write_text(json.dumps(dict(services={"chess-uci-server": service},
                                        volumes={"chess-data": {"name": name + "-data"}})))

    def compose(*args, timeout=40):
        return docker("compose", "-p", name, "-f", str(manifest), *args, timeout=timeout)

    async def search():
        result = compose("port", "chess-uci-server", "9998")
        assert result.returncode == 0, result.stderr
        port = int(result.stdout.strip().rsplit(":", 1)[1])
        client, error = await connect_when_ready(port, 60)
        if client is None:
            logs = compose("logs", "--no-color")
            pytest.fail(f"Compose server never completed UCI handshake: {error!r}\n" + logs.stdout[-4000:])
        try:
            await client.ready()
            assert len(await client.move(depth=2)) in (4, 5)
        finally:
            await client.close()

    def retained_state():
        # Only synthetic inputs; no host credentials, live services or volumes.
        check = compose("exec", "-T", "chess-uci-server", "python", "-c",
                        "import json,pathlib; "
                        "assert pathlib.Path('/app/data/qa-marker').read_text() == 'retained'; "
                        "c=json.loads(pathlib.Path('/app/config.json').read_text()); "
                        "assert c['custom_variables'] == {'Hash':'16','Threads':'1'}; "
                        "assert c['engines']['Stockfish']['path'] == '/usr/games/stockfish'")
        assert check.returncode == 0, check.stderr

    try:
        started = compose("up", "-d", "--build", "chess-uci-server", timeout=360)
        assert started.returncode == 0, started.stdout[-2000:] + started.stderr[-4000:]
        await search()
        marker = compose("exec", "-T", "chess-uci-server", "python", "-c",
                         "from pathlib import Path; Path('/app/data/qa-marker').write_text('retained')")
        assert marker.returncode == 0, marker.stderr
        restarted = compose("restart", "chess-uci-server")
        assert restarted.returncode == 0, restarted.stderr
        retained_state()
        await search()
        stopped = compose("down")  # Retain the uniquely named data volume.
        assert stopped.returncode == 0, stopped.stderr
        recreated = compose("up", "-d", "chess-uci-server")
        assert recreated.returncode == 0, recreated.stderr
        retained_state()
        await search()
    finally:
        cleaned = compose("down", "--volumes", "--remove-orphans")
        docker("image", "rm", name + ":test")
        assert cleaned.returncode == 0, cleaned.stderr


def test_default_container_is_protected_and_keeps_its_token(tmp_path):
    """Without any configuration: encrypted, with a token that survives the container."""
    require_docker()
    name = "droidfish-qa-" + uuid.uuid4().hex[:12]
    tag = name + ":test"

    def run():
        started = docker("run", "-d", "--name", name, "-v", name + ":/app/data",
                         "-e", "ADVERTISE_HOST=127.0.0.1", tag)
        assert started.returncode == 0, started.stderr
        result = {}
        for _ in range(30):
            checked = docker("exec", name, "python", "chess.py", "doctor", "--json", timeout=60)
            try:
                result = json.loads(checked.stdout)
            except ValueError:
                pass                    # Still starting
            if result.get("ok"):
                break
            time.sleep(1)
        assert result.get("ok"), (result, docker("logs", name).stderr[-3000:])
        return json.loads(docker("exec", name, "cat", "config.json").stdout)

    try:
        built = docker("build", "-f", str(ROOT / "chess-uci-server/deploy/linux/Dockerfile"), "-t", tag,
                       str(ROOT / "chess-uci-server"), timeout=360)
        assert built.returncode == 0, built.stdout[-2000:] + built.stderr[-4000:]
        first = run()
        assert first["enable_tls"] and first["auth_method"] == "token"
        assert len(first["auth_token"]) >= 32 and not first["enable_upnp"]
        docker("rm", "-f", name)
        assert run() == first
    finally:
        docker("rm", "-f", "-v", name)
        docker("volume", "rm", name)
        docker("image", "rm", tag)
