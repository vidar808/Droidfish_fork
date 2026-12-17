package org.petero.droidfish.activities.util;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** Keep the current board, line, source and list when the available space changes. */
public final class ExplorerLayout extends LinearLayout {
    public ExplorerLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int height = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();
        setOrientation(width > height ? HORIZONTAL : VERTICAL);
        super.onMeasure(widthSpec, heightSpec);
    }
}
