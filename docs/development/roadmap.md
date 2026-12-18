# Roadmap

The plan for the app and the server, by phase. Items marked `[x]` are done. The work in progress is in [GitHub Issues](https://github.com/vidar808/pawncraft/issues); what is tested today is in [current status](current-status.md).

## Where things stand (18 December 2026)

Done since this plan was written, beyond the checked items below:

- **Server setup**: `chess.py --init` writes a safe configuration (token, TLS, home network and Tailscale only); the installers, the setup wizard and the Windows server window build on it. Pairing by QR code, by six-digit code or by connection file. See [An engine on your computer](../guide/engine-on-your-computer.md).
- **Analysis display**: evaluation bar at the board and win/draw/loss chances per line (18 December 2026).
- **App**: published as Pawncraft; Android 16 target with 16 KB engine pages; Stockfish 19, Patricia 5.1 and Rodent IV with playing styles; bundled opening book, explorer and repertoire training; connection test with advice; storage without permissions; new play screen, game editing, book chooser and PGN file safety from the Android review series (issues #29 to #46).
- **Documentation**: [user guide by task](../README.md), manual, references.
- **Quality**: server test suite (610 tests), JVM tests, device tests on Android 5, 8, 11 and 16 and ARM engines under translation; GitHub Actions for QA, emulator tests, APK and release builds.

Next, in this order:

1. Next closed-testing release on Google Play (issue #12), with the privacy page of the website.
2. REST API for status monitoring (3.1), engine hot reload (3.2), several clients on one engine (3.3).
3. Firewall backends for Linux and macOS (1.2).
4. Splitting `DroidFish.java` (issue #10).
5. Remaining qualification on real devices and networks (issue #3).

## Phase 1: Foundation (Code Quality & Cross-Platform)

### 1.1 Chess-UCI-Server Refactoring

**Priority**: High | **Effort**: Medium

**Current state**: `chess.py` (about 4,800 lines) with `server_setup.py` and `server_window.py`, 610 tests, deploy scripts for Linux and Windows, and Docker packaging.

**Tasks**:
- [ ] Split `chess.py` into modules:
  - `server.py` - Main server and asyncio loop
  - `engine_manager.py` - Engine process management
  - `security.py` - Trust verification, connection tracking
  - `firewall.py` - Platform-specific firewall integration
  - `config.py` - Configuration loading and validation
  - `logging_config.py` - Logging setup
- [x] Add config validation with helpful error messages for missing/invalid keys
- [x] Fix duplicate `logging.basicConfig` calls
- [x] Replace blocking `subprocess.run()` calls with `asyncio.create_subprocess_exec()`
- [x] Add async locks for shared `connection_attempts` dictionary
- [x] Implement the `enable_auto_trust` feature (currently in config but not functional)
- [x] Fix heartbeat to use a UCI-compatible keepalive (empty line or `isready` instead of `ping`)
- [ ] Add `pyproject.toml` and proper Python packaging
- [x] Create `Dockerfile` for containerized deployment
- [x] Add `systemd` service file for Linux deployment (`deploy/linux/chess-uci-server.service`, installed by `install.sh`)

### 1.2 Cross-Platform Firewall Support

**Priority**: High | **Effort**: Medium

**Current state**: Firewall abstraction implemented with `FirewallBackend` base class.

**Tasks**:
- [x] Create platform abstraction for firewall management (`FirewallBackend` base class)
- [x] Implement `WindowsFirewall` (async `netsh` calls via `asyncio.create_subprocess_exec()`)
- [ ] Implement `LinuxFirewallManager` (using `iptables` or `nftables`)
- [ ] Implement `MacOSFirewallManager` (using `pfctl`)
- [x] Implement `NoopFirewall` (for when firewall integration is disabled or non-Windows)
- [x] Auto-detect platform and select appropriate manager

### 1.3 Testing Infrastructure

**Priority**: High | **Effort**: Medium

**Tasks**:
- [x] Add `pytest` test suite for Chess-UCI-Server (610 tests on 18 December 2026; the first areas were):
  - Config validation tests (14 tests)
  - Trust verification tests (12 tests)
  - UCI command processing tests (10 tests)
  - Connection handling tests (mock socket)
  - Firewall manager tests (5 tests)
  - TLS tests (6 tests)
  - Authentication tests (6 tests)
  - SessionManager tests (10 tests)
  - OutputThrottler tests (10 tests)
  - mDNS tests (5 tests)
  - QR pairing tests (5 tests)
- [x] Add JUnit tests for DroidFish engine layer (LocalPipe, UCIOptions, UCIEngineBase)
- [x] Add mock UCI engine for integration testing (`qa/fixtures/mock_engine.py`)
- [x] Add JUnit tests for DroidFish `NetworkEngine` (connection, TLS, auth): `NetworkEngineConnectTest`, `RouteTestTest`, `CodePairingTest` against `FakeChessServer`
- [x] Set up CI/CD pipeline (GitHub Actions): `qa.yml`, `android-emulator.yml`, `build-droidfish.yml`, `release.yml`

---

### 1.4 FPS Drop & Visual Glitching Fix

**Priority**: P1 | **Effort**: Medium | **Impact**: Critical | **Status**: Done (issue closed)

**Issue**: [vidar808/pawncraft#1](https://github.com/vidar808/pawncraft/issues/1) — visual glitching and FPS drops when making moves during engine analysis.

See [`docs/fps-performance-fix.md`](../archive/fps-performance-fix.md) for the full diagnosis and fix plan covering:
- Fix 1: Throttle SearchListener UI updates (coalesce to 100ms)
- Fix 2: Replace Html.fromHtml() with SpannableStringBuilder
- Fix 3: Move PV formatting to background thread
- Fix 4: Sync animation to vsync via Choreographer
- Fix 5: Synchronize position access in animation
- Fix 6: Enable hardware acceleration

**Key files**: `DroidChessController.java`, `DroidFish.java`, `ChessBoard.java`

---

## Phase 2: Security & Reliability

### 2.1 TLS Encryption

**Priority**: Critical | **Effort**: High | **Status: DONE**

**Tasks**:
- [x] Add TLS support to Chess-UCI-Server:
  - Config options: `enable_tls`, `tls_cert_path`, `tls_key_path`
  - `create_ssl_context()` loads cert/key for server-side TLS
  - Fallback to plain text for backward compatibility
- [x] Add TLS support to DroidFish `NetworkEngine`:
  - `SSLSocket` via `SSLSocketFactory` (trust-all for user-configured servers)
  - TLS checkbox in network engine config dialog
  - Stored in 14-line NETE config file (TLS flag is line 4)
- [x] Certificate pinning: the app trusts the certificate fingerprint it received when pairing and refuses any other; TLS without a pinned certificate is refused
- [ ] Let's Encrypt integration (for production)
- [x] Document certificate setup: `chess.py --init` creates the certificate; see `chess-uci-server/docs/configuration.md`

### 2.2 Authentication

**Priority**: Critical | **Effort**: High | **Status: DONE**

**Tasks**:
- [x] Design authentication protocol:
  - Server sends `AUTH_REQUIRED` → Client responds `AUTH <token>` → Server sends `AUTH_OK` or `AUTH_FAIL`
- [x] Implement server-side auth verification (`authenticate_client()` in chess.py)
- [x] Implement client-side auth (DroidFish `NetworkEngine`)
- [x] Add auth token to server config (`auth_token` key)
- [x] Add auth token field to DroidFish network engine config dialog
- [ ] Rate limit authentication attempts

### 2.3 Connection Reliability

**Priority**: High | **Effort**: Medium | **Status: Partially DONE**

**Tasks**:
- [x] DroidFish `NetworkEngine` improvements:
  - Automatic reconnection with exponential backoff (up to 5 attempts, 1s-30s)
  - Position tracking (`lastPosition`/`lastGo`) for future recovery
- [ ] DroidFish `NetworkEngine` remaining:
  - Configurable timeout values (not hardcoded 10s/60s)
  - Connection health indicator in UI
  - Queued command buffering during reconnection
  - ~~Position recovery after reconnect~~ done: a lost search is restarted with the full history, options and clock times (3 times in 2 minutes; not after a refusal that needs the user); a message says when the app stops trying
  - Done 18 December 2026: a connection that died silently is noticed within 45 seconds, idle or searching (`PING` to servers that announce it, see [protocol](../../chess-uci-server/docs/protocol.md#protocol-version))
- [x] Chess-UCI-Server improvements:
  - SessionManager keeps engine alive after disconnect for warm reattach
  - OutputThrottler rate-limits UCI info lines for bandwidth control
  - Done 18 December 2026: limits on what a client can make an engine use (`max_threads`, `max_hash_mb`, `max_search_seconds`), `go` commands refused instead of altered, notices to the client about dropped or changed commands, a kept engine stopped when its client leaves during a search, UPnP mappings removed at shutdown
- [ ] Chess-UCI-Server remaining:
  - Automatic engine restart on crash
  - Client notification on engine failure

---

## Phase 3: Enhanced Features

### 3.1 REST API & Monitoring

**Priority**: Medium | **Effort**: Medium

**Tasks**:
- [ ] Add HTTP REST API to Chess-UCI-Server (using `aiohttp` or built-in):
  - `GET /status` - Server health, uptime, connected clients
  - `GET /engines` - List configured engines and their status
  - `GET /connections` - Active connections
  - `GET /logs` - Recent log entries
  - `POST /engines/{name}/restart` - Restart an engine
  - `POST /config/reload` - Hot-reload configuration
- [ ] Add web-based admin dashboard (static HTML + REST API)
- [ ] Prometheus metrics endpoint for monitoring
- [ ] Health check endpoint for load balancers

### 3.2 Hot-Reload Configuration

**Priority**: Medium | **Effort**: Low

**Tasks**:
- [ ] Watch `config.json` for changes (using `watchdog` or polling)
- [ ] Apply non-disruptive changes without restart:
  - Add/remove trusted sources
  - Change logging settings
  - Update custom variables
- [ ] Restart affected engines for disruptive changes:
  - Port changes
  - Engine path changes
- [ ] Add `SIGHUP` handler for manual reload trigger

### 3.3 Multi-Client Engine Sharing

**Priority**: Medium | **Effort**: High

**Tasks**:
- [ ] Allow multiple clients to connect to the same engine port
- [ ] Implement request queuing for analysis requests
- [ ] Design session isolation:
  - Each client gets independent `position` state
  - Engine time-shares between clients
  - Priority queuing (optional)
- [ ] Add config option: `max_clients_per_engine`

### 3.4 Engine Tournament Mode

**Priority**: Low | **Effort**: High

**Tasks**:
- [ ] Add tournament configuration:
  - Engine matchups
  - Time controls
  - Opening books
  - PGN output
- [ ] Implement game adjudication
- [ ] Statistics tracking (Elo estimation)
- [ ] Integration with existing tournament tools (cutechess-cli compatible)

---

## Phase 4: Chess Variants & Game Modes

### 4.0 Chess960 (Fischer Random Chess)

**Priority**: P2 | **Effort**: High | **Impact**: High | **Status**: Planning

**Summary**: Full Chess960 support — position generator, generalized castling logic, Shredder-FEN/X-FEN parsing, UCI_Chess960 engine communication, and New Game UI with variant selection. Stockfish 19 and Rodent IV advertise engine-side Chess960 support. GUI variant/rules acceptance remains in [issue #3](https://github.com/vidar808/pawncraft/issues/3); engine support alone does not qualify it.

See [`docs/chess960-enhancement.md`](plan-chess960.md) for the full implementation plan covering:
- Phase 1: Position model, FEN handling, move generation (core)
- Phase 2: Position generator (960 positions by index)
- Phase 3: UCI engine communication (UCI_Chess960 option)
- Phase 4: UI integration (New Game dialog, Edit Board)
- Phase 5: Testing (unit + integration)

**Key files to modify**: `Position.java`, `TextIO.java`, `MoveGen.java`, `DroidFish.java`, `UCIEngine.java`
**New file**: `Chess960.java` (position generator)

---

## Phase 5: DroidFish Integration

### 4.1 Server Discovery

**Priority**: Medium | **Effort**: Medium | **Status: DONE**

**Tasks**:
- [x] Add mDNS/Bonjour service advertisement to Chess-UCI-Server (zeroconf, `_chess-uci._tcp`)
- [x] Add server discovery to DroidFish:
  - Auto-discover servers via NsdManager (Android mDNS)
  - "Discover" button in network engine config dialog (3-second scan)
  - Show available engines per server in selection dialog
- [x] QR code pairing:
  - Server generates QR code with JSON payload (host, engines, TLS, token)
  - DroidFish "Scan QR" button (ZXing integration) parses payload and fills config
- [x] Fallback to manual host:port entry (existing behavior preserved)
- [x] "Import Connection File" button: SAF file picker for `.chessuci` files from server `--pair` mode

### 4.2 Enhanced DroidFish Network UI

**Priority**: Medium | **Effort**: Medium

**Tasks**:
- [ ] Show connection status indicator (connected/connecting/disconnected)
- [ ] Display remote engine info (name, version, options)
- [ ] Server management screen:
  - Save multiple server profiles
  - Quick-switch between servers
  - Connection history
- [ ] Remote engine option configuration from DroidFish UI

### 4.3 Bandwidth Optimization

**Priority**: Low | **Effort**: Medium

**Tasks**:
- [ ] Implement UCI command compression for mobile connections
- [ ] Filter unnecessary `info` lines based on connection speed
- [x] Configurable analysis update frequency (`info_throttle_ms`, `OutputThrottler`)
- [ ] Delta position updates (send only new moves, not full position)

---

## Phase 6: Cloud Engine Integration

### 5.1 Chessify Cloud Engine

**Priority**: P2 | **Effort**: High | **Impact**: High

**Status**: Planned — see [`docs/chessify-integration.md`](plan-chessify.md) for full implementation plan.

**Summary**: Integrate Chessify as a selectable cloud engine in DroidFish via UCI-over-WebSocket bridge. Pro tier only (raw WebSocket + standard UCI protocol). Authentication via Firebase REST API. New `ChessifyEngine` class extending `UCIEngineBase`, configuration activity, OkHttp dependency for WebSocket support.

**Tasks**:
- [ ] Add OkHttp dependency to `build.gradle`
- [ ] Create `ChessifyAuth.java` (Firebase REST API authentication)
- [ ] Create `ChessifyConfig.java` (SharedPreferences persistence)
- [ ] Create `ChessifyEngine.java` (UCI-over-WebSocket bridge)
- [ ] Create `ChessifyEngineConfig.java` + layout (login, engine selection, WSS URL)
- [ ] Wire into `UCIEngineBase.getEngine()` factory
- [ ] Add "Chessify Cloud" to engine selection dialog in `DroidFish.java`
- [ ] Add "Configure Chessify Cloud" to manage engines dialog
- [ ] Register activity in `AndroidManifest.xml`
- [ ] Add string resources (~20 strings)
- [ ] Build and integration test

---

## Priority Matrix

| Task | Impact | Effort | Priority | Status |
|------|--------|--------|----------|--------|
| FPS/glitch fix (1.4) | Critical | Medium | P1 | **Done** — [details](../archive/fps-performance-fix.md) |
| Server refactoring (1.1) | High | Medium | P1 | Mostly done (single-file remains) |
| Cross-platform (1.2) | High | Medium | P1 | Done (Win + Noop; Linux/Mac pending) |
| Testing (1.3) | High | Medium | P1 | **Done** (610 pytest, 236 JVM, device tests in CI) |
| TLS encryption (2.1) | Critical | High | P1 | **Done** |
| Authentication (2.2) | Critical | High | P1 | **Done** |
| Connection reliability (2.3) | High | Medium | P2 | Partially done |
| REST API (3.1) | Medium | Medium | P2 | Open |
| Hot-reload (3.2) | Medium | Low | P2 | Open |
| Chess960 support (4.0) | High | High | P2 | Planning — [details](plan-chess960.md) |
| Chessify integration (6.1) | High | High | P2 | Planned |
| Multi-client (3.3) | Medium | High | P3 | Open |
| Tournament mode (3.4) | Low | High | P4 | Open |
| Server discovery (5.1) | Medium | Medium | P3 | **Done** |
| Enhanced network UI (5.2) | Medium | Medium | P3 | Partially done |
| Bandwidth optimization (5.3) | Low | Medium | P4 | Partially done (OutputThrottler) |
