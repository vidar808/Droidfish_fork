package org.petero.droidfish.book;

import org.junit.Test;
import static org.junit.Assert.*;

public class BookOptionsTest {
    @Test public void newInstallUsesUnifiedOfflineBook() {
        assertEquals("local:", new BookOptions().filename);
    }

    @Test public void legacyAndMissingSelectionsMigrate() {
        assertEquals("local:", BookOptions.normalizeFilename("internal:"));
        assertEquals("local:", BookOptions.normalizeFilename(""));
        assertEquals("local:", BookOptions.normalizeFilename(null));
    }

    @Test public void explicitUserChoicesSurviveMigration() {
        for (String file : new String[]{"/storage/emulated/0/DroidFish/book/my.bin", "my.ctg", "my.abk",
                "imported:", "nobook:", "eco:", "lichess:", "local:"})
            assertEquals(file, BookOptions.normalizeFilename(file));
    }

    @Test public void samePathReplacementInvalidatesThePreviousSelection() {
        BookOptions original = new BookOptions();
        original.filename = "imported:";
        original.fileVersion = "one";
        BookOptions copy = new BookOptions(original);
        assertEquals(original, copy);
        copy.fileVersion = "two";
        assertNotEquals(original, copy);
        assertEquals("one", original.fileVersion);
    }

    @Test public void copyingDoesNotOverwriteTheSelectedUserBook() {
        BookOptions original = new BookOptions();
        original.filename = "imported:";
        BookOptions copy = new BookOptions(original);
        assertEquals(original, copy);
        copy.filename = "local:";
        assertEquals("imported:", original.filename);
    }
}
