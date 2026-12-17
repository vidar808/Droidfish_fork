package org.petero.droidfish.view;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** A landscape keyboard can leave just one row for the field and both actions. */
public final class CommentEditorLayout extends LinearLayout {
    public CommentEditorLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        // Choose before measuring the scroll area, including when rotating an open draft.
        // Two 48dp controls and the action row padding need at least 104dp.
        float density = getResources().getDisplayMetrics().density;
        boolean oneRow = MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED &&
                MeasureSpec.getSize(heightSpec) < 104 * density &&
                MeasureSpec.getSize(widthSpec) >= 300 * density;
        setOrientation(oneRow ? HORIZONTAL : VERTICAL);
        super.onMeasure(widthSpec, heightSpec);
    }
}
