/*
    DroidFish - An Android chess program.
    Copyright (C) 2012  Peter Österlund, peterosterlund2@gmail.com

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package org.petero.droidfish;

import java.util.ArrayList;
import java.util.List;

import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.view.ChessBoard;
import org.petero.droidfish.view.MoveListView;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.AttributeSet;
import android.util.Pair;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

/** Chess board widget suitable for play mode. */
public class ChessBoardPlay extends ChessBoard {
    private PGNOptions pgnOptions = null;
    boolean oneTouchMoves;
    private final BoardAccessibility accessibility;
    private final Paint keyboardFocusPaint = new Paint();
    private SquareActivationListener squareActivationListener;
    private boolean accessibilityUpdatePending;

    interface SquareActivationListener {
        boolean activate(int square);
        boolean canActivate();
    }

    public ChessBoardPlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        oneTouchMoves = false;
        accessibility = new BoardAccessibility();
        ViewCompat.setAccessibilityDelegate(this, accessibility);
        setFocusableInTouchMode(true);
        keyboardFocusPaint.setStyle(Paint.Style.STROKE);
        keyboardFocusPaint.setColor(Color.CYAN);
    }

    void setSquareActivationListener(SquareActivationListener listener) {
        squareActivationListener = listener;
        accessibility.invalidateRoot();
    }

    @Override protected void onBoardStateChanged() {
        // The base constructor can call this before the helper exists.
        if (accessibility != null && !accessibilityUpdatePending) {
            accessibilityUpdatePending = true;
            post(() -> {
                accessibilityUpdatePending = false;
                accessibility.invalidateRoot();
            });
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (getId() != R.id.chessboard || !(getParent() instanceof View)
                || MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED)
            return;
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            // Squarer windows need room beside the board for four targets and Quick Play.
            int panel = getResources().getDimensionPixelSize(R.dimen.play_panel_width);
            int width = MeasureSpec.getSize(widthSpec);
            int available = Math.max(width / 3, width - panel);
            setMeasuredDimension(Math.min(getMeasuredWidth(), available), getMeasuredHeight());
            return;
        }
        // The title has already been measured. Reserve the controls and a line each for
        // moves and thinking. Allow a second status line so thinking does not shift the board.
        View parent = (View)getParent();
        View toolbar = parent.findViewById(R.id.buttons);
        TextView status = parent.findViewById(R.id.status);
        MoveListView moves = parent.findViewById(R.id.moveList);
        if (toolbar == null || status == null || moves == null)
            return;
        int wrap = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        toolbar.measure(widthSpec, wrap);
        status.measure(widthSpec, wrap);
        int statusHeight = Math.max(status.getMeasuredHeight(), 2 * status.getLineHeight()
                + status.getCompoundPaddingTop() + status.getCompoundPaddingBottom());
        int available = MeasureSpec.getSize(heightSpec) - toolbar.getMeasuredHeight()
                - statusHeight - 2 * moves.getLineHeight();
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), Math.max(0, Math.min(getMeasuredHeight(), available)));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        sqSize = Math.min(w, h) / 8;
        computeOrigin(w, h);
        onBoardStateChanged();
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_SPACE && event.hasNoModifiers()) {
            int square = accessibility.getKeyboardFocusedVirtualViewId();
            if (square >= 0) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                    return activateAccessibleSquare(square);
                return true;
            }
        }
        return accessibility.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }

    @Override protected void onFocusChanged(boolean gainFocus, int direction, Rect previous) {
        super.onFocusChanged(gainFocus, direction, previous);
        if (accessibility != null)
            accessibility.onFocusChanged(gainFocus, direction, previous);
    }

    private boolean activateAccessibleSquare(int square) {
        if (!canActivateSquares() ||
                !squareActivationListener.activate(square))
            return false;
        onBoardStateChanged();
        accessibility.sendEventForVirtualView(square, AccessibilityEvent.TYPE_VIEW_CLICKED);
        if (userSelectedSquare && selectedSquare >= 0)
            announceForAccessibility(accessibility.description(selectedSquare));
        return true;
    }

    private boolean canActivateSquares() {
        return isEnabled() && squareActivationListener != null && squareActivationListener.canActivate();
    }

    /** Results go to the user's accessibility service, including captures and mate. */
    void announceMove(Position before, Move move) {
        AccessibilityManager manager = (AccessibilityManager)getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager == null || !manager.isEnabled() || move == null || move.from == move.to)
            return;
        String result = getContext().getString(R.string.board_move,
                pieceDescription(before.getPiece(move.from)),
                TextIO.squareToString(move.from), TextIO.squareToString(move.to));
        boolean capture = before.getPiece(move.to) != Piece.EMPTY ||
                (Piece.makeWhite(before.getPiece(move.from)) == Piece.WPAWN &&
                        Position.getX(move.from) != Position.getX(move.to));
        if (capture)
            result += ", " + getContext().getString(R.string.board_capture);
        if (move.promoteTo != Piece.EMPTY)
            result += ", " + getContext().getString(R.string.board_promotion,
                    pieceDescription(move.promoteTo));
        String san = TextIO.moveToString(before, move, false, false);
        if (san.endsWith("#"))
            result += ", " + getContext().getString(R.string.board_checkmate);
        else if (san.endsWith("+"))
            result += ", " + getContext().getString(R.string.board_check);
        announceForAccessibility(result);
    }

    /** Stable logical square IDs; screen bounds and traversal follow the displayed board. */
    private final class BoardAccessibility extends ExploreByTouchHelper {
        private long cachedPosition;
        private int cachedSelection = -2;
        private long legalDestinations;

        BoardAccessibility() { super(ChessBoardPlay.this); }

        @Override protected int getVirtualViewAt(float x, float y) {
            if (sqSize <= 0)
                return INVALID_ID;
            XYCoord xy = pixToSq((int)x, (int)y);
            return xy.x >= 0 && xy.x < 8 && xy.y >= 0 && xy.y < 8
                    ? Position.getSquare(xy.x, xy.y) : INVALID_ID;
        }

        @Override protected void getVisibleVirtualViews(List<Integer> ids) {
            if (sqSize <= 0)
                return;
            for (int row = 0; row < 8; row++)
                for (int col = 0; col < 8; col++)
                    ids.add(Position.getSquare(flipped ? 7 - col : col,
                            flipped ? row : 7 - row));
        }

        private long destinations() {
            int selection = userSelectedSquare ? selectedSquare : -1;
            long hash = pos.zobristHash();
            if (selection != cachedSelection || hash != cachedPosition) {
                cachedPosition = hash;
                cachedSelection = selection;
                legalDestinations = 0;
                if (selection >= 0)
                    for (Move m : new MoveGen().legalMoves(pos))
                        if (m.from == selection)
                            legalDestinations |= 1L << m.to;
            }
            return legalDestinations;
        }

        String description(int square) {
            String result = TextIO.squareToString(square) + ", " + pieceDescription(pos.getPiece(square));
            if (userSelectedSquare && selectedSquare == square)
                result += ", " + getContext().getString(R.string.board_selected);
            if ((destinations() & (1L << square)) != 0)
                result += ", " + getContext().getString(R.string.board_legal_destination);
            return result;
        }

        @Override protected void onPopulateNodeForVirtualView(int id, AccessibilityNodeInfoCompat node) {
            node.setContentDescription(description(id));
            node.setClassName("android.widget.Button");
            node.setSelected(userSelectedSquare && selectedSquare == id);
            boolean active = canActivateSquares();
            node.setClickable(active);
            node.setEnabled(active);
            if (active)
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
            XYCoord p = sqToPix(Position.getX(id), Position.getY(id));
            node.setBoundsInParent(new Rect(p.x, p.y, p.x + sqSize, p.y + sqSize));
        }

        @Override protected boolean onPerformActionForVirtualView(int id, int action, Bundle args) {
            return id >= 0 && id < 64 && action == AccessibilityNodeInfoCompat.ACTION_CLICK &&
                    activateAccessibleSquare(id);
        }

        @Override protected void onVirtualViewKeyboardFocusChanged(int id, boolean focused) {
            invalidate();
        }
    }

    public void setPgnOptions(PGNOptions pgnOptions) {
        this.pgnOptions = pgnOptions;
    }

    @Override
    protected XYCoord sqToPix(int x, int y) {
        int xPix = x0 + sqSize * (flipped ? 7 - x : x);
        int yPix = y0 + sqSize * (flipped ? y : 7 - y);
        return new XYCoord(xPix, yPix);
    }

    @Override
    protected XYCoord pixToSq(int xCrd, int yCrd) {
        int x = (int)Math.floor((xCrd - x0) / (double)sqSize); if (flipped) x = 7 - x;
        int y = (int)Math.floor((yCrd - y0) / (double)sqSize); if (!flipped) y = 7 - y;
        return new XYCoord(x, y);
    }

    @Override
    protected int getWidth(int sqSize) { return sqSize * 8; }
    @Override
    protected int getHeight(int sqSize) { return sqSize * 8; }
    @Override
    protected int getSqSizeW(int width) { return (width) / 8; }
    @Override
    protected int getSqSizeH(int height) { return (height) / 8; }
    @Override
    protected int getMaxHeightPercentage() { return 75; }
    @Override
    protected int getMaxWidthPercentage() { return 65; }

    @Override
    protected void computeOrigin(int width, int height) {
        x0 = (width - sqSize * 8) / 2;
        Configuration config = getResources().getConfiguration();
        boolean landScape = (config.orientation == Configuration.ORIENTATION_LANDSCAPE);
        y0 = landScape ? 0 : (height - sqSize * 8) / 2;
    }
    @Override
    protected int getXFromSq(int sq) { return Position.getX(sq); }
    @Override
    protected int getYFromSq(int sq) { return Position.getY(sq); }

    @Override
    protected int getSquare(int x, int y) { return Position.getSquare(x, y); }

    @Override
    protected void drawExtraSquares(Canvas canvas) {
        int square = accessibility.getKeyboardFocusedVirtualViewId();
        if (isFocused() && !isInTouchMode() && square >= 0) {
            XYCoord p = sqToPix(Position.getX(square), Position.getY(square));
            float inset = Math.max(2, sqSize / 24f);
            keyboardFocusPaint.setStrokeWidth(inset);
            canvas.drawRect(p.x + inset, p.y + inset, p.x + sqSize - inset,
                    p.y + sqSize - inset, keyboardFocusPaint);
        }
    }

    public Move mousePressed(int sq) {
        if (sq < 0)
            return null;
        if ((selectedSquare != -1) && !userSelectedSquare)
            setSelection(-1); // Remove selection of opponents last moving piece

        if (!oneTouchMoves) {
            int p = pos.getPiece(sq);
            if (selectedSquare != -1) {
                if (sq == selectedSquare) {
                    if (toggleSelection)
                        setSelection(-1);
                    return null;
                }
                if (!myColor(p)) {
                    Move m = new Move(selectedSquare, sq, Piece.EMPTY);
                    setSelection(highlightLastMove ? sq : -1);
                    userSelectedSquare = false;
                    return m;
                } else
                    setSelection(sq);
            } else {
                if (myColor(p))
                    setSelection(sq);
            }
        } else {
            int prevSq = userSelectedSquare ? selectedSquare : -1;
            if (prevSq == sq) {
                if (toggleSelection)
                    setSelection(-1);
                return null;
            }
            ArrayList<Move> moves = new MoveGen().legalMoves(pos);
            Move matchingMove = null;
            if (prevSq >= 0)
                matchingMove = matchingMove(prevSq, sq, moves).first;
            boolean anyMatch = false;
            if  (matchingMove == null) {
                Pair<Move, Boolean> match = matchingMove(-1, sq, moves);
                matchingMove = match.first;
                anyMatch = match.second;
            }
            if (matchingMove != null) {
                setSelection(highlightLastMove ? matchingMove.to : -1);
                userSelectedSquare = false;
                return matchingMove;
            }
            if (!anyMatch) {
                int p = pos.getPiece(sq);
                if (myColor(p)) {
                    String msg = getContext().getString(R.string.piece_can_not_be_moved);
                    int pieceType = (pgnOptions == null) ? PGNOptions.PT_LOCAL
                                                         : pgnOptions.view.pieceType;
                    msg += ": " + PieceFontInfo.pieceAndSquareToString(pieceType, p, sq);
                    DroidFishApp.toast(msg, Toast.LENGTH_SHORT);
                }
            }
            setSelection(anyMatch ? sq : -1);
        }
        return null;
    }

    /**
     * Determine if there is a unique legal move corresponding to one or two selected squares.
     * @param sq1   First square, or -1.
     * @param sq2   Second square.
     * @param moves List of legal moves.
     * @return      Matching move if unique.
     *              Boolean indicating if there was at least one match.
     */
    private Pair<Move, Boolean> matchingMove(int sq1, int sq2, ArrayList<Move> moves) {
        Move matchingMove = null;
        boolean anyMatch = false;
        for (Move m : moves) {
            boolean match;
            if (sq1 == -1)
                match = (m.from == sq2) || (m.to == sq2);
            else
                match = (m.from == sq1) && (m.to == sq2) ||
                        (m.from == sq2) && (m.to == sq1);
            if (match) {
                if (matchingMove == null) {
                    matchingMove = m;
                    anyMatch = true;
                } else {
                    if ((matchingMove.from == m.from) &&
                        (matchingMove.to == m.to)) {
                        matchingMove.promoteTo = Piece.EMPTY;
                    } else {
                        matchingMove = null;
                        break;
                    }
                }
            }
        }
        return new Pair<>(matchingMove, anyMatch);
    }
}
