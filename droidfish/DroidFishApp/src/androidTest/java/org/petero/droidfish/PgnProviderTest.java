package org.petero.droidfish;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.petero.droidfish.activities.util.PGNFile;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.*;

/** A real ContentResolver with a local provider and controlled descriptor failures. */
@SdkSuppress(minSdkVersion = 29)
public class PgnProviderTest {
    private static final String A = "[Event \"Café\"]\n\n1. e4 e5 (1... c6 {note}) *\n\n";
    private static final String B = "[Event \"Second\"]\n\n1. d4 d5 *\n\n";
    private static final Uri DOC = Uri.parse("content://pgn.test/games.pgn");
    private File source, document, local;
    private Context context;
    private boolean readOnly, revoked, incomplete, wrongReadback, hiddenSize;
    private int outputOpens;

    private final ContentProvider provider = new ContentProvider() {
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "application/x-chess-pgn"; }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new AssertionError(); }
        @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new AssertionError(); }
        @Override public int delete(Uri uri, String s, String[] a) { throw new AssertionError(); }

        @Override public Cursor query(Uri uri, String[] columns, String s, String[] a, String order) {
            if ("denied".equals(uri.getLastPathSegment()))
                throw new SecurityException("no grant");
            MatrixCursor c = new MatrixCursor(columns);
            if (OpenableColumns.SIZE.equals(columns[0]))
                c.addRow(new Object[]{hiddenSize ? null : document.length() + (incomplete ? 1 : 0)});
            else
                c.addRow(new Object[]{local.getName()});
            return c;
        }

        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            if (revoked) throw new SecurityException("grant lost after query");
            if (mode.equals("r"))
                return ParcelFileDescriptor.open(wrongReadback ? source : document,
                        ParcelFileDescriptor.MODE_READ_ONLY);
            assertEquals("rw", mode);
            if (readOnly) throw new FileNotFoundException("read only");
            outputOpens++;
            return ParcelFileDescriptor.open(document, ParcelFileDescriptor.MODE_READ_WRITE);
        }
    };

    @Before public void create() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ContentResolver resolver = ContentResolver.wrap(provider);
        context = new ContextWrapper(app) {
            @Override public ContentResolver getContentResolver() { return resolver; }
        };
        source = File.createTempFile("source", ".pgn", context.getCacheDir());
        document = File.createTempFile("destination", ".pgn", context.getCacheDir());
        local = new File(new File(FileUtil.storageRoot(), StorageImport.PGN), source.getName());
        assertFalse(local.exists());
        write(source, A + B);
    }

    @After public void clean() {
        for (File f : new File[]{source, document, local})
            if (f != null && f.exists()) assertTrue(f.delete());
    }

    private static void write(File f, String pgn) throws IOException {
        TestFiles.write(f, pgn.getBytes(StandardCharsets.UTF_8));
    }

    private void expectFailure() {
        try {
            StorageImport.writeText(context, DOC, A);
            fail("Unexpected export success");
        } catch (IOException expected) { }
    }

    @Test public void verifySingleGameAndEntireCollection() throws Exception {
        StorageImport.writeText(context, DOC, A);
        assertEquals(A, new String(TestFiles.read(document), StandardCharsets.UTF_8));
        write(document, "");
        StorageImport.exportFile(context, DOC, source);
        assertArrayEquals(TestFiles.read(source), TestFiles.read(document));
        PGNFile pgn = new PGNFile(DOC, context.getContentResolver());
        PGNFile.GameInfo second = pgn.getGameInfo(-1).get(1);
        assertEquals(B, pgn.readOneGame(second));
        write(document, A + B.substring(0, 10));
        assertNull(pgn.readOneGame(second));
    }

    @Test public void nonemptyProviderSurvivesWithOrWithoutSizeMetadata() throws Exception {
        write(document, A + B);
        expectFailure();
        assertEquals(0, outputOpens);
        hiddenSize = true;
        expectFailure();
        assertEquals(1, outputOpens);
        PGNFile pgn = new PGNFile(DOC, context.getContentResolver());
        PGNFile.GameInfo first = pgn.getGameInfo(-1).get(0);
        assertFalse(pgn.appendPGN(B, true));
        assertFalse(pgn.replacePGN(B, first, true));
        assertFalse(pgn.deleteGame(first, null));
        assertFalse(pgn.delete());
        assertArrayEquals(TestFiles.read(source), TestFiles.read(document));
    }

    @Test public void readOnlyAndRevokedAccessAreReported() throws Exception {
        readOnly = true;
        expectFailure();
        readOnly = false;
        revoked = true;
        expectFailure();
        StorageImport.Result r = StorageImport.importAll(context, Arrays.asList(DOC));
        assertEquals(1, r.failed);
        assertFalse(local.exists());
        assertEquals(0, outputOpens);
        assertEquals(0, document.length());
    }

    @Test public void wrongBytesAfterCloseAreNotSuccess() throws Exception {
        write(source, A.replace("c6", "d6"));
        wrongReadback = true;
        expectFailure();
        assertEquals(1, outputOpens);
        assertEquals(source.length(), document.length());
    }

    @Test public void incompleteInputKeepsOriginalAndBatchContinuesAfterDenial() throws Exception {
        write(document, B);
        incomplete = true;
        try {
            StorageImport.copy(context, DOC, source, false);
            fail("Unexpected import success");
        } catch (IOException expected) { }
        assertEquals(A + B, new String(TestFiles.read(source), StandardCharsets.UTF_8));
        incomplete = false;
        StorageImport.Result r = StorageImport.importAll(context, Arrays.asList(
                DOC.buildUpon().appendPath("denied").build(), null, DOC));
        assertEquals(2, r.failed);
        assertEquals(1, r.imported);
        assertArrayEquals(TestFiles.read(document), TestFiles.read(local));
    }
}
