package org.petero.droidfish;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.activities.ConnectionTest;
import org.petero.droidfish.activities.NetworkEngineConfig;
import org.petero.droidfish.engine.FakeChessServer;
import org.petero.droidfish.engine.NetworkEngineFiles;

import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.util.concurrent.Callable;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

/** Pairing with a chess server, the connection test that follows, and the way back
 *  into a game after a failure. The server runs in the test, on this device. */
@RunWith(AndroidJUnit4.class)
public class ConnectionTestTest {
    private Instrumentation instrumentation;
    private Context context;
    private SharedPreferences preferences;
    private Object previousEngine, previousMode;
    private FakeChessServer server;
    private File profile;
    private Activity activity;

    @Before public void prepare() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previousEngine = preferences.getAll().get("engine");
        previousMode = preferences.getAll().get("gameMode");
        preferences.edit().putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
                .putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS)).commit();
        server = new FakeChessServer();
        server.token = "secret";
        profile = new File(folder(), "QA Dragon");
    }

    @After public void cleanup() throws Exception {
        TestWindows.finishAndWait(instrumentation, activity);
        server.close();
        assertTrue(!profile.exists() || profile.delete());
        SharedPreferences.Editor e = preferences.edit();
        if (previousEngine instanceof String) e.putString("engine", (String)previousEngine); else e.remove("engine");
        if (previousMode instanceof String) e.putString("gameMode", (String)previousMode); else e.remove("gameMode");
        e.commit();
    }

    private File folder() {
        File folder = NetworkEngineFiles.privateDirectory(context.getNoBackupFilesDir());
        assertTrue(folder.isDirectory() || folder.mkdirs());
        return folder;
    }

    private void writeProfile(String token, String fingerprint) throws Exception {
        try (FileWriter w = new FileWriter(profile)) {
            w.write("NETE\n127.0.0.1\n" + server.port() + "\n" +
                    (server.keyStore.isEmpty() ? "notls" : "tls") + "\n" + token + "\n" +
                    fingerprint + "\ntoken\n\n\n0\n\n\n\nDragon\n\n\n");
        }
    }

    private void start(Intent intent) {
        activity = instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
    }

    private void startTest(boolean paired) {
        start(new Intent(context, ConnectionTest.class)
                .putExtra(ConnectionTest.EXTRA_ENGINE, profile.getPath())
                .putExtra(ConnectionTest.EXTRA_PAIRED, paired));
    }

    private static void await(String what, int seconds, Callable<Boolean> condition) throws Exception {
        long deadline = SystemClock.uptimeMillis() + seconds * 1000;
        while (!condition.call()) {
            assertTrue(what, SystemClock.uptimeMillis() < deadline);
            SystemClock.sleep(100);
        }
    }

    /** Tap "Test" in the message on the board. The message slides in, and a tap
     *  is refused until its button is in view, so wait for that first. */
    private static void tapTest() throws Exception {
        await("message on the board in place", 20, () -> {
            try {
                onView(withText(R.string.conn_test_short)).check(matches(isCompletelyDisplayed()));
                return true;
            } catch (RuntimeException | AssertionError e) {
                return false;
            }
        });
        onView(withText(R.string.conn_test_short)).perform(click());
    }

    /** Wait until a view shows the text, in the activity in front or a dialog. */
    private static void awaitText(int text, int seconds) throws Exception {
        await("shown: " + InstrumentationRegistry.getInstrumentation().getTargetContext().getString(text),
              seconds, () -> {
            try {
                onView(withText(text)).perform(scrollToIfNeeded()).check(matches(isDisplayed()));
                return true;
            } catch (RuntimeException | AssertionError e) {
                return false;
            }
        });
    }

    private static androidx.test.espresso.ViewAction scrollToIfNeeded() {
        return new androidx.test.espresso.ViewAction() {
            @Override public org.hamcrest.Matcher<android.view.View> getConstraints() {
                return org.hamcrest.Matchers.any(android.view.View.class);
            }
            @Override public String getDescription() { return "scroll to the view"; }
            @Override public void perform(androidx.test.espresso.UiController ui, android.view.View view) {
                view.requestRectangleOnScreen(new android.graphics.Rect(0, 0, view.getWidth(), view.getHeight()), true);
                ui.loopMainThreadUntilIdle();
            }
        };
    }

    @Test public void workingServerAfterPairing() throws Exception {
        writeProfile("secret", "");
        startTest(true);
        awaitText(R.string.conn_ready, 40);
        onView(withText(context.getString(R.string.conn_ready_detail, "Test engine 1")))
                .check(matches(isDisplayed()));
        onView(withText(R.string.conn_state_works)).check(matches(isDisplayed()));
        onView(withText(R.string.conn_home_only)).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withText(R.string.conn_use_engine)).perform(scrollTo(), click());
        await("closed", 10, () -> activity.isDestroyed());
    }

    @Test public void rejectedTokenAsksToPairAgain() throws Exception {
        writeProfile("old", "");
        startTest(true);
        awaitText(R.string.conn_failed, 40);
        awaitText(R.string.conn_login_failed, 1);
        awaitText(R.string.conn_saved, 1);
        awaitText(R.string.conn_pair_again, 1);
    }

    @Test public void stoppedServerCanBeTestedAgain() throws Exception {
        writeProfile("secret", "");
        int port = server.port();
        server.close();
        startTest(false);
        awaitText(R.string.conn_failed, 40);
        onView(withText(context.getString(R.string.conn_not_running, port))).check(matches(isDisplayed()));
        awaitText(R.string.conn_server_check, 1);
        server = new FakeChessServer(port);
        server.token = "secret";
        onView(withId(R.id.conn_again)).perform(scrollTo(), click());
        awaitText(R.string.conn_ready, 40);
    }

    @Test public void certificateIsConfirmedBeforeTheTokenIsSent() throws Exception {
        server.keyStore = "server";
        writeProfile("secret", FakeChessServer.fingerprint("other"));
        start(new Intent(context, NetworkEngineConfig.class)
                .putExtra(NetworkEngineConfig.EXTRA_CONFIG_PATH, profile.getPath()));
        onView(withId(R.id.net_config_test)).perform(scrollTo(), click());
        awaitText(R.string.conn_certificate_changed, 40);
        assertTrue("token kept back", server.received.isEmpty());
        onView(withText(R.string.conn_review_certificate)).perform(scrollTo(), click());
        TestWindows.retry(() -> onView(withText(R.string.net_config_cert_changed_title))
                .inRoot(isDialog()).check(matches(isDisplayed())));
        onView(withText(R.string.net_config_trust_cert_button)).inRoot(isDialog()).perform(click());
        awaitText(R.string.conn_ready, 40);
        assertTrue(server.received.contains("AUTH secret"));
        onView(withId(R.id.conn_close)).perform(scrollTo(), click());
        // Back in the settings: the confirmed certificate is in the form
        await("fingerprint in the form", 10, () -> {
            String[] text = new String[1];
            instrumentation.runOnMainSync(() -> text[0] = ((TextView)activity.findViewById(
                    R.id.net_config_fingerprint_value)).getText().toString());
            return FakeChessServer.fingerprint("server").equalsIgnoreCase(text[0]);
        });
    }

    @Test public void firstCertificateIsShownBeforeTheTest() throws Exception {
        server.keyStore = "server";
        writeProfile("secret", "");
        start(new Intent(context, NetworkEngineConfig.class)
                .putExtra(NetworkEngineConfig.EXTRA_CONFIG_PATH, profile.getPath()));
        onView(withId(R.id.net_config_fetch_engines)).perform(scrollTo(), click());
        await("asked", 40, () -> {
            try {
                onView(withText(R.string.net_config_trust_cert_title)).inRoot(isDialog())
                        .check(matches(isDisplayed()));
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        });
        assertTrue("token kept back", server.received.isEmpty());
        onView(withText(R.string.net_config_trust_cert_button)).inRoot(isDialog()).perform(click());
        await("engine list", 40, () -> {
            try {
                onView(withText("Stockfish")).inRoot(isDialog()).perform(click());
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        });
        onView(withId(R.id.net_config_selected_engine)).perform(scrollTo())
                .check(matches(withText(context.getString(R.string.server_engine_selected, "Stockfish"))));
    }

    private DroidFish startApp() {
        start(new Intent(context, DroidFish.class));
        TestWindows.awaitFocus(instrumentation, activity);
        return (DroidFish)activity;
    }

    @Test public void importedConnectionIsTestedThenUsed() throws Exception {
        DroidFish app = startApp();
        File file = new File(context.getCacheDir(), "qa.chessuci");
        try (FileWriter w = new FileWriter(file)) {
            w.write("{\"type\":\"chess-uci-server\",\"version\":1,\"single_port\":true,\"port\":" +
                    server.port() + ",\"security\":{\"tls\":false,\"auth_method\":\"token\",\"token\":\"secret\"}," +
                    "\"engines\":[{\"name\":\"QA Dragon\",\"port\":" + server.port() +
                    ",\"endpoints\":{\"lan\":{\"host\":\"127.0.0.1\",\"port\":" + server.port() + "}}}]}");
        }
        server.engines = java.util.Arrays.asList("QA Dragon", "Stockfish");
        Method handle = DroidFish.class.getDeclaredMethod("handleChessUciImport", Uri.class);
        handle.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try { handle.invoke(app, Uri.fromFile(file)); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        awaitText(R.string.conn_ready, 40);
        assertEquals("not used before the test", "stockfish", preferences.getString("engine", ""));
        onView(withText(R.string.conn_use_engine)).perform(scrollTo(), click());
        await("engine chosen", 10, () -> profile.getPath().equals(preferences.getString("engine", "")));
        assertTrue(file.delete());
    }

    @Test public void pairedEngineIsNotUsedUnlessChosen() throws Exception {
        DroidFish app = startApp();
        writeProfile("secret", "");
        Method test = DroidFish.class.getDeclaredMethod("testConnection", String.class, boolean.class);
        test.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try { test.invoke(app, profile.getPath(), true); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        awaitText(R.string.conn_ready, 40);
        onView(withId(R.id.conn_close)).perform(scrollTo(), click());
        TestWindows.awaitFocus(instrumentation, app);
        instrumentation.waitForIdleSync();
        assertEquals("stockfish", preferences.getString("engine", ""));
    }

    /** A search that fails is tried again a few times. Each time the board is told,
     *  and the message must stay in place: a new one would take the tap on "Test". */
    @Test public void repeatedFailureKeepsItsMessage() throws Exception {
        writeProfile("secret", "");
        preferences.edit().putString("engine", profile.getPath())
                .putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS)).commit();
        DroidFish app = startApp();
        int button = com.google.android.material.R.id.snackbar_action;
        View[] shown = new View[2];
        instrumentation.runOnMainSync(() -> app.reportEngineError("QA: nothing answered"));
        awaitText(R.string.conn_test_short, 20);
        instrumentation.runOnMainSync(() -> {
            shown[0] = app.findViewById(button);
            app.reportEngineError("QA: nothing answered");
        });
        SystemClock.sleep(1500); // Time for a new message to take the place
        instrumentation.runOnMainSync(() -> shown[1] = app.findViewById(button));
        assertNotNull(shown[0]);
        assertSame(shown[0], shown[1]);
        assertTrue(shown[0].isShown());

        instrumentation.runOnMainSync(() -> app.reportEngineError("QA: refused")); // Something new
        await("new message", 20, () -> {
            try {
                onView(withText("QA: refused")).check(matches(isDisplayed()));
                return true;
            } catch (RuntimeException | AssertionError e) {
                return false;
            }
        });
        tapTest();
        awaitText(R.string.conn_ready, 40);
    }

    @Test public void failedGameLeadsToTheTestAndResumes() throws Exception {
        writeProfile("old", ""); // Rejected at once, without retries
        preferences.edit().putString("engine", profile.getPath())
                .putString("gameMode", Integer.toString(GameMode.ANALYSIS)).commit();
        startApp();
        awaitText(R.string.conn_test_short, 30);
        tapTest();
        awaitText(R.string.conn_failed, 40); // The message on the board has the next text too
        awaitText(R.string.conn_login_failed, 40);

        server.token = "old"; // Solved on the server
        server.received.clear();
        onView(withId(R.id.conn_again)).perform(scrollTo(), click());
        awaitText(R.string.conn_ready, 40);
        onView(withId(R.id.conn_close)).perform(scrollTo(), click());
        await("analysis goes on", 40, () -> {
            for (String line : server.received.toArray(new String[0]))
                if (line.startsWith("go"))
                    return true;
            return false;
        });
    }
}
