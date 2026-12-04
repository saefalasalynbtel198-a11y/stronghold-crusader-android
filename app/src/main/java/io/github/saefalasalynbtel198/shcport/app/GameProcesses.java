package io.github.saefalasalynbtel198.shcport.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The processes of a running game session, found in /proc by command line (0.9.1; was inside PerformanceMonitor in
 * 0.9.0): the game's own Wine/Box64 process(es), Xvfb, and all Wine/Box64 processes. Read-only.
 */
final class GameProcesses {
    static final String[] WINE_HELPERS = {"services.exe", "winedevice.exe", "plugplay.exe", "explorer.exe", "rpcss.exe",
            "svchost.exe", "conhost.exe", "start.exe", "tabtip.exe", "wineboot.exe", "winemenubuilder.exe"};

    /** All Wine/Box64 processes and Xvfb (not this app). */
    final List<Integer> all;
    /** Processes running the game's .exe (not Wine's helper programs). */
    final List<Integer> game;
    final int xvfb;
    final int winePids;

    private GameProcesses(List<Integer> all, List<Integer> game, int xvfb, int winePids) {
        this.all = all;
        this.game = game;
        this.xvfb = xvfb;
        this.winePids = winePids;
    }

    static GameProcesses scan() {
        List<Integer> found = ProcInfo.find("/x11/Xvfb", "/wine/bin/wine", "wineserver", ".exe", "box64");
        List<Integer> games = new ArrayList<>();
        int xvfb = -1, wine = 0;
        for (int pid : found) {
            String cl = ProcInfo.cmdline(pid);
            if (cl.contains("/x11/Xvfb")) {
                xvfb = pid;
                continue;
            }
            wine++;
            if (cl.toLowerCase(Locale.ROOT).contains(".exe") && !isHelper(cl)) games.add(pid);
        }
        return new GameProcesses(found, games, xvfb, wine);
    }

    /** "nice 0, cpuset /top-app, …" for a process, or null if it cannot be read. */
    static String schedSummary(int pid) {
        int nice = io.github.saefalasalynbtel198.shcport.core.ResourceMath.niceFromStat(read("/proc/" + pid + "/stat"));
        String cg = io.github.saefalasalynbtel198.shcport.core.ResourceMath.cgroupSummary(read("/proc/" + pid + "/cgroup"));
        if (nice == Integer.MIN_VALUE && cg == null) return null;
        return (nice == Integer.MIN_VALUE ? "nice N/A" : "nice " + nice) + (cg == null ? "" : ", " + cg);
    }

    private static String read(String path) {
        try {
            return new String(java.nio.file.Files.readAllBytes(new java.io.File(path).toPath()), java.nio.charset.StandardCharsets.US_ASCII);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean isHelper(String cmdline) {
        String c = cmdline.toLowerCase(Locale.ROOT);
        for (String h : WINE_HELPERS) if (c.contains(h)) return true;
        return false;
    }
}
