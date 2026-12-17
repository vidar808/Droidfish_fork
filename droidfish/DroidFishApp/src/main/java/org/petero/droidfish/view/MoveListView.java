/*
    DroidFish - An Android chess program.
    Copyright (C) 2015  Peter Österlund, peterosterlund2@gmail.com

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

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.Layout.Alignment;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ScrollView;

import androidx.core.view.ViewCompat;

import org.petero.droidfish.PgnScreenText.MoveLink;
import org.petero.droidfish.R;
import org.petero.droidfish.gamelogic.GameTree.Node;

import java.util.List;

/** Custom view for displaying move list.
 *  This is much faster than using a TextView. */
public class MoveListView extends View {
    private CharSequence text = null;
    private Layout layout = null;
    private int layoutWidth = -1;
    private TextPaint textPaint;
    private Typeface defaultTypeface;
    private float extraSpacing = 0.0f;

    private final MoveListAccessibility navigation;
    private final Paint cursor = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int selected = -1;
    private int lastFocus = -1;
    private boolean followSelection;
    private boolean longPressHandled;
    private static final int ROTATION_FOCUS_DELAY_MS = 650;
    private Node pendingExplore;
    private final Runnable restoreExploration = this::restoreExploration;

    /** Constructor. */
    public MoveListView(Context context, AttributeSet attrs) {
        super(context, attrs);
        textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        textPaint.density = getResources().getDisplayMetrics().density;
        defaultTypeface = Typeface.create("monospace", Typeface.NORMAL);
        textPaint.setTypeface(defaultTypeface);
        cursor.setStyle(Paint.Style.STROKE);
        navigation = new MoveListAccessibility(this);
        ViewCompat.setAccessibilityDelegate(this, navigation);
        setFocusable(false);
        if (Build.VERSION.SDK_INT >= 26)
            setDefaultFocusHighlightEnabled(false);
    }

    /** Update the current highlight without relaying out unchanged notation. */
    public void setMoves(CharSequence text, List<MoveLink> links, int current, boolean autoScroll) {
        boolean rebuilt = this.text != text;
        Focus previous = rebuilt ? saveFocus() : null;
        if (rebuilt) {
            navigation.clearFocus();
            this.text = text;
            createLayout(getWidth());
            navigation.setLinks(links);
            setFocusable(!links.isEmpty());
            requestLayout();
        }
        boolean changed = rebuilt || current != selected;
        selected = current;
        if (changed) {
            cancelPendingFocus();
            lastFocus = current;
            navigation.invalidateRoot();
            followSelection = autoScroll;
            if (rebuilt)
                restoreFocus(previous, false);
            if (!isLayoutRequested())
                showCursor();
        }
        invalidate();
    }

    /** Set typeface and text size. If tf is null the default typeface is used. */
    public void setTypeface(Typeface tf, float size) {
        boolean modified = false;
        float spacing = tf == null ? 0.0f : 1.0f; // Figurine font looks better with extra spacing
        if (spacing != extraSpacing) {
            extraSpacing = spacing;
            modified = true;
        }
        if (tf == null)
            tf = defaultTypeface;
        if (tf != textPaint.getTypeface()) {
            textPaint.setTypeface(tf);
            modified = true;
        }
        DisplayMetrics metric = getContext().getResources().getDisplayMetrics();
        size *= metric.scaledDensity;
        if (size != textPaint.getTextSize()) {
            textPaint.setTextSize(size);
            modified = true;
        }
        if (modified) {
            createLayout(getWidth());
            requestLayout();
            invalidate();
        }
    }

    public void setTextColor(int color) {
        if (color != textPaint.getColor()) {
            textPaint.setColor(color);
            invalidate();
        }
    }

    /** Get line height in pixels. */
    public int getLineHeight() {
        return textPaint.getFontMetricsInt(null);
    }

