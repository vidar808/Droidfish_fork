# Network engines: how the app connects to the server

For developers. To set up a server and pair a phone, read [An engine on your computer](../guide/engine-on-your-computer.md); for the messages on the wire, the [protocol](../../chess-uci-server/docs/protocol.md).

## How DroidFish Connects to Chess-UCI-Server

### Overview

DroidFish communicates with Chess-UCI-Server using the UCI protocol over TCP:
- **Transport**: TCP socket with optional TLS encryption
- **Protocol**: UCI (Universal Chess Interface) text commands, newline-delimited
- **Authentication**: Optional token-based (AUTH_REQUIRED/AUTH/AUTH_OK handshake)
- **Encryption**: Optional TLS (server cert + key, client trust-all for user-configured servers)
- **Discovery**: mDNS (`_chess-uci._tcp`) and QR code pairing

### Step-by-Step Connection Flow

#### 1. Server Startup

When `chess.py` starts, it:
1. Loads and validates `config.json` (`load_config()` + `validate_config()`)
2. Calls `unblock_trusted_ips_and_subnets()` to clean firewall rules
3. Configures logging via `setup_logging()`
4. Creates TLS context if `enable_tls` is set (`create_ssl_context()`)
5. For each engine in `config["engines"]`:
   - Creates an `asyncio.start_server` listener on the engine's configured port
6. Starts mDNS advertisement if `enable_mdns` is set (`start_mdns_advertisement()`)
7. Starts the watchdog timer
8. Waits for shutdown signal
9. On shutdown: stops mDNS, shuts down SessionManager, closes connections

```
Server starts → Validating config...
                 TLS enabled (cert loaded)
                 Listening on port 9998 (Stockfish)
                 Listening on port 9999 (Dragon)
                 mDNS: advertising _chess-uci._tcp services
```

#### 2. DroidFish Configuration

In DroidFish, the user has four ways to configure a network engine:

**Option A: Manual Entry**
1. Opens the left drawer menu → "Manage Chess Engines"
2. Selects "New Network Engine"
3. Enters hostname/IP, port, TLS toggle, and optional auth token

**Option B: QR Code Scanning**
1. On the server, run `generate_qr_pairing()` to create a QR code image
2. In DroidFish, tap "Scan QR" in the network engine config dialog
3. The QR code JSON payload auto-fills host, port, TLS, and auth token

**Option C: mDNS Auto-Discovery**
1. Ensure the server has `enable_mdns: true` in config
2. In DroidFish, tap "Discover" in the network engine config dialog
3. After a 3-second scan, select from discovered servers

**Option D: Import Connection File**
1. On the server, run with `--pair` to generate a `connection.chessuci` file
2. Transfer the file to the Android device (USB, email, cloud storage, etc.)
3. In DroidFish, tap "Import Connection File" in the network engine config dialog
4. Select the `.chessuci` file from the system file picker
5. DroidFish imports the engine configuration(s) and creates NETE profiles automatically

After pairing (options B and D) the app tests every route to the server and offers to play with the engine. With manual entry, tap "Test Connection".

DroidFish saves the config as a 15-line NETE file:
```
NETE
192.168.1.100
9998
tls
my-secret-token

token

relay.example.com
19000
a1b2c3d4e5f6
203.0.113.45
Stockfish._chess-uci._tcp.local.
Stockfish
100.101.102.103
```

Lines are: name, host, port, tls flag, auth token, certificate fingerprint, auth method, PSK key, relay host, relay port, relay session, external host, mDNS name, selected engine, Tailscale host. Empty lines represent unused fields; older 14-line files remain valid.

Connection order: mDNS, the host (LAN), the Tailscale host, the external (UPnP/WAN) host, then the relay. Each host name is tried at every address it resolves to.

#### 3. Connection Establishment

When the user selects the network engine, `NetworkEngine.java` executes:

