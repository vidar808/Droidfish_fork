#!/bin/bash
# Chess UCI Server - Linux Installation Script
set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ENGINES_DIR="$SCRIPT_DIR/engines"

echo ""
echo "  Chess UCI Server - Linux Installer"
echo "  ==================================="
echo ""

# ── Step 1: Check Python ──────────────────────────────────────────

if ! command -v python3 &> /dev/null; then
    echo "  ERROR: Python 3 is not installed."
    echo "  Install it with: sudo apt install python3 python3-pip"
    exit 1
fi

PYTHON_VERSION=$(python3 -c 'import sys; print(f"{sys.version_info.major}.{sys.version_info.minor}")')
PYTHON_MAJOR=$(python3 -c 'import sys; print(sys.version_info.major)')
PYTHON_MINOR=$(python3 -c 'import sys; print(sys.version_info.minor)')

if [ "$PYTHON_MAJOR" -lt 3 ] || ([ "$PYTHON_MAJOR" -eq 3 ] && [ "$PYTHON_MINOR" -lt 7 ]); then
    echo "  ERROR: Python 3.7+ is required (found $PYTHON_VERSION)"
    exit 1
fi

echo "  [1/5] Python $PYTHON_VERSION .............. OK"

# ── Step 2: Install Python dependencies ───────────────────────────

DEP_FAIL=0
MISSING_DEPS=""

if pip3 install -q -r "$SCRIPT_DIR/requirements.txt" 2>/dev/null; then
    echo "  [2/5] Python dependencies ........... OK"
else
    # Bulk install failed — check each dependency individually
    for dep in qrcode zeroconf miniupnpc psutil; do
        if ! python3 -c "import $dep" 2>/dev/null; then
            if ! pip3 install -q "$dep" 2>/dev/null; then
                DEP_FAIL=$((DEP_FAIL + 1))
                MISSING_DEPS="$MISSING_DEPS $dep"
            fi
        fi
    done

    if [ "$DEP_FAIL" -eq 0 ]; then
        echo "  [2/5] Python dependencies ........... OK"
    else
        echo "  [2/5] Python dependencies ........... PARTIAL"
        echo "        Failed to install:$MISSING_DEPS"
        for dep in $MISSING_DEPS; do
            case "$dep" in
                qrcode)   echo "          - qrcode: QR pairing display unavailable" ;;
                zeroconf) echo "          - zeroconf: mDNS auto-discovery disabled" ;;
                miniupnpc) echo "          - miniupnpc: UPnP port mapping disabled" ;;
                psutil)   echo "          - psutil: verified stop requires Linux pidfd support" ;;
            esac
        done
        echo "        Install manually: pip3 install$MISSING_DEPS"
    fi
fi

# ── Step 3: Detect engines ────────────────────────────────────────

ENGINE_COUNT=0

