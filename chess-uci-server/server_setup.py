"""Guided setup and checks: the commands of chess.py, such as up and doctor.

up      writes the configuration if there is none, finds or downloads an
        engine, starts the server in the background, runs the checks of
        "doctor" and shows the pairing QR code
doctor  connects to the server over every route the way the app does, plays a
        move, and says how to fix what does not work

With --yes nothing is asked, and with --json stdout holds only the result, so
that scripts and agents can use both. The exit code is 0 if a client can
connect, else 1.
"""

import base64
import contextlib
import hashlib
import json
import os
import platform
import re
import shutil
import socket
import ssl
import subprocess
import sys
import tarfile
import tempfile
import threading
import time
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor

import chess

IS_WINDOWS = platform.system() == "Windows"
STARTUP_LOG = "startup.log"
START_TIMEOUT = 60          # Asking the router for a port can take a while
PROBE_TIMEOUT = 10
WAIT_FOR_APP_SECONDS = 600
STOCKFISH_RELEASE = "https://api.github.com/repos/official-stockfish/Stockfish/releases/latest"
TAILSCALE_INSTALL = {
    "Windows": "winget install Tailscale.Tailscale",
    "Darwin": "brew install --cask tailscale",
}.get(platform.system(), "curl -fsSL https://tailscale.com/install.sh | sh")

FIREWALL_RULE = "Chess UCI Server"

OK, WARN, FAIL, INFO = "ok", "warn", "fail", "info"


def python_program():
    """python.exe, also when this runs in pythonw.exe. The server must always
    run in the same program, because Windows Firewall rules are for a program."""
    folder, name = os.path.split(sys.executable)
    if name.lower() == "pythonw.exe":
        return os.path.join(folder, "python.exe")
    return sys.executable


class Check:
    """One result.

    fix says what to do. action is the same for a program, if it can be done
    for the user: {"label": text for a button} with "commands" (lists of
    arguments for chess.py), "program" (a command line to run) or "url" (a
    page to open). Both "program" and "commands" mean one after the other.
    """

    def __init__(self, name, status, message, fix="", action=None, route=None):
        self.name, self.status, self.message = name, status, message
        self.fix, self.action, self.route = fix, action, route

    def show(self):
        marker = {OK: "[ ok ]", WARN: "[warn]", FAIL: "[FAIL]", INFO: "[ -- ]"}[self.status]
        print(f"  {marker} {self.name + ':':<13}{self.message}")
        if self.fix:
            print(f"         {'':<13}-> {self.fix}")

    def as_dict(self):
        result = {"name": self.name, "status": self.status, "message": self.message}
        if self.fix:
            result["fix"] = self.fix
        if self.action:
            result["action"] = self.action
        if self.route:
            result["route"] = self.route
        return result


def up_action(label, *options):
    return {"label": label, "commands": [["up", *options]]}


class SetupError(Exception):
    """Setup cannot continue. The message says why and what to do."""


# ---------------------------------------------------------------------------
# Asking the user
# ---------------------------------------------------------------------------


class Console:
    """Questions, answered with the default if nobody is there to answer."""

    def __init__(self, interactive):
        self.interactive = interactive

    def ask(self, prompt, default):
        if not self.interactive:
            return default
        try:
            return input(f"  {prompt} [{default}]: ").strip() or default
        except EOFError:
            print()
            self.interactive = False
            return default

    def confirm(self, question):
        """Yes by default, so ask only about recommended steps."""
        return self.ask(f"{question} (y/n)", "y").lower().startswith("y")


# ---------------------------------------------------------------------------
# Engines
# ---------------------------------------------------------------------------


