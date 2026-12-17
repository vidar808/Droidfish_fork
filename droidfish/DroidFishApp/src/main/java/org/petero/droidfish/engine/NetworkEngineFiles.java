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

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

import org.petero.droidfish.FileUtil;

/** Files in the engine folder: which names are reserved, and the network
 *  engine files (NETE) there: listing, grouping by server and naming. Line 2 of a file is the host, line 3 the port and line 14
 *  the engine selected on that server (empty for a bare server config). */
public final class NetworkEngineFiles {
    private NetworkEngineFiles() {}

    /** Internal network profile storage, excluded from Android backup. */
    public static File privateDirectory(File noBackupFilesDir) {
        return new File(noBackupFilesDir, "network-engines");
    }

    /** True for names the engine folder uses for other things: the built-in
     *  engines and data files (options, books, networks, logs). */
    public static boolean reservedName(String name) {
        return "stockfish".equals(name) ||
               "rodent4".equals(name) ||
               "patricia".equals(name) ||
               name.endsWith(".ini") ||
               name.endsWith(".json") ||
               name.endsWith(".pb.gz") ||
               name.endsWith(".bin") ||
               name.endsWith(".dat") ||
               name.endsWith(".log") ||
               name.endsWith(".txt") ||
               name.endsWith(".md") ||
               name.endsWith(".nnue");
    }

    /** True if the file at "path" starts with "NETE", the network engine marker. */
    public static boolean isNetworkEngine(String path) {
        boolean netEngine = false;
        try (InputStream inStream = new FileInputStream(path);
             InputStreamReader inFile = new InputStreamReader(inStream)) {
            char[] buf = new char[4];
            if ((inFile.read(buf) == 4) && "NETE".equals(new String(buf)))
                netEngine = true;
        } catch (IOException ignore) {
        }
        return netEngine;
    }

    /** Paths of the network engine files in "dir", by name, case ignored. */
    public static List<String> all(File dir) {
        return list(dir, false);
    }

    /** Paths of the files that select an engine on their server: the engines
     *  to play with, not bare server configurations. */
    public static List<String> withSelectedEngine(File dir) {
        return list(dir, true);
    }

    private static List<String> list(File dir, boolean selectedOnly) {
        File[] files = dir.listFiles(f -> {
            String path = f.getAbsolutePath();
            if (!f.isFile() || reservedName(f.getName()) || !isNetworkEngine(path))
                return false;
            if (!selectedOnly)
                return true;
            String[] lines = read(path);
            return lines != null && lines.length >= 14 && !lines[13].trim().isEmpty();
        });
        if (files == null)
            files = new File[0];
        String[] names = new String[files.length];
        for (int i = 0; i < files.length; i++)
            names[i] = files[i].getName();
        Arrays.sort(names, String.CASE_INSENSITIVE_ORDER);
        List<String> ret = new ArrayList<>();
        for (String name : names)
            ret.add(new File(dir, name).getPath());
        return ret;
    }

    /** "host:port" of a network engine file, or null if it cannot be read. */
    public static String serverKey(String path) {
        String[] lines = read(path);
        if (lines == null || lines.length < 3)
            return null;
        return lines[1].trim() + ":" + lines[2].trim();
    }

    /** Group "paths" by server, in order of first appearance. A file whose server
     *  cannot be read forms its own group, keyed by its path. */
    public static LinkedHashMap<String, List<String>> groupByServer(List<String> paths) {
        LinkedHashMap<String, List<String>> groups = new LinkedHashMap<>();
        for (String path : paths) {
            String key = serverKey(path);
            if (key == null)
                key = path;
            List<String> group = groups.get(key);
            if (group == null) {
                group = new ArrayList<>();
                groups.put(key, group);
            }
            group.add(path);
        }
        return groups;
    }

    /** The other network engine files in the same folder with the same server. */
    public static List<File> associated(String configPath) {
        List<File> matches = new ArrayList<>();
        File configFile = new File(configPath);
        File dir = configFile.getParentFile();
        String key = serverKey(configPath);
        if (dir == null || !dir.isDirectory() || key == null)
            return matches;
        File[] files = dir.listFiles();
        if (files == null)
            return matches;
        for (File f : files) {
            if (!f.isFile() || f.equals(configFile) || !isNetworkEngine(f.getAbsolutePath()))
                continue;
            if (key.equals(serverKey(f.getAbsolutePath())))
                matches.add(f);
        }
        return matches;
    }

    /** A name for a new server configuration in "dir": "Network Server",
     *  "Network Server 2", ... */
    public static String uniqueServerName(File dir) {
        String baseName = "Network Server";
        if (free(dir, baseName))
            return baseName;
        for (int i = 2; i < 100; i++) {
            String name = baseName + " " + i;
            if (free(dir, name))
                return name;
        }
        return baseName + " " + System.currentTimeMillis();
    }

    private static boolean free(File dir, String name) {
        return !new File(dir, name).exists() && !reservedName(name);
    }

    private static String[] read(String path) {
        try {
            return FileUtil.readFile(path);
        } catch (IOException e) {
            return null;
        }
    }
}
