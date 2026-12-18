"""Chess UCI Server - Network bridge for UCI chess engines.

Provides a TCP server that proxies UCI protocol between network clients
(such as DroidFish) and local chess engine processes.

License: GPL-3.0 (compatible with DroidFish)
"""

import asyncio
import collections
import hashlib
import hmac
import json
import logging
import math
import os
import platform
import secrets
import signal
import socket
import ssl
import stat
import subprocess
import sys
import tempfile
import time
import ipaddress
import re
import select
from concurrent.futures import ProcessPoolExecutor

# ---------------------------------------------------------------------------
# Configuration validation
# ---------------------------------------------------------------------------

REQUIRED_CONFIG_KEYS = {
    "host": str,
    "engines": dict,
    "max_connections": int,
    "trusted_sources": list,
    "trusted_subnets": list,
}

OPTIONAL_CONFIG_DEFAULTS = {
    "base_log_dir": "",
    "display_uci_communication": False,
    "enable_trusted_sources": True,
    "enable_auto_trust": False,
    "enable_tailscale": True,
    "enable_server_log": True,
    "enable_uci_log": False,
    "detailed_log_verbosity": False,
    "enable_firewall_rules": False,
    "enable_firewall_subnet_blocking": False,
    "enable_firewall_ip_blocking": False,
    "max_connection_attempts": 5,
    "connection_attempt_period": 3600,
    "enable_subnet_connection_attempt_blocking": False,
    "max_connection_attempts_from_untrusted_subnet": 10,
    "Log_untrusted_connection_attempts": True,
    "inactivity_timeout": 900,
    "heartbeat_time": 300,
    "watchdog_timer_interval": 300,
    "custom_variables": {},
    "enable_tls": False,
    "tls_cert_path": "",
    "tls_key_path": "",
    "auth_token": "",
    "auth_method": "token",
    "psk_key": "",
    "session_keepalive_timeout": 0,
    "info_throttle_ms": 0,
    "enable_mdns": False,
    "engine_directory": "",
    "base_port": 9998,
    "enable_upnp": False,
    "upnp_lease_duration": 3600,
    "advertise_wan_ip": False,
    "advertise_host": "",
    "relay_server_url": "",
    "relay_server_port": 19000,
    "server_secret": "",
    "pid_file": "chess-uci-server.pid",
    "enable_single_port": False,
    "default_engine": "",
    # What a client may make an engine use. custom_variables are not limited.
    "max_threads": 0,            # 0: as many as this machine has CPUs
    "max_hash_mb": 1024,         # 0: no limit
    "max_search_seconds": 0,     # 0: a search runs as long as the client asks
}

DEFAULT_RELAY_PORT = 19000

# mDNS service type, and the instance name prefix used in single-port mode
MDNS_SERVICE_TYPE = "_chess-uci._tcp.local."
MDNS_SINGLE_PORT_PREFIX = "Chess-UCI-Server"


def script_home():
    """Directory for logs when base_log_dir is empty: where the user runs the
    server from. The deploy/windows launcher sets CHESS_UCI_HOME, because
    there the code itself lives two directories up."""
    return (os.environ.get("CHESS_UCI_HOME")
            or os.path.dirname(os.path.abspath(__file__)))


def mdns_single_port_name():
    """mDNS instance name of a single-port server. It includes the host name
    so that two servers on one network do not collide. Pairing data must
    carry exactly this name, since the app looks the service up by it."""
    host = socket.gethostname().split(".")[0]
    name = f"{MDNS_SINGLE_PORT_PREFIX}-{host}" if host else MDNS_SINGLE_PORT_PREFIX
    return name.encode("utf-8")[:63].decode("utf-8", "ignore")   # DNS label limit


def derive_session_id(server_secret, engine_name):
    """Derive a deterministic relay session ID from server secret and engine name.

    Returns a 24-char hex string (matching existing token_hex(12) format).
    Same inputs always produce the same output; unpredictable without the secret.
    """
    return hmac.new(
        server_secret.encode(), engine_name.encode(), hashlib.sha256
    ).hexdigest()[:24]


def ensure_server_secret(config, config_path="config.json"):
    """Ensure config has a persistent server_secret, generating one if needed.

    If the secret is empty or too short (<32 chars), generates a new 64-hex-char
    secret and writes it back to the config file.

    Returns the secret string.
    """
    secret = config.get("server_secret", "")
    if not secret or len(secret) < 32:
        secret = secrets.token_hex(32)
        config["server_secret"] = secret
        write_config(config, config_path)
        logging.info("Generated new server_secret and saved to config")
    return secret


def auth_method_for(config):
    if "auth_method" in config:
        return config["auth_method"]
    # Preserve legacy configs that selected authentication by supplying keys.
    if config.get("psk_key"):
        return "both" if config.get("auth_token") else "psk"
    return "token"


def auth_credentials(config):
    method = auth_method_for(config)
    credentials = {}
    if method in ("token", "both") and config.get("auth_token"):
        credentials["token"] = config["auth_token"]
    if method in ("psk", "both") and config.get("psk_key"):
        credentials["psk"] = config["psk_key"]
    return credentials


def upnp_allowed(config):
    """True if the server may ask the router for a public port.

    Without credentials a mapped port would let anyone on the internet use
    the engines, so enable_upnp is ignored unless authentication is set up.
    """
    return bool(config.get("enable_upnp", False)) and bool(auth_credentials(config))


def valid_port(port):
    return type(port) is int and 1 <= port <= 65535


def validate_config(config):
    """Validate config.json has required keys with correct types.

    Returns list of error strings (empty if valid).
    """
    errors = []

    for key, expected_type in REQUIRED_CONFIG_KEYS.items():
        if key not in config:
            errors.append(f"Missing required config key: '{key}'")
        elif not isinstance(config[key], expected_type):
            errors.append(
                f"Config key '{key}' must be {expected_type.__name__}, "
                f"got {type(config[key]).__name__}"
            )

    config.setdefault("auth_method", auth_method_for(config))

    # Apply defaults for optional keys
    for key, default in OPTIONAL_CONFIG_DEFAULTS.items():
        if key not in config:
            config[key] = default

    # Validate engines have required sub-keys
    engines = config.get("engines", {})
    if isinstance(engines, dict):
        seen_ports = {}
        for name, details in engines.items():
            if not isinstance(details, dict):
                errors.append(f"Engine '{name}' must be a dict, got {type(details).__name__}")
                continue
            if "path" not in details:
                errors.append(f"Engine '{name}' missing required key 'path'")
            else:
                path = details["path"]
                if path and not os.path.isfile(path):
                    errors.append(f"Engine '{name}' path does not exist: '{path}'")
                elif path and not os.access(path, os.X_OK):
                    errors.append(f"Engine '{name}' path is not executable: '{path}'")
            if "port" not in details:
                errors.append(f"Engine '{name}' missing required key 'port'")
            elif type(details["port"]) is not int:
                errors.append(f"Engine '{name}' port must be int, got {type(details['port']).__name__}")
            elif not valid_port(details["port"]):
                errors.append(f"Engine '{name}' port must be in 1..65535")
            else:
                port = details["port"]
                if port in seen_ports:
                    errors.append(
                        f"Port conflict: engines '{seen_ports[port]}' and '{name}' "
                        f"both use port {port}"
                    )
                seen_ports[port] = name

    # Validate trusted_sources are valid IPs
    for ip in config.get("trusted_sources", []):
        try:
            ipaddress.ip_address(ip)
        except ValueError:
            errors.append(f"Invalid IP in trusted_sources: '{ip}'")

    # Validate trusted_subnets are valid CIDR
    for subnet in config.get("trusted_subnets", []):
        try:
            ipaddress.ip_network(subnet, strict=False)
        except ValueError:
            errors.append(f"Invalid subnet in trusted_subnets: '{subnet}'")

    for key in ("base_port", "relay_server_port"):
        if not valid_port(config[key]):
            errors.append(f"{key} must be an integer in 1..65535")

    for key in ("max_connections", "max_connection_attempts",
                "max_connection_attempts_from_untrusted_subnet"):
        if key in config and (type(config[key]) is not int or config[key] < 1):
            errors.append(f"{key} must be a positive integer")

    for key, minimum in (
            ("inactivity_timeout", 0), ("heartbeat_time", 0),
            ("watchdog_timer_interval", 0), ("session_keepalive_timeout", 0),
            ("info_throttle_ms", 0), ("connection_attempt_period", 1),
            ("max_threads", 0), ("max_hash_mb", 0), ("max_search_seconds", 0)):
        value = config[key]
        if (type(value) not in (int, float) or value < minimum
                or value > sys.maxsize or not math.isfinite(value)):
            errors.append(f"{key} must be a finite number >= {minimum}")

    method = config["auth_method"]
    token, psk = config["auth_token"], config["psk_key"]
    if method not in ("token", "psk", "both", "none"):
        errors.append("auth_method must be token, psk, both, or none")
    if not isinstance(token, str) or not isinstance(psk, str):
        errors.append("auth_token and psk_key must be strings")
    if method == "token" and psk and not token:
        errors.append("auth_method token requires auth_token when psk_key is configured")
    if method == "psk" and not psk:
        errors.append("auth_method psk requires psk_key")
    if method == "both" and (not token or not psk):
        errors.append("auth_method both requires auth_token and psk_key")

    # Validate TLS config
    if config.get("enable_tls", False):
        cert_path = config.get("tls_cert_path", "")
        key_path = config.get("tls_key_path", "")
        if not cert_path:
            errors.append("enable_tls is true but tls_cert_path is empty")
        elif not os.path.isfile(cert_path):
            errors.append(f"TLS certificate not found: '{cert_path}'")
        if not key_path:
            errors.append("enable_tls is true but tls_key_path is empty")
        elif not os.path.isfile(key_path):
            errors.append(f"TLS key not found: '{key_path}'")

    # Validate server_secret if explicitly set
    secret = config.get("server_secret", "")
    if secret:
        if not isinstance(secret, str):
            errors.append("server_secret must be a string")
        elif len(secret) < 32:
            errors.append("server_secret must be at least 32 characters")

    # Validate default_engine if set (must exist in engines dict)
    default_engine = config.get("default_engine", "")
    if default_engine and isinstance(engines, dict) and default_engine not in engines:
        errors.append(f"default_engine '{default_engine}' not found in engines")

    return errors


class ConfigError(Exception):
    """config.json is missing or invalid. The message says what to do."""


def read_config(path="config.json"):
    """Load and validate the configuration. Raises ConfigError."""
    try:
        with open(path) as f:
            config = json.load(f)
    except FileNotFoundError:
        raise ConfigError(f"Config file not found: {os.path.abspath(path)}\n"
                          f"  To set up the server, run: {command_line('up')}") from None
    except json.JSONDecodeError as e:
        raise ConfigError(f"Invalid JSON in {path}: {e}") from None
    errors = validate_config(config)
    if errors:
        raise ConfigError(f"Invalid configuration in {path}:"
                          + "".join(f"\n  - {error}" for error in errors))
    protect_secrets(path, config)
    return config


def load_config(path="config.json"):
    """Like read_config(), but explains an error and exits."""
    try:
        return read_config(path)
    except ConfigError as e:
        print(f"ERROR: {e}")
        sys.exit(1)


def program_path():
    """The chess.py the user started, which may be a launcher or a link."""
    if os.environ.get("CHESS_UCI_HOME"):
        return os.path.join(os.environ["CHESS_UCI_HOME"], "chess.py")
    return sys.argv[0] if os.path.basename(sys.argv[0]) == "chess.py" else "chess.py"


def command_line(arguments=""):
    """How to run this program, for messages: the way the user just did."""
    if sys.prefix != sys.base_prefix:      # The installer's .venv has the packages
        python = sys.executable
    else:
        python = "python" if platform.system() == "Windows" else "python3"
    words = [f'"{word}"' if " " in word else word for word in (python, program_path())]
    return " ".join(words + [arguments]).rstrip()


SECRET_KEYS = ("auth_token", "psk_key", "server_secret")


def protect_secrets(path, config):
    """Remove other users' access to an existing config that holds secrets."""
    if os.name != "posix" or not any(config.get(k) for k in SECRET_KEYS):
        return
    try:
        mode = stat.S_IMODE(os.stat(path).st_mode)
        if not mode & 0o007:
            return
        os.chmod(path, mode & ~0o007)
        if not stat.S_IMODE(os.stat(path).st_mode) & 0o007:
            print(f"  Removed other users' access to {path} (it contains credentials)")
            return
    except OSError:
        pass
    print(f"  WARNING: {path} contains credentials and other users of this "
          f"machine can access it")


# ---------------------------------------------------------------------------
# Deferred config loading - initialized by _init_from_config() before server
# starts, so CLI commands like "up" don't need a pre-existing config.json.
# ---------------------------------------------------------------------------

config = None
HOST = ""
BASE_LOG_DIR = ""
ENGINES = {}
CUSTOM_VARIABLES = {}
MAX_CONNECTIONS = 1

# Shared state with async lock protection
connection_attempts = {}
subnet_connection_attempts = {}
connection_lock = asyncio.Lock()

# Auto-trusted IPs (runtime additions when enable_auto_trust is active)
auto_trusted_ips = set()


def _init_from_config(cfg):
    """Initialize module globals from a loaded config dict."""
    global config, HOST, BASE_LOG_DIR, ENGINES, CUSTOM_VARIABLES, MAX_CONNECTIONS
    config = cfg
    HOST = cfg["host"]
    BASE_LOG_DIR = cfg.get("base_log_dir", "")
    ENGINES = cfg["engines"]
    CUSTOM_VARIABLES = cfg.get("custom_variables", {})
    MAX_CONNECTIONS = cfg["max_connections"]

# ---------------------------------------------------------------------------
# Logging setup
# ---------------------------------------------------------------------------


def setup_logging(config):
    """Configure logging based on config settings."""
    handlers = [logging.StreamHandler()]

    base_dir = config.get("base_log_dir", "")
    if config["enable_server_log"]:
        if not base_dir:
            base_dir = script_home()
        else:
            try:
                os.makedirs(base_dir, exist_ok=True)
            except (FileNotFoundError, PermissionError) as e:
                print(f"Warning: Cannot create log dir '{base_dir}': {e}. Using script dir.")
                base_dir = script_home()

        try:
            handlers.append(logging.FileHandler(os.path.join(base_dir, "server.log")))
        except Exception as e:
            print(f"Warning: Cannot create server.log: {e}")

    # Use force=True so logging config takes effect even if a library
    # (e.g. zeroconf, asyncio) already attached a default handler.
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s [%(levelname)s] %(message)s",
        handlers=handlers,
        force=True,
    )
    if config["enable_server_log"] and base_dir:
        log_path = os.path.join(base_dir, "server.log")
        print(f"  Logging to: {log_path}")
    return base_dir


# ---------------------------------------------------------------------------
# Firewall abstraction (cross-platform)
# ---------------------------------------------------------------------------


class FirewallBackend:
    """Base class for firewall operations. Subclass per platform."""

    async def block_ip(self, ip_address, ports):
        pass

    async def block_subnet(self, subnet, ports):
        pass

    async def unblock_trusted(self, trusted_ips, trusted_subnets):
        pass

    async def configure(self, config):
        pass


class WindowsFirewall(FirewallBackend):
    """Windows firewall backend using netsh (async subprocess)."""

    async def _run_netsh(self, args):
        """Run a netsh command asynchronously (never blocks event loop)."""
        try:
            proc = await asyncio.create_subprocess_exec(
                "netsh", *args,
                stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.PIPE,
            )
            stdout, stderr = await proc.communicate()
            return proc.returncode, stdout.decode(), stderr.decode()
        except FileNotFoundError:
            logging.warning("netsh not found - firewall operations unavailable")
            return 1, "", "netsh not found"

    async def block_ip(self, ip_address, ports):
        if not ipaddress.ip_address(ip_address).is_global:
            logging.warning(f"Skipping blocking of non-global IP: {ip_address}")
            return

        rc, stdout, stderr = await self._run_netsh(
            ["advfirewall", "firewall", "show", "rule", "name=Chess-Block-IPs"]
        )

        if rc == 0:
            existing_ips = re.findall(r"RemoteIP:\s*(.*)", stdout)
            if existing_ips:
                existing_ips = existing_ips[0].split(",")
                if ip_address in existing_ips:
                    logging.info(f"IP {ip_address} already blocked")
                    return
            else:
                existing_ips = []

            updated = ",".join(existing_ips + [ip_address])
            rc2, _, stderr2 = await self._run_netsh(
                ["advfirewall", "firewall", "set", "rule", "name=Chess-Block-IPs",
                 "new", f"remoteip={updated}"]
            )
            if rc2 != 0:
                logging.error(f"Failed to update Chess-Block-IPs: {stderr2}")
            else:
                logging.info(f"Added {ip_address} to Chess-Block-IPs")
        else:
            rc2, _, stderr2 = await self._run_netsh(
                ["advfirewall", "firewall", "add", "rule", "name=Chess-Block-IPs",
                 "dir=in", "action=block", "protocol=TCP", f"localport={ports}",
                 f"remoteip={ip_address}", "enable=yes"]
            )
            if rc2 != 0:
                logging.error(f"Failed to create block rule for {ip_address}: {stderr2}")
            else:
                logging.info(f"Created Chess-Block-IPs rule for {ip_address}")

    async def block_subnet(self, subnet, ports):
        if not ipaddress.ip_network(subnet, strict=False).is_global:
            logging.warning(f"Skipping blocking of non-global subnet: {subnet}")
            return

        rc, stdout, stderr = await self._run_netsh(
            ["advfirewall", "firewall", "show", "rule", "name=Chess-Block-Other"]
        )

        if rc == 0:
            existing = re.findall(r"RemoteIP:\s*(.*)", stdout)
            if existing:
                existing = existing[0].split(",")
                if subnet in existing:
                    logging.info(f"Subnet {subnet} already blocked")
                    return
            else:
                existing = []

            updated = ",".join(existing + [subnet])
            rc2, _, stderr2 = await self._run_netsh(
                ["advfirewall", "firewall", "set", "rule", "name=Chess-Block-Other",
                 "new", f"remoteip={updated}"]
            )
            if rc2 != 0:
                logging.error(f"Failed to update Chess-Block-Other: {stderr2}")
            else:
                logging.info(f"Added {subnet} to Chess-Block-Other")
        else:
            rc2, _, stderr2 = await self._run_netsh(
                ["advfirewall", "firewall", "add", "rule", "name=Chess-Block-Other",
                 "dir=in", "action=block", "protocol=TCP", f"localport={ports}",
                 f"remoteip={subnet}", "enable=yes"]
            )
            if rc2 != 0:
                logging.error(f"Failed to create block rule for {subnet}: {stderr2}")
            else:
                logging.info(f"Created Chess-Block-Other rule for {subnet}")

    async def unblock_trusted(self, trusted_ips, trusted_subnets):
        rc, stdout, _ = await self._run_netsh(
            ["advfirewall", "firewall", "show", "rule", "name=Chess-Block-IPs"]
        )
        if rc == 0:
            existing = re.findall(r"RemoteIP:\s*(.*)", stdout)
            if existing:
                existing = existing[0].split(",")
                updated = [ip for ip in existing if ip not in trusted_ips]
                if len(updated) < len(existing):
                    await self._run_netsh(
                        ["advfirewall", "firewall", "set", "rule", "name=Chess-Block-IPs",
                         "new", f"remoteip={','.join(updated)}"]
                    )
                    logging.info("Removed trusted IPs from Chess-Block-IPs")

        rc, stdout, _ = await self._run_netsh(
            ["advfirewall", "firewall", "show", "rule", "name=Chess-Block-Other"]
        )
        if rc == 0:
            existing = re.findall(r"RemoteIP:\s*(.*)", stdout)
            if existing:
                existing = existing[0].split(",")
                updated = [
                    s for s in existing
                    if not any(
                        ipaddress.ip_network(s, strict=False).subnet_of(
                            ipaddress.ip_network(ts, strict=False)
                        )
                        for ts in trusted_subnets
                    )
                ]
                if len(updated) < len(existing):
                    await self._run_netsh(
                        ["advfirewall", "firewall", "set", "rule", "name=Chess-Block-Other",
                         "new", f"remoteip={','.join(updated)}"]
                    )
                    logging.info("Removed trusted subnets from Chess-Block-Other")

    async def configure(self, config):
        if not config.get("enable_firewall_subnet_blocking", False):
            return

        ports = ",".join(str(p) for p in listening_ports(config))
        if not ports:
            logging.warning("Firewall: no listening port is known; no subnet rule added")
            return
        ip_avoid = config["trusted_sources"]
        subnet_avoid = config["trusted_subnets"]

        loop = asyncio.get_running_loop()
        with ProcessPoolExecutor() as pool:
            subnets_to_block = await loop.run_in_executor(
                pool, generate_subnets_to_avoid, ip_avoid, subnet_avoid
            )

        await self._run_netsh(
            ["advfirewall", "firewall", "delete", "rule", "name=Chess-Block-Other"]
        )

        combined = ",".join(subnets_to_block)
        rc, _, stderr = await self._run_netsh(
            ["advfirewall", "firewall", "add", "rule", "name=Chess-Block-Other",
             "dir=in", "action=block", "protocol=TCP", f"localport={ports}",
             f"remoteip={combined}", "enable=yes"]
        )
        if rc != 0:
            logging.error(f"Failed to add subnet block rule: {stderr}")
        else:
            logging.info(f"Blocked subnets on ports {ports}")


