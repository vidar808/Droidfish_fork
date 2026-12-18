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

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.FileUtil;
import org.petero.droidfish.R;
import org.petero.droidfish.engine.ConnectionAdvice;
import org.petero.droidfish.engine.EngineUtil;
import org.petero.droidfish.engine.MdnsFinder;
import org.petero.droidfish.engine.NetworkDiscovery;
import org.petero.droidfish.engine.NetworkEngineFiles;
import org.petero.droidfish.engine.NetworkEngineImport;
import org.petero.droidfish.engine.NetworkProfile;
import org.petero.droidfish.engine.ServerLink;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/** Activity for configuring a network chess engine connection. */
public class NetworkEngineConfig extends AppCompatActivity {
    private static final String TAG = "NetworkEngineConfig";
    public static final String EXTRA_CONFIG_PATH = "configPath";
    public static final String EXTRA_ENGINE_NAME = "engineName";
    public static final String EXTRA_ACTIVATE_ENGINE = "activateEngine";
    /** True to open the QR code scanner at once. */
    public static final String EXTRA_SCAN_QR = "scanQr";
    public static final int RESULT_DELETED = 100;
    public static final int RESULT_IMPORT_FILE = 101;

    private static final int PERMISSION_REQUEST_CAMERA = 1001;
    private static final int RESULT_SCAN_QR = 2001;
    private static final int REQUEST_IMPORT_FILE = 2002;
    private static final int REQUEST_TEST = 2003;
    private static final int REPLY_TIMEOUT_MS = 8000;

    // UI references
    private EditText hostView;
    private EditText tailscaleHostView;
    private EditText portView;
    private CheckBox tlsView;
    private EditText authTokenView;
    private EditText pskView;
    private Spinner securitySpinner;
    private View tokenRow;
    private View pskRow;
    private View fingerprintRow;
    private TextView fingerprintValue;
    private Button testButton;
    private ProgressBar testProgress;
    private TextView testResult;
    private ListView enginesList;
    private Button discoverButton;
    private Button fetchEnginesButton;
    private TextView selectedEngineLabel;

    private String configPath;
    private String engineName;
    private String selectedEngineName = "";

