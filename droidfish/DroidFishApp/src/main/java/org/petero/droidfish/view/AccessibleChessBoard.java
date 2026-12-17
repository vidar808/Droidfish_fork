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

package org.petero.droidfish.view;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.view.ViewCompat;
import androidx.customview.widget.ExploreByTouchHelper;

/** Keyboard and screen-reader navigation shared by the play and edit grids. */
public abstract class AccessibleChessBoard extends ChessBoard {
    private ExploreByTouchHelper cells;
    private int lastCell = ExploreByTouchHelper.INVALID_ID;

    protected AccessibleChessBoard(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    protected final void setCells(ExploreByTouchHelper helper) {
        cells = helper;
        ViewCompat.setAccessibilityDelegate(this, helper);
        setFocusableInTouchMode(true);
    }

    public final int keyboardFocus() {
        return cells.getKeyboardFocusedVirtualViewId();
    }

    public final int accessibilityFocus() {
        return cells.getAccessibilityFocusedVirtualViewId();
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return cells.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int cell = keyboardFocus();
        // Arrows traverse the grid. Tab and Shift+Tab leave the whole grid
        // without making the player step through 64 squares and a palette.
        if (cell >= 0 && event.getKeyCode() == KeyEvent.KEYCODE_TAB)
            return super.dispatchKeyEvent(event);
        if (cell >= 0 && event.getKeyCode() == KeyEvent.KEYCODE_SPACE && event.hasNoModifiers()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                return getAccessibilityNodeProvider().performAction(cell, AccessibilityNodeInfo.ACTION_CLICK, null);
            return true;
        }
        return cells.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }

    @Override protected void onFocusChanged(boolean gain, int direction, Rect previous) {
        super.onFocusChanged(gain, direction, previous);
        if (cells == null) return;
        if (!gain && keyboardFocus() >= 0)
            lastCell = keyboardFocus();
        if (gain && lastCell >= 0 && (direction == FOCUS_FORWARD || direction == FOCUS_BACKWARD))
            cells.requestKeyboardFocusForVirtualView(lastCell);
        else
            cells.onFocusChanged(gain, direction, previous);
    }

    /** Capture logical cell IDs before the old view is detached. Keyboard
     * focus may be on another control while TalkBack is reading the board. */
    public static final class Focus {
        private final int control, keyboard, explored;

        private Focus(AccessibleChessBoard board) {
            View current = board.getRootView().findFocus();
            control = current == null ? NO_ID : current.getId();
            keyboard = board.keyboardFocus() >= 0 ? board.keyboardFocus() : board.lastCell;
            explored = board.accessibilityFocus();
        }
    }

    public final Focus saveFocus() {
        return new Focus(this);
    }

    public final void restoreFocus(Focus focus) {
        lastCell = focus.keyboard;
        post(() -> {
            if (!isAttachedToWindow()) return;
            if (focus.control == getId() && focus.keyboard >= 0)
                cells.requestKeyboardFocusForVirtualView(focus.keyboard);
            else if (focus.control != NO_ID && focus.control != getId()) {
                View control = getRootView().findViewById(focus.control);
                if (control != null && control.isShown()) control.requestFocus();
            }
            if (focus.explored >= 0)
                getAccessibilityNodeProvider().performAction(focus.explored,
                        AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        });
    }
}
