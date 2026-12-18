# Chess UCI Server - Windows

Double-click `install.bat`. It installs what is needed and opens the server window. If Python is missing, it says how to install it.

![The server window](../../docs/images/server-window.png)

Choose *Set up the server*, then scan the QR code with your phone. If it cannot scan, choose *Pair by code...* and type the 6 digits into the app under *Enter Code*. Later, open the window from the Start menu (*Chess Server*) or with `Chess Server.bat`. The server keeps running when you close it.

| In the window | |
|---|---|
| **Connect your phone** | The QR code, the last device that connected or was refused, and for phones without a camera a code to type or a pairing file |
| **Connection test** | What works and what does not, with a button for each problem that can be fixed for you |
| **Who can connect** | Your network, only Tailscale, or the internet. See [Who can connect](../../README.md#who-can-connect) |
| **Engines** | Add and remove engines |
| **Options** | Start the server when you sign in, show the log |

If Windows asks whether Python may use the network, allow it. Otherwise phones cannot connect.

## Without the window

With an option, `install.bat` does everything in the command window instead:

| Option | |
|---|---|
| `--yes` | Ask nothing, use the recommended answers |
| `--connect MODE` | Who can connect: `lan`, `tailscale`, `open` or `relay`. See [Who can connect](../../README.md#who-can-connect) |

Afterwards, in this directory:

```cmd
python chess.py doctor     &REM test everything, explain problems
python chess.py pair       &REM show the QR code again, and a code to type
python chess.py up         &REM apply changes, e.g. after adding an engine
python chess.py down       &REM stop
uninstall.bat              &REM remove the server, service and packages
```

Keep the whole `chess-uci-server` folder together: the scripts here run the files two folders up.

**WSL:** phones cannot reach a server inside WSL through your home network. Run it on Windows with `install.bat`, or connect through Tailscale.

## More engines

Use *Add engine* in the window, or put UCI engine `.exe` files in `engines\` and run `python chess.py up`. If SmartScreen blocks a downloaded engine, right-click it > Properties > Unblock. See [engines/README.md](engines/README.md) for sources.

## Running as a Windows service

*Start the server when I sign in* in the window is enough for most people. To run it before anybody signs in:

Use [NSSM](https://nssm.cc/) to run as a background service:

```cmd
nssm install ChessUCIServer python.exe "C:\path\to\chess.py"
nssm set ChessUCIServer AppDirectory "C:\path\to\deploy\windows"
nssm start ChessUCIServer
```

## Settings

See [docs/configuration.md](../../docs/configuration.md) for everything in `config.json`, and [docs/troubleshooting.md](../../docs/troubleshooting.md) for problems `doctor` does not solve.
