package org.petero.droidfish;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class CrashReportTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void latestBoundedReportIsShownOnce() throws Exception {
        File reports = temporary.newFolder();
        List<String> shown = new ArrayList<>();
        char[] longReport = new char[CrashReport.MAX_CHARS * 2];
        Arrays.fill(longReport, 'x');
        CrashReport.write(reports, "old");
        CrashReport.write(reports, new String(longReport));

        CrashReport.showPending(reports, reports, null, shown::add);
        CrashReport.showPending(reports, reports, null, shown::add);
        assertEquals(1, shown.size());
        assertEquals(new String(longReport, 0, CrashReport.MAX_CHARS), shown.get(0));
    }

    @Test
    public void readsLegacyInternalStorageFallback() throws Exception {
        File reports = temporary.newFolder();
        File legacy = temporary.newFolder();
        File nested = new File(legacy, "DroidFish");
        Files.createDirectory(nested.toPath());
        Files.write(new File(nested, "crash_log.txt").toPath(),
                    "fallback".getBytes(StandardCharsets.UTF_8));

        List<String> shown = new ArrayList<>();
        CrashReport.showPending(reports, legacy, null, shown::add);
        CrashReport.showPending(reports, legacy, null, shown::add);
        assertEquals(Arrays.asList("fallback"), shown);
    }

    @Test
    public void readsLegacyAppExternalReport() throws Exception {
        File reports = temporary.newFolder();
        File legacy = temporary.newFolder();
        File appStorage = temporary.newFolder();
        File folder = new File(appStorage, "DroidFish");
        Files.createDirectory(folder.toPath());
        Files.write(new File(folder, "crash_log.txt").toPath(),
                    "legacy".getBytes(StandardCharsets.UTF_8));

        List<String> shown = new ArrayList<>();
        CrashReport.showPending(reports, legacy, appStorage, shown::add);
        CrashReport.showPending(reports, legacy, appStorage, shown::add);
        assertEquals(Arrays.asList("legacy"), shown);
    }
}
