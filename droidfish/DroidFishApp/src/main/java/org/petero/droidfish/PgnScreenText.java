/*
    DroidFish - An Android chess program.
    Copyright (C) 2019  Peter Österlund, peterosterlund2@gmail.com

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

package org.petero.droidfish;

import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.StyleSpan;

import org.petero.droidfish.gamelogic.GameTree.Node;
import org.petero.droidfish.gamelogic.PgnToken;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Renders the visible PGN and its move targets in the same token pass. */
public final class PgnScreenText implements PgnToken.PgnTokenReceiver {
    private SpannableStringBuilder sb = new SpannableStringBuilder();
    private ArrayList<MoveLink> moves = new ArrayList<>();
    private final HashMap<Node, MoveLink> byNode = new HashMap<>();
    private int number, periods, nextId;
    private String pendingComment;
    private boolean variationStart;
    private int prevType = PgnToken.EOF;
    private int nestLevel = 0;
    private boolean col0 = true;
    private final static int indentStep = 15;
    private MoveLink current;
    private boolean upToDate = false;
    private final PGNOptions options;
    private final DroidFish df;

    /** Character positions are valid only for this rendering. The game node survives reflow. */
    public final class MoveLink {
        // A cached accessibility action must never select a move in a newer rendering.
        public final int id = nextId++;
        public final Node node;
        public final int start, end;
        private final int index = moves.size();
        private final int moveNumber = number, depth = nestLevel;
        private final boolean white = periods == 1, starts = variationStart;
        private final String notation, before = pendingComment;
        private String after, annotation;
        private boolean ends;

        private MoveLink(Node node, int start, int end, String notation) {
            this.node = node;
            this.start = start;
            this.end = end;
            this.notation = notation;
        }

        public void activate() {
            if (byNode.get(node) == this)
                df.goNode(node);
        }

        public String description() {
            StringBuilder label = new StringBuilder();
            if (depth > 0)
                label.append(df.getString(starts ? R.string.history_variation_start :
                        R.string.history_variation, depth)).append(", ");
            if (before != null)
                label.append(before).append(", ");
            label.append(df.getString(R.string.history_move, moveNumber,
                    df.getString(white ? R.string.white : R.string.black), spokenNotation(notation)));
            if (annotation != null)
                label.append(", ").append(annotation);
            if (after != null)
                label.append(", ").append(after);
            if (ends)
                label.append(", ").append(df.getString(R.string.history_variation_end));
            return label.toString();
        }
    }

    // The figurine font uses private-use characters, which speech engines cannot pronounce.
    private static final int[] PIECES = {
        R.string.board_king, R.string.board_queen, R.string.board_rook,
        R.string.board_bishop, R.string.board_knight, R.string.board_pawn
    };

    private String spokenNotation(String notation) {
        for (int i = 0; i < PIECES.length; i++) {
            char glyph = (char)(PieceFontInfo.NOTATION_KING + i);
            if (notation.indexOf(glyph) >= 0)
                notation = notation.replace(Character.toString(glyph), df.getString(PIECES[i]) + " ");
        }
        return notation;
    }

    PgnScreenText(DroidFish df, PGNOptions options) {
        this.df = df;
        this.options = options;
    }

    public final CharSequence getText() {
        return sb;
    }

    List<MoveLink> moves() {
        return moves;
    }

    int selectedIndex() {
        return current == null ? -1 : current.index;
    }

    @Override
    public boolean isUpToDate() {
        return upToDate;
    }

    private int paraStart = 0;
    private int paraIndent = 0;
    private boolean paraBold = false;

    private void newLine() {
        newLine(false);
    }

