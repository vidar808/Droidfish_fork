# Problems and answers

***Menu*** means the main menu: tap the top left corner of the screen (White's clock or name), or swipe in from the left edge.

## Playing

| Problem | Answer |
|---|---|
| **The computer does not answer my move.** | The app is in a mode where you move both sides: *Two Players* (the mode of a new installation), *Edit/re-play Game* or *Analysis Mode*. To play the computer, tap *Quick Play* below the board, or tap the mode name at the top and choose *Play White* or *Play Black*. |
| **The computer moves, but I only want to analyse.** | Tap the mode name at the top of the screen and choose *Analysis Mode* or *Edit/re-play Game*. The computer then never moves, and the app stays in that mode. See [Analysis](analysis.md). |
| **The computer is too strong.** | *Menu > Set Engine Strength*: turn on *Limit Strength* and lower the Elo. Stockfish stops at 1320. For less, select Rodent IV (*Menu > Manage Chess Engines > Select Engine*), which goes down to 800. |
| **The strength setting does nothing for Patricia.** | Patricia has no Elo setting. Use *Skill_Level* (1 to 21) under *Menu > Manage Chess Engines > Set options*. |
| **A clock reached zero and the game went on.** | The app shows the clocks but leaves the consequence to you. |
| **The position was repeated three times and the game went on.** | A draw has to be claimed, as in tournament chess: right menu > *Claim/Offer/Accept Draw*. |
| **I lost my game by starting a new one.** | *Menu > File > Load deleted game* has the last 20 games. |
| **The board is the wrong way round.** | Tap the button with the two round arrows. For two players at one phone, *Menu > Settings > Flip Board: Auto* turns the board to the side to move after every move. |

## Analysis

| Problem | Answer |
|---|---|
| **I see no analysis.** | Tap the light bulb below the board. To see the engine's thinking during a game, turn on *Menu > Settings > Show Computer Thinking*. |
| **The score has the wrong sign.** | By default a positive score is good for White, whoever is to move. Turn off *Menu > Settings > White-based scores* to see it from the side to move. |
| **"Analysis paused: the device is too hot".** | The app stopped the engine to let the phone cool and goes on by itself. To turn this off: *Menu > Settings > Pause analysis when hot*. |
| **The phone gets hot, or the battery drains.** | Analysis uses the processor fully for as long as it is on. Turn it off with the light bulb when you are done, and use fewer *Threads* (*Menu > Manage Chess Engines > Set options*). |
| **A notification says the engine is using the processor.** | You left the app while it was analysing. Open it and turn analysis off. |
| **I want deeper analysis.** | Give the engine time, more *Threads* and a larger *Hash Table*. For a real step up, use [an engine on your computer](engine-on-your-computer.md). |

## Openings

| Problem | Answer |
|---|---|
| **The computer plays the same opening every time.** | Raise *Menu > Settings > Opening Book Settings > Book Randomization*. |
| **The computer does not play from my book.** | Importing a book does not select it. Tap *Use for play* on the *Imported* tab of the Opening Explorer, or choose the book under *Menu > Select Opening Book*. |
| **The computer leaves my book and plays other book moves.** | Where your book has no move, the bundled book steps in. Turn on *Opening Book Settings > Use only the selected book* to stop that. |
| **The Masters, Lichess or Player tab asks for a token.** | These come from lichess.org and need a personal API token: see [Openings](openings.md#the-opening-explorer). The *Local* tab works without. |
| **"No imported repertoire".** | Repertoire training needs your lines as a PGN file: see [Openings](openings.md#repertoire-training). |
| **My CTG book does not appear.** | A CTG book is three files (`.ctg`, `.ctb`, `.cto`). Import all three together. |

## Files

| Problem | Answer |
|---|---|
| **The app does not show my PGN files.** | It only sees its own folder. Bring files in with *Menu > File > Import files…*. |
| **I want my game outside the app.** | *Menu > File > Export game…*, or tap and hold the board and choose *Share Game*. *Export PGN file…* copies a whole file of games. |
| **Letters with accents look wrong.** | The file is not UTF-8. Save it as UTF-8 in the program it came from. |
| **An engine I imported does not start.** | Android 10 and newer do not let apps run programs that were copied into them. Use an engine app or [an engine on your computer](engine-on-your-computer.md). |

## An engine on your computer

| Problem | Answer |
|---|---|
| **The app cannot connect.** | Run *Test Connection* (in the message on the board: **Test**). It tries every route and says what is wrong. On the computer, `python3 chess.py doctor` does the same from the other side. |
| **It works at home but not elsewhere.** | That is the default: nothing is open to the internet. Install Tailscale on both devices: see [Play away from home](engine-on-your-computer.md#4-play-away-from-home). |
| **"This is not the server this device was paired with".** | The server's certificate has changed. If you set the server up again, pair again. If you did not, do not use this connection. |
| **The code is not accepted.** | A code works once, for 10 minutes, and allows 5 tries. Show a new one on the computer. |
| **I cannot set more threads or a larger hash table.** | The server limits both, so that one device cannot stall the computer: threads to its number of CPUs, hash to 1024 MB. The owner of the server can raise `max_threads` and `max_hash_mb`: see the server's [configuration](../../chess-uci-server/docs/configuration.md#limits-on-engine-resources). |

The server's [troubleshooting page](../../chess-uci-server/docs/troubleshooting.md) covers more.

## The app

| Problem | Answer |
|---|---|
| **I want another language.** | *Menu > Settings > Language*. The texts of newer features are in English in every language for now. |
| **The buttons are too small.** | *Menu > Settings > Large Buttons*, and *Text Size* for the moves and the analysis. |
| **With the phone held sideways, I want the buttons on the left.** | *Menu > Settings > Left-handed mode*. |

## Still stuck?

Search or open an issue at [github.com/vidar808/pawncraft/issues](https://github.com/vidar808/pawncraft/issues). Please say which phone and which version of Android you have, and what you did before the problem appeared.
