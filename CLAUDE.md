# CLAUDE.md - Chess UCI Integration Project

## Project Overview

This workspace integrates two complementary open-source chess projects to create a unified, enhanced chess engine server and client system:

1. **DroidFish** (`/droidfish/`) - Feature-rich Android chess GUI with UCI engine support
2. **Chess-UCI-Server** (`/chess-uci-server/`) - Python-based network UCI engine server

## Architecture

```
┌─────────────────────┐    TCP/TLS       ┌──────────────────────┐
│   DroidFish App     │ ◄══════════════► │  Chess-UCI-Server    │
│   (Android Client)  │   UCI Protocol   │  (Python Server)     │
│                     │   + Auth Token   │                      │
│  NetworkEngine.java │                  │  chess.py (asyncio)  │
│  - TLS encryption   │   Discovery:     │  Manages engines:    │
│  - Token auth       │  mDNS/QR/Import  │  - Stockfish         │
│  - Reconnection     │                  │  - Dragon, etc.      │
│                     │                  │                      │
│  Built-in engines:  │                  │  Features:           │
│  - Stockfish 19     │                  │  - TLS + token auth  │
│  - Patricia 5.1     │                  │  - SessionManager    │
│  - Rodent IV        │                  │  - OutputThrottler   │
│                     │                  │  - mDNS + QR pairing │
│  Discovery:         │                  │  - Docker support    │
│  - NsdManager/mDNS  │                  │                      │
│  - QR code scanner  │                  │                      │
└─────────────────────┘                  └──────────────────────┘
```

## Repository Structure

```
/var/opt/CHESS/
├── CLAUDE.md              # This file - project context for Claude
├── README.md              # Project overview and roadmap
├── docs/                  # Documentation; docs/README.md is the home page
│   ├── guide/             # User guide by task (getting-started, playing, analysis, openings,
│   │                      #   games-and-files, engines, engine-on-your-computer, accessibility, problems)
│   ├── reference/         # manual.md (+ .pdf), features.md, settings.md, opening-book.md
│   ├── development/       # architecture.md, game-logic.md, network-engines.md, current-status.md,
│   │                      #   roadmap.md, plan-*.md
│   ├── archive/           # Finished reports and replaced plans (kept as written)
│   └── images/            # Screenshots used by the README and the guide
├── book-library/          # Opening book research & build tools
│   ├── enhanced-eco.pgn   # Master enhanced PGN (4,107 lines, gambit-tagged)
│   ├── sources.md         # Public source catalog with licenses
│   ├── gambit-catalog.md  # Gambit inventory by color
│   ├── pgn/eco/           # Source datasets (Lichess, SCID, original)
│   └── analysis/          # Coverage analysis & build test scripts
├── droidfish/             # DroidFish source (cloned from GitHub)
│   ├── DroidFishApp/      # Main Android app module (compile/targetSdk 36, minSdk 21)
│   └── build.gradle       # Gradle 8.14.3 / AGP 8.13.2 / NDK r28
└── chess-uci-server/      # Chess-UCI-Server source (cloned)
    ├── deploy/
    │   ├── linux/
    │   │   ├── chess.py          # Main Python server (~4,100 lines)
    │   │   ├── server_setup.py   # up, doctor, pair and down commands
    │   │   ├── server_window.py  # Tkinter window (chess.py window); runs the same commands with --json
    │   │   ├── relay_server.py   # Relay server for NAT traversal (~460 lines)
    │   │   ├── engines/          # Linux engine binaries
    │   │   ├── install.sh        # Installation script
    │   │   └── Dockerfile        # Docker image
    │   └── windows/
    │       ├── chess.py          # Launcher for ../../chess.py (no symlinks here)
    │       ├── engines/          # Windows engine .exe files
    │       └── install.bat       # Installation script
    ├── tests/
    │   ├── test_chess.py         # Server and CLI tests
    │   ├── test_setup.py         # up, doctor, safe defaults, installers
    │   ├── test_window.py        # Window (needs python3-tk and Xvfb, else skipped)
    │   └── test_relay.py         # Relay server tests
    ├── docs/                     # Configuration, protocol, relay, troubleshooting
    └── config.json               # Server configuration (auto-generated)
```

## Key Integration Points

### DroidFish NetworkEngine (Client Side)
- **File**: `droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java`
- Connects via TCP or TLS socket to `host:port`
- Optional token-based authentication (AUTH_REQUIRED/AUTH/AUTH_OK)
- Reads NETE profiles with a LAN host and port, optional security and fallback routes, and an optional external port. Older profiles use the LAN port for the external endpoint.
- Connect order: host (LAN) → mDNS → Tailscale host → external (UPnP/WAN) → relay; tries every resolved address of a name
- `ServerLink` makes every connection (route, TLS pin, relay, login, engine choice) for play, the connection
  test and the engine list, and throws a typed `Failure`; `NetworkProfile` parses NETE files and gives the routes
