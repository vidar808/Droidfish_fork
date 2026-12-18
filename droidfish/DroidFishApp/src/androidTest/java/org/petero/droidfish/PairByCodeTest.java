package org.petero.droidfish;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.SystemClock;
import android.preference.PreferenceManager;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.activities.NetworkEngineConfig;
import org.petero.droidfish.engine.FakeChessServer;
import org.petero.droidfish.engine.NetworkDiscovery;
import org.petero.droidfish.engine.NetworkEngineFiles;

import java.io.File;
import java.lang.reflect.Method;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

/** Pairing with a chess server by the code it shows, for a device that cannot scan
 *  the QR code. The server runs in the test, on this device. */
@RunWith(AndroidJUnit4.class)
public class PairByCodeTest {
    private static final String CODE = "482913";
    /** Not the type of real servers, which may be on the network of the device. */
    private static final String SERVICE_TYPE = "_chess-uci-qa._tcp.";

    private Instrumentation instrumentation;
    private Context context;
    private SharedPreferences preferences;
    private Object previousEngine, previousMode;
    private FakeChessServer server;
    private File paired, pending;
    private Activity activity;
    private NsdManager.RegistrationListener announced;

    @Before public void prepare() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previousEngine = preferences.getAll().get("engine");
        previousMode = preferences.getAll().get("gameMode");
        preferences.edit().putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
                .putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS)).commit();
        File folder = NetworkEngineFiles.privateDirectory(context.getNoBackupFilesDir());
        assertTrue(folder.isDirectory() || folder.mkdirs());
        paired = new File(folder, "QA Paired");
        pending = new File(folder, "QA New");
        assertTrue(!paired.exists() || paired.delete());

        NetworkDiscovery.serviceType = SERVICE_TYPE;
        // On all addresses: a server found on the network is known by that address
        server = new FakeChessServer(0, true);
        server.keyStore = "server";
        server.token = "secret";
        server.engines = java.util.Arrays.asList("QA Paired", "Stockfish");
        server.pairingCode = CODE;
        // What the server's QR code contains
        server.pairingPayload = "{\"type\":\"chess-uci-server\",\"host\":\"127.0.0.1\",\"tls\":true," +
                "\"token\":\"secret\",\"auth_method\":\"token\",\"single_port\":true,\"port\":" +
                server.port() + ",\"fingerprint\":\"" + FakeChessServer.fingerprint("server") + "\"," +
                "\"engines\":[{\"name\":\"QA Paired\",\"port\":" + server.port() + ",\"mdns_name\":\"\"}]}";
    }

    @After public void cleanup() throws Exception {
        if (announced != null)
            ((NsdManager)context.getSystemService(Context.NSD_SERVICE)).unregisterService(announced);
        TestWindows.finishAndWait(instrumentation, activity);
        NetworkDiscovery.serviceType = "_chess-uci._tcp.";
        server.close();
        assertTrue(!paired.exists() || paired.delete());
        SharedPreferences.Editor e = preferences.edit();
        if (previousEngine instanceof String) e.putString("engine", (String)previousEngine); else e.remove("engine");
        if (previousMode instanceof String) e.putString("gameMode", (String)previousMode); else e.remove("gameMode");
        e.commit();
    }

    private void start(Intent intent) {
        activity = instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
    }

    private void openSettings() {
        start(new Intent(context, NetworkEngineConfig.class)
                .putExtra(NetworkEngineConfig.EXTRA_CONFIG_PATH, pending.getPath()));
    }

    private static void await(String what, int seconds, Callable<Boolean> condition) throws Exception {
        long deadline = SystemClock.uptimeMillis() + seconds * 1000;
        while (!condition.call()) {
            assertTrue(what, SystemClock.uptimeMillis() < deadline);
            SystemClock.sleep(100);
        }
    }

    private void awaitText(int text, int seconds, boolean dialog) throws Exception {
        await("shown: " + context.getString(text), seconds, () -> {
            try {
                if (dialog)
                    onView(withText(text)).inRoot(isDialog()).check(matches(isDisplayed()));
                else
                    onView(withText(text)).check(matches(isDisplayed()));
                return true;
            } catch (RuntimeException | AssertionError e) {
                return false;
            }
        });
    }

    /** Choose Enter Code and type into its dialog. */
    private void enterCode(String code, String address) {
        onView(withId(R.id.net_config_enter_code)).perform(scrollTo(), click());
        typeCode(code, address);
    }

    private void typeCode(String code, String address) {
        TestWindows.retry(() -> onView(withId(R.id.pair_code)).inRoot(isDialog())
                .perform(replaceText(code)));
        onView(withId(R.id.pair_address)).inRoot(isDialog()).perform(replaceText(address), closeSoftKeyboard());
        onView(withText(R.string.pair_code_pair)).inRoot(isDialog()).perform(click());
    }

    private String address() {
        return "127.0.0.1:" + server.port();
    }

    @Test public void codeLeadsFromTheBoardToAnEngineThatPlays() throws Exception {
        start(new Intent(context, DroidFish.class));
        TestWindows.awaitFocus(instrumentation, activity);
        DroidFish app = (DroidFish)activity;
        Method settings = DroidFish.class.getDeclaredMethod("launchNetworkEngineConfig", String.class);
        settings.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try { settings.invoke(app, pending.getPath()); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        TestWindows.retry(() -> enterCode("482 913", address())); // As the server prints it

        awaitText(R.string.conn_ready, 40, false);
        assertTrue(paired.isFile());
        assertEquals("stockfish", preferences.getString("engine", ""));
        onView(withText(R.string.conn_use_engine)).perform(scrollTo(), click());
        await("engine in use", 10, () -> paired.getPath().equals(preferences.getString("engine", "")));
        assertFalse("the code is not sent", server.received.toString().contains(CODE));
        assertTrue(server.received.contains("AUTH secret"));
    }

    @Test public void wrongCodeCanBeCorrected() throws Exception {
        openSettings();
        enterCode("000000", address());
        awaitText(R.string.pair_code_wrong, 40, true);
        assertFalse(paired.exists());
        onView(withText(R.string.pair_code_try_again)).inRoot(isDialog()).perform(click());
        // What was typed is still there
        TestWindows.retry(() -> onView(withId(R.id.pair_address)).inRoot(isDialog())
                .check(matches(withText(address()))));
        typeCode(CODE, address());
        await("paired", 40, () -> paired.isFile() && activity.isDestroyed());
        assertEquals(3, server.pairingTries); // Each run counts, also the one that works
    }

    @Test public void codeNeedsSixDigits() throws Exception {
        openSettings();
        enterCode("48291", address());
        onView(withId(R.id.pair_code)).inRoot(isDialog()).check(matches(isDisplayed())); // Still open
        assertTrue(server.received.isEmpty());
    }

    @Test public void serverWithoutACodeSaysSo() throws Exception {
        server.pairingCode = "";
        openSettings();
        enterCode(CODE, address());
        awaitText(R.string.pair_code_closed, 40, true);
        onView(withText(R.string.conn_close)).inRoot(isDialog()).perform(click());
        assertFalse(paired.exists());
    }

    @Test public void serverIsFoundOnTheNetwork() throws Exception {
        // The server announces itself, as chess.py does
        NsdServiceInfo service = new NsdServiceInfo();
        service.setServiceName("QA-Chess-" + server.port());
        service.setServiceType(SERVICE_TYPE);
        service.setPort(server.port());
        CountDownLatch registered = new CountDownLatch(1);
        announced = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo info) { registered.countDown(); }
            @Override public void onRegistrationFailed(NsdServiceInfo info, int error) {}
            @Override public void onServiceUnregistered(NsdServiceInfo info) {}
            @Override public void onUnregistrationFailed(NsdServiceInfo info, int error) {}
        };
        ((NsdManager)context.getSystemService(Context.NSD_SERVICE))
                .registerService(service, NsdManager.PROTOCOL_DNS_SD, announced);
        assertTrue("announced", registered.await(20, TimeUnit.SECONDS));

        openSettings();
        enterCode(CODE, ""); // No address: the app looks for the server
        await("paired", 40, () -> paired.isFile() && activity.isDestroyed());
    }

    @Test public void noServerOnTheNetworkAsksForTheAddress() throws Exception {
        // A type nobody announces: the device may remember the server of another test
        NetworkDiscovery.serviceType = "_chess-uci-none._tcp.";
        openSettings();
        enterCode(CODE, "");
        awaitText(R.string.pair_code_not_found, 40, true);
        assertTrue(server.received.isEmpty());
    }
}
