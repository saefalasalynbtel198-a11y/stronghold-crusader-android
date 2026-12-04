package io.github.saefalasalynbtel198.shcport.core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Old per-session log files (0.9.2). Every game start and every Report wrote new files into the app's logs folder
 * (Wine/Box64 log, Xvfb log, pre-check log, saved reports, test snapshots) and nothing ever removed them, so the folder
 * only grew. At each start the app now keeps the newest {@link #KEEP} files of each kind and removes older ones.
 * Only files whose names match the session patterns below are touched; the benchmark, hitch, crash, import and
 * self-test logs are kept as they are. The names carry a yyyyMMdd-HHmmss stamp, so name order is time order.
 */
public final class SessionLogs {
    private SessionLogs() {}

    public static final int KEEP = 10;

    static final Pattern[] KINDS = {
            Pattern.compile("game-wine-\\d{8}-\\d{6}\\.log"),
            Pattern.compile("display-wine-\\d{8}-\\d{6}\\.log"),
            Pattern.compile("display-xvfb-\\d{8}-\\d{6}(-\\d+x\\d+)?\\.log"),
            Pattern.compile("game-ddraw-check-\\d{8}-\\d{6}\\.log"),
            Pattern.compile("game-launch-test-\\d{8}-\\d{6}\\.txt"),
            Pattern.compile("display-test-\\d{8}-\\d{6}\\.txt"),
            Pattern.compile("game-\\d{8}-\\d{6}-\\d{4}s\\.png"),
    };

    /** Removes all but the newest {@code keep} files of each kind; returns the names removed. */
    public static List<String> prune(File logsDir, int keep) {
        List<String> removed = new ArrayList<>();
        String[] names = logsDir == null ? null : logsDir.list();
        if (names == null) return removed;
        Arrays.sort(names);
        for (Pattern kind : KINDS) {
            List<String> of = new ArrayList<>();
            for (String n : names) if (kind.matcher(n).matches()) of.add(n);
            for (int i = 0; i < of.size() - keep; i++) {
                File f = new File(logsDir, of.get(i));
                if (f.isFile() && f.delete()) removed.add(of.get(i));
            }
        }
        return removed;
    }
}
