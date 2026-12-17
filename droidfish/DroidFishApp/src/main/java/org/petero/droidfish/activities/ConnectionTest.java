package org.petero.droidfish.activities;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.FileUtil;
import org.petero.droidfish.R;
import org.petero.droidfish.engine.ConnectionAdvice;
import org.petero.droidfish.engine.MdnsFinder;
import org.petero.droidfish.engine.NetworkProfile;
import org.petero.droidfish.engine.NetworkProfile.RouteKind;
import org.petero.droidfish.engine.PhoneNetwork;
import org.petero.droidfish.engine.RouteTest;
import org.petero.droidfish.engine.RouteTest.EngineResult;
import org.petero.droidfish.engine.RouteTest.Result;
import org.petero.droidfish.engine.RouteTest.State;
import org.petero.droidfish.engine.ServerLink.Problem;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Tests every route to a chess server and says what works and what to do about
 *  the rest. Shown after pairing, from the server settings, and when a game could
 *  not use the server. */
public class ConnectionTest extends AppCompatActivity {
    private static final String TAG = "ConnectionTest";

    /** Network engine file to test. Returned with the result. */
    public static final String EXTRA_ENGINE = "engine";
    /** Lines of a network engine file, to test settings that are not saved. */
    public static final String EXTRA_PROFILE = "profile";
    /** True just after pairing: offers to play with the engine. */
    public static final String EXTRA_PAIRED = "paired";
    /** With RESULT_OK: true if the user wants to play with the engine. */
    public static final String EXTRA_USE = "use";
    /** With RESULT_REVIEW_CERTIFICATE: fingerprint of the server's certificate. */
    public static final String EXTRA_FINGERPRINT = "fingerprint";

    // RESULT_OK: the engine answered
    /** The user wants to scan the server's QR code again. */
    public static final int RESULT_PAIR_AGAIN = RESULT_FIRST_USER;
    /** The user wants to decide whether to trust another certificate. */
    public static final int RESULT_REVIEW_CERTIFICATE = RESULT_FIRST_USER + 1;

    private static final String TAILSCALE_APP = "com.tailscale.ipn";
    private static final String TAILSCALE_SITE = "https://tailscale.com/download/android";

    // Readable on the app's dark background
    private static final int GOOD = 0xFF81C784;
    private static final int NEUTRAL = 0xFFB0BEC5;
    private static final int BAD = 0xFFE57373;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private NetworkProfile profile;
    private boolean paired;
    private boolean offline;
    private RouteTest test;
    private final List<RouteKind> kinds = new ArrayList<>();
    private final List<Result> results = new ArrayList<>();
    private EngineResult engineResult;

