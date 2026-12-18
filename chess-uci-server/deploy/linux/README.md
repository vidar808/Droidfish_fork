# Chess UCI Server - Linux

```bash
./install.sh
```

Installs what is needed, sets up and starts the server, tests it and shows the QR code for the app. It may be run again at any time. If your system does not let pip install packages, it uses a private environment in `.venv`.

| Option | |
|---|---|
| `--yes` | Ask nothing, use the recommended answers |
| `--service` | Also start the server when the computer starts (systemd). Without `--yes` the installer offers this |
| `--connect MODE` | Who can connect: `lan`, `tailscale`, `open` or `relay`. See [Who can connect](../../README.md#who-can-connect) |

Afterwards, in this directory:

```bash
python3 chess.py doctor     # test everything, explain problems
python3 chess.py pair       # show the QR code again, and a code to type
python3 chess.py up         # apply changes, e.g. after adding an engine
python3 chess.py down       # stop
./uninstall.sh              # remove the server, service and packages
```

If there is a `.venv` directory, use `.venv/bin/python` instead of `python3`.

## More engines

Put executable UCI engines in `engines/` and run `python3 chess.py up`. See [engines/README.md](engines/README.md) for sources.

## Service

```bash
sudo systemctl status chess-uci-server
journalctl -u chess-uci-server -f
```

## Docker

Run these in the `chess-uci-server` directory, with the address of this computer in your network:

```bash
export ADVERTISE_HOST=192.168.1.20
docker compose -f deploy/linux/docker-compose.yml up -d --build
docker compose -f deploy/linux/docker-compose.yml exec chess-uci-server python chess.py pair
```

The last command shows the QR code. `python chess.py doctor` works the same way. The container needs `ADVERTISE_HOST` because it cannot see that address itself.

- The configuration, access token and certificate are created in the `chess-data` volume on first start, and survive updates.
- The server runs as an unprivileged user (`chess`, UID 10001) with Debian's Stockfish, which is **older than Stockfish 19**. For other engines, put Linux programs in `deploy/linux/engines/` and uncomment the `./engines:/app/engines:ro` volume. UID 10001 must be able to run them.
- To play away from home, install Tailscale on this computer and the phone, and use the Tailscale address of this computer as `ADVERTISE_HOST`.
- For the container all clients come from Docker's own network, so it cannot tell your network from the internet: the token and encryption protect it. Do not publish port 9998 on a computer with a public address unless you want that.
- To use your own `config.json`, uncomment its volume line. The server then uses it as it is. With `relay_server_url`, also set `server_secret` (`openssl rand -hex 32`) in it.
- mDNS and UPnP need `network_mode: host`.
- `--profile relay` runs a relay server instead, for a computer with a public address. See [docs/relay.md](../../docs/relay.md).

## Settings

See [docs/configuration.md](../../docs/configuration.md) for everything in `config.json`, and [docs/troubleshooting.md](../../docs/troubleshooting.md) for problems `doctor` does not solve.
