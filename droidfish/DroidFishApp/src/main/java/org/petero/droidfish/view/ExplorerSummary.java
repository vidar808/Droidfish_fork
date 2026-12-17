package org.petero.droidfish.view;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;

import org.petero.droidfish.R;
import org.petero.droidfish.book.LichessExplorerBook;
import org.petero.droidfish.book.OpeningExplorer;
import org.petero.droidfish.book.OpeningExplorer.ExplorerMove;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;

/** A themed, localized study link and observations below the engine lines. */
public final class ExplorerSummary {
    private ExplorerSummary() {}

    public static CharSequence build(Context context, ExplorerResult result, Runnable open) {
        if (result == null || (result.totalGames() == 0 && result.moves.isEmpty())) return null;
        int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        SpannableStringBuilder text = new SpannableStringBuilder();
        text.append(context.getString(R.string.opening_explorer_title)).append(" ›");
        text.setSpan(new StyleSpan(Typeface.BOLD), 0, text.length(), flags);
        text.setSpan(new RelativeSizeSpan(1.15f), 0, text.length(), flags);
        text.setSpan(new ClickableSpan() {
            @Override public void onClick(View widget) { open.run(); }
            @Override public void updateDrawState(TextPaint paint) {
                // Keep the configured foreground, including on light board themes.
                paint.setUnderlineText(true);
            }
        }, 0, text.length(), flags);
        long total = result.totalGames();
        if (total > 0)
            text.append("  ·  ").append(context.getResources().getQuantityString(
                    R.plurals.explorer_source_games, (int)Math.min(total, Integer.MAX_VALUE), count(total)));
        if (result.opening != null && !result.opening.isEmpty())
            text.append('\n').append(result.opening);
        if (total > 0 && !result.moves.isEmpty())
            text.append('\n').append(context.getString(R.string.explorer_hdr_wdb))
                    .append("  ·  ").append(context.getString(R.string.explorer_hdr_games));
        text.setSpan(new TypefaceSpan("sans-serif"), 0, text.length(), flags);
        String line = context.getString(R.string.explorer_curated_move);
        for (ExplorerMove move : result.moves) {
            text.append('\n');
            int start = text.length();
            text.append(move.san);
            text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), flags);
            text.append(details(move, line));
        }
        return text;
    }

    private static String count(long n) {
        return n < 10000 ? Long.toString(n) : LichessExplorerBook.formatNumber(n);
    }

    static String details(ExplorerMove move, String line) {
        StringBuilder s = new StringBuilder();
        if (move.totalGames() > 0) {
            // Align the common two- to four-character moves in the monospace panel.
            for (int i = move.san.length(); i < 4; i++) s.append(' ');
            int[] pct = OpeningExplorer.percentages(move.white, move.draws, move.black);
            s.append("  ").append(pct[0]).append("% / ").append(pct[1]).append("% / ")
                    .append(pct[2]).append("%  ").append(count(move.totalGames()));
        } else if (move.lineCount > 0) {
            s.append("  ").append(line);
        }
        if (move.avgRating > 0) s.append("  ~").append(move.avgRating);
        return s.toString();
    }
}