def probe_engine(path, timeout=20):
    """Start an engine and let it find a move. Returns (works, description)."""
    try:
        process = subprocess.Popen(
            [path], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, text=True, errors="replace",
            cwd=os.path.dirname(os.path.abspath(path)),
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    except OSError as e:
        return False, f"cannot be started ({e.strerror or e})"
    killer = threading.Timer(timeout, process.kill)
    killer.start()
    name, last = "", ""
    try:
        for command in ("uci", "isready", "position startpos", "go movetime 100"):
            process.stdin.write(command + "\n")
            process.stdin.flush()
        for line in process.stdout:
            line = line.strip()
            last = line or last
            if line.startswith("id name "):
                name = line[8:]
            elif line.startswith("bestmove "):
                return True, name or "engine"
    except OSError:
        pass  # It exited; the last line may say why
    finally:
        timed_out = not killer.is_alive()
        killer.cancel()
        process.kill()
        process.wait()
        for stream in (process.stdin, process.stdout):
            with contextlib.suppress(OSError):
                stream.close()
    if timed_out:
        return False, f"did not answer within {timeout} seconds"
    return False, "stopped without playing a move" + (f": {last[:100]}" if last else "")


def stockfish_asset_name():
    """Name of the official Stockfish download for this machine, or None."""
    machine = platform.machine().lower()
    arch = {"amd64": "x86-64", "x86_64": "x86-64",
            "aarch64": "arm64", "arm64": "arm64"}.get(machine)
    system = platform.system()
    if system == "Darwin":
        return "stockfish-macos-universal.tar.gz"
    if arch and system == "Windows":
        return f"stockfish-windows-{arch}-universal.zip"
    if arch and system == "Linux":
        return f"stockfish-linux-{arch}-universal.tar.gz"
    return None


def extract_stockfish(archive, target):
    """Write the program in an official archive (its largest file) to target."""
    if archive.endswith(".zip"):
        with zipfile.ZipFile(archive) as package:
            entry = max(package.infolist(), key=lambda item: item.file_size)
            with package.open(entry) as source, open(target, "wb") as output:
                shutil.copyfileobj(source, output)
    else:
        with tarfile.open(archive) as package:
            entry = max((m for m in package.getmembers() if m.isfile()),
                        key=lambda item: item.size)
            with package.extractfile(entry) as source, open(target, "wb") as output:
                shutil.copyfileobj(source, output)
    os.chmod(target, 0o755)


def download_stockfish(directory):
    """Install the latest official Stockfish in directory. Returns its path."""
    wanted = stockfish_asset_name()
    if wanted is None:
        raise SetupError("There is no Stockfish download for this kind of computer.")
    headers = {"User-Agent": "chess-uci-server"}
    archive = None
    try:
        with urllib.request.urlopen(
                urllib.request.Request(STOCKFISH_RELEASE, headers=headers), timeout=30) as reply:
            assets = json.load(reply).get("assets", [])
        asset = next((a for a in assets if a.get("name") == wanted), None)
        if asset is None:
            raise SetupError(f"The latest Stockfish release has no file {wanted}.")
        kind, _, expected = (asset.get("digest") or "").partition(":")
        if kind != "sha256" or not expected:
            raise SetupError("The Stockfish release has no checksum to verify the download.")

        os.makedirs(directory, exist_ok=True)
        print(f"  Downloading {wanted} ({asset.get('size', 0) // 10**6} MB)...", flush=True)
        # In the engines directory, so that the final move is atomic
        suffix = ".zip" if wanted.endswith(".zip") else ".tar.gz"
        fd, archive = tempfile.mkstemp(prefix=".download-", suffix=suffix, dir=directory)
        digest = hashlib.sha256()
        with os.fdopen(fd, "wb") as output, urllib.request.urlopen(
                urllib.request.Request(asset["browser_download_url"], headers=headers),
                timeout=60) as reply:
            for block in iter(lambda: reply.read(1 << 20), b""):
                digest.update(block)
                output.write(block)
        if digest.hexdigest() != expected:
            raise SetupError("The Stockfish download is damaged (wrong checksum). Try again.")

        target = os.path.join(directory, "Stockfish.exe" if IS_WINDOWS else "Stockfish")
        extract_stockfish(archive, archive + ".program")
        os.replace(archive + ".program", target)
    except (OSError, ValueError, tarfile.TarError, zipfile.BadZipFile) as e:
        raise SetupError(f"Stockfish could not be downloaded: {e}") from e
    finally:
        for leftover in (archive, archive and archive + ".program"):
            if leftover and os.path.exists(leftover):
                os.unlink(leftover)
    return os.path.abspath(target)


def ensure_engine(cfg, console):
    """Make sure there is something to serve, downloading it if necessary."""
    chess.build_engine_registry(cfg)
    if chess.ALL_ENGINES:
        return
    directory = cfg.get("engine_directory") or "engines"
    if console.confirm("No chess engine found. Download the latest Stockfish from its "
                       "official GitHub page?"):
        path = download_stockfish(directory)
        works, description = probe_engine(path)
        if not works:
            raise SetupError(f"The downloaded Stockfish {description}. "
                             f"Put another UCI engine in {os.path.abspath(directory)}.")
        print(f"  Installed {description} in {os.path.abspath(directory)}")
        if not cfg.get("engine_directory"):
            cfg["engine_directory"] = directory
            chess.write_config(cfg)
        chess.build_engine_registry(cfg)
    if not chess.ALL_ENGINES:
        chess.report_no_engines(cfg)
        raise SetupError("The server needs at least one engine.")


# ---------------------------------------------------------------------------
# Connecting like the app
# ---------------------------------------------------------------------------


class ProbeError(Exception):
    """The connection failed. kind: refused, timeout, relay, tls, access, auth
    or engine."""

    def __init__(self, kind, message):
        super().__init__(message)
        self.kind = kind


def _read_line(sock):
    """One line, read bytewise: TLS may start directly after it."""
    line = b""
    while not line.endswith(b"\n"):
        byte = sock.recv(1)
        if not byte:
            return None if not line else line.decode(errors="replace").strip()
        line += byte
        if len(line) > 65536:
            raise ProbeError("engine", "sent something that is not a chess server's answer")
    return line.decode(errors="replace").strip()


def _read_until(sock, wanted, deadline):
    """Skip lines until one starts with wanted, and return it."""
    while time.monotonic() < deadline:
        line = _read_line(sock)
        if line is None:
            raise ProbeError("engine", "the server closed the connection; it may have "
                                       "reached max_connections, or the engine crashed")
        if line.startswith(wanted):
            return line
    raise ProbeError("engine", "the engine did not answer in time")


def probe_server(host, port, cfg, engines, relay_session=None, timeout=PROBE_TIMEOUT):
    """Connect to the server as the app would and get a move from the first of
    these engines that it offers.

    Returns the names of all engines it offers (None if it has a port for each).
    Raises ProbeError with the step that failed and the reason.
    """
    try:
        sock = socket.create_connection((host, port), timeout=timeout)
    except socket.timeout:
        raise ProbeError("timeout", "no answer") from None
    except ConnectionRefusedError:
        raise ProbeError("refused", "nothing is listening there") from None
    except OSError as e:
        raise ProbeError("timeout", f"not reachable ({e.strerror or e})") from None
    try:
        return _probe_connected(sock, cfg, engines, relay_session,
                                time.monotonic() + 3 * timeout)
    except socket.timeout:
        raise ProbeError("timeout", "connected, but the server did not answer") from None
    except OSError as e:
        raise ProbeError("access", f"the connection was closed ({e.strerror or e})") from None
    finally:
        sock.close()


def _probe_connected(sock, cfg, engines, relay_session, deadline):
    if relay_session:
        sock.sendall(f"SESSION {relay_session} client\n".encode())
        answer = _read_line(sock)
        if answer == "ERROR unknown session":
            raise ProbeError("relay", "the relay runs, but this server is not registered there")
        if answer != "CONNECTED":
            raise ProbeError("relay", f"the relay answered: {answer or 'nothing'}")

    use_tls = chess.tls_is_usable(cfg)
    if use_tls:
        if relay_session and _read_line(sock) != "TLS_READY":
            raise ProbeError("tls", "the server did not start encryption over the relay")
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        context.check_hostname = False
        context.verify_mode = ssl.CERT_NONE   # Self-signed; pinned below, as in the app
        try:
            sock = context.wrap_socket(sock)
        except ssl.SSLError as e:
            raise ProbeError("tls", f"encryption failed ({e.reason or e}); the server "
                                    "may run with older settings") from None
        seen = hashlib.sha256(sock.getpeercert(binary_form=True)).hexdigest()
        expected = chess.get_cert_fingerprint(cfg["tls_cert_path"])
        if seen != "".join(c for c in expected.lower() if c in "0123456789abcdef"):
            raise ProbeError("tls", "another certificate than the one in config.json "
                                    "is used; is this a different server?")
    with sock:
        credentials = chess.auth_credentials(cfg)
        single_port = cfg.get("enable_single_port", False)
        if credentials:
            line = _read_line(sock)
            if line is None:
                raise ProbeError("access", "the server does not accept this address")
            if not line.startswith("AUTH_REQUIRED"):
                raise ProbeError("auth", "the server did not ask for the token; "
                                         "it may run with older settings")
            kind, secret = next(iter(credentials.items()))
            sock.sendall(f"{'AUTH' if kind == 'token' else 'PSK_AUTH'} {secret}\n".encode())
            if _read_line(sock) != "AUTH_OK":
                raise ProbeError("auth", "the server refused the token in config.json; "
                                         "it may run with older settings")
        offered = None
        if single_port:
            sock.sendall(b"ENGINE_LIST\n")
            offered = []
            while True:
                line = _read_until(sock, "ENGINE", deadline)
                if line == "ENGINES_END":
                    break
                offered.append(line[len("ENGINE "):])
            engine = next((name for name in engines if name in offered), None)
            if engine is None:
                raise ProbeError("engine", "the server offers none of the working engines")
            sock.sendall(f"SELECT_ENGINE {engine}\n".encode())
            if _read_line(sock) != "ENGINE_SELECTED":
                raise ProbeError("engine", f"the server did not select {engine}")
        _read_until(sock, "uciok", deadline)   # The server itself sends "uci"
        sock.sendall(b"position startpos\ngo movetime 50\n")
        _read_until(sock, "bestmove ", deadline)
        return offered


# ---------------------------------------------------------------------------
# Checks
# ---------------------------------------------------------------------------


def local_address(cfg):
    """An address for reaching the server from this machine."""
    host = cfg.get("host", "0.0.0.0")
    return "127.0.0.1" if host in ("", "0.0.0.0", "::") else host


def server_port(cfg):
    if cfg.get("enable_single_port", False):
        return cfg.get("base_port", 9998)
    return next(iter(chess.ALL_ENGINES.values()))["port"]


def running_record(cfg):
    """PID record of the running server, or None."""
    record = chess.read_pid_record(cfg.get("pid_file", "chess-uci-server.pid"))
    return record if record and chess.record_is_running(record) else None


def is_listening(cfg, record):
    """True if the server with this PID record accepts connections already."""
    ports = record.get("ports") or {}
    port = (ports.get("base_port") if cfg.get("enable_single_port") else
            next(iter(ports.get("engines", {}).values()), None))
    if not port:
        return False
    try:
        socket.create_connection((local_address(cfg), port), 2).close()
        return True
    except OSError:
        return False


def as_admin(command):
    """The command with the rights to change the system."""
    if IS_WINDOWS or os.geteuid() == 0:
        return command
    return ["sudo"] + command


def check_engines(cfg):
    """Returns the checks and the names of the working engines, default first."""
    engines = chess.ALL_ENGINES
    with ThreadPoolExecutor(max_workers=4) as pool:
        results = list(pool.map(lambda item: (item[0], item[1]["path"],
                                              probe_engine(item[1]["path"])), engines.items()))
    names = sorted((name for name, _, (works, _) in results if works),
                   key=lambda name: name != cfg.get("default_engine"))
    working = [f"{name} ({about})" if name.lower() not in about.lower() else about
               for name, _, (works, about) in results if works]
    checks = []
    if working:
        checks.append(Check("Engine", OK, ", ".join(working)))
    for name, path, (works, problem) in results:
        if not works:
            # One broken engine does not stop clients from using the others
            checks.append(Check("Engine", WARN if working else FAIL, f"{name} {problem}",
                                f"check that {path} is a UCI engine for this computer"))
    return checks, names


def check_access(cfg):
    problems = chess.access_problems(cfg)
    if problems:
        return Check("Access", FAIL, " ".join(problems),
                     chess.command_line("up --connect lan"),
                     up_action("Make it safe", "--connect", "lan"))
    mode = chess.current_connect_mode(cfg)
    notes = []
    if not chess.auth_credentials(cfg):
        notes.append("no access token is needed")
    if not chess.tls_is_usable(cfg):
        notes.append("the connection is not encrypted")
    message = chess.CONNECT_MODES[mode]
    if chess.private_network_kind() == "container" and mode != "relay":
        message = "Everyone who can reach the published port"
    if notes:
        return Check("Access", WARN, f"{message}, but {' and '.join(notes)}",
                     f"{chess.command_line('up --connect ' + mode)}, then pair the app again"
                     if mode != "relay" else "turn on enable_tls and set auth_token",
                     up_action("Protect", "--connect", mode) if mode != "relay" else None)
    return Check("Access", OK, f"{message}. Encrypted, with an access token")


def check_certificate(cfg):
    if not cfg.get("enable_tls") or chess.tls_is_usable(cfg):
        return None
    return Check("Encryption", FAIL, "TLS is on, but its certificate cannot be loaded",
                 "correct tls_cert_path and tls_key_path in config.json, or clear both "
                 f"and run {chess.command_line('up --connect lan')}")


def probe_check(name, host, port, cfg, engines, relay_session=None, note=""):
    """Check one route."""
    route = {"host": host, "port": port, "works": True}
    where = f"{host}:{port}"
    try:
        offered = probe_server(host, port, cfg, engines, relay_session)
    except ProbeError as e:
        route["works"] = False
        return Check(name, FAIL, f"{where}: {e}", route=route)
    check = Check(name, OK, f"{where} works" + (f" ({note})" if note else ""), route=route)
    check.offered = offered
    return check


def tailscale_state():
    """"missing", "unreachable" (no daemon), or the BackendState of Tailscale."""
    cli = chess.find_tailscale_cli()
    if not cli:
        return "missing"
    try:
        result = subprocess.run([cli, "status", "--json"], capture_output=True,
                                text=True, timeout=10)
        return json.loads(result.stdout).get("BackendState") or "unreachable"
    except (OSError, subprocess.SubprocessError, ValueError):
        return "unreachable"


def check_tailscale(cfg, port, engines):
    if not cfg.get("enable_tailscale", True):
        return None
    # Needed for this mode, else only a way to connect from outside
    required = chess.current_connect_mode(cfg) == "tailscale"
    problem = FAIL if required else INFO
    purpose = "" if required else "; it would let you connect when you are away from home"
    state = tailscale_state()
    if state == "missing" and chess.private_network_kind() == "container":
        # The daemon runs outside, and all clients seem to come from Docker
        return Check("Tailscale", problem, "not available in the container" + purpose,
                     "install it on the computer the container runs on, set ADVERTISE_HOST "
                     "to its Tailscale address" + (" and CONNECT=lan" if required else ""))
    if state == "missing":
        return Check("Tailscale", problem, f"not installed{purpose}",
                     f"{TAILSCALE_INSTALL}   then run {chess.command_line('up')} again",
                     {"label": "Get Tailscale", "url": "https://tailscale.com/download"})
    if state != "Running":
        cli = chess.find_tailscale_cli()
        command = as_admin([cli, "up"])
        if state == "unreachable" and not IS_WINDOWS:
            return Check("Tailscale", WARN if not required else FAIL,
                         "installed, but its service does not run",
                         "sudo systemctl enable --now tailscaled"
                         if shutil.which("systemctl") else "start the Tailscale app")
        return Check("Tailscale", WARN if not required else FAIL,
                     "installed, but not connected", " ".join(command),
                     {"label": "Connect", "program": command})
    host = chess.tailscale_advertised_host(cfg)
    if not host:
        return Check("Tailscale", problem, "connected, but it has no address")
    return probe_check("Tailscale", host, port, cfg, engines,
                       note="from anywhere, if the phone has Tailscale on")


def check_lan(cfg, port, engines):
    if chess.current_connect_mode(cfg) == "tailscale":
        return None
    if cfg.get("advertise_host"):
        return probe_check("Network", cfg["advertise_host"], port, cfg, engines)
    kind = chess.private_network_kind()
    if kind:
        away = chess.tailscale_advertised_host(cfg)
        fix = ("run the server on Windows itself: deploy\\windows\\install.bat"
               if kind == "WSL" else
               "set ADVERTISE_HOST for the container to the address of the computer it "
               "runs on, and publish the port")
        if not away and kind == "WSL":
            fix += ", or use Tailscale"
        return Check("Network", INFO if away else WARN,
                     f"this is {'a ' if kind == 'container' else ''}{kind}, so phones cannot reach its address {chess.get_local_ip()}"
                     + (" directly; they connect through Tailscale" if away else ""), fix)
    address = chess.get_local_ip()
    if address == "127.0.0.1":
        return Check("Network", WARN, "this computer is not connected to a network")
    return probe_check("Network", address, port, cfg, engines, note="tested from this computer")


def check_firewall(cfg, port):
    """Look for a firewall that may stop other devices. Our own connections to
    this computer pass it, so the route checks cannot notice one."""
    if chess.current_connect_mode(cfg) == "relay" or chess.private_network_kind():
        return None
    if IS_WINDOWS:
        return _check_windows_firewall(port)
    if not sys.platform.startswith("linux"):
        return None
    if _ufw_enabled():
        command = as_admin(["ufw", "allow", f"{port}/tcp"])
        status = ""
        if os.geteuid() == 0:
            status = _output(["ufw", "status"])
            if any(line.startswith((f"{port}/tcp ", f"{port} ")) and "ALLOW" in line
                   for line in status.splitlines()):
                return Check("Firewall", OK, f"UFW allows port {port}")
        return Check("Firewall", WARN, f"UFW blocks port {port}" if status else
                     f"UFW is on and may block port {port} (only root can see its rules)",
                     " ".join(command), {"label": "Allow", "program": command})
    if shutil.which("firewall-cmd") and _output(["firewall-cmd", "--state"]).strip() == "running":
        if f"{port}/tcp" in _output(["firewall-cmd", "--list-ports"]).split():
            return Check("Firewall", OK, f"firewalld allows port {port}")
        rule = f"--add-port={port}/tcp"
        return Check("Firewall", WARN, f"firewalld may block port {port}",
                     f"sudo firewall-cmd --permanent {rule} && sudo firewall-cmd {rule}")
    return None


def _output(command, timeout=10):
    try:
        return subprocess.run(command, capture_output=True, text=True, errors="replace",
                              timeout=timeout).stdout or ""
    except (OSError, subprocess.SubprocessError):
        return ""


def _ufw_enabled():
    try:
        with open("/etc/ufw/ufw.conf", encoding="utf-8") as f:
            return any(line.strip().lower() == "enabled=yes" for line in f)
    except OSError:
        return False


def _listening_program():
    """The program in Windows Firewall rules, quoted for PowerShell. In a
    virtual environment the original python.exe does the listening."""
    program = python_program()
    if sys.prefix != sys.base_prefix:
        program = os.path.join(os.path.dirname(getattr(sys, "_base_executable", program)),
                               "python.exe")
    return program.replace("'", "''")


def _windows_firewall_rule(port):
    return (f"New-NetFirewallRule -DisplayName '{FIREWALL_RULE}' -Direction Inbound "
            f"-Action Allow -Protocol TCP -LocalPort {port}")


def _windows_firewall_script(port):
    """Open the port, and only this one. Blocking rules, which Windows makes
    when its question is declined, win over it and must go first."""
    return f"""
Get-NetFirewallApplicationFilter -Program '{_listening_program()}' -ErrorAction SilentlyContinue |
    Get-NetFirewallRule | Where-Object {{ $_.Direction -eq 'Inbound' -and $_.Action -eq 'Block' }} |
    Remove-NetFirewallRule
Remove-NetFirewallRule -DisplayName '{FIREWALL_RULE}' -ErrorAction SilentlyContinue
{_windows_firewall_rule(port)}
"""


def _windows_firewall_command(port):
    """Runs the script after Windows has asked for administrator rights."""
    encoded = base64.b64encode(_windows_firewall_script(port).encode("utf-16-le")).decode()
    return ["powershell", "-NoProfile", "-NonInteractive", "-Command",
            "Start-Process powershell -Verb RunAs -WindowStyle Hidden -Wait -ArgumentList "
            f"'-NoProfile', '-EncodedCommand', '{encoded}'"]


def _check_windows_firewall(port):
    """Windows asks the user when Python first listens, and remembers the
    answer as rules for python.exe. "No", or no answer, blocks."""
    program = _listening_program()
    script = f"""
$on = @(Get-NetConnectionProfile | ForEach-Object {{
    $n = "$($_.NetworkCategory)" -replace 'DomainAuthenticated', 'Domain'
    if ((Get-NetFirewallProfile -Name $n).Enabled) {{ $n }} }})
if (-not $on) {{ 'off'; exit }}
$rules = @(Get-NetFirewallApplicationFilter -Program '{program}' -ErrorAction SilentlyContinue |
    Get-NetFirewallRule) +
    @(Get-NetFirewallPortFilter -Protocol TCP | Where-Object {{ $_.LocalPort -eq '{port}' }} |
    Get-NetFirewallRule)
$rules = @($rules | Where-Object {{ $_.Enabled -eq 'True' -and $_.Direction -eq 'Inbound' -and
    ("$($_.Profile)" -eq 'Any' -or (@("$($_.Profile)" -split ', ') | Where-Object {{ $on -contains $_ }})) }})
if ($rules | Where-Object {{ $_.Action -eq 'Block' }}) {{ 'block' }}
elseif ($rules | Where-Object {{ $_.Action -eq 'Allow' }}) {{ 'allow' }}
else {{ 'none' }}
"""
    answer = _output(["powershell", "-NoProfile", "-NonInteractive", "-Command", script],
                     timeout=60).strip()
    allow = {"label": "Allow", "program": _windows_firewall_command(port)}
    if answer in ("allow", "off"):
        return Check("Firewall", OK, "Windows Firewall lets other devices connect")
    if answer == "block":
        return Check("Firewall", WARN, "Windows Firewall blocks Python",
                     "in Windows Security > Firewall > Allow an app, tick Python", allow)
    if answer == "none":
        return Check("Firewall", WARN, "Windows Firewall has no rule that lets other "
                                       "devices connect",
                     f"in PowerShell as administrator: {_windows_firewall_rule(port)}", allow)
    return None


def check_discovery(cfg):
    """Can the app find this server with its Discover button?"""
    if not cfg.get("enable_mdns") or chess.private_network_kind():
        return None
    try:
        from zeroconf import Zeroconf
    except ImportError:
        return Check("Discovery", WARN, "the app cannot find this server by itself, "
                                        "so use the QR code",
                     f"{python_program()} -m pip install zeroconf",
                     {"label": "Install", "commands": [["down"], ["up"]],
                      "program": [python_program(), "-m", "pip", "install", "zeroconf"]})
    names = ([chess.mdns_single_port_name()] if cfg.get("enable_single_port")
             else list(chess.ALL_ENGINES))
    try:
        browser = Zeroconf()
        try:
            found = browser.get_service_info(
                chess.MDNS_SERVICE_TYPE, f"{names[0]}.{chess.MDNS_SERVICE_TYPE}", timeout=4000)
        finally:
            browser.close()
    except OSError:
        found = None
    if found:
        return Check("Discovery", OK, "the app can find this server on the same network")
    return Check("Discovery", WARN, "the server does not announce itself on the network; "
                                    "pairing with the QR code still works")


def check_internet(cfg, port, engines):
    """Routes from outside for the modes that have one."""
    mode = chess.current_connect_mode(cfg)
    if mode == "relay":
        host = cfg["relay_server_url"]
        secret = cfg.get("server_secret") or ""
        name = ("_server_multiplex" if cfg.get("enable_single_port")
                else next(iter(chess.ALL_ENGINES)))
        check = probe_check("Relay", host, cfg.get("relay_server_port", 19000), cfg, engines,
                            relay_session=chess.derive_session_id(secret, name))
        if check.status == FAIL:
            check.fix = ("check that relay_server.py runs there and its port is open; "
                         "Tailscale needs no relay")
        return check
    if mode == "open":
        address = chess.get_wan_ip()
        if not address:
            return Check("Internet", WARN, "this computer's public address is unknown")
        check = probe_check("Internet", address, port, cfg, engines)
        if check.status == FAIL:
            # Many routers do not let a device inside use the public address
            check.status = WARN
            check.message += "; this cannot always be tested from inside your network"
            check.fix = (f"try it on a phone with Wi-Fi off. If it fails, forward TCP port "
                         f"{port} to this computer in your router, or use Tailscale")
        return check
    return None


def load_clients(cfg, since=0.0):
    """The last clients the server saw, oldest first."""
    try:
        with chess.while_in_use(open, chess.client_events_path(cfg)) as f:
            events = json.load(f)
        return [e for e in events if isinstance(e, dict) and e.get("time", 0) > since]
    except (OSError, ValueError, TypeError):
        return []


def describe_client(event):
    if event.get("result") == "connected":
        return f"{event.get('ip')} connected to {event.get('engine')}"
    if event.get("result") == "paired with the code":
        return f"{event.get('ip')} paired with the code"
    hint = {
        "wrong or missing token": "scan the QR code again to update the app",
        "wrong pairing code": "check the code in the app",
        "wrong pairing code; the code is used up":
            f"show a new one with {chess.command_line('pair')}",
        "address not allowed": "only the devices chosen with --connect may connect",
    }.get(event.get("result"), "")
    return f"{event.get('ip')} was refused: {event.get('result')}" + (f"; {hint}" if hint else "")


def check_clients(cfg):
    events = load_clients(cfg, time.time() - 86400)
    if not events:
        return None
    last = events[-1]
    ago = int(time.time() - last["time"])
    when = (f"{ago // 3600} h ago" if ago >= 3600 else
            f"{ago // 60} min ago" if ago >= 60 else "just now")
    return Check("Last client", OK if last.get("result") in ("connected", "paired with the code") else WARN,
                 f"{describe_client(last)} ({when})")


def run_checks(cfg):
    """Check everything that decides whether the app can connect."""
    checks, working = check_engines(cfg)
    checks += filter(None, [check_access(cfg), check_certificate(cfg)])
    record = running_record(cfg)
    if record is None:
        checks.append(Check("Server", FAIL, "not running", chess.command_line("up"),
                            up_action("Start")))
        return checks
    port = server_port(cfg)
    if not working:
        return checks
    local = probe_check("Server", local_address(cfg), port, cfg, working)
    if local.status != OK:
        local.fix = (f"restart it: {chess.command_line('down')}, then "
                     f"{chess.command_line('up')}. Its messages are in server.log")
        local.action = {"label": "Restart", "commands": [["down"], ["up"]]}
        return checks + [local]
    checks.append(Check("Server", OK, f"running on port {port} (process {record['pid']})",
                        route=local.route))
    missing = [name for name in working if local.offered is not None
               and name not in local.offered]
    if missing:
        checks.append(Check("Engine", WARN, f"the server does not offer {', '.join(missing)} yet",
                            chess.command_line("up"), up_action("Use it")))
    with ThreadPoolExecutor() as pool:
        results = [pool.submit(check, *arguments) for check, *arguments in (
            (check_lan, cfg, port, working), (check_tailscale, cfg, port, working), (check_internet, cfg, port, working),
            (check_firewall, cfg, port), (check_discovery, cfg), (check_clients, cfg))]
        checks += [result.result() for result in results if result.result() is not None]
    return checks


def usable_routes(checks):
    """Checks of the working routes for a client on another device."""
    return [c for c in checks if c.route and c.route["works"] and c.name != "Server"]


def is_healthy(checks):
    return not any(c.status == FAIL for c in checks) and bool(usable_routes(checks))


# ---------------------------------------------------------------------------
# Starting the server
# ---------------------------------------------------------------------------


def managed_by_systemd():
    """True if the installed systemd service runs this copy of the server."""
    if not shutil.which("systemctl"):
        return False
    shown = _output(["systemctl", "show", "chess-uci-server", "-p", "WorkingDirectory"])
    directory = shown.strip().partition("=")[2]
    return bool(directory) and os.path.realpath(directory) == os.path.realpath(os.getcwd())


def service_is_active():
    return managed_by_systemd() and _output(
        ["systemctl", "is-active", "chess-uci-server"]).strip() == "active"


def start_server(cfg):
    """Start the server in the background and wait until it listens."""
    process = None
    if managed_by_systemd():
        command = as_admin(["systemctl", "restart", "chess-uci-server"])
        if subprocess.run(command, stdout=sys.stderr).returncode != 0:
            raise SetupError(f"The service did not start. Run: {' '.join(command)}")
        log_hint = "journalctl -u chess-uci-server"
    else:
        options = ({"creationflags": subprocess.CREATE_NO_WINDOW |
                                     subprocess.CREATE_NEW_PROCESS_GROUP}
                   if IS_WINDOWS else {"start_new_session": True})
        with open(STARTUP_LOG, "w", encoding="utf-8") as log:
            process = subprocess.Popen(
                [python_program(), os.path.abspath(chess.program_path())],
                stdin=subprocess.DEVNULL, stdout=log, stderr=log, **options)
        log_hint = os.path.abspath(STARTUP_LOG)

    deadline = time.monotonic() + START_TIMEOUT
    while time.monotonic() < deadline:
        if process is not None and process.poll() is not None:
            raise SetupError(f"The server stopped while starting:\n{_tail(STARTUP_LOG)}")
        record = running_record(cfg)
        if record and is_listening(cfg, record):
            load_ports(cfg)
            return
        time.sleep(0.2)
    raise SetupError(f"The server did not start within {START_TIMEOUT} seconds. See {log_hint}")


def _tail(path, lines=8):
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            return "".join("    " + line for line in f.readlines()[-lines:]).rstrip()
    except OSError:
        return ""


def stop_running(cfg):
    if not chess.stop_server(cfg.get("pid_file", "chess-uci-server.pid"), missing_ok=True):
        raise SetupError("The running server could not be stopped. Stop it where it was "
                         "started, then run this again.")


# ---------------------------------------------------------------------------
# Commands
# ---------------------------------------------------------------------------


def load_ports(cfg):
    """Load cfg into the server module, with the ports of a running server."""
    chess._init_from_config(cfg)
    chess._prepare_engine_registry()


def enter_home():
    """Work in the directory that has the config: this one, or the program's."""
    if not os.path.exists("config.json"):
        os.chdir(chess.script_home())


def choose_connect_mode(console):
    print("  Who should be able to connect?")
    modes = list(chess.CONNECT_MODES)
    for number, mode in enumerate(modes, 1):
        print(f"    {number}) {chess.CONNECT_MODES[mode]}"
              + (" (recommended)" if mode == "lan" else ""))
    answer = console.ask("Choose", "1")
    return modes[int(answer) - 1] if answer in ("1", "2", "3", "4") else "lan"


def needs_restart(cfg):
    """True if the running server has other settings or engines than cfg."""
    try:
        offered = probe_server(local_address(cfg), server_port(cfg), cfg,
                               list(chess.ALL_ENGINES))
    except ProbeError as e:
        return e.kind in ("tls", "auth")
    return offered is not None and set(offered) != set(chess.ALL_ENGINES)


def prepare_config(args, console):
    """Create or change config.json as asked. Returns (config, changed)."""
    exists = os.path.exists("config.json")
    connect = args.connect
    if exists:
        cfg = chess.read_config()
        problems = chess.access_problems(cfg)
        if problems and not connect:
            print("  The current settings are not safe:")
            for problem in problems:
                print(f"    - {problem}")
            if console.confirm("Allow only this network and Tailscale, with a token and "
                               "encryption?"):
                connect = "lan"
    else:
        cfg = chess.new_config()
        connect = connect or (choose_connect_mode(console) if console.interactive else "lan")

    before = dict(cfg)
    if args.advertise is not None:
        cfg["advertise_host"] = args.advertise
    if connect:
        change_access(cfg, connect, args, console)
    if exists and cfg == before:
        return cfg, False
    chess.write_private_json(cfg, "config.json")
    print(f"  Settings saved in {os.path.abspath('config.json')}")
    errors = chess.validate_config(cfg)     # Also fills in the other defaults
    if errors:
        raise SetupError("config.json is invalid: " + "; ".join(errors))
    if exists:
        print("  Pair the app again if it was connected to this server before.")
    return cfg, True


def change_access(cfg, connect, args, console):
    """Set who can connect, after asking for what that needs."""
    relay_host = args.relay_host or cfg.get("relay_server_url", "")
    if connect == "relay" and not relay_host:
        relay_host = console.ask("Host name of your relay server", "")
        if not relay_host:
            raise SetupError("Relay mode needs --relay-host, the server on which you run "
                             "relay_server.py. Tailscale (--connect tailscale) works "
                             "without a server of your own.")
    try:
        for warning in chess.set_connect_mode(cfg, connect, relay_host, args.relay_port):
            print(f"  WARNING: {warning}")
    except (RuntimeError, OSError) as e:
        raise SetupError(f"Encryption cannot be set up, and access from the internet "
                         f"needs it: {e}") from e


def offer_fixes(checks, console):
    """Run the fixes the user agrees to. Returns True if any was run."""
    done = False
    for check in checks:
        program = (check.action or {}).get("program")
        if program and check.status in (WARN, FAIL) and console.interactive:
            if console.confirm(f"{check.name}: {check.message}. Run this now? {check.fix}"):
                subprocess.run(program, stdout=sys.stderr)
                done = True
    return done


def result_json(command, cfg, checks, **extra):
    record = running_record(cfg)
    return {
        "command": command,
        "ok": is_healthy(checks),
        "connect": chess.current_connect_mode(cfg),
        "running": record is not None,
        "pid": record["pid"] if record else None,
        "port": server_port(cfg) if chess.ALL_ENGINES else None,
        "engines": sorted(chess.ALL_ENGINES),
        "directory": os.getcwd(),
        "checks": [c.as_dict() for c in checks],
        **extra,
    }


def wait_for_app(cfg):
    """Show the app connecting, or why it was refused."""
    print("  Waiting for the app to connect. Press Ctrl+C to leave; the server keeps running.")
    seen = time.time()
    deadline = seen + WAIT_FOR_APP_SECONDS
    try:
        while time.time() < deadline:
            for event in load_clients(cfg, seen):
                seen = event["time"]
                print(f"    {describe_client(event)}")
                if event.get("result") == "connected":
                    print("  Done. The app can use this server now.")
                    return
            time.sleep(0.5)
    except KeyboardInterrupt:
        print()


def command_up(args, console):
    cfg, changed = prepare_config(args, console)
    ensure_engine(cfg, console)
    if args.no_start:
        load_ports(cfg)
        return result_json("up", cfg, []) | {"ok": True}
    if running_record(cfg):
        load_ports(cfg)
        if changed or needs_restart(cfg):
            print("  Stopping the server to apply the new settings...")
            stop_running(cfg)
    if not running_record(cfg):
        print("  Starting the server...", flush=True)
        start_server(cfg)
    load_ports(cfg)

    print("  Testing every way to connect...\n", flush=True)
    checks = run_checks(cfg)
    for check in checks:
        check.show()
    if offer_fixes(checks, console):
        print("\n  Testing again...\n", flush=True)
        checks = run_checks(cfg)
        for check in checks:
            check.show()

    path = None
    if usable_routes(checks):
        path, code = chess.show_pairing()
        if console.interactive:
            chess.show_pairing_code(code)
        print(f"  The server runs in the background. Stop it: {chess.command_line('down')}")
        print(f"  If the app cannot connect: {chess.command_line('doctor')}")
        if console.interactive:
            wait_for_app(cfg)
    else:
        print("\n  No other device can connect yet. Fix the problems above, then run "
              f"{chess.command_line('up')} again.")
    return result_json("up", cfg, checks, connection_file=path, changed=changed)


def command_doctor(args, console):
    cfg = load_existing_config()
    load_ports(cfg)
    if not chess.ALL_ENGINES:
        checks = [Check("Engine", FAIL, "no chess engine found", chess.command_line("up"),
                        up_action("Download Stockfish"))]
    else:
        checks = run_checks(cfg)
    for check in checks:
        check.show()
    healthy = is_healthy(checks)
    print("\n  " + ("The app cannot connect yet. Start with the first problem above."
                    if not healthy else "The app can connect."
                    if all(check.status != WARN for check in checks) else
                    "The app should be able to connect. If not, see the warnings above."))
    return result_json("doctor", cfg, checks) | {"ok": healthy}


def load_existing_config():
    if not os.path.exists("config.json"):
        raise SetupError(f"The server is not set up yet. Run: {chess.command_line('up')}")
    return chess.read_config()


def command_pair(args, console):
    cfg = load_existing_config()
    if not running_record(cfg):
        raise SetupError(f"The server is not running. Run: {chess.command_line('up')}")
    load_ports(cfg)
    path, code = chess.show_pairing()
    result = {"command": "pair", "ok": True, "connection_file": path}
    if args.code:
        result["code"] = code
    # A program that only wants the QR code must not open pairing by code
    if args.short_code or not args.json:
        short_code, addresses = chess.show_pairing_code(code)
        if short_code:
            result |= {"short_code": short_code, "short_code_seconds": chess.PAIRING_SECONDS,
                       "addresses": addresses}
    if console.interactive:
        wait_for_app(cfg)
    return result


def command_down(args, console):
    cfg = load_existing_config()
    if running_record(cfg) is None:
        print("  The server is not running.")
    elif service_is_active():
        command = as_admin(["systemctl", "stop", "chess-uci-server"])
        if subprocess.run(command).returncode != 0:
            raise SetupError(f"The service did not stop. Run: {' '.join(command)}")
        print("  Server stopped. It starts again with this computer.")
    else:
        stop_running(cfg)
    return {"command": "down", "ok": True}


def command_add_engine(args, console):
    cfg = load_existing_config()
    load_ports(cfg)
    path = os.path.abspath(args.path)
    works, about = probe_engine(path)
    if not works:
        raise SetupError(f"{path} is not a working UCI engine: it {about}")
    # The app shows the name and the protocol sends it in one line
    name = re.sub(r"[^\w .+-]", "", args.name or about).strip()[:40]
    if not name or name in chess.ALL_ENGINES:
        raise SetupError(f"There already is an engine called {name}. Choose another name "
                         "with --name" if name else "Choose a name with --name")
    engines = dict(cfg.get("engines") or {})
    system = chess.find_system_engine()
    if system and not engines and [e["path"] for e in chess.ALL_ENGINES.values()] == [system]:
        engines.update(chess.ALL_ENGINES)   # It is used only while there is no other
    ports = [e.get("port", 0) for e in chess.ALL_ENGINES.values()]
    engines[name] = {"path": path, "port": max(ports + [cfg.get("base_port", 9998) - 1]) + 1}
    save_engines(engines)
    print(f"  Added {name}. To use it, run {chess.command_line('up')}")
    return {"command": "add-engine", "ok": True, "name": name}


def command_remove_engine(args, console):
    cfg = load_existing_config()
    engines = dict(cfg.get("engines") or {})
    if args.name not in engines:
        load_ports(cfg)
        known = chess.ALL_ENGINES.get(args.name)
        raise SetupError(f"{args.name} is not in config.json. Delete its file instead: "
                         f"{os.path.abspath(known['path'])}" if known else
                         f"There is no engine called {args.name}")
    del engines[args.name]
    save_engines(engines)
    print(f"  Removed {args.name}. Its file was not deleted. To apply this, "
          f"run {chess.command_line('up')}")
    return {"command": "remove-engine", "ok": True}


def save_engines(engines):
    """Change the engines in config.json, and nothing else."""
    with open("config.json", encoding="utf-8") as f:
        saved = json.load(f)
    if saved.get("default_engine") in (saved.get("engines") or {}) and \
            saved["default_engine"] not in engines:
        del saved["default_engine"]
    saved["engines"] = engines
    chess.write_private_json(saved, "config.json")


def command_window(args, console):
    try:
        import server_window
    except ImportError as e:
        if e.name == "server_window":
            raise SetupError("server_window.py is missing. It belongs next to "
                             "chess.py.") from None
        if e.name not in ("tkinter", "_tkinter"):
            raise
        raise SetupError("The window needs Tkinter, a part of Python that is not installed "
                         "here. On Debian and Ubuntu: sudo apt install python3-tk") from None
    return {"ok": server_window.run(start_only=args.start_only)}


def run(args):
    """Run a command of chess.py. Returns the exit code."""
    as_json = getattr(args, "json", False)
    console = Console(not getattr(args, "yes", False) and not as_json
                      and sys.stdin is not None and sys.stdin.isatty())
    command = {"up": command_up, "doctor": command_doctor,
               "pair": command_pair, "down": command_down,
               "add-engine": command_add_engine, "remove-engine": command_remove_engine,
               "window": command_window}[args.command]
    enter_home()
    with contextlib.redirect_stdout(sys.stderr) if as_json else contextlib.nullcontext():
        try:
            result = command(args, console)
        except (SetupError, chess.ConfigError) as e:
            print(f"\n  ERROR: {e}")
            result = {"command": args.command, "ok": False, "error": str(e)}
        except KeyboardInterrupt:
            print("\n  Cancelled.")
            result = {"command": args.command, "ok": False, "error": "cancelled"}
    if as_json:
        print(json.dumps(result, indent=2))
    return 0 if result["ok"] else 1
