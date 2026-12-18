# Getting started

This page takes you from installing Pawncraft to your first analysis or your first game.

## Install

1. On your phone, open the [latest release](https://github.com/vidar808/pawncraft/releases/latest).
2. Download the `arm64-v8a` APK. If you are not sure which file your phone needs, take the `universal` one.
3. Open the downloaded file. Android asks once whether it may install apps from this source: allow it.

Pawncraft needs Android 5.0 or newer. It works without an internet connection and without an account.

## The first start

- On Android 13 and newer, the app asks whether it may send notifications. It uses them for one thing: to warn you when an engine keeps working after you have left the app. You can say no.
- A welcome tip tells you how to analyse, how to play the computer and where the menu is. Tap **Got it**.

## The screen

<img src="../images/guide-main-screen.png" width="320" alt="The main screen of Pawncraft, with five numbered parts">

| | Part | What it does |
|---|---|---|
| 1 | **Top row** | Three buttons. Left: White's clock (■), which opens the **main menu**. Middle: the **game mode**, here *Two Players*; tap it to choose another. Right: Black's clock (□), which opens the **game actions**: edit the game, resign, force the computer to move, draw. When you play the computer, a line below shows the engine and its strength. Without a clock, the two corners show the players' names. |
| 2 | **Board** | Tap a piece, then the square it goes to. You can also drag the piece. Tap and hold the board for the clipboard, files and sharing. |
| 3 | **Turn and buttons** | Whose turn it is. Below, from left to right: **Quick Play**, open the last file, analysis on/off (the light bulb), book hints on/off, turn the board, one move back, one move forward. Tap and hold an icon for more actions. On a narrow screen the three icons after *Quick Play* fold into one **…** button. |
| 4 | **Moves** | The moves played so far. Tap a move to go to it. Tap and hold to edit the game: comments, headers, variations. |
| 5 | **Information** | A link to the Opening Explorer, the name of the opening, the moves the opening book knows here and how they score, and the engine's analysis when it is on. |

You can also open the two menus by swiping in from the left or the right edge of the screen.

In the rest of this guide, ***Menu > Settings*** means: open the main menu (top left corner) and choose *Settings*.

## Analyse or play

What the app does when you move a piece depends on the **game mode**. Its name is in the middle of the top row: tap it to choose another. A new installation is in *Two Players* mode: you move the pieces for both sides, and the computer makes no move of its own. From there, go the way you want.

### Analyse a position

1. Get the position on the board: play the moves, set it up with *Menu > Edit Board*, or open a game from a file. See [Set up a position](games-and-files.md#set-up-a-position).
2. Tap the **light bulb** below the board. The engine shows its score and its best lines. It does not move a piece: you stay in control of both sides.
3. Tap the light bulb again to turn the engine off.

If you use the app only for analysis, tap the mode name at the top and choose **Analysis Mode** (the engine analyses all the time) or **Edit/re-play Game** (no engine until you tap the light bulb). In both, no clock runs and the computer never moves. The app starts in the mode you left it in. More in [Analysis](analysis.md).

### Play the computer

1. Tap **Quick Play** below the board.
2. Pick a time control, choose your colour and set the engine's strength with the slider.
3. Tap **Start Game** and make your move.

<img src="../images/guide-start-a-game.png" width="720" alt="The main menu, the game modes and the Quick Play dialog">

The strength is an Elo rating. Stockfish goes from 1320 to 3190. If its lowest level is too strong for you, switch to Rodent IV, which goes down to 800: see [Playing](playing.md#choose-your-opponent).

During the game:

- **Take back a move** with the left arrow. The right arrow replays it.
- **Resign or offer a draw** in the right menu (top right corner).
- **Start again** with *Menu > New Game*.

## Where to go next

| You want to… | Read |
|---|---|
| Change the opponent, its strength or its style | [Playing](playing.md) |
| Find out where you went wrong | [Analysis](analysis.md) |
| Learn openings | [Openings](openings.md) |
| Open a PGN file or save your game | [Games and files](games-and-files.md) |
| Play against the engine on your computer | [An engine on your computer](engine-on-your-computer.md) |

The app has many more settings than this guide describes: board colours, piece sets, sounds, spoken moves, text size and more. They are all under *Menu > Settings* and *Menu > Set Color Theme*, and the [settings reference](../reference/settings.md) lists them.
