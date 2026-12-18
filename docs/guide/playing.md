# Playing

How to start a game, choose an opponent and set its strength, style and clock.

***Menu*** means the main menu: tap the top left corner of the screen (White's clock or name), or swipe in from the left edge.

## Quick Play

The fastest way to a game against the computer. Tap **Quick Play** below the board.

| Setting | Choices |
|---|---|
| **Time** (the list at the top) | 1 min (Bullet), 3 min or 5 min (Blitz), 10 min or 15+10 (Rapid), 30 min (Classical), or the time control from Settings |
| **White** or **Black** | The side you play |
| **Elo** (the slider) | The engine's strength, within the range the selected engine offers |

**Start Game** begins a new game with these settings. Quick Play uses the engine that is selected at that moment; to change it, see [Choose your opponent](#choose-your-opponent).

## Game modes

Tap the mode name in the middle of the top row to choose a mode. Besides *Quick Play*, the list offers:

| Mode | What happens |
|---|---|
| **Play White**, **Play Black** | You play the computer, with clocks. |
| **Two Players** | You move the pieces for both sides, with clocks: two people at one phone, or entering moves yourself. The computer does not move. A new installation starts in this mode. |
| **Computer vs Computer** | The engine plays both sides. |
| **Analysis Mode** | The engine analyses the position on the board all the time. See [Analysis](analysis.md). |
| **Edit/re-play Game** | No clocks and no computer moves: for going through a game, entering moves, and analysis when you ask for it. |

Changing the mode keeps the game on the board. *Menu > New Game* starts a new one: the dialog offers the mode you are in, *Two Players*, *Play White* and *Play Black*, and shows the clock the game will use.

## Choose your opponent

*Menu > Manage Chess Engines > Select Engine*

| Engine | Strength | Choose it when |
|---|---|---|
| **Stockfish 19** | 1320 to 3190 Elo | You want the strongest play and the most reliable analysis. |
| **Rodent IV** | 800 to 2800 Elo | You want a weaker opponent, or one with a [playing style](#playing-styles-rodent-iv). |
| **Patricia 5.1** | Full strength, or a level from 1 to 21 | You want an opponent that attacks and sacrifices. |

While you play, the line below the clocks shows the engine and, after the colon, the strength it plays at. [Engines](engines.md) describes them in more detail and explains how to add others.

### Strength

*Menu > Set Engine Strength*: turn on **Limit Strength** and choose the Elo. Quick Play sets the same value.

- The limit applies to games only. In analysis the engine always uses its full strength.
- A change takes effect with the engine's next move.
- Patricia has no Elo setting, so this dialog and Quick Play leave her at full strength. To weaken her, set **Skill_Level** (1 to 21) under *Menu > Manage Chess Engines > Set options*.

### Playing styles (Rodent IV)

Rodent IV can imitate a style: a defender, a wild attacker, or a famous player such as Morphy, Tal or Petrosian.

1. Select Rodent IV as the engine.
2. Open *Menu > Manage Chess Engines > Set options*.
3. Choose a style under **Personality**, and tap **OK**.

<img src="../images/guide-rodent-styles.png" width="720" alt="The list of Rodent's playing styles, a chosen style, and the Personality Guide">

- The **ⓘ** button next to the list describes the styles.
- **---** means no style: Rodent's normal play.
- **PersonalityB** is for *Computer vs Computer*: a second style, for the black side. Leave it at **---** otherwise.
- The style stays until you change it. Strength and style are separate settings, so you can combine a low Elo with Tal's style.

### A sharper Patricia

**XtremeEAS** in *Menu > Manage Chess Engines > Set options* makes Patricia sacrifice even more readily, at the price of about 70 Elo.

## The clock

Quick Play sets the clock for you. For other time controls, use *Menu > Settings > Time Control*:

| Setting | Meaning |
|---|---|
| **Moves** | The number of moves between time controls |
| **Time** | The thinking time for those moves |
| **Increment** | Time added after every move |

A change takes effect with the next new game. The app does not end the game when a clock runs out: it is up to you to decide what a flag means.

## During the game

| To… | Do this |
|---|---|
| Take back a move | Left arrow. Against the computer it goes back to your own last move. |
| Make the computer move now | Right menu > *Force Computer Move* |
| Resign | Right menu > *Resign game* |
| Offer, accept or claim a draw | Right menu > *Claim/Offer/Accept Draw* |
| Turn the board | The button with the two round arrows |
| See which moves the opening book knows | The book button (on by default); see [Openings](openings.md) |
| See what the computer is thinking | *Menu > Settings > Show Computer Thinking* |

The right menu opens when you tap the top right corner of the screen (Black's clock or name), or swipe in from the right edge. It also has *Edit Game*.

**Draws.** A threefold repetition or the 50-move rule does not end the game by itself: as in tournament chess, a player has to claim the draw. Choose *Claim/Offer/Accept Draw* when the position allows a claim, or when the other side has just offered a draw, and the game ends as a draw. Otherwise make your move: the offer goes with it. The computer never offers a draw, but it can accept yours and claim one.

## Make it yours

All under *Menu > Settings*:

- **Pondering**: the engine also thinks during your time.
- **Quick Move Input**: touch the two squares in any order; the move is played as soon as it is clear.
- **Move sound**, **Speak moves**, **Enable Vibration**: how the computer's move is announced.
- **Blindfold mode**: play without seeing the pieces.
- **Player Name**: your name in saved games.
- **Flip Board: Auto**: the board turns to the side to move after every move, for two players at one phone.
- Colours and pieces: *Menu > Set Color Theme*, and *Settings > Appearance*.

The [settings reference](../reference/settings.md) lists every setting.
