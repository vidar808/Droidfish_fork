# Openings

How to look up openings, decide what the computer plays in the opening, use your own book and train your repertoire.

***Menu*** means the main menu: tap the left half of the title bar, or swipe in from the left edge.

## Book hints on the board

While a position is in the opening book, the area below the moves shows what the book knows:

```
B00: King's pawn opening
Explorer • 2.7K games
c5   34% / 34% / 32%   1.2K
e5   35% / 42% / 23%   701
```

Each line is a move, how often White wins, the game is drawn and Black wins, and the number of games. The arrows on the board show the most played moves. A **gambit** has an arrow in its own colour: golden when White gives up material, steel blue when Black does.

| To… | Use |
|---|---|
| Hide or show the hints | The **book button** below the board, or *Menu > Settings > Show Book Hints* |
| Show the name of the opening | *Menu > Settings > Show ECO codes*: Off, Auto (in the opening only) or Always |
| Turn off the gambit colours | *Menu > Settings > Gambit Arrow Colors* |

Hiding the hints does not stop the computer from using the book.

## The opening explorer

*Menu > Opening Explorer* opens a board for browsing openings, apart from your game.

<img src="../images/pawncraft-opening-explorer.png" width="280" alt="The opening explorer, with the moves played in a position and their results">

- Tap a move in the list, or play it on the board, to go on. **◀** and **▶** go back and forward; so does a swipe across the board.
- Each move shows its share of the games, the number of games, and a bar for White wins, draws and Black wins.
- **Line** instead of figures marks a move from the curated opening lines for which there are no game statistics.

The tabs choose where the figures come from:

| Tab | Source | Needs |
|---|---|---|
| **Local** | The bundled book: 4,107 curated opening lines and 5,506 games from Lichess broadcasts (players rated 2000 and above) | Nothing: it works offline |
| **Imported** | Your own book or repertoire | An import, see [below](#your-own-book) |
| **Masters**, **Lichess** | The online explorer of lichess.org: master games, or games played on Lichess | Internet and a Lichess API token |
| **Player** | The games of one Lichess player, for example your own | The same, and the player's name |

For the online tabs, create a personal token at `lichess.org/account/oauth/token` and enter it under *Menu > Settings > Opening Book Settings > Lichess API Token*. The player's name goes in *Lichess Username*.

## Which book the computer plays from

*Menu > Select Opening Book*

| Choice | The computer plays |
|---|---|
| **Bundled Opening Book (offline)** | From the bundled book. This is the default. |
| **My Imported Book**, or a book by its file name | From your book first; see below. |
| **\<ECO Book>** | The lines that define the opening classification |
| **\<No Book>** | No book moves: the engine thinks from the first move. |

When your own book has no move, the bundled book fills the gap, and after that the engine thinks. To stop at your own book, turn on *Menu > Settings > Opening Book Settings > Use only the selected book*.

Other settings in *Opening Book Settings*:

- **Book Length**: how many moves the computer plays from the book at most.
- **Book Randomization**: how much the computer varies. At 50%, the default, it follows the book's statistics. At 0% it nearly always plays the move with the best statistics; at 100% all book moves are about equally likely.

Rodent IV also has a small book of its own. It uses it whenever the app asks it for a move, so also with *\<No Book>*. Turn off *UseBook* in [its options](engines.md#engine-options) to stop that.

## Gambits

*Menu > Settings > Opening Book Settings > Gambit style* tells the computer what to do with gambits when it chooses a book move:

| Setting | The computer |
|---|---|
| **Normal (by popularity)** | Follows the statistics, so quiet main lines come most often. |
| **Prefer gambits** | Plays a gambit three times out of four when the book has one. |
| **Gambits only, when available** | Always plays a gambit when the book has one. |
| **Avoid gambits** | Never plays a gambit unless the book has nothing else. |

The percentages in the book hints show the same chances. The setting works for books that mark gambits: the bundled book, and imported PGN files with `LineType` tags.

To practise against the King's Gambit or the Benko, set this to *Gambits only* and let the computer take the side that offers it.

## Your own book

In the Opening Explorer, tap **Import** and pick a file:

| File | What you get |
|---|---|
| **PGN** | A book made from the games or lines in the file. Variations count. Moves you marked `?`, `??` or `?!` are shown but never played. |
| **Polyglot `.bin`**, **Arena `.abk`** | The book as it is |
| **Pawncraft explorer `.db`** | A prepared explorer database |

Then tap **Use for play** on the *Imported* tab, or choose the book under *Menu > Select Opening Book*. Importing alone changes nothing about what the computer plays.

A ChessBase **CTG** book is three files (`.ctg`, `.ctb`, `.cto`). Import all three together with *Menu > File > Import files…*, then choose the book under *Select Opening Book*.

## Repertoire training

*Menu > Repertoire training* quizzes you on your own opening lines.

<img src="../images/pawncraft-repertoire-training.png" width="280" alt="Repertoire training: the app waits for your prepared move">

1. Write your repertoire as a PGN file: your lines, with the alternatives as variations.
2. Import it: **Import repertoire…** on the training screen, or *Import* in the Opening Explorer.
3. Choose **Train White** or **Train Black**.

The app plays the opponent's moves from your repertoire. When it is your turn, play the move you prepared.

- A move that is not in your repertoire is refused. Try again, or tap **Show** to see the answer; that counts as a miss.
- **Next line** starts another line.
- Positions you missed come back within minutes. Positions you knew come back after a day, then three days, a week, three weeks and two months.
- The status line shows how many positions your repertoire has, how many you have learned and how many are due.
- Moves you marked as mistakes are never accepted as your answer, but the opponent may play them, so you also practise punishing them.

Progress is kept for each colour, and stays when you import an improved version of the file.

The [bundled opening book](../reference/opening-book.md) page describes the book's contents and how it was built.