class NoopFirewall(FirewallBackend):
    """No-op firewall backend for Linux/macOS or when firewall is disabled."""

    async def block_ip(self, ip_address, ports):
        logging.info(f"Firewall noop: would block IP {ip_address}")

    async def block_subnet(self, subnet, ports):
        logging.info(f"Firewall noop: would block subnet {subnet}")


def get_firewall_backend(config):
    """Select firewall backend based on platform and config."""
    if not config.get("enable_firewall_rules", False):
        return NoopFirewall()
    if platform.system() == "Windows":
        return WindowsFirewall()
    logging.warning(
        "Firewall rules enabled but platform is %s (not Windows). "
        "Firewall operations will be no-ops.", platform.system()
    )
    return NoopFirewall()


# ---------------------------------------------------------------------------
# PID file management
# ---------------------------------------------------------------------------


def process_identity(pid):
    """Identify this process lifetime, independently of the recyclable PID."""
    if sys.platform.startswith("linux"):
        try:
            with open("/proc/sys/kernel/random/boot_id") as boot, open(f"/proc/{pid}/stat") as stat_file:
                # comm (in parentheses) may contain spaces and parentheses.
                fields = stat_file.read().rsplit(")", 1)[1].split()
                return f"{boot.read().strip()}:{fields[19]}"
        except (OSError, IndexError):
            return None
    try:
        import psutil
    except ImportError:
        return None
    try:
        return str(psutil.Process(pid).create_time())
    except psutil.Error:
        return None


def write_pid_file(path, ports=None):
    pid = os.getpid()
    record = {"pid": pid, "identity": process_identity(pid)}
    if ports is not None:
        record["ports"] = ports
    write_private_json(record, path)
    return record


def while_in_use(action, *args):
    """Call action, again for a moment if Windows refuses because another
    process has the file open. The server, "up", "doctor" and the window read
    and replace the same small files."""
    for _ in range(40):
        try:
            return action(*args)
        except PermissionError:
            if os.name != "nt":
                raise
            time.sleep(0.05)
    return action(*args)


def read_pid_record(path):
    """Read the current PID record or a legacy numeric PID file."""
    try:
        with while_in_use(open, path) as f:
            record = json.load(f)
    except (FileNotFoundError, ValueError):
        return None
    if type(record) is int:
        record = {"pid": record, "identity": None}
    if isinstance(record, dict) and type(record.get("pid")) is int and 1 <= record["pid"] <= 2**31-1:
        return record
    return None


def read_pid_file(path):
    record = read_pid_record(path)
    return record["pid"] if record is not None else None


def record_is_running(record):
    """True if the server in a PID record runs. A live legacy PID counts too."""
    expected = record.get("identity")
    actual = process_identity(record["pid"])
    if expected and actual and expected != actual:
        return False  # The PID now belongs to another process
    return is_process_alive(record["pid"])


def remove_pid_file(path):
    """Delete PID file if it exists."""
    try:
        while_in_use(os.remove, path)
    except FileNotFoundError:
        pass


def is_process_alive(pid):
    """Check if a process with the given PID is running (cross-platform)."""
    if platform.system() == "Windows":
        try:
            import ctypes
            kernel32 = ctypes.windll.kernel32
            PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
            handle = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
            if handle:
                kernel32.CloseHandle(handle)
                return True
            return False
        except Exception:
            return False
    else:
        try:
            os.kill(pid, 0)
            return True
        except ProcessLookupError:
            return False
        except PermissionError:
            return True  # Process exists but we can't signal it


def stop_server(pid_path, missing_ok=False):
    """Stop only the process lifetime recorded by this server."""
    record = read_pid_record(pid_path)
    if record is None:
        print(f"No valid PID file found at {pid_path}")
        return missing_ok and not os.path.lexists(pid_path)
    pid, expected = record["pid"], record.get("identity")

    def remove_record():
        if read_pid_record(pid_path) == record:
            remove_pid_file(pid_path)

    actual = process_identity(pid)
    if (actual is None and not is_process_alive(pid)) or (expected and actual and expected != actual):
        print(f"Process {pid} no longer matches the server PID file")
        remove_record()
        return missing_ok and not os.path.lexists(pid_path)
    if pid == os.getpid() or not expected or actual != expected:
        print(f"Cannot verify server identity for PID {pid}; no signal sent")
        return False

    try:
        handle = None
        if hasattr(os, "pidfd_open") and hasattr(signal, "pidfd_send_signal"):
            try:
                handle = os.pidfd_open(pid)
            except OSError:
                # Kernel or permission does not support pidfd here. Try psutil.
                pass
        if handle is not None:
            try:
                if process_identity(pid) != expected:
                    return False
                print(f"Stopping server (PID {pid})...")
                signal.pidfd_send_signal(handle, signal.SIGTERM)
                poller = select.poll()
                poller.register(handle, select.POLLIN)
                if not poller.poll(5000):
                    signal.pidfd_send_signal(handle, signal.SIGKILL)
                    if not poller.poll(5000):
                        return False
            finally:
                os.close(handle)
        else:
            if not stop_server_with_psutil(pid, expected):
                return False
    except ProcessLookupError:
        pass
    except OSError as error:
        print(f"Failed to stop server: {error}")
        return False

    remove_record()
    print("Server stopped")
    return True


def stop_server_with_psutil(pid, expected):
    # psutil checks process creation time again before terminate/kill.
    try:
        import psutil
    except ImportError:
        print("Stopping here requires psutil to verify the process identity")
        return False
    try:
        process = psutil.Process(pid)
        if process_identity(pid) != expected:
            return False
        print(f"Stopping server (PID {pid})...")
        process.terminate()
        try:
            process.wait(timeout=5)
        except psutil.TimeoutExpired:
            process.kill()
            process.wait(timeout=5)
    except psutil.NoSuchProcess:
        pass
    except psutil.Error as error:
        print(f"Failed to stop server: {error}")
        return False
    return True


# ---------------------------------------------------------------------------
# Engine registry (explicit + auto-discovered)
# ---------------------------------------------------------------------------

ALL_ENGINES = {}

# Where packages install Stockfish. /usr/games is not on the PATH of systemd
# services, so PATH alone is not enough.
SYSTEM_STOCKFISH_PATHS = (
    "/usr/games/stockfish", "/usr/local/bin/stockfish", "/usr/bin/stockfish",
    "/opt/homebrew/bin/stockfish",
)


def find_system_engine():
    """Return the path of a system-wide Stockfish, or None."""
    import shutil
    candidates = [shutil.which("stockfish")]
    if platform.system() != "Windows":
        candidates.extend(SYSTEM_STOCKFISH_PATHS)
    for path in candidates:
        if path and os.path.isfile(path) and os.access(path, os.X_OK):
            return os.path.abspath(path)
    return None


def report_no_engines(cfg):
    """Explain how to add an engine. A server without one cannot play."""
    directory = os.path.abspath(cfg.get("engine_directory") or "engines")
    print("ERROR: No chess engine found, so there is nothing to serve.")
    print(f"  {command_line('up')} can download Stockfish. Or do one of these:")
    if platform.system() == "Windows":
        print(f"    - put a UCI engine .exe (e.g. Stockfish) in {directory}")
    else:
        print("    - install Stockfish, e.g.: sudo apt install stockfish")
        print(f"    - put an executable UCI engine in {directory}")
    print(f"    - register one: {command_line('--add-engine /path/to/engine')}")


def build_engine_registry(cfg):
    """Build merged engine registry from explicit config + auto-discovered.

    Explicit engines from config take precedence. Auto-discovered engines
    from engine_directory are added with ports starting after the highest
    explicit port. If that yields nothing, a system-wide Stockfish is used.
    """
    global ALL_ENGINES
    ALL_ENGINES = dict(cfg.get("engines", {}))

    engine_dir = cfg.get("engine_directory", "")
    if engine_dir:
        discovered = discover_engines(engine_dir)
        if discovered:
            # Find the highest port already in use
            existing_ports = [d["port"] for d in ALL_ENGINES.values()
                              if isinstance(d, dict) and "port" in d]
            base = cfg.get("base_port", 9998)
            next_port = max(existing_ports + [base - 1]) + 1

            for name, path in discovered:
                if name not in ALL_ENGINES:
                    ALL_ENGINES[name] = {"path": path, "port": next_port}
                    logging.info(f"Auto-discovered engine: {name} -> port {next_port}")
                    next_port += 1

    if not ALL_ENGINES:
        system_engine = find_system_engine()
        if system_engine:
            ALL_ENGINES["Stockfish"] = {"path": system_engine,
                                        "port": cfg.get("base_port", 9998)}
            logging.info(f"Using the system Stockfish: {system_engine}")

    # Resolve default engine
    default_name = cfg.get("default_engine", "")
    if default_name and default_name not in ALL_ENGINES:
        logging.warning(f"default_engine '{default_name}' not found in registry")
    if not default_name and ALL_ENGINES:
        cfg["default_engine"] = next(iter(ALL_ENGINES))

    return ALL_ENGINES


# ---------------------------------------------------------------------------
# Port availability helpers
# ---------------------------------------------------------------------------


def find_available_port(host, preferred_port, max_attempts=100, exclude=None):
    """Find an available TCP port starting from preferred_port.

    Skips ports in the exclude set. Returns the available port.
    Raises OSError if no port found within max_attempts.
    """
    if exclude is None:
        exclude = set()
    if not valid_port(preferred_port):
        raise OSError(f"Port outside 1..65535: {preferred_port}")
    last_port = min(65535, preferred_port + max_attempts - 1)
    for port in range(preferred_port, last_port + 1):
        if port in exclude:
            continue
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
                s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                s.bind((host, port))
                return port
        except OSError:
            continue
    raise OSError(
        f"No available port found in range "
        f"{preferred_port}-{last_port}"
    )


def resolve_ports(host, config):
    """Resolve configured ports to available ones. Updates config and ALL_ENGINES in-place."""
    claimed = set()
    single_port = config.get("enable_single_port", False)

    if single_port:
        preferred = config.get("base_port", 9998)
        actual = find_available_port(host, preferred, exclude=claimed)
        if actual != preferred:
            logging.info(f"Port {preferred} in use, using port {actual}")
        config["base_port"] = actual
        claimed.add(actual)
    else:
        for name in sorted(ALL_ENGINES.keys()):
            details = ALL_ENGINES[name]
            if not isinstance(details, dict) or "port" not in details:
                continue
            preferred = details["port"]
            actual = find_available_port(host, preferred, exclude=claimed)
            if actual != preferred:
                logging.info(f"Port {preferred} for {name} in use, using port {actual}")
            details["port"] = actual
            claimed.add(actual)


def listening_ports(cfg):
    """The ports the server listens on: base_port with one port for all
    engines, otherwise one per engine, the engines found in engine_directory
    included."""
    if cfg.get("enable_single_port", False):
        return [cfg.get("base_port", 9998)]
    engines = ALL_ENGINES or cfg.get("engines", {})
    return sorted({d["port"] for d in engines.values()
                   if isinstance(d, dict) and isinstance(d.get("port"), int)})


def current_ports(config):
    """The ports in use, as stored in the PID file for other commands."""
    if config.get("enable_single_port", False):
        return {"base_port": config.get("base_port", 9998)}
    return {"engines": {name: details["port"] for name, details in ALL_ENGINES.items()
                        if isinstance(details, dict) and "port" in details}}


def _prepare_engine_registry():
    """Build engine registry and resolve ports for CLI commands."""
    build_engine_registry(config)
    record = read_pid_record(config.get("pid_file", "chess-uci-server.pid"))
    if record is None or not record_is_running(record):
        resolve_ports(HOST, config)
        return
    # The running server occupies its ports, so looking for free ones would
    # give every client a port where nothing listens.
    ports = record.get("ports")
    if not isinstance(ports, dict):
        return  # Started by an older version: assume the configured ports
    if "base_port" in ports:
        config["base_port"] = ports["base_port"]
    for name, port in ports.get("engines", {}).items():
        if name in ALL_ENGINES:
            ALL_ENGINES[name]["port"] = port


# ---------------------------------------------------------------------------
# UPnP port mapping
# ---------------------------------------------------------------------------


def _upnp_map_sync(internal_port, internal_ip, description, lease_duration):
    """Synchronous UPnP port mapping using miniupnpc.

    Tries the requested port first, then internal_port + 10000 as fallback.
    Returns (external_ip, external_port) or (None, None).
    """
    try:
        import miniupnpc
    except ImportError:
        logging.info("miniupnpc not installed - UPnP port mapping unavailable. "
                     "Install with: pip install miniupnpc")
        return None, None

    u = miniupnpc.UPnP()
    u.discoverdelay = 2000
    try:
        devices = u.discover()
        if devices == 0:
            logging.warning("UPnP: No IGD devices found")
            return None, None

        u.selectigd()
        external_ip = u.externalipaddress()

        # Try mapping the same external port first
        for ext_port in [internal_port, internal_port + 10000]:
            try:
                result = u.addportmapping(
                    ext_port, 'TCP', internal_ip, internal_port,
                    description, '', lease_duration
                )
                if result:
                    logging.info(f"UPnP: Mapped {internal_ip}:{internal_port} -> "
                                 f"{external_ip}:{ext_port} (lease {lease_duration}s)")
                    return external_ip, ext_port
            except Exception as e:
                logging.debug(f"UPnP: Port {ext_port} mapping failed: {e}")
                continue

        logging.warning(f"UPnP: Could not map port {internal_port}")
        return None, None
    except Exception as e:
        logging.warning(f"UPnP: Discovery/mapping error: {e}")
        return None, None


async def try_upnp_mapping(internal_port, internal_ip, description, lease_duration):
    """Async wrapper for UPnP port mapping (runs sync code in executor)."""
    loop = asyncio.get_running_loop()
    return await loop.run_in_executor(
        None, _upnp_map_sync, internal_port, internal_ip, description, lease_duration
    )


def _upnp_unmap_sync(external_ports):
    """Remove UPnP port mappings made by this server (best effort)."""
    try:
        import miniupnpc
    except ImportError:
        return
    try:
        u = miniupnpc.UPnP()
        u.discoverdelay = 2000
        if u.discover() == 0:
            return
        u.selectigd()
        for ext_port in external_ports:
            try:
                u.deleteportmapping(ext_port, 'TCP')
                logging.info(f"UPnP: Removed mapping of external port {ext_port}")
            except Exception as e:
                logging.debug(f"UPnP: Could not remove port {ext_port}: {e}")
    except Exception as e:
        logging.warning(f"UPnP: Could not remove mappings: {e}")


async def remove_upnp_mappings(upnp_results):
    """Remove the mappings in upnp_results ({name: (ext_ip, ext_port)}), so
    that the router stops forwarding to this machine when the server stops,
    not only when the lease runs out."""
    ports = sorted({p for ip, p in upnp_results.values() if ip and p})
    if not ports:
        return
    loop = asyncio.get_running_loop()
    try:
        await asyncio.wait_for(
            loop.run_in_executor(None, _upnp_unmap_sync, ports), 15)
    except asyncio.TimeoutError:
        logging.warning("UPnP: Timed out removing port mappings")


async def upnp_renewal_task(mappings, config):
    """Periodically renew UPnP port mappings.

    Runs at half the lease duration to prevent mappings from expiring.
    mappings: dict of engine_name -> (internal_port, internal_ip, description)
    """
    lease_duration = config.get("upnp_lease_duration", 3600)
    renewal_interval = lease_duration / 2

    while True:
        await asyncio.sleep(renewal_interval)
        for engine_name, (port, ip, desc) in mappings.items():
            ext_ip, ext_port = await try_upnp_mapping(port, ip, desc, lease_duration)
            if ext_ip:
                logging.info(f"UPnP: Renewed mapping for {engine_name}")
            else:
                logging.warning(f"UPnP: Renewal failed for {engine_name}")


# ---------------------------------------------------------------------------
# External IP detection
# ---------------------------------------------------------------------------


async def get_external_ip():
    """Get the machine's public/external IP address via ipify API.

    Returns IP string or None on failure.
    """
    import urllib.request

    loop = asyncio.get_running_loop()

    def _fetch():
        try:
            req = urllib.request.Request("https://api.ipify.org", method="GET")
            with urllib.request.urlopen(req, timeout=5) as resp:
                ip = resp.read().decode().strip()
                # Validate it looks like an IP
                ipaddress.ip_address(ip)
                return ip
        except Exception as e:
            logging.debug(f"External IP lookup failed: {e}")
            return None

    return await loop.run_in_executor(None, _fetch)


# ---------------------------------------------------------------------------
# Subnet computation (CPU-bound, runs in ProcessPoolExecutor)
# ---------------------------------------------------------------------------


def generate_subnets_to_avoid(ip_addresses_to_avoid, subnets_to_avoid):
    """Compute public IP subnets excluding trusted ranges. CPU-bound."""
    ip_addresses_to_avoid = [ipaddress.ip_network(ip + '/32') for ip in ip_addresses_to_avoid]
    subnets_to_avoid = [ipaddress.ip_network(subnet) for subnet in subnets_to_avoid]

    public_ranges = [
        ipaddress.ip_network('1.0.0.0/8'),
        ipaddress.ip_network('2.0.0.0/7'),
        ipaddress.ip_network('4.0.0.0/6'),
        ipaddress.ip_network('8.0.0.0/7'),
        ipaddress.ip_network('11.0.0.0/8'),
        ipaddress.ip_network('12.0.0.0/6'),
        ipaddress.ip_network('16.0.0.0/4'),
        ipaddress.ip_network('32.0.0.0/3'),
        ipaddress.ip_network('64.0.0.0/2'),
        ipaddress.ip_network('128.0.0.0/2'),
        ipaddress.ip_network('192.0.0.0/9'),
        ipaddress.ip_network('208.0.0.0/4'),
        ipaddress.ip_network('224.0.0.0/3'),
    ]

    addresses_to_exclude = ip_addresses_to_avoid + subnets_to_avoid
    subnets_to_use = []
    for public_range in public_ranges:
        current_ranges = [public_range]
        for address_to_exclude in addresses_to_exclude:
            new_ranges = []
            for current_range in current_ranges:
                try:
                    excluded = current_range.address_exclude(address_to_exclude)
                    new_ranges.extend(excluded)
                except ValueError:
                    new_ranges.append(current_range)
            current_ranges = new_ranges
        subnets_to_use.extend(current_ranges)

    return [str(subnet) for subnet in subnets_to_use]


# ---------------------------------------------------------------------------
# Heartbeat (valid UCI keepalive)
# ---------------------------------------------------------------------------


# A client that vanishes (phone out of range, power loss) sends nothing to say
# so. TCP keepalive finds out after about 4 minutes, and the user timeout does
# the same while there is unacknowledged output, e.g. during an analysis.
TCP_KEEPALIVE_IDLE = 120
TCP_KEEPALIVE_INTERVAL = 30
TCP_KEEPALIVE_COUNT = 4


def detect_vanished_client(writer):
    """Make the connection fail when the client is gone without closing it."""
    sock = writer.get_extra_info("socket")
    if sock is None:
        return
    idle, interval, count = (TCP_KEEPALIVE_IDLE, TCP_KEEPALIVE_INTERVAL,
                             TCP_KEEPALIVE_COUNT)
    tcp_options = {  # Not every platform has all of these
        "TCP_KEEPIDLE": idle,
        "TCP_KEEPALIVE": idle,  # macOS name for the idle time
        "TCP_KEEPINTVL": interval,
        "TCP_KEEPCNT": count,
        "TCP_USER_TIMEOUT": (idle + interval * count) * 1000,
    }
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
        for name, value in tcp_options.items():
            if hasattr(socket, name):
                sock.setsockopt(socket.IPPROTO_TCP, getattr(socket, name), value)
    except (OSError, AttributeError) as e:
        logging.debug(f"Could not enable TCP keepalive: {e}")


async def heartbeat(writer, engine_process, interval, on_send=None,
                    is_searching=lambda: False):
    """Send periodic isready keepalive to engine (valid UCI command).

    Unlike the previous \\nping\\n approach, isready is a standard UCI
    command that every UCI engine must respond to with readyok.
    The client never asked for that readyok, so on_send() is called for
    every heartbeat isready; the caller counts them and swallows the
    same number of readyok replies instead of forwarding them.
    Some engines (Rodent IV) drop isready while searching, which would make
    that count wrong, so a searching engine is left alone.
    """
    while True:
        try:
            await asyncio.sleep(interval)
            if is_searching():
                continue
            # Send isready to engine - a valid UCI keepalive
            if on_send is not None:
                on_send()
            engine_process.stdin.write(b"isready\n")
            await engine_process.stdin.drain()
        except Exception as e:
            logging.debug(f"Heartbeat stopped: {e}")
            break


# ---------------------------------------------------------------------------
# Watchdog timer
# ---------------------------------------------------------------------------


async def watchdog_timer(interval):
    """Periodic health check log message."""
    while True:
        await asyncio.sleep(interval)
        logging.info("Watchdog timer: Server is responsive")


# ---------------------------------------------------------------------------
# Trust verification (with async lock)
# ---------------------------------------------------------------------------


# ---------------------------------------------------------------------------
# Tailscale support
# ---------------------------------------------------------------------------
# Tailscale gives every device in a tailnet a stable 100.64.0.0/10 (and
# fd7a:115c:a1e0::/48) address reachable from anywhere over WireGuard, without
# port forwarding. With "enable_tailscale" (default true) the server
# advertises its tailnet address in pairing info and trusts verified tailnet
# peers. The 100.64.0.0/10 range is also used for carrier-grade NAT, so the
# range alone is not trusted: each address is checked with `tailscale whois`.

