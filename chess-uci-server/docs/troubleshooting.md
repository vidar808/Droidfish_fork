# Troubleshooting

**Start with `python3 chess.py doctor`** (`python chess.py doctor` on Windows) in the directory of the installer. It tests the engines, the server and every route, names the last client that was refused and why, and says how to fix what it finds. The rest of this page is for problems it does not solve.

## Setup

### No engines detected on startup

The server auto-discovers engines in the `engine_directory` (default: `deploy/<platform>/engines/`).

- Verify engine files are in the correct folder
- On Linux, ensure they are executable: `chmod +x deploy/linux/engines/*`
- On Windows, ensure `.exe` files are not blocked by SmartScreen (right-click > Properties > Unblock)
- Check server output for "Auto-discovered engine:" messages

### QR code not displaying (`--pair`)

- The `qrcode` package must be installed: `pip install qrcode`. The server does not install it while it runs; it says so and writes the connection file instead
- Run the install script first, or `pip install -r requirements.txt`

### DroidFish can't find the server (mDNS)

- Ensure `"enable_mdns": true` in config (default in example configs)
- The `zeroconf` package must be installed: `pip install zeroconf`
- Phone and server must be on the **same local network** (same WiFi)
- Some networks (corporate, guest WiFi, hotspots) block mDNS traffic
- Docker containers need `network_mode: host` for mDNS to work
- Alternative: use QR code pairing (`--pair`) which doesn't rely on mDNS for discovery

### The engine ignores an option set in the app

