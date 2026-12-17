package org.petero.droidfish;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

final class CrashReport {
    private static final String FILE_NAME = "crash_log.txt";
    static final int MAX_CHARS = 16 * 1024;

    interface Display {
        void show(String report);
    }

    private CrashReport() {}

    static synchronized void write(File privateDir, String report) throws IOException {
        File pending = File.createTempFile("crash-", ".tmp", privateDir);
        try {
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(pending),
                                                        StandardCharsets.UTF_8)) {
                writer.write(report, 0, Math.min(report.length(), MAX_CHARS));
            }
            if (!pending.renameTo(new File(privateDir, FILE_NAME)))
                throw new IOException("Could not save crash report");
        } finally {
            pending.delete();
        }
    }

    static synchronized void showPending(File privateDir, File legacyDir,
                                         File legacyAppStorage, Display display)
            throws IOException {
        File legacyExternal = legacyAppStorage == null ? null
                : new File(new File(legacyAppStorage, "DroidFish"), FILE_NAME);
        File[] reports = {
            new File(privateDir, FILE_NAME),
            new File(legacyDir, FILE_NAME),
            new File(new File(legacyDir, "DroidFish"), FILE_NAME),
            legacyExternal
        };
        File pending = null;
        for (File report : reports) {
            if (report != null && report.isFile()) {
                pending = report;
                break;
            }
        }
        if (pending == null)
            return;

        char[] data = new char[MAX_CHARS];
        int length = 0;
        try (Reader reader = new InputStreamReader(new FileInputStream(pending),
                                                   StandardCharsets.UTF_8)) {
            while (length < data.length) {
                int read = reader.read(data, length, data.length - length);
                if (read < 0)
                    break;
                length += read;
            }
        }
        display.show(new String(data, 0, length));
        for (File report : reports)
            if (report != null)
                report.delete();
    }
}
