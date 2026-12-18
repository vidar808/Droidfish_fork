# Accessibility

You can play, go through a game and edit it with the TalkBack screen reader or with a keyboard. The board of [repertoire training](openings.md#repertoire-training) and of *Edit Board* work the same way as the main board.

## With TalkBack

| To… | Do this |
|---|---|
| Hear what is on a square | Move one finger over the board. Each square says its name and its piece, or that it is empty. |
| Select a piece | Double-tap it. The square says "selected". |
| Find where it can go | Explore the board: the squares the piece can move to say "legal destination". |
| Make the move | Double-tap the destination. |
| Promote a pawn | Choose the piece in the dialog that opens, as without TalkBack. |

After a move you hear the piece, where it came from and where it went, and whether it captured, promoted, gave check or mated.

While the computer is thinking you can still explore the board, but not move. With Black at the bottom, squares are announced as they are shown.

With *Menu > Settings > Quick Move Input* turned on, a move is played as soon as the squares you touched allow only one.

## With a keyboard

| To… | Press |
|---|---|
| Reach the board | Tab |
| Move from square to square | The arrow keys |
| Select the piece, then the destination | Enter, Space, or the centre of a D-pad |
| Leave the board for the other controls | Tab |

An outline shows the square the keyboard is on. It is separate from the marks for the selected piece and the last move.

## The move list

| To… | Do this |
|---|---|
| Reach the move list with a keyboard | Tab |
| Go from move to move | The arrow keys; Home and End go to the first and the last move |
| Put that move on the board | Enter or Space. Browsing alone does not change the position. |
| Edit the game at the selected move | Ctrl+E, or *Edit Game* in either menu |
| With TalkBack | Explore the moves and double-tap one to go to it. Double-tap and hold opens *Edit Game*. |

Each move is announced with its number and side, its comments and annotation, and where a variation starts and ends.

## Menus and dialogs

- The top row has three buttons. TalkBack reads them as "White", the time and "Main menu"; the game mode and "Select Game Mode"; "Black", the time and "Game actions".
- On a keyboard, the Menu key opens the main menu. The arrow keys move through it, Enter chooses, and Back closes it.
- *Quick Play* announces the time control and the Elo as you change them.
- *Edit Board* can be used with TalkBack and with a keyboard: the board and the row of pieces to place work like the main board.
- The opening book chooser announces the book that is selected, and can be used with the arrow keys.

## Large text

The main screen, *Quick Play*, the Opening Explorer and repertoire training adapt to the text size set in Android, up to the largest size (200 % from Android 14, 130 % before): buttons fold into one, the clocks move above the board in a low window, and the lists get more room. On Android 5 to 7 a long column title in the Opening Explorer can wrap onto a second line.

## What is not covered yet

Switch access is not tested, and some announcements are in English in every language. The real TalkBack gestures were tested on Android 14 and 16; on older versions the same information is offered to the screen reader, but nobody has checked it by hand. [Issue #3](https://github.com/vidar808/pawncraft/issues/3) tracks this, and reports from people who use these tools are very welcome there.

For developers: [the QA guide](../../qa/README.md) describes the automatic checks and the test with real TalkBack gestures, and [current status](../development/current-status.md) says what was tested on which devices.
