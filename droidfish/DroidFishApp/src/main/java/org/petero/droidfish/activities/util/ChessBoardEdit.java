/*
    DroidFish - An Android chess program.
    Copyright (C) 2011  Peter Österlund, peterosterlund2@gmail.com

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

package org.petero.droidfish.activities.util;

import org.petero.droidfish.R;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.view.ChessBoard;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import java.util.List;

/** Chess board widget suitable for edit mode. */
public class ChessBoardEdit extends ChessBoard {
    private final boolean landScape;
    private final EditorAccessibility accessibility;
    private final Paint focusPaint = new Paint();
    private ActivationListener listener;
    private boolean updatePending;

    public interface ActivationListener {
        void activate(int square);
    }

    public void setActivationListener(ActivationListener listener) {
        this.listener = listener;
        onBoardStateChanged();
    }

    public ChessBoardEdit(Context context, AttributeSet attrs) {
        super(context, attrs);
        drawSquareLabels = true;
        Configuration config = getResources().getConfiguration();
        landScape = (config.orientation == Configuration.ORIENTATION_LANDSCAPE);
        accessibility = new EditorAccessibility();
        ViewCompat.setAccessibilityDelegate(this, accessibility);
        setFocusableInTouchMode(true);
        focusPaint.setStyle(Paint.Style.STROKE);
        focusPaint.setColor(Color.CYAN);
    }

    private static int getGap(int sqSize) {
        return sqSize / 4;
    }

    @Override
    protected int getWidth(int sqSize) {
        return landScape ? sqSize * 10 + getGap(sqSize) : sqSize * 8;
    }
    @Override
    protected int getHeight(int sqSize) {
        return landScape ? sqSize * 8 : sqSize * 10 + getGap(sqSize);
    }
    // The palette adds two squares and a quarter-square gap. Calculate from
    // the new bounds so the first layout and a resize agree with the drawing.
    @Override
    protected int getSqSizeW(int width) {
        return landScape ? width * 4 / 41 : width / 8;
    }
    @Override
    protected int getSqSizeH(int height) {
        return landScape ? height / 8 : height * 4 / 41;
    }
    @Override
    protected int getMaxHeightPercentage() { return 85; }
    @Override
    protected int getMaxWidthPercentage() { return 75; }

    @Override
    protected void computeOrigin(int width, int height) {
        x0 = (width - getWidth(sqSize)) / 2;
        y0 = landScape ? 0 : (height - getHeight(sqSize)) / 2;
    }

    private int extraPieces(int x, int y) {
        if (landScape) {
            if (x == 8) {
                switch (y) {
                case 0: return Piece.WKING;
                case 1: return Piece.WQUEEN;
                case 2: return Piece.WROOK;
                case 3: return Piece.WBISHOP;
                case 4: return Piece.WKNIGHT;
                case 5: return Piece.WPAWN;
                }
            } else if (x == 9) {
                switch (y) {
                case 0: return Piece.BKING;
                case 1: return Piece.BQUEEN;
                case 2: return Piece.BROOK;
                case 3: return Piece.BBISHOP;
                case 4: return Piece.BKNIGHT;
                case 5: return Piece.BPAWN;
                }
            }
        } else {
            if (y == -1) {
                switch (x) {
                case 0: return Piece.WKING;
                case 1: return Piece.WQUEEN;
                case 2: return Piece.WROOK;
                case 3: return Piece.WBISHOP;
                case 4: return Piece.WKNIGHT;
                case 5: return Piece.WPAWN;
                }
            } else if (y == -2) {
                switch (x) {
                case 0: return Piece.BKING;
                case 1: return Piece.BQUEEN;
                case 2: return Piece.BROOK;
                case 3: return Piece.BBISHOP;
                case 4: return Piece.BKNIGHT;
                case 5: return Piece.BPAWN;
                }
            }
        }
        return Piece.EMPTY;
    }

    @Override
    protected int getXFromSq(int sq) {
        if (sq >= 0) {
            return Position.getX(sq);
        } else {
            int p = -2 - sq;
            if (landScape) {
                return Piece.isWhite(p) ? 8 : 9;
            } else {
                switch (p) {
                case Piece.WKING:   case Piece.BKING:   return 0;
                case Piece.WQUEEN:  case Piece.BQUEEN:  return 1;
                case Piece.WROOK:   case Piece.BROOK:   return 2;
                case Piece.WBISHOP: case Piece.BBISHOP: return 3;
                case Piece.WKNIGHT: case Piece.BKNIGHT: return 4;
                case Piece.WPAWN:   case Piece.BPAWN:   return 5;
                default: return 6;
                }
            }
        }
    }

