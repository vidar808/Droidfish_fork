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

package org.petero.droidfish.activities;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.net.Uri;
import android.widget.Toast;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import org.petero.droidfish.ColorTheme;
import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.R;
import org.petero.droidfish.activities.util.ChessBoardExplorer;
import org.petero.droidfish.activities.util.ExplorerMoveAdapter;
import org.petero.droidfish.book.BookOptions;
import org.petero.droidfish.book.LichessExplorerBook;
import org.petero.droidfish.book.OpeningExplorer;
import org.petero.droidfish.book.OpeningExplorer.ExplorerMove;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;
import org.petero.droidfish.book.LocalExplorerBook;
import org.petero.droidfish.book.LocalBookDatabase;
import org.petero.droidfish.book.LocalBookImporter;
import org.petero.droidfish.book.UserBookFiles;
import org.petero.droidfish.gamelogic.ChessParseError;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.gamelogic.UndoInfo;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline opening study with explicitly selected optional online sources. */
public class OpeningExplorerActivity extends Activity {
    private ChessBoardExplorer board;
    private TextView tabLocal, tabImported, tabMasters, tabLichess, tabPlayer;
    private String sourceInfo;
    private TextView openingNameView;
    private TextView movePathView;
    private ListView moveListView;
    private TextView statusText;
    private Button btnBack, btnForward;

    private LichessExplorerBook explorerBook;
    private LocalExplorerBook localBook, importedBook;
    private Button importButton, useBookButton;
    private final ExecutorService importExecutor = Executors.newSingleThreadExecutor();
    private static final int IMPORT_BOOK = 1701;
    /** Intent extra: open the file picker immediately (from Select opening book). */
    public static final String EXTRA_START_IMPORT = "startBookImport";
    /** The board and Settings should get control back when their picker is dismissed. */
    public static final String EXTRA_RETURN_AFTER_IMPORT = "returnAfterBookImport";
    /** Optional starting FEN followed by the UCI moves to the board position. */
    public static final String EXTRA_LINE = "explorerLine";
    private boolean importing;
    private ExplorerMoveAdapter adapter;
    private ExplorerResult displayedResult;

    private ArrayList<Position> posHistory;
    private ArrayList<Move> moveHistory;
    private int currentIndex;

    private String playerName = "";
    private String playerColor = "white";
    private String apiToken = "";
    private boolean boardFlipped = false;
    private int selectedDbIndex = 0;

    // Touch handling for board
    private int touchDownSq = -1;
    private float touchDownX, touchDownY;
    private boolean isDrag;
    private static final float SWIPE_THRESHOLD_DP = 40;

    private static final String[] DB_VALUES = {"local", "imported", "masters", "lichess", "player"};
    private static final int COLOR_TAB_ACTIVE   = 0xFF99DECE;
    private static final int COLOR_TAB_INACTIVE = 0xFFBAB6AD;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(DroidFishApp.setLanguage(base, false));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ColorTheme.instance().readColors(PreferenceManager.getDefaultSharedPreferences(this));
        setContentView(R.layout.activity_opening_explorer);

        board = findViewById(R.id.explorerBoard);
        tabLocal = findViewById(R.id.tabLocal);
        tabImported = findViewById(R.id.tabImported);
        findViewById(R.id.explorerSource).setOnClickListener(v -> showSourceInfo());
        importButton = findViewById(R.id.btnImportBook);
        useBookButton = findViewById(R.id.btnUseBook);
        useBookButton.setOnClickListener(v -> useSelectedBookForPlay());
        tabMasters = findViewById(R.id.tabMasters);
        tabLichess = findViewById(R.id.tabLichess);
        tabPlayer = findViewById(R.id.tabPlayer);
        openingNameView = findViewById(R.id.openingName);
        movePathView = findViewById(R.id.movePath);
        findViewById(R.id.explorerLine).setOnClickListener(v -> {
            AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(openingNameView.getText())
                    .setMessage(currentIndex > 0 ? movePathView.getText() : sourceInfo)
                    .setPositiveButton(android.R.string.ok, null);
            if (currentIndex > 0)
                dialog.setNeutralButton(R.string.explorer_start, (d, which) -> goTo(0));
            dialog.show();
        });
        moveListView = findViewById(R.id.moveList);
        statusText = findViewById(R.id.statusText);
        btnBack = findViewById(R.id.btnBack);
        btnForward = findViewById(R.id.btnForward);

