package io.github.saefalasalynbtel198.shcport.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Settings → Game Performance Overlay (0.7.0). Immutable; stored as strings (SharedPreferences "overlay"). */
public final class OverlaySettings {
    public enum Corner {
        TOP_LEFT("top-left", "Top left"), TOP_RIGHT("top-right", "Top right"),
        BOTTOM_LEFT("bottom-left", "Bottom left"), BOTTOM_RIGHT("bottom-right", "Bottom right");

        public final String key, label;

        Corner(String key, String label) {
            this.key = key;
            this.label = label;
        }

        public boolean top() { return this == TOP_LEFT || this == TOP_RIGHT; }

        public boolean left() { return this == TOP_LEFT || this == BOTTOM_LEFT; }

        static Corner fromKey(String k) {
            for (Corner c : values()) if (c.key.equals(k)) return c;
            return DEFAULTS.corner;
        }
    }

    public static final int MIN_OPACITY = 20, MAX_OPACITY = 100;
    /** Off by default: the overlay is never forced on. */
    public static final OverlaySettings DEFAULTS = new OverlaySettings(false, false, Corner.TOP_RIGHT, 65, false);

    public final boolean enabled;
    public final boolean detailed;
    public final Corner corner;
    /** Background opacity in percent. */
    public final int opacity;
    public final boolean graph;

    public OverlaySettings(boolean enabled, boolean detailed, Corner corner, int opacity, boolean graph) {
        this.enabled = enabled;
        this.detailed = detailed;
        this.corner = corner == null ? Corner.TOP_RIGHT : corner;
        this.opacity = Math.max(MIN_OPACITY, Math.min(MAX_OPACITY, opacity));
        this.graph = graph;
    }

    public OverlaySettings withEnabled(boolean v) { return new OverlaySettings(v, detailed, corner, opacity, graph); }

    public OverlaySettings withDetailed(boolean v) { return new OverlaySettings(enabled, v, corner, opacity, graph); }

    public OverlaySettings withCorner(Corner v) { return new OverlaySettings(enabled, detailed, v, opacity, graph); }

    public OverlaySettings withOpacity(int v) { return new OverlaySettings(enabled, detailed, corner, v, graph); }

    public OverlaySettings withGraph(boolean v) { return new OverlaySettings(enabled, detailed, corner, opacity, v); }

    public Map<String, String> toMap() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("enabled", String.valueOf(enabled));
        m.put("detailed", String.valueOf(detailed));
        m.put("corner", corner.key);
        m.put("opacity", String.valueOf(opacity));
        m.put("graph", String.valueOf(graph));
        return m;
    }

    /** Missing or unreadable values take their default. */
    public static OverlaySettings fromMap(Map<String, ?> m) {
        OverlaySettings d = DEFAULTS;
        return new OverlaySettings(bool(m.get("enabled"), d.enabled), bool(m.get("detailed"), d.detailed),
                m.get("corner") == null ? d.corner : Corner.fromKey(String.valueOf(m.get("corner"))),
                num(m.get("opacity"), d.opacity), bool(m.get("graph"), d.graph));
    }

    private static boolean bool(Object v, boolean def) {
        if (v instanceof Boolean) return (Boolean) v;
        if (v == null) return def;
        String s = String.valueOf(v);
        return s.equals("true") || (!s.equals("false") && def);
    }

    private static int num(Object v, int def) {
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return v == null ? def : Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof OverlaySettings && toMap().equals(((OverlaySettings) o).toMap());
    }

    @Override
    public int hashCode() { return toMap().hashCode(); }

    @Override
    public String toString() { return toMap().toString(); }

    /** Whether any monitoring may run: enabled, not hidden in the game, and a game session running. */
    public static boolean shouldMonitor(OverlaySettings s, boolean hiddenInGame, boolean gameRunning) {
        return s.enabled && !hiddenInGame && gameRunning;
    }
}
