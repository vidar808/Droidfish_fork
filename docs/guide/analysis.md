# Analysis

How to see what the engine thinks of a position, go through a game and keep what you find.

***Menu*** means the main menu: tap the left half of the title bar, or swipe in from the left edge.

## Turn analysis on

Tap the **light bulb** below the board. Tap it again to turn analysis off and return to the mode you were in. (*M > Analysis Mode* does the same.)

You do not need to start a game first. The engine analyses whatever is on the board and never moves a piece: you move for both sides. To look at a certain position, set it up with *Menu > Edit Board* or paste it: see [Set up a position](games-and-files.md#set-up-a-position).

**If you only analyse**, stay in a mode without a clock and without computer moves. Tap **M** and choose:

| Mode | Engine | Use it to |
|---|---|---|
| **Analysis Mode** | Analyses all the time | Explore a position with the engine's lines always in view |
| **Edit/re-play Game** | Off until you tap the light bulb | Enter or replay moves in peace, and ask the engine only when you want |

The app starts in the mode you left it in, so you choose once. A new installation is in *Two Players* mode: also no computer moves, but the clocks run.

While analysis is on, the engine works on the position on the board without a time limit and at full strength, whatever strength you set for games. Move back and forward, or play other moves: the analysis follows.

<img src="../images/pawncraft-engine-analysis.png" width="280" alt="Engine analysis of a position, with several lines and arrows on the board">

## Read the analysis

Each line of analysis looks like this:

```
[22] +0.35 e4 e5 Nf3 Nc6 Bb5 …
```

| Part | Meaning |
|---|---|
| `[22]` | The depth: how many half-moves ahead the engine has looked. Deeper is more reliable. |
| `+0.35` | The score, in pawns. Positive is good for White, negative for Black. `m5` means mate in 5 moves; `m-5` means Black mates. `>=` or `<=` in front means the true score is at least or at most this. |
| `e4 e5 …` | The best play for both sides, as the engine sees it. |

To see scores from the point of view of the side to move instead, turn off *Menu > Settings > White-based scores*.

The last line gives the engine's figures: depth (`d`), the move it is looking at (`i`), time in seconds (`t`), positions examined (`n`) and per second (`nps`), how full the memory is (`h`).

The arrows on the board show the same moves. *Menu > Settings > Use Arrows* sets how many are drawn.

## More lines, and other choices

Tap and hold the analysis text for a menu:

| Choice | What it does |
|---|---|
| **Number of Variations** | Show the best 2, 3 or more moves instead of one. Each gets its own line and arrow. |
| **Add Analysis** | Put the engine's line into the game as a variation. |
| **Show whole variations** / **Truncate variations** | Show the engine's lines in full, or only what fits on one line. |
| **Hide statistics** / **Show statistics** | Hide or show the line with the engine's figures. |

## Go through a game

Load the game first: see [Games and files](games-and-files.md).

- The **arrows** go one move back and forward. Tap a move in the move list to jump to it.
- Tap and hold an arrow for more: *Goto Start of Game*, *Goto Start of Variation*, *Goto Previous Variation*, and on the right arrow *Goto End of Variation*, *Goto Next Variation*. With a PGN file open, *Load Previous Game* and *Load Next Game* are there too.
- **Try another move**: just play it. The original move stays, and yours becomes a variation. The arrows on the board show the variations at each point.

Tap and hold the **move list** to work on the game:

| Choice | What it does |
|---|---|
| **Edit Headers** | The players, event, date and result |
| **Edit Comments** | A comment before and after the current move, and a mark such as `!` or `?` |
| **Add opening name** | Fill in the ECO code and the name of the opening |
| **Truncate Game Tree** | Remove the current move and everything after it |
| **Move Variation Up / Down** | Change the order of variations; the first one is the main line |
| **Add Null Move** | Pass the move to the other side, to see what it threatens |

If you never want variations, turn on *Menu > Settings > Discard variations*: a different move then replaces what came after.

## Stronger and faster analysis

- **Memory**: *Menu > Settings > Hash Table*. More helps in long analysis; the app keeps it within what the phone allows.
- **Processor cores**: *Menu > Manage Chess Engines > Set options > Threads*.
- **Heat**: long analysis makes a phone hot. With *Menu > Settings > Pause analysis when hot* (on by default, Android 10 and newer), the app stops analysis when the phone reports that it is overheating, and goes on when it has cooled. It tells you both times.
- **In the background**: if you leave the app while it analyses, the engine keeps working. A notification reminds you.
- **A much stronger engine**: let your computer do the work and use the phone as the board. See [An engine on your computer](engine-on-your-computer.md).

## Endgames

With endgame tablebases installed, the app shows the exact result of every move in positions with few pieces. See [Games and files](games-and-files.md#endgame-tablebases).

The [user manual](../reference/manual.md#8-hints-about-the-current-position) explains every figure and option in detail.