- `RouteTest` tests all routes at once; `activities/ConnectionTest` shows it after pairing, from the server settings
  and when a game cannot connect; `ConnectionAdvice` holds the plain-language explanations
- Initial connection: all routes are tried again for about 20 s (up to 5 times); not after a wrong token or certificate
- Mid-search engine loss (any engine): `DroidComputerPlayer.engineLost()` → controller restarts the search (`RetryBudget`: 3 per 2 min, 1/2/4 s backoff), resending history, options and clock times; no restart when the engine reports `failedForGood()` (a server refusal that needs the user, e.g. a rejected token: `NetworkEngine.needsTheUser()`)
- `ConnectionWatchdog` notices a silent, dead connection: it probes with `isready` during a search, but only counts silence against engines that answered before (Rodent IV drops `isready` while searching). With a server that announces the `ping` capability (`ServerProtocol`, read from the `AUTH_REQUIRED` and `SERVER` lines) it sends `PING` after 15 s of silence instead, idle or searching, and drops the link 30 s later if no line came
- When the retry budget is spent the user gets a toast (`reportEngineRecoveryFailed`)
- Uses `LocalPipe` for thread-safe command buffering

### DroidFish Built-in Engines
- Compiled with ndk-build (`DroidFishApp/src/main/cpp/Android.mk`) for arm64-v8a, armeabi-v7a, x86, x86_64
- **Stockfish 19** (`cpp/stockfish/`, id `stockfish`): default engine and fallback when the selected engine is missing; NNUE `nn-1a298aa575a0.nnue` in assets, stored uncompressed and read in place as `EvalFile=<apk>@<offset>+<length>` (patched `network.cpp`; no extracted copy); `stockfish_nosimd` variant for CPUs without SIMD
- **Patricia 5.1** (`cpp/patricia/`, id `patricia`): aggressive engine, NNUE nets embedded via INCBIN
- **Rodent IV** (`cpp/rodent/`, id `rodent4`): engine with playing styles; `InternalRodent` unpacks the styles and books into `files/rodent` and passes the folder in `RODENT4HOME` (the fork's Android patch in `rodenthome.cpp` reads it); the engine then offers the `Personality` list
- Engine selection: `UCIEngineBase.getEngine()`; wrappers `InternalStockFish`, `InternalPatricia`, `InternalRodent`

### DroidFish Discovery
- **NetworkDiscovery.java**: NsdManager-based mDNS discovery of `_chess-uci._tcp` services
- **QR Scanner**: ZXing integration parses JSON payload (host, engines, tls, token)
- **Enter Code**: pairing by the 6-digit code the server shows (`chess.py pair`); `CodePairing` (SPAKE2, the code is
  never sent) and `ServerLink.pair()`; the server side is "Pairing by code" in `chess.py`. Both must give the test
  values in `tests/test_pairing.py` / `CodePairingTest`; the messages are in `chess-uci-server/docs/protocol.md`
- Both accessed via buttons in network engine config dialog

### Chess-UCI-Server (Python Server)
- **File**: `chess-uci-server/deploy/linux/chess.py` (~4,100 lines)
- Python asyncio-based TCP server with optional TLS and token/PSK auth
- Multi-engine support with single-port mode and per-engine ports
- Engine auto-discovery from `engine_directory`
- SessionManager: keeps engines alive after disconnect for warm reattach
- OutputThrottler: rate-limits UCI info lines for bandwidth control
- mDNS advertisement via zeroconf (`_chess-uci._tcp`)
- Tailscale (`enable_tailscale`, default on): advertises the tailnet IPv4 in QR/connection files and trusts peers verified by `tailscale whois` (see `chess-uci-server/docs/tailscale.md`)
- UPnP automatic port mapping
- QR code pairing, pairing by a typed code, connection file generation
- Relay server support for NAT traversal (`relay_server.py`, ~460 lines)
- Security: trusted IPs, subnets, auto-trust, firewall abstraction
- Clients may send only UCI commands and set only options the engine declares; text options (file paths) need `"override"` in `custom_variables`. UPnP is refused without a token or PSK
- Client limits: `max_threads` (0 = CPU count), `max_hash_mb` (1024), `max_search_seconds` (0 = none); the engine's advertised maxima are lowered to them; a `go` with an unknown or invalid argument is refused whole. Owner `custom_variables` are not limited
- Protocol 2: `protocol=2 caps=ping,limits` ends the `AUTH_REQUIRED` line and is a `SERVER` line in the `ENGINE_LIST` reply; `PING` → `PONG` (never reaches the engine); dropped or changed commands are reported as `info string server: ...` (at most 20 per connection). See `chess-uci-server/docs/protocol.md`
- Comprehensive logging and watchdog timer
- Setup: `chess.py up` (configure, start, test every route, pair) and `chess.py doctor` in `server_setup.py`;
  both take `--json`. Installers and the Docker entrypoint only call `up`; `set_connect_mode()` is the one
  place that decides about access, encryption and tokens
- No relay is preset; users name their own. Recommend Tailscale for access from elsewhere
- `chess.py` has CRLF line endings: keep them when editing with scripts
- Server, CLI and relay tests (in `tests/`)

## UCI Protocol Basics

The Universal Chess Interface (UCI) protocol is text-based:
- **GUI → Engine**: `uci`, `isready`, `position startpos moves e2e4 e7e5`, `go depth 20`
- **Engine → GUI**: `id name Stockfish`, `uciok`, `readyok`, `bestmove e2e4`, `info depth 20 score cp 30 pv e2e4`

## Development Guidelines

- Documentation: user-facing pages go in `docs/guide/` (by task, checked against the app), details in `docs/reference/`,
  internals in `docs/development/`; every page there must be linked from `docs/README.md`. `qa/system/test_docs.py`
  (in the quick QA profile) fails on a link that leads nowhere. After a change to `docs/reference/manual.md`, run
  `docs/reference/build-manual-pdf.sh` and commit `manual.pdf` with it
- Main screen: the game mode is the button in the middle of the top row (`modeButton`), the two clocks open the
  menus (`BoardMenus`), *Quick Play* is the first button below the board (`PlayToolbar`). There is no `M` button
- DroidFish is GPL-3.0 licensed - all modifications must remain open source
- DroidFish uses Java 1.8 with Android SDK 36 (min SDK 21), Gradle 8.14.3 / AGP 8.13.2 and
  NDK 28.2.13676358 (64-bit engines 16 KB page-aligned; `qa/inspect_apk.py --require-16k`)
- Code and instrumentation tests must run on API 21: no `java.nio.file`, streams,
  `String.join`, `computeIfAbsent`; `qa/check_lint.py` gates NewApi/MissingSuperCall/MissingPermission
- Storage: use `FileUtil.storageRoot()`, never `Environment.getExternalStorageDirectory()`
  (app storage unless all-files access is granted; the `play` build type drops that permission)
- Device tests: `qa/android/emulators.py` (API 21/26/30/34/36 + 16 KB image) runs
  `qa/android/run_instrumentation.py` per device (`adb install -g` on API 23+); see `qa/README.md`.
  `qa/android/arm_engines.py --serial emulator-5564` checks the ARM engines under translation (API 30 image)
- Chess-UCI-Server runs on Python 3.9+ (relay with TLS: 3.11+; CI uses 3.12) with optional deps (qrcode, zeroconf)
- The TCP protocol supports optional TLS encryption and token authentication
- Both projects are cross-platform; DroidFish additionally targets Android
- Server tests: `python3 -m pytest tests/ -v`

## Recent Improvements

- **Bundled Opening Book**: SQLite `assets/opening-explorer.db` (default book `local:`)
  combines the 4,107 curated gambit-tagged lines (943 white, 203 black, 7 mutual)
  with 5,506 Lichess broadcast games (2000+, CC BY-SA 4.0). It replaces the old
  `book.bin`/`InternalBook`. A selected user book (Imported PGN/.db, Polyglot, CTG,
  ABK) is used on its own when it has a move; gaps fall back to the bundled book,
  then the engine. Rebuild: `book-library/analysis/build_local_explorer.py`.
  See `docs/reference/opening-book.md`.

- **Platform (Dec 2026)**: targetSdk 36 with edge-to-edge insets (`SystemBarInsets`),
  predictive-back callbacks, permission-free storage with SAF *Import files*/*Export game*,
  Android 13 notification permission, thermal pause of analysis (`ThermalPolicy`).
- **Gambit style** (`bookGambitStyle`: normal/prefer 75%/only/avoid) in `DroidBook`, and
  **Repertoire training** (`RepertoireTrainer`, Leitner `RepertoireSchedule`,
  `RepertoireTrainerActivity`) over the imported repertoire.
- **Evaluation bar and WDL** (Dec 2026): `view/EvalBar` under the board (portrait) or beside it;
  `ChessBoardPlay.onMeasure` reserves its room. `WinChance` (Lichess win% curve), `UCI_ShowWDL` sent
  when the engine declares it, `wdl` parsed in `DroidComputerPlayer.parseInfoCmd` (which stops at
  `info string`); prefs `showEvalBar`, `showWdl`.
- **Research**: `research/strength/` builds desktop copies of the bundled engines and runs
  book-opening matches for Elo calibration (`match.py`).

## Current Improvement Focus

1. **REST API**: Add HTTP API alongside raw TCP for status monitoring
2. **Multi-client per engine**: Allow multiple DroidFish clients to share engines
3. **Engine management**: Hot-reload engine configs without server restart
4. **Position recovery**: Done for mid-search loss (search restart); warm session reattach on the server side
5. **Linux/macOS firewall**: Add iptables/pfctl backends
6. **Activity refactoring**: Break up monolithic DroidFish.java
