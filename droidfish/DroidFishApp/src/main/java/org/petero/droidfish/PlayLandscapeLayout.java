package org.petero.droidfish;

import android.content.Context;
import android.content.res.Configuration;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/** On short screens, let the clocks and mode share the whole width above the board.
 *  This avoids wrapping the header into the space needed for moves and analysis. */
public final class PlayLandscapeLayout extends LinearLayout {
    public PlayLandscapeLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        Configuration config = getResources().getConfiguration();
        if (config.screenHeightDp <= 400 && config.fontScale > 1.3f) {
            View clocks = findViewById(R.id.first_title_line);
            ((ViewGroup)clocks.getParent()).removeView(clocks);
            addView(clocks, 0);
        }
    }
}
