# Configuration Reference

All settings are in `config.json`, in the directory of the installer. `python3 chess.py up` (which the installers run) creates it. After editing it, run `up` again to apply and test the changes.

## Defaults of a new installation

| Feature | Config Key | Default | What It Does |
|---------|-----------|---------|--------------|
| Single-port mode | `enable_single_port` | `true` | All engines on one port — no multi-port setup |
| Engine auto-discovery | `engine_directory` | `deploy/<platform>/engines` | Drop executables in folder, they're found automatically |
| mDNS advertisement | `enable_mdns` | `true` | Clients discover the server on LAN automatically |
| LAN-only access | `enable_trusted_sources` | `true` | Only localhost and private LAN ranges (`trusted_sources`, `trusted_subnets`) may connect |
| Tailscale | `enable_tailscale` | `true` | If this machine is on a tailnet, its Tailscale address is advertised and verified tailnet devices are trusted ([Tailscale guide](tailscale.md)) |
| UPnP port mapping | `enable_upnp` | `false` | Off: opening a router port exposes the server to the internet |
| Auto-trust | `enable_auto_trust` | `false` | Off: would trust any IP that connects |
| Authentication | `auth_method` | `"token"` | A random token is created, which the QR code passes to the app |
| Encryption | `enable_tls` | `true` | A certificate is created, which the app recognises by its fingerprint from the QR code |

