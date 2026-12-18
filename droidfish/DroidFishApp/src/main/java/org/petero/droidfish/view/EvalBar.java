/*
    DroidFish - An Android chess program.
    Copyright (C) 2026  DroidFish fork contributors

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

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** A thin bar showing white's winning chance. Vertical when taller than wide,
 *  with white's part at the bottom (at the top when the board is flipped).
 *  Horizontal otherwise, with white's part on the left (right when flipped). */
public class EvalBar extends View {
    private static final long ANIM_MS = 250;

    private final Paint whitePaint = new Paint();
    private final Paint blackPaint = new Paint();
    private final Paint linePaint = new Paint();

    /** White's winning chance in percent currently drawn, and the target value. */
    private float shownPercent = 50;
    private float targetPercent = 50;
    private boolean flipped = false;
    private ValueAnimator animator;

    public EvalBar(Context context) {
        this(context, null);
    }

    public EvalBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        whitePaint.setColor(0xFFF0F0F0);
        blackPaint.setColor(0xFF3A3A3A);
        linePaint.setColor(0xFF888888);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(0); // Hairline
    }

    /** White's winning chance (0-100) currently targeted. */
    public float getWhitePercent() {
        return targetPercent;
    }

    /** Set white's winning chance in percent.
     *  @param animate Move smoothly from the current value, else jump. */
    public void setWhitePercent(double percent, boolean animate) {
        float p = (float)Math.max(0, Math.min(100, percent));
        if (p == targetPercent && (animate || p == shownPercent))
            return; // Already there, or already moving there
        targetPercent = p;
        if (animator != null)
            animator.cancel();
        if (!animate || getVisibility() != VISIBLE) {
            shownPercent = p;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(shownPercent, p);
        animator.setDuration(ANIM_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            shownPercent = (Float)a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    public void setFlipped(boolean flipped) {
        if (this.flipped != flipped) {
            this.flipped = flipped;
            invalidate();
        }
    }

    /** Take only a size the parent gives exactly (the bar's fixed thickness, and
     *  the board's height through match_parent). The default would claim all
     *  the space offered, which in the portrait layout's wrap_content row next
     *  to the board pushed everything below the board off the screen. */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(widthMeasureSpec) : getSuggestedMinimumWidth();
        int h = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(heightMeasureSpec) : getSuggestedMinimumHeight();
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null)
            animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0)
            return;
        float frac = shownPercent / 100f;
        canvas.drawRect(0, 0, w, h, blackPaint);
        if (h >= w) {
            float split = h * frac;
            if (flipped)
                canvas.drawRect(0, 0, w, split, whitePaint);
            else
                canvas.drawRect(0, h - split, w, h, whitePaint);
            canvas.drawLine(0, h / 2f, w, h / 2f, linePaint);
        } else {
            float split = w * frac;
            if (flipped)
                canvas.drawRect(w - split, 0, w, h, whitePaint);
            else
                canvas.drawRect(0, 0, split, h, whitePaint);
            canvas.drawLine(w / 2f, 0, w / 2f, h, linePaint);
        }
        canvas.drawRect(0, 0, w - 1, h - 1, linePaint);
    }
}