```
1. startProcess() is called
   ├── startupThread starts (monitors for 10s UCI timeout)
   ├── stdInThread starts:
   │   ├── connect() opens Socket or SSLSocket (host, port) with TCP_NODELAY
   │   ├── If TLS: wraps in SSLSocket via SSLSocketFactory (trust-all)
   │   ├── If auth token set: reads AUTH_REQUIRED, sends AUTH <token>, waits AUTH_OK
   │   └── Reads lines from socket → engineToGui pipe
   └── stdOutThread starts:
       ├── connect() (same socket, synchronized)
       └── Reads lines from guiToEngine pipe → writes to socket (async)
   On disconnect: exponential backoff reconnection (up to 5 attempts, 1s-30s)
```

#### 4. Server-Side Handling

When the TCP connection arrives at Chess-UCI-Server:

```
1. client_handler() coroutine starts
2. TLS handshake (if enable_tls is set)
3. Token authentication (if auth_token is configured):
   ├── Send "AUTH_REQUIRED" to client
   ├── Wait for "AUTH <token>" from client
   ├── If token matches: send "AUTH_OK"
   └── If token wrong/timeout: send "AUTH_FAIL", close connection
4. Extract client IP from socket peername
5. Trust verification:
   ├── Check if IP is in trusted_sources
   ├── Check if IP is in any trusted_subnet
   ├── If auto-trust enabled: handle_auto_trust() adds IP at runtime
   └── If untrusted: log attempt, close connection
6. Acquire semaphore (max_connections limit)
7. SessionManager: try to reattach to existing warm session, or spawn new engine:
   engine_process = session_manager.get_or_create(engine_name, engine_path)
8. Start heartbeat task (sends "isready" to engine)
9. Process initial UCI handshake:
   ├── Send "uci" command to engine
   ├── Send custom_variables as setoption commands
   └── Wait for "uciok" response
10. Start bidirectional proxy:
    ├── process_client_commands(): client → engine
    │   (with setoption override logic)
    └── process_engine_responses(): engine → client
        (filtered through OutputThrottler for rate limiting)
11. On disconnect: release to SessionManager (keeps engine warm for reattach)
```

#### 5. UCI Communication

Example session (with TLS and auth enabled):

```
Client (DroidFish)              Server (chess.py)           Engine (Stockfish)
      │                              │                            │
      │═══ TLS handshake ═══════════►│                            │
      │◄═════════════════════════════│                            │
      │                              │                            │
      │◄── "AUTH_REQUIRED" ──────────│                            │
      │──── "AUTH my-secret" ───────►│                            │
      │◄── "AUTH_OK" ────────────────│                            │
      │                              │                            │
      │──── "uci" ──────────────────►│──── "uci" ────────────────►│
      │                              │◄─── "id name Stockfish" ───│
      │                              │     (injects custom vars)  │
      │                              │──── "setoption name Hash   │
      │                              │      value 32000" ────────►│
      │                              │◄─── "uciok" ──────────────│
      │◄─── "id name Stockfish" ─────│                            │
      │◄─── "uciok" ────────────────│                            │
      │                              │                            │
      │──── "isready" ──────────────►│──── "isready" ────────────►│
      │◄─── "readyok" ──────────────│◄─── "readyok" ────────────│
      │                              │                            │
      │──── "position startpos      │                            │
      │      moves e2e4" ──────────►│──── (same) ───────────────►│
      │                              │                            │
      │──── "go depth 20" ─────────►│──── (same) ───────────────►│
      │◄─── "info depth 1..." ──────│◄─── "info depth 1..." ────│
      │◄─── "info depth 2..." ──────│◄─── "info depth 2..." ────│
      │     ...                      │     ...                    │
      │◄─── "bestmove e2e4" ────────│◄─── "bestmove e2e4" ──────│
      │                              │                            │
      │──── "quit" ─────────────────►│──── terminate engine ──────│
      │     (connection closes)      │     (cleanup)              │
```

#### 6. UCI Option Override Logic

When a `setoption` command arrives from the client:

