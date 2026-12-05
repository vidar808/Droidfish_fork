# Using the accessible play board

With TalkBack enabled, explore the board with one finger. Each square announces its coordinate and piece, or that it is empty. Double-tap a piece to select it, then explore its legal destinations and double-tap the destination. The usual move rules, turn restrictions and promotion chooser apply. The existing one-touch setting can immediately make a uniquely identified move.

The selected square announces “selected”; available target squares announce “legal destination”. Move feedback includes the moving piece, origin and destination, capture, promotion, check and checkmate as applicable. During an engine turn, square labels remain available while move actions are disabled. Both White-at-bottom and Black-at-bottom layouts use the displayed square positions.

With a keyboard, Tab to the board and use the arrow keys to move focus between displayed squares. Enter, the D-pad center key or Space activates the focused square. Select the source and destination as with touch. A focus outline identifies the current keyboard square; it is separate from the selected piece and last-move highlight. Tab can leave the board for other controls.

These semantics apply to the main play board. Whole-application navigation, editor/explorer boards, different switch services, large fonts, themes and translations have separate acceptance work in [issue #3](https://github.com/vidar808/Droidfish_fork/issues/3). English fallback strings are supplied for new board announcements.

See [the QA guide](../qa/README.md) for the automated square/keyboard checks and actual TalkBack gesture test, and [current status](current-status.md) for the tested source and environment.
