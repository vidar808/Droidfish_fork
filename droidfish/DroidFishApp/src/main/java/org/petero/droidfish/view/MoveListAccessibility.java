/*
    DroidFish - An Android chess program.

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

import android.graphics.Rect;
import android.os.Bundle;
import android.text.Layout;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import org.petero.droidfish.PgnScreenText.MoveLink;
import org.petero.droidfish.R;
import org.petero.droidfish.gamelogic.GameTree.Node;

import java.util.Collections;
import java.util.List;

/** Virtual move buttons share their geometry and targets with touch and keyboard navigation. */
final class MoveListAccessibility extends ExploreByTouchHelper {
    private final MoveListView view;
    private List<MoveLink> links = Collections.emptyList();

    MoveListAccessibility(MoveListView view) {
        super(view);
        this.view = view;
    }

    void setLinks(List<MoveLink> moves) { links = moves; }
    int size() { return links.size(); }
    MoveLink link(int index) { return links.get(index); }
    Node node(int index) { return index < 0 ? null : link(index).node; }
    int keyboardIndex() { return indexForId(getKeyboardFocusedVirtualViewId()); }
    int exploredIndex() { return indexForId(getAccessibilityFocusedVirtualViewId()); }

    int indexOf(Node node) {
        for (int i = 0; i < size(); i++)
            if (link(i).node == node)
                return i;
        return -1;
    }

    private int indexForId(int id) {
        if (links.isEmpty() || id < link(0).id)
            return -1;
        int index = id - link(0).id;
        return index < size() ? index : -1;
    }

    void focus(int index) {
        requestKeyboardFocusForVirtualView(link(index).id);
    }

    void clearKeyboard() {
        int id = getKeyboardFocusedVirtualViewId();
        if (id != INVALID_ID)
            clearKeyboardFocusForVirtualView(id);
    }

    void clearFocus() {
        clearKeyboard();
        int id = getAccessibilityFocusedVirtualViewId();
        if (id != INVALID_ID)
            view.getAccessibilityNodeProvider().performAction(id,
                    AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null);
    }

    @Override protected void onVirtualViewKeyboardFocusChanged(int id, boolean focused) {
        int index = indexForId(id);
        if (focused && index >= 0)
            view.rememberCursor(index);
        view.invalidate();
    }

    // Limit hit testing and node creation to the displayed portion of long annotated games.
    private int firstEndingAt(int offset) {
        int lo = 0, hi = size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (link(mid).end < offset)
                lo = mid + 1;
            else
                hi = mid;
        }
        return lo;
    }

    Rect bounds(int index) {
        Layout layout = view.textLayout();
        MoveLink move = link(index);
        int line = layout.getLineForOffset(move.start);
        int endLine = layout.getLineForOffset(move.end - 1);
        Rect rect = lineBounds(move, line);
        for (int i = line + 1; i <= endLine; i++)
            rect.union(lineBounds(move, i));
        return rect;
    }

    // A screen reader needs a single enclosing rectangle. A tap must instead
    // land on the actual part of the symbol drawn on that line.
    private Rect lineBounds(MoveLink move, int line) {
        Layout layout = view.textLayout();
        int start = Math.max(move.start, layout.getLineStart(line));
        int end = Math.min(move.end, layout.getLineEnd(line));
        if (start >= end)
            return new Rect();
        float a = layout.getPrimaryHorizontal(start);
        float b = end == layout.getLineEnd(line) ? layout.getLineRight(line)
                : layout.getPrimaryHorizontal(end);
        int left = (int)Math.floor(Math.min(a, b));
        int right = (int)Math.ceil(Math.max(a, b));
        Rect rect = new Rect(left, layout.getLineTop(line), Math.max(left + 1, right),
                layout.getLineBottom(line));
        rect.offset(view.getPaddingLeft(), view.getPaddingTop());
        return rect;
    }

    int hit(float x, float y) {
        Layout layout = view.textLayout();
        if (layout == null || links.isEmpty())
            return -1;
        int line = layout.getLineForVertical((int)y - view.getPaddingTop());
        int offset = layout.getOffsetForHorizontal(line, x - view.getPaddingLeft());
        int index = firstEndingAt(offset);
        return index < size() && link(index).start <= offset &&
                lineBounds(link(index), line).contains((int)x, (int)y) ? index : -1;
    }

    @Override protected int getVirtualViewAt(float x, float y) {
        int index = hit(x, y);
        return index < 0 ? INVALID_ID : link(index).id;
    }

    @Override protected void getVisibleVirtualViews(List<Integer> ids) {
        Layout layout = view.textLayout();
        if (layout == null || links.isEmpty() || !(view.getParent() instanceof View))
            return;
        View viewport = (View)view.getParent();
        int top = viewport.getScrollY() - view.getPaddingTop();
        int bottom = top + viewport.getHeight();
        int from = layout.getLineStart(layout.getLineForVertical(top));
        int to = layout.getLineEnd(layout.getLineForVertical(bottom - 1));
        for (int i = firstEndingAt(from); i < size() && link(i).start < to; i++)
            ids.add(link(i).id);
    }

    @Override protected void onPopulateNodeForVirtualView(int id, AccessibilityNodeInfoCompat info) {
        int index = indexForId(id);
        // Services may query an old ID after a game is replaced or during layout.
        if (index < 0 || view.textLayout() == null) {
            info.setContentDescription("");
            info.setEnabled(false);
            info.setBoundsInParent(new Rect());
            return;
        }
        info.setClassName("android.widget.Button");
        info.setScreenReaderFocusable(true);
        info.setContentDescription(link(index).description());
        info.setSelected(index == view.selected());
        info.setClickable(true);
        info.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
        info.setLongClickable(true);
        info.addAction(new AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                AccessibilityNodeInfo.ACTION_LONG_CLICK, view.getResources().getString(R.string.edit_selected)));
        info.setBoundsInParent(bounds(index));
    }

    void activate(int index) {
        MoveLink target = link(index);
        sendEventForVirtualView(target.id, AccessibilityEvent.TYPE_VIEW_CLICKED);
        target.activate();
    }

    @Override protected boolean onPerformActionForVirtualView(int id, int action, Bundle args) {
        int index = indexForId(id);
        if (index < 0)
            return false;
        if (action == AccessibilityNodeInfoCompat.ACTION_CLICK) {
            activate(index);
            return true;
        }
        if (action == AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
            return view.performLongClick();
        return false;
    }
}