To change who can connect, use `python3 chess.py up --connect MODE`, which keeps these settings consistent: see [Who can connect](../README.md#who-can-connect).

---

## All Configuration Keys

### Network

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `host` | string | **required** | Bind address. Use `"0.0.0.0"` for all interfaces. |
| `base_port` | int | `9998` | Preferred port for single-port mode. If in use, the server automatically selects the next available port. |
| `max_connections` | int | **required** | Maximum concurrent client connections. |
| `enable_upnp` | bool | `false` | Ask the router for a public port via UPnP. Ignored unless a token or PSK is configured. Turn on TLS too. |
| `upnp_lease_duration` | int | `3600` | UPnP lease renewal interval (seconds). |

### Engines

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `engines` | object | `{}` | Explicit engine definitions (see below). Can be empty if using `engine_directory`. |
| `engine_directory` | string | `""` | Directory to scan for engine executables. All executables found are added automatically. |
| `custom_variables` | object | `{}` | UCI options set on every engine that has them (e.g., `{"Hash": "256"}`). See [Options clients may set](#options-clients-may-set). |
| `enable_single_port` | bool | `false` | Multiplex all engines on one port. |
| `default_engine` | string | `""` | Default engine in single-port mode (first engine if empty). |

#### Engine Entry (manual configuration)

Each engine is a key-value pair in `engines`. Only needed if you want explicit control over paths and ports instead of auto-discovery:

```json
"Stockfish": {
  "path": "/usr/games/stockfish",
  "port": 9998,
  "custom_variables": {
    "Threads": "4",
    "Hash": "512"
  }
}
```

| Field | Type | Required | Description |
|-------|------|----------|-------------|
| `path` | string | yes | Path to the engine executable. |
| `port` | int | yes | TCP port for this engine (ignored in single-port mode). |
| `custom_variables` | object | no | UCI options specific to this engine. Overrides global `custom_variables`. |

#### Auto-Discovery vs Manual Configuration

- **Auto-discovery** (`engine_directory`): The server scans the directory for executable files and assigns sequential ports. Engine names come from filenames (without extension). Best for quick deployment.
- **Manual** (`engines`): You specify exact paths, ports, and per-engine options. Best when you need specific port assignments or custom UCI options per engine.
- **Both**: You can use both. Auto-discovered engines are added alongside manually configured ones (without overriding them).

#### Options clients may set

Clients can send only standard UCI commands with valid arguments, and can set only options the engine declares, to values that fit the option's type. Text options such as Stockfish's `Debug Log File`, `SyzygyPath` and `EvalFile` name files on the server, so client values for them are ignored.

A command the server does not pass on is not sent in another form. `go movetime 2000ms` or `go perft 7` is refused as a whole, because without the part that cannot be used it would be a different search. A number outside the range the engine declares for an option is refused too.

`custom_variables` (global or per engine; names ignore case) changes what a client can do with an option:

- A fixed value, such as `"SyzygyPath": "/srv/tablebases"`, is sent to the engine and replaces whatever the client sends.
- `"override"` lets the client's value through, including for text options. Use it for a file option only if you trust every client with your files.

### Discovery & Connectivity

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `enable_mdns` | bool | `false` | Advertise via mDNS (`_chess-uci._tcp`). Clients on the same LAN discover the server automatically. |
| `enable_tailscale` | bool | `true` | Detect Tailscale (`tailscale status`). When connected, add the tailnet IPv4 address to pairing info and connection files, and trust clients that `tailscale whois` confirms are devices in your tailnet. No effect if Tailscale is not installed. See [tailscale.md](tailscale.md). |
| `advertise_wan_ip` | bool | `false` | Include this network's public address in pairing data. `up` turns it on only with `--connect open`. |
| `advertise_host` | string | `""` | Address to put in pairing data instead of the detected one, e.g. the host computer of a container, or a DNS name. Set it with `up --advertise HOST`. |
| `relay_server_url` | string | `""` | Relay server hostname for NAT traversal (connect from outside your LAN without port forwarding). |
| `relay_server_port` | int | `19000` | Relay server port. |
| `server_secret` | string | `""` | Secret for deterministic relay session IDs (HMAC-SHA256). |
| `connection_file_path` | string | `"connection.chessuci"` | Output path for `.chessuci` connection file. |

### Security

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `auth_method` | string | `"token"` | Select `"token"`, `"psk"`, `"both"` (either credential), or `"none"`. `"psk"` requires a PSK; `"both"` requires both credentials. |
| `auth_token` | string | `""` | Token for token-based authentication. Empty = no auth. |
| `psk_key` | string | `""` | Pre-shared key for PSK authentication. |
| `enable_trusted_sources` | bool | `true` | Restrict connections to trusted IPs/subnets. |
| `enable_auto_trust` | bool | `false` | Auto-trust any IP that connects. Convenient for setup, disable for production. |
| `trusted_sources` | list | **required** | Allowed IP addresses (when `enable_trusted_sources` is true). |
| `trusted_subnets` | list | **required** | Allowed subnets in CIDR notation. |

#### Security Profiles

**LAN + Tailscale (quick deploy default):**
```json
{
  "auth_method": "none",
  "enable_trusted_sources": true,
  "enable_auto_trust": false,
  "enable_tailscale": true,
  "enable_upnp": false,
  "trusted_sources": ["127.0.0.1", "::1"],
  "trusted_subnets": ["192.168.0.0/16", "10.0.0.0/8", "172.16.0.0/12", "fe80::/10", "fd00::/8"]
}
```

**Open (not recommended; trusted LAN only, never with UPnP):**
```json
{
  "auth_method": "none",
  "enable_trusted_sources": false
}
```

**Production (encrypted + authenticated):**
```json
{
  "auth_method": "token",
  "auth_token": "your-secret-token",
  "enable_tls": true,
  "tls_cert_path": "cert.pem",
  "tls_key_path": "key.pem",
  "enable_trusted_sources": true,
  "enable_auto_trust": false,
  "trusted_sources": ["192.168.1.50"],
  "trusted_subnets": ["192.168.1.0/24"]
}
```

### TLS

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `enable_tls` | bool | `false` | Enable TLS encryption. |
| `tls_cert_path` | string | `""` | Path to TLS certificate file. |
| `tls_key_path` | string | `""` | Path to TLS private key file. |

### Firewall

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `enable_firewall_rules` | bool | `false` | Enable automatic firewall rule management (Windows). |
| `enable_firewall_subnet_blocking` | bool | `false` | Block untrusted subnets via firewall. |
| `enable_firewall_ip_blocking` | bool | `false` | Block individual untrusted IPs via firewall. |
| `max_connection_attempts` | int | `5` | Max connection attempts before blocking an IP. |
| `connection_attempt_period` | int | `3600` | Time window for counting attempts (seconds). |
| `enable_subnet_connection_attempt_blocking` | bool | `false` | Enable subnet-level attempt blocking. |
| `max_connection_attempts_from_untrusted_subnet` | int | `10` | Max attempts from untrusted subnet. |

### Logging

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `base_log_dir` | string | `""` | Directory for log files. Empty = current directory. |
| `enable_server_log` | bool | `true` | Write `server.log` with server events. |
| `enable_uci_log` | bool | `false` | Write per-engine UCI communication logs. |
| `detailed_log_verbosity` | bool | `false` | Include UCI commands in logs. |
| `display_uci_communication` | bool | `false` | Print UCI traffic to console. |
| `Log_untrusted_connection_attempts` | bool | `true` | Log untrusted connection details. |

### Private files and process control

New and updated `config.json` and `.chessuci` files are replaced atomically
with Unix mode `0600`. Run processes that read them as their owning user.
On Windows files inherit permissions from their directory. For Docker
single-file mounts, supply a persistent `server_secret` before startup
when relay is enabled.

Engine, base and relay ports must be between 1 and 65535. Use zero to
disable inactivity monitoring, heartbeats or the watchdog. Connection
attempt limits and their time window must be positive.

`--stop` checks the process lifetime stored by the running server. For
older live servers that wrote only a PID, use the supervisor or terminal
that started them. Install `psutil` from `requirements.txt` for verified
stopping where Linux PID handles are unavailable.

#### Limits on engine resources

Engines offer up to 1024 threads and terabytes of hash memory. Without a limit, one paired device could stall the computer the server runs on.

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `max_threads` | int | `0` | Largest `Threads` value a client can set. `0` means the number of CPUs of this computer. |
| `max_hash_mb` | int | `1024` | Largest `Hash` value (megabytes) a client can set. `0` means no limit. |
| `max_search_seconds` | int | `0` | Stop any search after this many seconds. The engine then answers with its best move so far. `0` means no limit, which analysis ("infinite") needs. |

A larger value from a client is lowered to the limit, and the client is told. The server also lowers the maximum the engine advertises, so the app's settings offer only values that work. Values you set yourself in `custom_variables` are not limited: to give every client 16 GB of hash, set `"Hash": "16384"` there.

### Timeouts

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `inactivity_timeout` | int | `900` | Disconnect clients after N seconds without activity. A running search and replies to the heartbeat count as activity, so with `heartbeat_time` shorter than this a player can think as long as they like. Clients that vanish without closing the connection are dropped after about 4 minutes, even during a search. |
| `heartbeat_time` | int | `300` | Send heartbeat every N seconds. |
| `watchdog_timer_interval` | int | `300` | Watchdog check interval (seconds). |
| `session_keepalive_timeout` | int | `0` | Keep engine process alive after disconnect (seconds). 0 = disabled. |
| `info_throttle_ms` | int | `0` | Throttle UCI info output (milliseconds). 0 = disabled. |

### Server Management

| Key | Type | Default | Description |
|-----|------|---------|-------------|
| `pid_file` | string | `"chess-uci-server.pid"` | PID file path for `--stop` command. |

---

## Example Configurations

### Quick Deploy (auto-everything)

This is what the install scripts generate. No manual engine paths needed — engines are auto-discovered:

```json
{
  "host": "0.0.0.0",
  "base_port": 9998,
  "max_connections": 10,
  "enable_single_port": true,
  "enable_mdns": true,
  "enable_upnp": false,
  "enable_auto_trust": false,
  "enable_tailscale": true,
  "enable_trusted_sources": true,
  "auth_method": "token",
  "auth_token": "<generated by the installer>",
  "engine_directory": "deploy/linux/engines",
  "engines": {},
  "trusted_sources": ["127.0.0.1", "::1"],
  "trusted_subnets": ["192.168.0.0/16", "10.0.0.0/8", "172.16.0.0/12", "fe80::/10", "fd00::/8"]
}
```

### Secure Remote Access

TLS and the token protect this server instead of an address list, which would refuse clients outside your network. `python3 chess.py up --connect open` creates this setup.

```json
{
  "host": "0.0.0.0",
  "base_port": 9998,
  "max_connections": 10,
  "enable_single_port": true,
  "enable_mdns": true,
  "enable_upnp": true,
  "enable_tls": true,
  "tls_cert_path": "cert.pem",
  "tls_key_path": "key.pem",
  "auth_method": "token",
  "auth_token": "your-secret-token",
  "enable_auto_trust": false,
  "enable_trusted_sources": false,
  "trusted_sources": [],
  "trusted_subnets": [],
  "engine_directory": "deploy/linux/engines",
  "engines": {}
}
```

### Relay Server (Access From Anywhere)

An empty `server_secret` is generated and saved at the first start. If you set your own, use at least 32 characters.

```json
{
  "host": "0.0.0.0",
  "base_port": 9998,
  "max_connections": 10,
  "enable_single_port": true,
  "enable_mdns": true,
  "enable_upnp": false,
  "relay_server_url": "relay.example.com",
  "relay_server_port": 19000,
  "server_secret": "",
  "auth_method": "token",
  "auth_token": "your-secret-token",
  "engine_directory": "deploy/linux/engines",
  "engines": {},
  "trusted_sources": [],
  "trusted_subnets": []
}
```

### Multi-Port with Manual Engine Config

```json
{
  "host": "0.0.0.0",
  "max_connections": 10,
  "enable_single_port": false,
  "enable_mdns": true,
  "enable_upnp": false,
  "enable_auto_trust": false,
  "enable_trusted_sources": true,
  "auth_method": "none",
  "engines": {
    "Stockfish": {
      "path": "/usr/games/stockfish",
      "port": 9998,
      "custom_variables": { "Hash": "1024", "Threads": "4" }
    },
    "Dragon": {
      "path": "/usr/local/bin/dragon",
      "port": 9999
    }
  },
  "trusted_sources": ["127.0.0.1"],
  "trusted_subnets": ["192.168.1.0/24"]
}
```
