/*
    DroidFish - An Android chess program.
    Copyright (C) 2011  Peter Österlund, peterosterlund2@gmail.com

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

/** Settings controlling opening book usage */
public final class BookOptions {
    public static final String DEFAULT_FILENAME = "local:";
    public String filename = DEFAULT_FILENAME;
    // Snapshot of the selected file. An atomic replacement can keep the same path.
    public String fileVersion = "";

    /** Upgrade the old bundled-book preference without replacing user choices. */
    public static String normalizeFilename(String filename) {
        return filename == null || filename.isEmpty() || "internal:".equals(filename)
                ? DEFAULT_FILENAME : filename;
    }

    public int maxLength = 1000000;
    public boolean preferMainLines = false;
    public boolean tournamentMode = false;
    public double random = 0; // Scale probabilities according to p^(exp(-random))
    /** A selected user book is the only book: no bundled fallback when it has no move. */
    public boolean userBookOnly = false;
    /** How gambit-tagged book moves are chosen: DroidBook.GAMBIT_STYLE_*. */
    public int gambitStyle = 0;

    public boolean lichessExplorerEnabled = false;
    public String lichessExplorerDb = "masters";  // "masters", "lichess", "player"
    public String lichessPlayerName = "";
    public String lichessPlayerColor = "white"; // "white" or "black" (Player database)
    public String lichessApiToken = "";  // Personal API token from lichess.org/account/oauth/token

    public BookOptions() { }

    public BookOptions(BookOptions other) {
        filename = other.filename;
        fileVersion = other.fileVersion;
        maxLength = other.maxLength;
        preferMainLines = other.preferMainLines;
        tournamentMode = other.tournamentMode;
        random = other.random;
        userBookOnly = other.userBookOnly;
        gambitStyle = other.gambitStyle;
        lichessExplorerEnabled = other.lichessExplorerEnabled;
        lichessExplorerDb = other.lichessExplorerDb;
        lichessPlayerName = other.lichessPlayerName;
        lichessPlayerColor = other.lichessPlayerColor;
        lichessApiToken = other.lichessApiToken;
    }

    @Override
    public boolean equals(Object o) {
        if ((o == null) || (o.getClass() != this.getClass()))
            return false;
        BookOptions other = (BookOptions)o;

        return ((filename.equals(other.filename)) &&
                fileVersion.equals(other.fileVersion) &&
                (maxLength == other.maxLength) &&
                (preferMainLines == other.preferMainLines) &&
                (tournamentMode == other.tournamentMode) &&
                (random == other.random) &&
                (userBookOnly == other.userBookOnly) &&
                (gambitStyle == other.gambitStyle) &&
                (lichessExplorerEnabled == other.lichessExplorerEnabled) &&
                (lichessExplorerDb.equals(other.lichessExplorerDb)) &&
                (lichessPlayerName.equals(other.lichessPlayerName)) &&
                (lichessPlayerColor.equals(other.lichessPlayerColor)) &&
                (lichessApiToken.equals(other.lichessApiToken)));
    }

    @Override
    public int hashCode() {
        return 0;
    }
}