```python
if option is in engine-specific custom_variables:
    if value is "override":
        pass through client's value  # Client controls this option
    else:
        substitute server's value    # Server enforces its value
elif option is in global custom_variables:
    substitute server's value        # Server enforces its value
else:
    pass through client's value      # Client controls this option
```

Example with config:
```json
{
  "custom_variables": {"Hash": "32000", "Threads": "32"},
  "engines": {
    "Stockfish": {
      "custom_variables": {"Threads": "40"}
    },
    "Tal": {
      "custom_variables": {"Threads": "override"}
    }
  }
}
```

- Client sends `setoption name Hash value 128` → Server sends `setoption name Hash value 32000`
- Client sends `setoption name Threads value 4` to Stockfish → Server sends `setoption name Threads value 40`
- Client sends `setoption name Threads value 4` to Tal → Server sends `setoption name Threads value 4` (override)

#### 7. Connection Termination

**Normal disconnect (client-initiated)**:
- DroidFish sends `quit` command or TCP connection closes
- Chess-UCI-Server releases engine to SessionManager
- If `session_keepalive_timeout > 0`: engine stays warm for reconnection
- If keepalive is 0 or expires: engine process is terminated

**Connection retries (DroidFish)**:
- The initial connection is retried with exponential backoff
- Up to 5 attempts, delays from 1s to 30s
- If the engine is lost mid-search (connection drop or engine crash), DroidFish
  restarts the search automatically (after 1 s, 2 s, 4 s; at most 3 times per
  2 minutes). The new search reconnects and resends the full move history, the
  saved engine options and the current clock times

**SessionManager (server-side)**:
- Keeps engine subprocess alive after TCP disconnect
- On reconnect within keepalive window: reattaches to warm engine (preserves hash tables)
- On keepalive expiry: terminates engine process and cleans up

**Inactivity timeout**:
- Server monitors last activity time
- After `inactivity_timeout` seconds (default: 900), server closes connection

**Error conditions**:
- Engine process crashes → Server logs error, closes client connection
- Network interruption → Both sides detect broken pipe, clean up
- DroidFish reports "Engine terminated" to user, attempts reconnection

---

## Setup Instructions

Run `deploy\windows\install.bat` or `deploy/linux/install.sh` in `chess-uci-server/`, then scan the QR code in the app under "Manage Chess Engines" → "Configure Network Server" → "New Server" → "Scan QR Code". The [server README](../../chess-uci-server/README.md) describes this, who can connect, and use by scripts and agents. For Docker see the [Linux guide](../../chess-uci-server/deploy/linux/README.md#docker).

Without a camera, choose "Enter Code" and type the 6 digits that the server shows with the QR code (`python3 chess.py pair`, or "Pair by code..." in the server window). The code is not sent over the network; see [Pairing by Code](../../chess-uci-server/docs/protocol.md#pairing-by-code). Or copy `connection.chessuci` to the device and choose "Import Connection File". Servers can also be found with "Discover" or typed in, but the app then has to be given the access token by hand.

### Verifying the Connection

On the server side, you should see:
```
Connection opened from 192.168.1.50
Authentication successful for 192.168.1.50
Initiating engine /path/to/stockfish for client 192.168.1.50
Client: uci
Engine: id name Stockfish 19
Engine: uciok
```

In DroidFish, the engine name should appear and analysis should begin.

---

## Troubleshooting

Run `python3 chess.py doctor` in the directory of the installer. It tests the engines, the server and every route, shows who was refused and why, and says what to do. More cases are in the [troubleshooting guide](../../chess-uci-server/docs/troubleshooting.md).

---

## Network Requirements

- Both devices on the same network (LAN), or
- Both devices on the same [Tailscale](../../chess-uci-server/docs/tailscale.md) tailnet (recommended for remote play: no port forwarding), or
- The relay server, or port forwarding on the router (with a token and TLS)
- Typical bandwidth: ~1-10 KB/s (UCI text is very lightweight)
- Latency: <100ms recommended for responsive analysis
- Ports: one TCP port (default 9998) for all engines, or one per engine with `enable_single_port: false`
