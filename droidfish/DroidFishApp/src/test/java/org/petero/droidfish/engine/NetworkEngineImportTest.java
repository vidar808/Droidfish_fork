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
    public void qrKeepsLanAndSelectedEngineAndPreservesExistingProfiles() throws Exception {
        String json = payload(engine("stockfish").put("external_port", 9001))
                .put("single_port", true).put("port", 8002).put("external_host", "wan.example")
                .toString();
        List<NetworkEngineImport.Profile> profiles = NetworkEngineImport.fromQr(json);
        File directory = temporary.newFolder();
        File first = new File(NetworkEngineImport.install(directory, profiles).get(0));
        File second = new File(NetworkEngineImport.install(directory, profiles).get(0));
        assertEquals("stockfish (network)", first.getName());
        assertEquals("stockfish (network) (2)", second.getName());
        List<String> lines = Files.readAllLines(first.toPath());
        assertEquals("lan.example", lines.get(1));
        assertEquals("8002", lines.get(2));
        assertEquals("wan.example", lines.get(11));
        assertEquals("stockfish", lines.get(13));
        assertEquals("9001", lines.get(15));
    }
}