TAILSCALE_NETS = (ipaddress.ip_network("100.64.0.0/10"),
                  ipaddress.ip_network("fd7a:115c:a1e0::/48"))
_TAILSCALE_PEER_TTL_OK = 600     # seconds to cache a verified peer
_TAILSCALE_PEER_TTL_FAIL = 60    # seconds to cache a non-peer
_tailscale_peer_cache = {}       # ip -> (is_peer, expiry)


def find_tailscale_cli():
    """Return the path of the tailscale CLI, or None."""
    import shutil
    path = shutil.which("tailscale")
    if path:
        return path
    for candidate in (r"C:\Program Files\Tailscale\tailscale.exe",
                      "/Applications/Tailscale.app/Contents/MacOS/Tailscale"):
        if os.path.isfile(candidate):
            return candidate
    return None


def get_tailscale_info(config=None):
    """Return {"ipv4": str|None, "ipv6": str|None, "dns_name": str} when this
    machine is connected to a tailnet, else None."""
    if config is not None and not config.get("enable_tailscale", True):
        return None
    cli = find_tailscale_cli()
    if not cli:
        return None
    try:
        out = subprocess.run([cli, "status", "--json"], capture_output=True,
                             text=True, timeout=5)
        if out.returncode != 0:
            return None
        status = json.loads(out.stdout)
    except (OSError, subprocess.SubprocessError, ValueError):
        return None
    if status.get("BackendState") != "Running":
        return None
    me = status.get("Self") or {}
    ipv4 = ipv6 = None
    for ip in me.get("TailscaleIPs") or []:
        try:
            addr = ipaddress.ip_address(ip)
        except ValueError:
            continue
        if addr.version == 4 and ipv4 is None:
            ipv4 = ip
        elif addr.version == 6 and ipv6 is None:
            ipv6 = ip
    if not ipv4 and not ipv6:
        return None
    return {"ipv4": ipv4, "ipv6": ipv6,
            "dns_name": (me.get("DNSName") or "").rstrip(".")}


def tailscale_advertised_host(config):
    """Address clients should use over Tailscale. The IPv4 tailnet address is
    preferred: the server listens on IPv4 by default, and it works on devices
    without MagicDNS. Returns None when Tailscale is unavailable or disabled."""
    info = get_tailscale_info(config)
    if not info:
        return None
    return info["ipv4"] or info["ipv6"]


def is_tailscale_address(client_ip):
    try:
        addr = ipaddress.ip_address(client_ip)
    except ValueError:
        return False
    if addr.version == 6 and addr.ipv4_mapped:
        addr = addr.ipv4_mapped
    return any(addr in net for net in TAILSCALE_NETS)


async def is_tailscale_peer(client_ip, config):
    """True if client_ip is a device in this machine's tailnet, verified with
    `tailscale whois`. Results are cached briefly."""
    if not config.get("enable_tailscale", True) or not is_tailscale_address(client_ip):
        return False
    now = time.monotonic()
    cached = _tailscale_peer_cache.get(client_ip)
    if cached and cached[1] > now:
        return cached[0]
    cli = find_tailscale_cli()
    is_peer = False
    if cli:
        try:
            proc = await asyncio.create_subprocess_exec(
                cli, "whois", client_ip,
                stdout=asyncio.subprocess.DEVNULL, stderr=asyncio.subprocess.DEVNULL)
            try:
                is_peer = (await asyncio.wait_for(proc.wait(), timeout=5)) == 0
            except asyncio.TimeoutError:
                proc.kill()
                await proc.wait()
        except OSError:
            is_peer = False
    ttl = _TAILSCALE_PEER_TTL_OK if is_peer else _TAILSCALE_PEER_TTL_FAIL
    _tailscale_peer_cache[client_ip] = (is_peer, now + ttl)
    if is_peer:
        logging.info(f"Tailscale: {client_ip} verified as a tailnet peer")
    return is_peer


async def is_trusted_client(client_ip, config):
    """Static/auto trust, or a verified Tailscale peer."""
    if is_trusted(client_ip, config):
        return True
    return await is_tailscale_peer(client_ip, config)


def is_trusted(client_ip, config):
    """Check if an IP is trusted (static config or auto-trusted)."""
    if client_ip in config["trusted_sources"]:
        return True
    if client_ip in auto_trusted_ips:
        return True
    if any(
        ipaddress.ip_address(client_ip) in ipaddress.ip_network(subnet, strict=False)
        for subnet in config["trusted_subnets"]
    ):
        return True
    return False


async def check_connection_attempts(client_ip, config, firewall):
    """Track and act on connection attempts from untrusted IPs.

    Uses async lock to protect shared state.
    """
    if is_trusted(client_ip, config):
        return

    async with connection_lock:
        current_time = time.time()
        period = config["connection_attempt_period"]

        # Clean expired entries
        expired = [
            ip for ip, attempts in connection_attempts.items()
            if current_time - attempts[-1] > period
        ]
        for ip in expired:
            del connection_attempts[ip]

        if client_ip not in connection_attempts:
            connection_attempts[client_ip] = []
        connection_attempts[client_ip].append(current_time)

        attempt_count = len(connection_attempts[client_ip])

    # Log outside lock
    if config["Log_untrusted_connection_attempts"]:
        log_msg = f"Untrusted connection attempt from {client_ip}. Count: {attempt_count}"
        logging.warning(log_msg)
        try:
            log_dir = config.get("base_log_dir") or script_home()
            log_path = os.path.join(log_dir, "untrusted_connection_attempts.log")
            with open(log_path, "a") as f:
                f.write(f"{time.strftime('%Y-%m-%d %H:%M:%S')} {log_msg}\n")
        except OSError as e:
            logging.error(f"Failed to write untrusted log: {e}")

    # Check thresholds
    if attempt_count > config["max_connection_attempts"]:
        if config["enable_firewall_ip_blocking"]:
            logging.warning(f"Blocking IP {client_ip} due to excessive attempts")
            ports = ",".join(str(p) for p in listening_ports(config))
            await firewall.block_ip(client_ip, ports)

        async with connection_lock:
            connection_attempts.pop(client_ip, None)

    # Subnet tracking
    subnet = str(ipaddress.ip_network(f"{client_ip}/24", strict=False))
    async with connection_lock:
        if subnet not in subnet_connection_attempts:
            subnet_connection_attempts[subnet] = []
        subnet_connection_attempts[subnet].append(time.time())
        subnet_count = len(subnet_connection_attempts[subnet])

    if subnet_count > config["max_connection_attempts_from_untrusted_subnet"]:
        if config["enable_subnet_connection_attempt_blocking"]:
            logging.warning(f"Blocking subnet {subnet} due to excessive attempts")
            ports = ",".join(str(p) for p in listening_ports(config))
            await firewall.block_subnet(subnet, ports)

        async with connection_lock:
            subnet_connection_attempts.pop(subnet, None)


# ---------------------------------------------------------------------------
# Auto-trust implementation
# ---------------------------------------------------------------------------


async def handle_auto_trust(client_ip, config):
    """Auto-trust: add IP to runtime trusted set after first successful connection.

    SECURITY WARNING: Auto-trust is convenient for initial setup but should
    be disabled in production. Any IP that connects will be permanently
    trusted for the server's lifetime. Use only on private networks.
    """
    if not config.get("enable_auto_trust", False):
        return

    if client_ip in auto_trusted_ips:
        return

    auto_trusted_ips.add(client_ip)
    logging.warning(
        f"AUTO-TRUST: IP {client_ip} added to trusted set. "
        f"Disable 'enable_auto_trust' in config for production use."
    )


# ---------------------------------------------------------------------------
# TLS support
# ---------------------------------------------------------------------------


class TLSInitError(RuntimeError):
    """enable_tls is true but the TLS context could not be initialized."""


def create_ssl_context(config):
    """Create an SSL context for TLS-encrypted connections.

    Returns an ssl.SSLContext if TLS is enabled, or None if enable_tls is
    false. Supports self-signed certificates (clients must trust the CA or
    disable verification on their end).

    Fails closed: if enable_tls is true but the certificate/key cannot be
    loaded, raises TLSInitError (whose message names both paths) instead
    of returning None, so no caller can silently fall back to plaintext.
    """
    if not config.get("enable_tls", False):
        return None

    cert_path = config.get("tls_cert_path", "")
    key_path = config.get("tls_key_path", "")

    try:
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.minimum_version = ssl.TLSVersion.TLSv1_2
        ctx.load_cert_chain(certfile=cert_path, keyfile=key_path)
    except (ssl.SSLError, OSError) as e:
        raise TLSInitError(
            f"enable_tls is true but the TLS certificate/key cannot be "
            f"loaded (tls_cert_path='{cert_path}', tls_key_path='{key_path}'): {e}"
        ) from e
    return ctx


def tls_is_usable(config):
    """True if TLS is enabled AND create_ssl_context() succeeds.

    Pairing info (QR code, connection file, mDNS) uses this for the
    advertised "tls" flag instead of the raw enable_tls setting. The
    server itself refuses to start when enable_tls is true and this is
    False (see main()), so the server never runs in plaintext while TLS
    is requested; CLI commands that run without the server (--pair-only,
    --connection-file) report the problem and advertise tls=false.
    """
    try:
        return create_ssl_context(config) is not None
    except TLSInitError:
        return False


# ---------------------------------------------------------------------------
# UCI option overrides (custom_variables)
# ---------------------------------------------------------------------------

# A custom_variables value of "override" means: let the client's value through.
OVERRIDE_SENTINEL = "override"


def parse_setoption(command):
    """Parse a UCI ``setoption name <id> [value <x>]`` command.

    Returns (name, value), or None if the command is not a well-formed
    setoption. Both <id> and <x> may contain spaces (e.g. "Skill Level").
    "name" and "value" are reserved UCI tokens, so the first standalone
    "value" token ends the name. value is None for button options, which
    have no value part.
    """
    tokens = command.split()
    if len(tokens) < 3 or tokens[0] != "setoption" or tokens[1] != "name":
        return None
    try:
        value_idx = tokens.index("value", 2)
    except ValueError:
        return " ".join(tokens[2:]), None     # button option
    if value_idx == 2:
        return None                           # "setoption name value ..."
    return " ".join(tokens[2:value_idx]), " ".join(tokens[value_idx + 1:])


def configured_option(name, engine_customs, global_customs):
    """custom_variables value for an option (per-engine first), or None.

    Names match ignoring case, as in UCI engines; otherwise "hash" would get
    past a fixed "Hash".
    """
    wanted = name.casefold()
    for customs in (engine_customs, global_customs):
        for key, value in customs.items():
            if key.casefold() == wanted:
                return value
    return None


# ---------------------------------------------------------------------------
# Client command filter
# ---------------------------------------------------------------------------

# Engines split a line into words in different ways: Stockfish at any ASCII
# white space, Rodent only at spaces, and Python also at non-ASCII spaces.
# Checking a client's line and then forwarding it therefore is not safe. Every
# line sent to an engine is built here from parts that were checked one by one.

# Commands sent without arguments
_PLAIN_COMMANDS = frozenset(("uci", "isready", "ucinewgame", "stop", "ponderhit", "quit"))

# Text options that only describe the game. Every other "type string" option
# is treated as naming a file on the server ("Debug Log File", "SyzygyPath",
# "EvalFile", "LogFile", ...).
SAFE_STRING_OPTIONS = frozenset(("uci_opponent", "uci_engineabout"))

_INTEGER = re.compile(r"[+-]?[0-9]{1,18}")
_MOVE = re.compile(r"[a-h][1-8][a-h][1-8][nbrqNBRQ]?|0000")
_FEN_RANK = re.compile(r"[1-8pnbrqkPNBRQK]{1,8}")
_FEN_FIELDS = [re.compile(p) for p in (  # After the board; the last ones are optional
    r"[wb]", r"-|[A-Ha-hKQkq]{1,4}", r"-|[a-h][36]", r"[0-9]{1,4}", r"[0-9]{1,4}")]
_REGISTER_WORD = re.compile(r"[A-Za-z0-9._-]{1,40}")
MAX_FEN_LENGTH = 78  # Released versions of Rodent IV have an 80 byte buffer
MAX_MOVES = 2000
MAX_TEXT_VALUE_LENGTH = 1024

EngineOption = collections.namedtuple("EngineOption", "name kind choices low high",
                                      defaults=(None, None))


def _declared_number(words, word):
    """The whole number after ``word`` in an option declaration, or None."""
    if word in words[:-1]:
        text = words[words.index(word) + 1]
        if _INTEGER.fullmatch(text):
            return int(text)
    return None


def parse_option_declaration(line):
    """Parse an engine's ``option name <id> type <t> ...`` line.

    Returns an EngineOption (choices: the values of a combo option; low and
    high: the range of a spin option), or None if the line is something else.
    """
    tokens = line.split()
    if tokens[:2] != ["option", "name"] or "type" not in tokens[3:]:
        return None
    type_idx = tokens.index("type", 3)
    if type_idx + 1 >= len(tokens):
        return None
    choices = []
    target = None
    for token in tokens[type_idx + 2:]:
        if token == "var":
            target = []
            choices.append(target)
        elif target is not None:
            target.append(token)
    kind = tokens[type_idx + 1]
    rest = tokens[type_idx + 2:] if kind == "spin" else []
    return EngineOption(" ".join(tokens[2:type_idx]), kind,
                        tuple(" ".join(words) for words in choices),
                        _declared_number(rest, "min"), _declared_number(rest, "max"))


def client_option_limit(name, cfg):
    """The largest value a client may give an option, or None: the server's
    max_threads and max_hash_mb. Engines offer up to 1024 threads and
    terabytes of hash, which one client could use to stall the machine."""
    if cfg is None:
        return None
    compact = re.sub(r"[\s_-]+", "", name).casefold()
    if compact == "threads":
        return int(cfg.get("max_threads", 0) or 0) or os.cpu_count() or 1
    if compact == "hash":
        return int(cfg.get("max_hash_mb", 0) or 0) or None
    return None


def limit_option_declaration(line, cfg):
    """An engine's option line with its max and default lowered to the
    server's limit, so that the app offers only values the server accepts."""
    option = parse_option_declaration(line)
    limit = client_option_limit(option.name, cfg) if option and option.kind == "spin" else None
    if limit is None:
        return line
    return re.sub(r"\b(max|default)(\s+)([+-]?[0-9]{1,18})\b",
                  lambda m: f"{m.group(1)}{m.group(2)}{min(int(m.group(3)), limit)}", line)


def _checked_option_value(option, value, limit=None):
    """The client's value for an option as the engine may get it.

    Returns (value, reason). The value is None if the engine must not get it;
    the reason says why a value was dropped or changed, else it is None.
    """
    name = option.name
    if value is None:
        return None, f"{name} needs a value"
    if option.kind == "spin":
        if not _INTEGER.fullmatch(value):
            return None, f"{name} needs a whole number"
        number = int(value)
        if limit is not None and number > limit:
            return str(limit), f"{name} is limited to {limit} on this server"
        if ((option.low is not None and number < option.low)
                or (option.high is not None and number > option.high)):
            return None, f"{name} must be from {option.low} to {option.high}"
        return value, None
    if option.kind == "check":
        if value.lower() in ("true", "false"):
            return value.lower(), None
        return None, f"{name} must be true or false"
    if option.kind == "combo":
        choice = next((c for c in option.choices if c.casefold() == value.casefold()), None)
        return choice, None if choice is not None else f"{name} has no such choice"
    if option.kind == "string":
        # Reserved words: engines disagree about what a second one means
        if len(value) > MAX_TEXT_VALUE_LENGTH or {"name", "value"} & set(value.split()):
            return None, f"this text cannot be used for {name}"
        return value or "<empty>", None
    return None, f"{name} cannot be set"


def _build_setoption(command, options, engine_customs, global_customs, cfg=None):
    parsed = parse_setoption(command)
    if parsed is None:
        return None, "setoption could not be read"
    option = options.get(parsed[0].casefold())
    if option is None:
        return None, f"the engine has no option {parsed[0][:40]!r}"
    if option.kind == "button":
        return f"setoption name {option.name}", None
    forced = configured_option(option.name, engine_customs, global_customs)
    if forced is not None and forced != OVERRIDE_SENTINEL:
        changed = parsed[1] is None or parsed[1].casefold() != str(forced).casefold()
        return (f"setoption name {option.name} value {forced}",
                f"{option.name} is set by the owner of this server" if changed else None)
    if (option.kind == "string" and forced != OVERRIDE_SENTINEL
            and option.name.casefold() not in SAFE_STRING_OPTIONS):
        return None, f"{option.name} is a text option, which only the server's owner can set"
    value, reason = _checked_option_value(option, parsed[1],
                                          client_option_limit(option.name, cfg))
    if value is None:
        return None, reason
    return f"setoption name {option.name} value {value}", reason


def _is_position(fields):
    """True for the fields of a FEN of standard chess. Engines rely on valid
    ones: Rodent IV reads outside its tables if there is no king."""
    if not 2 <= len(fields) <= 6 or len(" ".join(fields)) > MAX_FEN_LENGTH:
        return False
    board = fields[0]
    ranks = board.split("/")
    return (len(ranks) == 8 and board.count("K") == 1 and board.count("k") == 1
            and all(_FEN_RANK.fullmatch(rank) and
                    sum(int(c) if c.isdigit() else 1 for c in rank) == 8 for rank in ranks)
            and all(p.fullmatch(f) for p, f in zip(_FEN_FIELDS, fields[1:])))


def _build_position(args):
    moves_idx = args.index("moves") if "moves" in args else len(args)
    start, moves = args[:moves_idx], args[moves_idx + 1:]
    if start[:1] == ["fen"]:
        if not _is_position(start[1:]):
            return None
    elif start != ["startpos"]:
        return None
    if len(moves) > MAX_MOVES or not all(_MOVE.fullmatch(move) for move in moves):
        return None
    return " ".join(["position"] + start + (["moves"] + moves if moves else []))


def _build_go(args):
    """A go command with the standard arguments only. Returns (line, reason).

    An argument that cannot be used refuses the whole command. Leaving it out
    would change the search: "go movetime 2000ms" and "go perft 7" would both
    become a bare "go", which searches until it is stopped.
    """
    out = ["go"]
    i = 0
    while i < len(args):
        word = args[i]
        i += 1
        if word in ("infinite", "ponder"):
            out.append(word)
        elif word in ("wtime", "btime", "winc", "binc", "movestogo", "depth",
                      "nodes", "mate", "movetime"):
            if i >= len(args) or not _INTEGER.fullmatch(args[i]):
                return None, f"go {word} needs a whole number"
            out += [word, args[i]]
            i += 1
        elif word == "searchmoves":
            moves = []
            while i < len(args) and _MOVE.fullmatch(args[i]) and len(moves) < 500:
                moves.append(args[i])
                i += 1
            if not moves:
                return None, "go searchmoves needs moves"
            out += [word] + moves
        else:
            return None, f"go has no argument {word[:20]!r}"
    return " ".join(out), None


def check_client_command(command, options, engine_customs, global_customs, cfg=None):
    """Decide what the engine gets for one line of a client.

    Returns (line, reason). The line is None if nothing is sent. The reason
    is set when the client's command was dropped or changed, so that the
    client can be told (see notify_client), and is None otherwise.

    A client may play and analyse, not touch the server's files: only UCI
    commands pass, and setoption only for options the engine declared
    (options maps the casefolded name to an EngineOption). Text options are
    dropped unless custom_variables set them to "override"; any other value in
    custom_variables replaces the client's. With cfg, Threads and Hash are
    limited to max_threads and max_hash_mb.
    """
    command = command.replace("\t", " ")
    if not command.isascii() or not command.isprintable():
        return None, "the line is not plain text"
    tokens = command.split()
    if not tokens:
        return None, "the line is empty"
    verb, args = tokens[0], tokens[1:]
    if verb in _PLAIN_COMMANDS:
        return verb, None
    if verb == "setoption":
        return _build_setoption(command, options, engine_customs, global_customs, cfg)
    if verb == "position":
        line = _build_position(args)
        return line, None if line else "the position could not be read"
    if verb == "go":
        return _build_go(args)
    if verb == "debug" and args in (["on"], ["off"]):
        return " ".join(tokens), None
    if (verb == "register" and 1 <= len(args) <= 8
            and all(_REGISTER_WORD.fullmatch(word) for word in args)):
        return " ".join(tokens), None
    return None, f"{verb[:20]!r} is not a command a client may send"


def filter_client_command(command, options, engine_customs, global_customs, cfg=None):
    """The line to send to the engine for a client's command, or None.
    See check_client_command()."""
    return check_client_command(command, options, engine_customs, global_customs, cfg)[0]


# ---------------------------------------------------------------------------
# Token authentication
# ---------------------------------------------------------------------------


def secret_matches(given, expected):
    """Constant-time comparison of a client-supplied secret (token/PSK)."""
    if not expected:
        return False
    return hmac.compare_digest(given.encode("utf-8"), expected.encode("utf-8"))


def describe_auth_message(client_msg):
    """Loggable summary of an auth line, without any secret material."""
    verb = client_msg.split(" ", 1)[0]
    if verb not in ("AUTH", "PSK_AUTH"):
        verb = "<unrecognized>"
    return f"{verb} (len={len(client_msg)})"