        board.highlightLastMove = true;

        // Parse intent extras
        String initialSource = getIntent().getStringExtra("explorerSource");
        if (initialSource == null) initialSource = "local";
        playerName = getIntent().getStringExtra("playerName");
        if (playerName == null)
            playerName = "";
        playerColor = getIntent().getStringExtra("playerColor");
        if (playerColor == null)
            playerColor = "white";
        apiToken = getIntent().getStringExtra("lichessApiToken");
        if (apiToken == null)
            apiToken = "";
        boardFlipped = getIntent().getBooleanExtra("flipped", false);
        board.setFlipped(boardFlipped);

        // Determine initial db index
        for (int i = 0; i < DB_VALUES.length; i++) {
            if (DB_VALUES[i].equals(initialSource)) { selectedDbIndex = i; break; }
        }

        loadLine(getIntent().getStringArrayListExtra(EXTRA_LINE));

        // Database tab buttons
        tabLocal.setOnClickListener(v -> selectDb(0));
        tabImported.setOnClickListener(v -> selectDb(1));
        tabMasters.setOnClickListener(v -> selectDb(2));
        tabLichess.setOnClickListener(v -> selectDb(3));
        tabPlayer.setOnClickListener(v -> selectDb(4));
        importButton.setOnClickListener(v -> chooseImport());
        updateTabAppearance();

