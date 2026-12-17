# Chess UCI Server - Windows

Double-click `install.bat`, or run it in a command window:

```cmd
install.bat
```

It installs what is needed, downloads Stockfish if there is no engine in `engines\`, sets up and starts the server, tests it and shows the QR code for the app. Run it again at any time. If Python is missing, it says how to install it.

If Windows asks whether Python may use the network, allow it. Otherwise phones cannot connect.

| Option | |
|---|---|
| `--yes` | Ask nothing, use the recommended answers |
| `--connect MODE` | Who can connect: `lan`, `tailscale`, `open` or `relay`. See [Who can connect](../../README.md#who-can-connect) |

Afterwards, in this directory:

```cmd
python chess.py doctor     &REM test everything, explain problems
python chess.py pair       &REM show the QR code again
python chess.py up         &REM apply changes, e.g. after adding an engine
python chess.py down       &REM stop
uninstall.bat              &REM remove the server, service and packages
```

Keep the whole `chess-uci-server` folder together: the scripts here run the files two folders up.

**WSL:** phones cannot reach a server inside WSL through your home network. Run it on Windows with `install.bat`, or connect through Tailscale.

## More engines

Put UCI engine `.exe` files in `engines\` and run `python chess.py up`. If SmartScreen blocks a downloaded engine, right-click it > Properties > Unblock. See [engines/README.md](engines/README.md) for sources.

## Running as a Windows Service

Use [NSSM](https://nssm.cc/) to run as a background service:

```cmd
nssm install ChessUCIServer python.exe "C:\path\to\chess.py"
nssm set ChessUCIServer AppDirectory "C:\path\to\deploy\windows"
nssm start ChessUCIServer
```

## Settings

See [docs/configuration.md](../../docs/configuration.md) for everything in `config.json`, and [docs/troubleshooting.md](../../docs/troubleshooting.md) for problems `doctor` does not solve.
