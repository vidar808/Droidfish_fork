# Accessibility

You can play on the main board with the TalkBack screen reader or with a keyboard. The board of [repertoire training](openings.md#repertoire-training) works the same way.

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

## What is not covered yet

The above applies to the main board and the repertoire trainer. The board editor, the opening explorer, the menus as a whole, switch access, very large fonts and translations of the new announcements (they are in English) are still to be done. [Issue #3](https://github.com/vidar808/pawncraft/issues/3) tracks this, and reports from people who use these tools are very welcome there.

For developers: [the QA guide](../../qa/README.md) describes the automatic checks and the test with real TalkBack gestures, and [current status](../development/current-status.md) says what was tested on which devices.
