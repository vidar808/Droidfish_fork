package org.petero.droidfish;

import android.content.Context;
import android.content.Intent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.activities.EditBoard;
import org.petero.droidfish.activities.util.ChessBoardEdit;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class GameContinuityTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void editorRecreationKeepsInvalidDraftAndTool() {
        Intent intent = new Intent(context, EditBoard.class).setAction(TextIO.startPosFEN);
        try (ActivityScenario<EditBoard> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(editor -> {
                ChessBoardEdit board = editor.findViewById(R.id.eb_chessboard);
                Position draft = new Position(board.pos);
                draft.setPiece(TextIO.getSquare("e1"), Piece.EMPTY);
                draft.setWhiteMove(false);
                draft.setEpSquare(TextIO.getSquare("c3"));
                draft.halfMoveClock = 11;
                draft.fullMoveCounter = 37;
                board.setPosition(draft);
                assertTrue(board.getAccessibilityNodeProvider().performAction(64 + Piece.WKING,
                        AccessibilityNodeInfo.ACTION_CLICK, null));
            });
            scenario.recreate();
            scenario.onActivity(editor -> {
                ChessBoardEdit board = editor.findViewById(R.id.eb_chessboard);
                assertEquals(Piece.EMPTY, board.pos.getPiece(TextIO.getSquare("e1")));
                assertFalse(board.pos.whiteMove);
                assertTrue(board.pos.h1Castle());
                assertEquals(TextIO.getSquare("c3"), board.pos.getEpSquare());
                assertEquals(11, board.pos.halfMoveClock);
                assertEquals(37, board.pos.fullMoveCounter);
                assertEquals(-2 - Piece.WKING, board.selectedSquare);
                TextView status = editor.findViewById(R.id.eb_status);
                assertFalse(status.getText().toString().isEmpty());
                assertTrue(board.getAccessibilityNodeProvider().performAction(TextIO.getSquare("e1"),
                        AccessibilityNodeInfo.ACTION_CLICK, null));
                assertEquals(Piece.WKING, board.pos.getPiece(TextIO.getSquare("e1")));
                assertEquals("", status.getText().toString());
            });
        }
    }
}
