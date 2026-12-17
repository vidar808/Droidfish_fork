package org.petero.droidfish;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.preference.PreferenceManager;
import android.util.Base64;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.os.SystemClock;
import android.widget.SeekBar;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.engine.NetworkEngine;
import org.petero.droidfish.gamelogic.TextIO;
import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.pressBack;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static org.hamcrest.Matchers.anything;

/** Real Android adapter/UI acceptance using a synthetic, loopback-host fixture. */
@RunWith(AndroidJUnit4.class)
public class RemoteCapabilityTest {
    private Instrumentation instrumentation;
    private Context context;
    private JSONObject config;
    private final List<NetworkEngine> engines = new ArrayList<>();
    private final List<File> files = new ArrayList<>();
    private DroidFish activity;
    private SharedPreferences preferences;
    private Map<String, ?> previousPreferences;

    @Before public void prepare() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        String data = InstrumentationRegistry.getArguments().getString("qaConfigB64");
        assertNotNull("Python QA must supply the real-engine fixture", data);
        config = new JSONObject(new String(Base64.decode(data, Base64.DEFAULT), "UTF-8"));
    }

    @After public void cleanup() throws Exception {
        for (NetworkEngine engine : engines) engine.shutDown();
        if (activity != null) {
            instrumentation.runOnMainSync(() -> activity.finish());
            instrumentation.waitForIdleSync();
        }
        if (previousPreferences != null) {
            SharedPreferences.Editor editor = preferences.edit().clear();
            for (Map.Entry<String, ?> e : previousPreferences.entrySet()) {
                Object value = e.getValue();
                if (value instanceof String) editor.putString(e.getKey(), (String)value);
                else if (value instanceof Boolean) editor.putBoolean(e.getKey(), (Boolean)value);
                else if (value instanceof Integer) editor.putInt(e.getKey(), (Integer)value);
                else if (value instanceof Long) editor.putLong(e.getKey(), (Long)value);
                else if (value instanceof Float) editor.putFloat(e.getKey(), (Float)value);
                else if (value instanceof Set) {
                    Set<String> strings = new HashSet<>();
                    for (Object item : (Set<?>)value) strings.add((String)item);
                    editor.putStringSet(e.getKey(), strings);
                }
            }
            editor.commit();
        }
        for (File file : files) file.delete();
    }

    private File netFile(boolean tls, boolean relay, String token, String pin) throws Exception {
        File file = File.createTempFile("qa-remote-", ".net", context.getCacheDir());
        files.add(file);
        String host = config.getString("host");
        // A closed emulator-host port forces the real relay fallback.
        int port = relay ? 1 : config.getInt(tls ? "tlsPort" : "tcpPort");
        String[] lines = {"NETE", host, Integer.toString(port), tls ? "tls" : "notls",
            token, pin, "token", "", relay ? host : "",
            relay ? config.getString("relayPort") : "0",
            relay ? config.getString("relaySession") : "", "", "", "Stockfish"};
        try (FileWriter writer = new FileWriter(file)) {
            for (String line : lines) writer.write(line + "\n");
        }
        return file;
    }

    private NetworkEngine engine(File file, List<String> errors) {
        NetworkEngine engine = new NetworkEngine(file.getAbsolutePath(), new EngineOptions(), errors::add);
        engines.add(engine);
        engine.initialize();
        engine.writeLineToEngine("uci");
        return engine;
    }

    private String until(NetworkEngine engine, String marker, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            String line = engine.readLineFromEngine(200);
            if (line == null) break;
            if (line.startsWith(marker)) return line;
        }
        fail("No " + marker + " from actual Android NetworkEngine");
        return "";
    }

    private void legalSearch(boolean tls, boolean relay) throws Exception {
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        NetworkEngine engine = engine(netFile(tls, relay, config.getString("token"),
                                              config.getString("fingerprint")), errors);
        until(engine, "uciok", 25000);
        engine.initOptions(new EngineOptions());
        engine.writeLineToEngine("isready");
        until(engine, "readyok", 10000);
        engine.writeLineToEngine("position startpos moves e2e4 e7e5 g1f3");
        engine.writeLineToEngine("go depth 4");
        String move = until(engine, "bestmove ", 10000).split(" ")[1];
        org.petero.droidfish.gamelogic.Position position = TextIO.readFEN(TextIO.startPosFEN);
        for (String played : new String[]{"e2e4", "e7e5", "g1f3"})
            position.makeMove(TextIO.UCIstringToMove(played), new org.petero.droidfish.gamelogic.UndoInfo());
        assertTrue(new org.petero.droidfish.gamelogic.MoveGen().legalMoves(position)
                   .contains(TextIO.UCIstringToMove(move)));
        assertTrue("Unexpected adapter error: " + errors, errors.isEmpty());
    }

    @Test public void directTcpActualEngine() throws Exception { legalSearch(false, false); }
    @Test public void directPinnedTlsActualEngine() throws Exception { legalSearch(true, false); }
    @Test public void forcedRelayPinnedTlsActualEngine() throws Exception { legalSearch(true, true); }

    @Test public void wrongTokenIsRefused() throws Exception {
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        engine(netFile(true, false, "invalid-synthetic-token", config.getString("fingerprint")), errors);
        awaitError(errors, 12000);
    }

    @Test public void wrongFingerprintIsRefused() throws Exception {
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        engine(netFile(true, false, config.getString("token"), "00:00:00:00"), errors);
        awaitError(errors, 30000);
    }

    @Test public void shutdownCancelsSilentTlsPeer() throws Exception {
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        File file = netFile(true, false, config.getString("token"), config.getString("fingerprint"));
        String text = new String(TestFiles.read(file), "UTF-8");
        text = text.replace("\n" + config.getInt("tlsPort") + "\n",
                            "\n" + config.getInt("silentPort") + "\n");
        try (FileWriter writer = new FileWriter(file)) { writer.write(text); }
        NetworkEngine engine = engine(file, errors);
        java.lang.reflect.Field linkField = NetworkEngine.class.getDeclaredField("link");
        linkField.setAccessible(true);
        Object link = linkField.get(engine);
        java.lang.reflect.Field socketField = link.getClass().getDeclaredField("tcpSocket");
        socketField.setAccessible(true);
        long deadline = SystemClock.elapsedRealtime() + 8000;
        Socket pending = null;
        while (SystemClock.elapsedRealtime() < deadline) {
            pending = (Socket)socketField.get(link);
            if (pending != null && pending.isConnected()) break;
            SystemClock.sleep(25);
        }
        assertNotNull("Silent peer was never connected", pending);
        assertTrue("No TLS handshake was in progress", pending.isConnected());
        long started = SystemClock.elapsedRealtime();
        engine.shutDown();
        for (String field : new String[]{"startupThread", "stdInThread", "stdOutThread"}) {
            java.lang.reflect.Field f = NetworkEngine.class.getDeclaredField(field);
            f.setAccessible(true);
            Thread thread = (Thread)f.get(engine);
            if (thread != null) {
                thread.join(3000);
                assertFalse("Adapter thread survived cancellation: " + field, thread.isAlive());
            }
        }
        assertTrue("Cancellation waited for the TLS timeout", SystemClock.elapsedRealtime() - started < 5000);
        assertTrue("Explicit cancellation reported a connection failure: " + errors, errors.isEmpty());
    }

    private void awaitError(List<String> errors, long ms) {
        long deadline = SystemClock.elapsedRealtime() + ms;
        while (errors.isEmpty() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
        assertFalse("Invalid credentials/identity accepted or stalled", errors.isEmpty());
    }

    private void openQuickPlay(boolean black) throws Exception {
        File file = netFile(true, false, config.getString("token"), config.getString("fingerprint"));
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previousPreferences = preferences.getAll();
        preferences.edit().putString("engine", file.getAbsolutePath())
            .putBoolean("guideShowOnStart", false).putBoolean("boardFlipped", false)
            .putBoolean("autoSwapSides", true).putBoolean("ponderMode", false)
            .putBoolean("lichessExplorerEnabled", false).remove("gameState")
            .putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS)).commit();
        Intent intent = new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (DroidFish)instrumentation.startActivitySync(intent);
        instrumentation.waitForIdleSync();
        onView(withId(R.id.modeButton)).perform(click(pressBack())); // a late tap opens the drawer
        onView(withText(R.string.quick_play)).perform(click());
        onView(withId(black ? R.id.quick_play_black : R.id.quick_play_white)).perform(click());
        onView(withId(R.id.quick_play_elo)).perform(new androidx.test.espresso.ViewAction() {
            public org.hamcrest.Matcher<android.view.View> getConstraints() {
                return androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom(SeekBar.class);
            }
            public String getDescription() { return "choose minimum advertised Quick Play difficulty"; }
            public void perform(androidx.test.espresso.UiController ui, android.view.View view) {
                ((SeekBar)view).setProgress(0);
            }
        });
        onView(withId(R.id.quick_play_time)).perform(click());
        onData(anything()).inRoot(isPlatformPopup()).atPosition(0).perform(click());
        onView(withText(R.string.start_game)).perform(click());
        instrumentation.waitForIdleSync();
        AtomicReference<int[]> clock = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> clock.set(activity.ctrl.getTimeLimit()));
        assertArrayEquals(new int[]{60000, 0, 0}, clock.get());
        assertEquals(Integer.toString(black ? GameMode.PLAYER_BLACK : GameMode.PLAYER_WHITE),
                     preferences.getString("gameMode", ""));
    }

    @Test public void quickPlayBlackStartsRemoteFirstMove() throws Exception {
        openQuickPlay(true);
        awaitPositionChanged(25000);
        assertFalse("Engine must move first when human chose Black", position().equals(TextIO.startPosFEN));
    }

    @Test public void quickPlayWhiteBoardMoveGetsRemoteReply() throws Exception {
        openQuickPlay(false);
        ChessBoardPlay board = activity.findViewById(R.id.chessboard);
        tapSquare(board, 4, 1);
        tapSquare(board, 4, 3);
        long deadline = SystemClock.elapsedRealtime() + 25000;
        while (SystemClock.elapsedRealtime() < deadline) {
            String fen = position();
            if (fen.endsWith(" 2") && fen.contains(" w ")) return;
            SystemClock.sleep(100);
        }
        fail("A real e2/e4 board gesture did not receive the remote black reply: " + position());
    }

    private String position() {
        AtomicReference<String> value = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> value.set(activity.ctrl.getFEN()));
        return value.get();
    }

    private void awaitPositionChanged(long ms) {
        long deadline = SystemClock.elapsedRealtime() + ms;
        while (position().equals(TextIO.startPosFEN) && SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(100);
    }

    private void tapSquare(ChessBoardPlay board, int file, int rank) {
        Rect rect = new Rect();
        board.getGlobalVisibleRect(rect);
        int size = board.sqSize;
        int x = rect.left + (board.getWidth() - 8 * size) / 2
                + (board.flipped ? 7 - file : file) * size + size / 2;
        int y = rect.top + (board.getHeight() - 8 * size) / 2
                + (board.flipped ? rank : 7 - rank) * size + size / 2;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y, 0);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        instrumentation.sendPointerSync(down);
        instrumentation.sendPointerSync(up);
        down.recycle(); up.recycle();
        instrumentation.waitForIdleSync();
    }
}
