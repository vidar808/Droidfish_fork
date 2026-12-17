#!/bin/bash
# Chess UCI Server - Linux installation
#
# Installs the Python packages, then runs "chess.py up", which sets up the
# server, starts it, tests it and shows the pairing QR code. Run it again at
# any time: it keeps the configuration and repairs what is missing.
set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR"

usage() {
    echo "Usage: $0 [--yes] [--service] [options of \"chess.py up\"]"
    echo "  --yes                ask nothing, use the recommended answers"
    echo "  --service            also start the server when the computer starts (systemd)"
    echo "  --connect MODE       who can connect: lan (default), tailscale, open or relay"
    echo "  --relay-host HOST    your relay server, with --connect relay"
    echo "  --relay-port PORT    its port"
    echo "  --advertise HOST     address for phones to use, if the detected one is wrong"
    echo "  --no-start           set up only"
}

SERVICE=""
INTERACTIVE=1
START=1
UP_ARGS=()
while [ $# -gt 0 ]; do
    case "$1" in
        --service)  SERVICE=yes ;;
        --yes|-y)   INTERACTIVE=0; UP_ARGS+=("$1") ;;
        --no-start) START=0; UP_ARGS+=("$1") ;;
        --connect|--relay-host|--relay-port|--advertise)
            [ $# -ge 2 ] || { usage; exit 2; }
            UP_ARGS+=("$1" "$2"); shift ;;
        --help|-h)  usage; exit 0 ;;
        *)          echo "Unknown option: $1"; usage; exit 2 ;;
    esac
    shift
done
[ -t 0 ] || INTERACTIVE=0

echo ""
echo "  Chess UCI Server"
echo "  ================"

# ── Python ────────────────────────────────────────────────────────

if ! command -v python3 &> /dev/null; then
    echo "  ERROR: Python 3 is not installed. Install it, for example with:"
    echo "    sudo apt install python3 python3-venv"
    exit 1
fi
if ! python3 -c 'import sys; sys.exit(sys.version_info < (3, 9))'; then
    echo "  ERROR: Python 3.9 or newer is needed, this is $(python3 --version)"
    exit 1
fi

PY=python3
[ -x "$SCRIPT_DIR/.venv/bin/python" ] && PY="$SCRIPT_DIR/.venv/bin/python"

missing_packages() {
    local package missing=""
    for package in qrcode zeroconf psutil miniupnpc; do
        "$PY" -c "import $package" 2>/dev/null || missing="$missing $package"
    done
    echo "$missing"
}

# One at a time: a package that cannot be built must not block the others
install_packages() {
    local package
    for package in $(missing_packages); do
        "$PY" -m pip install -q "$package" >/dev/null 2>&1 || true
    done
}

if [ -n "$(missing_packages)" ]; then
    echo "  Installing Python packages:$(missing_packages)"
    install_packages
    if [ -n "$(missing_packages)" ] && [ "$PY" = python3 ]; then
        # Current Debian and Ubuntu do not let pip change the system Python
        # (PEP 668), so use a private environment next to the server.
        if python3 -m venv --system-site-packages "$SCRIPT_DIR/.venv" >/dev/null 2>&1; then
            PY="$SCRIPT_DIR/.venv/bin/python"
            install_packages
        else
            rm -rf "$SCRIPT_DIR/.venv"
            echo "  (For all features: sudo apt install python3-venv, then run this again)"
        fi
    fi
    for package in $(missing_packages); do
        case "$package" in
            qrcode)    echo "  Without qrcode there is no QR code; use the connection file" ;;
            zeroconf)  echo "  Without zeroconf the app cannot discover this server" ;;
            psutil)    echo "  Without psutil some older systems cannot stop the server by command" ;;
            miniupnpc) echo "  Without miniupnpc the router must be set up by hand (only for --connect open)" ;;
        esac
    done
fi

# ── Set up, start, test, pair ─────────────────────────────────────

STATUS=0
"$PY" "$SCRIPT_DIR/chess.py" up "${UP_ARGS[@]}" || STATUS=$?
[ -f config.json ] || exit "$STATUS"

# ── Start with the computer ───────────────────────────────────────

SERVICE_FILE="/etc/systemd/system/chess-uci-server.service"
if [ -z "$SERVICE" ] && [ "$INTERACTIVE" -eq 1 ] && [ "$STATUS" -eq 0 ] &&
        [ -d /run/systemd/system ] && [ ! -f "$SERVICE_FILE" ]; then
    read -r -p "  Start the server automatically when this computer starts? (y/n) [n]: " reply || reply=n
    [[ "$reply" =~ ^[Yy] ]] && SERVICE=yes
fi

if [ "$SERVICE" = yes ]; then
    if [ ! -d /run/systemd/system ]; then
        echo "  ERROR: This system does not use systemd, so --service cannot work."
        exit 1
    fi
    # Without a terminal, sudo must not wait for a password
    SUDO="sudo"
    [ "$INTERACTIVE" -eq 1 ] || SUDO="sudo -n"
    [ "$(id -u)" -ne 0 ] || SUDO=""
    SERVICE_PY=$(command -v "$PY")
    "$PY" chess.py down > /dev/null
    UNIT_DIR=${SCRIPT_DIR//%/%%}            # % is special in unit files
    $SUDO tee "$SERVICE_FILE" > /dev/null <<UNIT
[Unit]
Description=Chess UCI Server
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=$(id -un)
WorkingDirectory=$UNIT_DIR
ExecStart="${SERVICE_PY//%/%%}" "$UNIT_DIR/chess.py"
ExecStop="${SERVICE_PY//%/%%}" "$UNIT_DIR/chess.py" --stop
Restart=on-failure
RestartSec=5
NoNewPrivileges=yes
ProtectSystem=full
PrivateTmp=yes

[Install]
WantedBy=multi-user.target
UNIT
    $SUDO systemctl daemon-reload
    $SUDO systemctl enable chess-uci-server
    if [ "$START" -eq 1 ]; then
        $SUDO systemctl restart chess-uci-server
        echo "  The server now starts with this computer. Its log: journalctl -u chess-uci-server"
        sleep 3
        STATUS=0
        "$PY" "$SCRIPT_DIR/chess.py" doctor || STATUS=$?
    fi
fi
exit "$STATUS"
