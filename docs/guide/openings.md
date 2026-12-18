# Openings

How to look up openings, decide what the computer plays in the opening, use your own book and train your repertoire.

***Menu*** means the main menu: tap the top left corner of the screen (White's clock or name), or swipe in from the left edge.

## Book hints on the board

While a position is in the opening book, the area below the moves shows what the book knows:

```
Opening Explorer ›  ·  667 games
C40: King's knight opening
White / Draw / Black  ·  Games
Nc6    33% / 43% / 24%   597
Nf6    47% / 47% / 6%    60
f5     Line
```

Each line is a move, how often White wins, the game is drawn and Black wins, and the number of games. **Line** marks a move from the curated opening lines for which there are no games. Tap **Opening Explorer ›** to look at the position in the [explorer](#the-opening-explorer). The arrows on the board show the most played moves. A **gambit** has an arrow in its own colour: golden when White gives up material, steel blue when Black does.

| To… | Use |
|---|---|
| Hide or show the hints | The **book button** below the board, or *Menu > Settings > Show Book Hints* |
| Show the name of the opening | *Menu > Settings > Show ECO codes*: Off, Auto (in the opening only) or Always |
| Turn off the gambit colours | *Menu > Settings > Gambit Arrow Colors* |

Hiding the hints does not stop the computer from using the book.

## The opening explorer

*Menu > Opening Explorer* opens a board for browsing openings. It starts from the position in your game and leaves the game as it is.

<img src="../images/pawncraft-opening-explorer.png" width="280" alt="The opening explorer, with the moves played in a position and their results">

- Tap a move in the list, or play it on the board, to go on. **◀** and **▶** go back and forward; so does a swipe across the board.
- Each move shows the number of games and its share of them, then how often White wins, the game is drawn and Black wins, as figures and as a bar.
- **Line** instead of figures marks a move from the curated opening lines for which there are no game statistics.
- **Info** tells where the figures of the tab come from.
- The button next to it reads **Active book** when the computer plays from this tab's book. When it reads **Use for play**, tap it to make the computer play from this book.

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
| A book of your own, by its file name | From your book first; see below. |
| **ECO openings** | The lines that define the opening classification |
| **No book** | No book moves: the engine thinks from the first move. |
| **Online Lichess Book** | From the online explorer of lichess.org. Offered when a Lichess API token is set. |

**Import** in this dialog brings in a book of your own, as described [below](#your-own-book).

When your own book has no move, the bundled book fills the gap, and after that the engine thinks. To stop at your own book, turn on *Menu > Settings > Opening Book Settings > Use only the selected book*.

Other settings in *Opening Book Settings*:

- **Book Length**: how many moves the computer plays from the book at most.
- **Book Randomization**: how much the computer varies. At 50%, the default, it follows the book's statistics. At 0% it nearly always plays the move with the best statistics; at 100% all book moves are about equally likely.

Rodent IV also has a small book of its own. It uses it whenever the app asks it for a move, so also with *No book*. Turn off *UseBook* in [its options](engines.md#engine-options) to stop that.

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
| **Pawncraft explorer `.db`** | A prepared explorer database |
| **Polyglot `.bin`**, **Arena `.abk`** | The book as it is |

A **PGN or `.db`** file becomes your imported book: the *Imported* tab shows it for study, and [repertoire training](#repertoire-training) uses it. The app keeps one imported book, and asks before a new import replaces it. Importing does not change what the computer plays: for that, tap **Use for play** on the *Imported* tab, or choose the book under *Menu > Select Opening Book*.

A **`.bin` or `.abk`** book is for play: the app asks whether to install it, saves a copy and plays from it at once. You can keep several and switch between them under *Select Opening Book*.

*Menu > Select Opening Book > Import* does the same. After a PGN or `.db` file it asks whether to use the book for play too, or for **study only**.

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