    private TextView summary;
    private TextView detail;
    private View progress;
    private LinearLayout routes;
    private TextView hint;
    private Button use;
    private Button fix;
    private Button again;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(DroidFishApp.setLanguage(newBase, false));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_connection_test);
        setTitle(R.string.conn_title);
        summary = findViewById(R.id.conn_summary);
        detail = findViewById(R.id.conn_summary_detail);
        progress = findViewById(R.id.conn_progress);
        routes = findViewById(R.id.conn_routes);
        hint = findViewById(R.id.conn_hint);
        use = findViewById(R.id.conn_use);
        fix = findViewById(R.id.conn_fix);
        again = findViewById(R.id.conn_again);

        paired = getIntent().getBooleanExtra(EXTRA_PAIRED, false);
        String[] lines = getIntent().getStringArrayExtra(EXTRA_PROFILE);
        String engine = getIntent().getStringExtra(EXTRA_ENGINE);
        if (lines == null) {
            try {
                lines = FileUtil.readFile(engine == null ? "" : engine);
            } catch (IOException e) {
                Log.w(TAG, "Cannot read " + engine, e);
                lines = new String[0];
            }
        }
        profile = NetworkProfile.parse(lines);

        setResult(RESULT_CANCELED, result());
        use.setOnClickListener(v -> {
            setResult(RESULT_OK, result().putExtra(EXTRA_USE, true));
            finish();
        });
        findViewById(R.id.conn_close).setOnClickListener(v -> finish());
        again.setOnClickListener(v -> startTest());
        startTest();
    }

    @Override
    protected void onDestroy() {
        if (test != null)
            test.cancel();
        super.onDestroy();
    }

    private Intent result() {
        return new Intent().putExtra(EXTRA_ENGINE, getIntent().getStringExtra(EXTRA_ENGINE));
    }

    private void startTest() {
        results.clear();
        engineResult = null;
        PhoneNetwork phone = PhoneNetwork.current();
        offline = phone.offline();
        final RouteTest[] current = new RouteTest[1];
        test = current[0] = new RouteTest(profile, new MdnsFinder(getApplicationContext()), phone,
                new RouteTest.Listener() {
            @Override
            public void routeTested(Result result) {
                post(() -> showRoute(result));
            }
            @Override
            public void engineTested(EngineResult result) {
                post(() -> {
                    engineResult = result;
                    showSummary(false);
                });
            }
            @Override
            public void finished() {
                post(() -> showSummary(true));
            }
            private void post(Runnable show) {
                handler.post(() -> {
                    if (test == current[0] && !isFinishing() && !isDestroyed())
                        show.run();
                });
            }
        });

        kinds.clear();
        kinds.addAll(test.kinds());
        routes.removeAllViews();
        for (RouteKind kind : kinds) {
            View row = LayoutInflater.from(this).inflate(R.layout.connection_route, routes, false);
            ((TextView)row.findViewById(R.id.route_title)).setText(ConnectionAdvice.title(kind));
            routes.addView(row);
        }
        summary.setText(R.string.conn_testing);
        summary.setTextColor(NEUTRAL);
        detail.setVisibility(View.GONE);
        hint.setVisibility(View.GONE);
        fix.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        again.setEnabled(false);
        use.setVisibility(View.GONE);
        test.start();
    }

    private void showRoute(Result r) {
        results.add(r);
        View row = routes.getChildAt(kinds.indexOf(r.kind));
        TextView state = row.findViewById(R.id.route_state);
        state.setText(ConnectionAdvice.state(r));
        state.setTextColor(r.state == State.NOT_HERE || r.tailscaleOff ? NEUTRAL
                           : r.state == State.FAILED ? BAD : GOOD);
        TextView message = row.findViewById(R.id.route_message);
        message.setText(ConnectionAdvice.route(this, r));
        message.setVisibility(View.VISIBLE);
        if (r.tailscaleOff) {
            View open = row.findViewById(R.id.route_action);
            open.setVisibility(View.VISIBLE);
            open.setOnClickListener(v -> openTailscale());
        }
    }

    /** The overall answer. It is given as soon as the engine has answered, while
     *  slower routes may still be under test. */
    private void showSummary(boolean finished) {
        boolean ready = engineResult != null && engineResult.problem == null;
        if (finished) {
            progress.setVisibility(View.GONE);
            again.setEnabled(true);
        }
        if (ready) {
            setResult(RESULT_OK, result());
            summary.setText(R.string.conn_ready);
            summary.setTextColor(GOOD);
            show(detail, getString(R.string.conn_ready_detail, engineResult.name));
            if (paired)
                use.setVisibility(View.VISIBLE);
            if (kinds.equals(Collections.singletonList(RouteKind.HOME)))
                show(hint, getString(R.string.conn_home_only));
            return;
        }
        if (!finished)
            return;

        setResult(RESULT_CANCELED, result());
        Result inUse = null, pairAgain = null, certificate = null, other = null;
        boolean away = false;
        for (Result r : results) {
            if (r.state == State.IN_USE)
                inUse = r;
            else if (r.state == State.NOT_HERE)
                away = true;
            else if (r.state == State.FAILED && ConnectionAdvice.pairAgain(r.problem))
                pairAgain = r;
            else if (r.state == State.FAILED && !r.tailscaleOff)
                other = r;
            if (r.state == State.FAILED && (r.problem == Problem.CERTIFICATE_CHANGED ||
                                            r.problem == Problem.CERTIFICATE_UNKNOWN))
                certificate = r;
        }
        if (engineResult != null) {
            summary.setText(R.string.conn_engine_failed);
            show(detail, ConnectionAdvice.engine(this, profile, engineResult));
        } else if (inUse != null) {
            summary.setText(R.string.conn_in_use);
            summary.setTextColor(GOOD);
            return;
        } else {
            summary.setText(R.string.conn_failed);
            if (offline)
                show(detail, getString(R.string.conn_offline));
            else if (kinds.isEmpty())
                show(detail, getString(R.string.conn_not_configured));
            else if (paired)
                show(detail, getString(R.string.conn_saved));
        }
        summary.setTextColor(BAD);

        if (certificate != null && !paired) {
            final String fingerprint = certificate.fingerprint;
            showFix(R.string.conn_review_certificate, RESULT_REVIEW_CERTIFICATE,
                    result().putExtra(EXTRA_FINGERPRINT, fingerprint));
        } else if (pairAgain != null || kinds.isEmpty()) {
            showFix(R.string.conn_pair_again, RESULT_PAIR_AGAIN, result());
        } else if (!offline && (other != null || engineResult != null)) {
            show(hint, getString(R.string.conn_server_check));
        } else if (away && kinds.equals(Collections.singletonList(RouteKind.HOME))) {
            show(hint, getString(R.string.conn_home_only));
        }
    }

    private static void show(TextView view, String text) {
        view.setText(text);
        view.setVisibility(View.VISIBLE);
    }

    private void showFix(int label, int resultCode, Intent data) {
        fix.setText(label);
        fix.setVisibility(View.VISIBLE);
        fix.setOnClickListener(v -> {
            setResult(resultCode, data);
            finish();
        });
    }

    private void openTailscale() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(TAILSCALE_APP);
        if (intent == null)
            intent = new Intent(Intent.ACTION_VIEW, Uri.parse(TAILSCALE_SITE));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "Cannot open Tailscale", e);
        }
    }
}