async def authenticate_client(reader, writer, config):
    """Perform token-based authentication handshake.

    Protocol:
      1. Server sends: AUTH_REQUIRED\\n
      2. Client sends: AUTH <token>\\n
      3. Server sends: AUTH_OK\\n  or  AUTH_FAIL\\n

    Returns True if auth succeeds (or auth not configured).
    """
    token = config.get("auth_token", "")
    if not token:
        return True  # No auth configured

    try:
        writer.write(b"AUTH_REQUIRED\n")
        await writer.drain()

        data = await asyncio.wait_for(reader.readline(), timeout=10)
        if not data:
            return False

        client_msg = data.decode(errors="replace").strip()
        if client_msg.startswith("AUTH ") and secret_matches(client_msg[5:], token):
            writer.write(b"AUTH_OK\n")
            await writer.drain()
            return True
        else:
            writer.write(b"AUTH_FAIL\n")
            await writer.drain()
            return False
    except asyncio.TimeoutError:
        logging.warning("Auth timeout - client did not respond")
        return False
    except Exception as e:
        logging.error(f"Auth error: {e}")
        return False


# ---------------------------------------------------------------------------
# Session Manager (keeps engine alive between disconnects)
# ---------------------------------------------------------------------------


class SessionManager:
    """Manages engine process sessions across client disconnects.

    When a client disconnects, the engine process is kept alive for up to
    session_keepalive_timeout seconds. If a new client connects before the
    timeout, it reattaches to the warm engine (preserving hash tables, etc.).

    A session is attached to at most one client at a time. A client that
    connects while the session engine is in use gets its own private
    engine process, which is terminated when that client leaves. Private
    processes (including all engines when keepalive is disabled) are
    tracked too, so shutdown_all() can kill every engine.
    """

    def __init__(self):
        # engine_name -> {process, expiry_task, last_position, attached}
        self._sessions = {}
        self._private = set()  # per-client engine processes (no session)
        self._lock = asyncio.Lock()

    @staticmethod
    async def _spawn(engine_path):
        engine_dir = os.path.dirname(engine_path)
        return await asyncio.create_subprocess_exec(
            engine_path,
            stdin=asyncio.subprocess.PIPE,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.STDOUT,
            cwd=engine_dir,
        )

    async def start_private(self, engine_path):
        """Start an engine process owned by a single client (no session)."""
        proc = await self._spawn(engine_path)
        self._private.add(proc)
        return proc

    async def stop_private(self, proc):
        """Terminate a private engine process started by start_private()."""
        await _stop_engine_process(proc)
        self._private.discard(proc)

    async def get_or_create(self, engine_name, engine_path, config):
        """Get a detached warm session or create a new engine process.

        Returns (process, reattached). Creation happens under the lock, so
        concurrent connects cannot both create (and orphan) a session.
        """
        async with self._lock:
            session = self._sessions.get(engine_name)
            if session is not None and session["process"].returncode is not None:
                # Engine died while kept alive: forget the dead session
                if session["expiry_task"] is not None:
                    session["expiry_task"].cancel()
                del self._sessions[engine_name]
                session = None

            if session is not None:
                if not session["attached"]:
                    if session["expiry_task"] is not None:
                        session["expiry_task"].cancel()
                        session["expiry_task"] = None
                    session["attached"] = True
                    logging.info(f"Reattaching to warm engine session: {engine_name}")
                    return session["process"], True  # True = reattached
                # Session engine is in use by another client: never share
                # one engine process between two clients.
                logging.info(f"Engine session {engine_name} is in use; "
                             f"starting a separate engine for this client")
                return await self.start_private(engine_path), False

            proc = await self._spawn(engine_path)
            self._sessions[engine_name] = {
                "process": proc,
                "expiry_task": None,
                "last_position": None,
                "attached": True,
                "searching": False,
            }
            return proc, False

    def left_searching(self, engine_name):
        """True if the last client left the session engine searching."""
        session = self._sessions.get(engine_name)
        return bool(session and session.get("searching"))

    async def release(self, engine_name, config, process=None, searching=False):
        """Release an engine obtained from get_or_create().

        A private (overflow) process is terminated. The session process is
        detached and kept alive if keepalive > 0, otherwise terminated.
        searching: the client left a search running (see resync_engine).
        """
        if process is not None and process in self._private:
            await self.stop_private(process)
            return

        keepalive = config.get("session_keepalive_timeout", 0)
        async with self._lock:
            session = self._sessions.get(engine_name)
            if session is None:
                return
            if process is not None and session["process"] is not process:
                return
            alive = session["process"].returncode is None
            if keepalive > 0 and alive:
                session["attached"] = False
                session["searching"] = searching
                if session["expiry_task"] is not None:
                    session["expiry_task"].cancel()
                logging.info(
                    f"Engine {engine_name} released. Keeping alive for {keepalive}s"
                )
                session["expiry_task"] = asyncio.create_task(
                    self._expire_session(engine_name, keepalive, session)
                )
                return
        await self._terminate(engine_name)

    async def _expire_session(self, engine_name, timeout, session=None):
        """Terminate engine after timeout if no client reattaches."""
        await asyncio.sleep(timeout)
        async with self._lock:
            current = self._sessions.get(engine_name)
            if current is None or (session is not None and current is not session):
                return
            if current["attached"]:
                return
            # Clear our own handle so _terminate() does not cancel us
            current["expiry_task"] = None
        logging.info(f"Session keepalive expired for {engine_name}")
        await self._terminate(engine_name)

    async def _terminate(self, engine_name):
        """Terminate an engine process and remove from sessions."""
        async with self._lock:
            session = self._sessions.pop(engine_name, None)
        if session is None:
            return
        if session["expiry_task"] is not None:
            session["expiry_task"].cancel()
        await _stop_engine_process(session["process"])

    async def shutdown_all(self):
        """Terminate all session engines and all private engines."""
        async with self._lock:
            names = list(self._sessions.keys())
        for name in names:
            await self._terminate(name)
        for proc in list(self._private):
            await self.stop_private(proc)


async def _stop_engine_process(proc, timeout=5):
    """Ask an engine to quit, terminate it and reap it (kill if stuck)."""
    if proc.returncode is not None:
        return
    try:
        proc.stdin.write(b"quit\n")
        await proc.stdin.drain()
    except (BrokenPipeError, ConnectionResetError, OSError, AttributeError):
        pass
    try:
        proc.terminate()
    except (ProcessLookupError, OSError):
        pass
    try:
        await asyncio.wait_for(proc.wait(), timeout)
    except asyncio.TimeoutError:
        try:
            proc.kill()
        except (ProcessLookupError, OSError):
            pass
        try:
            await proc.wait()
        except Exception:
            pass
    except (ProcessLookupError, OSError):
        pass


# Global session manager
session_manager = SessionManager()


# ---------------------------------------------------------------------------
# Output Throttler (rate-limits info lines to client)
# ---------------------------------------------------------------------------


class OutputThrottler:
    """Rate-limits UCI info lines sent to the client.

    Only forwards info lines every throttle_ms milliseconds, unless the
    depth changes (tracked per multipv line) or it's a non-info line
    (bestmove, readyok, etc.). When throttle_ms is 0, all lines pass
    through unfiltered.

    Throttled lines are kept as "pending" (latest per multipv index) and
    must never be silently dropped: the caller flushes them with
    take_pending() before forwarding a non-info line and whenever the
    engine has been quiet for flush_delay() seconds. Otherwise the final
    info line of a search (for example a mate score found during
    "go infinite", after which the engine goes silent) never reaches
    the client.
    """

    def __init__(self, throttle_ms):
        self.throttle_ms = throttle_ms
        self.last_send_time = 0
        self.last_depth = {}   # multipv index -> last forwarded depth
        self._pending = {}     # multipv index -> latest throttled line

    @property
    def pending_info(self):
        """The most recent throttled line, or None."""
        if not self._pending:
            return None
        return next(reversed(self._pending.values()))

    def should_forward(self, line):
        """Returns True if this line should be forwarded to the client."""
        if self.throttle_ms <= 0:
            return True

        # Always forward non-info lines immediately. Callers should send
        # take_pending() first so the final info lines are not lost.
        if not line.startswith("info "):
            self._pending.clear()
            return True

        mpv = self._extract_int(line, "multipv") or 1
        now = time.time() * 1000

        # Check if depth changed for this multipv line
        current_depth = self._extract_depth(line)
        if current_depth is not None and current_depth != self.last_depth.get(mpv):
            self.last_depth[mpv] = current_depth
            self.last_send_time = now
            self._pending.pop(mpv, None)
            return True

        # Time-based throttle
        if now - self.last_send_time >= self.throttle_ms:
            self.last_send_time = now
            self._pending.pop(mpv, None)
            return True

        # Store as pending (flushed later by the caller)
        self._pending.pop(mpv, None)   # keep insertion order = recency
        self._pending[mpv] = line
        return False

    def take_pending(self):
        """Return and clear all pending lines, ordered by multipv index."""
        lines = [self._pending[k] for k in sorted(self._pending)]
        self._pending.clear()
        if lines:
            self.last_send_time = time.time() * 1000
        return lines

    def flush_delay(self):
        """Seconds until pending lines should be flushed, or None if none."""
        if not self._pending:
            return None
        remaining = self.throttle_ms - (time.time() * 1000 - self.last_send_time)
        return max(0.001, remaining / 1000.0)

    @staticmethod
    def _extract_int(line, key):
        parts = line.split()
        for i, part in enumerate(parts):
            if part == key and i + 1 < len(parts):
                try:
                    return int(parts[i + 1])
                except ValueError:
                    return None
        return None

    def _extract_depth(self, line):
        """Extract 'depth N' value from UCI info string."""
        parts = line.split()
        for i, part in enumerate(parts):
            if part == "depth" and i + 1 < len(parts):
                try:
                    return int(parts[i + 1])
                except ValueError:
                    pass
        return None


# ---------------------------------------------------------------------------
# Client handler
# ---------------------------------------------------------------------------


# Number of clients currently holding an engine, across ALL listeners
# (per-engine ports, single-port server and relay). Enforces max_connections.
active_engine_clients = 0


async def resync_engine(engine_process, searching=False, timeout=10):
    """Bring a reattached warm engine back to a clean, idle state.

    The previous client may have left a search running ("go infinite"),
    and its output (info lines, bestmove) may still be buffered. Send
    stop + isready and discard everything up to readyok -- and, if a
    search was running, also up to its bestmove (engines such as
    Stockfish answer isready from the UCI thread, so readyok can come
    before the search thread prints bestmove). The new client never
    receives the previous client's output.
    Returns True if the engine answered in time.
    """
    async def _discard_until_readyok():
        need_bestmove = searching
        ready = False
        while True:
            line = await engine_process.stdout.readline()
            if not line:
                return False
            line = line.strip()
            if line == b"readyok":
                ready = True
            elif line.startswith(b"bestmove"):
                need_bestmove = False
            if ready and not need_bestmove:
                return True

    try:
        engine_process.stdin.write(b"stop\nisready\n")
        await engine_process.stdin.drain()
        return await asyncio.wait_for(_discard_until_readyok(), timeout)
    except (asyncio.TimeoutError, ConnectionError, OSError):
        return False


MAX_CLIENT_EVENTS = 20
client_events = None    # Newest last. main() makes it a list
_client_events_saved = 0.0


def client_events_path(config):
    """File with the last clients, next to the PID file."""
    return os.path.splitext(config.get("pid_file", "chess-uci-server.pid"))[0] + "-clients.json"


def record_client(writer, config, result, engine=""):
    """Remember who connected ("connected") or was turned away (the reason).

    The up and doctor commands run in another process and read this from a
    file, so they can tell the user whether the app got through.
    """
    global _client_events_saved
    if client_events is None:
        return
    peer = writer.get_extra_info("peername")
    own = writer.get_extra_info("sockname")
    ip = "relay" if config.get("_via_relay") else (peer[0] if peer else "unknown")
    if ip != "relay" and own and ip == own[0]:
        return  # This machine itself, e.g. the checks of the doctor command
    event = {"ip": ip, "result": result, "engine": engine, "time": time.time()}
    repeated = bool(client_events) and all(
        client_events[-1][key] == event[key] for key in ("ip", "result", "engine"))
    if repeated:
        client_events.pop()
    client_events.append(event)
    del client_events[:-MAX_CLIENT_EVENTS]
    if result != "connected" and event["time"] - _client_events_saved < 1:
        return  # Someone hammering on the port must not keep the disk busy
    _client_events_saved = event["time"]
    try:
        write_private_json(client_events, client_events_path(config))
    except OSError as e:
        logging.debug(f"Could not save the list of clients: {e}")


async def refuse_client(writer, config, result, word):
    """Turn a client away: remember why, tell the client, and close.

    The app shows the reason to the user. Other clients ignore the line, which
    is valid UCI. Clients on the internet get no answer, so that a scan does
    not find out what runs here.
    """
    record_client(writer, config, result)
    peer = writer.get_extra_info("peername")
    if config.get("_via_relay") or (peer and _is_private_network(peer[0].split("%")[0])):
        try:
            writer.write(f"info string Chess-UCI-Server refused {word}\n".encode())
            await asyncio.wait_for(writer.drain(), 5)
        except (OSError, asyncio.TimeoutError):
            pass
    writer.close()


# What this server understands beyond plain UCI, announced as
# "protocol=2 caps=ping,limits" on the AUTH_REQUIRED line and in a SERVER line
# of the ENGINE_LIST reply. Clients of every version read those two by their
# first word and skip the rest. A server that announces nothing is version 1.
#   ping    a client's line "PING" is answered with "PONG"; the engine never
#           sees it. The app uses it to notice a connection that died silently
#   limits  "info string server: ..." tells the client when a command was
#           dropped or changed
PROTOCOL_VERSION = 2
SERVER_CAPABILITIES = ("ping", "limits")
MAX_NOTICES = 20            # per connection, so that a client cannot make the server talk
NOTICE_BUFFER_LIMIT = 65536  # no notice or PONG for a client that does not read


def protocol_announcement():
    return f"protocol={PROTOCOL_VERSION} caps={','.join(SERVER_CAPABILITIES)}"


def send_to_client(writer, line):
    """Queue a line of the server itself for the client, unless the client has
    stopped reading. There is no drain(): the task that forwards the engine's
    output drains the same writer, and Python before 3.11 allows one waiter."""
    try:
        if writer.transport.get_write_buffer_size() > NOTICE_BUFFER_LIMIT:
            return False
        writer.write(line.encode() + b"\n")
        return True
    except (ConnectionError, OSError, RuntimeError, AttributeError):
        return False


def notify_client(writer, text):
    """Tell the client something as a UCI "info string" line, which every GUI
    accepts. The word "server:" marks it as coming from here, not the engine."""
    return send_to_client(writer, f"info string server: {text}")


async def client_handler(reader, writer, engine_path, log_file, engine_name,
                         config, firewall):
    """Handle a single client connection."""
    global active_engine_clients
    peername = writer.get_extra_info('peername')
    client_ip = peername[0] if peername else "unknown"
    logging.info(f"Connection opened from {client_ip}")

    # Trust check (with auto-trust support)
    if config.get("enable_trusted_sources", False):
        if not await is_trusted_client(client_ip, config):
            # If auto-trust enabled, trust this IP going forward
            if config.get("enable_auto_trust", False):
                await handle_auto_trust(client_ip, config)
            else:
                logging.warning(f"Rejected untrusted connection from {client_ip}")
                await refuse_client(writer, config, "address not allowed", "address")
                await check_connection_attempts(client_ip, config, firewall)
                return

    # Authentication (after trust check, before engine spawn)
    if auth_credentials(config):
        admitted = await authenticate_client_multi(reader, writer, config)
        if not admitted:
            if admitted is False:  # None: it came to pair
                logging.warning(f"Auth failed for {client_ip}")
                record_client(writer, config, "wrong or missing token")
            writer.close()
            return
        logging.info(f"Auth succeeded for {client_ip}")

    # max_connections: one shared limit for every listener (no await
    # between the check and the increment, so it is race-free)
    if active_engine_clients >= MAX_CONNECTIONS:
        logging.warning(f"Rejected {client_ip}: max_connections "
                        f"({MAX_CONNECTIONS}) reached")
        await refuse_client(writer, config, "too many clients (max_connections)", "full")
        return
    active_engine_clients += 1
    detect_vanished_client(writer)

    inactivity_timeout = config.get("inactivity_timeout", 900)
    heartbeat_interval = config.get("heartbeat_time", 300)
    last_activity_time = time.time()
    searching = False  # True between "go" and "bestmove"
    search_serial = 0  # Counts the go commands, for max_search_seconds
    max_search = config.get("max_search_seconds", 0) or 0
    search_guard = None
    notices = 0

    def notify(text):
        nonlocal notices
        notices += 1
        if notices <= MAX_NOTICES:
            notify_client(writer, text)

    async def check_inactivity():
        # Client input, engine output and a running search all count as
        # activity, so a silent "go infinite" analysis is not cut off.
        while True:
            await asyncio.sleep(min(60, inactivity_timeout))
            if searching:
                continue
            if time.time() - last_activity_time > inactivity_timeout:
                logging.warning(f"Connection to {client_ip} closed due to inactivity")
                notify_client(writer, f"closing after {int(inactivity_timeout)} seconds "
                                      f"without activity")
                writer.close()
                return

    async def limit_search(serial):
        # max_search_seconds: the engine answers "stop" with its best move, so
        # the client gets a result instead of waiting.
        await asyncio.sleep(max_search)
        if searching and serial == search_serial:
            logging.info(f"Stopping the search of {client_ip} after {max_search} s "
                         f"(max_search_seconds)")
            notify(f"search stopped after {max_search} seconds, the limit of this server")
            await process_command("stop")

    inactivity_task = (asyncio.create_task(check_inactivity())
                       if inactivity_timeout > 0 else None)
    heartbeat_task = None
    loop_tasks = []
    engine_process = None
    use_session = config.get("session_keepalive_timeout", 0) > 0

    try:
        logging.info(f"Starting engine {engine_name} for {client_ip}")

        # Use session manager if keepalive is configured
        if use_session:
            engine_process, reattached = await session_manager.get_or_create(
                engine_name, engine_path, config
            )
            if reattached and not await resync_engine(
                    engine_process, session_manager.left_searching(engine_name)):
                logging.warning(f"Warm engine {engine_name} did not answer "
                                f"isready; starting a fresh engine")
                try:
                    engine_process.kill()
                    await engine_process.wait()
                except ProcessLookupError:
                    pass
                await session_manager.release(engine_name, config, engine_process)
                engine_process = None
                engine_process, reattached = await session_manager.get_or_create(
                    engine_name, engine_path, config
                )
        else:
            engine_process = await session_manager.start_private(engine_path)

        # Output throttler
        throttle_ms = config.get("info_throttle_ms", 0)
        throttler = OutputThrottler(throttle_ms)

        async def process_command(command):
            """Send a command to the engine process."""
            try:
                engine_process.stdin.write(f"{command}\n".encode())
                await engine_process.stdin.drain()
                if config["enable_uci_log"]:
                    with open(log_file, "a") as f:
                        f.write(f"Client: {command}\n")
                if config["detailed_log_verbosity"]:
                    logging.debug(f"Client -> Engine: {command}")
            except Exception as e:
                logging.error(f"Error sending to engine: {e}")

        # UCI initialization
        await process_command("uci")

        # Options the engine declares; clients may set only these.
        engine_options = {}

        # Read until uciok (with 30-second timeout to avoid hanging on
        # broken engines that never respond, which would block the relay)
        UCIOK_TIMEOUT = 30
        got_uciok = False
        while True:
            try:
                data = await asyncio.wait_for(
                    engine_process.stdout.readline(), timeout=UCIOK_TIMEOUT)
            except asyncio.TimeoutError:
                logging.error(f"Engine {engine_name} did not send uciok within "
                              f"{UCIOK_TIMEOUT}s (path: {engine_path}) — killing")
                try:
                    engine_process.kill()
                    await engine_process.wait()
                except Exception:
                    pass
                writer.close()
                return
            if not data:
                break
            decoded = data.decode(errors="replace").strip()
            declared = parse_option_declaration(decoded)
            if declared:
                engine_options[declared.name.casefold()] = declared
                limited = limit_option_declaration(decoded, config)
                if limited != decoded:
                    data = (limited + "\n").encode()
            writer.write(data)
            await writer.drain()
            if config["enable_uci_log"]:
                with open(log_file, "a") as f:
                    f.write(f"Engine: {decoded}\n")
            if config["detailed_log_verbosity"]:
                logging.debug(f"Engine -> Client: {decoded}")
            if "uciok" in decoded:
                got_uciok = True
                break

        if not got_uciok:
            rc = engine_process.returncode
            logging.error(f"Engine {engine_name} exited before uciok "
                          f"(exit code: {rc}, path: {engine_path})")
            writer.close()
            return

        record_client(writer, config, "connected", engine_name)

        # Apply the server's custom variables: global ones where the engine
        # has the option, then per-engine ones.
        engine_customs = ALL_ENGINES.get(engine_name, {}).get("custom_variables", {})
        overridden = {name.casefold() for name in engine_customs}
        startup_options = {
            name: value for name, value in CUSTOM_VARIABLES.items()
            if name.casefold() in engine_options and name.casefold() not in overridden}
        startup_options.update(engine_customs)
        for opt_name, opt_value in startup_options.items():
            if opt_value == OVERRIDE_SENTINEL:
                continue   # client decides; nothing to send at startup
            await process_command(f"setoption name {opt_name} value {opt_value}")

        # Start heartbeat (sends isready to engine, not ping to client).
        # Each heartbeat isready produces a readyok the client never asked
        # for; count them so process_engine_responses() can swallow them.
        heartbeat_pending = 0

        def on_heartbeat():
            nonlocal heartbeat_pending
            heartbeat_pending += 1

        if heartbeat_interval > 0:
            heartbeat_task = asyncio.create_task(
                heartbeat(writer, engine_process, heartbeat_interval, on_heartbeat,
                          lambda: searching)
            )

        async def process_client_commands():
            nonlocal last_activity_time, searching, search_serial, search_guard
            ignored_commands = 0
            while True:
                try:
                    data = await asyncio.wait_for(reader.readline(), timeout=60)
                    if not data:
                        break

                    last_activity_time = time.time()
                    client_data = data.decode(errors="replace").strip()
                    commands = client_data.split('\n')

                    for command in commands:
                        command = command.strip()
                        if not command:
                            continue

                        if command == "PING":
                            send_to_client(writer, "PONG")  # see SERVER_CAPABILITIES
                            continue

                        allowed, reason = check_client_command(
                            command, engine_options, engine_customs, CUSTOM_VARIABLES,
                            config)
                        if allowed is None:
                            ignored_commands += 1
                            if ignored_commands <= 5:  # a client must not fill the log
                                logging.warning(f"Ignored command from {client_ip}: "
                                                f"{command[:80]!r} ({reason})")
                            notify(f"not forwarded: {reason}")
                            continue
                        if reason:
                            notify(reason)

                        if allowed.split(None, 1)[0] == "go":
                            searching = True
                            search_serial += 1
                            if max_search > 0:
                                if search_guard is not None:
                                    search_guard.cancel()
                                search_guard = asyncio.create_task(
                                    limit_search(search_serial))
                        await process_command(allowed)

                except asyncio.TimeoutError:
                    # TCP reports a vanished client as a TimeoutError too. Every
                    # later read then fails at once, so do not keep waiting.
                    if reader.exception() is not None:
                        logging.warning(f"Lost connection to {client_ip}")
                        break
                    continue  # Timeout is normal, keep waiting
                except ConnectionResetError:
                    logging.warning(f"Connection reset from {client_ip}")
                    break
                except Exception as e:
                    logging.error(f"Error processing client command from {client_ip}: {e}")
                    break

        async def flush_pending_info():
            pending = throttler.take_pending()
            if pending:
                writer.write("".join(p + "\n" for p in pending).encode())
                await writer.drain()

        async def process_engine_responses():
            nonlocal last_activity_time, searching, heartbeat_pending
            while True:
                try:
                    # Wake up early if throttled info lines are waiting,
                    # so they are delivered even if the engine goes quiet.
                    delay = throttler.flush_delay()
                    try:
                        data = await asyncio.wait_for(
                            engine_process.stdout.readline(),
                            timeout=60 if delay is None else delay,
                        )
                    except asyncio.TimeoutError:
                        await flush_pending_info()
                        continue
                    if not data:
                        await flush_pending_info()
                        logging.warning(f"Engine {engine_name} exited; "
                                        f"closing connection to {client_ip}")
                        break
                    # Replies to our heartbeat count too, so that a player who
                    # thinks for a long time stays connected. Clients that are
                    # gone are found by TCP, see detect_vanished_client().
                    last_activity_time = time.time()
                    decoded = data.decode(errors="replace").strip()
                    if decoded == "readyok" and heartbeat_pending > 0:
                        heartbeat_pending -= 1  # reply to our heartbeat
                        continue
                    if decoded.startswith("bestmove"):
                        searching = False
                    elif decoded.startswith("option "):
                        # The client's own "uci" makes the engine list its
                        # options again; the limits apply to every listing.
                        limited = limit_option_declaration(decoded, config)
                        if limited != decoded:
                            data = (limited + "\n").encode()
                    # Deliver throttled info lines before bestmove etc.
                    if not decoded.startswith("info "):
                        await flush_pending_info()
                    # Apply output throttling
                    if throttler.should_forward(decoded):
                        writer.write(data)
                        await writer.drain()
                    if config["enable_uci_log"]:
                        with open(log_file, "a") as f:
                            f.write(f"Engine: {decoded}\n")
                    if config["detailed_log_verbosity"]:
                        logging.debug(f"Engine -> Client: {decoded}")
                except asyncio.TimeoutError:
                    # Engine timeouts are handled above, so writing failed
                    logging.warning(f"Lost connection to {client_ip}")
                    break
                except ConnectionResetError:
                    logging.warning(f"Connection reset while sending to {client_ip}")
                    break
                except Exception as e:
                    logging.error(f"Engine response error for {client_ip}: {e}")
                    break

        # Run until the client leaves, the engine exits or the connection
        # goes inactive; then stop the rest (the engine is terminated or
        # handed back to the session manager in the finally block).
        loop_tasks = [
            asyncio.create_task(process_client_commands()),
            asyncio.create_task(process_engine_responses()),
        ]
        if inactivity_task is not None:
            loop_tasks.append(inactivity_task)
        await asyncio.wait(loop_tasks, return_when=asyncio.FIRST_COMPLETED)

    except ConnectionResetError:
        logging.warning(f"Client {client_ip} disconnected")
    except asyncio.IncompleteReadError:
        logging.warning(f"Incomplete read from {client_ip}")
    except asyncio.TimeoutError:
        logging.warning(f"Connection timeout for {client_ip}")
    except Exception as e:
        logging.error(f"Error in client_handler for {client_ip}: {e}")
    finally:
        active_engine_clients -= 1
        if inactivity_task is not None:
            inactivity_task.cancel()
        if heartbeat_task:
            heartbeat_task.cancel()
        if search_guard is not None:
            search_guard.cancel()
        for task in loop_tasks:
            task.cancel()
        if loop_tasks:
            await asyncio.gather(*loop_tasks, return_exceptions=True)
        if engine_process:
            if use_session:
                if searching and engine_process.returncode is None:
                    # The client left during a search ("go infinite" from a
                    # phone that lost its network). Stop it now: an engine
                    # kept for the next connection must not go on using the
                    # CPU. resync_engine() discards the best move it prints.
                    try:
                        engine_process.stdin.write(b"stop\n")
                        await asyncio.wait_for(engine_process.stdin.drain(), 2)
                    except (ConnectionError, OSError, asyncio.TimeoutError,
                            AttributeError):
                        pass
                await session_manager.release(engine_name, config, engine_process,
                                              searching=searching)
            else:
                await session_manager.stop_private(engine_process)
        if not writer.is_closing():
            writer.close()
            try:
                await asyncio.wait_for(writer.wait_closed(), 5)
            except (ConnectionError, OSError, asyncio.TimeoutError):
                pass
        logging.info(f"Connection closed for {client_ip}")


