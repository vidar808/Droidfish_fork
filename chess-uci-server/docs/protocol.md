# Protocol Reference

The Chess UCI Server communicates over TCP (optionally TLS-encrypted). The protocol layers are:

1. **TLS handshake** (if enabled)
2. **Authentication** (if configured)
3. **Engine selection** (single-port mode only)
4. **UCI protocol** (standard chess engine communication)

All messages are newline-terminated (`\n`).

## Connection Flow

```
Client                          Server
  │                               │
  ├──── TCP connect ─────────────►│
  │                               │
  │  [TLS handshake if enabled]   │
  │                               │
  │◄──── AUTH_REQUIRED ───────────┤  (if auth configured)
  ├──── AUTH <token> ────────────►│  (or PAIR, see Pairing by Code)
  │◄──── AUTH_OK ─────────────────┤
  │                               │
  │  [Engine selection if single-port]
  │                               │
  ├──── uci ─────────────────────►│  (standard UCI begins)
  │◄──── id name Stockfish ───────┤
  │◄──── uciok ───────────────────┤
  │                               │
```

## Authentication

### Token Authentication

```
Server → Client: AUTH_REQUIRED token protocol=2 caps=ping,limits\n
Client → Server: AUTH <token>\n
Server → Client: AUTH_OK\n        (success)
                  AUTH_FAIL\n      (failure, connection closed)
```

