/*
    DroidFish - An Android chess program.
    Copyright (C) 2011-2013  Peter Österlund, peterosterlund2@gmail.com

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

import java.util.ArrayList;
import java.util.Locale;

import org.petero.droidfish.DroidFish;
import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.FileUtil;
import org.petero.droidfish.R;
import org.petero.droidfish.Util;
import org.petero.droidfish.Util.MaterialDiff;
import org.petero.droidfish.activities.util.ChessBoardEdit;
import org.petero.droidfish.gamelogic.ChessParseError;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.tb.Probe;
import org.petero.droidfish.tb.ProbeResult;
import org.petero.droidfish.view.BoardMenus;
import org.petero.droidfish.view.ChessBoard.SquareDecoration;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.preference.PreferenceManager;
import androidx.core.view.MotionEventCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import android.text.TextUtils;
import android.util.Pair;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.View.OnTouchListener;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

@SuppressLint("ClickableViewAccessibility")
public class EditBoard extends Activity {
    private ChessBoardEdit cb;
    private TextView status;

    private boolean egtbHints;
    private boolean autoScrollTitle;
    private boolean boardFlipped;
    private TextView whiteFigText;
    private TextView blackFigText;
    private Typeface figNotation;

    private DrawerLayout drawerLayout;
    private ListView leftDrawer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Back returns the edited result. Android 13+ with predictive back (default
        // for Android 16 targets) no longer delivers KEYCODE_BACK to onKeyDown.
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::sendBackResult);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        figNotation = Typeface.createFromAsset(getAssets(), "fonts/DroidFishChessNotationDark.otf");

        SharedPreferences settings = PreferenceManager.getDefaultSharedPreferences(this);
        egtbHints = settings.getBoolean("tbHintsEdit", false);
        autoScrollTitle = settings.getBoolean("autoScrollTitle", true);
        boardFlipped = settings.getBoolean("boardFlipped", false);

        initUI();

        Util.setFullScreenMode(this, settings);

        int[] pieces = savedInstanceState == null ? null : savedInstanceState.getIntArray("draftPieces");
        if (pieces != null && pieces.length == 64) {
            Position pos = new Position();
            for (int sq = 0; sq < pieces.length; sq++)
                pos.setPiece(sq, pieces[sq]);
            pos.setWhiteMove(savedInstanceState.getBoolean("draftWhite"));
            pos.setCastleMask(savedInstanceState.getInt("draftCastling"));
            pos.setEpSquare(savedInstanceState.getInt("draftEp", -1));
            pos.halfMoveClock = savedInstanceState.getInt("draftHalfMove");
            pos.fullMoveCounter = savedInstanceState.getInt("draftFullMove", 1);
            cb.setPosition(pos);
            setSelection(savedInstanceState.getInt("draftSelection", -1));
            cb.userSelectedSquare = savedInstanceState.getBoolean("draftUserSelected");
        } else {
            try {
                cb.setPosition(TextIO.readFEN(getIntent().getAction()));
            } catch (ChessParseError e) {
                if (e.pos != null)
                    cb.setPosition(e.pos);
            }
        }
        checkValidAndUpdateMaterialDiff();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // A draft may be illegal. Parsing it as FEN can drop pieces or
        // normalize castling and en passant before the user has finished.
        Position pos = cb.pos;
        int[] pieces = new int[64];
        for (int sq = 0; sq < pieces.length; sq++)
            pieces[sq] = pos.getPiece(sq);
        outState.putIntArray("draftPieces", pieces);
        outState.putBoolean("draftWhite", pos.whiteMove);
        outState.putInt("draftCastling", pos.getCastleMask());
        outState.putInt("draftEp", pos.getEpSquare());
        outState.putInt("draftHalfMove", pos.halfMoveClock);
        outState.putInt("draftFullMove", pos.fullMoveCounter);
        outState.putInt("draftSelection", cb.selectedSquare);
        outState.putBoolean("draftUserSelected", cb.userSelectedSquare);
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(DroidFishApp.setLanguage(newBase, false));
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        ChessBoardEdit oldCB = cb;
        ChessBoardEdit.Focus focus = oldCB.saveFocus();
        String statusStr = status.getText().toString();
        initUI();
        cb.setPosition(oldCB.pos);
        setSelection(oldCB.selectedSquare);
        cb.userSelectedSquare = oldCB.userSelectedSquare;
        cb.restoreFocus(focus);
        status.setText(statusStr);
        checkValidAndUpdateMaterialDiff();
    }

    private void initUI() {
        setContentView(R.layout.editboard);
        Util.overrideViewAttribs(findViewById(R.id.main));

        cb = findViewById(R.id.eb_chessboard);
        cb.setFlipped(boardFlipped);
        status = findViewById(R.id.eb_status);
        Button okButton = findViewById(R.id.eb_ok);
        Button cancelButton = findViewById(R.id.eb_cancel);

        TextView whiteTitleText = findViewById(R.id.white_clock);
        whiteTitleText.setVisibility(View.GONE);
        TextView blackTitleText = findViewById(R.id.black_clock);
        blackTitleText.setVisibility(View.GONE);
        TextView engineTitleText = findViewById(R.id.title_text);
        engineTitleText.setVisibility(View.GONE);
        whiteFigText = findViewById(R.id.white_pieces);
        whiteFigText.setTypeface(figNotation);
        whiteFigText.setSelected(true);
        whiteFigText.setTextColor(whiteTitleText.getTextColors());
        blackFigText = findViewById(R.id.black_pieces);
        blackFigText.setTypeface(figNotation);
        blackFigText.setSelected(true);
        blackFigText.setTextColor(blackTitleText.getTextColors());
        TextView summaryTitleText = findViewById(R.id.title_text_summary);
        summaryTitleText.setText(R.string.edit_board);

        TextUtils.TruncateAt where = autoScrollTitle ? TextUtils.TruncateAt.MARQUEE
                                                     : TextUtils.TruncateAt.END;
        engineTitleText.setEllipsize(where);
        whiteFigText.setEllipsize(where);
        blackFigText.setEllipsize(where);

        initDrawers();

        whiteFigText.setFocusable(false);
        blackFigText.setFocusable(false);
        // In landscape the editor title and the material difference are in separate rows.
        View titleRow = (View)summaryTitleText.getParent();
        new BoardMenus(drawerLayout).bind(titleRow, Gravity.LEFT, R.string.board_editor_menu, 0);

        okButton.setOnClickListener(v -> sendBackResult());
        cancelButton.setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });

        status.setFocusable(false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        cb.setActivationListener(this::activateSquare);
        cb.setFocusable(true);
        cb.requestFocus();

        cb.setOnTouchListener(new OnTouchListener() {
            private final ChessBoardEdit board = cb;
            private boolean pending = false;
            private int sq0 = -1;
            private Handler handler = new Handler();
            private Runnable runnable = new Runnable() {
                public void run() {
                    pending = false;
                    handler.removeCallbacks(runnable);
                    if (cb == board) drawerLayout.openDrawer(Gravity.LEFT);
                }
            };
            public boolean onTouch(View v, MotionEvent event) {
                int action = MotionEventCompat.getActionMasked(event);
                switch (action) {
                case MotionEvent.ACTION_DOWN:
                    handler.postDelayed(runnable, ViewConfiguration.getLongPressTimeout());
                    sq0 = cb.eventToSquare(event);
                    pending = true;
                    break;
                case MotionEvent.ACTION_UP:
                    if (pending) {
                        pending = false;
                        handler.removeCallbacks(runnable);
                        int sq = cb.eventToSquare(event);
                        if (sq == sq0 && sq != -1)
                            activateSquare(sq);
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    pending = false;
                    handler.removeCallbacks(runnable);
                    break;
                }
                return true;
            }
        });
    }

    /** Initialize the drawer part of the user interface. */
    private void initDrawers() {
        drawerLayout = findViewById(R.id.drawer_layout);
        leftDrawer = findViewById(R.id.left_drawer);

        class DrawerItem {
            int id;
            private int itemId; // Item string resource id

            private DrawerItem(int id, int itemId) {
                this.id = id;
                this.itemId = itemId;
            }

            @Override
            public String toString() {
                return getString(itemId);
            }
        }

        final int SIDE_TO_MOVE    = 0;
        final int CLEAR_BOARD     = 1;
        final int INITIAL_POS     = 2;
        final int CASTLING_FLAGS  = 3;
        final int EN_PASSANT_FILE = 4;
        final int MOVE_COUNTERS   = 5;
        final int COPY_POSITION   = 6;
        final int PASTE_POSITION  = 7;
        final int GET_FEN         = 8;

        final ArrayList<DrawerItem> leftItems = new ArrayList<>();
        leftItems.add(new DrawerItem(SIDE_TO_MOVE, R.string.side_to_move));
        leftItems.add(new DrawerItem(CLEAR_BOARD, R.string.clear_board));
        leftItems.add(new DrawerItem(INITIAL_POS, R.string.initial_position));
        leftItems.add(new DrawerItem(CASTLING_FLAGS, R.string.castling_flags));
        leftItems.add(new DrawerItem(EN_PASSANT_FILE, R.string.en_passant_file));
        leftItems.add(new DrawerItem(MOVE_COUNTERS, R.string.move_counters));
        leftItems.add(new DrawerItem(COPY_POSITION, R.string.copy_position));
        leftItems.add(new DrawerItem(PASTE_POSITION, R.string.paste_position));
        if (DroidFish.hasFenProvider(getPackageManager()))
            leftItems.add(new DrawerItem(GET_FEN, R.string.get_fen));

        leftDrawer.setAdapter(new ArrayAdapter<>(this,
                                                 R.layout.drawer_list_item,
                                                 leftItems.toArray(new DrawerItem[0])));
        leftDrawer.setOnItemClickListener((parent, view, position, id) -> {
            drawerLayout.closeDrawer(Gravity.LEFT);
            leftDrawer.clearChoices();
            DrawerItem di = leftItems.get(position);
            switch (di.id) {
            case SIDE_TO_MOVE:
                showDialog(SIDE_DIALOG);
                setSelection(-1);
                checkValidAndUpdateMaterialDiff();
                break;
            case CLEAR_BOARD: {
                Position pos = new Position();
                cb.setPosition(pos);
                setSelection(-1);
                checkValidAndUpdateMaterialDiff();
                break;
            }
            case INITIAL_POS: {
                try {
                    Position pos = TextIO.readFEN(TextIO.startPosFEN);
                    cb.setPosition(pos);
                    setSelection(-1);
                    checkValidAndUpdateMaterialDiff();
                } catch (ChessParseError ignore) {
                }
                break;
            }
            case CASTLING_FLAGS:
                reShowDialog(CASTLE_DIALOG);
                setSelection(-1);
                checkValidAndUpdateMaterialDiff();
                break;
            case EN_PASSANT_FILE:
                reShowDialog(EP_DIALOG);
                setSelection(-1);
                checkValidAndUpdateMaterialDiff();
                break;
            case MOVE_COUNTERS:
                reShowDialog(MOVCNT_DIALOG);
                setSelection(-1);
                checkValidAndUpdateMaterialDiff();
                break;
            case COPY_POSITION: {
                setPosFields();
                String fen = TextIO.toFEN(cb.pos) + "\n";
                ClipboardManager clipboard = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(new ClipData(fen,
                        new String[]{ "application/x-chess-fen", ClipDescription.MIMETYPE_TEXT_PLAIN },
                        new ClipData.Item(fen)));
                setSelection(-1);
                break;
            }
            case PASTE_POSITION: {
                ClipboardManager clipboard = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                ClipData clip = clipboard.getPrimaryClip();
                if (clip != null) {
                    if (clip.getItemCount() > 0) {
                        String fen = clip.getItemAt(0).coerceToText(getApplicationContext()).toString();
                        setFEN(fen);
                    }
                }
                break;
            }
            case GET_FEN:
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("application/x-chess-fen");
                try {
                    startActivityForResult(i, RESULT_GET_FEN);
                } catch (ActivityNotFoundException e) {
                    DroidFishApp.toast(e.getMessage(), Toast.LENGTH_LONG);
                }
            }
        });
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return BoardMenus.handleMenuKey(drawerLayout, event) || super.dispatchKeyEvent(event);
    }

    private void setSelection(int sq) {
        cb.setSelection(sq);
        setEgtbHints(sq);
    }

    private void setEgtbHints(int sq) {
        if (!egtbHints || (sq < 0)) {
            cb.setSquareDecorations(null);
            return;
        }

        Probe gtbProbe = Probe.getInstance();
        ArrayList<Pair<Integer,ProbeResult>> x = gtbProbe.relocatePieceProbe(cb.pos, sq);
        if (x == null) {
            cb.setSquareDecorations(null);
            return;
        }

        ArrayList<SquareDecoration> sd = new ArrayList<>();
        for (Pair<Integer,ProbeResult> p : x)
            sd.add(new SquareDecoration(p.first, p.second));
        cb.setSquareDecorations(sd);
    }

    /** Touch, keyboard and accessibility use identical selection and editing rules. */
    private void activateSquare(int square) {
        Move move = cb.mousePressed(square);
        if (move != null)
            doMove(move);
        setEgtbHints(cb.getSelectedSquare());
    }

    private void doMove(Move m) {
        if (m.to < 0) {
            if ((m.from < 0) || (cb.pos.getPiece(m.from) == Piece.EMPTY)) {
                setSelection(m.to);
                return;
            }
        }
        Position pos = new Position(cb.pos);
        int piece;
        if (m.from >= 0) {
            piece = pos.getPiece(m.from);
        } else {
            piece = -(m.from + 2);
        }
        if (m.to >= 0) {
            int oPiece = Piece.swapColor(piece);
            if ((m.from < 0) && (pos.getPiece(m.to) == oPiece))
                pos.setPiece(m.to, Piece.EMPTY);
            else if ((m.from < 0) && (pos.getPiece(m.to) == piece))
                pos.setPiece(m.to, oPiece);
            else
                pos.setPiece(m.to, piece);
        }
        if (m.from >= 0)
            pos.setPiece(m.from, Piece.EMPTY);
        cb.setPosition(pos);
        if (m.from >= 0)
            setSelection(-1);
        else
            setSelection(m.from);
        checkValidAndUpdateMaterialDiff();
    }


    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            sendBackResult();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void sendBackResult() {
        if (drawerLayout.isDrawerVisible(Gravity.LEFT)) {
            drawerLayout.closeDrawer(Gravity.LEFT);
            return;
        }
        if (checkValidAndUpdateMaterialDiff()) {
            setPosFields();
            String fen = TextIO.toFEN(cb.pos);
            setResult(RESULT_OK, (new Intent()).setAction(fen));
        } else {
            setResult(RESULT_CANCELED);
        }
        finish();
    }

    private void setPosFields() {
        setEPFile(getEPFile()); // To handle sideToMove change
        if (isValid())
            TextIO.fixupEPSquare(cb.pos);
        TextIO.removeBogusCastleFlags(cb.pos);
    }

    private int getEPFile() {
        int epSquare = cb.pos.getEpSquare();
        if (epSquare < 0) return 8;
        return Position.getX(epSquare);
    }

    private void setEPFile(int epFile) {
        int epSquare = -1;
        if ((epFile >= 0) && (epFile < 8)) {
            int epRank = cb.pos.whiteMove ? 5 : 2;
            epSquare = Position.getSquare(epFile, epRank);
        }
        cb.pos.setEpSquare(epSquare);
    }

    /** Test if a position is valid and update material diff display. */
    private boolean checkValidAndUpdateMaterialDiff() {
        try {
            MaterialDiff md = Util.getMaterialDiff(cb.pos);
            whiteFigText.setText(md.white);
            blackFigText.setText(md.black);
            // Give the title the whole row when there is no material difference.
            int figures = TextUtils.isEmpty(md.white) && TextUtils.isEmpty(md.black)
                    ? View.GONE : View.VISIBLE;
            whiteFigText.setVisibility(figures);
            blackFigText.setVisibility(figures);

            String fen = TextIO.toFEN(cb.pos);
            TextIO.readFEN(fen);
            status.setText("");
            return true;
        } catch (ChessParseError e) {
            status.setText(getParseErrString(e));
        }
        return false;
    }

    /** Return true if the position is valid. */
    private boolean isValid() {
        try {
            TextIO.readFEN(TextIO.toFEN(cb.pos));
            return true;
        } catch (ChessParseError e) {
            return false;
        }
    }

    private String getParseErrString(ChessParseError e) {
        if (e.resourceId == -1)
            return e.getMessage();
        else
            return getString(e.resourceId);
    }

    static final int SIDE_DIALOG = 1;
    static final int CASTLE_DIALOG = 2;
    static final int EP_DIALOG = 3;
    static final int MOVCNT_DIALOG = 4;

    /** Remove and show a dialog. */
    private void reShowDialog(int id) {
        removeDialog(id);
        showDialog(id);
    }

    @Override
    protected Dialog onCreateDialog(int id) {
        switch (id) {
        case SIDE_DIALOG: {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle(R.string.select_side_to_move_first);
            final int selectedItem = (cb.pos.whiteMove) ? 0 : 1;
            builder.setSingleChoiceItems(new String[]{getString(R.string.white), getString(R.string.black)}, selectedItem, (dialog, id1) -> {
                if (id1 == 0) { // white to move
                    cb.pos.setWhiteMove(true);
                    checkValidAndUpdateMaterialDiff();
                    dialog.cancel();
                } else {
                    cb.pos.setWhiteMove(false);
                    checkValidAndUpdateMaterialDiff();
                    dialog.cancel();
                }
            });
            return builder.create();
        }
        case CASTLE_DIALOG: {
            final CharSequence[] items = {
                getString(R.string.white_king_castle), getString(R.string.white_queen_castle),
                getString(R.string.black_king_castle), getString(R.string.black_queen_castle)
            };
            boolean[] checkedItems = {
                    cb.pos.h1Castle(), cb.pos.a1Castle(),
                    cb.pos.h8Castle(), cb.pos.a8Castle()
            };
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle(R.string.castling_flags);
            builder.setMultiChoiceItems(items, checkedItems, (dialog, which, isChecked) -> {
                Position pos = new Position(cb.pos);
                boolean a1Castle = pos.a1Castle();
                boolean h1Castle = pos.h1Castle();
                boolean a8Castle = pos.a8Castle();
                boolean h8Castle = pos.h8Castle();
                switch (which) {
                case 0: h1Castle = isChecked; break;
                case 1: a1Castle = isChecked; break;
                case 2: h8Castle = isChecked; break;
                case 3: a8Castle = isChecked; break;
                }
                int castleMask = 0;
                if (a1Castle) castleMask |= 1 << Position.A1_CASTLE;
                if (h1Castle) castleMask |= 1 << Position.H1_CASTLE;
                if (a8Castle) castleMask |= 1 << Position.A8_CASTLE;
                if (h8Castle) castleMask |= 1 << Position.H8_CASTLE;
                pos.setCastleMask(castleMask);
                cb.setPosition(pos);
                checkValidAndUpdateMaterialDiff();
            });
            return builder.create();
        }
        case EP_DIALOG: {
            final CharSequence[] items = {
                    "A", "B", "C", "D", "E", "F", "G", "H", getString(R.string.none)
            };
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle(R.string.select_en_passant_file);
            builder.setSingleChoiceItems(items, getEPFile(), (dialog, item) -> {
                setEPFile(item);
                dialog.cancel();
            });
            return builder.create();
        }
        case MOVCNT_DIALOG: {
            View content = View.inflate(this, R.layout.edit_move_counters, null);
            final AlertDialog.Builder builder = new AlertDialog.Builder(this);

            builder.setView(content);
            builder.setTitle(R.string.edit_move_counters);
            final EditText halfMoveClock = content.findViewById(R.id.ed_cnt_halfmove);
            final EditText fullMoveCounter = content.findViewById(R.id.ed_cnt_fullmove);
            halfMoveClock.setText(String.format(Locale.US, "%d", cb.pos.halfMoveClock));
            fullMoveCounter.setText(String.format(Locale.US, "%d", cb.pos.fullMoveCounter));
            final Runnable setCounters = () -> {
                try {
                    int halfClock = Integer.parseInt(halfMoveClock.getText().toString());
                    int fullCount = Integer.parseInt(fullMoveCounter.getText().toString());
                    cb.pos.halfMoveClock = halfClock;
                    cb.pos.fullMoveCounter = fullCount;
                } catch (NumberFormatException nfe) {
                    DroidFishApp.toast(R.string.invalid_number_format, Toast.LENGTH_SHORT);
                }
            };
            builder.setPositiveButton(android.R.string.ok, (dialog, which) -> setCounters.run());
            builder.setNegativeButton(android.R.string.cancel, null);

            final Dialog dialog = builder.create();

            fullMoveCounter.setOnKeyListener((v, keyCode, event) -> {
                if ((event.getAction() == KeyEvent.ACTION_DOWN) && (keyCode == KeyEvent.KEYCODE_ENTER)) {
                    setCounters.run();
                    dialog.cancel();
                    return true;
                }
                return false;
            });
            return dialog;
        }
        }
        return null;
    }

    private void setFEN(String fen) {
        if (fen == null)
            return;
        try {
            Position pos = TextIO.readFEN(fen);
            cb.setPosition(pos);
        } catch (ChessParseError e) {
            if (e.pos != null)
                cb.setPosition(e.pos);
            DroidFishApp.toast(getParseErrString(e), Toast.LENGTH_SHORT);
        }
        setSelection(-1);
        checkValidAndUpdateMaterialDiff();
    }

    static private final int RESULT_GET_FEN  = 0;
    static private final int RESULT_LOAD_FEN = 1;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        switch (requestCode) {
        case RESULT_GET_FEN:
            if (resultCode == RESULT_OK) {
                String fen = data.getStringExtra(Intent.EXTRA_TEXT);
                if (fen == null) {
                    String pathName = FileUtil.getFilePathFromUri(data.getData());
                    Intent i = new Intent(EditBoard.this, LoadFEN.class);
                    i.setAction("org.petero.droidfish.loadFen");
                    i.putExtra("org.petero.droidfish.pathname", pathName);
                    startActivityForResult(i, RESULT_LOAD_FEN);
                }
                setFEN(fen);
            }
            break;
        case RESULT_LOAD_FEN:
            if (resultCode == RESULT_OK) {
                String fen = data.getAction();
                setFEN(fen);
            }
            break;
        }
    }
}