async def _run_tracked_client(clients, writer, handler_coro):
    """Run a connection handler registered in *clients* (task -> writer),
    so that stopping the server can close the connection."""
    task = asyncio.current_task()
    clients[task] = writer
    try:
        await handler_coro
    finally:
        clients.pop(task, None)


async def close_client_connections(clients, timeout=10):
    """Close every tracked client connection and wait for its handler
    (which terminates or releases the client's engine)."""
    tasks = list(clients)
    for task, writer in list(clients.items()):
        try:
            writer.close()
        except Exception:
            pass
        task.cancel()
    if tasks:
        await asyncio.wait(tasks, timeout=timeout)


async def _serve_until_cancelled(server, clients):
    """Serve until cancelled, then close the listener AND all clients.

    Server.serve_forever() / "async with server" wait, on cancellation,
    until every client has disconnected by itself, so shutdown hung for
    as long as any client stayed connected.
    """
    try:
        await asyncio.Event().wait()
    finally:
        server.close()
        await close_client_connections(clients)
        try:
            await asyncio.wait_for(server.wait_closed(), 5)
        except asyncio.TimeoutError:
            pass


# ---------------------------------------------------------------------------
# Server lifecycle
# ---------------------------------------------------------------------------


async def start_server(host, port, engine_path, log_file, engine_name,
                       config, firewall, ssl_ctx=None):
    """Start a TCP server for a single engine."""
    retries = 5
    while retries > 0:
        try:
            clients = {}
            server = await asyncio.start_server(
                lambda r, w: _run_tracked_client(clients, w, client_handler(
                    r, w, engine_path, log_file, engine_name, config, firewall
                )),
                host, port,
                ssl=ssl_ctx,
            )
            addr = server.sockets[0].getsockname()
            tls_status = " (TLS)" if ssl_ctx else ""
            logging.info(f"Listening on {addr[0]}:{addr[1]} for engine {engine_name}{tls_status}")

            await _serve_until_cancelled(server, clients)
            break
        except asyncio.CancelledError:
            logging.info(f"Server for {engine_name} shutting down")
            break
        except Exception as e:
            retries -= 1
            logging.error(f"Error starting server for {engine_name}: {e}")
            if retries > 0:
                logging.info("Retrying in 5 seconds...")
                await asyncio.sleep(5)
            else:
                logging.error(f"Max retries reached for {engine_name}")
                break


async def multiplex_handler(reader, writer, config, firewall, ssl_ctx=None):
    """Handle a client on the single-port multiplexed server.

    Performs trust check + auth, then engine negotiation:
    - If client sends ENGINE_LIST: respond with available engines, wait for SELECT_ENGINE
    - If client sends anything else (e.g. 'uci'): use default engine

    Then delegates to client_handler() with the resolved engine.
    """
    peername = writer.get_extra_info('peername')
    client_ip = peername[0] if peername else "unknown"

    # Trust check
    if config.get("enable_trusted_sources", False):
        if not await is_trusted_client(client_ip, config):
            if config.get("enable_auto_trust", False):
                await handle_auto_trust(client_ip, config)
            else:
                logging.warning(f"Multiplex: Rejected untrusted connection from {client_ip}")
                await refuse_client(writer, config, "address not allowed", "address")
                await check_connection_attempts(client_ip, config, firewall)
                return

    # Authentication
    if auth_credentials(config):
        admitted = await authenticate_client_multi(reader, writer, config)
        if not admitted:
            if admitted is False:  # None: it came to pair
                logging.warning(f"Multiplex: Auth failed for {client_ip}")
                record_client(writer, config, "wrong or missing token")
            writer.close()
            return

    else:
        # A UCI-compatible informational line lets clients with saved credentials
        # distinguish an auth-disabled server from a delayed AUTH_REQUIRED.
        writer.write(b"info string Chess-UCI-Server auth disabled\n")
        await writer.drain()

    # Engine negotiation: read first line
    try:
        data = await asyncio.wait_for(reader.readline(), timeout=30)
        if not data:
            writer.close()
            return
        first_line = data.decode().strip()
    except asyncio.TimeoutError:
        logging.warning(f"Multiplex: Timeout waiting for first command from {client_ip}")
        writer.close()
        return

    engine_name = config.get("default_engine", "")
    if not engine_name and ALL_ENGINES:
        engine_name = next(iter(ALL_ENGINES))

    if first_line == "ENGINE_LIST":
        # Send sorted engine list
        for name in sorted(ALL_ENGINES.keys()):
            writer.write(f"ENGINE {name}\n".encode())
        # Clients of every version skip lines they do not know here
        writer.write(f"SERVER {protocol_announcement()}\n".encode())
        writer.write(b"ENGINES_END\n")
        await writer.drain()

        # Wait for SELECT_ENGINE
        try:
            sel_data = await asyncio.wait_for(reader.readline(), timeout=30)
            if not sel_data:
                writer.close()
                return
            sel_line = sel_data.decode().strip()
        except asyncio.TimeoutError:
            writer.close()
            return

        if sel_line.startswith("SELECT_ENGINE "):
            requested = sel_line[len("SELECT_ENGINE "):]
            if requested in ALL_ENGINES:
                engine_name = requested
                writer.write(b"ENGINE_SELECTED\n")
                await writer.drain()
                logging.info(f"Multiplex: {client_ip} selected engine '{engine_name}'")
            else:
                writer.write(f"ENGINE_ERROR unknown engine\n".encode())
                await writer.drain()
                logging.warning(f"Multiplex: {client_ip} requested unknown engine '{requested}'")
                writer.close()
                return
        elif sel_line == "quit":
            writer.close()  # The client only wanted the list
            return
        else:
            # Not a SELECT_ENGINE command — treat as default engine + first UCI command
            # We consumed the line, but client_handler sends its own 'uci' at line 1125
            logging.info(f"Multiplex: {client_ip} sent '{sel_line}' instead of SELECT_ENGINE, "
                         f"using default engine '{engine_name}'")
    else:
        # Old client or immediate UCI — use default engine
        # The first_line (likely 'uci') was consumed; client_handler will send its own
        logging.info(f"Multiplex: {client_ip} using default engine '{engine_name}' "
                     f"(first line: '{first_line}')")

    if engine_name not in ALL_ENGINES:
        logging.error(f"Multiplex: No engine available for {client_ip}")
        writer.close()
        return

    details = ALL_ENGINES[engine_name]
    base_log_dir = config.get("base_log_dir", "") or script_home()
    log_file = os.path.join(base_log_dir, f"communication_log_{engine_name}.txt")

    # Delegate to client_handler (trust/auth already done, so we skip those in client_handler
    # by passing config with enable_trusted_sources=False for this invocation)
    inner_config = dict(config)
    inner_config["enable_trusted_sources"] = False
    inner_config["auth_token"] = ""
    inner_config["psk_key"] = ""
    inner_config["auth_method"] = "none"

    await client_handler(reader, writer, details["path"], log_file,
                         engine_name, inner_config, firewall)


async def start_multiplex_server(host, port, config, firewall, ssl_ctx=None):
    """Start a single-port server that multiplexes all engines."""
    retries = 5
    while retries > 0:
        try:
            clients = {}
            server = await asyncio.start_server(
                lambda r, w: _run_tracked_client(
                    clients, w, multiplex_handler(r, w, config, firewall, ssl_ctx)),
                host, port,
                ssl=ssl_ctx,
            )
            addr = server.sockets[0].getsockname()
            tls_status = " (TLS)" if ssl_ctx else ""
            engine_count = len(ALL_ENGINES)
            logging.info(
                f"Single-port server listening on {addr[0]}:{addr[1]}{tls_status} "
                f"({engine_count} engines available)"
            )

            await _serve_until_cancelled(server, clients)
            break
        except asyncio.CancelledError:
            logging.info("Single-port server shutting down")
            break
        except Exception as e:
            retries -= 1
            logging.error(f"Error starting single-port server: {e}")
            if retries > 0:
                logging.info("Retrying in 5 seconds...")
                await asyncio.sleep(5)
            else:
                logging.error("Max retries reached for single-port server")
                break


async def _open_relay_connection(host, port):
    """Like asyncio.open_connection(), but the returned stream is a
    *server-side* stream: StreamWriter.start_tls() picks its TLS role
    from whether the protocol has a client_connected_cb, and streams from
    open_connection() always handshake as the TLS client. The relay link
    is outbound, but on it we are the TLS server.
    """
    loop = asyncio.get_running_loop()
    connected = loop.create_future()

    def on_connected(r, w):
        if not connected.done():
            connected.set_result((r, w))

    reader = asyncio.StreamReader(loop=loop)
    await loop.create_connection(
        lambda: asyncio.StreamReaderProtocol(reader, on_connected, loop=loop),
        host, port)
    return await connected


async def relay_start_tls(reader, writer, ssl_ctx, handshake_timeout=30):
    """Upgrade a paired relay stream to TLS as the server side.

    Relay TLS contract (after the relay sent us PAIRED):
      1. server -> client (plaintext): TLS_READY\n
      2. the client, which sends nothing before it has read TLS_READY,
         starts the TLS handshake; the server handshakes as TLS server.
      3. the normal protocol (AUTH..., uci) continues over TLS.
    *writer* must come from _open_relay_connection().
    """
    writer.write(b"TLS_READY\n")
    await writer.drain()
    # Bytes already buffered here would be plaintext the client sent
    # before TLS_READY: start_tls() would never see them, so the
    # handshake could not work. Refuse rather than hang.
    if getattr(reader, "_buffer", None):
        raise ConnectionError("client sent data before TLS_READY")
    await writer.start_tls(ssl_ctx, ssl_handshake_timeout=handshake_timeout)


async def relay_listener(engine_name, engine_path, log_file, config, firewall,
                         relay_host, relay_port, session_id, ssl_ctx=None):
    """Connect to relay server as the 'server' role, bridging clients to the engine.

    Registers with the relay using SESSION <id> server, waits for a client
    to connect via the relay, then passes the relay reader/writer to the
    appropriate handler for transparent UCI proxying.

    For single-port mode (engine_name="_multiplex"), delegates to
    multiplex_handler() which handles ENGINE_LIST/SELECT_ENGINE negotiation.
    For per-engine mode, delegates directly to client_handler().

    Reconnects automatically after each client disconnects or on errors.

    If TLS is active (ssl_ctx not None), the paired stream is upgraded to
    TLS after sending a plaintext TLS_READY line (see relay_start_tls()).

    A keepalive timeout (RELAY_KEEPALIVE_SEC) ensures the relay connection is
    refreshed periodically even when no clients connect.  Without this, idle
    TCP connections are silently dropped by NAT/firewalls (typically 30-60 min)
    and the server never learns the session is dead.
    """
    RELAY_KEEPALIVE_SEC = 300  # 5 minutes — reconnect if no client pairs
    is_multiplex = (engine_name == "_multiplex")
    while True:
        try:
            logging.info(f"Relay: Connecting to {relay_host}:{relay_port} "
                         f"for {engine_name} (session {session_id[:6]}...)")
            if ssl_ctx is not None:
                reader, writer = await _open_relay_connection(relay_host, relay_port)
            else:
                reader, writer = await asyncio.open_connection(relay_host, relay_port)

            # Register as server role
            writer.write(f"SESSION {session_id} server\n".encode())
            await writer.drain()

            # Wait for REGISTERED
            response = await asyncio.wait_for(reader.readline(), timeout=10)
            if not response:
                raise ConnectionError("Relay closed connection during registration")
            resp_text = response.decode().strip()
            if resp_text.startswith("ERROR"):
                raise ConnectionError(f"Relay registration failed: {resp_text}")
            if resp_text != "REGISTERED":
                raise ConnectionError(f"Unexpected relay response: {resp_text}")

            logging.info(f"Relay: Registered session {session_id[:6]}... for {engine_name}")

            # Wait for PAIRED (client connected), with keepalive timeout.
            # If no client pairs within RELAY_KEEPALIVE_SEC, disconnect and
            # re-register to refresh the TCP connection (prevents NAT/firewall
            # from silently dropping the idle connection).
            try:
                paired = await asyncio.wait_for(
                    reader.readline(), timeout=RELAY_KEEPALIVE_SEC)
            except asyncio.TimeoutError:
                logging.info(f"Relay: Keepalive timeout ({RELAY_KEEPALIVE_SEC}s) "
                             f"for {engine_name}, reconnecting")
                writer.close()
                continue
            if not paired:
                raise ConnectionError("Relay closed connection while waiting for client")
            paired_text = paired.decode().strip()
            if paired_text != "PAIRED":
                raise ConnectionError(f"Unexpected relay paired response: {paired_text}")

            logging.info(f"Relay: Client paired for {engine_name} via relay")

            try:
                # TLS over the relay (same as on the direct ports): tell the
                # client we are ready, then handshake as the TLS server.
                # The client sends nothing until it has read TLS_READY.
                if ssl_ctx is not None:
                    try:
                        await relay_start_tls(reader, writer, ssl_ctx)
                    except (OSError, ConnectionError) as e:
                        logging.warning(f"Relay: TLS handshake failed for "
                                        f"{engine_name}: {e}")
                        continue
                    logging.info(f"Relay: TLS established for {engine_name}")

                # Hand off to the appropriate handler.
                # Bypass IP trust checks — peername is the relay server, not
                # the actual client.  Session-ID already authenticates the link.
                relay_config = dict(config)
                relay_config["enable_trusted_sources"] = False
                relay_config["_via_relay"] = True
                if is_multiplex:
                    await multiplex_handler(reader, writer, relay_config, firewall, ssl_ctx)
                else:
                    await client_handler(reader, writer, engine_path, log_file,
                                         engine_name, relay_config, firewall)
            finally:
                if not writer.is_closing():
                    writer.close()

            logging.info(f"Relay: Client disconnected from {engine_name}")

        except asyncio.CancelledError:
            logging.info(f"Relay: Listener cancelled for {engine_name}")
            break
        except (ConnectionError, OSError) as e:
            logging.warning(f"Relay: Error for {engine_name}: {e}. Retrying in 10s...")
            await asyncio.sleep(10)
        except Exception as e:
            logging.error(f"Relay: Unexpected error for {engine_name}: {e}. Retrying in 10s...")
            await asyncio.sleep(10)


