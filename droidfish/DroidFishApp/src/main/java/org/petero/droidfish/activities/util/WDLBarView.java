/*
    DroidFish - An Android chess program.
    Copyright (C) 2024  Peter Österlund, peterosterlund2@gmail.com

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

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Proportional strip. Text is in the row's three fixed columns, so a
 * small share never obscures an adjacent label. */
public class WDLBarView extends View {
    private final Paint paint = new Paint();
    private int white, draws, black;

    public WDLBarView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setPercentages(int wPct, int dPct, int bPct) {
        white = wPct;
        draws = dPct;
        black = bPct;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int total = white + draws + black;
        if (total == 0) return;
        float w = getWidth();
        float endWhite = w * white / total;
        float endDraws = w * (white + draws) / total;
        paint.setColor(0xFFE8E6E3);
        canvas.drawRect(0, 0, endWhite, getHeight(), paint);
        paint.setColor(0xFF908C87);
        canvas.drawRect(endWhite, 0, endDraws, getHeight(), paint);
        paint.setColor(0xFF494643);
        canvas.drawRect(endDraws, 0, w, getHeight(), paint);
    }
}
