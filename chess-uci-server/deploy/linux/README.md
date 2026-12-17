# Chess UCI Server - Linux Deployment

## Quick Deploy (3 steps)

```bash
# 1. Install
chmod +x install.sh
./install.sh

# 2. Place engine(s) in the engines folder
cp /path/to/stockfish engines/
chmod +x engines/stockfish

# 3. Start with QR pairing
python3 chess.py --pair
```

Scan the QR code from DroidFish (Network Engines > Scan QR) and you're playing.

**What happens automatically:**
- Engines in `engines/` are auto-discovered
- All engines are multiplexed on a single port (9998)
- mDNS advertises the server on your local network
- Only devices on your own network (or your Tailscale network) can connect
- An access token is created, which the QR code passes to the app
- A QR code is displayed for instant DroidFish pairing

No config editing is needed on your own network. For access from elsewhere, use [Tailscale](../../docs/tailscale.md), or choose *Internet* in the installer, which sets up TLS and asks the router for a port.

## Alternative: Interactive Setup Wizard

```bash
python3 chess.py --setup
```

The wizard walks you through engine selection, security, and connectivity options.

## Alternative: Docker

Run these from the `chess-uci-server` directory (the build context is the
server root, because `deploy/linux/chess.py`, `relay_server.py` and
`requirements.txt` are symlinks that Docker cannot follow):

```bash
# Build and start with Docker Compose
docker compose -f deploy/linux/docker-compose.yml build
docker compose -f deploy/linux/docker-compose.yml up -d

# With relay server for NAT traversal
docker compose -f deploy/linux/docker-compose.yml --profile relay up -d

# Or plain docker
docker build -f deploy/linux/Dockerfile -t chess-uci-server .
docker run -d -p 9998:9998 chess-uci-server
```

The image runs as an unprivileged user (`chess`, UID 10001) and includes all
Python dependencies plus **Debian's packaged Stockfish** at
`/usr/games/stockfish`, which the built-in `config.json` (generated from
`example_config.json`) registers explicitly as engine `Stockfish`. The Debian
package is an older Stockfish release, **not Stockfish 19**. For a newer or
different engine, put Linux binaries in `deploy/linux/engines/` and uncomment
the `./engines:/app/engines:ro` volume: executables there are auto-discovered
(they must be executable by UID 10001).

Logs and the generated connection file go to the `chess-data` volume
(`/app/data`). To use your own `config.json`, uncomment its volume line. Mount
it writable if you set `relay_server_url` without a `server_secret`: the server
generates the secret and saves it to `config.json`, which fails on a read-only
mount. Alternatively set `server_secret` (at least 32 characters, e.g.
`openssl rand -hex 32`) yourself and mount the file `:ro`. Without your own
config, a generated secret only lasts as long as the container, so relay
session IDs change when the container is recreated.

mDNS and UPnP do not work from the default bridge network; use
`network_mode: host` if you need them.

## Engine Binaries

Place UCI engine executables in `engines/` — they are auto-discovered on startup.

```bash
# System package
sudo apt install stockfish

# Or download and place manually
wget https://stockfishchess.org/files/stockfish-linux-x86-64-avx2.tar.gz
tar xzf stockfish-*.tar.gz -C engines/
chmod +x engines/stockfish
```

See `engines/README.md` for download links for popular engines.

## Other Commands

```bash
./start-server.sh                 # Start the server
./start-server.sh --pair          # Start with QR pairing
./start-server.sh --background    # Start in background (detached)
./stop-server.sh                  # Stop a running server
./uninstall.sh                    # Remove server, service, and dependencies

python3 chess.py --pair           # Start server + display QR code
python3 chess.py --pair-only      # Display QR code and exit
python3 chess.py --connection-file # Generate .chessuci file and exit
python3 chess.py --stop           # Stop a running server
python3 chess.py --help           # Show all CLI options
```

---

## Advanced Configuration

The sections below are optional. The default config enables all automated features. Edit `config.json` only if you need to customize behavior.

See `docs/configuration.md` for the complete reference of all config keys.

### systemd Service (auto-start on boot)

The installer offers this optionally. To set up manually:

1. Edit `chess-uci-server.service` with your paths and user
2. Install:
   ```bash
   sudo cp chess-uci-server.service /etc/systemd/system/
   sudo systemctl daemon-reload
   sudo systemctl enable --now chess-uci-server
   ```
3. Manage:
   ```bash
   sudo systemctl status chess-uci-server
   journalctl -u chess-uci-server -f
   ```

### Firewall Rules

Only needed if your network blocks traffic or you've disabled UPnP:

```bash
# UFW
sudo ufw allow 9998/tcp

# iptables
sudo iptables -A INPUT -p tcp --dport 9998 -j ACCEPT
```

### TLS Encryption

```bash
# Generate self-signed certificate
openssl req -x509 -newkey rsa:4096 -keyout key.pem -out cert.pem -days 365 -nodes
```

Add to `config.json`:
```json
{
  "enable_tls": true,
  "tls_cert_path": "cert.pem",
  "tls_key_path": "key.pem"
}
```

### Authentication

Add to `config.json`:
```json
{
  "auth_method": "token",
  "auth_token": "your-secret-token"
}
```

### IP Restrictions

To replace auto-trust with explicit IP control:
```json
{
  "enable_auto_trust": false,
  "enable_trusted_sources": true,
  "trusted_sources": ["192.168.1.50"],
  "trusted_subnets": ["192.168.1.0/24"]
}
```

### Relay Server (Remote Access Without Port Forwarding)

For accessing the server from outside your LAN without UPnP:
```json
{
  "relay_server_url": "your-vps.example.com",
  "relay_server_port": 19000,
  "server_secret": "a-random-secret-string"
}
```

### Multiple Ports (One Per Engine)

To use separate ports instead of single-port mode:
```json
{
  "enable_single_port": false,
  "engines": {
    "Stockfish": { "path": "engines/stockfish", "port": 9998 },
    "Dragon": { "path": "engines/dragon", "port": 9999 }
  }
}
```
