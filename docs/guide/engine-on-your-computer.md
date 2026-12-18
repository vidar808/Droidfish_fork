# An engine on your computer

A desktop computer analyses many times faster than a phone, and it can run any chess engine. With the server that comes with Pawncraft, the computer does the thinking and the phone is the board.

It takes three steps: set up the server, pair the phone, choose the engine. For the first pairing, have the phone on the same Wi-Fi or router as the computer.

## 1. Set up the server

On the computer, download [Pawncraft](https://github.com/vidar808/pawncraft) and open the `chess-uci-server` folder. You need Python 3.9 or newer.

| | |
|---|---|
| **Windows** | Double-click `deploy\windows\install.bat`. A window opens to set up and manage the server. |
| **Linux** | Run `./deploy/linux/install.sh`. The same happens in the terminal. |

<img src="../../chess-uci-server/docs/images/server-window.png" width="560" alt="The server window on Windows">

Setup does everything that is needed: it downloads Stockfish if you have no engine, turns on encryption, creates an access token, starts the server, tests every way to connect and shows a QR code.

To use other engines, put them in the `engines` folder and run setup again.

## 2. Pair the phone

In the app: *Menu > Manage Chess Engines > Configure Network Server > \<New Server>*. (*Menu* is the top left corner of the screen.)

<img src="../images/guide-network-server.png" width="280" alt="The Network Server Config screen with the buttons to pair">

Pick one of these:

| Button | How |
|---|---|
| **Scan QR Code** | Point the camera at the QR code on the computer. This is the quickest. |
| **Enter Code** | Type the 6 digits shown below the QR code. Use this when the phone has no camera or cannot see the screen. The code works once, for 10 minutes. For a new one, choose *Pair by code…* in the server window, or run `python3 chess.py pair`. |
| **Import Connection File** | Open the `.chessuci` file that setup wrote, after sending it to the phone. Treat this file like a password: it contains the access token. |

The app adds the server's engines and then **tests the connection**: it tries every route to the server and shows what works.

<img src="../../chess-uci-server/docs/images/app-connection-test.png" width="280" alt="The connection test in the app">

| Result | Meaning |
|---|---|
| **Ready to play** | The engine answered. Tap *Play with this engine*. |
| **Home network: Works** | You can play while the phone is on the same network as the computer. |
| **Tailscale: Works** | You can also play away from home; see [step 4](#4-play-away-from-home). |
| Anything else | The test says in plain words what is wrong and what to do, on the phone or on the computer. |

## 3. Choose the engine

*Menu > Manage Chess Engines > Select Engine*: the server's engines are in the list, next to the built-in ones. Choose one and play or analyse as usual. Everything in this guide works the same with a network engine.

Some differences:

- **Strength and options** work as for the built-in engines, as far as the engine on the computer supports them.
- **Memory and threads** are those of the computer. Set *Threads* and the hash size generously. The server limits both, to the computer's number of processors and to 1024 MB of hash, so that one device cannot stall it; its owner can change that ([limits](../../chess-uci-server/docs/configuration.md#limits-on-engine-resources)).
- **Tablebases** have to be on the computer: see [Games and files](games-and-files.md#endgame-tablebases).
- **If the connection drops** during a search, the app connects again and restarts the search. If that fails too, a message on the board offers **Test**, which runs the connection test and tells you why.
- **A connection that dies without a word**, as when the phone changes networks, is noticed too: the app asks the server for a sign of life every 15 seconds and treats 45 seconds of silence as a lost connection.

## 4. Play away from home

After setup, only devices on your own network can reach the server. Nothing is opened to the internet.

To use the server from anywhere, install [Tailscale](https://tailscale.com) on the computer and on the phone, and sign in to the same account on both. It gives your devices a private, encrypted network of their own. It is free for personal use and needs no changes to your router. Then run the server setup again and pair once more. The connection test should now show **Tailscale: Works**.

The [Tailscale page](../../chess-uci-server/docs/tailscale.md) has the details. If you cannot use Tailscale, the server's [README](../../chess-uci-server/README.md#who-can-connect) describes the other ways.

## Is this safe?

- The connection is encrypted, and the server only talks to a device that has its access token. The phone gets the token when you pair.
- The app remembers the server's certificate. If a different server answers at the same address, the app refuses to connect and says so.
- The app can only send chess commands to the engine, and the server drops engine options that would write files on your computer.
- The QR code and the connection file contain the token. Do not post them or send them to people who should not use your server.

## Change or remove a server

*Menu > Manage Chess Engines > Configure Network Server* lists your servers.

- Tap a server to see its settings. **Test Connection** runs the test again. **Fetch Engines** asks the server for its current list of engines, for example after you added one on the computer.
- **Setup Guide** in the same list repeats these instructions in the app.

## If it does not work

| Where | What to do |
|---|---|
| **On the phone** | Run **Test Connection**. It names the problem: the phone is on another network, the server is not running, the firewall blocks the port, the token is no longer valid, and so on. |
| **On the computer** | Open *Connection test* in the server window, or run `python3 chess.py doctor` in the installer's folder (`python chess.py doctor` on Windows). It tests the engines, the server and every route, and prints the fix for each problem. |

The server's [troubleshooting page](../../chess-uci-server/docs/troubleshooting.md) lists each message and its fix.

## More

- [Server README](../../chess-uci-server/README.md): commands, who can connect, use from scripts
- [Configuration](../../chess-uci-server/docs/configuration.md): every setting of the server
- [How the app connects](../development/network-engines.md), for developers
