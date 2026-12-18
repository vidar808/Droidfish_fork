# Chess UCI Server

A Python server that lets you play and analyze chess remotely using UCI engines like Stockfish, Dragon, and others. Connects to DroidFish and other UCI-compatible clients over your network.

## Quick start

| | |
|---|---|
| **Windows** | Double-click `deploy\windows\install.bat` |
| **Linux** | `./deploy/linux/install.sh` |

You need Python 3.9 or newer (3.11 for your own relay). On Windows this opens a window to set up and manage the server. On Linux it does the same in the terminal.

![The server window on Windows](docs/images/server-window.png)

Setup downloads Stockfish if you have no engine, turns on encryption, creates an access token, starts the server, tests every way to connect by playing a move over it, and shows a QR code.

In the app, open **Manage Chess Engines > Configure Network Server > New Server > Scan QR Code**. No camera? Choose **Enter Code** there and type the 6 digits shown below the QR code (in the window: *Pair by code...*). The app then tests every way to reach the server, at home and away, and says what works and what to do about the rest:

<img src="docs/images/app-connection-test.png" alt="The connection test in the app" width="300">

The server also tells you that the app has connected, or why it was refused.

**If something does not work**, look at *Connection test* in the window, or run `python3 chess.py doctor` (on Windows `python chess.py doctor`) in the folder of the installer. It repeats the tests and says how to fix each problem:

```
  [ ok ] Engine:      Stockfish 19
  [ ok ] Access:      Devices on this network and your Tailscale devices. Encrypted, with an access token
  [ ok ] Server:      running on port 9998 (process 4711)
  [ ok ] Network:     192.168.1.20:9998 works (tested from this computer)
  [warn] Tailscale:   installed, but not connected
                      -> sudo tailscale up
  [ ok ] Discovery:   the app can find this server on the same network
```

## Who can connect

Setup asks this once. Change it at any time with `python3 chess.py up --connect MODE`.

| Mode | Who | When to use it |
|---|---|---|
| `lan` (default) | Devices on your network, and your Tailscale devices | Nearly always. Nothing is opened to the internet |
| `tailscale` | Only your Tailscale devices | You share the network with people who should not use the server |
| `open` | The internet, through a port on your router | You cannot install Tailscale on the phone |
| `relay` | The internet, through `relay_server.py` on a server you run (`--relay-host`) | Your provider blocks incoming connections and you cannot use Tailscale |

**To play away from home, use [Tailscale](docs/tailscale.md)**: install it on this computer and on the phone, then run `up` again. It needs no open port and no server of your own.

## Commands

| Command | What it does |
|---|---|
| `up` | Sets up what is missing, starts the server in the background, tests it and shows the QR code. Safe to repeat, e.g. after adding an engine |
| `doctor` | Tests the engines, the server and every route, and says how to fix problems |
| `pair` | Shows the QR code again, and a new code to type into the app |
| `down` | Stops the server |
| `window` | Opens the window. On Linux it needs Tkinter (`sudo apt install python3-tk`) |
| `add-engine PATH` | Adds an engine that is not in the `engines` folder, after trying it. `remove-engine NAME` removes it |

Without a command, `chess.py` runs the server in the current window. `python3 chess.py --help` lists the other options.

### Scripts and agents

Everything runs without questions, and the result is available as JSON:

```bash
./deploy/linux/install.sh --yes                        # packages + setup + start + test
cd deploy/linux && python3 chess.py up --yes --json    # the same without the packages
python3 chess.py doctor --json
```

- The exit code is 0 if another device can connect, 1 if not, 2 for a wrong option.
- With `--json`, stdout holds one object: `ok`, `connect`, `running`, `port`, `engines`, `checks` (each with `name`, `status` of `ok`, `info`, `warn` or `fail`, `message`, and if needed `fix`), `connection_file`, or `error`.
- `action`, where present, is the fix in a form a program can use: `commands` (lists of arguments for `chess.py`), `program` (a command line) or `url`.
- `fix` is a command or an instruction. Those that change the system, such as a firewall rule or `tailscale up`, are never run without asking a person.
- To pair a phone without a camera, run `pair --short-code --json` and give the user `short_code`. They type it into the app (**Enter Code**) within `short_code_seconds`; it works once. If the app does not find the server by itself, they also enter one of `addresses`. Or send the phone `connection_file` to open there: it contains the access token.

## Features

- **Auto-discovery** — drop engines in the `engines` folder, they're found automatically
- **Single-port mode** — all engines on one port, no multi-port setup
- **mDNS discovery** — clients find the server automatically on LAN
- **UPnP port mapping** — optional direct internet access; needs a token or PSK
- **QR code pairing** — scan to connect from the app
- **Pairing by code** — type 6 digits where there is no camera; the code is never sent ([how](docs/protocol.md#pairing-by-code))
- **Connection files** — `.chessuci` files for zero-config client setup
- **Tailscale** — play from anywhere without opening a port
- **Relay server** — run your own for access without port forwarding
- **TLS encryption** — on by default; the app knows the server by its certificate
- **Authentication** — token-based and PSK authentication
- **Session management** — keep engines alive across reconnections
- **Limits for paired devices** — caps on threads, hash and search time; only UCI commands reach the engine ([settings](docs/configuration.md#limits-on-engine-resources))
- **Output throttling** — bandwidth-friendly UCI info rate limiting
- **Firewall integration** — automatic Windows Firewall rule management

## Testing

```bash
python3 -m pytest tests/ -v
```

## Documentation

| Guide | Description |
|-------|-------------|
| [deploy/linux/README.md](deploy/linux/README.md) | Linux: install, Docker, systemd |
| [deploy/windows/README.md](deploy/windows/README.md) | Windows: install, service |
| [docs/configuration.md](docs/configuration.md) | All config keys with types and defaults |
| [docs/protocol.md](docs/protocol.md) | TCP, auth, engine selection, mDNS, relay |
| [docs/relay.md](docs/relay.md) | Relay server for NAT traversal |
| [docs/troubleshooting.md](docs/troubleshooting.md) | Common issues and fixes |

## Project Structure

```
chess-uci-server/
├── chess.py                 # Main server (canonical source)
├── server_setup.py          # The up, doctor, pair and down commands
├── server_window.py         # The window (uses the same commands)
├── relay_server.py          # Relay server for NAT traversal
├── example_config.json      # All common settings
├── requirements.txt         # Python dependencies
├── deploy/
│   ├── linux/
│   │   ├── chess.py → ../../chess.py   # Symlink to canonical source
│   │   ├── engines/         # Place Linux engine binaries here
│   │   ├── install.sh       # Installation script
│   │   ├── Dockerfile       # Docker image
│   │   └── ...
│   ├── windows/
│   │   ├── chess.py         # Runs ../../chess.py
│   │   ├── engines/         # Place Windows engine .exe files here
│   │   ├── install.bat      # Installation script
│   │   └── ...
│   └── relay/               # Relay server deployment (systemd, VPS)
├── docs/                    # Configuration, protocol, troubleshooting
└── tests/                   # pytest
```

## Configuration

`up` writes `config.json` next to the installer. You need to edit it only for special cases, such as a fixed engine option or one port per engine. Then run `up` again. See [docs/configuration.md](docs/configuration.md).