def log_startup_summary(config, upnp_results, relay_sessions, zc, mdns_services,
                        tls_active=None):
    """Log a boxed connectivity summary at server startup."""
    host_ip = get_local_ip()
    single_port = config.get("enable_single_port", False)
    base_port = config.get("base_port", 9998)

    # LAN info
    if single_port:
        lan_str = f"{host_ip}:{base_port} (single-port)"
    else:
        ports = sorted(set(d["port"] for d in ALL_ENGINES.values()))
        if len(ports) == 1:
            lan_str = f"{host_ip}:{ports[0]}"
        else:
            lan_str = f"{host_ip}:{ports[0]}-{ports[-1]} ({len(ports)} ports)"

    # mDNS status
    if zc and mdns_services:
        mdns_str = f"ACTIVE ({len(mdns_services)} service{'s' if len(mdns_services) != 1 else ''} advertised)"
    elif config.get("enable_mdns", False):
        mdns_str = "FAILED (see the mDNS message above)"
    else:
        mdns_str = "disabled"

    # UPnP status
    if upnp_results:
        active = [(k, v) for k, v in upnp_results.items() if v[0]]
        if active:
            name, (ext_ip, ext_port) = active[0]
            label = f" ({name})" if name != "_server" else " (server)"
            upnp_str = f"{ext_ip}:{ext_port}{label}"
        else:
            upnp_str = "FAILED (no mappings created)"
    elif upnp_allowed(config):
        upnp_str = "FAILED (miniupnpc unavailable)"
    elif config.get("enable_upnp", False):
        upnp_str = "refused (no authentication configured)"
    else:
        upnp_str = "disabled"

    # Relay status
    relay_url = config.get("relay_server_url", "")
    if relay_url and relay_sessions:
        relay_port = config.get("relay_server_port", DEFAULT_RELAY_PORT)
        count = len(relay_sessions)
        relay_str = f"{relay_url}:{relay_port} ({count} session{'s' if count != 1 else ''})"
    elif relay_url:
        relay_str = f"{relay_url} (no sessions)"
    else:
        relay_str = "disabled"

    # Firewall status
    if config.get("enable_firewall_rules", False):
        fw_str = "ACTIVE (Windows)"
    else:
        fw_str = "disabled"

    # Security status
    sec_parts = []
    if tls_active is None:
        tls_active = tls_is_usable(config)
    if tls_active:
        sec_parts.append("TLS")
    elif config.get("enable_tls", False):
        sec_parts.append("plaintext (TLS FAILED)")
    else:
        sec_parts.append("plaintext")
    auth_method = auth_method_for(config)
    if auth_credentials(config):
        sec_parts.append(f"{auth_method} auth")
    else:
        sec_parts.append("no auth")
    sec_str = ", ".join(sec_parts)

    # WAN IP (informational, non-blocking)
    if config.get("advertise_wan_ip", False):
        wan_str = get_wan_ip() or "unavailable"
    else:
        wan_str = "not advertised"

    lines = [
        "=======================================================",
        "  Connectivity Summary",
        "=======================================================",
        f"  LAN:      {lan_str}",
        f"  WAN:      {wan_str}",
        f"  mDNS:     {mdns_str}",
        f"  UPnP:     {upnp_str}",
        f"  Relay:    {relay_str}",
        f"  Firewall: {fw_str}",
        f"  Security: {sec_str}",
        f"  Engines:  {len(ALL_ENGINES)}",
        "=======================================================",
    ]
    summary = "\n".join(lines)
    logging.info("\n" + summary)
    print(summary)


def access_problems(config):
    """Describe settings that let strangers use this server or read its
    traffic. Configurations written by older installers had all of them."""
    everyone = (not config.get("enable_trusted_sources", False)
                or config.get("enable_auto_trust", False)
                or any(str(s).endswith("/0") for s in config.get("trusted_subnets") or []))
    internet = config.get("enable_upnp", False) or config.get("relay_server_url", "")
    problems = []
    if not auth_credentials(config) and (everyone or internet):
        problems.append("There is no access token, so anyone who can reach this "
                        "server can use it.")
    if internet and not config.get("enable_tls", False):
        problems.append("It can be reached from the internet without encryption "
                        "(TLS), so tokens and games can be read on the way.")
    return problems


async def main():
    """Main entry point.

    Returns a process exit code: 1 if startup is refused, else None/0.
    """
    base_log_dir = setup_logging(config)

    # TLS context (shared across all engine servers). Created first, before
    # the PID file, firewall changes, mDNS/UPnP or any listener: when TLS is
    # requested but cannot be initialized, refuse to run instead of falling
    # back to plaintext.
    try:
        ssl_ctx = create_ssl_context(config)
    except TLSInitError as e:
        logging.error(str(e))
        logging.error("Refusing to start: TLS was requested (enable_tls) but "
                      "could not be initialized, and the server will not run "
                      "without encryption. No listener was opened. Fix "
                      "tls_cert_path/tls_key_path (or set enable_tls to "
                      "false) and restart.")
        return 1
    if ssl_ctx is not None:
        logging.info("TLS enabled with cert: %s", config.get("tls_cert_path", ""))

    # PID file management
    pid_path = config.get("pid_file", "chess-uci-server.pid")
    previous = read_pid_record(pid_path)
    if previous is not None:
        previous_pid = previous["pid"]
        if previous_pid != os.getpid() and record_is_running(previous):
            logging.error(f"Server already running (PID {previous_pid}). Use --stop if verified.")
            return 1
        logging.info(f"Replacing stale PID file (PID {previous_pid})")
    own_record = write_pid_file(pid_path)
    global client_events
    client_events = []
    logging.info(f"PID {os.getpid()} written to {pid_path}")

    # Build engine registry (explicit + auto-discovered)
    build_engine_registry(config)
    if not ALL_ENGINES:
        report_no_engines(config)
        logging.error("Refusing to start: no chess engine found")
        remove_pid_file(pid_path)
        return 1

    for problem in access_problems(config):
        logging.warning(f"SECURITY: {problem} To fix it, run: {command_line('up')}")

    # Log auto-trust status
    if config.get("enable_auto_trust", False):
        logging.info(
            "Auto-trust enabled (any LAN client can connect without "
            "IP allowlist). Set \"enable_auto_trust\": false in config.json "
            "to restrict access."
        )

    # Log auth status
    auth_method = auth_method_for(config)
    if auth_credentials(config):
        logging.info(f"Authentication enabled (method: {auth_method})")

    single_port = config.get("enable_single_port", False)

    # Resolve ports to available ones (auto-adjusts if occupied)
    resolve_ports(HOST, config)
    base_port = config.get("base_port", 9998)
    own_record = write_pid_file(pid_path, current_ports(config))

    # Firewall rules name the listening ports, so the ports come first
    firewall = get_firewall_backend(config)
    await firewall.unblock_trusted(config["trusted_sources"], config["trusted_subnets"])
    if config.get("enable_firewall_rules", False):
        await firewall.configure(config)

    # Tailscale
    ts_info = get_tailscale_info(config)
    if ts_info:
        logging.info(
            "Tailscale: connected as %s (%s); verified tailnet peers are trusted. "
            "Set \"enable_tailscale\": false to disable.",
            ts_info["dns_name"] or "?", ts_info["ipv4"] or ts_info["ipv6"])

    # mDNS advertisement
    zc, mdns_services = None, []
    if config.get("enable_mdns", False):
        # In a thread: zeroconf waits for the network, and called from the
        # event loop it waits for that same loop until it gives up.
        if single_port:
            zc, mdns_services = await asyncio.to_thread(
                start_mdns_advertisement_single, config, base_port)
        else:
            zc, mdns_services = await asyncio.to_thread(start_mdns_advertisement, config)

    # UPnP port mapping
    upnp_results = {}
    upnp_mappings = {}
    if config.get("enable_upnp", False) and not upnp_allowed(config):
        logging.error("UPnP is enabled without authentication. Not opening a "
                      "router port: set auth_token (and enable_tls) first.")
    elif upnp_allowed(config):
        if not config.get("enable_tls", False):
            logging.warning("UPnP is opening a router port without TLS: "
                            "credentials and games cross the internet unencrypted.")
        local_ip = get_local_ip()
        lease = config.get("upnp_lease_duration", 3600)
        if single_port:
            # Single mapping for the multiplexed port
            desc = "Chess-UCI-Server"
            ext_ip, ext_port = await try_upnp_mapping(base_port, local_ip, desc, lease)
            if ext_ip:
                upnp_results["_server"] = (ext_ip, ext_port)
                upnp_mappings["_server"] = (base_port, local_ip, desc)
        else:
            for engine_name, details in ALL_ENGINES.items():
                port = details["port"]
                desc = f"Chess-UCI-{engine_name}"
                ext_ip, ext_port = await try_upnp_mapping(port, local_ip, desc, lease)
                if ext_ip:
                    upnp_results[engine_name] = (ext_ip, ext_port)
                    upnp_mappings[engine_name] = (port, local_ip, desc)
                else:
                    upnp_results[engine_name] = (None, None)

    # Relay session setup (deterministic IDs from server_secret)
    relay_sessions = {}
    relay_url = config.get("relay_server_url", "")
    if relay_url:
        server_secret = ensure_server_secret(config)
        if single_port:
            relay_sessions["_server_multiplex"] = derive_session_id(
                server_secret, "_server_multiplex")
        else:
            for engine_name in ALL_ENGINES:
                relay_sessions[engine_name] = derive_session_id(server_secret, engine_name)

    # Generate connection file (always — LAN-only setups benefit too)
    generate_connection_file(config, upnp_results or None, relay_sessions or None)

    # Log connectivity summary
    log_startup_summary(config, upnp_results, relay_sessions, zc, mdns_services,
                        tls_active=ssl_ctx is not None)

    watchdog_interval = config.get("watchdog_timer_interval", 300)
    tasks = []

    try:
        if single_port:
            # Single-port multiplexed server
            task = asyncio.create_task(
                start_multiplex_server(HOST, base_port, config, firewall, ssl_ctx)
            )
            tasks.append(task)
            tls_tag = " (TLS)" if ssl_ctx else ""
            logging.info(
                f"Single-port mode: {len(ALL_ENGINES)} engines on port {base_port}{tls_tag}"
            )

            # Start single relay listener for multiplexed port
            if relay_url and "_server_multiplex" in relay_sessions:
                relay_port = config.get("relay_server_port", 19000)
                base_log = base_log_dir or script_home()
                relay_task = asyncio.create_task(
                    relay_listener(
                        "_multiplex", "", os.path.join(base_log, "communication_log_multiplex.txt"),
                        config, firewall, relay_url, relay_port,
                        relay_sessions["_server_multiplex"], ssl_ctx,
                    )
                )
                tasks.append(relay_task)
        else:
            # Per-engine servers (legacy mode)
            for engine_name, details in ALL_ENGINES.items():
                log_file = os.path.join(
                    base_log_dir or script_home(),
                    f"communication_log_{engine_name}.txt",
                )
                task = asyncio.create_task(
                    start_server(
                        HOST, details["port"], details["path"], log_file,
                        engine_name, config, firewall, ssl_ctx,
                    )
                )
                tasks.append(task)
                tls_tag = " (TLS)" if ssl_ctx else ""
                auth_tag = f" ({auth_method})" if auth_method != "none" else ""
                logging.info(
                    f"Started server for {engine_name} on port {details['port']}{tls_tag}{auth_tag}"
                )

            # Start relay listeners for each engine
            if relay_url:
                relay_port = config.get("relay_server_port", 19000)
                for engine_name, details in ALL_ENGINES.items():
                    if engine_name in relay_sessions:
                        log_file = os.path.join(
                            base_log_dir or script_home(),
                            f"communication_log_{engine_name}.txt",
                        )
                        relay_task = asyncio.create_task(
                            relay_listener(
                                engine_name, details["path"], log_file, config, firewall,
                                relay_url, relay_port, relay_sessions[engine_name], ssl_ctx,
                            )
                        )
                        tasks.append(relay_task)
                        logging.info(
                            f"Relay: Listening for {engine_name} via "
                            f"{relay_url}:{relay_port} (session {relay_sessions[engine_name][:6]}...)"
                        )

        listeners = list(tasks)  # Everything through which clients can connect

        # Start UPnP renewal task
        if upnp_mappings:
            renewal_task = asyncio.create_task(upnp_renewal_task(upnp_mappings, config))
            tasks.append(renewal_task)

        if watchdog_interval > 0:
            tasks.append(asyncio.create_task(watchdog_timer(watchdog_interval)))

        # Graceful shutdown
        shutdown_event = asyncio.Event()
        loop = asyncio.get_running_loop()

        def signal_handler():
            logging.info("Shutdown signal received")
            # A Python signal handler may interrupt the selector. Event.set()
            # alone queues callbacks without waking it (PEP 475 restarts the
            # wait); thread-safe scheduling writes to the loop wakeup pipe.
            loop.call_soon_threadsafe(shutdown_event.set)

        signal.signal(signal.SIGINT, lambda *_: signal_handler())
        signal.signal(signal.SIGTERM, lambda *_: signal_handler())

        # Listeners only end by themselves if they could not open their port.
        # Exit then, so that systemd sees the failure and restarts the server.
        exit_code = 0

        async def stop_without_listeners():
            nonlocal exit_code
            await asyncio.gather(*listeners, return_exceptions=True)
            if not shutdown_event.is_set():
                logging.error("No port could be opened. Stopping the server.")
                exit_code = 1
                shutdown_event.set()

        if listeners:
            tasks.append(asyncio.create_task(stop_without_listeners()))

        try:
            await shutdown_event.wait()
        except (KeyboardInterrupt, asyncio.CancelledError):
            logging.info("Server shutdown initiated")

        logging.info("Initiating graceful shutdown...")
        await asyncio.to_thread(stop_mdns_advertisement, zc, mdns_services)
        # Cancelling the server/relay tasks closes their client
        # connections (each handler then releases its engine) ...
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        # ... then kill every remaining engine (warm sessions + private)
        await session_manager.shutdown_all()
        await remove_upnp_mappings(upnp_results)
        logging.info("Server shutdown completed")
        return exit_code
    finally:
        if read_pid_record(pid_path) == own_record:
            remove_pid_file(pid_path)
            logging.info(f"PID file {pid_path} removed")


def get_cert_fingerprint(cert_path):
    """Get SHA-256 fingerprint of a TLS certificate."""
    import hashlib
    try:
        with open(cert_path, "rb") as f:
            cert_data = f.read()
        # Parse PEM to DER
        import base64
        lines = cert_data.decode().strip().split("\n")
        der_lines = [l for l in lines if not l.startswith("-----")]
        der_data = base64.b64decode("".join(der_lines))
        digest = hashlib.sha256(der_data).hexdigest()
        return ":".join(digest[i:i+2] for i in range(0, len(digest), 2))
    except Exception:
        return ""


def get_local_ip():
    """Get the machine's LAN IP address."""
    import socket
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


def private_network_kind():
    """"WSL" or "container" if this machine's own address is on a virtual
    network inside the computer, where phones cannot reach it, else ""."""
    if not sys.platform.startswith("linux"):
        return ""
    if os.path.exists("/.dockerenv") or os.path.exists("/run/.containerenv"):
        return "container"
    if "microsoft" in platform.release().lower():
        try:
            mode = subprocess.run(["wslinfo", "--networking-mode"], timeout=5,
                                  capture_output=True, text=True).stdout.strip()
        except (OSError, subprocess.SubprocessError):
            mode = "nat"
        if mode not in ("mirrored", "bridged"):
            return "WSL"
    return ""


def pairing_host(config, tailscale_host=None):
    """The address the app should try first."""
    if config.get("advertise_host"):
        return config["advertise_host"]
    if tailscale_host and (current_connect_mode(config) == "tailscale"
                           or private_network_kind()):
        return tailscale_host
    return get_local_ip()


def get_wan_ip():
    """Get the machine's public/WAN IP via external service.

    Returns the IP string, or None on failure (no internet, timeout, etc.).
    """
    import urllib.request
    for url in [
        "https://api.ipify.org",
        "https://ifconfig.me/ip",
        "https://checkip.amazonaws.com",
    ]:
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "chess-uci-server"})
            with urllib.request.urlopen(req, timeout=3) as resp:
                ip = resp.read().decode().strip()
                if ip and ipaddress.ip_address(ip):
                    return ip
        except Exception:
            continue
    return None


def can_print_qr():
    """False if the output cannot show the block characters of a QR code, e.g.
    a pipe or log file on Windows, where the encoding is a legacy code page."""
    try:
        "\u2588\u2580\u2584\u00a0".encode(getattr(sys.stdout, "encoding", None) or "ascii")
        return True
    except (UnicodeEncodeError, LookupError):
        return False


def generate_pairing_qr(config, upnp_results=None, relay_sessions=None):
    """Generate a QR code containing the connection config for DroidFish.

    The QR encodes a JSON payload:
    {
        "type": "chess-uci-server",
        "host": "<LAN IP>",
        "engines": [{"name": "Stockfish", "port": 9998}, ...],
        "tls": true/false,
        "token": "<auth_token>",
        "fingerprint": "<cert SHA-256>",
        "external_host": "<UPnP external IP>",
        "relay": {"host": "relay.example.com", "port": 19000}
    }
    """
    try:
        import qrcode
        has_qrcode = True
    except ImportError:
        # No pip install from here: setup installs the packages, and a server
        # that is running must not change the Python it runs on.
        has_qrcode = False

    ts_host = tailscale_advertised_host(config)
    host_ip = pairing_host(config, ts_host)

    # Use ALL_ENGINES (resolved ports) if available, fall back to config
    engines_source = ALL_ENGINES if ALL_ENGINES else config.get("engines", {})
    single_port = config.get("enable_single_port", False)
    engines_list = [
        {"name": name, "port": details["port"],
         "mdns_name": mdns_single_port_name() if single_port else name}
        for name, details in engines_source.items()
        if isinstance(details, dict) and "port" in details
    ]

    credentials = auth_credentials(config)
    auth_method = auth_method_for(config) if credentials else "none"
    # Advertise TLS only if it actually works (it applies to the direct
    # ports and, via TLS_READY + start_tls, to relay connections).
    tls_active = tls_is_usable(config)
    if config.get("enable_tls", False) and not tls_active:
        logging.error("enable_tls is true but the TLS certificate/key cannot "
                      "be loaded (tls_cert_path='%s', tls_key_path='%s'); "
                      "pairing info advertises tls=false and the server "
                      "will refuse to start until this is fixed",
                      config.get("tls_cert_path", ""), config.get("tls_key_path", ""))
    payload = {
        "type": "chess-uci-server",
        "host": host_ip,
        "engines": engines_list,
        "tls": tls_active,
        "token": credentials.get("token", ""),
        "auth_method": auth_method,
    }

    # Include single-port info when enabled
    if single_port:
        payload["single_port"] = True
        payload["port"] = config.get("base_port", 9998)
        # In single-port mode, override each engine's port with the shared port
        for eng in engines_list:
            eng["port"] = payload["port"]

    if "psk" in credentials:
        payload["psk"] = credentials["psk"]

    if tls_active:
        fp = get_cert_fingerprint(config["tls_cert_path"])
        if fp:
            payload["fingerprint"] = fp

    # QR pairs one public host with an optional external port per engine.
    if upnp_results:
        for eng in engines_list:
            key = "_server" if single_port else eng["name"]
            ext_ip, ext_port = upnp_results.get(key, ("", 0))
            if ext_ip and ext_ip == payload.setdefault("external_host", ext_ip):
                eng["external_port"] = ext_port

    # Fallback: use WAN IP if no UPnP external IP (manual port forwarding)
    if "external_host" not in payload and config.get("advertise_wan_ip", False):
        wan_ip = get_wan_ip()
        if wan_ip:
            payload["external_host"] = wan_ip

    # Tailscale address (reachable from anywhere when the client runs Tailscale)
    if ts_host and ts_host != host_ip:
        payload["tailscale_host"] = ts_host

    # Add relay info if configured
    relay_url = config.get("relay_server_url", "")
    if relay_url and relay_sessions:
        payload["relay"] = {
            "host": relay_url,
            "port": config.get("relay_server_port", 19000),
        }
        # Add session IDs per engine
        if single_port and "_server_multiplex" in relay_sessions:
            # Single-port: all engines share the same relay session
            shared_session = relay_sessions["_server_multiplex"]
            for eng in engines_list:
                eng["relay_session"] = shared_session
        else:
            for eng in engines_list:
                if eng["name"] in relay_sessions:
                    eng["relay_session"] = relay_sessions[eng["name"]]

    print("\n" + "=" * 60)
    print("  Connect the app to this server")
    print("=" * 60)
    addresses = [("Address", host_ip)]
    if "tailscale_host" in payload:
        addresses.append(("Tailscale", payload["tailscale_host"]))
    if "external_host" in payload:
        addresses.append(("Internet", payload["external_host"]))
    if "relay" in payload:
        addresses.append(("Relay", f"{payload['relay']['host']}:{payload['relay']['port']}"))
    for label, address in addresses:
        print(f"  {label + ':':<11} {address}")
    if single_port:
        print(f"  {'Port:':<11} {payload['port']}")
        print(f"  {'Engines:':<11} {', '.join(eng['name'] for eng in engines_list)}")
    else:
        for eng in engines_list:
            print(f"  {'Engine:':<11} {eng['name']} on port {eng['port']}")
    print(f"  {'Security:':<11} {'TLS encryption' if tls_active else 'no encryption'}, "
          f"{'access ' + ' or '.join(credentials) if credentials else 'no access token'}")

    if has_qrcode and not can_print_qr():
        print("\n  The QR code cannot be shown here. Run this in a terminal window,")
        print("  or open the connection file on the phone.")
    elif has_qrcode:
        print("\n  Scan this in the app: Manage Chess Engines > Configure Network Server")
        print("  > New Server > Scan QR Code. It contains the access token.")
        print()
        # As small as possible: a wrapped code in an 80-column window is useless
        qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_L, border=2)
        qr.add_data(pairing_code(payload))
        qr.make(fit=True)
        qr.print_ascii(invert=True)
    else:
        print(f"\n  NOTE: QR code display unavailable (the qrcode package is not installed)")
        print(f"        Install it with: {sys.executable} -m pip install qrcode")
        print(f"        A .chessuci connection file will be generated instead.")
        print(f"\n  Manual setup in the app:")
        print(f"    Configure Network Server > New Server > enter host '{host_ip}' and port"
              f" {payload.get('port', engines_list[0]['port']) if engines_list else '?'}")

    print("=" * 60 + "\n")
    return payload


