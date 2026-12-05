package org.petero.droidfish;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import android.preference.PreferenceManager;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.TextIO;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;

import static org.junit.Assert.*;

/** Service-visible square semantics and the real controller's keyboard move path. */
public class BoardAccessibilityTest extends BoardTestFixture {
    @Test public void squaresSelectionLegalMovesAndFlip() throws Exception {
        main(() -> {
            AccessibilityNodeProvider provider = board.getAccessibilityNodeProvider();
            assertNotNull(provider);
            AccessibilityNodeInfo root = provider.createAccessibilityNodeInfo(-1);
            assertEquals(64, root.getChildCount());
            root.recycle();
            for (boolean flipped : new boolean[]{false, true}) {
                reset(flipped);
                AccessibilityNodeInfo pawn = provider.createAccessibilityNodeInfo(sq("e2"));
                assertTrue(pawn.getContentDescription().toString().toLowerCase().contains("white pawn"));
                assertTrue(pawn.isClickable());
                Rect source = new Rect();
                pawn.getBoundsInParent(source);
                pawn.recycle();
                assertTrue(provider.performAction(sq("e2"), AccessibilityNodeInfo.ACTION_CLICK, null));
                pawn = provider.createAccessibilityNodeInfo(sq("e2"));
                assertTrue(pawn.isSelected());
                pawn.recycle();
                AccessibilityNodeInfo destination = provider.createAccessibilityNodeInfo(sq("e4"));
                assertTrue(destination.getContentDescription().toString().contains("legal destination"));
                Rect target = new Rect();
                destination.getBoundsInParent(target);
                destination.recycle();
                assertEquals(source.centerX(), target.centerX());
                assertEquals(flipped ? 2 * board.sqSize : -2 * board.sqSize,
                        target.centerY() - source.centerY());
                assertTrue(provider.performAction(sq("e4"), AccessibilityNodeInfo.ACTION_CLICK, null));
                assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
                assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
                destination = provider.createAccessibilityNodeInfo(sq("e4"));
                assertFalse("last-move highlight is not user selection", destination.isSelected());
                assertFalse(destination.getContentDescription().toString().contains("legal destination"));
                destination.recycle();
            }
        });
    }

    @Test public void keyboardMovesFollowBothOrientations() throws Exception {
        main(() -> {
            AccessibilityNodeProvider provider = board.getAccessibilityNodeProvider();
            for (boolean flipped : new boolean[]{false, true}) {
                reset(flipped);
                board.requestFocus();
                assertTrue(provider.performAction(sq("e2"), AccessibilityNodeInfo.ACTION_FOCUS, null));
                key(KeyEvent.KEYCODE_SPACE);
                assertEquals(sq("e2"), board.selectedSquare);
                int direction = flipped ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                key(direction);
                key(direction);
                key(KeyEvent.KEYCODE_ENTER);
                assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
                assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
            }
        });
    }

    @Test public void illegalMoveIsRejectedByController() throws Exception {
        main(() -> {
            reset(false);
            AccessibilityNodeProvider p = board.getAccessibilityNodeProvider();
            p.performAction(sq("e2"), AccessibilityNodeInfo.ACTION_CLICK, null);
            p.performAction(sq("e5"), AccessibilityNodeInfo.ACTION_CLICK, null);
            assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e2")));
            assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e5")));
            assertTrue(board.pos.whiteMove);
        });
    }

    private void key(int code) {
        assertTrue(board.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code)));
        board.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }
}

/** A disposable game; preferences are restored even after a failing assertion. */
class BoardTestFixture {
    Instrumentation instrumentation;
    UiAutomation automation;
    DroidFish activity;
    ChessBoardPlay board;
    SharedPreferences preferences;
    Map<String, ?> previous;

    @Before public void launch() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        // Keep actual services alive for TalkBackBoardTest.
        automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        Context context = instrumentation.getTargetContext();
        try (ParcelFileDescriptor pfd = automation.executeShellCommand(
                "appops set " + context.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
             InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        }
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previous = preferences.getAll();
        preferences.edit().putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS))
                .putBoolean("guideShowOnStart", false).putString("bookFile", "nobook:")
                .putBoolean("oneTouchMoves", false).putBoolean("autoSwapSides", false)
                .putBoolean("boardFlipped", false).remove("gameState").commit();
        activity = (DroidFish)instrumentation.startActivitySync(
                new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        main(() -> {
            board = activity.findViewById(R.id.chessboard);
            reset(false);
        });
        instrumentation.waitForIdleSync();
    }

    static int sq(String square) { return TextIO.getSquare(square); }

    void reset(boolean flipped) {
        try { activity.ctrl.setFENOrPGN(TextIO.startPosFEN, false); }
        catch (Exception e) { throw new AssertionError(e); }
        board.setFlipped(flipped);
        board.setSelection(-1);
        board.oneTouchMoves = false;
    }

    void main(Runnable action) { instrumentation.runOnMainSync(action); }

    @After public void cleanup() {
        if (instrumentation == null) return;
        main(() -> { if (activity != null) activity.finish(); });
        instrumentation.waitForIdleSync();
        if (previous != null) {
            SharedPreferences.Editor e = preferences.edit().clear();
            for (Map.Entry<String, ?> item : previous.entrySet()) {
                Object v = item.getValue();
                if (v instanceof String) e.putString(item.getKey(), (String)v);
                else if (v instanceof Boolean) e.putBoolean(item.getKey(), (Boolean)v);
                else if (v instanceof Integer) e.putInt(item.getKey(), (Integer)v);
                else if (v instanceof Long) e.putLong(item.getKey(), (Long)v);
                else if (v instanceof Float) e.putFloat(item.getKey(), (Float)v);
                else if (v instanceof java.util.Set)
                    e.putStringSet(item.getKey(), new HashSet<>((java.util.Set<String>)v));
            }
            e.commit();
        }
    }
}
