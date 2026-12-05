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

package org.petero.droidfish.book;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Leitner-box spaced repetition for repertoire positions. A correct first answer
 *  moves a position up one box and schedules it after that box's interval; a miss
 *  sends it back to box 1, due again within the session. Unseen positions are box 0
 *  and due immediately. */
public final class RepertoireSchedule {
    static final long MINUTE = 60_000L, DAY = 24 * 60 * MINUTE;
    /** Interval after reaching box i (index 0 unused). Box 1 is a same-session retry. */
    static final long[] INTERVALS = {0, 2 * MINUTE, DAY, 3 * DAY, 7 * DAY, 21 * DAY, 60 * DAY};
    static final int MAX_BOX = INTERVALS.length - 1;
    /** Positions at this box or above count as learned. */
    public static final int LEARNED_BOX = 3;

    private static final class Card {
        int box;
        long due;
    }

    private final Map<String, Card> cards = new HashMap<>();

    public int box(String key) {
        Card c = cards.get(key);
        return c == null ? 0 : c.box;
    }

    public long due(String key) {
        Card c = cards.get(key);
        return c == null ? 0 : c.due;
    }

    public boolean isDue(String key, long now) {
        return due(key) <= now;
    }

    private Card card(String key) {
        Card c = cards.get(key);
        if (c == null) {
            c = new Card();
            cards.put(key, c);
        }
        return c;
    }

    public void correct(String key, long now) {
        Card c = card(key);
        c.box = Math.min(MAX_BOX, c.box + 1);
        c.due = now + INTERVALS[c.box];
    }

    public void wrong(String key, long now) {
        Card c = card(key);
        c.box = 1;
        c.due = now + INTERVALS[1];
    }

    public String toJson() {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, Card> e : cards.entrySet())
                o.put(e.getKey(), e.getValue().box + ":" + e.getValue().due);
        } catch (JSONException ignore) {
        }
        return o.toString();
    }

    /** Parse saved progress; unreadable entries are dropped, never fatal. */
    public static RepertoireSchedule fromJson(String json) {
        RepertoireSchedule s = new RepertoireSchedule();
        if (json == null || json.isEmpty()) return s;
        try {
            JSONObject o = new JSONObject(json);
            for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                String key = it.next();
                String[] v = o.optString(key, "").split(":");
                if (v.length != 2) continue;
                try {
                    Card c = new Card();
                    c.box = Math.max(0, Math.min(MAX_BOX, Integer.parseInt(v[0])));
                    c.due = Long.parseLong(v[1]);
                    s.cards.put(key, c);
                } catch (NumberFormatException ignore) {
                }
            }
        } catch (JSONException ignore) {
        }
        return s;
    }
}
