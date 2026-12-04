package io.github.saefalasalynbtel198.shcport.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Box64 lines in the game's log that matter for speed (0.9.1). With BOX64_DYNAREC_MISSING=1 (set for the game since
 * 0.3.x) Box64 0.3.8 prints "&lt;address&gt;: Dynarec stopped because of x86 Opcode …" when it meets an instruction it
 * cannot translate; that code then runs in Box64's much slower interpreter. Pure text work; nothing is changed.
 */
public final class Box64LogDigest {
    private Box64LogDigest() {}

    public static final String MISSING = "Dynarec stopped because of";

    /**
     * Summary of the untranslatable instructions: total count and up to {@code max} distinct ones (address removed)
     * with how often each was reported; "none in the log" when there are none.
     */
    public static String missingOpcodes(String log, int max) {
        if (log == null) return "no log";
        Map<String, Integer> distinct = new LinkedHashMap<>();
        int total = 0;
        for (String l : log.split("\n")) {
            int i = l.indexOf(MISSING);
            if (i < 0) continue;
            total++;
            String what = l.substring(i + MISSING.length()).trim();
            int arrow = what.indexOf(" => ");
            if (arrow >= 0) what = what.substring(0, arrow).trim();
            distinct.merge(what, 1, Integer::sum);
        }
        if (total == 0) return "none in the log";
        StringBuilder sb = new StringBuilder(total + " line(s), " + distinct.size() + " distinct");
        int n = 0;
        for (Map.Entry<String, Integer> e : distinct.entrySet()) {
            if (n++ >= max) {
                sb.append("\n  …");
                break;
            }
            sb.append("\n  ").append(e.getValue()).append(" × ").append(e.getKey());
        }
        return sb.toString();
    }
}