def pairing_code(payload):
    """The text in the QR code."""
    return json.dumps(payload, separators=(",", ":"))


def generate_connection_file(config, upnp_results=None, relay_sessions=None):
    """Generate a .chessuci connection file for DroidFish import.

    The file contains all connection endpoints (LAN, UPnP, relay) and
    security config, enabling zero-config setup on the client.
    Supports both per-engine and single-port modes.

    Returns the path of the written file.
    """
    from datetime import datetime, timezone

    ts_host = tailscale_advertised_host(config)
    host_ip = pairing_host(config, ts_host)
    single_port = config.get("enable_single_port", False)
    base_port = config.get("base_port", 9998)

    # Resolve WAN IP for external endpoint (fallback when no UPnP)
    wan_ip = None
    if not upnp_results and config.get("advertise_wan_ip", False):
        wan_ip = get_wan_ip()

    engines_source = ALL_ENGINES if ALL_ENGINES else config.get("engines", {})
    engines = []
    for name, details in engines_source.items():
        port = base_port if single_port else details["port"]
        engine_entry = {
            "name": name,
            "port": port,
            "mdns_name": mdns_single_port_name() if single_port else name,
            "endpoints": {
                "lan": {"host": host_ip, "port": port},
            },
        }
        if ts_host and ts_host != host_ip:
            engine_entry["endpoints"]["tailscale"] = {"host": ts_host, "port": port}

        if single_port:
            # Single-port: shared UPnP/relay for all engines
            if upnp_results and "_server" in upnp_results:
                ext_ip, ext_port = upnp_results["_server"]
                if ext_ip:
                    engine_entry["endpoints"]["upnp"] = {
                        "host": ext_ip, "port": ext_port,
                    }
            elif wan_ip:
                engine_entry["endpoints"]["wan"] = {
                    "host": wan_ip, "port": port,
                }
            if relay_sessions and "_server_multiplex" in relay_sessions:
                relay_url = config.get("relay_server_url", "")
                relay_port = config.get("relay_server_port", 19000)
                if relay_url:
                    engine_entry["endpoints"]["relay"] = {
                        "host": relay_url,
                        "port": relay_port,
                        "session_id": relay_sessions["_server_multiplex"],
                    }
        else:
            # Per-engine mode
            if upnp_results and name in upnp_results:
                ext_ip, ext_port = upnp_results[name]
                if ext_ip:
                    engine_entry["endpoints"]["upnp"] = {
                        "host": ext_ip, "port": ext_port,
                    }
            elif wan_ip:
                engine_entry["endpoints"]["wan"] = {
                    "host": wan_ip, "port": port,
                }
            if relay_sessions and name in relay_sessions:
                relay_url = config.get("relay_server_url", "")
                relay_port = config.get("relay_server_port", 19000)
                if relay_url:
                    engine_entry["endpoints"]["relay"] = {
                        "host": relay_url,
                        "port": relay_port,
                        "session_id": relay_sessions[name],
                    }

        engines.append(engine_entry)

    tls_active = tls_is_usable(config)
    if config.get("enable_tls", False) and not tls_active:
        logging.error("enable_tls is true but the TLS certificate/key cannot "
                      "be loaded (tls_cert_path='%s', tls_key_path='%s'); "
                      "connection file advertises tls=false and the server "
                      "will refuse to start until this is fixed",
                      config.get("tls_cert_path", ""), config.get("tls_key_path", ""))
    fingerprint = ""
    if tls_active:
        fingerprint = get_cert_fingerprint(config["tls_cert_path"])

    credentials = auth_credentials(config)
    auth_method = auth_method_for(config) if credentials else "none"

    connection = {
        "version": 1,
        "type": "chess-uci-server",
        "created": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "server_name": f"Chess Server ({host_ip})",
        "engines": engines,
        "security": {
            "tls": tls_active,
            "auth_method": auth_method,
            "token": credentials.get("token", ""),
            "psk": credentials.get("psk", ""),
            "fingerprint": fingerprint,
        },
    }

    if single_port:
        connection["single_port"] = True
        connection["port"] = base_port
        connection["available_engines"] = sorted(engines_source.keys())

    file_path = config.get("connection_file_path", "connection.chessuci")
    write_private_json(connection, file_path)

    logging.info(f"Connection file written to {file_path}")
    return file_path


async def _resolve_endpoints(cfg):
    """Resolve UPnP mappings and relay session IDs for CLI commands.

    Returns (upnp_results_or_None, relay_sessions_or_None).
    """
    upnp = {}
    if upnp_allowed(cfg):
        local_ip = get_local_ip()
        lease = cfg.get("upnp_lease_duration", 3600)
        if cfg.get("enable_single_port", False):
            bp = cfg.get("base_port", 9998)
            ext_ip, ext_port = await try_upnp_mapping(
                bp, local_ip, "Chess-UCI-Server", lease
            )
            if ext_ip:
                upnp["_server"] = (ext_ip, ext_port)
        else:
            for name, det in ALL_ENGINES.items():
                if not isinstance(det, dict) or "port" not in det:
                    continue
                ext_ip, ext_port = await try_upnp_mapping(
                    det["port"], local_ip, f"Chess-UCI-{name}", lease
                )
                if ext_ip:
                    upnp[name] = (ext_ip, ext_port)

    relay = {}
    if cfg.get("relay_server_url", ""):
        secret = ensure_server_secret(cfg)
        if cfg.get("enable_single_port", False):
            relay["_server_multiplex"] = derive_session_id(
                secret, "_server_multiplex")
        else:
            for name in ALL_ENGINES:
                relay[name] = derive_session_id(secret, name)

    return upnp or None, relay or None


# ---------------------------------------------------------------------------
# mDNS / Zeroconf advertisement
# ---------------------------------------------------------------------------


def start_mdns_advertisement(config):
    """Advertise engine servers via mDNS/Zeroconf (DNS-SD).

    Each engine gets a service entry of type _chess-uci._tcp.local.
    DroidFish can discover these via NsdManager (Android) or Zeroconf.

    Returns (Zeroconf, [ServiceInfo]) tuple for cleanup, or (None, []) if
    zeroconf is not available.
    """
    try:
        from zeroconf import Zeroconf, ServiceInfo
    except ImportError:
        logging.warning(
            "zeroconf package not installed - mDNS advertisement disabled. "
            "Install with: pip install zeroconf"
        )
        return None, []

    import socket

    host_ip = get_local_ip()
    try:
        packed_ip = socket.inet_aton(host_ip)
    except OSError:
        logging.error(f"Cannot pack IP {host_ip} for mDNS")
        return None, []

    zc = Zeroconf()
    services = []

    tls_enabled = tls_is_usable(config)
    auth_enabled = bool(auth_credentials(config))

    for engine_name, details in ALL_ENGINES.items():
        port = details["port"]
        # DNS-SD service name: <instance>._chess-uci._tcp.local.
        svc_type = MDNS_SERVICE_TYPE
        svc_name = f"{engine_name}.{svc_type}"

        properties = {
            "engine": engine_name,
            "tls": str(tls_enabled).lower(),
            "auth": str(auth_enabled).lower(),
        }

        info = ServiceInfo(
            svc_type,
            svc_name,
            addresses=[packed_ip],
            port=port,
            properties=properties,
            server=f"{socket.gethostname()}.local.",
        )
        try:
            zc.register_service(info)
            services.append(info)
            logging.info(
                f"mDNS: Registered {engine_name} as {svc_name} on port {port}"
            )
        except Exception as e:
            logging.error(f"mDNS: Failed to register {engine_name}: {e!r}")

    return zc, services


def start_mdns_advertisement_single(config, port):
    """Advertise a single multiplexed service via mDNS with engine list in TXT.

    Registers one _chess-uci._tcp service with a TXT property listing
    all available engines as a comma-separated string.
    """
    try:
        from zeroconf import Zeroconf, ServiceInfo
    except ImportError:
        logging.warning("zeroconf not installed - mDNS advertisement disabled")
        return None, []

    import socket

    host_ip = get_local_ip()
    try:
        packed_ip = socket.inet_aton(host_ip)
    except OSError:
        logging.error(f"Cannot pack IP {host_ip} for mDNS")
        return None, []

    zc = Zeroconf()
    svc_type = MDNS_SERVICE_TYPE
    svc_name = f"{mdns_single_port_name()}.{svc_type}"

    engine_names = ",".join(sorted(ALL_ENGINES.keys()))
    properties = {
        "engines": engine_names,
        "tls": str(tls_is_usable(config)).lower(),
        "auth": str(bool(auth_credentials(config))).lower(),
        "single_port": "true",
    }

    info = ServiceInfo(
        svc_type,
        svc_name,
        addresses=[packed_ip],
        port=port,
        properties=properties,
        server=f"{socket.gethostname()}.local.",
    )
    try:
        zc.register_service(info)
        logging.info(f"mDNS: Registered single-port service on port {port} "
                     f"with {len(ALL_ENGINES)} engines")
        return zc, [info]
    except Exception as e:
        logging.warning(f"mDNS: Could not advertise service ({e!r}). "
                        "Clients can still connect via QR code or connection file.")
        zc.close()
        return None, []


def stop_mdns_advertisement(zc, services):
    """Unregister all mDNS services and close Zeroconf."""
    if zc is None:
        return
    for info in services:
        try:
            zc.unregister_service(info)
        except Exception:
            pass
    zc.close()
    logging.info("mDNS: All services unregistered")


# ---------------------------------------------------------------------------
# Engine discovery & setup helpers
# ---------------------------------------------------------------------------


def _is_engine_candidate(full_path, entry, skip_names, skip_extensions, is_windows):
    """Check if a file looks like a chess engine executable."""
    if not os.path.isfile(full_path):
        return False

    name_no_ext = os.path.splitext(entry)[0]
    _, ext = os.path.splitext(entry)

    # Skip known non-engine files
    if name_no_ext.lower() in skip_names:
        return False
    if ext.lower() in skip_extensions:
        return False

    # Platform-specific executable check
    if is_windows:
        if ext.lower() != ".exe":
            return False
    else:
        if not os.access(full_path, os.X_OK):
            return False

    return True


def discover_engines(directory):
    """Scan a directory (and one level of subdirectories) for chess engines.

    On Windows, only .exe files are considered (os.access X_OK is unreliable).
    On Linux/macOS, checks the executable permission bit.
    Always skips common non-engine files (README, LICENSE, etc.).

    Subdirectory scanning: if engines/lc0/lc0.exe exists, it will be found.
    The engine name comes from the file, not the folder.

    Returns list of (name, absolute_path) tuples.
    """
    if not directory or not os.path.isdir(directory):
        return []

    # Skip files whose name (case-insensitive, without extension) matches these
    skip_names = {
        "readme", "license", "licence", "changelog", "changes", "copying",
        "notice", "authors", "contributors", "todo", "makefile", "cmakelists",
    }
    # Skip files with these extensions
    # (matters where every file looks executable: WSL /mnt/c, exFAT, FAT32)
    skip_extensions = {
        ".txt", ".md", ".rst", ".html", ".json", ".yml", ".yaml", ".xml",
        ".cfg", ".ini", ".conf", ".log", ".sh", ".bat", ".cmd", ".ps1",
        ".py", ".c", ".h", ".cpp", ".hpp", ".o", ".obj", ".a", ".lib",
        ".zip", ".tar", ".gz", ".xz", ".bz2", ".zst", ".7z", ".rar",
        ".dll", ".so", ".dylib", ".pdb", ".pdf", ".csv", ".dat",
        # NNUE / NN weights, opening books, positions, tablebases
        ".nnue", ".nn", ".pb", ".onnx", ".weights", ".bin", ".pgn",
        ".epd", ".fen", ".abk", ".ctg", ".ctb", ".cto", ".obk", ".exp",
        ".rtbw", ".rtbz", ".gtb", ".emd",
        # images / docs
        ".png", ".jpg", ".jpeg", ".gif", ".ico", ".svg", ".doc", ".docx",
    }

    is_windows = platform.system() == "Windows"

    engines = []
    seen_names = set()

    # Scan top-level files
    for entry in sorted(os.listdir(directory)):
        full_path = os.path.join(directory, entry)
        if _is_engine_candidate(full_path, entry, skip_names, skip_extensions, is_windows):
            name_no_ext = os.path.splitext(entry)[0]
            engines.append((name_no_ext, os.path.abspath(full_path)))
            seen_names.add(name_no_ext.lower())

    # Scan one level of subdirectories
    for entry in sorted(os.listdir(directory)):
        subdir = os.path.join(directory, entry)
        if not os.path.isdir(subdir):
            continue
        for sub_entry in sorted(os.listdir(subdir)):
            sub_path = os.path.join(subdir, sub_entry)
            if _is_engine_candidate(sub_path, sub_entry, skip_names, skip_extensions, is_windows):
                name_no_ext = os.path.splitext(sub_entry)[0]
                # Skip if a top-level engine with the same name already found
                if name_no_ext.lower() not in seen_names:
                    engines.append((name_no_ext, os.path.abspath(sub_path)))
                    seen_names.add(name_no_ext.lower())

    return engines


def assign_ports(engine_list, base_port=9998):
    """Assign sequential ports to a list of engines.

    engine_list: list of (name, path) tuples
    Returns dict: {name: {"path": path, "port": port}}
    """
    result = {}
    for i, (name, path) in enumerate(engine_list):
        result[name] = {"path": path, "port": base_port + i}
    return result


def generate_auth_token(length=32):
    """Generate a cryptographically secure hex token."""
    return secrets.token_hex(length)


CERT_VALID_DAYS = 3650   # the app pins this certificate, so renewing means pairing again


def find_openssl():
    """Return the openssl program, or None. Windows has none by default, but
    Git for Windows brings one."""
    import shutil
    path = shutil.which("openssl")
    if path:
        return path
    for base in (os.environ.get("ProgramFiles"), os.environ.get("ProgramW6432"),
                 os.environ.get("LocalAppData")):
        for sub in (("Git",), ("Programs", "Git")):
            candidate = os.path.join(base or "", *sub, "usr", "bin", "openssl.exe")
            if base and os.path.isfile(candidate):
                return candidate
    return None


def _generate_cert_with_cryptography(cert_path, key_path):
    """Self-signed certificate using the optional 'cryptography' package."""
    from datetime import datetime, timedelta, timezone
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import rsa

    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    name = x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME, "chess-uci-server")])
    now = datetime.now(timezone.utc)
    cert = (x509.CertificateBuilder()
            .subject_name(name).issuer_name(name).public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - timedelta(days=1))
            .not_valid_after(now + timedelta(days=CERT_VALID_DAYS))
            .sign(key, hashes.SHA256()))
    fd = os.open(key_path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "wb") as f:
        f.write(key.private_bytes(
            serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
            serialization.NoEncryption()))
    with open(cert_path, "w") as f:
        f.write(cert.public_bytes(serialization.Encoding.PEM).decode())


def generate_tls_certs(cert_dir="./certs"):
    """Generate a self-signed TLS certificate and key.

    Uses openssl, or the 'cryptography' package where openssl is missing.
    Returns (cert_path, key_path, fingerprint) or raises on failure.
    """
    os.makedirs(cert_dir, exist_ok=True)
    cert_path = os.path.join(cert_dir, "server.crt")
    key_path = os.path.join(cert_dir, "server.key")

    openssl = find_openssl()
    if openssl:
        result = subprocess.run(
            [
                openssl, "req", "-x509", "-newkey", "rsa:2048",
                "-keyout", key_path, "-out", cert_path,
                "-days", str(CERT_VALID_DAYS), "-nodes",
                "-subj", "/CN=chess-uci-server",
            ],
            capture_output=True,
            text=True,
        )
        if result.returncode != 0:
            raise RuntimeError(f"openssl failed: {result.stderr}")
    else:
        try:
            _generate_cert_with_cryptography(cert_path, key_path)
        except ImportError:
            raise RuntimeError(
                "neither openssl nor the Python package 'cryptography' is "
                "installed (try: python -m pip install cryptography)") from None

    fingerprint = get_cert_fingerprint(cert_path)
    return os.path.abspath(cert_path), os.path.abspath(key_path), fingerprint


def allow_internet_clients(cfg, cert_dir="./certs"):
    """Configure direct access from outside the private network.

    TLS and credentials replace the LAN address list, so both are created
    if missing. Raises if a certificate cannot be generated, leaving cfg
    unchanged.
    """
    if not (cfg.get("enable_tls") and cfg.get("tls_cert_path") and cfg.get("tls_key_path")):
        cert_path, key_path, _ = generate_tls_certs(cert_dir)
        cfg.update(enable_tls=True, tls_cert_path=cert_path, tls_key_path=key_path)
    if not auth_credentials(cfg):
        cfg.update(auth_method="token", auth_token=generate_auth_token())
    cfg.update(enable_trusted_sources=False, enable_auto_trust=False, enable_upnp=True)


PRIVATE_SUBNETS = ["192.168.0.0/16", "10.0.0.0/8", "172.16.0.0/12",
                   "fe80::/10", "fd00::/8"]


# Loopback, link-local and Tailscale, which restrict_to_lan() also leaves alone
_NOT_INTERNET = [ipaddress.ip_network(n) for n in PRIVATE_SUBNETS + [
    "127.0.0.0/8", "::1/128", "169.254.0.0/16", "fc00::/7", "100.64.0.0/10"]]


def _is_private_network(text):
    """True for addresses and subnets that are not reachable from the internet.

    Not ip_network.is_private: up to Python 3.10 that is True for 0.0.0.0/0.
    """
    try:
        network = ipaddress.ip_network(text, strict=False)
    except ValueError:
        return False
    return any(network.version == n.version and network.subnet_of(n) for n in _NOT_INTERNET)


def restrict_to_lan(cfg):
    """Accept private addresses only and open no router port.

    Undoes allow_internet_clients() and the open defaults of older versions.
    TLS and credentials stay as they are. Returns the trusted addresses that
    were removed because they are public.
    """
    sources = cfg.get("trusted_sources") or []
    subnets = cfg.get("trusted_subnets") or []
    removed = [s for s in sources + subnets if not _is_private_network(s)]
    sources = [s for s in sources if s not in removed]
    cfg.update(
        enable_upnp=False, enable_auto_trust=False, enable_trusted_sources=True,
        trusted_sources=sources + [s for s in ("127.0.0.1", "::1") if s not in sources],
        trusted_subnets=[s for s in subnets if s not in removed] or list(PRIVATE_SUBNETS))
    return removed


def write_private_json(value, path):
    """Replace JSON atomically using an owner-only temporary file."""
    path = os.path.realpath(path)
    fd, pending = tempfile.mkstemp(prefix=".chess-uci-", dir=os.path.dirname(path))
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as output:
            if hasattr(os, "fchmod"):
                os.fchmod(output.fileno(), 0o600)
            json.dump(value, output, indent=2)
            output.write("\n")
            output.flush()
            os.fsync(output.fileno())
        while_in_use(os.replace, pending, path)
    finally:
        if os.path.exists(pending):
            os.unlink(pending)


def write_config(cfg, path="config.json"):
    """Write the server configuration without exposing its credentials."""
    write_private_json(cfg, path)
    print(f"Config written to {path}")


# ---------------------------------------------------------------------------
# Who can connect
# ---------------------------------------------------------------------------

CONNECT_MODES = {
    "lan": "Devices on this network and your Tailscale devices",
    "tailscale": "Only your Tailscale devices, at home and away",
    "open": "The internet, through a port opened on your router",
    "relay": "The internet, through your own relay server",
}


def current_connect_mode(cfg):
    """The key of CONNECT_MODES that describes a configuration best."""
    if cfg.get("relay_server_url"):
        return "relay"
    if cfg.get("enable_upnp") or not cfg.get("enable_trusted_sources"):
        return "open"
    if not cfg.get("trusted_subnets") and cfg.get("enable_tailscale", True):
        return "tailscale"
    return "lan"


def set_connect_mode(cfg, connect, relay_host="", relay_port=DEFAULT_RELAY_PORT,
                     cert_dir="./certs"):
    """Change who can connect. Existing credentials and certificates are kept,
    missing ones are created, so every mode has a token and encryption.

    Returns warnings to show. Raises RuntimeError or OSError, leaving cfg
    unchanged, if a mode that is open to the internet cannot be encrypted.
    """
    if connect not in CONNECT_MODES:
        raise ValueError(f"unknown connect mode: {connect}")
    warnings = []
    new = dict(cfg)
    if not (new.get("enable_tls") and new.get("tls_cert_path") and new.get("tls_key_path")):
        try:
            cert_path, key_path, _ = generate_tls_certs(cert_dir)
            new.update(enable_tls=True, tls_cert_path=cert_path, tls_key_path=key_path)
        except (RuntimeError, OSError) as e:
            if connect in ("open", "relay"):
                raise
            new["enable_tls"] = False
            warnings.append(f"Continuing without TLS encryption: {e}")
    if connect == "relay" and sys.version_info < (3, 11):
        raise RuntimeError("encryption over a relay needs Python 3.11 or newer")
    if not auth_credentials(new):
        new.update(auth_method="token", auth_token=generate_auth_token(16))

    new.update(relay_server_url="", advertise_wan_ip=connect == "open",
               enable_mdns=connect != "tailscale")
    if connect == "open":
        allow_internet_clients(new, cert_dir)
    else:
        removed = restrict_to_lan(new)
        if removed:
            warnings.append("Removed public addresses from the trusted list: "
                            + ", ".join(removed))
    if connect == "tailscale":
        new.update(enable_tailscale=True, trusted_subnets=[],
                   trusted_sources=["127.0.0.1", "::1"])
    elif connect == "relay":
        if not relay_host:
            raise ValueError("relay mode needs the host name of your relay server")
        new.update(relay_server_url=relay_host, relay_server_port=relay_port,
                   enable_single_port=True)
        if len(new.get("server_secret") or "") < 32:
            new["server_secret"] = secrets.token_hex(32)
    cfg.clear()
    cfg.update(new)
    return warnings


