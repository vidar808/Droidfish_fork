package org.petero.droidfish.engine;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class NetworkEngineImportTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private JSONObject engine(String name) throws JSONException {
        return new JSONObject().put("name", name).put("port", 8001);
    }

    private JSONObject payload(JSONObject engine) throws JSONException {
        return new JSONObject().put("type", "chess-uci-server").put("version", 1)
                .put("host", "lan.example").put("engines", new org.json.JSONArray().put(engine));
    }

    @Test
    public void bothFormatsRejectInvalidNames() throws Exception {
        for (String name : new String[]{".", "..", "/engine", "folder/engine",
                                        "folder\\engine", "engine\u0000", "engine\nnext"}) {
            String json = payload(engine(name)).toString();
            assertThrows(JSONException.class, () -> NetworkEngineImport.fromQr(json));
            assertThrows(JSONException.class, () -> NetworkEngineImport.fromConnectionFile(json));
        }
    }

    @Test
    public void connectionFileKeepsWanDistinctFromLan() throws Exception {
        JSONObject endpoints = new JSONObject()
                .put("lan", new JSONObject().put("host", "lan.example").put("port", 8001))
                .put("wan", new JSONObject().put("host", "wan.example").put("port", 9001));
        String json = payload(engine("Stockfish").put("endpoints", endpoints)).toString();
        List<String> paths = NetworkEngineImport.install(temporary.newFolder(),
                NetworkEngineImport.fromConnectionFile(json));
        List<String> lines = Files.readAllLines(new File(paths.get(0)).toPath());
        assertEquals("lan.example", lines.get(1));
        assertEquals("8001", lines.get(2));
        assertEquals("wan.example", lines.get(11));
        assertEquals("9001", lines.get(15));
    }

    @Test
    public void qrKeepsLanAndSelectedEngine() throws Exception {
        String json = payload(engine("stockfish").put("external_port", 9001))
                .put("single_port", true).put("port", 8002).put("external_host", "wan.example")
                .toString();
        List<NetworkEngineImport.Profile> profiles = NetworkEngineImport.fromQr(json);
        File directory = temporary.newFolder();
        File first = new File(NetworkEngineImport.install(directory, profiles).get(0));
        assertEquals("stockfish (network)", first.getName());
        List<String> lines = Files.readAllLines(first.toPath());
        assertEquals("lan.example", lines.get(1));
        assertEquals("8002", lines.get(2));
        assertEquals("wan.example", lines.get(11));
        assertEquals("stockfish", lines.get(13));
        assertEquals("9001", lines.get(15));
    }

    private String install(File directory, String host, String tailscale, String fingerprint,
                           String token, String engine) throws Exception {
        String json = payload(engine(engine)).put("single_port", true).put("port", 8002)
                .put("host", host).put("tailscale_host", tailscale).put("tls", true)
                .put("fingerprint", fingerprint).put("token", token).toString();
        return new File(NetworkEngineImport.install(directory, NetworkEngineImport.fromQr(json))
                .get(0)).getName();
    }

    @Test
    public void pairingAgainReplacesTheEarlierPairing() throws Exception {
        File dir = temporary.newFolder();
        assertEquals("Dragon", install(dir, "192.168.1.2", "", "aa:bb", "token1", "Dragon"));
        // Set up again: new certificate and token at the same address
        assertEquals("Dragon", install(dir, "192.168.1.2", "", "cc:dd", "token2", "Dragon"));
        // Same server at a new address
        assertEquals("Dragon", install(dir, "192.168.1.7", "pc.net.ts.net", "CC:DD", "token2", "Dragon"));
        // Set up again, known by its Tailscale name
        assertEquals("Dragon", install(dir, "192.168.1.8", "pc.net.ts.net", "ee:ff", "token3", "Dragon"));
        assertEquals(1, dir.list().length);
        NetworkProfile profile = NetworkProfile.read(new File(dir, "Dragon").getPath());
        assertEquals("192.168.1.8", profile.host);
        assertEquals("token3", profile.token);
    }

    @Test
    public void tellsWhichEntriesWereThereBefore() throws Exception {
        File dir = temporary.newFolder();
        JSONObject two = payload(engine("Dragon"));
        two.getJSONArray("engines").put(engine("Komodo"));
        String both = two.put("single_port", true)
                .put("port", 8002).put("host", "192.168.1.2").put("fingerprint", "aa:bb")
                .put("tls", true).put("token", "token1").toString();
        String one = payload(engine("Dragon")).put("single_port", true)
                .put("port", 8002).put("host", "192.168.1.2").put("fingerprint", "aa:bb")
                .put("tls", true).put("token", "token1").toString();
        List<String> replaced = new java.util.ArrayList<>();
        List<String> first = NetworkEngineImport.install(dir, NetworkEngineImport.fromQr(one), replaced);
        assertEquals(1, first.size());
        assertEquals("a first pairing adds", 0, replaced.size());
        List<String> again = NetworkEngineImport.install(dir, NetworkEngineImport.fromQr(both), replaced);
        assertEquals(2, again.size());
        assertEquals("pairing again updates the engine that was there",
                     java.util.Collections.singletonList(new File(dir, "Dragon").getPath()), replaced);
    }

    @Test
    public void anotherServerKeepsItsOwnEntry() throws Exception {
        File dir = temporary.newFolder();
        assertEquals("Dragon", install(dir, "192.168.1.2", "", "aa:bb", "token1", "Dragon"));
        assertEquals("Dragon (2)", install(dir, "192.168.1.3", "", "cc:dd", "token2", "Dragon"));
        assertEquals("Dragon (2)", install(dir, "192.168.1.3", "", "ee:ff", "token3", "Dragon"));
        assertEquals("token1", NetworkProfile.read(new File(dir, "Dragon").getPath()).token);
        // Not a connection: never overwritten
        Files.write(new File(dir, "Komodo").toPath(), "engine".getBytes());
        assertEquals("Komodo (2)", install(dir, "192.168.1.2", "", "aa:bb", "token1", "Komodo"));
    }

    @Test
    public void pathStaysWithinTheGivenFolder() throws Exception {
        File real = temporary.newFolder();
        File link = new File(temporary.getRoot(), "link");
        Files.createSymbolicLink(link.toPath(), real.toPath());
        String json = payload(engine("Dragon")).toString();
        assertEquals(java.util.Collections.singletonList(new File(link, "Dragon").getPath()),
                NetworkEngineImport.install(link, NetworkEngineImport.fromQr(json)));
        // A link in the folder is never followed
        File outside = temporary.newFile("outside");
        Files.createSymbolicLink(new File(real, "Komodo").toPath(), outside.toPath());
        json = payload(engine("Komodo")).toString();
        assertEquals("Komodo (2)", new File(NetworkEngineImport.install(link,
                NetworkEngineImport.fromQr(json)).get(0)).getName());
    }
}