    @Override
    protected int getYFromSq(int sq) {
        if (sq >= 0) {
            return Position.getY(sq);
        } else {
            int p = -2 - sq;
            if (landScape) {
                switch (p) {
                case Piece.WKING:   case Piece.BKING:   return 0;
                case Piece.WQUEEN:  case Piece.BQUEEN:  return 1;
                case Piece.WROOK:   case Piece.BROOK:   return 2;
                case Piece.WBISHOP: case Piece.BBISHOP: return 3;
                case Piece.WKNIGHT: case Piece.BKNIGHT: return 4;
                case Piece.WPAWN:   case Piece.BPAWN:   return 5;
                default: return 6;
                }
            } else {
                return Piece.isWhite(p) ? -1 : -2;
            }
        }
    }

    @Override
    protected int getSquare(int x, int y) {
        if ((y >= 0) && (x < 8)) {
            return Position.getSquare(x, y);
        } else {
            int p = extraPieces(x, y);
            return -p - 2;
        }
    }

    @Override
    protected void drawExtraSquares(Canvas canvas) {
        int xMin = landScape ?  8 :  0;
        int xMax = landScape ? 10 :  8;
        int yMin = landScape ?  0 : -2;
        int yMax = landScape ?  8 :  0;
        for (int x = xMin; x < xMax; x++) {
            for (int y = yMin; y < yMax; y++) {
                XYCoord crd = sqToPix(x, y);
                final int xCrd = crd.x;
                final int yCrd = crd.y;
                Paint paint = Position.darkSquare(x, y) ? darkPaint : brightPaint;
                canvas.drawRect(xCrd, yCrd, xCrd+sqSize, yCrd+sqSize, paint);
                int p = extraPieces(x, y);
                drawPiece(canvas, xCrd, yCrd, p);
            }
        }
        int focus = keyboardFocus();
        if (isFocused() && !isInTouchMode() && focus >= 0) {
            Rect bounds = cellBounds(focus);
            int inset = Math.max(2, sqSize / 20);
            focusPaint.setStrokeWidth(inset);
            bounds.inset(inset, inset);
            canvas.drawRect(bounds, focusPaint);
        }
    }

    @Override
    public Move mousePressed(int sq) {
        if (sq == -1)
            return null;
        if (selectedSquare != -1) {
            if (sq != selectedSquare) {
                Move m = new Move(selectedSquare, sq, Piece.EMPTY);
                setSelection(sq);
                return m;
            }
            setSelection(-1);
        } else {
            setSelection(sq);
        }
        return null;
    }

    @Override
    protected XYCoord sqToPix(int x, int y) {
        if (flipped && (x >= 0) && (x < 8) && (y >= 0) && (y < 8)) {
            x = 7 - x;
            y = 7 - y;
        }
        int xPix = x0 + sqSize * x + ((x >= 8) ? getGap(sqSize) : 0);
        int yPix = y0 + sqSize * (7 - y) + ((y < 0) ? getGap(sqSize) : 0);
        return new XYCoord(xPix, yPix);
    }

    @Override
    protected XYCoord pixToSq(int xCrd, int yCrd) {
        int x = (xCrd - x0) / sqSize;
        if (x >= 8)
            x = (xCrd - x0 - getGap(sqSize)) / sqSize;

        int y = 7 - (yCrd - y0) / sqSize;
        if (y < 0)
            y = 7 - (yCrd - y0 - getGap(sqSize)) / sqSize;

        if (flipped && (x >= 0) && (x < 8) && (y >= 0) && (y < 8)) {
            x = 7 - x;
            y = 7 - y;
        }
        return new XYCoord(x, y);
    }

    @Override
    public int eventToSquare(MotionEvent event) {
        return squareAt(event.getX(), event.getY());
    }

    /** Reject the outer margins and the gap before converting to a grid cell. */
    private int squareAt(float x, float y) {
        if (sqSize <= 0 || x < x0 || x >= x0 + getWidth(sqSize) ||
                y < y0 || y >= y0 + getHeight(sqSize))
            return -1;
        float offset = landScape ? x - x0 : y - y0;
        if (offset >= 8 * sqSize && offset < 8 * sqSize + getGap(sqSize))
            return -1;
        XYCoord xy = pixToSq((int)x, (int)y);
        return getSquare(xy.x, xy.y);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        sqSize = Math.min(getSqSizeW(w), getSqSizeH(h));
        computeOrigin(w, h);
        onBoardStateChanged();
    }