    private void newLine(boolean eof) {
        if (!col0) {
            if (paraIndent > 0) {
                int paraEnd = sb.length();
                int indent = paraIndent * indentStep;
                sb.setSpan(new LeadingMarginSpan.Standard(indent), paraStart, paraEnd,
                           Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (paraBold) {
                int paraEnd = sb.length();
                sb.setSpan(new StyleSpan(Typeface.BOLD), paraStart, paraEnd,
                           Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (!eof)
                sb.append('\n');
            paraStart = sb.length();
            paraIndent = nestLevel;
            paraBold = false;
        }
        col0 = true;
    }

    private boolean pendingNewLine = false;

    @Override
    public void processToken(Node node, int type, String token) {
        if (    (prevType == PgnToken.RIGHT_BRACKET) &&
                (type != PgnToken.LEFT_BRACKET))  {
            if (options.view.headers) {
                col0 = false;
                newLine();
            } else {
                sb.clear();
                paraBold = false;
            }
        }
        if (pendingNewLine) {
            if (type != PgnToken.RIGHT_PAREN) {
                newLine();
                pendingNewLine = false;
            }
        }
        switch (type) {
        case PgnToken.STRING:
            sb.append(" \"");
            sb.append(token);
            sb.append('"');
            break;
        case PgnToken.INTEGER:
            // The walker always numbers White and explicitly numbers Black
            // at a line start. An unnumbered reply belongs to the same pair.
            number = Integer.parseInt(token);
            periods = 0;
            if (    (prevType != PgnToken.LEFT_PAREN) &&
                    (prevType != PgnToken.RIGHT_BRACKET) && !col0)
                sb.append(' ');
            sb.append(token);
            col0 = false;
            break;
        case PgnToken.PERIOD:
            periods++;
            sb.append('.');
            col0 = false;
            break;
        case PgnToken.ASTERISK:      sb.append(" *");  col0 = false; break;
        case PgnToken.LEFT_BRACKET:  sb.append('[');   col0 = false; break;
        case PgnToken.RIGHT_BRACKET: sb.append("]\n"); col0 = false; break;
        case PgnToken.LEFT_PAREN:
            variationStart = true;
            nestLevel++;
            if (col0)
                paraIndent++;
            newLine();
            sb.append('(');
            col0 = false;
            break;
        case PgnToken.RIGHT_PAREN:
            if (!moves.isEmpty())
                moves.get(moves.size() - 1).ends = true;
            sb.append(')');
            nestLevel--;
            pendingNewLine = true;
            break;
        case PgnToken.NAG: {
            int nag = Integer.parseInt(token);
            String glyph = Node.nagStr(nag);
            sb.append(glyph);
            MoveLink link = byNode.get(node);
            if (link != null && !glyph.isEmpty())
                link.annotation = nag >= 1 && nag <= 6
                        ? df.getResources().getStringArray(R.array.history_annotations)[nag - 1]
                        : glyph.trim();
            col0 = false;
            break;
        }
        case PgnToken.SYMBOL: {
            if ((prevType != PgnToken.RIGHT_BRACKET) && (prevType != PgnToken.LEFT_BRACKET) && !col0)
                sb.append(' ');
            int l0 = sb.length();
            sb.append(token);
            int l1 = sb.length();
            // Tag names and the result are symbols too, with no move node.
            if (node != null) {
                MoveLink link = new MoveLink(node, l0, l1, token);
                moves.add(link);
                byNode.put(node, link);
                variationStart = false;
                periods = 0;
                pendingComment = null;
            }
            col0 = false;
            if (nestLevel == 0)
                paraBold = true;
            break;
        }
        case PgnToken.COMMENT:
            if (prevType != PgnToken.RIGHT_BRACKET) {
                if (nestLevel == 0) {
                    nestLevel++;
                    newLine();
                    nestLevel--;
                } else {
                    if ((prevType != PgnToken.LEFT_PAREN) && !col0)
                        sb.append(' ');
                }
            }
            int l0 = sb.length();
            String comment = token.replaceAll("[ \t\r\n]+", " ").trim();
            sb.append(comment);
            int l1 = sb.length();
            MoveLink link = byNode.get(node);
            if (link == null)
                pendingComment = comment;
            else
                link.after = comment;
            int color = ColorTheme.instance().getColor(ColorTheme.PGN_COMMENT);
            sb.setSpan(new ForegroundColorSpan(color), l0, l1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            col0 = false;
            if (nestLevel == 0)
                newLine();
            break;
        case PgnToken.EOF:
            newLine(true);
            upToDate = true;
            break;
        }
        prevType = type;
    }

    @Override
    public void clear() {
        sb = new SpannableStringBuilder();
        moves = new ArrayList<>();
        byNode.clear();
        current = null;
        pendingComment = null;
        variationStart = false;
        number = periods = 0;
        prevType = PgnToken.EOF;
        nestLevel = 0;
        col0 = true;
        paraStart = 0;
        paraIndent = 0;
        paraBold = false;
        pendingNewLine = false;

        upToDate = false;
    }

    private BackgroundColorSpan bgSpan = new BackgroundColorSpan(0xff888888);

    @Override
    public void setCurrent(Node node) {
        sb.removeSpan(bgSpan);
        current = byNode.get(node);
        if (current == null && node != null)
            current = byNode.get(node.getParent());
        if (current != null) {
            int color = ColorTheme.instance().getColor(ColorTheme.CURRENT_MOVE);
            bgSpan = new BackgroundColorSpan(color);
            sb.setSpan(bgSpan, current.start, current.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
}