        // Explorer book
        explorerBook = new LichessExplorerBook();
        localBook = new LocalExplorerBook();
        importedBook = new LocalExplorerBook(true);
        Runnable ready = () -> runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) refreshExplorer();
        });
        explorerBook.setOnDataReady(ready);
        localBook.setOnDataReady(ready);
        importedBook.setOnDataReady(ready);
        setupExplorerOptions(DB_VALUES[selectedDbIndex]);

        // Move list adapter
        ArrayList<ExplorerMove> moveData = new ArrayList<>();
        adapter = new ExplorerMoveAdapter(this, moveData);
        moveListView.setOnItemClickListener((parent, view, position, id) ->
            onMoveRowClick(position));

        // Navigation buttons
        btnBack.setOnClickListener(v -> goBack());
        btnForward.setOnClickListener(v -> goForward());

        // Board touch: tap-to-move + drag + horizontal swipe for back/forward
        final float swipeThresholdPx = SWIPE_THRESHOLD_DP * getResources().getDisplayMetrics().density;
        board.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDownSq = board.eventToSquare(event);
                touchDownX = event.getX();
                touchDownY = event.getY();
                isDrag = false;
                if (board.isValidDragSquare(touchDownSq))
                    board.setDragState(touchDownSq, (int)event.getX(), (int)event.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - touchDownX;
                float dy = event.getY() - touchDownY;
                if (!isDrag && Math.abs(dx) > swipeThresholdPx && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    isDrag = true;
                    board.setDragState(-1, 0, 0);
                }
                if (!isDrag && board.isValidDragSquare(touchDownSq)) {
                    int sq = board.eventToSquare(event);
                    if (sq != touchDownSq)
                        board.setDragState(touchDownSq, (int)event.getX(), (int)event.getY());
                }
                return true;
            case MotionEvent.ACTION_UP:
                board.setDragState(-1, 0, 0);
                if (isDrag) {
                    float swipeDx = event.getX() - touchDownX;
                    if (swipeDx > swipeThresholdPx)
                        goForward();
                    else if (swipeDx < -swipeThresholdPx)
                        goBack();
                } else {
                    int sq = board.eventToSquare(event);
                    if (touchDownSq >= 0 && sq >= 0 && sq != touchDownSq &&
                            board.isValidDragSquare(touchDownSq)) {
                        Move m = new Move(touchDownSq, sq, Piece.EMPTY);
                        applyBoardMove(m);
                    } else {
                        Move m = board.mousePressed(sq);
                        if (m != null)
                            applyBoardMove(m);
                    }
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                board.setDragState(-1, 0, 0);
                return true;
            }
            return false;
        });

        // Initial state
        updateBoard();
        updateMovePath();
        refreshExplorer();
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_START_IMPORT, false))
            chooseImport();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (explorerBook != null)
            explorerBook.shutdown();
        if (localBook != null) localBook.shutdown();
        if (importedBook != null) importedBook.shutdown();
        importExecutor.shutdownNow();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("currentIndex", currentIndex);
        outState.putBoolean("flipped", boardFlipped);
        outState.putInt("dbIndex", selectedDbIndex);
        outState.putString("playerName", playerName);
        outState.putString("playerColor", playerColor);
        outState.putString("apiToken", apiToken);
        ArrayList<String> fens = new ArrayList<>();
        for (Position p : posHistory)
            fens.add(TextIO.toFEN(p));
        outState.putStringArrayList("posHistory", fens);
        ArrayList<String> uciMoves = new ArrayList<>();
        for (Move m : moveHistory)
            uciMoves.add(TextIO.moveToUCIString(m));
        outState.putStringArrayList("moveHistory", uciMoves);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if (savedInstanceState == null)
            return;

        boardFlipped = savedInstanceState.getBoolean("flipped", false);
        board.setFlipped(boardFlipped);
        playerName = savedInstanceState.getString("playerName", "");
        playerColor = savedInstanceState.getString("playerColor", "white");
        apiToken = savedInstanceState.getString("apiToken", "");
        selectedDbIndex = savedInstanceState.getInt("dbIndex", 0);
        if (selectedDbIndex < 0 || selectedDbIndex >= DB_VALUES.length) selectedDbIndex = 0;
        updateTabAppearance();

        ArrayList<String> fens = savedInstanceState.getStringArrayList("posHistory");
        ArrayList<String> uciMoves = savedInstanceState.getStringArrayList("moveHistory");
        if (fens != null && fens.size() > 0) {
            posHistory.clear();
            for (String f : fens) {
                try { posHistory.add(TextIO.readFEN(f)); }
                catch (ChessParseError ignored) { }
            }
        }
        if (uciMoves != null) {
            moveHistory.clear();
            for (String u : uciMoves) {
                Move m = TextIO.UCIstringToMove(u);
                if (m != null) moveHistory.add(m);
            }
        }
        currentIndex = savedInstanceState.getInt("currentIndex", 0);
        if (currentIndex >= posHistory.size())
            currentIndex = posHistory.size() - 1;

        setupExplorerOptions(DB_VALUES[selectedDbIndex]);
        updateBoard();
        updateMovePath();
        refreshExplorer();
    }

    private void selectDb(int index) {
        if (index == selectedDbIndex)
            return;
        selectedDbIndex = index;
        updateTabAppearance();
        setupExplorerOptions(DB_VALUES[index]);
        refreshExplorer();
    }

    private void updateTabAppearance() {
        TextView[] tabs = {tabLocal, tabImported, tabMasters, tabLichess, tabPlayer};
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setSelected(i == selectedDbIndex);
            if (i == selectedDbIndex) {
                tabs[i].setTextColor(COLOR_TAB_ACTIVE);
                tabs[i].setTypeface(null, Typeface.BOLD);
            } else {
                tabs[i].setTextColor(COLOR_TAB_INACTIVE);
                tabs[i].setTypeface(null, Typeface.NORMAL);
            }
        }
        TextView selected = tabs[selectedDbIndex];
        selected.post(() -> selected.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, selected.getWidth(), selected.getHeight()), true));
    }

    private void setupExplorerOptions(String db) {
        BookOptions opts = new BookOptions();
        opts.lichessExplorerEnabled = !db.equals("local") && !db.equals("imported");
        opts.lichessExplorerDb = db;
        opts.lichessPlayerName = playerName;
        opts.lichessPlayerColor = playerColor;
        opts.lichessApiToken = apiToken;
        explorerBook.setOptions(opts);
    }

    private Position currentPos() {
        return posHistory.get(currentIndex);
    }

    private void loadLine(ArrayList<String> line) {
        posHistory = new ArrayList<>();
        moveHistory = new ArrayList<>();
        if (line != null && !line.isEmpty()) {
            try {
                posHistory.add(TextIO.readFEN(line.get(0)));
                for (int i = 1; i < line.size(); i++) {
                    Move m = TextIO.UCIstringToMove(line.get(i));
                    if (m == null || !new MoveGen().legalMoves(currentPos()).contains(m))
                        break;
                    appendMove(m);
                }
                if (posHistory.size() == line.size()) return;
            } catch (ChessParseError ignored) { }
            // Never present a partially reconstructed line as the requested position.
            posHistory.clear();
            moveHistory.clear();
            currentIndex = 0;
        }
        try {
            posHistory.add(TextIO.readFEN(TextIO.startPosFEN));
        } catch (ChessParseError e) {
            throw new IllegalStateException(e);
        }
    }

    private void applyBoardMove(Move move) {
        Position pos = currentPos();
        ArrayList<Move> legalMoves = new MoveGen().legalMoves(pos);
        Move legalMatch = null;
        for (Move lm : legalMoves) {
            if (lm.from == move.from && lm.to == move.to) {
                if (move.promoteTo != Piece.EMPTY) {
                    if (lm.promoteTo == move.promoteTo) { legalMatch = lm; break; }
                } else {
                    if (legalMatch == null) legalMatch = lm;
                }
            }
        }
        if (legalMatch == null) return;
        applyMove(legalMatch);
    }

    private void applyMove(Move legalMatch) {
        // Truncate forward history
        while (posHistory.size() > currentIndex + 1)
            posHistory.remove(posHistory.size() - 1);
        while (moveHistory.size() > currentIndex)
            moveHistory.remove(moveHistory.size() - 1);

        appendMove(legalMatch);
        updateBoard();
        updateMovePath();
        refreshExplorer();
    }

    private void appendMove(Move move) {
        Position next = new Position(currentPos());
        next.makeMove(move, new UndoInfo());
        TextIO.fixupEPSquare(next);
        moveHistory.add(move);
        posHistory.add(next);
        currentIndex++;
    }

    private void refreshExplorer() {
        updatePlayButton();
        updateNavButtons();
        if (selectedDbIndex >= 2)
            sourceInfo = getString(R.string.explorer_online_description);
        if (selectedDbIndex >= 2 && apiToken.isEmpty()) {
            showStatus(getString(R.string.explorer_api_token_required));
            return;
        }
        if (selectedDbIndex == 1 && !LocalBookDatabase.importedFile(this).isFile()) {
            sourceInfo = getString(R.string.explorer_import_help);
            showStatus(sourceInfo);
            return;
        }
        if (DB_VALUES[selectedDbIndex].equals("player") && playerName.isEmpty()) {
            showStatus(getString(R.string.explorer_player_name_required));
            return;
        }
        OpeningExplorer provider = selectedDbIndex == 0 ? localBook : selectedDbIndex == 1 ? importedBook : explorerBook;
        ExplorerResult result = provider.getExplorerResult(currentPos());
        if (selectedDbIndex < 2) {
            LocalExplorerBook selected = selectedDbIndex == 0 ? localBook : importedBook;
            boolean strict = PreferenceManager.getDefaultSharedPreferences(this)
                    .getBoolean("bookUserOnly", false);
            String detail = getString(selectedDbIndex == 0 ? R.string.explorer_local_description
                    : strict ? R.string.book_strict_description : R.string.explorer_imported_description);
            sourceInfo = selected.getDescription().isEmpty() ? detail : selected.getDescription() + "\n" + detail;
            if (!selected.getError().isEmpty()) {
                showStatus(getString(R.string.explorer_book_error, selected.getError()));
                return;
            }
        }
        if (result == null) {
            showStatus(getString(R.string.explorer_loading));
            return;
        }
        if (result.moves.isEmpty()) {
            showStatus(getString(selectedDbIndex < 2 ? R.string.explorer_local_no_data : R.string.explorer_no_data));
        } else {
            statusText.setVisibility(View.GONE);
            moveListView.setVisibility(View.VISIBLE);
            findViewById(R.id.explorerColumns).setVisibility(View.VISIBLE);
            if (displayedResult != result) {
                // ListView otherwise restores the previous position's scroll offset.
                // Repeated ready callbacks for the same result must not interrupt browsing.
                displayedResult = result;
                adapter.updateMoves(result);
                moveListView.setAdapter(adapter);
            }
            updateMoveArrows(result);
        }
        openingNameView.setText(result.opening != null && !result.opening.isEmpty() ?
                result.opening : getString(R.string.opening_explorer_title));
    }

    private void showStatus(String message) {
        openingNameView.setText(R.string.opening_explorer_title);
        statusText.setText(message);
        statusText.setVisibility(View.VISIBLE);
        findViewById(R.id.explorerColumns).setVisibility(View.GONE);
        moveListView.setVisibility(View.GONE);
        displayedResult = null;
        adapter.updateMoves(null);
        board.setMoveHints(null);
    }

    private void updateMoveArrows(ExplorerResult result) {
        Position pos = currentPos();
        ArrayList<Move> legalMoves = new MoveGen().legalMoves(pos);
        List<Move> hints = new ArrayList<>();
        ArrayList<Integer> types = new ArrayList<>();
        int maxArrows = Math.min(result.moves.size(), 8);
        for (int i = 0; i < maxArrows; i++) {
            Move uciMove = TextIO.UCIstringToMove(result.moves.get(i).uci);
            if (uciMove == null) continue;
            for (Move lm : legalMoves) {
                if (lm.from == uciMove.from && lm.to == uciMove.to &&
                    lm.promoteTo == uciMove.promoteTo) {
                    hints.add(lm);
                    int type = result.moves.get(i).lineType;
                    if (type == 1 && !pos.whiteMove || type == 2 && pos.whiteMove) type = 0;
                    types.add(type);
                    break;
                }
            }
        }
        int[] hintTypes = new int[types.size()];
        for (int i = 0; i < types.size(); i++) hintTypes[i] = types.get(i);
        board.setMoveHints(hints.isEmpty() ? null : hints, hintTypes);
    }

    private void onMoveRowClick(int position) {
        if (position < 0 || position >= adapter.getCount())
            return;
        ExplorerMove explorerMove = adapter.getItem(position);
        if (explorerMove == null)
            return;

        Move move = TextIO.UCIstringToMove(explorerMove.uci);
        if (move == null) return;

        Position pos = currentPos();
        ArrayList<Move> legalMoves = new MoveGen().legalMoves(pos);
        Move legalMatch = null;
        for (Move lm : legalMoves) {
            if (lm.from == move.from && lm.to == move.to &&
                lm.promoteTo == move.promoteTo) {
                legalMatch = lm;
                break;
            }
        }
        if (legalMatch != null)
            applyMove(legalMatch);
    }

    private void goBack() {
        goTo(currentIndex - 1);
    }

    private void goForward() {
        goTo(currentIndex + 1);
    }

    private void goTo(int index) {
        if (index < 0 || index >= posHistory.size()) return;
        currentIndex = index;
        updateBoard();
        updateMovePath();
        refreshExplorer();
    }

    private void updateBoard() {
        board.setPosition(currentPos());
        if (currentIndex > 0 && currentIndex - 1 < moveHistory.size()) {
            board.setSelection(moveHistory.get(currentIndex - 1).to);
            board.userSelectedSquare = false;
        } else {
            board.setSelection(-1);
        }
    }

    private void updateMovePath() {
        if (moveHistory.isEmpty() || currentIndex == 0) {
            movePathView.setVisibility(View.GONE);
            return;
        }
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(currentIndex, moveHistory.size());
        for (int i = 0; i < limit; i++) {
            Position pos = posHistory.get(i);
            if (pos.whiteMove) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(pos.fullMoveCounter).append(". ");
            } else if (i == 0) {
                sb.append(pos.fullMoveCounter).append("... ");
            } else {
                sb.append(" ");
            }
            sb.append(TextIO.moveToString(pos, moveHistory.get(i), false, false));
        }
        movePathView.setText(sb.toString());
        movePathView.setVisibility(View.VISIBLE);
    }

    private void updateNavButtons() {
        btnBack.setEnabled(currentIndex > 0);
        btnForward.setEnabled(currentIndex < posHistory.size() - 1);
    }

    private void chooseImport() {
        if (importing) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, IMPORT_BOOK);
        } catch (ActivityNotFoundException e) {
            showImportError(getString(R.string.book_pick_error));
        }
    }

    private void updatePlayButton() {
        boolean available = selectedDbIndex == 0 || selectedDbIndex == 1 &&
                LocalBookDatabase.importedFile(this).isFile();
        useBookButton.setVisibility(available ? View.VISIBLE : View.GONE);
        String selected = selectedDbIndex == 1 ? "imported:" : BookOptions.DEFAULT_FILENAME;
        String active = BookOptions.normalizeFilename(PreferenceManager.getDefaultSharedPreferences(this)
                .getString("bookFile", BookOptions.DEFAULT_FILENAME));
        boolean using = selected.equals(active);
        useBookButton.setText(using ? R.string.explorer_book_active : R.string.explorer_use_for_play);
        useBookButton.setEnabled(available && !using);
    }

    private void useSelectedBookForPlay() {
        if (selectedDbIndex > 1 || selectedDbIndex == 1 && !LocalBookDatabase.importedFile(this).isFile()) return;
        PreferenceManager.getDefaultSharedPreferences(this).edit().putString("bookFile",
                selectedDbIndex == 1 ? "imported:" : BookOptions.DEFAULT_FILENAME).apply();
        updatePlayButton();
        Toast.makeText(this, R.string.explorer_play_selected, Toast.LENGTH_SHORT).show();
    }

    private void showSourceInfo() {
        String message = sourceInfo;
        if (selectedDbIndex == 0) {
            try (java.io.InputStream in = getAssets().open("opening-explorer-NOTICE.txt")) {
                java.io.ByteArrayOutputStream text = new java.io.ByteArrayOutputStream();
                byte[] bytes = new byte[1024];
                int count;
                while ((count = in.read(bytes)) != -1) text.write(bytes, 0, count);
                message += "\n\n" + new String(text.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException ignored) { }
        }
        new AlertDialog.Builder(this).setTitle(R.string.opening_explorer_title)
                .setMessage(message).setPositiveButton(android.R.string.ok, null).show();
    }

    private boolean returnAfterImport() {
        return getIntent().getBooleanExtra(EXTRA_RETURN_AFTER_IMPORT, false);
    }

    private void dismissImport() {
        if (returnAfterImport()) finish();
    }

    private void importing(boolean busy) {
        importing = busy;
        importButton.setEnabled(!busy);
        importButton.setText(busy ? R.string.explorer_importing : R.string.explorer_import);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != IMPORT_BOOK) return;
        if (resultCode != RESULT_OK) {
            dismissImport();
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (uri == null) {
            showImportError(getString(R.string.explorer_import_help));
            return;
        }
        importing(true);
        importExecutor.execute(() -> {
            String name = displayName(uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                importing(false);
                reviewImport(uri, name);
            });
        });
    }

    /** Document providers may need a network round trip to read the display name. */
    private String displayName(Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (RuntimeException ignored) { }
        if (name == null || name.trim().isEmpty()) name = uri.getLastPathSegment();
        if (name == null || name.trim().isEmpty()) return getString(R.string.explorer_imported_book);
        return new File(name).getName().replace('\n', ' ').replace('\r', ' ');
    }

    private boolean collectionSelected() {
        return "imported:".equals(PreferenceManager.getDefaultSharedPreferences(this)
                .getString("bookFile", BookOptions.DEFAULT_FILENAME));
    }

    private void reviewImport(Uri uri, String name) {
        if (UserBookFiles.isCtgFileName(name)) {
            showImportError(getString(R.string.explorer_import_ctg));
            return;
        }
        boolean binary = UserBookFiles.isBookFileName(name);
        String message;
        int action = R.string.book_replace;
        if (binary) {
            File target = UserBookFiles.destination(this, name);
            boolean replacing = target.exists();
            if (!replacing) action = R.string.book_install;
            message = getString(replacing ? R.string.book_replace_file : R.string.book_install_file,
                    target.getName()) + "\n\n" + getString(replacing
                    ? R.string.book_replace_effect : R.string.book_install_effect);
        } else if (LocalBookDatabase.importedFile(this).isFile() || collectionSelected()) {
            message = getString(R.string.book_replace_collection, BookChooser.collectionName(this), name)
                    + "\n\n" + getString(collectionSelected()
                    ? R.string.book_replace_active : R.string.book_replace_study);
        } else {
            importBook(uri, name, false);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.explorer_import)
                .setMessage(message)
                .setPositiveButton(action, (d, which) -> importBook(uri, name, binary))
                .setNegativeButton(android.R.string.cancel, (d, which) -> dismissImport())
                .setOnCancelListener(d -> dismissImport())
                .show();
    }

    private void showImportError(String reason) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.explorer_import)
                .setMessage(reason + "\n\n" + getString(R.string.book_keep))
                .setPositiveButton(R.string.book_retry, (d, which) -> chooseImport())
                .setNegativeButton(android.R.string.cancel, (d, which) -> dismissImport())
                .setOnCancelListener(d -> dismissImport())
                .show();
    }

    private void importBook(Uri uri, String name, boolean binary) {
        importing(true);
        Context context = getApplicationContext();
        importExecutor.execute(() -> {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
            String installed;
            try {
                if (binary) {
                    File file = UserBookFiles.install(context, uri, name);
                    prefs.edit().putString("bookFile", file.getAbsolutePath()).apply();
                    installed = file.getName();
                } else {
                    LocalBookImporter.importBook(context, uri, name);
                    prefs.edit().putString("importedBookName", name).apply();
                    installed = name;
                }
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    importing(false);
                    showImportError(getString(R.string.book_issue, name) + "\n" +
                            getString(binary ? R.string.book_binary_error : R.string.book_read_error));
                });
                return;
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                importing(false);
                if (binary) {
                    updatePlayButton();
                    Toast.makeText(this, getString(R.string.explorer_book_file_installed, installed),
                            Toast.LENGTH_LONG).show();
                    dismissImport();
                } else {
                    importedBook.reload();
                    selectedDbIndex = 1;
                    setupExplorerOptions("imported");
                    updateTabAppearance();
                    refreshExplorer();
                    collectionImported(installed);
                }
            });
        });
    }

    private void collectionImported(String name) {
        if (!returnAfterImport()) {
            Toast.makeText(this, R.string.explorer_import_success, Toast.LENGTH_SHORT).show();
        } else if (collectionSelected()) {
            Toast.makeText(this, getString(R.string.book_imported_active, name), Toast.LENGTH_LONG).show();
            finish();
        } else {
            new AlertDialog.Builder(this)
                    .setMessage(getString(R.string.book_study_ready, name))
                    .setPositiveButton(R.string.explorer_use_for_play, (d, which) -> {
                        useSelectedBookForPlay();
                        finish();
                    })
                    .setNegativeButton(R.string.book_keep_selection, (d, which) -> finish())
                    .setOnCancelListener(d -> finish())
                    .show();
        }
    }
}