    @Override protected void onBoardStateChanged() {
        if (accessibility == null || updatePending) return;
        updatePending = true;
        post(() -> {
            updatePending = false;
            accessibility.invalidateRoot();
        });
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_SPACE && event.hasNoModifiers() && keyboardFocus() >= 0) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                return accessibility.activate(keyboardFocus());
            return true;
        }
        return accessibility.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }

    @Override protected void onFocusChanged(boolean gainFocus, int direction, Rect previous) {
        super.onFocusChanged(gainFocus, direction, previous);
        if (accessibility != null)
            accessibility.onFocusChanged(gainFocus, direction, previous);
    }

    public int keyboardFocus() {
        return accessibility.getKeyboardFocusedVirtualViewId();
    }

    public int accessibilityFocus() {
        return accessibility.getAccessibilityFocusedVirtualViewId();
    }

    /** The editor replaces the board on rotation. Re-focus the same logical
     *  cell after the replacement has been attached and measured. */
    public void restoreFocus(int keyboard, int explored) {
        post(() -> {
            if (!isAttachedToWindow()) return;
            if (keyboard >= 0) accessibility.requestKeyboardFocusForVirtualView(keyboard);
            if (explored >= 0) getAccessibilityNodeProvider().performAction(explored,
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        });
    }

    // Board IDs are logical squares. Palette IDs are 64 + piece, including EMPTY.
    // Only the editing model uses the negative palette codes -2 - piece.
    private static final int PALETTE = 64;

    private static int editorSquare(int id) {
        return id < PALETTE ? id : -2 - (id - PALETTE);
    }

    private Rect cellBounds(int id) {
        int square = editorSquare(id);
        XYCoord p = sqToPix(getXFromSq(square), getYFromSq(square));
        // The four blank cells share a single Remove action.
        int size = id == PALETTE ? 2 * sqSize : sqSize;
        int top = id == PALETTE && landScape ? p.y - sqSize : p.y;
        return new Rect(p.x, top, p.x + size, top + size);
    }

    private final class EditorAccessibility extends ExploreByTouchHelper {
        EditorAccessibility() { super(ChessBoardEdit.this); }

        @Override protected int getVirtualViewAt(float x, float y) {
            int sq = squareAt(x, y);
            if (sq == -1) return INVALID_ID;
            return sq >= 0 ? sq : PALETTE + (-2 - sq);
        }

        @Override protected void getVisibleVirtualViews(List<Integer> ids) {
            if (sqSize <= 0) return;
            for (int row = 0; row < 8; row++)
                for (int col = 0; col < 8; col++)
                    ids.add(Position.getSquare(flipped ? 7 - col : col, flipped ? row : 7 - row));
            for (int piece = 1; piece < Piece.nPieceTypes; piece++)
                ids.add(PALETTE + piece);
            ids.add(PALETTE);
        }

        private String description(int id) {
            String label;
            if (id < PALETTE) {
                label = TextIO.squareToString(id) + ", " + pieceDescription(pos.getPiece(id));
            } else {
                String tool = id == PALETTE ? getContext().getString(R.string.editor_remove_piece)
                        : pieceDescription(id - PALETTE);
                label = getContext().getString(R.string.editor_palette_piece, tool);
            }
            if (selectedSquare == editorSquare(id))
                label += ", " + getContext().getString(R.string.board_selected);
            return label;
        }

        @Override protected void onPopulateNodeForVirtualView(int id, AccessibilityNodeInfoCompat node) {
            node.setContentDescription(description(id));
            node.setClassName("android.widget.Button");
            node.setSelected(selectedSquare == editorSquare(id));
            boolean active = isEnabled() && listener != null;
            node.setEnabled(active);
            node.setClickable(active);
            if (active) node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
            node.setBoundsInParent(cellBounds(id));
        }

        boolean activate(int id) {
            if (id < 0 || id >= PALETTE + Piece.nPieceTypes || !isEnabled() || listener == null)
                return false;
            listener.activate(editorSquare(id));
            sendEventForVirtualView(id, AccessibilityEvent.TYPE_VIEW_CLICKED);
            announceForAccessibility(description(id));
            return true;
        }

        @Override protected boolean onPerformActionForVirtualView(int id, int action, Bundle args) {
            return action == AccessibilityNodeInfoCompat.ACTION_CLICK && activate(id);
        }

        @Override protected void onVirtualViewKeyboardFocusChanged(int id, boolean focused) {
            invalidate();
        }
    }
}
