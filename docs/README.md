# Pawncraft documentation

Pawncraft is a chess app for Android. You can play against three built-in engines, analyse games, study openings and train your repertoire, all offline. It can also use a stronger engine that runs on your own computer.

New here? Read [Getting started](guide/getting-started.md): it takes five minutes and ends with your first analysis or your first game.

## Find what you need

| I want to… | Read |
|---|---|
| Install the app, find my way around, and analyse or play for the first time | [Getting started](guide/getting-started.md) |
| Play the computer at my level, or against a certain style | [Playing](guide/playing.md) |
| See what the engine thinks of a game or a position | [Analysis](guide/analysis.md) |
| Look up openings, use my own book, train my repertoire | [Openings](guide/openings.md) |
| Load, save and share games, or set up a position | [Games and files](guide/games-and-files.md) |
| Choose between the engines, or add one | [Engines](guide/engines.md) |
| Use a strong engine that runs on my computer | [An engine on your computer](guide/engine-on-your-computer.md) |
| Use the board with TalkBack or a keyboard | [Accessibility](guide/accessibility.md) |
| Solve a problem | [Problems and answers](guide/problems.md) |

## What Pawncraft can do

| | You can | Guide |
|---|---|---|
| **Play** | Start a game in one dialog: your colour, the engine's strength (Elo) and the clock | [Playing](guide/playing.md#quick-play) |
| | Choose an opponent: Stockfish 19 (strongest), Rodent IV (more than 30 playing styles, and the weakest levels), Patricia 5.1 (attacks and sacrifices) | [Engines](guide/engines.md) |
| | Play another person on the same phone, or watch the computer play itself | [Playing](guide/playing.md#game-modes) |
| **Analyse** | Turn analysis on and off with one button, and see several lines with arrows on the board | [Analysis](guide/analysis.md) |
| | Step through a game, try other moves, keep them as variations, add comments | [Analysis](guide/analysis.md#go-through-a-game) |
| | Use Syzygy and Gaviota endgame tablebases | [Games and files](guide/games-and-files.md#endgame-tablebases) |
| **Openings** | See what is played in a position and how it scores, without an internet connection | [Openings](guide/openings.md#the-opening-explorer) |
| | Make the computer prefer gambits, avoid them, or play nothing else | [Openings](guide/openings.md#gambits) |
| | Use your own book (PGN, Polyglot, CTG, ABK), and train your repertoire with spaced repetition | [Openings](guide/openings.md#your-own-book) |
| **Games** | Open and save PGN files, load positions from FEN/EPD files, paste from the clipboard, share a game as text or as a picture | [Games and files](guide/games-and-files.md) |
| | Set up any position in the board editor | [Games and files](guide/games-and-files.md#set-up-a-position) |
| **Your computer's engine** | Run any UCI engine on a PC and play with it from the phone, encrypted, at home or away | [An engine on your computer](guide/engine-on-your-computer.md) |
| | Pair by scanning a QR code or typing a 6-digit code, then test every route with one button | [An engine on your computer](guide/engine-on-your-computer.md#2-pair-the-phone) |

## Reference

For when you need every detail.

- [User manual](reference/manual.md) ([PDF](reference/manual.pdf)): every screen, menu and option, in the order of the app.
- [Settings](reference/settings.md): all settings, with their defaults.
- [Features](reference/features.md): the complete list of features.
- [Bundled opening book](reference/opening-book.md): what it contains, how gambits are marked and how to rebuild it.

The server has its own documentation in [`chess-uci-server/`](../chess-uci-server/README.md):
[configuration](../chess-uci-server/docs/configuration.md) ·
[Tailscale](../chess-uci-server/docs/tailscale.md) ·
[relay](../chess-uci-server/docs/relay.md) ·
[troubleshooting](../chess-uci-server/docs/troubleshooting.md) ·
[protocol](../chess-uci-server/docs/protocol.md)

## For developers

- [Architecture](development/architecture.md): how the app and the server fit together.
- [Game logic](development/game-logic.md): the app's model, view and controller.
- [Network engines](development/network-engines.md): how the app finds, pairs with and connects to a server.
- [Current status](development/current-status.md): what is tested, on which devices, and what is not.
- [Roadmap](development/roadmap.md), with the plans for [Chess960](development/plan-chess960.md) and [Chessify cloud engines](development/plan-chessify.md).
- [What differs from DroidFish](../droidfish/FORK_CHANGES.md) · [Building the app](../droidfish/README.md) · [Tests](../qa/README.md) · [Contributing](../CONTRIBUTING.md)
- [Opening book sources](../book-library/README.md) · [Engine strength research](../research/README.md)

Reports and plans that are finished or replaced are kept in the [archive](archive/README.md).
