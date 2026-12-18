# Pawncraft: open-source chess app for Android

[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/vidar808/pawncraft)](https://github.com/vidar808/pawncraft/releases/latest)
[![QA](https://github.com/vidar808/pawncraft/actions/workflows/qa.yml/badge.svg)](https://github.com/vidar808/pawncraft/actions/workflows/qa.yml)

Play, analyse and study chess on your phone, offline. Pawncraft bundles three UCI chess engines (**Stockfish 19**, **Patricia 5.1** and **Rodent IV**) with an opening explorer and a repertoire trainer. It can also use stronger engines running on your own computer, through the included Python server.

Pawncraft is an enhanced fork of [DroidFish](https://github.com/peterosterlund2/droidfish) by Peter Österlund.

**[Download the APK](https://github.com/vidar808/pawncraft/releases/latest)** · **[Documentation](docs/README.md)** · Android 5.0 or newer · [Website](https://pawncraft.spacetosurf.com)

<p align="center">
  <img src="docs/images/pawncraft-play-stockfish.png" width="23%" alt="Playing chess against Stockfish 19 on Android in Pawncraft">
  <img src="docs/images/pawncraft-engine-analysis.png" width="23%" alt="Multi-line Stockfish analysis with move arrows">
  <img src="docs/images/pawncraft-opening-explorer.png" width="23%" alt="Offline chess opening explorer with win, draw and loss statistics">
  <img src="docs/images/pawncraft-repertoire-training.png" width="23%" alt="Chess opening repertoire trainer with spaced repetition">
</p>

## Features

**Play**
- Quick Play sets the engine's strength, the time control and your colour in one dialog.
- Rodent IV has more than 30 playing styles, such as Tal and Petrosian, and goes down to 800 Elo. Patricia plays sharp, sacrificial chess.
- The board works with [TalkBack and a keyboard](docs/guide/accessibility.md).

**Analyse**
- See several lines at once, with arrows on the board, each with its score and the chances of a win, a draw and a loss.
- An evaluation bar at the board shows who stands better at a glance.
- Import and export PGN and FEN, annotate games, and set up positions in the board editor.
- Use Syzygy and Gaviota endgame tablebases.

**Study openings**
- The [offline opening explorer](docs/reference/opening-book.md) has 4,107 curated lines and statistics from 5,506 Lichess broadcast games. Lichess's online explorer is optional.
- A gambit setting tells the computer to prefer gambits, avoid them or play nothing else.
- The repertoire trainer quizzes you on your own PGN repertoire with spaced repetition.
- Use your own opening books in PGN, Polyglot, CTG or ABK format.

**Use engines on your own computer**
- Connect to any UCI engine on a PC or server, with TLS encryption and token or pre-shared key authentication.
- Pair with a QR code or a 6-digit code. The app then tests every route to the server and says what works: your network, Tailscale, or a relay.
- If the connection drops during a search, the app restarts the search.

The app is translated into 13 languages besides English; texts of newer features are still in English there. [FORK_CHANGES.md](droidfish/FORK_CHANGES.md) lists everything that differs from DroidFish.

## Documentation

The [documentation](docs/README.md) starts from what you want to do.

| | |
|---|---|
| **New to the app** | [Getting started](docs/guide/getting-started.md): install it, then analyse a position or play a game |
| **Using the app** | [Playing](docs/guide/playing.md) · [Analysis](docs/guide/analysis.md) · [Openings](docs/guide/openings.md) · [Games and files](docs/guide/games-and-files.md) · [Engines](docs/guide/engines.md) |
| **Your computer's engine** | [An engine on your computer](docs/guide/engine-on-your-computer.md) |
| **Something is wrong** | [Problems and answers](docs/guide/problems.md) |
| **Every detail** | [User manual](docs/reference/manual.md) · [Settings](docs/reference/settings.md) · [Features](docs/reference/features.md) |

## Install

1. Open the [latest release](https://github.com/vidar808/pawncraft/releases/latest) on your phone.
2. Download the `arm64-v8a` APK, or the `universal` one if you're not sure which you need.
3. Open the file, and allow installs from that source when Android asks.

The current release still carries the earlier name, *DroidFish 1.90-custom*. Pawncraft 1.0 has a new app ID, so it will install next to that version rather than update it. Both install alongside the official DroidFish.

## Run a UCI chess engine server

[`chess-uci-server/`](chess-uci-server/README.md) lets the app play with an engine on your computer. It runs on Windows, Linux and Docker, and needs Python 3.9 or newer.

| | |
|---|---|
| **Windows** | Double-click `chess-uci-server\deploy\windows\install.bat` |
| **Linux** | `./chess-uci-server/deploy/linux/install.sh` |

On Windows this opens a window to manage the server. Setup downloads Stockfish if you have no engine, turns on encryption and an access token, starts the server, tests every way to connect and shows a QR code. Scan it in the app under *Manage Chess Engines > Configure Network Server > New Server*, or choose *Enter Code* there and type the 6 digits shown with it.

Only devices on your own network can connect. To play away from home, install [Tailscale](chess-uci-server/docs/tailscale.md) on the computer and the phone. If something does not work, `python3 chess.py doctor` in the same folder says what to fix.

More: [configuration](chess-uci-server/docs/configuration.md) · [protocol](chess-uci-server/docs/protocol.md) · [Tailscale](chess-uci-server/docs/tailscale.md) · [relay](chess-uci-server/docs/relay.md) · [troubleshooting](chess-uci-server/docs/troubleshooting.md)

## Build from source

You need Git LFS, JDK 17 or newer, Android SDK 36 and NDK 28.2.13676358.

```bash
git clone https://github.com/vidar808/pawncraft.git
cd pawncraft
git lfs pull                # fetches the Stockfish network
cd droidfish && ./gradlew :DroidFishApp:assembleDebug
```

You can also run the [APK workflow](https://github.com/vidar808/pawncraft/actions/workflows/build-droidfish.yml) and download its debug build.

To run the quick test profile from the repository root:

```bash
python3 -m venv .venv-qa
.venv-qa/bin/python -m pip install -r qa/requirements.txt -r chess-uci-server/requirements.txt
.venv-qa/bin/python qa/run.py --profile quick --strict
```

The [QA guide](qa/README.md) covers the server, Android and full profiles.

<details>
<summary>Signed release builds</summary>

Run `./gradlew :DroidFishApp:assembleRelease -PabiSplits` in `droidfish/` to build one APK per ABI plus a universal APK. Set the Gradle properties `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` to the release key, which is kept outside the repository. Every release must use the same key so that it installs as an update.

</details>

## Project layout

| Path | Contents |
|---|---|
| [`droidfish/`](droidfish/) | Android app (Java) and its bundled engines (C/C++) |
| [`chess-uci-server/`](chess-uci-server/) | Python UCI engine server and relay |
| [`book-library/`](book-library/) | Opening book sources and build tools |
| [`docs/`](docs/README.md) | User guide, reference, and notes for developers: [architecture](docs/development/architecture.md), [current status](docs/development/current-status.md), [roadmap](docs/development/roadmap.md) |
| [`qa/`](qa/) | Test runner and suites |
| [`research/`](research/) | Engine strength calibration |

## Contributing

Report bugs and suggest features in [GitHub Issues](https://github.com/vidar808/pawncraft/issues). Reports from physical phones are especially useful ([#3](https://github.com/vidar808/pawncraft/issues/3)): please include your phone model and Android version. Read [CONTRIBUTING.md](CONTRIBUTING.md) before sending changes.

## License

[GPL-3.0](LICENSE). DroidFish is by Peter Österlund and contributors. Stockfish and Rodent IV are also under GPL-3.0, and Patricia is under the [MIT License](droidfish/DroidFishApp/src/main/cpp/patricia/LICENSE). Opening statistics come from Lichess broadcasts, under CC BY-SA 4.0.