# Check engines/ folder
if [ -d "$ENGINES_DIR" ]; then
    for f in "$ENGINES_DIR"/*; do
        [ -f "$f" ] && [ -x "$f" ] && ENGINE_COUNT=$((ENGINE_COUNT + 1))
    done
fi

# Check system stockfish
if command -v stockfish &> /dev/null; then
    SYSTEM_SF=$(which stockfish)
    ENGINE_COUNT=$((ENGINE_COUNT + 1))
fi

if [ "$ENGINE_COUNT" -eq 0 ]; then
    echo "  [3/5] No engines found"
    echo ""
    echo "  You need at least one UCI engine. Options:"
    echo "    a) Install Stockfish:  sudo apt install stockfish"
    echo "    b) Place engine binaries in: $ENGINES_DIR/"
    echo "       (make sure they are executable: chmod +x <engine>)"
    echo ""
    read -p "  Install Stockfish via apt now? [Y/n] " install_sf
    if [[ ! "$install_sf" =~ ^[Nn]$ ]]; then
        sudo apt-get update -qq && sudo apt-get install -y -qq stockfish
        SYSTEM_SF=$(which stockfish)
        ENGINE_COUNT=1
        echo "  [3/5] Stockfish installed ........... OK"
    else
        echo ""
        echo "  WARNING: No engines available. Add engines before starting the server."
        echo "           Place executables in: $ENGINES_DIR/"
    fi
else
    echo "  [3/5] Found $ENGINE_COUNT engine(s) ........... OK"
fi

# ── Step 4: Generate config.json ──────────────────────────────────

if [ ! -f "$SCRIPT_DIR/config.json" ]; then
    python3 - "$SCRIPT_DIR" "${SYSTEM_SF:-}" <<'PYTHON'
import json
import os
from pathlib import Path
import runpy
import secrets
import sys

root = Path(sys.argv[1])
with (root / "example_config.json").open() as template:
    config = json.load(template)
# The folder ships with a README, so look for executables.
if sys.argv[2] and not any(p.is_file() and os.access(p, os.X_OK)
                           for p in (root / "engines").glob("*")):
    config["engines"] = {"Stockfish": {"path": sys.argv[2], "port": 9998}}
if not config.get("auth_token"):
    config["auth_token"] = secrets.token_hex(16)
    config["auth_method"] = "token"
write = runpy.run_path(str(root / "chess.py"))["write_private_json"]
write(config, root / "config.json")
PYTHON

    echo "  [4/5] Config generated .............. OK"
else
    echo "  [4/5] Config exists ................. OK (kept existing)"
fi

# ── Step 5: Connectivity ─────────────────────────────────────────

# Read base_port from config (default 9998)
BASE_PORT=$(python3 -c "
import json
try:
    with open('$SCRIPT_DIR/config.json') as f:
        print(json.load(f).get('base_port', 9998))
except: print(9998)
" 2>/dev/null)

echo ""
echo "  [5/5] Connectivity"
echo "  How will clients connect?"
echo "    1) LAN only     - mDNS auto-discovery, private addresses only (default)"
echo "    2) Internet     - Opens port $BASE_PORT here and on the router; uses TLS and a token"
echo "    3) Relay mode    - No port forwarding needed"
read -p "  Select [1]: " conn_choice
conn_choice=${conn_choice:-1}

if [ "$conn_choice" = "2" ] && ! python3 - "$SCRIPT_DIR" <<'PYTHON'
import json
from pathlib import Path
import runpy
import sys

root = Path(sys.argv[1])
path = root / "config.json"
server = runpy.run_path(str(root / "chess.py"))
config = json.loads(path.read_text())
try:
    server["allow_internet_clients"](config, str(root / "certs"))
except Exception as error:
    raise SystemExit(f"  ERROR: could not create a TLS certificate: {error}")
server["write_private_json"](config, path)
PYTHON
then
    echo "  Using LAN-only access. Install openssl and run install.sh again."
    conn_choice=1
fi

if [ "$conn_choice" != "2" ]; then
    # A kept config.json may come from an older version or an earlier choice of
    # Internet access, so make it match the choice.
    python3 - "$SCRIPT_DIR" <<'PYTHON'
import json
from pathlib import Path
import runpy
import sys

root = Path(sys.argv[1])
path = root / "config.json"
server = runpy.run_path(str(root / "chess.py"))
config = json.loads(path.read_text())
removed = server["restrict_to_lan"](config)
server["write_private_json"](config, path)
if removed:
    print("  Removed public addresses from the trusted list: " + ", ".join(removed))
PYTHON
fi

if [ "$conn_choice" = "2" ]; then
    # Open firewall port
    if command -v ufw &> /dev/null; then
        echo "  Opening port $BASE_PORT in UFW..."
        sudo ufw allow "$BASE_PORT/tcp" comment "Chess UCI Server" 2>/dev/null && \
            echo "  UFW rule added for port $BASE_PORT" || \
            echo "  WARNING: Failed to add UFW rule (may need sudo)"
    else
        echo "  Opening port $BASE_PORT in iptables..."
        sudo iptables -A INPUT -p tcp --dport "$BASE_PORT" -j ACCEPT 2>/dev/null && \
            echo "  iptables rule added for port $BASE_PORT" || \
            echo "  WARNING: Failed to add iptables rule (may need sudo)"
    fi
    echo "  [5/5] Firewall ...................... OK"

elif [ "$conn_choice" = "3" ]; then
    # Relay mode — update config.json with relay settings
    read -p "  Relay server URL [spacetosurf.com]: " relay_url
    relay_url=${relay_url:-spacetosurf.com}
    read -p "  Relay port [19000]: " relay_port
    relay_port=${relay_port:-19000}

    python3 - "$SCRIPT_DIR" "$relay_url" "$relay_port" <<'PYTHON'
import json
from pathlib import Path
import runpy
import secrets
import sys

root = Path(sys.argv[1])
path = root / "config.json"
with path.open() as source:
    config = json.load(source)
port = int(sys.argv[3])
if not 1 <= port <= 65535:
    raise SystemExit("Relay port must be in 1..65535")
config.update(relay_server_url=sys.argv[2], relay_server_port=port,
              enable_upnp=False, enable_single_port=True)
if len(config.get("server_secret", "")) < 32:
    config["server_secret"] = secrets.token_hex(32)
write = runpy.run_path(str(root / "chess.py"))["write_private_json"]
write(config, path)
print(f"  Relay configured: {sys.argv[2]}:{port}")
PYTHON
    echo "  [5/5] Relay mode .................... OK"

else
    echo "  [5/5] LAN mode ...................... OK"
fi

# ── Done ──────────────────────────────────────────────────────────

echo ""
echo "  ==========================================="
echo "  Installation complete!"
echo "  ==========================================="
echo ""

read -p "  Start server now with QR pairing? [Y/n] " start_now
if [[ ! "$start_now" =~ ^[Nn]$ ]]; then
    echo ""
    echo "  Starting server with QR pairing..."
    echo ""
    cd "$SCRIPT_DIR"
    exec python3 chess.py --pair
fi

echo ""
echo "  To start later, run:"
echo "    cd $SCRIPT_DIR"
echo "    python3 chess.py --pair"
echo ""
echo "  Or use the interactive setup wizard:"
echo "    python3 chess.py --setup"
echo ""

# ── Optional: advanced setup ──────────────────────────────────────

read -p "  Install as systemd service? (for auto-start on boot) [y/N] " install_service
if [[ "$install_service" =~ ^[Yy]$ ]]; then
    SERVICE_FILE="/etc/systemd/system/chess-uci-server.service"

    sudo tee "$SERVICE_FILE" > /dev/null <<EOF
[Unit]
Description=Chess UCI Server
After=network.target

[Service]
Type=simple
User=$USER
WorkingDirectory=$SCRIPT_DIR
ExecStart=$(which python3) $SCRIPT_DIR/chess.py
ExecStop=$(which python3) $SCRIPT_DIR/chess.py --stop
Restart=on-failure
RestartSec=5
NoNewPrivileges=yes
ProtectSystem=full
PrivateTmp=yes

[Install]
WantedBy=multi-user.target
EOF

    sudo systemctl daemon-reload
    sudo systemctl enable chess-uci-server
    echo ""
    echo "  Service installed. Commands:"
    echo "    sudo systemctl start chess-uci-server"
    echo "    sudo systemctl status chess-uci-server"
    echo "    journalctl -u chess-uci-server -f"
fi
