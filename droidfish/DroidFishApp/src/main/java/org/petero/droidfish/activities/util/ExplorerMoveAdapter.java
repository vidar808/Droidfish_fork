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
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import org.petero.droidfish.R;
import org.petero.droidfish.book.LichessExplorerBook;
import org.petero.droidfish.book.OpeningExplorer;
import org.petero.droidfish.book.OpeningExplorer.ExplorerMove;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;
import org.petero.droidfish.ColorTheme;
import org.petero.droidfish.book.DroidBook;

import java.util.ArrayList;

/** Games and move share next to the White, draw and Black results. */
public class ExplorerMoveAdapter extends ArrayAdapter<ExplorerMove> {
    private final LayoutInflater inflater;
    private final ArrayList<ExplorerMove> moves;
    private long totalAllGames = 0;    // sum of all move totals for percentage calculation
    private long sumWhite = 0, sumDraws = 0, sumBlack = 0; // for summary row
    private boolean hasSummary = false;

    public ExplorerMoveAdapter(Context context, ArrayList<ExplorerMove> moves) {
        super(context, R.layout.explorer_move_row, moves);
        this.inflater = LayoutInflater.from(context);
        this.moves = moves;
    }

    /** Replace all data and refresh the list. */
    public void updateMoves(ExplorerResult result) {
        moves.clear();
        totalAllGames = 0;
        sumWhite = 0;
        sumDraws = 0;
        sumBlack = 0;
        hasSummary = false;
        if (result != null && result.moves != null) {
            moves.addAll(result.moves);
            sumWhite = result.totalWhite;
            sumDraws = result.totalDraws;
            sumBlack = result.totalBlack;
            totalAllGames = sumWhite + sumDraws + sumBlack;
            hasSummary = moves.size() > 1 && totalAllGames > 0;
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return moves.size() + (hasSummary ? 1 : 0);
    }

    @Override
    public ExplorerMove getItem(int position) {
        if (position < moves.size())
            return moves.get(position);
        return null; // summary row
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false; // The totals row is informational.
    }

    @Override
    public boolean isEnabled(int position) {
        return position < moves.size(); // summary row not clickable
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.explorer_move_row, parent, false);
            holder = new ViewHolder();
            holder.san = convertView.findViewById(R.id.moveSan);
            holder.gamePct = convertView.findViewById(R.id.gamePct);
            holder.gameCount = convertView.findViewById(R.id.gameCount);
            holder.wdlBar = convertView.findViewById(R.id.wdlBar);
            holder.outcomes = new TextView[] {convertView.findViewById(R.id.whitePct),
                    convertView.findViewById(R.id.drawPct), convertView.findViewById(R.id.blackPct)};
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        boolean isSummary = hasSummary && position == moves.size();

        String label;
        long count;
        String share = "";
        if (isSummary) {
            // Summary row
            holder.san.setText("\u03A3"); // sigma
            holder.san.setTypeface(null, Typeface.NORMAL);
            holder.san.setTextColor(0xFFE8E6E3);
            label = getContext().getString(R.string.explorer_total);
            count = totalAllGames;
            holder.setResults(sumWhite, sumDraws, sumBlack);
            convertView.setBackgroundColor(0x1ABAB6AD);
        } else {
            // Regular move row
            ExplorerMove move = moves.get(position);
            holder.san.setText(move.san);
            holder.san.setTypeface(null, Typeface.BOLD);
            int color = 0xFFE8E6E3;
            ColorTheme theme = ColorTheme.instance();
            if (move.lineType == DroidBook.LINE_GAMBIT_WHITE) color = theme.getColor(ColorTheme.GAMBIT_WHITE);
            else if (move.lineType == DroidBook.LINE_GAMBIT_BLACK) color = theme.getColor(ColorTheme.GAMBIT_BLACK);
            else if (move.lineType == DroidBook.LINE_GAMBIT_MUTUAL) color = theme.getColor(ColorTheme.GAMBIT_MUTUAL);
            holder.san.setTextColor(color);

            label = move.san;
            count = move.totalGames();
            if (count > 0 && totalAllGames > 0) {
                long rounded = Math.round(count * 100d / totalAllGames);
                share = rounded == 0 ? "<1%" : rounded == 100 && count < totalAllGames ? ">99%" : rounded + "%";
            }
            holder.setResults(move.white, move.draws, move.black);
            convertView.setBackgroundColor(0x00000000);
        }

        holder.gamePct.setText(share);
        holder.gamePct.setVisibility(share.isEmpty() ? View.GONE : View.VISIBLE);
        if (count > 0) {
            holder.gameCount.setText(count < 10000 ? String.valueOf(count) :
                    LichessExplorerBook.formatNumber(count));
            label += ", " + getContext().getString(R.string.explorer_hdr_games) + " " + count;
            if (!share.isEmpty()) label += ", " + getContext().getString(R.string.explorer_share, share);
            label += ", " + getContext().getString(R.string.white) + " " + holder.outcomes[0].getText()
                    + ", " + getContext().getString(R.string.explorer_draw) + " " + holder.outcomes[1].getText()
                    + ", " + getContext().getString(R.string.black) + " " + holder.outcomes[2].getText();
        } else {
            boolean line = getItem(position).lineCount > 0;
            holder.gameCount.setText(line ? getContext().getString(R.string.explorer_curated_move) : "—");
            label += ", " + getContext().getString(line ? R.string.explorer_line_hint : R.string.explorer_no_stats);
        }
        convertView.setContentDescription(label);
        return convertView;
    }

    private static class ViewHolder {
        TextView san;
        TextView gamePct;
        TextView gameCount;
        WDLBarView wdlBar;
        TextView[] outcomes;

        void setResults(long white, long draws, long black) {
            int[] pct = OpeningExplorer.percentages(white, draws, black);
            boolean available = pct[0] + pct[1] + pct[2] > 0;
            for (int i = 0; i < outcomes.length; i++)
                outcomes[i].setText(available ? pct[i] + "%" : "");
            wdlBar.setPercentages(pct[0], pct[1], pct[2]);
            wdlBar.setContentDescription(!available ? null :
                    wdlBar.getResources().getString(R.string.explorer_hdr_wdb) + ", " +
                    pct[0] + "% / " + pct[1] + "% / " + pct[2] + "%");
        }
    }
}
