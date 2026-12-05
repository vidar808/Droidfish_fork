"""Loopback-only actual server/relay with bounded real Stockfish children."""
import asyncio
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import secrets
import shutil
import ssl
import subprocess
import uuid

ROOT = Path(__file__).resolve().parents[2]


def load_module(path):
    spec = importlib.util.spec_from_file_location("qa_" + uuid.uuid4().hex, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def stockfish_path():
    value = os.environ.get("QA_STOCKFISH") or shutil.which("stockfish") or "/usr/games/stockfish"
    p = Path(value)
    if not p.is_file() or not os.access(p, os.X_OK):
        raise FileNotFoundError("real Stockfish required: set QA_STOCKFISH to its executable")
    return str(p.resolve())


async def until(predicate, timeout=5):
    async with asyncio.timeout(timeout):
        while not predicate():
            await asyncio.sleep(.02)


class Client:
    def __init__(self, reader, writer):
        self.reader, self.writer = reader, writer
        self.lines = []

    async def line(self):
        data = await asyncio.wait_for(self.reader.readline(), 8)
        if not data:
            raise EOFError("remote peer closed")
        value = data.decode().strip()
        self.lines.append(value)
        return value

    async def send(self, value):
        self.writer.write((value + "\n").encode())
        await self.writer.drain()

    async def expect(self, prefix):
        async with asyncio.timeout(10):
            while True:
                line = await self.line()
                if line.startswith(prefix):
                    return line

    async def ready(self):
        await self.send("isready")
        await self.expect("readyok")

    async def move(self, history="", depth=4):
        await self.send("position startpos" + (" moves " + history if history else ""))
        await self.send(f"go depth {depth}")
        return (await self.expect("bestmove ")).split()[1]

    async def close(self):
        self.writer.close()
        try:
            await asyncio.wait_for(self.writer.wait_closed(), 2)
        except (OSError, asyncio.TimeoutError):
            pass


class Stack:
    def __init__(self, directory, limit=4, keepalive=10):
        self.directory = Path(directory)
        self.engine = stockfish_path()
        self.server = load_module(ROOT / "chess-uci-server/chess.py")
        self.relay = load_module(ROOT / "chess-uci-server/relay_server.py")
        self.token = secrets.token_hex(16)
        self.session = secrets.token_hex(12)
        self.listeners, self.tasks, self.clients, self.pids = [], set(), [], set()
        self.config = dict(host="127.0.0.1", engines={"Stockfish": {"path": self.engine, "port": 0}},
                           max_connections=limit, trusted_sources=["127.0.0.1"], trusted_subnets=[],
                           enable_trusted_sources=True, enable_auto_trust=False,
                           auth_method="token", auth_token=self.token, psk_key="",
                           enable_uci_log=False, detailed_log_verbosity=False,
                           session_keepalive_timeout=keepalive, info_throttle_ms=10,
                           inactivity_timeout=30, heartbeat_time=3,
                           custom_variables={"Threads": "1", "Hash": "16"},
                           default_engine="Stockfish")

    def track(self, callback):
        async def handler(r, w):
            task = asyncio.current_task()
            self.tasks.add(task)
            try:
                await callback(r, w)
            finally:
                self.tasks.discard(task)
                w.close()
        return handler

    async def listen(self, callback, context=None):
        server = await asyncio.start_server(self.track(callback), "127.0.0.1", 0, ssl=context)
        self.listeners.append(server)
        return server.sockets[0].getsockname()[1]

    async def start(self):
        self.directory.mkdir(parents=True, exist_ok=True)
        self.cert, self.key = self.directory / "cert.pem", self.directory / "key.pem"
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes",
                        "-keyout", str(self.key), "-out", str(self.cert), "-days", "1",
                        "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost,IP:127.0.0.1"],
                       check=True, capture_output=True, timeout=15)
        der = ssl.PEM_cert_to_DER_cert(self.cert.read_text())
        self.fingerprint = ":".join(f"{v:02x}" for v in hashlib.sha256(der).digest())
        self.context = self.server.create_ssl_context(dict(enable_tls=True,
                    tls_cert_path=str(self.cert), tls_key_path=str(self.key)))
        self.server._init_from_config(self.config)
        self.server.build_engine_registry(self.config)
        original = self.server.SessionManager._spawn

        async def record_spawn(path):
            proc = await original(path)
            self.pids.add(proc.pid)
            return proc

        self.server.session_manager._spawn = record_spawn

        async def mux(r, w):
            await self.server.multiplex_handler(r, w, self.config, self.server.NoopFirewall())

        self.tcp_port = await self.listen(mux)
        self.tls_port = await self.listen(mux, self.context)
        self.relay_port = await self.listen(self.relay.handle_connection)
        self.relay_task = asyncio.create_task(self.server.relay_listener(
            "_multiplex", "", "", self.config, self.server.NoopFirewall(),
            "127.0.0.1", self.relay_port, self.session, self.context))
        await until(lambda: self.session in self.relay.sessions)

        async def silent(r, w):
            await r.read()

        self.silent_port = await self.listen(silent)
        return self

    def client_context(self):
        return ssl.create_default_context(cafile=str(self.cert))

    async def connect(self, tls=False, relay=False, token=None, authenticate=True):
        context = self.client_context()
        reader, writer = await asyncio.wait_for(asyncio.open_connection(
            "127.0.0.1", self.relay_port if relay else (self.tls_port if tls else self.tcp_port),
            ssl=context if tls and not relay else None), 5)
        c = Client(reader, writer)
        self.clients.append(c)
        if relay:
            await c.send(f"SESSION {self.session} client")
            assert await c.line() == "CONNECTED"
            assert await c.line() == "TLS_READY"
            await writer.start_tls(context, server_hostname="localhost", ssl_handshake_timeout=5)
        assert (await c.line()).startswith("AUTH_REQUIRED")
        if not authenticate:
            return c
        await c.send("AUTH " + (self.token if token is None else token))
        response = await c.line()
        if response != "AUTH_OK":
            return c
        await c.send("ENGINE_LIST")
        await c.expect("ENGINES_END")
        await c.send("SELECT_ENGINE Stockfish")
        await c.expect("uciok")
        await c.ready()
        return c

    def android_config(self):
        return dict(host="10.0.2.2", tcpPort=self.tcp_port, tlsPort=self.tls_port,
                    relayPort=self.relay_port, relaySession=self.session,
                    token=self.token, fingerprint=self.fingerprint,
                    silentPort=self.silent_port)

    async def close(self):
        for listener in self.listeners:
            listener.close()
        if hasattr(self, "relay_task"):
            self.relay_task.cancel()
            await asyncio.gather(self.relay_task, return_exceptions=True)
        for client in self.clients:
            await client.close()
        for task in list(self.tasks):
            task.cancel()
        await asyncio.gather(*list(self.tasks), return_exceptions=True)
        # Python 3.12 waits for active connections as well as the listening
        # socket. Settle clients/handlers before awaiting server closure.
        for listener in self.listeners:
            await asyncio.wait_for(listener.wait_closed(), 3)
        await asyncio.wait_for(self.server.session_manager.shutdown_all(), 12)
        assert self.server.active_engine_clients == 0
        assert not self.tasks
        assert all(not Path(f"/proc/{pid}").exists() for pid in self.pids), "engine process leaked"
        if os.environ.get("QA_RESULTS"):
            executable = stockfish_path()
            with open(executable, "rb") as source:
                digest = hashlib.file_digest(source, "sha256").hexdigest()
            evidence = dict(executable=executable, sha256=digest,
                identities=sorted({line[8:] for client in self.clients for line in client.lines
                                   if line.startswith("id name ")}),
                owned_engine_pids=sorted(self.pids), cleanup_verified=True)
            with (Path(os.environ["QA_RESULTS"]) / "remote-engine.receipts.jsonl").open("a") as output:
                output.write(json.dumps(evidence) + "\n")