    // mDNS "Find Servers" state, cancelled in onDestroy()
    private final Handler discoveryHandler = new Handler(Looper.getMainLooper());
    private NetworkDiscovery discovery;
    private Runnable discoveryTimeout;
    /** Connection in progress, closed in onDestroy() */
    private ServerLink serverLink;
    /** Pairing by code in progress, cancelled in onDestroy() */
    private CodePairingRun codePairing;
    private String lastPairingCode = "";
    private String lastPairingAddress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_network_engine_config);
        setTitle(R.string.net_config_title);

        configPath = getIntent().getStringExtra(EXTRA_CONFIG_PATH);
        engineName = getIntent().getStringExtra(EXTRA_ENGINE_NAME);

        // Bind views
        hostView = findViewById(R.id.net_config_host);
        tailscaleHostView = findViewById(R.id.net_config_tailscale_host);
        portView = findViewById(R.id.net_config_port);
        tlsView = findViewById(R.id.net_config_tls);
        authTokenView = findViewById(R.id.net_config_auth_token);
        pskView = findViewById(R.id.net_config_psk);
        securitySpinner = findViewById(R.id.net_config_security_spinner);
        tokenRow = findViewById(R.id.net_config_token_row);
        pskRow = findViewById(R.id.net_config_psk_row);
        fingerprintRow = findViewById(R.id.net_config_fingerprint_row);
        fingerprintValue = findViewById(R.id.net_config_fingerprint_value);
        testButton = findViewById(R.id.net_config_test);
        testProgress = findViewById(R.id.net_config_test_progress);
        testResult = findViewById(R.id.net_config_test_result);
        enginesList = findViewById(R.id.net_config_engines_list);
        discoverButton = findViewById(R.id.net_config_discover);
        fetchEnginesButton = findViewById(R.id.net_config_fetch_engines);
        selectedEngineLabel = findViewById(R.id.net_config_selected_engine);

        setupSecuritySpinner();
        loadConfig();
        setupButtons();
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_SCAN_QR, false))
            scanQr();
    }

    private void setupSecuritySpinner() {
        String[] methods = {
            getString(R.string.net_config_auth_none),
            getString(R.string.net_config_auth_token),
            getString(R.string.net_config_auth_psk),
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, methods);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        securitySpinner.setAdapter(adapter);

        securitySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                updateSecurityVisibility(pos);
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void updateSecurityVisibility(int securityIndex) {
        // 0=None, 1=TLS+Token, 2=PSK
        switch (securityIndex) {
            case 0: // None
                tlsView.setVisibility(View.GONE);
                tokenRow.setVisibility(View.GONE);
                pskRow.setVisibility(View.GONE);
                fingerprintRow.setVisibility(View.GONE);
                break;
            case 1: // TLS + Token
                tlsView.setVisibility(View.VISIBLE);
                tokenRow.setVisibility(View.VISIBLE);
                pskRow.setVisibility(View.GONE);
                fingerprintRow.setVisibility(View.VISIBLE);
                break;
            case 2: // PSK
                tlsView.setVisibility(View.VISIBLE);
                tokenRow.setVisibility(View.GONE);
                pskRow.setVisibility(View.VISIBLE);
                fingerprintRow.setVisibility(View.VISIBLE);
                break;
        }
    }

    private void loadConfig() {
        if (configPath == null || configPath.isEmpty())
            return;

        String hostName = "";
        String port = "0";
        boolean useTLS = false;
        String authToken = "";
        String fingerprint = "";
        String authMethod = "token";
        String pskKey = "";

        try {
            if (EngineUtil.isNetEngine(configPath)) {
                String[] lines = FileUtil.readFile(configPath);
                if (lines.length > 1) hostName = lines[1];
                if (lines.length > 2) port = lines[2];
                if (lines.length > 3) useTLS = "tls".equalsIgnoreCase(lines[3].trim());
                if (lines.length > 4) authToken = lines[4].trim();
                if (lines.length > 5) fingerprint = lines[5].trim();
                if (lines.length > 6) authMethod = lines[6].trim();
                if (lines.length > 7) pskKey = lines[7].trim();
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to read config", e);
        }

        // Read selected engine (line 13) and Tailscale host (line 14)
        String tailscaleHost = "";
        try {
            if (EngineUtil.isNetEngine(configPath)) {
                String[] lines2 = FileUtil.readFile(configPath);
                if (lines2.length > 13) {
                    selectedEngineName = lines2[13].trim();
                }
                if (lines2.length > 14) {
                    tailscaleHost = lines2[14].trim();
                }
            }
        } catch (IOException ignore) {}
        tailscaleHostView.setText(tailscaleHost);

        hostView.setText(hostName);
        portView.setText(port);
        tlsView.setChecked(useTLS);
        authTokenView.setText(authToken);
        pskView.setText(pskKey);

        if (!fingerprint.isEmpty()) {
            fingerprintValue.setText(fingerprint);
            fingerprintRow.setVisibility(View.VISIBLE);
        }

        // Show selected engine if set
        if (!selectedEngineName.isEmpty()) {
            selectedEngineLabel.setText(String.format(getString(R.string.server_engine_selected),
                    selectedEngineName));
            selectedEngineLabel.setVisibility(View.VISIBLE);
        }

        // Set spinner based on auth method
        if ("psk".equals(authMethod)) {
            securitySpinner.setSelection(2);
        } else if ("none".equals(authMethod) || (authToken.isEmpty() && pskKey.isEmpty() && !useTLS)) {
            securitySpinner.setSelection(0);
        } else {
            securitySpinner.setSelection(1);
        }
    }

    private void setupButtons() {
        // Scan QR
        findViewById(R.id.net_config_scan_qr).setOnClickListener(v -> scanQr());

        // Import File
        findViewById(R.id.net_config_import_file).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_IMPORT_FILE);
        });

        // Pair by a code that the server shows
        findViewById(R.id.net_config_enter_code).setOnClickListener(v -> askPairingCode());

        // Discover
        discoverButton.setOnClickListener(v -> startDiscovery());

        // Fetch engine list from server
        fetchEnginesButton.setOnClickListener(v -> fetchEngineList());

        // Test connection
        testButton.setOnClickListener(v -> testConnection());

        // Save
        findViewById(R.id.net_config_save).setOnClickListener(v -> {
            if (saveConfig()) {
                setResult(RESULT_OK);
                finish();
            }
        });

        // Cancel
        findViewById(R.id.net_config_cancel).setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });

        // Delete
        Button deleteBtn = findViewById(R.id.net_config_delete);
        if (configPath != null && new File(configPath).exists()) {
            deleteBtn.setOnClickListener(v -> confirmDelete());
        } else {
            deleteBtn.setVisibility(View.GONE);
        }
    }

    /** The settings on screen as the lines of a network engine file. Settings that
     *  are not on screen are kept from the saved file. */
    private String[] formLines() throws IOException {
        String[] saved = new String[0];
        if (configPath != null && new File(configPath).isFile())
            saved = FileUtil.readFile(configPath);
        String authMethod;
        switch (securitySpinner.getSelectedItemPosition()) {
            case 2: authMethod = "psk"; break;
            case 0: authMethod = "none"; break;
            default: authMethod = "token"; break;
        }
        List<String> lines = new ArrayList<>(Arrays.asList(
                "NETE",
                text(hostView),
                text(portView),
                tlsView.isChecked() ? "tls" : "notls",
                text(authTokenView),
                text(fingerprintValue),
                authMethod,
                text(pskView)));
        for (int index = 8; index <= 12; index++)
            lines.add(saved.length > index ? saved[index] : "");
        lines.add(selectedEngineName);
        lines.add(text(tailscaleHostView));
        if (saved.length > 15)
            lines.add(saved[15]);
        return lines.toArray(new String[0]);
    }

    private static String text(TextView view) {
        return view.getText().toString().trim();
    }

    private boolean saveConfig() {
        if (configPath == null || configPath.isEmpty())
            return false;
        String[] lines;
        try {
            lines = formLines();
        } catch (IOException exception) {
            DroidFishApp.toast(R.string.import_failed, Toast.LENGTH_SHORT);
            return false;
        }
        File folder = new File(configPath).getParentFile();
        if (folder == null || (!folder.isDirectory() && !folder.mkdirs())) {
            DroidFishApp.toast(R.string.import_failed, Toast.LENGTH_SHORT);
            return false;
        }
        try (FileWriter fw = new FileWriter(new File(configPath), false)) {
            for (String line : lines)
                fw.write(line + "\n");
        } catch (IOException e) {
            DroidFishApp.toast(e.getMessage(), Toast.LENGTH_LONG);
            return false;
        }
        return true;
    }

    private void confirmDelete() {
        String msg = configPath;
        if (msg.lastIndexOf('/') >= 0)
            msg = msg.substring(msg.lastIndexOf('/') + 1);

        // Count associated engine files that share the same host:port
        File[] associated = findAssociatedEngineFiles();
        String displayMsg = getString(R.string.network_engine) + ": " + msg;
        if (associated.length > 0) {
            displayMsg += "\n\n" + (associated.length) + " associated engine(s) will also be removed.";
        }

        new AlertDialog.Builder(this)
            .setTitle(R.string.delete_network_engine)
            .setMessage(displayMsg)
            .setPositiveButton(R.string.yes, (dialog, which) -> {
                // Delete associated engine NETE files that share same host:port
                for (File f : associated) {
                    f.delete();
                }
                new File(configPath).delete();
                setResult(RESULT_DELETED);
                finish();
            })
            .setNegativeButton(R.string.no, null)
            .show();
    }

    /** Find all NETE files in the same directory that share the same host:port
     *  as this config file (excluding this file itself). */
    private File[] findAssociatedEngineFiles() {
        File configFile = new File(configPath);
        File dir = configFile.getParentFile();
        if (dir == null || !dir.isDirectory())
            return new File[0];

        // Read host:port from the file being deleted
        String serverKey;
        try {
            String[] lines = FileUtil.readFile(configPath);
            if (lines.length < 3) return new File[0];
            serverKey = lines[1].trim() + ":" + lines[2].trim();
        } catch (IOException e) {
            return new File[0];
        }

        List<File> matches = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return new File[0];

        for (File f : files) {
            if (!f.isFile() || f.equals(configFile))
                continue;
            if (!EngineUtil.isNetEngine(f.getAbsolutePath()))
                continue;
            try {
                String[] lines = FileUtil.readFile(f.getAbsolutePath());
                if (lines.length >= 3) {
                    String key = lines[1].trim() + ":" + lines[2].trim();
                    if (key.equals(serverKey)) {
                        matches.add(f);
                    }
                }
            } catch (IOException ignore) {}
        }
        return matches.toArray(new File[0]);
    }

    // ---------------------------------------------------------------
    // QR Scanner
    // ---------------------------------------------------------------

    private void scanQr() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA}, PERMISSION_REQUEST_CAMERA);
        } else {
            launchQrScanner();
        }
    }

    private void launchQrScanner() {
        try {
            Intent intent = new Intent("com.google.zxing.client.android.SCAN");
            intent.putExtra("SCAN_MODE", "QR_CODE_MODE");
            startActivityForResult(intent, RESULT_SCAN_QR);
        } catch (ActivityNotFoundException e) {
            try {
                Intent intent = new Intent(this,
                        Class.forName("com.journeyapps.barcodescanner.CaptureActivity"));
                startActivityForResult(intent, RESULT_SCAN_QR);
            } catch (ClassNotFoundException | ActivityNotFoundException ex) {
                DroidFishApp.toast("QR scanner not available. Install Barcode Scanner app.",
                        Toast.LENGTH_LONG);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == PERMISSION_REQUEST_CAMERA) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                launchQrScanner();
            } else {
                DroidFishApp.toast(getString(R.string.qr_camera_permission), Toast.LENGTH_SHORT);
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == RESULT_SCAN_QR && resultCode == RESULT_OK && data != null) {
            String content = data.getStringExtra("SCAN_RESULT");
            handleQrScanResult(content);
        } else if (requestCode == REQUEST_IMPORT_FILE && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (FileUtil.isChessUciFile(getContentResolver(), uri)) {
                Intent result = new Intent();
                result.setData(uri);
                setResult(RESULT_IMPORT_FILE, result);
                finish();
            } else {
                DroidFishApp.toast(getString(R.string.net_config_not_chessuci), Toast.LENGTH_SHORT);
            }
        } else if (requestCode == REQUEST_TEST) {
            if (resultCode == ConnectionTest.RESULT_PAIR_AGAIN)
                scanQr();
            else if (resultCode == ConnectionTest.RESULT_REVIEW_CERTIFICATE && data != null)
                askTrustCertificate(text(fingerprintValue),
                        data.getStringExtra(ConnectionTest.EXTRA_FINGERPRINT),
                        this::openConnectionTest);
        }
    }

    private void handleQrScanResult(String qrContent) {
        if (qrContent == null || qrContent.isEmpty()) {
            DroidFishApp.toast(R.string.qr_scan_failed, Toast.LENGTH_SHORT);
            return;
        }
        try {
            List<NetworkEngineImport.Profile> profiles = NetworkEngineImport.fromQr(qrContent);
            if (profiles.size() == 1)
                installProfiles(profiles);
            else
                showMultiEngineDialog(profiles);
        } catch (org.json.JSONException e) {
            DroidFishApp.toast(R.string.qr_invalid_payload, Toast.LENGTH_SHORT);
        }
    }

    // ---------------------------------------------------------------
    // mDNS Discovery
    // ---------------------------------------------------------------

    private void startDiscovery() {
        discoverButton.setEnabled(false);
        discoverButton.setText(R.string.discovering_servers);

        final NetworkDiscovery discovery = new NetworkDiscovery(this);
        this.discovery = discovery;
        discovery.startDiscovery(new NetworkDiscovery.DiscoveryListener() {
            @Override
            public void onEngineFound(NetworkDiscovery.DiscoveredEngine engine) {}
            @Override
            public void onEngineRemoved(String serviceName) {}
            @Override
            public void onDiscoveryError(String message) {
                if (isFinishing() || isDestroyed())
                    return;
                discoverButton.setEnabled(true);
                discoverButton.setText(R.string.discover_servers);
                DroidFishApp.toast(message, Toast.LENGTH_SHORT);
            }
        });

        discoveryTimeout = () -> {
            discoveryTimeout = null;
            discovery.stopDiscovery();
            if (isFinishing() || isDestroyed())
                return;
            discoverButton.setEnabled(true);
            discoverButton.setText(R.string.discover_servers);

            List<NetworkDiscovery.DiscoveredEngine> found = discovery.getDiscoveredEngines();
            if (found.isEmpty()) {
                DroidFishApp.toast(getString(R.string.no_servers_found), Toast.LENGTH_SHORT);
            } else if (found.size() == 1) {
                useDiscoveredEngine(found.get(0));
            } else {
                showDiscoveredEngineDialog(found);
            }
        };
        discoveryHandler.postDelayed(discoveryTimeout, 3000);
    }

    @Override
    protected void onDestroy() {
        if (discoveryTimeout != null) {
            discoveryHandler.removeCallbacks(discoveryTimeout);
            discoveryTimeout = null;
        }
        if (discovery != null) {
            discovery.stopDiscovery();
            discovery = null;
        }
        if (serverLink != null)
            serverLink.close();
        if (codePairing != null)
            codePairing.cancel();
        super.onDestroy();
    }

    private void useDiscoveredEngine(NetworkDiscovery.DiscoveredEngine engine) {
        hostView.setText(engine.host);
        portView.setText(String.valueOf(engine.port));
        // Anyone on the local network can announce a server, so an announcement may
        // turn TLS on but never off. Without TLS the access token is sent in clear
        // text; only the user can decide that, with the check box.
        if (engine.tls)
            tlsView.setChecked(true);
    }

    private void showDiscoveredEngineDialog(List<NetworkDiscovery.DiscoveredEngine> engines) {
        String[] items = new String[engines.size()];
        for (int i = 0; i < engines.size(); i++) {
            items[i] = engines.get(i).toString();
        }
        new AlertDialog.Builder(this)
            .setTitle(R.string.select_discovered_engine)
            .setItems(items, (dialog, which) -> useDiscoveredEngine(engines.get(which)))
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    // ---------------------------------------------------------------
    // Pairing by code
    // ---------------------------------------------------------------

    /** Ask for the code that the server shows, and where the server is if the app
     *  cannot find it. */
    private void askPairingCode() {
        View view = getLayoutInflater().inflate(R.layout.dialog_pair_by_code, null);
        final EditText code = view.findViewById(R.id.pair_code);
        final EditText address = view.findViewById(R.id.pair_address);
        code.setText(lastPairingCode);
        address.setText(lastPairingAddress != null ? lastPairingAddress : text(hostView));
        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(R.string.pair_code_title)
            .setView(view)
            .setPositiveButton(R.string.pair_code_pair, null) // Set below: it may refuse
            .setNegativeButton(R.string.cancel, null)
            .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
            String digits = code.getText().toString().replaceAll("[^0-9]", "");
            if (digits.length() != ServerLink.PAIRING_CODE_DIGITS) {
                code.setError(getString(R.string.pair_code_digits));
                return;
            }
            lastPairingCode = digits;
            lastPairingAddress = address.getText().toString().trim();
            dialog.dismiss();
            codePairing = new CodePairingRun(digits);
            codePairing.start(lastPairingAddress);
        }));
        // Typing the code is all there is to do here
        if (dialog.getWindow() != null)
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        code.requestFocus();
        dialog.show();
    }

    /** One run of pairing by code: find the server, unless its address was typed,
     *  then try the code there. */
    private final class CodePairingRun {
        private static final int SEARCH_MS = 4000;
        /** Long enough to hear from a second server after the first one answered */
        private static final int QUIET_MS = 700;
        private static final int POLL_MS = 200;

        private final String code;
        private final AlertDialog progress;
        private final long started = SystemClock.uptimeMillis();
        private NetworkDiscovery search;
        private int found;
        private long foundAt;
        private volatile boolean cancelled;
        private volatile ServerLink link;

        CodePairingRun(String code) {
            this.code = code;
            progress = new AlertDialog.Builder(NetworkEngineConfig.this)
                .setTitle(R.string.pair_code_title)
                .setMessage(R.string.pair_code_searching)
                .setNegativeButton(R.string.cancel, (d, which) -> cancel())
                .setCancelable(false)
                .create();
        }

        void start(String address) {
            progress.show();
            if (!address.isEmpty()) {
                tryServers(Collections.singletonList(new Server(address)));
                return;
            }
            search = new NetworkDiscovery(NetworkEngineConfig.this);
            search.startDiscovery(new NetworkDiscovery.DiscoveryListener() {
                @Override
                public void onEngineFound(NetworkDiscovery.DiscoveredEngine engine) {}
                @Override
                public void onEngineRemoved(String serviceName) {}
                @Override
                public void onDiscoveryError(String message) {
                    foundAt = -SEARCH_MS; // Ends the search at the next look
                }
            });
            discoveryHandler.postDelayed(this::look, POLL_MS);
        }

        /** Go on when the servers on the network have had time to answer. */
        private void look() {
            if (cancelled)
                return;
            long now = SystemClock.uptimeMillis();
            List<NetworkDiscovery.DiscoveredEngine> engines = search.getDiscoveredEngines();
            if (engines.size() != found) {
                found = engines.size();
                foundAt = now;
            }
            boolean enough = found > 0 && now - foundAt >= QUIET_MS;
            if (!enough && now - started < SEARCH_MS && foundAt >= 0) {
                discoveryHandler.postDelayed(this::look, POLL_MS);
                return;
            }
            search.stopDiscovery();
            List<Server> servers = new ArrayList<>();
            List<String> hosts = new ArrayList<>();
            for (NetworkDiscovery.DiscoveredEngine engine : engines) {
                // A server with a port for each engine pairs on any of them
                if (!hosts.contains(engine.host)) {
                    hosts.add(engine.host);
                    servers.add(new Server(engine.host, engine.port));
                }
            }
            if (servers.isEmpty())
                failed(getString(R.string.pair_code_not_found));
            else
                tryServers(servers);
        }

        /** Try the code on each server until one takes it. A server that shows no
         *  code says so, which costs nothing; a wrong code costs one of its tries,
         *  so nothing else is tried after that. */
        private void tryServers(final List<Server> servers) {
            new Thread(() -> {
                ServerLink.Failure failure = null;
                for (final Server server : servers) {
                    if (cancelled)
                        return;
                    runOnUiThread(() -> progress.setMessage(
                            getString(R.string.pair_code_pairing, server.host)));
                    ServerLink l = ServerLink.forPairing(server.host, server.port, REPLY_TIMEOUT_MS);
                    link = l;
                    try {
                        final String payload = l.pair(code);
                        runOnUiThread(() -> paired(payload));
                        return;
                    } catch (ServerLink.Failure e) {
                        if (failure == null || rank(e.problem) > rank(failure.problem))
                            failure = e;
                        if (e.problem == ServerLink.Problem.PAIRING_WRONG_CODE)
                            break;
                    }
                }
                final ServerLink.Failure result = failure;
                runOnUiThread(() -> failed(ConnectionAdvice.failure(NetworkEngineConfig.this, result)));
            }).start();
        }

        /** Which failure to report if several servers were tried. */
        private int rank(ServerLink.Problem problem) {
            switch (problem) {
            case PAIRING_WRONG_CODE:  return 3;
            case PAIRING_CLOSED:      return 2;
            case PAIRING_UNSUPPORTED: return 1;
            default:                  return 0;
            }
        }

        private void paired(String payload) {
            if (cancelled || isFinishing() || isDestroyed())
                return;
            progress.dismiss();
            lastPairingCode = ""; // It worked once
            handleQrScanResult(payload);
        }

        private void failed(String message) {
            if (cancelled || isFinishing() || isDestroyed())
                return;
            progress.dismiss();
            new AlertDialog.Builder(NetworkEngineConfig.this)
                .setTitle(R.string.pair_code_title)
                .setMessage(message)
                .setPositiveButton(R.string.pair_code_try_again, (d, which) -> askPairingCode())
                .setNegativeButton(R.string.conn_close, null)
                .show();
        }

        void cancel() {
            cancelled = true;
            if (search != null)
                search.stopDiscovery();
            ServerLink l = link;
            if (l != null)
                l.close();
            progress.dismiss();
        }
    }

    /** Where to pair. */
    private static final class Server {
        final String host;
        final int port;

        Server(String host, int port) {
            this.host = host;
            this.port = port;
        }

        /** From "host" or "host:port" as the user typed it. An IPv6 address has
         *  several colons and is taken as a host. */
        Server(String address) {
            int colon = address.lastIndexOf(':');
            int typedPort = 0;
            if (colon > 0 && address.indexOf(':') == colon) {
                try {
                    typedPort = Integer.parseInt(address.substring(colon + 1).trim());
                    address = address.substring(0, colon);
                } catch (NumberFormatException ignore) {
                }
            }
            host = address.trim();
            port = typedPort > 0 && typedPort <= 65535 ? typedPort : ServerLink.USUAL_PORT;
        }
    }

    // ---------------------------------------------------------------
    // Multi-engine (C2)
    // ---------------------------------------------------------------

    private void showMultiEngineDialog(List<NetworkEngineImport.Profile> profiles) {
        String[] items = new String[profiles.size()];
        for (int i = 0; i < profiles.size(); i++)
            items[i] = profiles.get(i).toString();

        new AlertDialog.Builder(this)
            .setTitle(R.string.net_config_select_engines)
            .setItems(items, (dialog, which) ->
                    installProfiles(Collections.singletonList(profiles.get(which))))
            .setNeutralButton(R.string.net_config_configure_all,
                    (dialog, which) -> installProfiles(profiles))
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    /** What pairing or a connection file changed in the engine list: pairing again
     *  with the same computer updates its engines and adds none. */
    public static String installedMessage(android.content.res.Resources res, int added, int updated) {
        String text = "";
        if (added > 0 || updated == 0)
            text = res.getQuantityString(R.plurals.net_engines_added, added, added);
        if (updated > 0) {
            if (!text.isEmpty())
                text += "\n";
            text += res.getQuantityString(R.plurals.net_engines_updated, updated, updated);
        }
        return text;
    }

    private void installProfiles(List<NetworkEngineImport.Profile> profiles) {
        try {
            File directory = NetworkEngineFiles.privateDirectory(getNoBackupFilesDir());
            List<String> replaced = new ArrayList<>();
            List<String> installed = NetworkEngineImport.install(directory, profiles, replaced);
            DroidFishApp.toast(installedMessage(getResources(),
                    installed.size() - replaced.size(), replaced.size()), Toast.LENGTH_SHORT);
            Intent result = new Intent();
            result.putExtra(EXTRA_ACTIVATE_ENGINE, installed.get(0));
            setResult(RESULT_OK, result);
            finish();
        } catch (IOException exception) {
            DroidFishApp.toast(R.string.import_failed, Toast.LENGTH_SHORT);
        }
    }

    // ---------------------------------------------------------------
    // Engine list and connection test
    // ---------------------------------------------------------------

    /** The settings on screen, or null after telling the user what is missing. */
    private NetworkProfile formProfile() {
        int port = -1;
        try {
            port = Integer.parseInt(text(portView));
        } catch (NumberFormatException ignore) {
        }
        if (port < 1 || port > 65535) {
            showTestResult(getString(R.string.invalid_network_port), false);
            return null;
        }
        try {
            NetworkProfile profile = NetworkProfile.parse(formLines());
            if (!profile.routes().isEmpty())
                return profile;
        } catch (IOException e) {
            Log.w(TAG, "Cannot read " + configPath, e);
        }
        showTestResult(getString(R.string.network_engine_config_error), false);
        return null;
    }

    private interface LinkTask {
        /** Runs on a background thread. */
        void run(ServerLink link) throws ServerLink.Failure;
    }

    /** Connect as a game would, by the first route that works, and run "task".
     *  If no certificate is trusted yet, ask the user first, then run "retry". */
    private void withServer(NetworkProfile profile, LinkTask task, Runnable retry) {
        testButton.setEnabled(false);
        fetchEnginesButton.setEnabled(false);
        testProgress.setVisibility(View.VISIBLE);
        testResult.setVisibility(View.GONE);
        final ServerLink link = new ServerLink(profile, new MdnsFinder(getApplicationContext()),
                                               REPLY_TIMEOUT_MS);
        serverLink = link;
        new Thread(() -> {
            ServerLink.Failure failure = null;
            try {
                link.openAny();
                task.run(link);
            } catch (ServerLink.Failure e) {
                failure = e;
            } finally {
                link.close();
            }
            final ServerLink.Failure result = failure;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed())
                    return;
                testButton.setEnabled(true);
                fetchEnginesButton.setEnabled(true);
                testProgress.setVisibility(View.GONE);
                if (result == null)
                    return;
                if (result.problem == ServerLink.Problem.CERTIFICATE_UNKNOWN ||
                        result.problem == ServerLink.Problem.CERTIFICATE_CHANGED)
                    askTrustCertificate(profile.fingerprint, result.fingerprint, retry);
                else
                    showTestResult(ConnectionAdvice.failure(this, result), false);
            });
        }).start();
    }

    private void fetchEngineList() {
        NetworkProfile profile = formProfile();
        if (profile == null)
            return;
        withServer(profile, link -> {
            link.login();
            List<String> engines = link.engines();
            runOnUiThread(() -> showEngineList(engines));
        }, this::fetchEngineList);
    }

    private void showEngineList(List<String> engines) {
        if (isFinishing() || isDestroyed())
            return;
        if (engines.isEmpty()) {
            showTestResult(getString(R.string.no_engine_selection), false);
            return;
        }
        final String[] items = engines.toArray(new String[0]);
        new AlertDialog.Builder(this)
            .setTitle(R.string.select_server_engine)
            .setItems(items, (dialog, which) -> {
                selectedEngineName = items[which];
                selectedEngineLabel.setText(String.format(
                        getString(R.string.server_engine_selected), selectedEngineName));
                selectedEngineLabel.setVisibility(View.VISIBLE);
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void testConnection() {
        NetworkProfile profile = formProfile();
        if (profile == null)
            return;
        if (profile.tls && profile.fingerprint.isEmpty())
            // Nothing is trusted yet: only look at the certificate. Login data is
            // never sent to a server that has not been confirmed.
            withServer(profile, link -> {}, this::openConnectionTest);
        else
            openConnectionTest();
    }

    private void openConnectionTest() {
        try {
            testResult.setVisibility(View.GONE);
            startActivityForResult(new Intent(this, ConnectionTest.class)
                    .putExtra(ConnectionTest.EXTRA_PROFILE, formLines()), REQUEST_TEST);
        } catch (IOException e) {
            showTestResult(getString(R.string.network_engine_config_error), false);
        }
    }

    /** Ask the user whether to trust a certificate fingerprint. On "Trust" the
     *  fingerprint is pinned in the form (saved with the config) and onTrusted runs. */
    private void askTrustCertificate(String pinned, String presented, Runnable onTrusted) {
        boolean changed = !pinned.isEmpty();
        Runnable onRejected = () -> showTestResult(getString(
                changed ? R.string.net_config_fingerprint_mismatch
                        : R.string.net_config_cert_not_trusted), false);
        String msg = changed
                ? getString(R.string.net_config_cert_changed_msg, pinned, presented)
                : getString(R.string.net_config_trust_cert_msg, presented);
        new AlertDialog.Builder(this)
            .setTitle(changed ? R.string.net_config_cert_changed_title
                              : R.string.net_config_trust_cert_title)
            .setMessage(msg)
            .setPositiveButton(R.string.net_config_trust_cert_button, (d, w) -> {
                fingerprintValue.setText(presented);
                fingerprintRow.setVisibility(View.VISIBLE);
                onTrusted.run();
            })
            .setNegativeButton(R.string.cancel, (d, w) -> onRejected.run())
            .setOnCancelListener(d -> onRejected.run())
            .show();
    }

    private void showTestResult(String msg, boolean success) {
        testResult.setVisibility(View.VISIBLE);
        testResult.setText(msg);
        testResult.setTextColor(success ? Color.parseColor("#2E7D32") : Color.parseColor("#D32F2F"));
    }
}
