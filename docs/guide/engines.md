# Engines

A chess engine is the program that calculates moves. Pawncraft comes with three and can use others. This page helps you choose one, change its options and add more.

***Menu*** means the main menu: tap the top left corner of the screen (White's clock or name), or swipe in from the left edge.

## Choose an engine

*Menu > Manage Chess Engines > Select Engine*

The engine you select plays your games and does the analysis. While you play the computer or analyse, its name is shown below the top row of the screen.

| Engine | What it is | Strength in games | Use it for |
|---|---|---|---|
| **Stockfish 19** | One of the strongest chess engines in the world, with a neural network | 1320 to 3190 Elo | Analysis, and games at any level from 1320 up |
| **Rodent IV** | An engine with adjustable playing styles | 800 to 2800 Elo | Beginners and improvers, and games against a [style](playing.md#playing-styles-rodent-iv): attackers, defenders, famous players |
| **Patricia 5.1** | An engine tuned for attack, with neural networks | Full strength, or a level from 1 to 21 in its options | Sharp, sacrificial games |

Engines you add appear in the same list, and so do the engines of a [server on your computer](engine-on-your-computer.md).

If the selected engine is no longer there, the app goes back to Stockfish.

## Engine options

*Menu > Manage Chess Engines > Set options* shows the options of the selected engine. Each engine has its own.

- **OK** applies your changes. They are kept for the next time you use this engine.
- **Reset**, then **OK**, restores the engine's defaults.

Options you are likely to use:

| Engine | Option | What it does |
|---|---|---|
| All | **Threads** | How many processor cores the engine uses. More is stronger and uses more battery. |
| Rodent IV | **Personality** | The [playing style](playing.md#playing-styles-rodent-iv). The **ⓘ** button describes the styles. |
| Rodent IV | **PersonalityB** | A second style for Black in *Computer vs Computer* |
| Rodent IV | **UseBook** | Whether Rodent uses its own small opening book |
| Patricia | **Skill_Level** | Patricia's strength, from 1 (weakest) to 21 (full strength). She has no Elo setting. |
| Patricia | **XtremeEAS** | Even more sacrifices, for about 70 Elo |

Three things are not in this list because the app sets them for you:

| Setting | Where |
|---|---|
| Strength (Stockfish, Rodent IV) | *Menu > Set Engine Strength*, or [Quick Play](playing.md#quick-play) |
| Memory (hash) | *Menu > Settings > Hash Table* |
| Number of lines in analysis | Tap and hold the analysis text: *Number of Variations* |

## Add an engine

There are three ways. The first is the one most people want.

| Way | Good for | How |
|---|---|---|
| **An engine on your computer** | Much stronger and faster analysis than a phone can do, and any engine that runs on a PC | [An engine on your computer](engine-on-your-computer.md) |
| **An engine app** | Other Android engines | Install an app that offers its engine to chess apps (the *Open Exchange* format). Its engine then appears under *Select Engine*. |
| **An engine file** | Android 9 and older | Import a UCI engine built for Android with *Menu > File > Import files…*, then choose it under *Select Engine*. |

Android 10 and newer do not let an app run a program that was copied into it, so engine files only work on older versions of Android. On a newer phone, use an engine app or your computer.

## How the engines compare

Stockfish at full strength is far stronger than any human, and stronger than the other two. Rodent IV and Patricia are for the kind of game you want, not for the best move.

The strength numbers are the engines' own Elo scales. They are a good guide within one engine, and only a rough one between engines. The project measures the bundled engines against each other; see [engine strength research](../../research/README.md).

More detail: [user manual, UCI engines](../reference/manual.md#12-uci-engines).
