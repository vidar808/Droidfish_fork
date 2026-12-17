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

- The `qrcode` package must be installed: `pip install qrcode`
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

### "Connection refused"

- Verify the server is running: `python3 chess.py` should show "Listening on ..."
- Check the port matches your client config (default: 9998)
- The server auto-selects an available port if the configured one is occupied. Check server output for "Port XXXX in use, using port YYYY" messages.
- Ensure `host` in `config.json` is `"0.0.0.0"` (not `"127.0.0.1"`) for remote access

### "Connection timed out"

- Server may not be reachable from the client's network
- Check if UPnP mapping succeeded (look for "UPnP: Mapped" in server output)
- Try relay mode for NAT traversal

### Client disconnects immediately

- If authentication is configured, ensure the client sends the correct token/PSK
- Check server logs for `AUTH_FAIL` messages
- If the token or certificate changed, scan the QR code again: `python3 chess.py pair`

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