    /** Get the Y scroll value required to put line "lineNo" at the top of the view. */
    public int getLineStartY(int lineNo) {
        if (lineNo < 0)
            return 0;
        lineNo = Math.min(lineNo, layout.getLineCount());
        return layout.getLineTop(lineNo);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        int widthMeasure = MeasureSpec.getSize(widthMeasureSpec);
        int heightMeasure = MeasureSpec.getSize(heightMeasureSpec);

        int width = getMeasuredWidth();
        switch (MeasureSpec.getMode(widthMeasureSpec)) {
        case MeasureSpec.UNSPECIFIED:
            break;
        case MeasureSpec.EXACTLY:
            width = widthMeasure;
            break;
        case MeasureSpec.AT_MOST:
            width = Math.min(width, widthMeasure);
            break;
        }

        if (width != layoutWidth)
            createLayout(width);

        int height = 0;
        if (layout != null) {
            int nLines = layout.getLineCount();
            height = nLines * getLineHeight();
            ViewParent p = getParent();
            if (p != null)
                p = p.getParent();
            if (p instanceof MyRelativeLayout) {
                // layout_above measures the analysis pane first. Leave enough
                // space to bring the last move to the top, even in short games.
                MyRelativeLayout panel = (MyRelativeLayout)p;
                View analysis = panel.findViewById(R.id.scrollViewBot);
                int page = panel.getNewHeight() - analysis.getMeasuredHeight();
                height = Math.max(height, getLineStartY(nLines - 1) + page);
            }
        }
        switch (MeasureSpec.getMode(heightMeasureSpec)) {
        case MeasureSpec.UNSPECIFIED:
            break;
        case MeasureSpec.EXACTLY:
            height = heightMeasure;
            break;
        case MeasureSpec.AT_MOST:
            height = Math.min(height, heightMeasure);
            break;
        }

        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        showCursor();
    }

    int selected() {
        return selected;
    }

    Layout textLayout() {
        return layout;
    }

    void showCursor() {
        if (layout == null || !(getParent() instanceof ScrollView))
            return;
        ScrollView scroll = (ScrollView)getParent();
        int height = scroll.getHeight();
        if (height <= 0)
            return;
        int index = navigation.keyboardIndex();
        if (index < 0)
            index = navigation.exploredIndex();
        if (index >= 0) {
            reveal(index);
        } else if (followSelection) {
            int line = selected < 0 ? 0 : layout.getLineForOffset(navigation.link(selected).start);
            scroll.scrollTo(0, getLineStartY(line - 1));
            if (selected >= 0)
                reveal(selected);
        }
        followSelection = false;
    }

    void reveal(int index) {
        if (layout == null || !(getParent() instanceof ScrollView))
            return;
        ScrollView scroll = (ScrollView)getParent();
        int height = scroll.getHeight();
        if (height <= 0)
            return;
        Rect r = navigation.bounds(index);
        int y = scroll.getScrollY();
        if (r.top < y || r.bottom > y + height)
            scroll.scrollTo(0, Math.max(0, r.centerY() - height / 2));
    }

