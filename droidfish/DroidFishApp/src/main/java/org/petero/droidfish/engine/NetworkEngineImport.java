package org.petero.droidfish.engine;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class NetworkEngineImport {
    private static final String TYPE = "chess-uci-server";

    private NetworkEngineImport() {}

    public static final class Profile {
        private final String name;
        private final String[] lines;

        private Profile(String name, String[] lines) {
            this.name = name;
            this.lines = lines;
        }

        @Override
        public String toString() {
            return name + " (port " + lines[2] + ")";
        }
    }

    public static List<Profile> fromConnectionFile(InputStream stream)
            throws IOException, JSONException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int size; (size = stream.read(buffer)) != -1; ) {
            if (data.size() + size > 1024 * 1024)
                throw new IOException("Connection file is too large");
            data.write(buffer, 0, size);
        }
        return fromConnectionFile(new String(data.toByteArray(), StandardCharsets.UTF_8));
    }

    static List<Profile> fromConnectionFile(String json) throws JSONException {
        JSONObject payload = new JSONObject(json);
        if (payload.optInt("version") < 1)
            throw new JSONException("Missing connection file version");
        return parse(payload, false);
    }

    public static List<Profile> fromQr(String json) throws JSONException {
        return parse(new JSONObject(json), true);
    }

    private static List<Profile> parse(JSONObject payload, boolean qr) throws JSONException {
        if (!TYPE.equals(payload.optString("type")))
            throw new JSONException("Invalid connection type");
        JSONArray engines = payload.getJSONArray("engines");
        if (engines.length() == 0 || engines.length() > 512)
            throw new JSONException("Invalid number of engines in connection");
        JSONObject security = qr ? payload : object(payload, "security");
        boolean tls = security.optBoolean("tls");
        String token = security.optString("token");
        String psk = security.optString("psk");
        // Combined mode accepts either credential. Prefer the token when available.
        String method = security.optString("auth_method", "token");
        if ("both".equals(method))
            method = token.isEmpty() ? "psk" : "token";

        boolean multiplex = payload.optBoolean("single_port");
        List<Profile> profiles = new ArrayList<>();
        for (int i = 0; i < engines.length(); i++) {
            JSONObject engine = engines.getJSONObject(i);
            String name = engine.getString("name");
            if (name.isEmpty() || !name.equals(name.trim()) || name.startsWith(".") ||
                name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 ||
                name.getBytes(StandardCharsets.UTF_8).length > 200)
                throw new JSONException("Invalid engine name");

            JSONObject endpoints = object(engine, "endpoints");
            JSONObject lan = object(endpoints, "lan");
            JSONObject external = object(endpoints, "upnp");
            if (external.optString("host").isEmpty())
                external = object(endpoints, "wan");
            JSONObject relay = object(qr ? payload : endpoints, "relay");
            String lanHost = qr ? payload.getString("host") : lan.optString("host");
            if (lanHost.isEmpty() && !qr)
                lanHost = legacyLanHost(payload.optString("server_name"));
            String externalHost = qr ? payload.optString("external_host") : external.optString("host");
            int port = multiplex ? payload.optInt("port", engine.optInt("port"))
                    : lan.optInt("port", engine.optInt("port"));
            int externalPort = qr ? engine.optInt("external_port", port)
                    : external.optInt("port", port);
            int relayPort = relay.optInt("port");
            if (port < 1 || port > 65535 || externalPort < 1 || externalPort > 65535 ||
                    relayPort < 0 || relayPort > 65535)
                throw new JSONException("Invalid endpoint port");

            String[] lines = {
                "NETE", lanHost, String.valueOf(port), tls ? "tls" : "notls", token,
                security.optString("fingerprint"), method, psk, relay.optString("host"),
                String.valueOf(relayPort),
                qr ? engine.optString("relay_session") : relay.optString("session_id"),
                externalHost, engine.optString("mdns_name", name), multiplex ? name : "",
                qr ? payload.optString("tailscale_host") : object(endpoints, "tailscale").optString("host"),
                String.valueOf(externalPort)
            };
            for (String line : lines)
                checkLine(line);
            checkLine(name);
            profiles.add(new Profile(name, lines));
        }
        return profiles;
    }

    private static JSONObject object(JSONObject parent, String key) {
        JSONObject child = parent.optJSONObject(key);
        return child == null ? new JSONObject() : child;
    }

    private static String legacyLanHost(String serverName) {
        int start = serverName.lastIndexOf('(');
        if (start >= 0 && serverName.endsWith(")"))
            return serverName.substring(start + 1, serverName.length() - 1);
        return "";
    }

    private static void checkLine(String line) throws JSONException {
        for (int i = 0; i < line.length(); i++)
            if (Character.isISOControl(line.charAt(i)))
                throw new JSONException("Control character in connection profile");
    }

    /** Store imported profiles in the app's no-backup directory. */
    public static synchronized List<String> install(File directory, List<Profile> profiles)
            throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Could not create network profile directory");
        File parent = directory.getCanonicalFile();
        List<String> installed = new ArrayList<>();
        try {
            for (Profile profile : profiles) {
                String base = profile.name;
                if (NetworkEngineFiles.reservedName(base.toLowerCase(Locale.ROOT)))
                    base += " (network)";
                File target = new File(parent, base);
                for (int number = 2; target.exists() ||
                        !target.getCanonicalFile().equals(target); number++) {
                    target = new File(parent, base + " (" + number + ")");
                }
                File pending = File.createTempFile("nete-", ".tmp", parent);
                try {
                    try (Writer writer = new OutputStreamWriter(new FileOutputStream(pending),
                                                                StandardCharsets.UTF_8)) {
                        for (String line : profile.lines) {
                            writer.write(line);
                            writer.write('\n');
                        }
                    }
                    if (!pending.renameTo(target))
                        throw new IOException("Could not save network profile");
                    installed.add(target.getPath());
                } finally {
                    pending.delete();
                }
            }
        } catch (IOException exception) {
            for (String path : installed)
                new File(path).delete();
            throw exception;
        }
        return installed;
    }
}