def new_config():
    """Defaults of a new installation, before set_connect_mode()."""
    return {
        "host": "0.0.0.0",
        "base_port": 9998,
        "max_connections": 10,
        "enable_single_port": True,
        "enable_tailscale": True,
        "engine_directory": "engines",
        "engines": {},
        "auth_method": "token",
        "auth_token": "",
        "trusted_sources": [],
        "trusted_subnets": [],
        "server_secret": secrets.token_hex(32),
        "base_log_dir": "",
        "enable_server_log": True,
        "pid_file": "chess-uci-server.pid",
        "connection_file_path": "connection.chessuci",
    }


def run_add_engine(args):
    """Add an engine to an existing config.json.

    Usage: python chess.py --add-engine /path/to/engine [--name Name] [--port 10000]
    """
    # Parse arguments
    engine_path = None
    engine_name = None
    engine_port = None
    i = 0
    while i < len(args):
        if args[i] == "--add-engine":
            if i + 1 < len(args) and not args[i + 1].startswith("--"):
                engine_path = args[i + 1]
                i += 2
            else:
                print("ERROR: --add-engine requires a path argument")
                sys.exit(1)
        elif args[i] == "--name" and i + 1 < len(args):
            engine_name = args[i + 1]
            i += 2
        elif args[i] == "--port" and i + 1 < len(args):
            try:
                engine_port = int(args[i + 1])
            except ValueError:
                print(f"ERROR: Invalid port: {args[i + 1]}")
                sys.exit(1)
            i += 2
        else:
            i += 1

    if not engine_path:
        print("ERROR: No engine path specified")
        print("Usage: python chess.py --add-engine /path/to/engine [--name Name] [--port 10000]")
        sys.exit(1)

    # Resolve path
    engine_path = os.path.abspath(engine_path)
    if not os.path.isfile(engine_path):
        print(f"ERROR: Engine path does not exist: {engine_path}")
        sys.exit(1)

    # Default name from filename
    if not engine_name:
        engine_name = os.path.splitext(os.path.basename(engine_path))[0]

    # Load existing config
    try:
        with open("config.json") as f:
            cfg = json.load(f)
    except FileNotFoundError:
        print(f"ERROR: config.json not found. Run {command_line('up')} first.")
        sys.exit(1)
    except json.JSONDecodeError as e:
        print(f"ERROR: Invalid config.json: {e}")
        sys.exit(1)

    engines = cfg.get("engines", {})

    # Check name not duplicate
    if engine_name in engines:
        print(f"ERROR: Engine '{engine_name}' already exists in config")
        sys.exit(1)

    # Auto-assign port if not specified
    if engine_port is None:
        existing_ports = [d["port"] for d in engines.values() if isinstance(d, dict) and "port" in d]
        base = cfg.get("base_port", 9998)
        engine_port = max(existing_ports + [base - 1]) + 1

    # Check port conflict
    for name, details in engines.items():
        if isinstance(details, dict) and details.get("port") == engine_port:
            print(f"ERROR: Port {engine_port} already used by engine '{name}'")
            sys.exit(1)

    # Add engine
    engines[engine_name] = {"path": engine_path, "port": engine_port}
    cfg["engines"] = engines
    write_config(cfg)
    print(f"Added engine '{engine_name}' on port {engine_port}")


# ---------------------------------------------------------------------------
# Pairing by code
# ---------------------------------------------------------------------------
#
# For a phone that cannot scan the QR code: this computer shows a number, the
# user types it into the app, and the app gets what the QR code contains.
#
# The number is short, so it must never be sent, not even hashed: whoever sees
# a hash of six digits has the digits. Both sides run SPAKE2 instead, a key
# exchange that only ends in the same key if both know the number. Someone in
# the middle of the connection learns nothing from it and can test one guess
# per run, and each run uses up one of the few tries of a number. The key also
# covers the certificate the app saw, so a connection that someone else
# decrypts and encrypts again fails as a wrong number does.

PAIRING_SECONDS = 600
PAIRING_TRIES = 5
PAIRING_DIGITS = 6

# RFC 3526 group 14: a 2048-bit prime P where (P - 1) / 2 is prime as well
PAIRING_P = int(
    "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74"
    "020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B302B0A6DF25F1437"
    "4FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED"
    "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF05"
    "98DA48361C55D39A69163FA8FD24CF5F83655D23DCA3AD961C62F356208552BB"
    "9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B"
    "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF695581718"
    "3995497CEA956AE515D2261898FA051015728E5A8AACAA68FFFFFFFFFFFFFFFF", 16)
PAIRING_Q = (PAIRING_P - 1) // 2    # Size of the group that 2 generates
PAIRING_G = 2
PAIRING_LABEL = "Chess-UCI-Server pairing"


def _pairing_number(text):
    """A number below P from a text, by SHA-256 in counter mode."""
    data = b"".join(hashlib.sha256(f"{PAIRING_LABEL} {text} {i}".encode()).digest()
                    for i in range(9))
    return int.from_bytes(data, "big") % PAIRING_P


# Two elements of the group whose logarithm nobody knows: squares of hashes.
# The client hides its message with M, the server with N.
PAIRING_M = pow(_pairing_number("M"), 2, PAIRING_P)
PAIRING_N = pow(_pairing_number("N"), 2, PAIRING_P)


def pairing_secret(code):
    """The exponent that stands for the code."""
    return _pairing_number("code " + code) % PAIRING_Q


def pairing_message(secret, exponent, hide):
    """What one side sends: its Diffie-Hellman value, hidden with the code."""
    return pow(PAIRING_G, exponent, PAIRING_P) * pow(hide, secret, PAIRING_P) % PAIRING_P


def pairing_shared(secret, exponent, received, hidden_with):
    """The shared value from the message of the other side, or None if that is
    no element of the group (which could give away something of the exponent)."""
    if not 1 < received < PAIRING_P - 1 or pow(received, PAIRING_Q, PAIRING_P) != 1:
        return None
    unhidden = received * pow(hidden_with, PAIRING_Q - secret, PAIRING_P) % PAIRING_P
    return pow(unhidden, exponent, PAIRING_P)


def pairing_proofs(secret, client_message, server_message, shared, fingerprint):
    """(proof of the server, proof of the client) that both have the same key.

    The fingerprint is the SHA-256 of the server certificate as each side
    knows it: lower-case hex without colons.
    """
    transcript = hashlib.sha256()
    for part in (PAIRING_LABEL.encode(), *(n.to_bytes(256, "big") for n in (
            client_message, server_message, shared, secret)), fingerprint.encode()):
        transcript.update(len(part).to_bytes(4, "big") + part)
    key = transcript.digest()
    return (hmac.new(key, b"server", hashlib.sha256).hexdigest(),
            hmac.new(key, b"client", hashlib.sha256).hexdigest())


def pairing_path(config):
    """File with the open pairing code, next to the PID file."""
    return os.path.splitext(config.get("pid_file", "chess-uci-server.pid"))[0] + "-pairing.json"


def can_pair_by_code(config):
    """Pairing by code needs encryption, and a login to hand over."""
    return bool(auth_credentials(config)) and tls_is_usable(config)


def open_pairing_code(config, payload):
    """Let one app pair by a code for the next minutes.

    payload is the text of the QR code. Returns the code, or "" if this server
    cannot pair by code. The running server reads the file this writes.
    """
    if not can_pair_by_code(config):
        return ""
    code = "".join(secrets.choice("0123456789") for _ in range(PAIRING_DIGITS))
    write_private_json({"code": code, "expires": time.time() + PAIRING_SECONDS,
                        "tries": PAIRING_TRIES, "payload": payload}, pairing_path(config))
    return code


def close_pairing_code(config):
    try:
        while_in_use(os.unlink, pairing_path(config))
    except OSError:
        pass


def _open_pairing(config):
    """The open pairing code as a dict, or None."""
    try:
        with while_in_use(open, pairing_path(config)) as f:
            pairing = json.load(f)
        if (isinstance(pairing["code"], str) and isinstance(pairing["payload"], str)
                and pairing["tries"] > 0 and pairing["expires"] > time.time()):
            return pairing
    except FileNotFoundError:
        return None
    except (OSError, ValueError, TypeError, KeyError):
        pass
    close_pairing_code(config)  # Over: it holds the access token, so do not keep it
    return None


async def pair_by_code(reader, writer, config, message):
    """Answer "PAIR <message>" from an app whose user typed the code.

      Client: PAIR <client message, hex>
      Server: PAIR_REPLY <server message, hex> <proof>   or   PAIR_CLOSED
      Client: PAIR_CONFIRM <proof>
      Server: PAIR_OK <text of the QR code, hex>          or   PAIR_FAILED

    The client then connects again and logs in with what it got.
    """
    async def answer(line):
        writer.write(line.encode() + b"\n")
        await writer.drain()

    peer = writer.get_extra_info("peername")
    pairing = _open_pairing(config)
    # Not without encryption, and not for the internet: pairing by code is for
    # a phone at home or on Tailscale. Others can use the QR code or the file.
    if (pairing is None or writer.get_extra_info("ssl_object") is None
            or not (config.get("_via_relay")
                    or (peer and _is_private_network(peer[0].split("%")[0])))):
        await answer("PAIR_CLOSED")
        return
    try:
        client_message = int(message, 16)
    except ValueError:
        await answer("PAIR_FAILED")
        return

    # Count the try before answering: the answer is what lets a guess be tested
    pairing["tries"] -= 1
    write_private_json(pairing, pairing_path(config))

    secret = pairing_secret(pairing["code"])
    exponent = 1 + secrets.randbelow(PAIRING_Q - 1)
    shared = pairing_shared(secret, exponent, client_message, PAIRING_M)
    if shared is None:
        await answer("PAIR_FAILED")
        return
    server_message = pairing_message(secret, exponent, PAIRING_N)
    fingerprint = get_cert_fingerprint(config.get("tls_cert_path", "")).replace(":", "").lower()
    server_proof, client_proof = pairing_proofs(
        secret, client_message, server_message, shared, fingerprint)
    await answer(f"PAIR_REPLY {server_message:x} {server_proof}")

    try:
        data = await asyncio.wait_for(reader.readline(), timeout=30)
    except asyncio.TimeoutError:
        data = b""
    confirm = data.decode(errors="replace").split()
    if (len(confirm) == 2 and confirm[0] == "PAIR_CONFIRM"
            and hmac.compare_digest(confirm[1].encode(), client_proof.encode())):
        close_pairing_code(config)  # A code works once
        logging.info("Pairing: a device paired with the code")
        record_client(writer, config, "paired with the code")
        await answer("PAIR_OK " + pairing["payload"].encode().hex())
        return
    left = pairing["tries"]
    logging.warning(f"Pairing: wrong code, {left} tries left")
    record_client(writer, config, "wrong pairing code" if left else
                  "wrong pairing code; the code is used up")
    if data:
        await answer("PAIR_FAILED")


# ---------------------------------------------------------------------------
# PSK authentication support (S5)
# ---------------------------------------------------------------------------


async def authenticate_client_multi(reader, writer, config):
    """Perform authentication handshake supporting token and PSK methods.

    Protocol:
      - Server sends: AUTH_REQUIRED <methods> <protocol_announcement()>\\n,
        e.g. AUTH_REQUIRED token,psk protocol=2 caps=ping,limits
      - Client sends: AUTH <token>\\n  or  PSK_AUTH <key>\\n
      - Server sends: AUTH_OK\\n  or  AUTH_FAIL\\n

    Returns True if auth succeeds (or no auth configured), False if it fails,
    and None if the client came to pair by code instead: see pair_by_code().
    """
    credentials = auth_credentials(config)
    if not credentials:
        return True

    try:
        # Clients of every version go by the first word and, with more than
        # one method, the second. What follows is for newer clients.
        writer.write(f"AUTH_REQUIRED {','.join(credentials)} "
                     f"{protocol_announcement()}\n".encode())
        await writer.drain()

        data = await asyncio.wait_for(reader.readline(), timeout=10)
        if not data:
            logging.warning("Auth: client disconnected before sending credentials")
            return False

        client_msg = data.decode(errors="replace").strip()
        if client_msg.startswith("PAIR "):
            try:
                await pair_by_code(reader, writer, config, client_msg[5:])
            except OSError as e:  # The app went away
                logging.debug(f"Pairing: {e}")
            return None
        # Never log the credential itself (not even a prefix)
        logging.info(f"Auth: received {describe_auth_message(client_msg)}")

        # Token auth
        if client_msg.startswith("AUTH ") and secret_matches(client_msg[5:], credentials.get("token", "")):
            writer.write(b"AUTH_OK\n")
            await writer.drain()
            return True

        # PSK auth
        if client_msg.startswith("PSK_AUTH ") and secret_matches(client_msg[9:], credentials.get("psk", "")):
            writer.write(b"AUTH_OK\n")
            await writer.drain()
            return True

        logging.warning(f"Auth: credential mismatch ({describe_auth_message(client_msg)})")
        writer.write(b"AUTH_FAIL\n")
        await writer.drain()
        return False

    except asyncio.TimeoutError:
        logging.warning("Auth timeout - client did not respond")
        return False
    except Exception as e:
        logging.error(f"Auth error: {e}")
        return False


# ---------------------------------------------------------------------------
# __main__ with CLI dispatch
# ---------------------------------------------------------------------------


def add_setup_arguments(p):
    p.add_argument("--yes", "-y", action="store_true",
                   help="ask nothing and use the recommended answers")
    p.add_argument("--connect", choices=list(CONNECT_MODES),
                   help="who can connect: " + "; ".join(
                       f"{mode} = {text}" for mode, text in CONNECT_MODES.items())
                   + ". New servers use lan, existing ones keep their setting")
    p.add_argument("--relay-host", default="",
                   help="with --connect relay: your server running relay_server.py")
    p.add_argument("--relay-port", type=int, default=DEFAULT_RELAY_PORT,
                   help="with --connect relay (default: %(default)s)")
    p.add_argument("--advertise", metavar="HOST",
                   help="address or name under which phones reach this computer, if the "
                        "detected one is wrong ('' = detect it again)")
    p.add_argument("--no-start", action="store_true",
                   help="write the configuration without starting the server")


def build_arg_parser():
    import argparse
    # allow_abbrev=False: a mistyped flag must be an error, not a guess
    p = argparse.ArgumentParser(
        prog="chess.py", allow_abbrev=False,
        description="Serves UCI chess engines to the app over the network.",
        epilog="Without a command it runs the server in this window, using "
               "the config.json in the current directory.")
    commands = p.add_subparsers(dest="command", metavar="COMMAND", title="commands")
    json_help = "print the result as JSON (progress goes to stderr)"

    up = commands.add_parser(
        "up", allow_abbrev=False,
        help="set up the server if needed, start it, test it and show the pairing QR code")
    add_setup_arguments(up)
    up.add_argument("--json", action="store_true", help=json_help)
    doctor = commands.add_parser(
        "doctor", allow_abbrev=False,
        help="test the engines, the server and every way to connect, and say how to fix problems")
    doctor.add_argument("--json", action="store_true", help=json_help)
    pair = commands.add_parser("pair", allow_abbrev=False,
                               help="show the pairing QR code of the running server")
    pair.add_argument("--json", action="store_true", help=json_help)
    pair.add_argument("--short-code", action="store_true",
                      help="with --json: also open pairing by a code to type into the "
                           "app, and print it as \"short_code\"")
    pair.add_argument("--code", action="store_true",
                      help="with --json: include the text of the QR code, which "
                           "contains the access token")
    down = commands.add_parser("down", allow_abbrev=False, help="stop the server")
    down.add_argument("--json", action="store_true", help=json_help)
    add = commands.add_parser("add-engine", allow_abbrev=False,
                              help="add a UCI engine that is not in the engines folder")
    add.add_argument("path", help="the program of the engine")
    add.add_argument("--name", help="its name in the app (default: the name it reports)")
    add.add_argument("--json", action="store_true", help=json_help)
    remove = commands.add_parser("remove-engine", allow_abbrev=False,
                                 help="remove an engine added with add-engine")
    remove.add_argument("name")
    remove.add_argument("--json", action="store_true", help=json_help)
    window = commands.add_parser("window", allow_abbrev=False,
                                 help="open a window to manage the server")
    window.add_argument("--start-only", action="store_true",
                        help="start the server in the background without opening a window")

    run = p.add_argument_group("running in this window")
    run.add_argument("--pair", action="store_true",
                     help="show a pairing QR code, then run the server")
    run.add_argument("--pair-only", action="store_true",
                     help="show the QR code, write the connection file and exit")
    run.add_argument("--connection-file", action="store_true",
                     help="write the .chessuci connection file and exit")
    run.add_argument("--stop", action="store_true",
                     help="stop a running server (via PID file)")
    run.add_argument("--stop-if-running", action="store_true",
                     help="like --stop, but succeed if no server runs")
    eng = p.add_argument_group("engines")
    eng.add_argument("--add-engine", metavar="PATH", help="add an engine to config.json")
    eng.add_argument("--name", help="engine name (with --add-engine)")
    eng.add_argument("--port", type=int, help="engine port (with --add-engine)")
    return p


def show_pairing():
    """Print the QR code and write the connection file for the loaded config.

    Returns the path of the file and the text of the QR code.
    """
    async def pair():
        upnp_res, relay_res = await _resolve_endpoints(config)
        payload = generate_pairing_qr(config, upnp_res, relay_res)
        return generate_connection_file(config, upnp_res, relay_res), pairing_code(payload)
    path, code = asyncio.run(pair())
    path = os.path.abspath(path)
    print(f"  Or send this file to the phone and open it there: {path}")
    print("  It contains the access token, so treat it like a password.\n")
    return path, code


def pairing_addresses(payload):
    """What to type in the app if it does not find this computer by itself:
    the address at home and the Tailscale address, if there is one."""
    engines = payload.get("engines") or [{}]
    port = payload.get("port") or engines[0].get("port") or 9998
    hosts = [payload.get("host"), payload.get("tailscale_host")]
    return [host if port == 9998 else f"{host}:{port}"
            for i, host in enumerate(hosts) if host and host not in hosts[:i]]


def show_pairing_code(payload_text):
    """Open pairing by code for the loaded config and say how to use it.

    payload_text is the text of the QR code. Returns the code and the
    addresses of this computer; the code is "" if this server cannot pair
    by code.
    """
    addresses = pairing_addresses(json.loads(payload_text))
    code = open_pairing_code(config, payload_text)
    if code:
        half = len(code) // 2
        print(f"  No camera? In the app choose Enter Code and type:  {code[:half]} {code[half:]}")
        print(f"  The code works once, for {PAIRING_SECONDS // 60} minutes. If the app does not "
              f"find this computer,\n  also enter its address: {' or '.join(addresses)}\n")
    return code, addresses


if __name__ == "__main__":
    # Engine names and paths may not fit a legacy output encoding (Windows)
    for _stream in (sys.stdout, sys.stderr):
        if hasattr(_stream, "reconfigure"):
            _stream.reconfigure(errors="replace")

    # CLI dispatch: check argv before loading config
    args = build_arg_parser().parse_args()

    if args.command:
        # server_setup imports this module under its normal name
        sys.modules["chess"] = sys.modules[__name__]
        try:
            import server_setup
        except ImportError as e:
            if e.name != "server_setup":
                raise
            sys.exit("ERROR: server_setup.py is missing. It belongs next to chess.py.")
        sys.exit(server_setup.run(args))

    if args.add_engine is not None:
        run_add_engine(sys.argv)
        sys.exit(0)

    if args.stop or args.stop_if_running:
        # Load config just to get pid_file path
        try:
            with open("config.json") as f:
                _cfg = json.load(f)
        except (FileNotFoundError, json.JSONDecodeError):
            _cfg = {}
        pid_path = _cfg.get("pid_file", "chess-uci-server.pid")
        sys.exit(0 if stop_server(pid_path, missing_ok=args.stop_if_running) else 1)

    # Normal server startup: load config
    _init_from_config(load_config())

    if args.connection_file:
        _prepare_engine_registry()

        async def _generate_connection():
            upnp_res, relay_res = await _resolve_endpoints(config)
            path = generate_connection_file(config, upnp_res, relay_res)
            print(f"Connection file written to: {path}")
        asyncio.run(_generate_connection())
        sys.exit(0)

    if args.pair or args.pair_only:
        if not args.pair_only:
            # The server started after pairing would refuse to run, so do
            # not print a QR code for it.
            try:
                create_ssl_context(config)
            except TLSInitError as e:
                setup_logging(config)
                logging.error(str(e))
                logging.error("Refusing to start: TLS was requested but could "
                              "not be initialized. No QR code was generated.")
                sys.exit(1)
        _prepare_engine_registry()
        if not ALL_ENGINES:
            report_no_engines(config)
            sys.exit(1)
        show_pairing()
        if args.pair_only:
            sys.exit(0)
    sys.exit(asyncio.run(main()))
