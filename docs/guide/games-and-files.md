# Games and files

How to open, save and share games, set up a position, and install endgame tablebases.

***Menu*** means the main menu: tap the top left corner of the screen (White's clock or name), or swipe in from the left edge.

## Where the app keeps files

Pawncraft keeps everything in a folder called `DroidFish` in its own storage. It needs no storage permission for that. You do not have to find this folder: two commands move files in and out.

| To… | Use |
|---|---|
| Bring files into the app | *Menu > File > Import files…* |
| Write the current game where you want it | *Menu > File > Export game…* |

**Import files…** opens Android's file picker. Choose one or more files, from the phone, an SD card, a cloud drive or Downloads. The app puts each where it belongs:

| File | Used as |
|---|---|
| `.pgn` | Games: open with *Load game from PGN file* |
| `.fen`, `.epd` | Positions: open with *Load position from file* |
| `.bin`, `.abk`, `.ctg` + `.ctb` + `.cto` | [Opening books](openings.md#your-own-book) |
| `.rtbw`, `.rtbz`, Gaviota files | [Endgame tablebases](#endgame-tablebases) |
| `.nnue`, and files without an ending | [Engines](engines.md#add-an-engine) and their networks |

A file with the same name is replaced. Other kinds of files are skipped.

> If you prefer the shared `/sdcard/DroidFish` folder of earlier versions, for a file manager or USB, choose *Menu > File > Use shared DroidFish folder…* and allow access to all files. The Google Play version does not offer this.

## Open a game

*Menu > File > Load game from PGN file*: choose the file, then the game.

- The **search field** above the list of games filters it as you type.
- Tap and hold a game to **delete** it from the file. The menu of that screen has *Delete File*.
- The **folder button** below the board opens the last file again, at its list of games.
- With a PGN file open, tap and hold the arrows below the board for *Load Next Game* and *Load Previous Game*.

Other ways to get a game onto the board:

- **From the clipboard**: tap and hold the board, then *Clipboard > Paste from Clipboard*. The app recognises a game (PGN) and a position (FEN).
- **From another app**: share or open a PGN file there and choose Pawncraft.

## Save a game

*Menu > File > Save game to PGN file*: choose a file. In a file that already has games, tap one of them to say where yours goes: **Before Selected**, **After Selected** or **Replace Selected**. Tap and hold a game there to delete it from the file.

To get games out of the app:

- *Menu > File > Export game…* writes the game on the board, with variations and comments, to a new file in a place you choose.
- *Menu > File > Export PGN file…* copies one of the app's PGN files, with all its games, to a place you choose.

Both write a new file and never overwrite an existing one.

**Saved for you**: whenever a game is about to be thrown away, for example by *New Game*, the app keeps it. *Menu > File > Load deleted game* lists the last 20.

Before saving, you may want to fill in the players and the result: *Menu > Edit Game > Edit Headers*, or tap and hold the move list. See [Analysis](analysis.md#go-through-a-game) for comments and variations.

## Share

Tap and hold the board:

| Choice | Sends |
|---|---|
| **Share Game** | The game as a PGN file, for another chess app |
| **Share as Text** | The game as text, for a message or an e-mail |
| **Share as Image** | A picture of the position |
| **Clipboard** | *Copy Game to Clipboard*, *Copy Position to Clipboard* |

## Set up a position

*Menu > Edit Board* opens the board editor.

- Pick a piece beside the board, then tap squares to place it. Tap the same square again for the other colour, and once more to clear it.
- With nothing picked, move pieces by tapping the square they are on and then the square they go to.
- The editor's own menu (left edge) sets the side to move, the castling rights, the en passant square and the move counters. It can also clear the board or restore the starting position.
- **OK** puts the position on the main board as a new game. The app refuses positions that are not legal, because engines cannot handle them.

To load a position from a file instead, use *Menu > File > Load position from file* (FEN or EPD). To paste one, use the clipboard as above.

## Endgame tablebases

Tablebases hold the exact result of every position with few pieces. With them the app can show, and the engine can play, perfect endgames.

1. Download the files on the phone: Syzygy (`.rtbw`, and `.rtbz` if you want) or Gaviota (`.gtb.cp4`). Tablebases with up to 5 pieces are a sensible size for a phone.
2. Import them with *Menu > File > Import files…*.
3. Check *Menu > Settings > Endgame Tablebases*.

| Setting | Effect |
|---|---|
| **Show Hints** | Tap a piece to see the result of each of its moves on the squares |
| **Edit Board Hints** | The same in the board editor, for other squares the piece could stand on |
| **Probe at Root** | Before the engine thinks, remove the moves the tablebases show to be worse |
| **Engine Probing** | Let the engine look positions up itself, if it can |

A hint such as `+12` means a win in 12 moves, `-12` a loss, `0` a draw. Syzygy files give `W`, `L` or `0`, with the number of moves to the next capture or pawn move where available.

For a [network engine](engine-on-your-computer.md), the tablebases have to be on that computer. Enter their folders there under *GTB Network Directory* and *Syzygy Network Directory* in the same settings.

## How games are read and written

*Menu > Settings > PGN Settings* decides whether variations, comments and move marks are shown, imported and exported. Files are read as UTF-8 text.

More detail: [user manual, saving and loading](../reference/manual.md#10-saving-and-loading-games-and-positions).
