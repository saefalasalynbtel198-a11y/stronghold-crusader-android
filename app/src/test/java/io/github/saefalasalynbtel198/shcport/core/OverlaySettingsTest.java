package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/** Overlay settings: defaults (off), persistence round trip, bad values, reset, and when monitoring runs. */
public class OverlaySettingsTest {

    @Test
    public void offByDefault() {
        OverlaySettings d = OverlaySettings.fromMap(new HashMap<>());
        assertEquals(OverlaySettings.DEFAULTS, d);
        assertFalse(d.enabled);
        assertFalse(d.detailed);
        assertFalse(d.graph);
        assertEquals(OverlaySettings.Corner.TOP_RIGHT, d.corner);
    }

    @Test
    public void roundTrip() {
        OverlaySettings s = OverlaySettings.DEFAULTS.withEnabled(true).withDetailed(true)
                .withCorner(OverlaySettings.Corner.BOTTOM_LEFT).withOpacity(40).withGraph(true);
        Map<String, String> m = s.toMap();
        assertEquals(s, OverlaySettings.fromMap(m));
        Map<String, Object> typed = new HashMap<>();        // SharedPreferences may return typed values
        typed.put("enabled", Boolean.TRUE);
        typed.put("opacity", 55);
        OverlaySettings t = OverlaySettings.fromMap(typed);
        assertTrue(t.enabled);
        assertEquals(55, t.opacity);
    }

    @Test
    public void badValuesTakeDefaults() {
        Map<String, String> m = new HashMap<>();
        m.put("enabled", "yes");
        m.put("corner", "middle");
        m.put("opacity", "lots");
        OverlaySettings s = OverlaySettings.fromMap(m);
        assertFalse(s.enabled);
        assertEquals(OverlaySettings.DEFAULTS.corner, s.corner);
        assertEquals(OverlaySettings.DEFAULTS.opacity, s.opacity);
        assertEquals(OverlaySettings.MIN_OPACITY, OverlaySettings.DEFAULTS.withOpacity(0).opacity);
        assertEquals(OverlaySettings.MAX_OPACITY, OverlaySettings.DEFAULTS.withOpacity(500).opacity);
    }

    @Test
    public void monitoringOnlyWhileEnabledShownAndPlaying() {
        OverlaySettings on = OverlaySettings.DEFAULTS.withEnabled(true);
        assertTrue(OverlaySettings.shouldMonitor(on, false, true));
        assertFalse(OverlaySettings.shouldMonitor(on, true, true));         // hidden in the game
        assertFalse(OverlaySettings.shouldMonitor(on, false, false));       // game not running / exited
        assertFalse(OverlaySettings.shouldMonitor(OverlaySettings.DEFAULTS, false, true));   // disabled
    }
}
