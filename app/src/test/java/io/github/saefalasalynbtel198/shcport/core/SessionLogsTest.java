package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** 0.9.2: old per-session logs are pruned; other logs are never touched. */
public class SessionLogsTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void keepsTheNewestOfEachKindOnly() throws Exception {
        File logs = tmp.newFolder("logs");
        for (int i = 0; i < 14; i++) {
            String stamp = String.format("202612%02d-1200%02d", 1 + i, i);
            Files.write(new File(logs, "game-wine-" + stamp + ".log").toPath(), new byte[1]);
            Files.write(new File(logs, "display-xvfb-" + stamp + "-1600x720.log").toPath(), new byte[1]);
        }
        for (String keep : new String[] {"benchmark.csv", "hitches.csv", "last-crash.txt", "last-import.txt",
                "runtime-selftest.txt", "wineserver-tests.log", "benchmark-old.csv"}) {
            Files.write(new File(logs, keep).toPath(), new byte[1]);
        }
        List<String> removed = SessionLogs.prune(logs, 10);
        assertEquals(8, removed.size());
        assertTrue(removed.contains("game-wine-20261201-120000.log"));       // the oldest went
        assertTrue(new File(logs, "game-wine-20261214-120013.log").exists()); // the newest stayed
        assertTrue(new File(logs, "benchmark.csv").exists());
        assertTrue(new File(logs, "hitches.csv").exists());
        assertTrue(new File(logs, "last-crash.txt").exists());
        assertEquals(10 + 10 + 7, logs.list().length);
        assertTrue(SessionLogs.prune(logs, 10).isEmpty());
        assertTrue(SessionLogs.prune(new File(logs, "missing"), 10).isEmpty());
    }
}