    @Override public void getFocusedRect(Rect rect) {
        int index = navigation == null ? -1 : navigation.keyboardIndex();
        if (layout != null && index >= 0)
            rect.set(navigation.bounds(index));
        else
            super.getFocusedRect(rect);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (layout != null) {
            canvas.save();
            canvas.translate(getPaddingLeft(), getPaddingTop());
            layout.draw(canvas);
            canvas.restore();
            int index = navigation.keyboardIndex();
            if (index >= 0) {
                Rect mark = navigation.bounds(index);
                // A two-tone outline stays distinct from the current move highlight.
                float dp = textPaint.density;
                mark.inset(-Math.round(dp), 0);
                cursor.setColor(Color.BLACK);
                cursor.setStrokeWidth(2.5f * dp);
                canvas.drawRect(mark, cursor);
                cursor.setColor(Color.WHITE);
                cursor.setStrokeWidth(1.25f * dp);
                canvas.drawRect(mark, cursor);
            }
        }
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return navigation.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    void rememberCursor(int index) {
        lastFocus = index;
        reveal(index);
    }

    @Override protected void onFocusChanged(boolean gained, int direction, Rect previous) {
        super.onFocusChanged(gained, direction, previous);
        if (navigation == null || navigation.size() == 0)
            return;
        if (gained)
            navigation.focus(Math.max(0, lastFocus));
        else
            navigation.clearKeyboard();
    }

    @Override public boolean onKeyDown(int key, KeyEvent event) {
        int index = navigation.keyboardIndex();
        if (index < 0 || !event.hasNoModifiers())
            return super.onKeyDown(key, event);
        switch (key) {
        case KeyEvent.KEYCODE_DPAD_LEFT:
        case KeyEvent.KEYCODE_DPAD_UP:
            navigation.focus(Math.max(0, index - 1));
            return true;
        case KeyEvent.KEYCODE_DPAD_RIGHT:
        case KeyEvent.KEYCODE_DPAD_DOWN:
            navigation.focus(Math.min(navigation.size() - 1, index + 1));
            return true;
        case KeyEvent.KEYCODE_MOVE_HOME:
            navigation.focus(0);
            return true;
        case KeyEvent.KEYCODE_MOVE_END:
            navigation.focus(navigation.size() - 1);
            return true;
        case KeyEvent.KEYCODE_ENTER:
        case KeyEvent.KEYCODE_DPAD_CENTER:
        case KeyEvent.KEYCODE_SPACE:
            if (event.getRepeatCount() == 0)
                navigation.activate(index);
            return true;
        default:
            return super.onKeyDown(key, event);
        }
    }

    public static final class Focus {
        private final Node key, position, explored;
        private final boolean active;

        private Focus(MoveListView view) {
            MoveListAccessibility nav = view.navigation;
            int index = nav.keyboardIndex();
            active = view.hasFocus();
            key = nav.node(index >= 0 ? index : view.lastFocus);
            position = nav.node(view.selected);
            explored = view.pendingExplore != null ? view.pendingExplore : nav.node(nav.exploredIndex());
        }
    }

    public Focus saveFocus() {
        return new Focus(this);
    }

    public void restoreFocus(Focus focus) {
        restoreFocus(focus, true);
    }

    private void restoreFocus(Focus focus, boolean rotating) {
        // A redraw can happen between Tab and Shift+Tab. Keep that cursor
        // by game node without taking focus back from another control.
        if (focus.key != null && navigation.size() > 0 &&
                (focus.active || focus.position == navigation.node(selected))) {
            int index = navigation.indexOf(focus.key);
            lastFocus = index >= 0 ? index : selected;
            if (focus.active) {
                requestFocus();
                navigation.focus(Math.max(0, lastFocus));
            }
        }
        if (focus.explored != null) {
            // During rotation TalkBack first restores its previous window target
            // (e.g. a clock that opened a menu). Hand off once after that pass.
            cancelPendingFocus();
            pendingExplore = focus.explored;
            if (hasWindowFocus())
                postDelayed(restoreExploration, rotating ? ROTATION_FOCUS_DELAY_MS : 0);
        }
    }

    private void restoreExploration() {
        Node node = pendingExplore;
        pendingExplore = null;
        if (node == null || !isShown() || !hasWindowFocus() || navigation.exploredIndex() >= 0)
            return;
        int index = navigation.indexOf(node);
        if (index >= 0) {
            reveal(index);
            getAccessibilityNodeProvider().performAction(navigation.link(index).id,
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        }
    }

    public void cancelPendingFocus() {
        if (pendingExplore != null) {
            pendingExplore = null;
            removeCallbacks(restoreExploration);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) {
            cancelPendingFocus();
        } else if (pendingExplore != null) {
            removeCallbacks(restoreExploration);
            postDelayed(restoreExploration, ROTATION_FOCUS_DELAY_MS);
        }
    }

    @Override protected void onDetachedFromWindow() {
        cancelPendingFocus();
        super.onDetachedFromWindow();
    }

    @Override public boolean performLongClick() {
        longPressHandled = super.performLongClick();
        return longPressHandled;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
            longPressHandled = false;
        boolean handled = super.onTouchEvent(event);
        if (!longPressHandled && event.getActionMasked() == MotionEvent.ACTION_UP) {
            int index = navigation.hit(event.getX(), event.getY());
            if (index >= 0) {
                navigation.activate(index);
                return true;
            }
        }
        return handled;
    }

    /** Create a StaticLayout corresponding to the current text. */
    private void createLayout(int width) {
        if (width <= 0)
            return;
        if (text == null) {
            layout = null;
            layoutWidth = -1;
        } else {
            layout = new StaticLayout(text, textPaint, width,
                                      Alignment.ALIGN_NORMAL, 1.0f, extraSpacing, true);
            layoutWidth = width;
        }
    }
}