A client goes by the first word, `AUTH_REQUIRED`. The second word lists the
methods. What follows says what the server can do, see
[Protocol version](#protocol-version). Servers before December 2026 sent a bare
`AUTH_REQUIRED` for token login.

### PSK Authentication

```
Server → Client: AUTH_REQUIRED psk protocol=2 caps=ping,limits\n
Client → Server: PSK_AUTH <key>\n
Server → Client: AUTH_OK\n
                  AUTH_FAIL\n
```

### Multi-Method Authentication

When both token and PSK are configured:

```
Server → Client: AUTH_REQUIRED token,psk protocol=2 caps=ping,limits\n
Client → Server: AUTH <token>\n       (token method)
         or
Client → Server: PSK_AUTH <key>\n     (PSK method)
Server → Client: AUTH_OK\n
```

The `AUTH_REQUIRED` header lists available methods. Clients choose one.

### No Authentication

The server uses the configured method for both the greeting and credential checks. In `"both"` mode the client can use either credential. With `"none"`, or the default token configuration with both credentials empty, the server proceeds directly to UCI or engine selection. Legacy configurations that omit `auth_method` retain the methods implied by their credentials.

In single-port mode an auth-disabled server sends
`info string Chess-UCI-Server auth disabled` before waiting for the first
command. Clients may ignore the UCI informational greeting. Older servers
may wait silently for the first command.

## Pairing by Code

For a device that cannot scan the QR code. The server shows a 6-digit code (`python3 chess.py pair`, or *Pair by code...* in the window); the user types it into the app, and the app receives what the QR code contains. The code works once, for 10 minutes, and allows 5 tries.

The code is never sent, not even hashed: six digits are few enough to try them all against a hash. Both sides run [SPAKE2](https://www.rfc-editor.org/rfc/rfc9382) instead, a key exchange that gives both the same key only if both know the code. A listener learns nothing, and someone who takes part can test one guess per run, which costs one of the 5 tries.

The server only pairs over TLS, with a token or PSK configured, and with clients on a private network, on Tailscale or behind its relay. The client accepts any certificate for this one exchange and puts the fingerprint of the certificate it saw into the key. If somebody decrypts and re-encrypts the connection, the two sides have different fingerprints and pairing fails like a wrong code.

After `AUTH_REQUIRED`, in place of `AUTH`:

```
Client → Server: PAIR <X hex>\n
Server → Client: PAIR_REPLY <Y hex> <server proof>\n
                  PAIR_CLOSED\n      (no code is open, or not allowed for this client)
                  PAIR_FAILED\n      (X is not valid)
Client → Server: PAIR_CONFIRM <client proof>\n
Server → Client: PAIR_OK <text of the QR code, hex-encoded UTF-8>\n
                  PAIR_FAILED\n      (wrong code)
```

The connection ends there. The client connects again and logs in with what it received. A server without pairing by code answers `PAIR` with `AUTH_FAIL`. The client checks the server proof before it sends its own, and stops if it is wrong.

| Value | Definition |
|---|---|
| Group | [RFC 3526](https://www.rfc-editor.org/rfc/rfc3526) group 14: 2048-bit prime `P`, `Q = (P - 1) / 2`, generator `G = 2` |
| `H(text)` | SHA-256 of `"Chess-UCI-Server pairing <text> <i>"` for `i` = 0..8, joined, as a big-endian number, mod `P` |
| `M`, `N` | `H("M")² mod P`, `H("N")² mod P` |
| `w` | `H("code <the 6 digits>") mod Q` |
| `X`, `Y` | `G^x · M^w mod P` from the client, `G^y · N^w mod P` from the server; `x` and `y` are random and used once |
| `K` | Client: `(Y · N^(Q-w))^x mod P`. Server: `(X · M^(Q-w))^y mod P` |
| Key | SHA-256 over these parts, each preceded by its length as 4 bytes: the text `Chess-UCI-Server pairing`; `X`, `Y`, `K` and `w` as 256 bytes each, big-endian; the certificate's SHA-256 fingerprint as 64 lower-case hex digits |
| Proofs | HMAC-SHA256 with the key over the text `server`, and over `client`, in hex |

A received `X` or `Y` must satisfy `1 < v < P - 1` and `v^Q mod P = 1`. Test values are in `tests/test_pairing.py` and in the app's `CodePairingTest`.

## Refused Connections

A server that does not accept a client closes the connection. If the client is
on a private network (home network, Tailscale) or connected through the relay,
the server first sends the reason, so that the app can show it:

```
Server → Client: info string Chess-UCI-Server refused address\n   (address not allowed)
                  info string Chess-UCI-Server refused full\n      (max_connections reached)
```

`address` comes instead of `AUTH_REQUIRED`; `full` comes after login, or after
`ENGINE_SELECTED`. Clients on the internet get no reason. The line is a valid
UCI informational message, so other UCI clients ignore it.

## Protocol version

A server from December 2026 on announces what it can do beyond plain UCI. The
words `protocol=2 caps=ping,limits` come at the end of the `AUTH_REQUIRED` line
and in a `SERVER` line of the `ENGINE_LIST` reply:

```
Client → Server: ENGINE_LIST\n
Server → Client: ENGINE Stockfish\n
                  SERVER protocol=2 caps=ping,limits\n
                  ENGINES_END\n
```

Clients of every version read these lines by their first word and skip the
rest, so an older app works with a newer server. A server that announces
nothing is version 1. The capabilities:

| Capability | Meaning |
|------------|---------|
| `ping` | A client line `PING` is answered with `PONG`. The engine never sees it. The app sends one every 15 seconds and treats 45 seconds without any line from the server as a lost connection, which TCP alone can take many minutes to report. |
| `limits` | When the server drops or changes a client's command, it says so in a line `info string server: <text>`, for example `info string server: Threads is limited to 8 on this server` or `info string server: not forwarded: go movetime needs a whole number`. At most 20 such lines per connection. |

`info string` lines are valid UCI, so other UCI clients show or ignore them.
A notice names at most the command or option, shortened, never a value the client sent.

## Engine Selection (Single-Port Mode)

When `enable_single_port` is `true`, all engines are multiplexed on one port. After authentication, clients can list and select engines.

### Explicit Selection

```
Client → Server: ENGINE_LIST\n
Server → Client: ENGINE Stockfish\n
                  ENGINE Dragon\n
                  ENGINES_END\n
Client → Server: SELECT_ENGINE Stockfish\n
Server → Client: ENGINE_SELECTED\n
```

If the engine name is unknown:

```
Server → Client: ENGINE_ERROR unknown engine\n
(connection closed)
```

### Implicit Selection (Backward Compatible)

If the client sends any UCI command (e.g., `uci`) instead of `ENGINE_LIST`, the server uses the `default_engine` (or the first engine in the registry).

## UCI Protocol

After connection and optional auth/selection, standard UCI protocol is used:

### Initialization

```
Client → Server: uci
Server → Client: id name Stockfish 16
                  id author T. Romstad, M. Costalba, J. Kiiski, G. Linscott
                  option name Hash type spin default 16 min 1 max 33554432
                  ...
                  uciok

Client → Server: isready
Server → Client: readyok
```

### Analysis

```
Client → Server: position startpos moves e2e4 e7e5
Client → Server: go depth 20
Server → Client: info depth 1 score cp 30 pv e2e4
                  info depth 2 score cp 25 pv e2e4 e7e5
                  ...
                  bestmove d2d4
```

### Common Commands

| Direction | Command | Description |
|-----------|---------|-------------|
| GUI → Engine | `uci` | Initialize UCI mode |
| GUI → Engine | `isready` | Check if engine is ready |
| GUI → Engine | `position startpos moves ...` | Set board position |
| GUI → Engine | `go depth N` | Search to depth N |
| GUI → Engine | `go movetime N` | Search for N milliseconds |
| GUI → Engine | `stop` | Stop current search |
| GUI → Engine | `quit` | Disconnect |
| Engine → GUI | `uciok` | UCI initialization complete |
| Engine → GUI | `readyok` | Engine is ready |
| Engine → GUI | `bestmove e2e4` | Best move found |
| Engine → GUI | `info ...` | Search information |

## mDNS Discovery

The server advertises via mDNS using service type `_chess-uci._tcp.local.`.

### Per-Engine Mode

One service per engine:

```
Service: Stockfish._chess-uci._tcp.local.
Port: 9998
TXT: engine=Stockfish, tls=false, auth=false
```

### Single-Port Mode

One service for all engines:

```
Service: Chess-UCI-Server._chess-uci._tcp.local.
Port: 9998
TXT: engines=Stockfish,Dragon, tls=false, auth=false, single_port=true
```

## Relay Protocol

For NAT traversal, the server connects to a relay and registers sessions. See [relay.md](relay.md) for full relay server documentation, deployment, and configuration.

### Server Registration

```
Server → Relay: SESSION <session_id> server\n
Relay → Server: REGISTERED\n
```

### Client Connection

```
Client → Relay: SESSION <session_id> client\n
Relay → Client: PAIRED\n
```

After pairing, the relay proxies all traffic between server and client.

### Session IDs

When `server_secret` is configured, session IDs are deterministic:

```
session_id = HMAC-SHA256(server_secret, engine_name)[:24]
```

This produces a stable 24-character hex string for each engine, allowing clients to reconnect to the same session.

## Connection File (.chessuci)

The server generates a `.chessuci` JSON file for zero-config client setup:

```json
{
  "version": 1,
  "type": "chess-uci-server",
  "created": "2025-01-15T12:00:00Z",
  "server_name": "Chess Server (192.168.1.100)",
  "engines": [
    {
      "name": "Stockfish",
      "port": 9998,
      "mdns_name": "Stockfish",
      "endpoints": {
        "lan": { "host": "192.168.1.100", "port": 9998 },
        "upnp": { "host": "203.0.113.45", "port": 9998 },
        "relay": {
          "host": "relay.example.com",
          "port": 19000,
          "session_id": "a1b2c3d4e5f6a1b2c3d4e5f6"
        }
      }
    }
  ],
  "security": {
    "tls": false,
    "auth_method": "token",
    "token": "abc123",
    "fingerprint": ""
  }
}
```

In single-port mode, additional top-level fields are included:

```json
{
  "single_port": true,
  "port": 9998,
  "available_engines": ["Stockfish", "Dragon"]
}
```

DroidFish can import this file for automatic server configuration.
