package org.petero.droidfish;

import android.app.AlertDialog;
import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import java.util.ArrayList;

/** Keep navigation in place when the clock panel or the user's font leaves less room. */
public final class PlayToolbar extends LinearLayout {
    private Button quickPlay;
    private LinearLayout shortcuts;
    private ImageButton more;
    private boolean large;

    public PlayToolbar(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        quickPlay = findViewById(R.id.quickPlayButton);
        shortcuts = findViewById(R.id.shortcuts);
        more = findViewById(R.id.moreShortcuts);
        more.setOnClickListener(v -> showShortcuts());
    }

    void updateColors() {
        int color = ColorTheme.instance().getColor(ColorTheme.FONT_FOREGROUND);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof ImageButton)
                ((ImageButton)child).setColorFilter(color);
        }
    }

    void setLargeButtons(boolean large) {
        this.large = large;
        quickPlay.setMinimumHeight(dp(large ? 56 : 48));
        requestLayout();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int count = 0;
        for (int i = 0; i < shortcuts.getChildCount(); i++)
            if (shortcuts.getChildAt(i).getVisibility() == VISIBLE)
                count++;
        int size = dp(large ? 56 : 48);
        int label = (int)Math.ceil(quickPlay.getPaint().measureText(quickPlay.getText().toString()));
        int margin = ((LayoutParams)quickPlay.getLayoutParams()).getMarginStart();
        int desired = label + quickPlay.getCompoundPaddingLeft() + quickPlay.getCompoundPaddingRight();
        // Keep a single configured shortcut directly accessible even if the label wraps.
        boolean collapse = count > 1 && width < (3 + count) * size + desired + margin;
        shortcuts.setVisibility(collapse ? GONE : VISIBLE);
        more.setVisibility(collapse ? VISIBLE : GONE);
        int icons = 3 + (collapse ? 1 : count);
        int target = Math.max(dp(48), Math.min(size, (width - margin - desired) / icons));
        int available = Math.max(dp(48), width - margin - icons * target);
        quickPlay.getLayoutParams().width = Math.min(available, Math.max(dp(108), desired + dp(16)));
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof ImageButton)
                sizeIcon(child, target, size, dp(large ? 34 : 26));
        }
        for (int i = 0; i < shortcuts.getChildCount(); i++)
            sizeIcon(shortcuts.getChildAt(i), target, size, dp(large ? 44 : 36));
        super.onMeasure(widthSpec, heightSpec);
    }

    private static void sizeIcon(View child, int width, int height, int icon) {
        child.getLayoutParams().width = width;
        child.getLayoutParams().height = height;
        int x = (width - icon) / 2;
        int y = (height - icon) / 2;
        child.setPadding(x, y, x, y);
    }

    /** Reuse both bindings, including the user's long-press menus, for compact layouts. */
    private void showShortcuts() {
        ArrayList<View> actions = new ArrayList<>();
        ArrayList<CharSequence> names = new ArrayList<>();
        for (int i = 0; i < shortcuts.getChildCount(); i++) {
            View child = shortcuts.getChildAt(i);
            if (child.getVisibility() == VISIBLE) {
                actions.add(child);
                names.add(child.getContentDescription());
            }
        }
        AlertDialog dialog = new AlertDialog.Builder(getContext())
                .setTitle(R.string.tools_menu)
                .setItems(names.toArray(new CharSequence[0]), (d, i) -> actions.get(i).performClick())
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.getListView().setOnItemLongClickListener((parent, view, i, id) -> {
            if (!actions.get(i).performLongClick())
                return false;
            dialog.dismiss();
            return true;
        });
        dialog.show();
    }
}
