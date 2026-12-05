/*
    DroidFish - An Android chess program.
    Copyright (C) 2016  Peter Österlund, peterosterlund2@gmail.com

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

package org.petero.droidfish.engine;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.Assert.*;

public class NetworkEngineFilesTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    /** A network engine file: name, host, port, then lines 4-13 empty and the
     *  selected engine on line 14. */
    private File nete(String name, String host, int port, String selected) throws IOException {
        StringBuilder sb = new StringBuilder("NETE\n").append(host).append('\n').append(port).append('\n');
        for (int i = 4; i <= 13; i++)
            sb.append('\n');
        sb.append(selected).append('\n');
        return write(name, sb.toString());
    }

    private File write(String name, String text) throws IOException {
        File f = new File(tmp.getRoot(), name);
        try (FileWriter w = new FileWriter(f)) {
            w.write(text);
        }
        return f;
    }

    private static List<String> names(List<String> paths) {
        String[] ret = new String[paths.size()];
        for (int i = 0; i < ret.length; i++)
            ret[i] = new File(paths.get(i)).getName();
        return Arrays.asList(ret);
    }

    @Test
    public void listsOnlyNetworkEngineFilesByNameIgnoringCase() throws IOException {
        nete("beta", "h", 1, "");
        nete("Alpha", "h", 1, "sf");
        nete("gamma.txt", "h", 1, "sf");          // reserved data-file name
        write("native-engine", "\u007fELF");      // not a network engine
        assertTrue(new File(tmp.getRoot(), "sub").mkdir());
        assertEquals(Arrays.asList("Alpha", "beta"), names(NetworkEngineFiles.all(tmp.getRoot())));
        assertEquals(new File(tmp.getRoot(), "Alpha").getPath(), NetworkEngineFiles.all(tmp.getRoot()).get(0));
    }

    @Test
    public void selectedEnginesExcludeBareServerConfigs() throws IOException {
        nete("Server", "10.0.0.2", 9998, "");
        nete("Server sf", "10.0.0.2", 9998, "stockfish");
        nete("Other", "10.0.0.3", 9998, "  ");
        write("Short", "NETE\nhost\n9998\n");     // older file without line 14
        assertEquals(Arrays.asList("Server sf"), names(NetworkEngineFiles.withSelectedEngine(tmp.getRoot())));
    }

    @Test
    public void missingFolderListsNothing() {
        File missing = new File(tmp.getRoot(), "missing");
        assertTrue(NetworkEngineFiles.all(missing).isEmpty());
        assertTrue(NetworkEngineFiles.withSelectedEngine(missing).isEmpty());
    }

    @Test
    public void groupsByHostAndPortInOrder() throws IOException {
        File a = nete("a", "10.0.0.2", 9998, "sf");
        File b = nete("b", "10.0.0.3", 9998, "sf");
        File c = nete("c", " 10.0.0.2 ", 9998, "rodent");
        File d = write("d", "NETE\nhost-only\n");          // no port: its own group
        String missing = new File(tmp.getRoot(), "gone").getPath();
        LinkedHashMap<String, List<String>> groups = NetworkEngineFiles.groupByServer(Arrays.asList(
                a.getPath(), b.getPath(), c.getPath(), d.getPath(), missing));
        assertEquals(Arrays.asList("10.0.0.2:9998", "10.0.0.3:9998", d.getPath(), missing),
                Arrays.asList(groups.keySet().toArray(new String[0])));
        assertEquals(Arrays.asList(a.getPath(), c.getPath()), groups.get("10.0.0.2:9998"));
    }

    @Test
    public void associatedFilesShareTheServerButNotThePath() throws IOException {
        File server = nete("Server", "10.0.0.2", 9998, "");
        File sf = nete("Server stockfish", "10.0.0.2", 9998, "stockfish");
        nete("Elsewhere", "10.0.0.2", 9999, "stockfish");
        write("notes.md", "NETE\n10.0.0.2\n9998\n");       // same text but not reserved-filtered here
        write("plain", "10.0.0.2\n9998\n");
        List<File> found = NetworkEngineFiles.associated(server.getPath());
        assertTrue(found.contains(sf));
        assertFalse(found.contains(server));
        for (File f : found)
            assertEquals("10.0.0.2:9998", NetworkEngineFiles.serverKey(f.getPath()));
        assertTrue(NetworkEngineFiles.associated(new File(tmp.getRoot(), "gone").getPath()).isEmpty());
    }

    @Test
    public void uniqueServerNameSkipsExistingFiles() throws IOException {
        File dir = tmp.getRoot();
        assertEquals("Network Server", NetworkEngineFiles.uniqueServerName(dir));
        nete("Network Server", "h", 1, "");
        assertEquals("Network Server 2", NetworkEngineFiles.uniqueServerName(dir));
        nete("Network Server 2", "h", 1, "");
        nete("Network Server 3", "h", 1, "");
        assertEquals("Network Server 4", NetworkEngineFiles.uniqueServerName(dir));
    }

    @Test
    public void reservedNamesCoverBuiltInEnginesAndDataFiles() {
        for (String name : new String[]{"stockfish", "rodent4", "patricia", "x.ini", "x.json", "x.pb.gz",
                                        "x.bin", "x.dat", "x.log", "x.txt", "x.md", "x.nnue"})
            assertTrue(name, NetworkEngineFiles.reservedName(name));
        assertFalse(NetworkEngineFiles.reservedName("My Server"));
    }
}