The server drops options that name files on the server, such as `SyzygyPath` and `Debug Log File`, and logs "Ignored command". Set them in `custom_variables` instead: see [Options clients may set](configuration.md#options-clients-may-set).

### The app offers fewer threads or less hash than the engine has

The server limits what a paired device can make an engine use: `Threads` to the number of CPUs, `Hash` to 1024 MB. Raise `max_threads` or `max_hash_mb` in `config.json`, or set the value yourself in `custom_variables`: see [Limits on engine resources](configuration.md#limits-on-engine-resources).

### A search ends by itself

`max_search_seconds` stops every search after that time; the log says "Stopping the search". Set it to `0` for analysis without a time limit.

### UPnP port mapping failed

- Not all routers support UPnP or have it enabled
- Check router settings to enable UPnP/NAT-PMP
- The `miniupnpc` package must be installed: `pip install miniupnpc`
- If UPnP is unavailable, alternatives:
  - Set up manual port forwarding on your router
  - Use relay mode (`relay_server_url`) for NAT traversal
  - Connect via LAN only (mDNS or QR on same network)

### Can't connect from outside the local network

By default only your own network and your Tailscale devices can connect. From elsewhere:

1. **Tailscale** (recommended) — install it on this computer and the phone, then run `python3 chess.py up` and scan the QR code again. See [tailscale.md](tailscale.md)
2. **A port on your router** — `python3 chess.py up --connect open` asks the router for a port through UPnP. If that fails, forward port 9998 TCP to this computer yourself
3. **Your own relay** — run `relay_server.py` on a server with a public address, then `python3 chess.py up --connect relay --relay-host HOST`. See [relay.md](relay.md)

## Connection Issues

### What the app says

The app tests all routes after pairing. To test again, open the server in **Manage Chess Engines > Configure Network Server** and tap **Test Connection**, or tap **Test** in the message shown when a game cannot use the server.

| The app says | What it means |
|---|---|
| Nothing answered | The computer is off, the server is not running, or a firewall drops the connection. `doctor` tells which |
| The server is running on this network, but port 9998 is blocked | The app received the server's announcement (mDNS), but could not connect: the computer's [firewall](#firewall-advanced) |
| The computer answered, but the chess server is not running on it | Start it: `python3 chess.py up`, or the server window on Windows |
| Not from here | Normal: your home address works only at home, and many routers do not let you use the internet address from inside |
| Tailscale is off on this device | Open the Tailscale app on the phone and connect |
| This is not the server this device was paired with | The certificate changed. If you set the server up again, pair again: `python3 chess.py pair`. If not, something else answers at this address |
| The server no longer accepts this device's access token | The token changed. Pair again |
| The server does not accept connections from this device's network | See the next section |
| The server has no room for another connection | `max_connections` is reached |
| The relay works, but the chess server is not connected to it | The server is off or has no internet access |

Pairing again updates the connection in the app; you do not need to delete the old one.

### Pairing by code

For a phone that cannot scan the QR code: `python3 chess.py pair` (or *Pair by code...* in the window) shows 6 digits. In the app choose **Enter Code** and type them. A code works once, for 10 minutes.

| The app says | What it means |
|---|---|
| No chess server was found on this network | The phone is on another network (mobile data, guest Wi-Fi), or the network does not pass on the server's announcement. Type the address shown next to the code, e.g. `192.168.1.20`. Away from home, type the Tailscale address |
| The server shows no code right now | The 10 minutes are over, the code was used, or the server was set up again. Show a new one. This also appears if the phone reaches the server over the internet: pairing by code works at home and over Tailscale only |
| The code is not right | A typing mistake, or the code of another server on the network: then also type the address. After 5 wrong tries the server needs a new code |
| This server cannot pair by code | The server is older, or runs without encryption or without a login. Run `python3 chess.py up` with the current version, or use the QR code or the pairing file |

`python3 chess.py doctor` shows a wrong code under *Last client*.

### "Untrusted source" / connection rejected

The default config only admits localhost, private LAN ranges and (with `enable_tailscale`) verified Tailscale devices. The server log names the rejected IP:

- Connecting over Tailscale: make sure `tailscale` works on the server (`tailscale status`) and the phone's Tailscale VPN is on. In Docker the CLI is not available inside the container: add `"100.64.0.0/10"` to `trusted_subnets` instead (see [tailscale.md](tailscale.md)).
- Add the client's IP to `trusted_sources` in `config.json`
- Or add the client's subnet to `trusted_subnets`
- Restart the server after config changes

Avoid `"enable_auto_trust": true` / `"enable_trusted_sources": false` on any server reachable from the internet.

## Engine Issues

### Engine fails to start

- Verify the engine is in `deploy/<platform>/engines/` (or the path in config is correct)
- Check execute permission: `chmod +x deploy/linux/engines/stockfish`
- Test the engine directly: `./deploy/linux/engines/stockfish` should respond to the `uci` command
- On Linux, ensure the binary matches your CPU architecture (x86_64, ARM, etc.)

### Engine responds slowly

- Check `info_throttle_ms` isn't set too high
- Verify engine resource settings (`Threads`, `Hash` in `custom_variables`)
- The `inactivity_timeout` may be too short — increase it in config

### "Engine already in use"

- Another client is connected to the same engine
- Each engine handles one client at a time
- Disconnect the other client, or add a second instance of the engine with a different name

## TLS Issues (Advanced)

### "SSL certificate verify failed"

- Self-signed certificates require the client to accept the fingerprint
- Ensure `tls_cert_path` and `tls_key_path` point to valid files
- Check certificate hasn't expired: `openssl x509 -in cert.pem -noout -dates`

### Replacing the certificate

Delete the `certs` folder, clear `tls_cert_path` and `tls_key_path` in `config.json`, run `python3 chess.py up --connect lan` and scan the QR code again.

## Firewall (Advanced)

`doctor` reports a firewall that blocks the port. To open it by hand:

### Linux (UFW)

```bash
sudo ufw allow 9998/tcp
```

### Linux (iptables)

```bash
sudo iptables -A INPUT -p tcp --dport 9998 -j ACCEPT
```

### Windows

```cmd
REM As Administrator
netsh advfirewall firewall add rule name="Chess UCI Server" dir=in action=allow protocol=TCP localport=9998
```

Or enable automatic management in config: `"enable_firewall_rules": true` (requires Administrator).

## Relay Issues (Advanced)

See [relay.md](relay.md) for full relay server documentation.

### Relay connection failing

- Verify the relay server is running and accessible
- Check `relay_server_url` and `relay_server_port` in config
- The relay server must be reachable from both the server and client

### Session ID mismatch

- If using `server_secret`, ensure it hasn't changed since generating the connection file
- Pair the app again: `python3 chess.py pair`

## Logging

### Finding logs

- Logs are in the directory specified by `base_log_dir` (empty = current directory)
- `server.log` — main server events
- Per-engine UCI logs (when `enable_uci_log` is true)

### Enabling verbose logging

```json
{
  "enable_server_log": true,
  "enable_uci_log": true,
  "detailed_log_verbosity": true,
  "display_uci_communication": true
}
```

## Server Management

### Server won't stop with `--stop`

- Check `pid_file` setting matches what was used when starting
- Manually find the process: `ps aux | grep chess.py` (Linux) or `tasklist | findstr python` (Windows)
- Kill manually: `kill <pid>` (Linux) or `taskkill /PID <pid>` (Windows)

### Server crashes on startup

- Validate `config.json` is valid JSON: `python3 -c "import json; json.load(open('config.json'))"`
- Check required keys are present (`host`, `max_connections`, `trusted_sources`, `trusted_subnets`)
- Ensure at least one engine is available (in `engines` or `engine_directory`)

## Permission Issues

### Linux

```bash
# Engine not executable
chmod +x deploy/linux/engines/*

# Port below 1024 requires root (use ports >= 1024 instead)
```

### Windows

- Run as Administrator for firewall rule management
- Ensure engine `.exe` is not blocked by SmartScreen (right-click > Properties > Unblock)
- Antivirus may block engine executables — add exceptions as needed
