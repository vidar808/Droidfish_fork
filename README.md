# Chess UCI Integration Project

A unified development workspace combining **DroidFish** (Android chess GUI) and **Chess-UCI-Server** (Python network engine server) to create an enhanced, secure, cross-platform chess analysis system.

For current verification and remaining gates, see [project status](docs/current-status.md). Work is tracked in [GitHub Issues](https://github.com/vidar808/Droidfish_fork/issues); see [the contribution workflow](CONTRIBUTING.md) for ownership, commit links, review and reverts.

## Download the app

**[Download DroidFish 1.90-custom for Android](https://github.com/vidar808/Droidfish_fork/releases/latest)** (Android 5.0 or newer). Most phones need `DroidFish-1.90-custom-arm64-v8a.apk`; if unsure, take the `universal` APK. Open the file on the phone and allow installs from that source when asked. It installs alongside the official DroidFish rather than replacing it. The release page lists the changes, the SHA-256 checksums and the signing certificate.

## Architecture

```
┌─────────────────────┐    TCP/TLS       ┌──────────────────────┐
│   DroidFish App     │ ◄══════════════► │  Chess-UCI-Server    │
│   (Android Client)  │   UCI Protocol   │  (Python Server)     │
│                     │   + Auth Token   │                      │
│  NetworkEngine.java │                  │  chess.py (asyncio)  │
│  - TLS encryption   │   Discovery:     │  Manages engines:    │
│  - Token auth       │  mDNS/QR/Import  │  - Stockfish         │
│  - Initial retries  │                  │  - Rodent IV, etc.   │
│                     │                  │                      │
│  Built-in engines:  │                  │  Features:           │
│  - Stockfish 19     │                  │  - TLS + token auth  │
│  - Rodent IV        │                  │  - SessionManager    │
│  - Patricia 5.1     │                  │  - OutputThrottler   │
│                     │                  │  - mDNS + QR pairing │
│  Discovery:         │                  │  - Relay (NAT)       │
│  - NsdManager/mDNS  │                  │  - Docker support    │
│  - QR code scanner  │                  │                      │
└─────────────────────┘                  └──────────────────────┘
```

## Repository Structure

```
├── README.md                          # This file
├── docs/                              # Studies, guides and current verification status
│   ├── architecture.md                # System architecture deep-dive
│   ├── droidfish-features.md          # Complete feature reference
│   ├── droidfish-settings.md          # All ~90+ settings
│   ├── droidfish-game-logic.md        # MVC architecture internals
│   ├── droidfish-improvements.md      # Issues and proposals
│   ├── strengths-weaknesses.md        # Analysis of both projects
│   ├── improvement-plan.md            # Planned enhancements
│   └── integration-guide.md           # Setup, TLS, auth, discovery
├── droidfish/                         # DroidFish Android app
│   ├── DroidFishApp/                  # Main app module (compileSdk 36, minSdk 21 (Play 24))
│   └── build.gradle                   # Gradle 8.14.3 / AGP 8.13.2
├── chess-uci-server/                  # Python network engine server
│   ├── deploy/linux/                  # Linux deployment
│   │   ├── chess.py                   # Canonical server source (deployment link)
│   │   ├── relay_server.py            # Relay for NAT traversal
│   │   └── engines/                   # Engine binaries
│   ├── deploy/windows/                # Windows deployment
│   ├── tests/                         # Server and relay unit tests
│   └── docs/                          # Server documentation
├── qa/                                # Capability QA runner and test suites
│   ├── integration/                   # Server integration tests
│   ├── e2e/                           # End-to-end protocol tests
│   ├── stress/                        # Load and stability tests
│   ├── error/                         # Error handling tests
│   ├── android/                       # Emulator engine validation
│   └── fixtures/                      # Mock engine, client, test certs
└── engines/                           # Engine configurations
```

## Sub-Projects

### DroidFish (`/droidfish/`)

**Fork of**: [peterosterlund2/droidfish](https://github.com/peterosterlund2/droidfish)
**Language**: Java/C++ | **License**: GPL-3.0

A feature-rich Android chess application with three bundled engines, secure networking, and new analysis features.

**Bundled Engines:**
| Engine | Description |
|--------|-------------|
| **Stockfish 19** | NNUE engine, ARM NEON and x86 SSE4.1 builds |
| **Rodent IV** | Personality-based engine with 15+ playing styles (Tal, Fischer, Karpov, etc.), Chess960 support |
| **Patricia 5.1** | Aggressive triple-NNUE engine known for sharp tactical play; optional `XtremeEAS` mode pins the sacrifice net for maximum aggression |

**Key Features:**
- Engine-advertised UCI strength controls for adjustable difficulty (available options and ranges vary by engine)
- **Quick Play dialog** - one-tap game setup with ELO, time control, and color selection
- Full PGN/FEN support for game import/export (including SAF `content://` URIs on Android 11+)
- **Offline Opening Explorer** with bundled game statistics, curated gambits, local PGN/book import, and optional Lichess sources
- Unified offline opening book by default; selected user PGN/SQLite, Polyglot, CTG or ABK books take priority
- Endgame tablebase support (Syzygy 3-4-5-6 piece, Gaviota)
- Multi-PV engine analysis with real-time display
- Remote/network engine support via **TCP/TLS** with **token/PSK authentication**
- **QR code scanning**, **mDNS auto-discovery**, and **connection file import** for network engine pairing
- **Connection retries** with exponential backoff on the initial connection (mid-session reconnect is on the roadmap)
- **GameViewModel** for game state persistence across configuration changes
- Board editor, game annotations, ECO classification
- [Accessible play board](docs/board-accessibility.md) with square/piece labels, legal destinations, TalkBack actions and keyboard moves
- Localized in 15+ languages

**Build**: Gradle 8.14.3 / AGP 8.13.2 / Java 8 app sources / Android SDK 36 (minSdk 21, Play 24) / NDK 28.2.13676358

---

### Chess-UCI-Server (`/chess-uci-server/`)

**Source**: [vidar808/Chess-UCI-Server_Droidfish](https://github.com/vidar808/Chess-UCI-Server_Droidfish)
**Language**: Python | **License**: GPL-3.0

A Python asyncio-based server that bridges UCI chess engines to network clients (including DroidFish).

**Key Features:**
- Multi-engine support (Stockfish, Dragon, Berserk, ShashChess, Ethereal, etc.)
- Concurrent client handling via asyncio with configurable connection limits
- **TLS encryption** and **token-based authentication**
- **SessionManager** - keeps engine alive after disconnect for warm reattach
- **OutputThrottler** - rate-limits UCI info lines to save bandwidth
- **mDNS advertisement** (`_chess-uci._tcp`) for automatic discovery
- **QR code pairing** with JSON payload for instant client setup
- Dynamic UCI option management (global + per-engine custom variables)
- IP-based access control (individual IPs and CIDR subnets)
- Auto-trust mode for convenient setup
- Cross-platform firewall abstraction (Windows/Noop)
- Connection attempt monitoring and rate limiting
- Comprehensive logging (server events, UCI communication, untrusted attempts)
- Inactivity timeout and heartbeat mechanism (valid UCI `isready`)
- **Docker** support (Dockerfile + docker-compose.yml)
- Unit and socket tests plus real-engine TCP/TLS/relay acceptance
- Watchdog timer for server health monitoring
- Standalone Windows executable (ChessServer.exe)

**Configuration** (`config.json`):
```json
{
  "host": "0.0.0.0",
  "engines": {
    "Stockfish": {
      "path": "/path/to/stockfish",
      "port": 9998
    }
  },
  "max_connections": 5,
  "enable_trusted_sources": true,
  "trusted_sources": ["127.0.0.1"],
  "trusted_subnets": [],
  "enable_tls": false,
  "auth_token": "",
  "enable_mdns": true,
  "session_keepalive_timeout": 300,
  "info_throttle_ms": 100,
  "custom_variables": {
    "Hash": "128",
    "Threads": "2"
  }
}
```

---

## How They Connect

```
  DroidFish (Android)                    Chess-UCI-Server (Desktop/Cloud)
  ┌──────────────────┐                   ┌──────────────────────────────┐
  │  User Interface  │                   │  config.json (validated)     │
  │  Quick Play      │                   │  ┌────────┐  ┌────────────┐ │
  │  Game Logic      │   TCP/TLS Socket  │  │Port    │  │ Stockfish  │ │
  │  GameViewModel   │◄═════════════════►│  │9998    │──│ Process    │ │
  │                  │   UCI + Auth      │  │        │  │ (stdin/out)│ │
  │  NetworkEngine   │                   │  └────────┘  └────────────┘ │
  │  (TLS, Auth,     │   ┌──────────┐   │  ┌────────┐  ┌────────────┐ │
  │   Reconnect)     │   │ mDNS /   │   │  │Port    │  │ Dragon     │ │
  │                  │◄──│ QR Code  │──►│  │9999    │──│ Process    │ │
  │  NetworkDiscovery│   │ Discovery│   │  └────────┘  └────────────┘ │
  └──────────────────┘   └──────────┘   │  SessionManager / Throttler │
                                         │  Security / Logging / mDNS  │
                                         └──────────────────────────────┘
```

The connection flow:
1. Chess-UCI-Server starts, validates config, optionally enables TLS and mDNS
2. DroidFish discovers the server via **mDNS**, **QR scan**, **connection file import**, or **manual entry**
3. DroidFish opens a TCP/TLS socket, authenticates if required, sends UCI commands
4. The server proxies commands through SessionManager and OutputThrottler
5. On disconnect, engine stays warm via SessionManager for fast reconnection

## Documentation

See the [`docs/`](docs/) directory for detailed documentation:

| Document | Description |
|----------|-------------|
| [Architecture](docs/architecture.md) | System architecture and component deep-dive |
| [DroidFish Features](docs/droidfish-features.md) | Complete feature reference (UI, engines, PGN, etc.) |
| [DroidFish Settings](docs/droidfish-settings.md) | All ~90+ configurable settings |
| [DroidFish Game Logic](docs/droidfish-game-logic.md) | MVC architecture, controller/model internals |
| [DroidFish Improvements](docs/droidfish-improvements.md) | Issues, proposals, and status |
| [Strengths & Weaknesses](docs/strengths-weaknesses.md) | Analysis of both projects |
| [Improvement Plan](docs/improvement-plan.md) | Planned enhancements and roadmap |
| [Integration Guide](docs/integration-guide.md) | Setup, TLS, auth, QR pairing, and connection instructions |

Server-specific documentation is in [`chess-uci-server/docs/`](chess-uci-server/docs/):
[Configuration](chess-uci-server/docs/configuration.md) |
[Protocol](chess-uci-server/docs/protocol.md) |
[Relay Server](chess-uci-server/docs/relay.md) |
[Troubleshooting](chess-uci-server/docs/troubleshooting.md)

## UCI Protocol Basics

The Universal Chess Interface (UCI) protocol is a text-based standard for communication between chess GUIs and engines:

| Direction | Commands | Description |
|-----------|----------|-------------|
| GUI → Engine | `uci` | Request engine identification |
| GUI → Engine | `isready` | Check if engine is ready |
| GUI → Engine | `position startpos moves e2e4 e7e5` | Set board position |
| GUI → Engine | `go depth 20` | Start searching |
| GUI → Engine | `stop` | Stop searching |
| Engine → GUI | `id name Stockfish`, `uciok` | Engine identification |
| Engine → GUI | `readyok` | Engine is ready |
| Engine → GUI | `info depth 20 score cp 30 pv e2e4` | Search progress |
| Engine → GUI | `bestmove e2e4` | Best move found |

## Development Setup

### Prerequisites
- **DroidFish**: JDK 17+ (required by `build-apk.sh`), Android SDK 36, NDK 28.2.13676358
- **Chess-UCI-Server**: Python 3.12+ (or Docker)
- **QA Tests**: Python 3.12+, `pip install pytest pytest-asyncio pytest-timeout`
- **Optional Server Deps**: `pip install qrcode zeroconf` (for QR pairing and mDNS)
- **Chess Engines**: At least one UCI engine (e.g., Stockfish)

### Quick Start

Clone with Git LFS installed so the Stockfish network is hydrated:

```bash
git clone https://github.com/vidar808/Droidfish_fork.git
cd Droidfish_fork
git lfs pull
python3 -m venv .venv-qa
.venv-qa/bin/python -m pip install -r qa/requirements.txt -r chess-uci-server/requirements.txt
.venv-qa/bin/python qa/run.py --profile quick --strict
```

Run these alternatives from the repository root:

```bash
# Interactive standalone server setup (uses configuration in the server directory).
(cd chess-uci-server && ../.venv-qa/bin/python chess.py --setup)
(cd chess-uci-server && ../.venv-qa/bin/python chess.py)

# Docker Compose deployment.
docker compose -f chess-uci-server/deploy/linux/docker-compose.yml up -d --build

# Android app; requires SDK 36, NDK 28.2.13676358 and Gradle dependencies.
(cd droidfish && ./gradlew :DroidFishApp:assembleDebug)
```

The [manual APK workflow](https://github.com/vidar808/Droidfish_fork/actions/workflows/build-droidfish.yml) builds a debug APK from the selected branch with Git LFS enabled. Download the artifact from the successful run and check its source SHA. Signed releases are built locally with `./gradlew :DroidFishApp:assembleRelease -PabiSplits` (one APK per ABI plus a universal APK) when the `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` Gradle properties point at the release key, which is kept outside the repository; every release must use the same key so it installs as an update. Native engines are staged into generated `build/` directories and packaged for arm64-v8a, armeabi-v7a, x86 and x86_64; runtime acceptance for each ABI is recorded separately.

## QA and development priorities

[The QA guide](qa/README.md) describes the `quick`, `server`, `android` and `full` profiles, source-pinned evidence, actual TalkBack acceptance and remaining manual checks. [GitHub QA](https://github.com/vidar808/Droidfish_fork/actions/workflows/qa.yml) runs strict host/server checks, including real engines and Docker/Compose. Android acceptance uses an explicitly selected disposable emulator. Test counts and run links belong in the current status/evidence, rather than a fixed inventory here.

Implemented capabilities include Stockfish 19 and Patricia 5.1, Rodent first-search and shutdown repairs, coalesced analysis display with a trailing update, vsync animation with a final frame, the shared offline opening database, Quick Play using engine strength capabilities, TLS fingerprint trust, token/PSK authentication, Tailscale discovery hints and initial-connection fallback/retries. Reconnection during a game with position/clock recovery remains separate work. Deployment templates include Docker Compose and systemd; a template's presence does not establish installed-service qualification.

[Issue #3](https://github.com/vidar808/Droidfish_fork/issues/3) records remaining real-device, network, account, tablebase and release gates. Broader proposals include server packaging/management, lifecycle recovery, maintainability of the main activity, and tournament/monitoring features. Acceptance of the existing play and remote-engine paths takes priority over new product surfaces.

The [project study](docs/project-study-2026-12-05.md), [QA validation](docs/qa-validation-2026-12-05.md) and [complete QA handoff](docs/qa-complete-2026-12-05.md) retain their original source and test evidence. Read [current status](docs/current-status.md) for later fixes and qualification.

## License

- **DroidFish**: GPL-3.0 (Peter Osterlund)
- **Chess-UCI-Server**: GPL-3.0 (compatible with DroidFish)
- **Integration work**: GPL-3.0 (all components share the same license)
